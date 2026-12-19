package com.naivety.zhicolor.ui.components.background

import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class AmbientFlowArtworkTest {

    @Test
    fun lightAndDarkTrackKeysAreDistinct() {
        assertNotEquals(
            AmbientFlowArtwork.trackKey(systemDark = false),
            AmbientFlowArtwork.trackKey(systemDark = true),
        )
    }

    @Test
    fun lightAmbientFlowHasChromaticSpreadAndResolvesToLightBackdropPolarity() {
        val size = 64
        val pixels = AmbientFlowArtwork.generatePixels(size, size, dark = false)
        assertTrue("Ambient light texture must not be flat white", hasColorVariation(pixels))

        val estimated = AdaptiveAccentPolicy.estimateBackdropLuminanceFromCover(
            pixels,
            size,
            size,
            systemDark = false,
        )
        assertTrue(
            "Light ambient flow should keep bright card luminance (${estimated.cardLuminance})",
            estimated.cardLuminance > AdaptiveAccentPolicy.BACKDROP_DARK_INITIAL_LUMINANCE,
        )
        assertFalse(
            "Light ambient flow should resolve to light UI polarity",
            AdaptiveAccentPolicy.resolveEffectiveDark(
                systemDark = false,
                artworkActive = true,
                snapshot = estimated,
                previousDark = null,
            ),
        )
    }

    @Test
    fun darkAmbientFlowHasChromaticSpreadAndResolvesToDarkBackdropPolarity() {
        val size = 64
        val pixels = AmbientFlowArtwork.generatePixels(size, size, dark = true)
        assertTrue("Ambient dark texture must not be flat black", hasColorVariation(pixels))

        val estimated = AdaptiveAccentPolicy.estimateBackdropLuminanceFromCover(
            pixels,
            size,
            size,
            systemDark = true,
        )
        assertTrue(
            "Dark ambient flow should stay in dark luminance range (${estimated.cardLuminance})",
            estimated.cardLuminance < 0.25f,
        )
        assertTrue(
            "Dark ambient flow should resolve to dark UI polarity",
            AdaptiveAccentPolicy.resolveEffectiveDark(
                systemDark = true,
                artworkActive = true,
                snapshot = estimated,
                previousDark = null,
            ),
        )
    }

    private fun hasColorVariation(pixels: IntArray): Boolean {
        var minR = 255
        var maxR = 0
        var minG = 255
        var maxG = 0
        var minB = 255
        var maxB = 0
        var chromaticPixels = 0
        for (argb in pixels) {
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            minR = min(minR, r); maxR = max(maxR, r)
            minG = min(minG, g); maxG = max(maxG, g)
            minB = min(minB, b); maxB = max(maxB, b)
            if (max(r, max(g, b)) - min(r, min(g, b)) >= 24) {
                chromaticPixels++
            }
        }
        val spread = max(maxR - minR, max(maxG - minG, maxB - minB))
        return spread >= 32 && chromaticPixels >= pixels.size / 3
    }
}
