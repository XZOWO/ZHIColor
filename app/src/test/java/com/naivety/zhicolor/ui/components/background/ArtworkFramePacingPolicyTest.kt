package com.naivety.zhicolor.ui.components.background

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkFramePacingPolicyTest {
    @Test
    fun usesDisplayRateDuringTransitionWaveAnd30FpsDuringAmbientDrift() {
        val transitionSum = (1L..3L).sumOf { frame ->
            ArtworkFramePacingPolicy.frameDelayMillis(frame, 0.5f)
        }
        assertEquals(50L, transitionSum)
        assertEquals(17L, ArtworkFramePacingPolicy.frameDelayMillis(1L, 0f))
        assertEquals(16L, ArtworkFramePacingPolicy.frameDelayMillis(3L, 0.999f))

        val steadySum = (1L..3L).sumOf { frame ->
            ArtworkFramePacingPolicy.frameDelayMillis(frame, 1f)
        }
        assertEquals(100L, steadySum)
        assertEquals(33L, ArtworkFramePacingPolicy.frameDelayMillis(1L, 1f))
        assertEquals(34L, ArtworkFramePacingPolicy.frameDelayMillis(3L, 1f))

        val activeAudioSum = (1L..3L).sumOf { frame ->
            ArtworkFramePacingPolicy.frameDelayMillis(frame, 1f, activeAudioMotion = true)
        }
        assertEquals(50L, activeAudioSum)
        assertEquals(17L, ArtworkFramePacingPolicy.frameDelayMillis(1L, 1f, activeAudioMotion = true))
        assertEquals(16L, ArtworkFramePacingPolicy.frameDelayMillis(3L, 1f, activeAudioMotion = true))
    }

    @Test
    fun stopsLoopOnlyWhenAmbientTransitionSettledAndInactive() {
        assertTrue(ArtworkFramePacingPolicy.shouldContinue(playing = true, reducedMotion = false, transition = 1f))
        assertTrue(ArtworkFramePacingPolicy.shouldContinue(playing = false, reducedMotion = false, transition = 0.4f))
        assertFalse(ArtworkFramePacingPolicy.shouldContinue(playing = false, reducedMotion = false, transition = 1f))
        assertTrue(
            ArtworkFramePacingPolicy.shouldContinue(
                playing = false,
                reducedMotion = false,
                transition = 1f,
                audioEnergyActive = true,
            ),
        )
        assertFalse(
            ArtworkFramePacingPolicy.shouldContinue(
                playing = false,
                reducedMotion = true,
                transition = 1f,
                audioEnergyActive = true,
            ),
        )
        assertFalse(ArtworkFramePacingPolicy.shouldContinue(playing = true, reducedMotion = true, transition = 1f))
        assertTrue(ArtworkFramePacingPolicy.shouldContinue(playing = false, reducedMotion = true, transition = 0.2f))
    }

    @Test
    fun thermalThrottleStepsTransitionAndAudioMotionDownToSteady30Fps() {
        assertFalse(ArtworkFramePacingPolicy.shouldThrottleForThermalStatus(0))
        assertFalse(ArtworkFramePacingPolicy.shouldThrottleForThermalStatus(1))
        assertTrue(ArtworkFramePacingPolicy.shouldThrottleForThermalStatus(2))
        assertTrue(ArtworkFramePacingPolicy.shouldThrottleForThermalStatus(4))

        val normalAudio = (1L..3L).sumOf { frame ->
            ArtworkFramePacingPolicy.frameDelayMillis(frame, 1f, activeAudioMotion = true, thermalThrottle = false)
        }
        assertEquals(50L, normalAudio)

        val throttledAudio = (1L..3L).sumOf { frame ->
            ArtworkFramePacingPolicy.frameDelayMillis(frame, 1f, activeAudioMotion = true, thermalThrottle = true)
        }
        assertEquals(100L, throttledAudio)

        val throttledTransition = (1L..3L).sumOf { frame ->
            ArtworkFramePacingPolicy.frameDelayMillis(frame, 0.5f, activeAudioMotion = false, thermalThrottle = true)
        }
        assertEquals(100L, throttledTransition)
    }
}
