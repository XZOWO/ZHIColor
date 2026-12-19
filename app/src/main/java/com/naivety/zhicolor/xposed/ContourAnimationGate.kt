package com.naivety.zhicolor.xposed

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure-JVM state machine that keeps contour highlights static during actual system/view
 * animation lifecycles and transitions cleanly into live 30 Hz gyro updates only once
 * system transitions and animations finish.
 *
 * Accessed strictly on the main UI thread in [ContourGlowHighlightHook].
 */
internal class ContourAnimationGate {
    enum class State {
        IDLE,
        DEFERRING,
        LIVE,
    }

    enum class DurationSource {
        ACTIVE_ANIMATION,
        WINDOW_ANIMATION,
        SYSTEM_RESOURCE,
        FALLBACK,
    }

    data class ResolvedDelay(
        val delayMs: Long,
        val source: DurationSource,
    )

    data class GateDecision(
        val state: State,
        val justEnteredLive: Boolean,
        val justEnteredDeferring: Boolean,
    )

    private val activeTokens = LinkedHashMap<Int, Long>()
    private var deferUntilMs: Long = 0L
    private var hadVisibleTargets: Boolean = false
    private var wasRunningExplicitAnimation: Boolean = false
    private var state: State = State.IDLE

    fun currentState(): State = state

    fun isDeferred(): Boolean = state == State.DEFERRING

    fun reset(nowMs: Long, deferMs: Long = 0L) {
        activeTokens.clear()
        hadVisibleTargets = false
        wasRunningExplicitAnimation = false
        if (deferMs > 0L) {
            deferUntilMs = maxOf(deferUntilMs, nowMs + deferMs)
            state = State.DEFERRING
        } else {
            deferUntilMs = 0L
            state = State.IDLE
        }
    }

    fun onSystemTransitionBegin(
        tokenId: Int,
        nowMs: Long,
        postEndSettleMs: Long = FALLBACK_POST_END_SETTLE_MS,
    ) {
        activeTokens[tokenId] = nowMs
        if (postEndSettleMs > 0L) {
            deferUntilMs = maxOf(deferUntilMs, nowMs + postEndSettleMs)
        }
        if (state == State.LIVE) {
            state = State.DEFERRING
        }
    }

    fun onSystemTransitionEnd(
        tokenId: Int,
        nowMs: Long,
        postEndSettleMs: Long = FALLBACK_POST_END_SETTLE_MS,
    ) {
        activeTokens.remove(tokenId)
        if (postEndSettleMs > 0L) {
            deferUntilMs = maxOf(deferUntilMs, nowMs + postEndSettleMs)
        }
    }

    fun onSystemTransitionAborted(
        tokenId: Int,
        nowMs: Long,
        postEndSettleMs: Long = FALLBACK_POST_END_SETTLE_MS,
    ) {
        onSystemTransitionEnd(tokenId, nowMs, postEndSettleMs)
    }

    fun onSystemTransitionMerged(
        playingTokenId: Int,
        mergedTokenId: Int,
        nowMs: Long,
        postEndSettleMs: Long = FALLBACK_POST_END_SETTLE_MS,
    ) {
        activeTokens.remove(mergedTokenId)
        if (!activeTokens.containsKey(playingTokenId)) {
            activeTokens[playingTokenId] = nowMs
        }
        if (postEndSettleMs > 0L) {
            deferUntilMs = maxOf(deferUntilMs, nowMs + postEndSettleMs)
        }
        if (state == State.LIVE) {
            state = State.DEFERRING
        }
    }

    fun onActiveTouchDrag(
        nowMs: Long,
        settleMs: Long = FALLBACK_MOTION_SETTLE_MS,
    ) {
        onTimedAnimation(nowMs, settleMs)
    }

    fun nextDeferWakeDelayMs(
        nowMs: Long,
        hasActiveRunningAnimation: Boolean = false,
        maxHoldMs: Long = CUJ_MAX_HOLD_MS,
    ): Long {
        if (state != State.DEFERRING) return 0L
        val timerRem = (deferUntilMs - nowMs).coerceAtLeast(0L)
        if (activeTokens.isEmpty() && !hasActiveRunningAnimation) {
            return timerRem.coerceAtLeast(16L)
        }
        var checkMs = if (hasActiveRunningAnimation) 64L else 250L
        if (activeTokens.isNotEmpty()) {
            var minTokenRem = maxHoldMs
            for (startMs in activeTokens.values) {
                val rem = ((startMs + maxHoldMs) - nowMs).coerceAtLeast(16L)
                if (rem < minTokenRem) {
                    minTokenRem = rem
                }
            }
            checkMs = minOf(checkMs, minTokenRem)
        }
        return maxOf(timerRem, checkMs).coerceAtLeast(16L)
    }

