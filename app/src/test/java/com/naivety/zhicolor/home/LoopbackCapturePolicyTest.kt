package com.naivety.zhicolor.home

import com.naivety.zhicolor.advanced.BackgroundAudioFramePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopbackCapturePolicyTest {
    @Test
    fun startupGuardActivatesImmediatelyOnSignalAndToleratesSubsequentPauses() {
        val guard = LoopbackStartupGuard()
        assertEquals(LoopbackStartupGuard.Result.WAITING, guard.observe(0f, 0.043f, 60))
        assertEquals(LoopbackStartupGuard.Result.ACTIVE, guard.observe(0.12f, 0.043f, 60))
        repeat(100) {
            assertEquals(LoopbackStartupGuard.Result.ACTIVE, guard.observe(0f, 0.043f, 60))
        }
    }

    @Test
    fun startupGuardFallsBackAfterSustainedNonMutedDigitalSilence() {
        val guard = LoopbackStartupGuard()
        repeat(58) {
            assertEquals(LoopbackStartupGuard.Result.WAITING, guard.observe(0f, 0.043f, 60))
        }
        assertEquals(
            LoopbackStartupGuard.Result.FALLBACK_TO_VISUALIZER,
            guard.observe(0f, 0.043f, 60),
        )
        assertEquals(
            LoopbackStartupGuard.Result.FALLBACK_TO_VISUALIZER,
            guard.observe(0.5f, 0.043f, 60),
        )
        guard.reset()
        assertEquals(LoopbackStartupGuard.Result.WAITING, guard.observe(0f, 0.043f, 60))
    }

    @Test
    fun startupGuardNeverTriggersFallbackWhenMutedOrDtInvalid() {
        val guard = LoopbackStartupGuard()
        repeat(200) {
            assertEquals(LoopbackStartupGuard.Result.WAITING, guard.observe(0f, 0.043f, 0))
        }
        for (dt in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            repeat(50) {
                assertEquals(LoopbackStartupGuard.Result.WAITING, guard.observe(0f, dt, 60))
            }
        }
        assertEquals(LoopbackStartupGuard.Result.WAITING, guard.observe(0f, 0.043f, 60))
    }

    @Test
    fun latencyPolicyMatchesMeasuredRouteDelaysAndFallsBackCleanly() {
        for (lowLatencyDevice in listOf(2, 3, 4, 11, 22)) {
            assertEquals(0L, AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(lowLatencyDevice, 38))
            assertEquals(0L, AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(lowLatencyDevice, null))
        }
        assertEquals(
            135L,
            AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(2, 250),
        )
        assertEquals(
            103L,
            AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(
                AudioLatencyCompensationPolicy.DEVICE_TYPE_BLUETOOTH_A2DP,
                218,
            ),
        )
        assertEquals(
            AudioLatencyCompensationPolicy.MAX_COMPENSATION_DELAY_MS.toLong(),
            AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(
                AudioLatencyCompensationPolicy.DEVICE_TYPE_BLUETOOTH_A2DP,
                638,
            ),
        )
        assertEquals(
            105L,
            AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(
                AudioLatencyCompensationPolicy.DEVICE_TYPE_BLUETOOTH_A2DP,
                38,
            ),
        )
        assertEquals(
            105L,
            AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(
                AudioLatencyCompensationPolicy.DEVICE_TYPE_BLUETOOTH_A2DP,
                null,
            ),
        )
        for (bleDevice in listOf(
            AudioLatencyCompensationPolicy.DEVICE_TYPE_BLE_HEADSET,
            AudioLatencyCompensationPolicy.DEVICE_TYPE_BLE_SPEAKER,
            AudioLatencyCompensationPolicy.DEVICE_TYPE_BLE_BROADCAST,
        )) {
            assertEquals(25L, AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(bleDevice, null))
            assertEquals(65L, AudioLatencyCompensationPolicy.resolveLoopbackDelayMs(bleDevice, 180))
        }
    }

    @Test
    fun delayedQueueReleasesInFifoOrderAndPassesFreshnessPolicyAtMaxDelay() {
        val queue = DelayedAudioFrameQueue<BackgroundAudioFrame>()
        val motion = BackgroundMotionPolicy()
        val capturedAt = 1_000_000_000L
        val delayMs = 450L
        val raw = BackgroundAudioFrame(0.85f, 0.12f, 0.03f, 800_000f, capturedAt, true)

        queue.enqueue(capturedAt, delayMs, raw)
        assertEquals(1, queue.size)
        assertTrue(queue.drainReady(capturedAt + 400_000_000L).isEmpty())
        assertEquals(50L, queue.nextDueDelayMillis(capturedAt + 400_000_000L))

        val deliveryNow = capturedAt + 450_000_000L
        val ready = queue.drainReady(deliveryNow)
        assertEquals(1, ready.size)
        assertTrue(queue.isEmpty)
        assertNull(queue.nextDueDelayMillis(deliveryNow))

        val aligned = ready[0].payload.copy(timestampNanos = ready[0].alignedTimestampNanos)
        val validated = BackgroundAudioFramePolicy.freshOrSilent(aligned, deliveryNow)
        assertEquals(aligned, validated)
        val power = motion.update(validated, 1f / 60f, deliveryNow)
        assertTrue("450ms phase-aligned frame must produce positive beat power", power.low > 0f)
    }

    @Test
    fun delayedQueuePreservesMonotonicityOnDelayShrinkCapsCapacityAndClearsOnPause() {
        val queue = DelayedAudioFrameQueue<Int>(maxBufferedFrames = 4)
        queue.enqueue(1_000_000_000L, 450L, 1)
        queue.enqueue(1_042_000_000L, 100L, 2)
        val ready = queue.drainReady(2_000_000_000L)
        assertEquals(listOf(1, 2), ready.map { it.payload })
        assertTrue(ready[1].alignedTimestampNanos > ready[0].alignedTimestampNanos)
        assertTrue(ready[1].alignedTimestampNanos <= 2_000_000_000L)

        for (i in 1..6) {
            queue.enqueue(2_000_000_000L + i * 42_000_000L, 100L, i)
        }
        assertEquals(4, queue.size)
        assertFalse(queue.isEmpty)

        queue.clear()
        assertTrue(queue.isEmpty)
        assertEquals(0, queue.size)
        assertNull(queue.nextDueDelayMillis(3_000_000_000L))
        assertTrue(queue.drainReady(3_000_000_000L).isEmpty())
    }
}
