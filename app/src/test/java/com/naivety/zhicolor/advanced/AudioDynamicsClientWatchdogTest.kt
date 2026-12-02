package com.naivety.zhicolor.advanced

import com.naivety.zhicolor.home.AmBackgroundEnvelope
import com.naivety.zhicolor.home.BackgroundAudioFrame
import com.naivety.zhicolor.home.BackgroundMotionPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioDynamicsClientWatchdogTest {
    @Test
    fun healthyStreamingTriggersNeitherWakeNorQuiet() {
        val action = AudioDynamicsClient.watchdogAction(
            nowMs = 1_050L,
            lastRealFrameAtMs = 1_000L,
            lastWakeAtMs = 500L,
        )
        assertFalse(action.shouldWake)
        assertFalse(action.shouldEmitQuiet)
    }

    @Test
    fun stalledServiceTriggersWakeAt200MsBeforeSmoothQuietAt350Ms() {
        val wakeOnly = AudioDynamicsClient.watchdogAction(
            nowMs = 1_200L,
            lastRealFrameAtMs = 1_000L,
            lastWakeAtMs = 500L,
        )
        assertTrue("200ms stall should wake bound service immediately", wakeOnly.shouldWake)
        assertFalse("200ms transient stall should not yet force quiet frames", wakeOnly.shouldEmitQuiet)

        val wakeThrottledAndQuiet = AudioDynamicsClient.watchdogAction(
            nowMs = 1_350L,
            lastRealFrameAtMs = 1_000L,
            lastWakeAtMs = 1_200L,
        )
        assertFalse("wake should throttle for 200ms after previous attempt", wakeThrottledAndQuiet.shouldWake)
        assertTrue("350ms stall should emit smooth quiet before 500ms hard reset", wakeThrottledAndQuiet.shouldEmitQuiet)
    }

    @Test
    fun repeatedQuietTicksDecaySmoothlyWithoutHittingFiveHundredMsHardReset() {
        val policy = BackgroundMotionPolicy(AmBackgroundEnvelope.PROMOTION_TICKS_PER_SECOND)
        var nowMs = 1_000L
        repeat(10) {
            nowMs += 50L
            val frame = BackgroundAudioFrame(0.85f, 0.12f, 0.03f, 600_000f, nowMs * 1_000_000L)
            policy.update(frame, 0.05f, nowMs * 1_000_000L)
        }
        val lastRealAtMs = nowMs
        var lastWakeAtMs = nowMs
        var latestFrame = BackgroundAudioFrame(0.85f, 0.12f, 0.03f, 600_000f, lastRealAtMs * 1_000_000L)
        var prevLow = policy.update(latestFrame, 0f, lastRealAtMs * 1_000_000L).low
        assertTrue("precondition: active bass energy should be high, was $prevLow", prevLow > 0.7f)

        // Simulate 1.2s of stalled real audio while watchdog runs every 150ms and renderer draws every 16.7ms.
        var maxSingleFrameDrop = 0f
        var nextWatchdogMs = lastRealAtMs + AudioDynamicsClient.STALE_CHECK_MS
        repeat(72) { step ->
            val currentMs = lastRealAtMs + ((step + 1) * 16.6667).toLong()
            if (currentMs >= nextWatchdogMs) {
                val action = AudioDynamicsClient.watchdogAction(currentMs, lastRealAtMs, lastWakeAtMs)
                if (action.shouldWake) lastWakeAtMs = currentMs
                if (action.shouldEmitQuiet) {
                    latestFrame = BackgroundAudioFrame.SILENT.copy(timestampNanos = currentMs * 1_000_000L)
                }
                nextWatchdogMs += AudioDynamicsClient.STALE_CHECK_MS
            }
            val currentLow = policy.update(latestFrame, 1f / 60f, currentMs * 1_000_000L).low
            maxSingleFrameDrop = maxOf(maxSingleFrameDrop, prevLow - currentLow)
            prevLow = currentLow
        }
        assertTrue("smooth decay must never hard-snap low in a single frame, maxDrop=$maxSingleFrameDrop", maxSingleFrameDrop < 0.15f)
        assertTrue("envelope should smoothly decay near zero after 1.2s, remaining=$prevLow", prevLow < 0.12f)
    }
}
