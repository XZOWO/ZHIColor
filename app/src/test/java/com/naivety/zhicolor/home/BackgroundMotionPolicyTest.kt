package com.naivety.zhicolor.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundMotionPolicyTest {
    private val zero = BackgroundAudioPower(0f, 0f, 0f)
    private fun frame(total: Float = 100f, timestamp: Long = 1L) = BackgroundAudioFrame(1f, .5f, 0f, total, timestamp)

    @Test fun mediaPresenceControlsArtworkIndependentlyOfPlayback() {
        assertTrue(BackgroundMotionPolicy.showArtwork(true, true))
        assertEquals(false, BackgroundMotionPolicy.showArtwork(false, true))
        assertEquals(false, BackgroundMotionPolicy.showArtwork(true, false))
    }

    @Test fun callbackMultipliesFractionByTwentyLogTotalPowerThenDividesBy120() {
        val value = BackgroundMotionPolicy.normalize(frame())
        assertEquals(1f / 3f, value.low, .000001f)
        assertEquals(1f / 6f, value.mid, .000001f)
        assertEquals(0f, value.high, 0f)
    }

    @Test fun originalCallbackClampsItsOutputAtFullScale() {
        assertEquals(BackgroundAudioPower(1f, 1f, 1f), BackgroundMotionPolicy.normalize(BackgroundAudioFrame(1f, 1f, 1f, 1e10f, 1L)))
    }

    @Test fun silenceInvalidAndSubUnitFftPowerNeverCreateEnergy() {
        for (total in listOf(0f, -1f, 1f, .1f, Float.NaN, Float.POSITIVE_INFINITY))
            assertEquals(zero, BackgroundMotionPolicy.normalize(frame(total)))
        assertEquals(zero, BackgroundMotionPolicy.normalize(BackgroundAudioFrame(Float.NaN, -1f, Float.POSITIVE_INFINITY, 100f, 1L)))
    }

    @Test fun absoluteMusicalLevelIsNotLearnedAwayOverLongPlayback() {
        fun steady(total: Float): Float {
            val policy = BackgroundMotionPolicy()
            var result = zero
            repeat(600) { index ->
                val now = (index + 1L) * 16_666_667L
                result = policy.update(frame(total, now), 1f / 60f, now)
            }
            return result.low
        }
        assertTrue(steady(1000f) > steady(100f))
        assertTrue(steady(100f) > steady(10f))
    }

    @Test fun repeatedCaptureTimestampDoesNotFillTheFourAudioReportHistory() {
        val policy = BackgroundMotionPolicy()
        val sample = frame(1_000_000f)
        repeat(20) { policy.update(sample, 1f / 60f, (it + 1L) * 16_666_667L) }
        assertEquals(AmBackgroundEnvelope.curve(.4f), policy.update(sample, 0f, 340_000_000L).low, .000001f)
    }

    @Test fun staleFutureAndStoppedCaptureClearAllPreviousEnergy() {
        for (bad in listOf(BackgroundAudioFrame.SILENT, frame(timestamp = 999_999_999L), frame(timestamp = 1L))) {
            val policy = BackgroundMotionPolicy()
            repeat(4) { index -> policy.update(frame(1_000_000f, 600_000_000L + index), 1f / 60f, 600_000_000L + index) }
            assertEquals(zero, policy.update(bad, 1f / 60f, 600_000_010L))
        }
    }

    @Test fun outOfOrderReportsCannotReplaceANewerCapture() {
        val policy = BackgroundMotionPolicy()
        val first = policy.update(frame(timestamp = 100L), 1f / 60f, 100L)
        assertEquals(first, policy.update(frame(1_000_000f, 50L), 0f, 110L))
    }

    @Test fun resetRemovesTrackHistoryAndPeakHold() {
        val policy = BackgroundMotionPolicy()
        repeat(4) { index -> policy.update(frame(1_000_000f, index + 1L), 1f / 60f, index + 1L) }
        policy.reset()
        assertEquals(BackgroundMotionPolicy().update(frame(), 1f / 60f, 1L), policy.update(frame(), 1f / 60f, 1L))
    }

    @Test fun coalescedCallbacksPreserveFourAudioReportsAndOverlappingSnapshotsDeduplicate() {
        val reports = (1L..4L).map { frame(100f * it, it) }
        val sequential = BackgroundMotionPolicy()
        reports.forEach { sequential.update(it, 0f, 4L) }
        val batched = BackgroundMotionPolicy()
        val snapshot = reports.last().copy(history = reports)
        batched.update(snapshot, 0f, 4L)
        assertEquals(sequential.update(reports.last(), 1f / 60f, 4L), batched.update(snapshot, 1f / 60f, 4L))
        assertEquals(sequential.update(reports.last(), 1f / 60f, 4L), batched.update(snapshot, 1f / 60f, 4L))
    }

    @Test fun twentyHzReportShiftsSingleFifoSlotMatchingIos27ProcessAudioTapCadence() {
        val policy = BackgroundMotionPolicy(AmBackgroundEnvelope.DEFAULT_TICKS_PER_SECOND)
        policy.update(frame(1f, 50_000_000L), 0f, 50_000_000L)
        // One 50ms beat report shifts exactly one FIFO slot (weight 0.4), matching iOS 27's
        // 23.44 Hz (2048-sample / 42.67 ms) MPCProcessAudioTap callback into the 4-slot FIFO.
        val afterOneReport = policy.update(frame(1_000_000f, 100_000_000L), 1f / 60f, 100_000_000L)
        assertEquals(AmBackgroundEnvelope.curve(0.2f), afterOneReport.low, 0.00001f)
    }

    @Test fun promotionBehindLyricsCadenceSeparatesBeatsCleanerThanSixtyHz() {
        fun beatTrough(ticksPerSecond: Double): Float {
            val policy = BackgroundMotionPolicy(ticksPerSecond)
            var minTrough = 1f
            // 120 BPM = 500ms period (10 reports at 20 Hz): kick on slot 0..1, off-beat on 2..9.
            for (cycle in 0 until 6) {
                for (step in 0 until 10) {
                    val now = ((cycle * 10 + step) + 1L) * 50_000_000L
                    val isKick = step < 2
                    val report = BackgroundAudioFrame(
                        low = if (isKick) 0.78f else 0.16f,
                        mid = if (isKick) 0.18f else 0.74f,
                        high = 0.04f,
                        level = if (isKick) 900_000f else 180_000f,
                        timestampNanos = now,
                    )
                    val out = policy.update(report, 0.05f, now)
                    if (cycle >= 2 && step == 9) minTrough = minOf(minTrough, out.low)
                }
            }
            return minTrough
        }
        val promoTrough = beatTrough(AmBackgroundEnvelope.PROMOTION_TICKS_PER_SECOND)
        val sixtyTrough = beatTrough(AmBackgroundEnvelope.DEFAULT_TICKS_PER_SECOND)
        assertTrue("120 Hz ProMotion trough ($promoTrough) should recover lower than 60 Hz ($sixtyTrough)", promoTrough < sixtyTrough - 0.10f)
    }
}