    /**
     * Tracks stationary intervals during LIVE mode so the frame loop can stop completely once
     * light output remains unchanged for [sleepAfterMs], waking immediately on real tilt motion.
     */
    class StationaryQuiescenceTracker(
        private val sleepAfterMs: Long = ContourHighlightMath.STATIONARY_SLEEP_AFTER_MS,
    ) {
        private val stateLock = Any()
        private var stationarySinceMs = 0L
        @Volatile private var sleeping = false
        private var parkedQx = 0.0f
        private var parkedQy = 0.0f
        private var parkedQz = 0.0f
        private var parkedQw = 1.0f

        fun isSleeping(): Boolean = sleeping

        fun reset() {
            synchronized(stateLock) {
                stationarySinceMs = 0L
                sleeping = false
            }
        }

        fun onLiveStep(
            nowMs: Long,
            paramsChanged: Boolean,
            resumeBlending: Boolean,
            resetFading: Boolean,
            sampleQx: Float,
            sampleQy: Float,
            sampleQz: Float,
            sampleQw: Float,
        ): Boolean {
            if (paramsChanged || resumeBlending || resetFading) {
                synchronized(stateLock) {
                    stationarySinceMs = 0L
                    sleeping = false
                }
                return false
            }
            if (sleeping) return true
            synchronized(stateLock) {
                if (stationarySinceMs == 0L || nowMs < stationarySinceMs) {
                    stationarySinceMs = nowMs
                    return false
                }
                if (nowMs - stationarySinceMs < sleepAfterMs) {
                    return false
                }
                parkedQx = sampleQx
                parkedQy = sampleQy
                parkedQz = sampleQz
                parkedQw = sampleQw
                sleeping = true
                return true
            }
        }

        fun shouldWakeOnSensorSample(
            sampleQx: Float,
            sampleQy: Float,
            sampleQz: Float,
            sampleQw: Float,
            dotEpsilon: Float = ContourHighlightMath.SENSOR_WAKE_DOT_EPSILON,
        ): Boolean {
            if (!sleeping) return false
            synchronized(stateLock) {
                if (!sleeping) return false
                return ContourHighlightMath.shouldWakeFromParkedQuat(
                    parkedX = parkedQx,
                    parkedY = parkedQy,
                    parkedZ = parkedQz,
                    parkedW = parkedQw,
                    sampleX = sampleQx,
                    sampleY = sampleQy,
                    sampleZ = sampleQz,
                    sampleW = sampleQw,
                    dotEpsilon = dotEpsilon,
                )
            }
        }
    }

    fun onTimedAnimation(nowMs: Long, durationMs: Long) {
        if (durationMs <= 0L) return
        deferUntilMs = maxOf(deferUntilMs, nowMs + durationMs)
        if (state == State.LIVE) {
            state = State.DEFERRING
        }
    }

    fun onWindowTransition(
        nowMs: Long,
        durationMs: Long = FALLBACK_WINDOW_TRANSITION_MS,
    ) {
        onTimedAnimation(nowMs, durationMs)
    }

    fun onSurfaceAppeared(
        nowMs: Long,
        durationMs: Long = FALLBACK_APPEAR_SETTLE_MS,
    ) {
        onTimedAnimation(nowMs, durationMs)
    }

    fun evaluate(
        nowMs: Long,
        hasVisibleTargets: Boolean,
        newlyAppearedSurface: Boolean,
        targetMotionDetected: Boolean,
        hasActiveRunningAnimation: Boolean = false,
        appearDeferMs: Long = FALLBACK_APPEAR_SETTLE_MS,
        motionSettleMs: Long = FALLBACK_MOTION_SETTLE_MS,
        postEndSettleMs: Long = FALLBACK_POST_END_SETTLE_MS,
        maxHoldMs: Long = CUJ_MAX_HOLD_MS,
    ): GateDecision {
        if (activeTokens.isNotEmpty()) {
            val iter = activeTokens.entries.iterator()
            while (iter.hasNext()) {
                val startMs = iter.next().value
                if (nowMs < startMs || nowMs - startMs >= maxHoldMs) {
                    iter.remove()
                }
            }
        }

        if (!hasVisibleTargets) {
            hadVisibleTargets = false
            wasRunningExplicitAnimation = false
            state = State.IDLE
            return GateDecision(
                state = State.IDLE,
                justEnteredLive = false,
                justEnteredDeferring = false,
            )
        }

        if ((!hadVisibleTargets || newlyAppearedSurface) && appearDeferMs > 0L) {
            deferUntilMs = maxOf(deferUntilMs, nowMs + appearDeferMs)
        }
        hadVisibleTargets = true

        if (targetMotionDetected && motionSettleMs > 0L) {
            deferUntilMs = maxOf(deferUntilMs, nowMs + motionSettleMs)
        }

        if (wasRunningExplicitAnimation && !hasActiveRunningAnimation && postEndSettleMs > 0L) {
            deferUntilMs = maxOf(deferUntilMs, nowMs + postEndSettleMs)
        }
        wasRunningExplicitAnimation = hasActiveRunningAnimation

        val prevState = state
        val nextState = if (
            activeTokens.isNotEmpty() ||
            hasActiveRunningAnimation ||
            nowMs < deferUntilMs
        ) {
            State.DEFERRING
        } else {
            State.LIVE
        }
        val justEnteredLive = prevState != State.LIVE && nextState == State.LIVE
        val justEnteredDeferring = prevState == State.LIVE && nextState == State.DEFERRING
        state = nextState
        return GateDecision(
            state = nextState,
            justEnteredLive = justEnteredLive,
            justEnteredDeferring = justEnteredDeferring,
        )
    }

