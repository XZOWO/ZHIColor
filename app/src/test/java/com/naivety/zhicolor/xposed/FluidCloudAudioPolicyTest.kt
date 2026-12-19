package com.naivety.zhicolor.xposed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FluidCloudAudioPolicyTest {
    @Test
    fun detectsColorOsVoiceprintJsonAndRejectsUnrelatedLottieJson() {
        val voiceprint30 = """{"v":"5.7.4","fr":30,"ip":0,"op":105,"w":72,"h":72,"nm":"音频动画json-dark-加速30帧","layers":[${"x".repeat(1200)}]}"""
        val voiceprint15 = """{"v":"5.7.4","fr":15,"ip":0,"op":105,"w":72,"h":72,"nm":"音频动画json-dark-加速15帧","layers":[${"x".repeat(1200)}]}"""
        val voiceprintFallback = """{"v":"5.7.4","w":72,"h":72,"layers":["Shape Layer 7","Shape Layer 12","${"x".repeat(1200)}"]}"""
        val unrelated = """{"v":"5.7.4","w":72,"h":72,"nm":"play_pause_icon","layers":["Shape Layer 1","${"x".repeat(1200)}"]}"""

        assertTrue(FluidCloudAudioPolicy.isVoiceprintLottie(voiceprint30))
        assertTrue(FluidCloudAudioPolicy.isVoiceprintLottie(voiceprint15))
        assertTrue(FluidCloudAudioPolicy.isVoiceprintLottie(voiceprintFallback))
        assertFalse(FluidCloudAudioPolicy.isVoiceprintLottie(unrelated))
        assertFalse(FluidCloudAudioPolicy.isVoiceprintLottie(null))
        assertFalse(FluidCloudAudioPolicy.isVoiceprintLottie("""{"nm":"音频动画json"}"""))
    }

    @Test
    fun nativePlayingAndCaptureGatesRequireEnabledInteractiveVisibleAndPlaying() {
        assertTrue(FluidCloudAudioPolicy.isNativePlaying(shouldPlayCount = -1, blocked = false, visible = true))
        assertFalse(FluidCloudAudioPolicy.isNativePlaying(shouldPlayCount = 0, blocked = false, visible = true))
        assertFalse(FluidCloudAudioPolicy.isNativePlaying(shouldPlayCount = -1, blocked = true, visible = true))
        assertFalse(FluidCloudAudioPolicy.isNativePlaying(shouldPlayCount = -1, blocked = false, visible = false))

        assertTrue(FluidCloudAudioPolicy.shouldCapture(enabled = true, interactive = true, anyViewActiveAndPlaying = true))
        assertFalse(FluidCloudAudioPolicy.shouldCapture(enabled = false, interactive = true, anyViewActiveAndPlaying = true))
        assertFalse(FluidCloudAudioPolicy.shouldCapture(enabled = true, interactive = false, anyViewActiveAndPlaying = true))
        assertFalse(FluidCloudAudioPolicy.shouldCapture(enabled = true, interactive = true, anyViewActiveAndPlaying = false))
    }

    @Test
    fun zeroAudioProducesStrictlyZeroBarsWithoutFabricatedMotion() {
        val out = FloatArray(FluidCloudAudioPolicy.BAR_COUNT) { 0.5f }
        FluidCloudAudioPolicy.mapBandsToSixBars(List(48) { 0f }, 0f, out)
        assertTrue(out.all { it == 0f })

        FluidCloudAudioPolicy.mapBandsToSixBars(emptyList(), 0.9f, out)
        assertTrue(out.all { it == 0f })
    }

    @Test
    fun bassMidAndTrebleImpulsesDriveDistinctBars() {
        val bassBands = MutableList(48) { if (it in 1..4) 0.9f else 0f }
        val midBands = MutableList(48) { if (it in 15..18) 0.9f else 0f }
        val trebleBands = MutableList(48) { if (it in 41..46) 0.9f else 0f }

        val bassOut = FloatArray(FluidCloudAudioPolicy.BAR_COUNT)
        val midOut = FloatArray(FluidCloudAudioPolicy.BAR_COUNT)
        val trebleOut = FloatArray(FluidCloudAudioPolicy.BAR_COUNT)

        FluidCloudAudioPolicy.mapBandsToSixBars(bassBands, 0.7f, bassOut)
        FluidCloudAudioPolicy.mapBandsToSixBars(midBands, 0.7f, midOut)
        FluidCloudAudioPolicy.mapBandsToSixBars(trebleBands, 0.7f, trebleOut)

        assertTrue(bassOut[0] > bassOut[2] && bassOut[0] > bassOut[5])
        assertTrue(midOut[2] > midOut[0] && midOut[2] > midOut[5])
        assertTrue(trebleOut[5] > trebleOut[2] && trebleOut[5] > trebleOut[0])
        assertTrue(listOf(bassOut, midOut, trebleOut).all { arr -> arr.all { it.isFinite() && it in 0f..1f } })
    }

    @Test
    fun animatorAttacksQuicklyDecaysSmoothlyAndSettlesToZero() {
        val animator = FluidCloudAudioPolicy.FluidCloudBarAnimator()
        val activeBands = List(48) { 0.8f }
        animator.setTarget(activeBands, 0.8f)
        repeat(3) { assertTrue(animator.step(1f / 60f)) }
        repeat(3) { animator.step(1f / 60f) }
        assertTrue(animator.levels.all { it > 0.4f })

        animator.clearTarget()
        var steps = 0
        while (animator.step(1f / 60f) && steps < 200) {
            steps++
        }
        assertTrue(steps in 10 until 200)
        assertFalse(animator.step(1f / 60f))
        assertTrue(animator.levels.all { it == 0f })
    }

    @Test
    fun normalizedColorOsBarGeometryStaysWithinUnitSquareAndNonOverlapping() {
        assertEquals(FluidCloudAudioPolicy.BAR_COUNT, FluidCloudAudioPolicy.BAR_CENTER_X.size)
        for (i in 0 until FluidCloudAudioPolicy.BAR_COUNT) {
            val halfW = FluidCloudAudioPolicy.BAR_WIDTH * 0.5f
            val cx = FluidCloudAudioPolicy.BAR_CENTER_X[i]
            assertTrue(cx - halfW >= 0f)
            assertTrue(cx + halfW <= 1f)
            if (i + 1 < FluidCloudAudioPolicy.BAR_COUNT) {
                assertTrue(FluidCloudAudioPolicy.BAR_CENTER_X[i + 1] - cx > FluidCloudAudioPolicy.BAR_WIDTH)
            }
        }
        assertEquals(FluidCloudAudioPolicy.BAR_MIN_HEIGHT, FluidCloudAudioPolicy.barHeightFraction(0f), 1e-6f)
        assertEquals(FluidCloudAudioPolicy.BAR_MAX_HEIGHT, FluidCloudAudioPolicy.barHeightFraction(1f), 1e-6f)
        assertTrue(FluidCloudAudioPolicy.BAR_CENTER_Y - FluidCloudAudioPolicy.BAR_MAX_HEIGHT * 0.5f >= 0f)
        assertTrue(FluidCloudAudioPolicy.BAR_CENTER_Y + FluidCloudAudioPolicy.BAR_MAX_HEIGHT * 0.5f <= 1f)
    }

    @Test
    fun adaptiveHeadroomReachesFullHeightOnAccentsWhileKeepingQuietPassagesGentle() {
        fun tiltedFrame(bass: Float): List<Float> = List(48) { idx ->
            when (idx) {
                in 0..5 -> bass
                in 6..11 -> bass * 0.76f
                in 12..18 -> bass * 0.62f
                in 19..26 -> bass * 0.50f
                in 27..35 -> bass * 0.40f
                else -> bass * 0.32f
            }
        }

        val animator = FluidCloudAudioPolicy.FluidCloudBarAnimator()

        // Alternating beat/off-beat PLK110 playback (~1.5s) keeps off-beat bars below clipping (< 0.96).
        repeat(30) { idx ->
            val level = if (idx % 4 == 0) 0.60f else 0.48f
            animator.setTarget(tiltedFrame(level), 0.54f)
            repeat(3) { animator.step(1f / 60f) }
        }
        val steadyBass = animator.levels[0]
        assertTrue("steadyBass=$steadyBass", steadyBass in 0.78f..0.96f)

        // A real musical accent above the recent baseline cleanly reaches full bar height (>= 0.98).
        animator.setTarget(tiltedFrame(0.72f), 0.65f)
        repeat(3) { animator.step(1f / 60f) }
        assertTrue("accentBass=${animator.levels[0]}", animator.levels[0] >= 0.98f)

        // Sustained louder chorus adapts reference upward so steady 0.85 stays unclipped while 0.98 still peaks.
        repeat(40) {
            animator.setTarget(tiltedFrame(0.88f), 0.78f)
            repeat(3) { animator.step(1f / 60f) }
        }
        animator.setTarget(tiltedFrame(0.85f), 0.76f)
        repeat(4) { animator.step(1f / 60f) }
        assertTrue("loudSteady=${animator.levels[0]}", animator.levels[0] <= 0.98f)

        animator.setTarget(tiltedFrame(0.98f), 0.82f)
        repeat(4) { animator.step(1f / 60f) }
        assertTrue("loudPeak=${animator.levels[0]}", animator.levels[0] >= 0.99f)

        // Quiet passage drops to a gentle height (<= 0.55) and clearTarget settles smoothly to zero.
        val quietOut = FloatArray(FluidCloudAudioPolicy.BAR_COUNT)
        FluidCloudAudioPolicy.mapBandsToSixBars(tiltedFrame(0.18f), 0.25f, quietOut)
        assertTrue("quietMax=${quietOut.max()}", quietOut.max() <= 0.55f)

        animator.clearTarget()
        var steps = 0
        while (animator.step(1f / 60f) && steps < 200) {
            steps++
        }
        assertFalse(animator.step(1f / 60f))
        assertTrue(animator.levels.all { it == 0f })
    }

    @Test
    fun graceConstantsAndStopResetPolicyFollowVisibilityAndInteractivity() {
        assertEquals(280L, FluidCloudAudioPolicy.TRANSIENT_STOP_GRACE_MS)
        assertEquals(280L, FluidCloudAudioPolicy.PLAYBACK_LOSS_GRACE_MS)
        assertFalse(
            FluidCloudAudioPolicy.shouldResetImmediatelyOnStop(
                interactive = true,
                hasVisibleTargets = true,
            ),
        )
        assertTrue(
            FluidCloudAudioPolicy.shouldResetImmediatelyOnStop(
                interactive = false,
                hasVisibleTargets = true,
            ),
        )
        assertTrue(
            FluidCloudAudioPolicy.shouldResetImmediatelyOnStop(
                interactive = true,
                hasVisibleTargets = false,
            ),
        )
    }

    @Test
    fun animatorConvergesOnConstantInputAndUsesMonotonicElapsedTimeAcrossPausedGaps() {
        val animator = FluidCloudAudioPolicy.FluidCloudBarAnimator()
        val steadyBands = List(48) { idx -> if (idx % 2 == 0) 0.65f else 0.35f }
        animator.setTarget(steadyBands, 0.6f, nowMs = 1_000L)
        assertTrue(animator.needsAnimation())

        var steps = 0
        while (animator.step(1f / 60f) && steps < 60) {
            steps++
        }
        assertTrue("Expected convergence within 1s, steps=$steps", steps in 1 until 60)
        assertFalse(animator.step(1f / 60f))
        assertFalse(animator.lastStepChanged)
        assertFalse(animator.needsAnimation())

        // Comparing continuous 16ms stepping vs paused-gap target updates using nowMs.
        val continuous = FluidCloudAudioPolicy.FluidCloudBarAnimator()
        val gapped = FluidCloudAudioPolicy.FluidCloudBarAnimator()
        var clockMs = 10_000L
        val loud = List(48) { 0.9f }
        continuous.setTarget(loud, 0.8f, nowMs = clockMs)
        gapped.setTarget(loud, 0.8f, nowMs = clockMs)
        repeat(5) {
            clockMs += 100L
            continuous.setTarget(loud, 0.8f, nowMs = clockMs)
            repeat(6) { continuous.step(1f / 60f) }
            gapped.setTarget(loud, 0.8f, nowMs = clockMs)
        }
        repeat(30) {
            continuous.step(1f / 60f)
            gapped.step(1f / 60f)
        }
        for (i in 0 until FluidCloudAudioPolicy.BAR_COUNT) {
            assertEquals(continuous.levels[i], gapped.levels[i], 0.005f)
        }
    }
}
