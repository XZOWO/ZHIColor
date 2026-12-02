package com.naivety.zhicolor.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumSpectrumMotionTest {
    @Test fun displayPreservesUpstreamAmplitudesWithoutAnotherGainStage() {
        assertEquals(48, AlbumSpectrumMotion.BAND_COUNT)
        for (energy in listOf(0f, 0.005f, 0.03f, 0.1f, 0.3f, 0.6f, 1f)) {
            assertEquals(energy, AlbumSpectrumMotion.spectrumStrength(energy), 0f)
        }
    }

    @Test fun percussionRespondsWithinOneFrameInsteadOfSlowlySwelling() {
        assertTrue(AlbumSpectrumMotion.stepBand(0f, 1f, 1f / 60f) > 0.74f)
        assertTrue(AlbumSpectrumMotion.stepBand(0f, 1f, 0.034f) > 0.94f)
    }

    @Test fun spectrumReleaseLeavesRoomForTheNextBeat() {
        val after = AlbumSpectrumMotion.stepBand(1f, 0f, 0.25f)
        assertTrue(after < 0.1f)
        assertTrue(after > 0f)
    }

    @Test fun steadyLevelsConvergeWithoutFlippingTheirRelativeStrength() {
        var quiet = 0f
        var loud = 0f
        repeat(60) {
            quiet = AlbumSpectrumMotion.stepBand(quiet, 0.2f, 1f / 60f)
            loud = AlbumSpectrumMotion.stepBand(loud, 0.8f, 1f / 60f)
            assertTrue(loud >= quiet)
        }
        assertEquals(0.2f, quiet, 0.00001f)
        assertEquals(0.8f, loud, 0.00001f)
        assertEquals(4f, loud / quiet, 0.00001f)
    }

    @Test fun envelopesAreIndependentOfRefreshRate() {
        fun decay(fps: Int): Float {
            var band = 1f
            repeat(fps) {
                band = AlbumSpectrumMotion.stepBand(band, 0f, 1f / fps)
            }
            return band
        }
        val reference = decay(60)
        for (fps in listOf(30, 90, 120)) {
            assertEquals(reference, decay(fps), 0.00001f)
        }
    }

    @Test fun silenceNeverCreatesMotionOrMinimumEnergy() {
        repeat(120) {
            assertEquals(0f, AlbumSpectrumMotion.stepBand(0f, 0f, 1f / 60f), 0f)
        }
    }

    @Test fun invalidInputsDoNotPoisonTheAnimationState() {
        for (invalid in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertEquals(0f, AlbumSpectrumMotion.spectrumStrength(invalid), 0f)
            assertTrue(AlbumSpectrumMotion.stepBand(invalid, 0.5f, 0.016f).isFinite())
        }
        assertEquals(0f, AlbumSpectrumMotion.spectrumStrength(-1f), 0f)
        assertEquals(1f, AlbumSpectrumMotion.spectrumStrength(2f), 0f)
        assertEquals(0.5f, AlbumSpectrumMotion.stepBand(0.5f, 1f, -1f), 0f)
    }
}