    companion object {
        const val FALLBACK_APPEAR_SETTLE_MS = 340L
        const val FALLBACK_WINDOW_TRANSITION_MS = 380L
        const val FALLBACK_MOTION_SETTLE_MS = 160L
        const val FALLBACK_POST_END_SETTLE_MS = 48L
        const val CUJ_MAX_HOLD_MS = 1500L
        const val MAX_RESOLVED_DELAY_MS = 2500L
        const val MAX_SCALED_HOLD_MS = 5000L
        const val RESUME_BLEND_SEC = 0.22f

        fun scaleDuration(
            rawDurationMs: Long,
            scale: Float,
            maxMs: Long = MAX_RESOLVED_DELAY_MS,
        ): Long {
            if (rawDurationMs <= 0L || !scale.isFinite() || scale <= 0.0f) return 0L
            return (rawDurationMs.toDouble() * scale.toDouble())
                .roundToLong()
                .coerceIn(0L, maxMs)
        }

        fun resolveDelayMs(
            activeAnimationMs: Long?,
            windowAnimationMs: Long?,
            systemResourceMs: Long?,
            fallbackMs: Long,
            scale: Float,
            maxMs: Long = MAX_RESOLVED_DELAY_MS,
        ): ResolvedDelay {
            if (activeAnimationMs != null && activeAnimationMs > 0L) {
                return ResolvedDelay(
                    delayMs = activeAnimationMs.coerceAtMost(maxMs),
                    source = DurationSource.ACTIVE_ANIMATION,
                )
            }
            if (windowAnimationMs != null && windowAnimationMs > 0L) {
                return ResolvedDelay(
                    delayMs = scaleDuration(windowAnimationMs, scale, maxMs),
                    source = DurationSource.WINDOW_ANIMATION,
                )
            }
            if (systemResourceMs != null && systemResourceMs > 0L) {
                return ResolvedDelay(
                    delayMs = scaleDuration(systemResourceMs, scale, maxMs),
                    source = DurationSource.SYSTEM_RESOURCE,
                )
            }
            return ResolvedDelay(
                delayMs = scaleDuration(fallbackMs, scale, maxMs),
                source = DurationSource.FALLBACK,
            )
        }

        fun resolveMotionSettleMs(shortAnimTimeMs: Long?, scale: Float): Long {
            if (!scale.isFinite() || scale <= 0.0f) return 0L
            val base = if (shortAnimTimeMs != null && shortAnimTimeMs > 0L) {
                (shortAnimTimeMs * 0.75f).roundToLong()
            } else {
                FALLBACK_MOTION_SETTLE_MS
            }
            return scaleDuration(base, scale, maxMs = 260L).coerceAtLeast(48L)
        }

        fun computeMaxHoldMs(scale: Float): Long {
            if (!scale.isFinite() || scale <= 0.0f) return CUJ_MAX_HOLD_MS
            return (CUJ_MAX_HOLD_MS.toDouble() * scale.coerceAtLeast(1.0f).toDouble())
                .roundToLong()
                .coerceIn(CUJ_MAX_HOLD_MS, MAX_SCALED_HOLD_MS)
        }

        fun mixViewGeometryHash(
            acc: Long,
            left: Int,
            top: Int,
            width: Int,
            height: Int,
            scrollX: Int,
            scrollY: Int,
            translationX: Float,
            translationY: Float,
            scaleX: Float,
            scaleY: Float,
            rotation: Float,
            alpha: Float,
        ): Long {
            var h = acc
            h = h * 31L + left
            h = h * 31L + top
            h = h * 31L + width
            h = h * 31L + height
            h = h * 31L + scrollX
            h = h * 31L + scrollY
            h = h * 31L + safeRound(translationX)
            h = h * 31L + safeRound(translationY)
            h = h * 31L + safeRound(scaleX * 200.0f)
            h = h * 31L + safeRound(scaleY * 200.0f)
            h = h * 31L + safeRound(rotation * 2.0f)
            h = h * 31L + safeRound(alpha * 100.0f)
            return h
        }

        private fun safeRound(value: Float): Int =
            if (value.isFinite()) value.roundToInt() else 0
    }
}
