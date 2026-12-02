package com.naivety.zhicolor.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveAccentPolicyTest {
    @Test
    fun neutralFallbackUsesMonochromePaletteAndZeroHardcodedBlue() {
        val darkNeutral = AdaptiveAccentPolicy.neutral(isDark = true)
        val lightNeutral = AdaptiveAccentPolicy.neutral(isDark = false)

        assertFalse(darkNeutral.isChromatic)
        assertFalse(lightNeutral.isChromatic)
        assertTrue(isNearlyNeutral(darkNeutral.accent))
        assertTrue(isNearlyNeutral(lightNeutral.accent))
        assertNotEquals(0xFF3482FF.toInt(), darkNeutral.accent)
        assertNotEquals(0xFF277AF7.toInt(), lightNeutral.accent)
        assertNotEquals(0xFF0088FF.toInt(), lightNeutral.accentText)
        assertTrue(AdaptiveAccentPolicy.contrastRatio(darkNeutral.onAccent, darkNeutral.accent) >= 4.5f)
        assertTrue(AdaptiveAccentPolicy.contrastRatio(lightNeutral.onAccent, lightNeutral.accent) >= 4.5f)
    }

    @Test
    fun grayscaleOrTransparentArtworkFallsBackToNeutralPalette() {
        val grayPixels = IntArray(64) { idx ->
            val v = 40 + (idx % 10) * 18
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val transparentPixels = IntArray(64) { 0x00FF0000 }

        assertFalse(AdaptiveAccentPolicy.fromPixels(grayPixels, isDark = true).isChromatic)
        assertFalse(AdaptiveAccentPolicy.fromPixels(grayPixels, isDark = false).isChromatic)
        assertFalse(AdaptiveAccentPolicy.fromPixels(transparentPixels, isDark = true).isChromatic)
    }

    @Test
    fun extractsDistinctChromaticHuesWithAccessibleContrastAcrossDarkAndLightModes() {
        val covers = listOf(
            "red" to 0xFFD93829.toInt(),
            "gold" to 0xFFE8B931.toInt(),
            "green" to 0xFF28A85B.toInt(),
            "cyan" to 0xFF22B8CF.toInt(),
            "purple" to 0xFF9C4DCC.toInt(),
        )

        val darkSurface = 0xFF1C1D20.toInt()
        val lightSurface = 0xFFEFEFF2.toInt()
        val hsl = FloatArray(3)
        val expectedHueCenters = mapOf(
            "red" to 5f,
            "gold" to 45f,
            "green" to 144f,
            "cyan" to 188f,
            "purple" to 277f,
        )

        for ((name, color) in covers) {
            val pixels = IntArray(100) { color }
            val darkPalette = AdaptiveAccentPolicy.fromPixels(pixels, isDark = true)
            val lightPalette = AdaptiveAccentPolicy.fromPixels(pixels, isDark = false)

            assertTrue("$name should be chromatic", darkPalette.isChromatic && lightPalette.isChromatic)
            AdaptiveAccentPolicy.rgbToHsl(darkPalette.accent, hsl)
            val expectedHue = expectedHueCenters.getValue(name)
            val diff = minCircularDiff(hsl[0], expectedHue)
            assertTrue("$name hue=${hsl[0]} expected~$expectedHue", diff <= 12f)

            val darkTextContrast = AdaptiveAccentPolicy.contrastRatio(darkPalette.accentText, darkSurface)
            val lightTextContrast = AdaptiveAccentPolicy.contrastRatio(lightPalette.accentText, lightSurface)
            assertTrue("$name dark accentText contrast=$darkTextContrast", darkTextContrast >= 4.5f)
            assertTrue("$name light accentText contrast=$lightTextContrast", lightTextContrast >= 4.5f)

            val darkOnAccentContrast = AdaptiveAccentPolicy.contrastRatio(darkPalette.onAccent, darkPalette.accent)
            val lightOnAccentContrast = AdaptiveAccentPolicy.contrastRatio(lightPalette.onAccent, lightPalette.accent)
            assertTrue("$name dark onAccent contrast=$darkOnAccentContrast", darkOnAccentContrast >= 3.2f)
            assertTrue("$name light onAccent contrast=$lightOnAccentContrast", lightOnAccentContrast >= 3.2f)
        }
    }

    private fun isNearlyNeutral(argb: Int): Boolean {
        val hsl = FloatArray(3)
        AdaptiveAccentPolicy.rgbToHsl(argb, hsl)
        return hsl[1] <= 0.25f
    }

    private fun minCircularDiff(a: Float, b: Float): Float {
        val raw = kotlin.math.abs(a - b) % 360f
        return kotlin.math.min(raw, 360f - raw)
    }

    @Test
    fun harmonizedInactiveTrackTintsTowardChromaticAccentAndPreservesNeutralFallback() {
        val chromaticDark = AdaptiveAccentPolicy.fromChromaticHue(10f, 0.9f, isDark = true)
        val neutralDark = AdaptiveAccentPolicy.neutral(isDark = true)

        val tintedArtworkDark = AdaptiveAccentPolicy.harmonizedInactiveTrackArgb(
            isDark = true,
            artworkActive = true,
            palette = chromaticDark,
        )
        val staticNeutralDark = AdaptiveAccentPolicy.harmonizedInactiveTrackArgb(
            isDark = true,
            artworkActive = false,
            palette = neutralDark,
        )

        assertEquals(0xA8, (tintedArtworkDark ushr 24) and 0xFF)
        assertEquals(0xE6, (staticNeutralDark ushr 24) and 0xFF)
        val redCh = (tintedArtworkDark ushr 16) and 0xFF
        val blueCh = tintedArtworkDark and 0xFF
        assertTrue("Expected warm tint shift ($redCh > $blueCh)", redCh > blueCh)
        assertNotEquals(tintedArtworkDark and 0x00FFFFFF, staticNeutralDark and 0x00FFFFFF)
    }

    @Test
    fun opticalGlowCalibrationPreservesTone80OnDarkAndBalancesLightTheme() {
        val tone80Violet = 0xFFB8A2FA.toInt()
        val darkGlow = AdaptiveAccentPolicy.resolveOpticalGlowArgb(tone80Violet, 0xFFFFFFFF.toInt(), isDark = true)
        val lightGlow = AdaptiveAccentPolicy.resolveOpticalGlowArgb(tone80Violet, 0xFF393E47.toInt(), isDark = false)
        assertEquals(tone80Violet, darkGlow)

        val hsl = FloatArray(3)
        AdaptiveAccentPolicy.rgbToHsl(lightGlow, hsl)
        assertTrue("Light optical glow keeps moderate legible lightness: ${hsl[2]}", hsl[2] in 0.30f..0.55f)
        assertEquals(0xFFE4E7ED.toInt(), AdaptiveAccentPolicy.neutral(isDark = true).glowColor)
    }

    @Test
    fun backdropLuminanceSwitchesSystemLightThemeToDarkForDarkAndRichCoversAndPreservesZones() {
        val w = 10
        val h = 20
        val darkCover = IntArray(w * h) { 0xFF101318.toInt() }
        val saturatedBlueCover = IntArray(w * h) { 0xFF0E4D92.toInt() }
        val brightWhiteCover = IntArray(w * h) { 0xFFF7F8FA.toInt() }

        val darkSnap = AdaptiveAccentPolicy.estimateBackdropLuminanceFromCover(darkCover, w, h, systemDark = false)
        val blueSnap = AdaptiveAccentPolicy.estimateBackdropLuminanceFromCover(saturatedBlueCover, w, h, systemDark = false)
        val whiteSnap = AdaptiveAccentPolicy.estimateBackdropLuminanceFromCover(brightWhiteCover, w, h, systemDark = false)

        assertTrue(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = true, snapshot = darkSnap))
        assertTrue(AdaptiveAccentPolicy.resolveZoneDark(systemDark = false, artworkActive = true, zoneLuminance = darkSnap.headerLuminance))
        assertTrue(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = true, snapshot = blueSnap))
        assertTrue(AdaptiveAccentPolicy.resolveZoneDark(systemDark = false, artworkActive = true, zoneLuminance = blueSnap.headerLuminance))
        assertFalse(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = true, snapshot = whiteSnap))
        assertFalse(AdaptiveAccentPolicy.resolveZoneDark(systemDark = false, artworkActive = true, zoneLuminance = whiteSnap.headerLuminance))

        // Vertically split backdrop: dark top header band + bright card center, and inverse.
        val darkTopBrightBody = BackdropLuminanceSnapshot(headerLuminance = 0.12f, cardLuminance = 0.65f, overallLuminance = 0.55f)
        assertTrue(AdaptiveAccentPolicy.resolveZoneDark(systemDark = false, artworkActive = true, zoneLuminance = darkTopBrightBody.headerLuminance))
        assertFalse(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = true, snapshot = darkTopBrightBody))

        val brightTopDarkBody = BackdropLuminanceSnapshot(headerLuminance = 0.72f, cardLuminance = 0.14f, overallLuminance = 0.22f)
        assertFalse(AdaptiveAccentPolicy.resolveZoneDark(systemDark = false, artworkActive = true, zoneLuminance = brightTopDarkBody.headerLuminance))
        assertTrue(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = true, snapshot = brightTopDarkBody))

        // Hysteresis prevents flicker inside 0.29..0.35 deadband.
        val deadbandSnap = BackdropLuminanceSnapshot(headerLuminance = 0.32f, cardLuminance = 0.32f, overallLuminance = 0.32f)
        assertTrue(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = true, snapshot = deadbandSnap, previousDark = true))
        assertFalse(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = true, snapshot = deadbandSnap, previousDark = false))

        // Inactive artwork strictly follows systemDark.
        assertFalse(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = false, artworkActive = false, snapshot = darkSnap))
        assertTrue(AdaptiveAccentPolicy.resolveEffectiveDark(systemDark = true, artworkActive = false, snapshot = whiteSnap))
    }
}
