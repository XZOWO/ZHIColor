package com.naivety.zhicolor.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContourAnimationGateTest {
    @Test
    fun firstTargetAppearanceDefersThenEntersLive() {
        val gate = ContourAnimationGate()
        assertEquals(ContourAnimationGate.State.IDLE, gate.currentState())

        val d0 = gate.evaluate(
            nowMs = 1_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = true,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, d0.state)
        assertFalse(d0.justEnteredLive)
        assertTrue(gate.isDeferred())

        val d1 = gate.evaluate(
            nowMs = 1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS - 10L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, d1.state)
        assertFalse(d1.justEnteredLive)

        val d2 = gate.evaluate(
            nowMs = 1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, d2.state)
        assertTrue(d2.justEnteredLive)
        assertFalse(gate.isDeferred())
    }

    @Test
    fun continuousGeometryMotionHoldsDeferringUntilMotionSettles() {
        val gate = ContourAnimationGate()
        gate.evaluate(1_000L, hasVisibleTargets = true, newlyAppearedSurface = true, targetMotionDetected = false)
        val live = gate.evaluate(
            1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, live.state)

        val moving1 = gate.evaluate(
            2_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = true,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, moving1.state)
        assertTrue(moving1.justEnteredDeferring)

        val moving2 = gate.evaluate(
            2_100L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = true,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, moving2.state)
        assertFalse(moving2.justEnteredDeferring)

        val stillTooEarly = gate.evaluate(
            2_100L + ContourAnimationGate.FALLBACK_MOTION_SETTLE_MS - 1L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, stillTooEarly.state)

        val settled = gate.evaluate(
            2_100L + ContourAnimationGate.FALLBACK_MOTION_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, settled.state)
        assertTrue(settled.justEnteredLive)
    }

    @Test
    fun systemTransitionBeginAndEndDropLiveAndDeferThroughPostEnd() {
        val gate = ContourAnimationGate()
        gate.evaluate(1_000L, hasVisibleTargets = true, newlyAppearedSurface = true, targetMotionDetected = false)
        gate.evaluate(
            1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, gate.currentState())

        gate.onSystemTransitionBegin(tokenId = 42, nowMs = 2_000L)
        assertEquals(ContourAnimationGate.State.DEFERRING, gate.currentState())

        val midCuj = gate.evaluate(
            2_600L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, midCuj.state)

        gate.onSystemTransitionEnd(tokenId = 42, nowMs = 2_700L)
        val rightAfterEnd = gate.evaluate(
            2_700L + ContourAnimationGate.FALLBACK_POST_END_SETTLE_MS - 1L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, rightAfterEnd.state)

        val resumed = gate.evaluate(
            2_700L + ContourAnimationGate.FALLBACK_POST_END_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, resumed.state)
        assertTrue(resumed.justEnteredLive)
    }

    @Test
    fun unmatchedSystemTransitionBeginExpiresAtMaxHold() {
        val gate = ContourAnimationGate()
        gate.evaluate(1_000L, hasVisibleTargets = true, newlyAppearedSurface = true, targetMotionDetected = false)
        gate.evaluate(
            1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )

        gate.onSystemTransitionBegin(tokenId = 99, nowMs = 3_000L)
        val beforeMax = gate.evaluate(
            3_000L + ContourAnimationGate.CUJ_MAX_HOLD_MS - 10L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, beforeMax.state)

        val atMax = gate.evaluate(
            3_000L + ContourAnimationGate.CUJ_MAX_HOLD_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, atMax.state)
        assertTrue(atMax.justEnteredLive)
    }

    @Test
    fun windowTransitionAndResetDeferForWindowSettleDuration() {
        val gate = ContourAnimationGate()
        gate.evaluate(1_000L, hasVisibleTargets = true, newlyAppearedSurface = true, targetMotionDetected = false)
        gate.evaluate(
            1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )

        gate.onWindowTransition(nowMs = 2_000L)
        assertEquals(ContourAnimationGate.State.DEFERRING, gate.currentState())
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            gate.evaluate(
                2_000L + ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS - 1L,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
            ).state,
        )
        assertEquals(
            ContourAnimationGate.State.LIVE,
            gate.evaluate(
                2_000L + ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
            ).state,
        )

        gate.reset(nowMs = 4_000L, deferMs = ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS)
        assertEquals(ContourAnimationGate.State.DEFERRING, gate.currentState())
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            gate.evaluate(
                4_016L,
                hasVisibleTargets = true,
                newlyAppearedSurface = true,
                targetMotionDetected = false,
            ).state,
        )
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            gate.evaluate(
                4_000L + ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS - 1L,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
            ).state,
        )
        assertEquals(
            ContourAnimationGate.State.LIVE,
            gate.evaluate(
                4_000L + ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
            ).state,
        )
    }

    @Test
    fun losingVisibleTargetsEntersIdleAndReappearingRestartsAppearSettle() {
        val gate = ContourAnimationGate()
        gate.evaluate(1_000L, hasVisibleTargets = true, newlyAppearedSurface = true, targetMotionDetected = false)
        gate.evaluate(
            1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )

        val idle = gate.evaluate(
            2_000L,
            hasVisibleTargets = false,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.IDLE, idle.state)

        val reappear = gate.evaluate(
            3_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, reappear.state)
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            gate.evaluate(
                3_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS - 5L,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
            ).state,
        )
        val liveAgain = gate.evaluate(
            3_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, liveAgain.state)
        assertTrue(liveAgain.justEnteredLive)
    }

    @Test
    fun mixViewGeometryHashIgnoresSubpixelJitterAndDetectsRealMotion() {
        val base = ContourAnimationGate.mixViewGeometryHash(
            acc = 17L,
            left = 10,
            top = 20,
            width = 400,
            height = 200,
            scrollX = 0,
            scrollY = 0,
            translationX = 0.0f,
            translationY = 0.0f,
            scaleX = 1.0f,
            scaleY = 1.0f,
            rotation = 0.0f,
            alpha = 1.0f,
        )
        val subpixelJitter = ContourAnimationGate.mixViewGeometryHash(
            acc = 17L,
            left = 10,
            top = 20,
            width = 400,
            height = 200,
            scrollX = 0,
            scrollY = 0,
            translationX = 0.1f,
            translationY = -0.1f,
            scaleX = 1.001f,
            scaleY = 0.999f,
            rotation = 0.05f,
            alpha = 0.999f,
        )
        assertEquals(base, subpixelJitter)

        val translated = ContourAnimationGate.mixViewGeometryHash(
            17L, 10, 20, 400, 200, 0, 0, 2.0f, 0.0f, 1.0f, 1.0f, 0.0f, 1.0f,
        )
        val scaled = ContourAnimationGate.mixViewGeometryHash(
            17L, 10, 20, 400, 200, 0, 0, 0.0f, 0.0f, 1.02f, 1.0f, 0.0f, 1.0f,
        )
        val rotated = ContourAnimationGate.mixViewGeometryHash(
            17L, 10, 20, 400, 200, 0, 0, 0.0f, 0.0f, 1.0f, 1.0f, 2.0f, 1.0f,
        )
        val faded = ContourAnimationGate.mixViewGeometryHash(
            17L, 10, 20, 400, 200, 0, 0, 0.0f, 0.0f, 1.0f, 1.0f, 0.0f, 0.98f,
        )
        assertNotEquals(base, translated)
        assertNotEquals(base, scaled)
        assertNotEquals(base, rotated)
        assertNotEquals(base, faded)
    }

    @Test
    fun resolveDelayMsStrictlyPrioritizesActualSystemDurationsOverFallback() {
        val active = ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = 140L,
            windowAnimationMs = 450L,
            systemResourceMs = 400L,
            fallbackMs = ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS,
            scale = 2.0f,
        )
        assertEquals(ContourAnimationGate.DurationSource.ACTIVE_ANIMATION, active.source)
        assertEquals(140L, active.delayMs)

        val windowAnim = ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = null,
            windowAnimationMs = 280L,
            systemResourceMs = 400L,
            fallbackMs = ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS,
            scale = 1.0f,
        )
        assertEquals(ContourAnimationGate.DurationSource.WINDOW_ANIMATION, windowAnim.source)
        assertEquals(280L, windowAnim.delayMs)

        val sysRes = ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = 0L,
            windowAnimationMs = null,
            systemResourceMs = 400L,
            fallbackMs = ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS,
            scale = 1.0f,
        )
        assertEquals(ContourAnimationGate.DurationSource.SYSTEM_RESOURCE, sysRes.source)
        assertEquals(400L, sysRes.delayMs)

        val fallback = ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = null,
            windowAnimationMs = -1L,
            systemResourceMs = 0L,
            fallbackMs = ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS,
            scale = 1.0f,
        )
        assertEquals(ContourAnimationGate.DurationSource.FALLBACK, fallback.source)
        assertEquals(ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS, fallback.delayMs)
    }

    @Test
    fun scaleDurationAndResolveDelayMsRespectScaleMultipliersAndClamps() {
        assertEquals(0L, ContourAnimationGate.scaleDuration(400L, 0.0f))
        assertEquals(200L, ContourAnimationGate.scaleDuration(400L, 0.5f))
        assertEquals(800L, ContourAnimationGate.scaleDuration(400L, 2.0f))
        assertEquals(
            ContourAnimationGate.MAX_RESOLVED_DELAY_MS,
            ContourAnimationGate.scaleDuration(2_000L, 5.0f),
        )

        val disabled = ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = null,
            windowAnimationMs = 300L,
            systemResourceMs = 400L,
            fallbackMs = 380L,
            scale = 0.0f,
        )
        assertEquals(ContourAnimationGate.DurationSource.WINDOW_ANIMATION, disabled.source)
        assertEquals(0L, disabled.delayMs)

        val halved = ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = null,
            windowAnimationMs = 300L,
            systemResourceMs = 400L,
            fallbackMs = 380L,
            scale = 0.5f,
        )
        assertEquals(150L, halved.delayMs)

        val doubled = ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = null,
            windowAnimationMs = 300L,
            systemResourceMs = 400L,
            fallbackMs = 380L,
            scale = 2.0f,
        )
        assertEquals(600L, doubled.delayMs)
    }

    @Test
    fun evaluateHonorsShortAndLongActualAppearAndMotionDurations() {
        val shortGate = ContourAnimationGate()
        shortGate.evaluate(
            nowMs = 1_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = true,
            targetMotionDetected = false,
            appearDeferMs = 120L,
        )
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            shortGate.evaluate(
                nowMs = 1_119L,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
                appearDeferMs = 0L,
            ).state,
        )
        val shortLive = shortGate.evaluate(
            nowMs = 1_120L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
            appearDeferMs = 0L,
        )
        assertEquals(ContourAnimationGate.State.LIVE, shortLive.state)
        assertTrue(shortLive.justEnteredLive)

        val longGate = ContourAnimationGate()
        longGate.evaluate(
            nowMs = 2_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = true,
            targetMotionDetected = false,
            appearDeferMs = 600L,
        )
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            longGate.evaluate(
                nowMs = 2_599L,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
                appearDeferMs = 0L,
            ).state,
        )
        val longLive = longGate.evaluate(
            nowMs = 2_600L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
            appearDeferMs = 0L,
        )
        assertEquals(ContourAnimationGate.State.LIVE, longLive.state)
        assertTrue(longLive.justEnteredLive)
    }

    @Test
    fun activeRunningAnimationHoldsDeferringUntilFinishedPlusPostEnd() {
        val gate = ContourAnimationGate()
        gate.evaluate(
            nowMs = 1_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = true,
            targetMotionDetected = false,
            appearDeferMs = 100L,
        )
        gate.evaluate(
            nowMs = 1_100L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
            appearDeferMs = 0L,
        )
        assertEquals(ContourAnimationGate.State.LIVE, gate.currentState())

        val started = gate.evaluate(
            nowMs = 2_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
            hasActiveRunningAnimation = true,
            postEndSettleMs = 48L,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, started.state)
        assertTrue(started.justEnteredDeferring)

        val stillRunning = gate.evaluate(
            nowMs = 4_000L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
            hasActiveRunningAnimation = true,
            postEndSettleMs = 48L,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, stillRunning.state)

        val finishedEarly = gate.evaluate(
            nowMs = 4_050L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
            hasActiveRunningAnimation = false,
            postEndSettleMs = 48L,
        )
        assertEquals(ContourAnimationGate.State.DEFERRING, finishedEarly.state)

        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            gate.evaluate(
                nowMs = 4_097L,
                hasVisibleTargets = true,
                newlyAppearedSurface = false,
                targetMotionDetected = false,
                hasActiveRunningAnimation = false,
                postEndSettleMs = 48L,
            ).state,
        )
        val liveAfterPostEnd = gate.evaluate(
            nowMs = 4_098L,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
            hasActiveRunningAnimation = false,
            postEndSettleMs = 48L,
        )
        assertEquals(ContourAnimationGate.State.LIVE, liveAfterPostEnd.state)
        assertTrue(liveAfterPostEnd.justEnteredLive)
    }

    @Test
    fun computeMaxHoldMsAndMotionSettleScaleSafely() {
        assertEquals(ContourAnimationGate.CUJ_MAX_HOLD_MS, ContourAnimationGate.computeMaxHoldMs(0.0f))
        assertEquals(ContourAnimationGate.CUJ_MAX_HOLD_MS, ContourAnimationGate.computeMaxHoldMs(0.5f))
        assertEquals(3_000L, ContourAnimationGate.computeMaxHoldMs(2.0f))
        assertEquals(ContourAnimationGate.MAX_SCALED_HOLD_MS, ContourAnimationGate.computeMaxHoldMs(5.0f))

        assertEquals(0L, ContourAnimationGate.resolveMotionSettleMs(200L, 0.0f))
        assertEquals(150L, ContourAnimationGate.resolveMotionSettleMs(200L, 1.0f))
        assertEquals(75L, ContourAnimationGate.resolveMotionSettleMs(200L, 0.5f))
        assertEquals(260L, ContourAnimationGate.resolveMotionSettleMs(200L, 2.0f))
        assertEquals(160L, ContourAnimationGate.resolveMotionSettleMs(null, 1.0f))
    }

    @Test
    fun mergedAndAbortedTransitionTokensAndTouchDragWorkAsExpected() {
        val gate = ContourAnimationGate()
        gate.evaluate(1_000L, hasVisibleTargets = true, newlyAppearedSurface = true, targetMotionDetected = false)
        gate.evaluate(
            1_000L + ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            hasVisibleTargets = true,
            newlyAppearedSurface = false,
            targetMotionDetected = false,
        )
        assertEquals(ContourAnimationGate.State.LIVE, gate.currentState())

        // Merged transition retires merged token once playing token ends.
        gate.onSystemTransitionBegin(tokenId = 10, nowMs = 2_000L, postEndSettleMs = 48L)
        gate.onSystemTransitionBegin(tokenId = 11, nowMs = 2_020L, postEndSettleMs = 48L)
        gate.onSystemTransitionMerged(playingTokenId = 10, mergedTokenId = 11, nowMs = 2_040L, postEndSettleMs = 48L)
        gate.onSystemTransitionEnd(tokenId = 10, nowMs = 2_100L, postEndSettleMs = 48L)
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            gate.evaluate(2_147L, true, false, false, postEndSettleMs = 48L).state,
        )
        assertEquals(
            ContourAnimationGate.State.LIVE,
            gate.evaluate(2_148L, true, false, false, postEndSettleMs = 48L).state,
        )

        // Aborted transition immediately frees its token and settles after postEndSettleMs.
        gate.onSystemTransitionBegin(tokenId = 12, nowMs = 3_000L, postEndSettleMs = 48L)
        gate.onSystemTransitionAborted(tokenId = 12, nowMs = 3_020L, postEndSettleMs = 48L)
        assertEquals(
            ContourAnimationGate.State.LIVE,
            gate.evaluate(3_068L, true, false, false, postEndSettleMs = 48L).state,
        )

        // Active touch drag defers LIVE -> DEFERRING until settle expires.
        gate.onActiveTouchDrag(nowMs = 4_000L, settleMs = 150L)
        assertEquals(ContourAnimationGate.State.DEFERRING, gate.currentState())
        assertEquals(150L, gate.nextDeferWakeDelayMs(nowMs = 4_000L))
        assertEquals(
            ContourAnimationGate.State.DEFERRING,
            gate.evaluate(4_149L, true, false, false).state,
        )
        assertEquals(
            ContourAnimationGate.State.LIVE,
            gate.evaluate(4_150L, true, false, false).state,
        )
    }

    @Test
    fun stationaryQuiescenceTrackerSleepsAfterHoldAndWakesOnlyOnRealTilt() {
        val tracker = ContourAnimationGate.StationaryQuiescenceTracker(sleepAfterMs = 1_200L)
        assertFalse(tracker.isSleeping())

        // Changing params keeps tracker awake.
        assertFalse(tracker.onLiveStep(1_000L, true, false, false, 0f, 0f, 0f, 1f))
        // Resume blending or reset fade keeps tracker awake even if params temporarily match.
        assertFalse(tracker.onLiveStep(2_500L, false, true, false, 0f, 0f, 0f, 1f))
        assertFalse(tracker.onLiveStep(4_000L, false, false, true, 0f, 0f, 0f, 1f))

        // Unchanged for < 1200ms remains awake; >= 1200ms enters sleep and parks quat.
        assertFalse(tracker.onLiveStep(5_000L, false, false, false, 0f, 0f, 0f, 1f))
        assertFalse(tracker.onLiveStep(6_199L, false, false, false, 0f, 0f, 0f, 1f))
        assertFalse(tracker.isSleeping())
        assertTrue(tracker.onLiveStep(6_200L, false, false, false, 0f, 0f, 0f, 1f))
        assertTrue(tracker.isSleeping())

        // Tiny sub-0.2 deg jitter must not wake from sleep.
        val tinyHalfRad = Math.toRadians(0.1).toFloat()
        assertFalse(
            tracker.shouldWakeOnSensorSample(
                kotlin.math.sin(tinyHalfRad),
                0.0f,
                0.0f,
                kotlin.math.cos(tinyHalfRad),
            ),
        )
        // Antipodal sign flip (-q) represents the same orientation and must not wake.
        assertFalse(tracker.shouldWakeOnSensorSample(0f, 0f, 0f, -1f))

        // Real 2.0 deg tilt wakes immediately.
        val tiltHalfRad = Math.toRadians(1.0).toFloat()
        assertTrue(
            tracker.shouldWakeOnSensorSample(
                kotlin.math.sin(tiltHalfRad),
                0.0f,
                0.0f,
                kotlin.math.cos(tiltHalfRad),
            ),
        )

        tracker.reset()
        assertFalse(tracker.isSleeping())
    }
}
