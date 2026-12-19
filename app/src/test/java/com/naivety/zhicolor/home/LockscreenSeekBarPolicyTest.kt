package com.naivety.zhicolor.home

import com.naivety.zhicolor.home.LockscreenSeekBarPolicy.ConicLightMode
import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class LockscreenSeekBarPolicyTest {
    @Test
    fun resolveConicLightModeMatchesColorOsStateMachine() {
        assertEquals(
            ConicLightMode.OFF,
            LockscreenSeekBarPolicy.resolveConicLightMode(
                enabled = false,
                playing = true,
                pressedOrDragging = true,
            ),
        )
        assertEquals(
            ConicLightMode.DRAGGING,
            LockscreenSeekBarPolicy.resolveConicLightMode(
                enabled = true,
                playing = true,
                pressedOrDragging = true,
            ),
        )
        assertEquals(
            ConicLightMode.DRAGGING,
            LockscreenSeekBarPolicy.resolveConicLightMode(
                enabled = true,
                playing = false,
                pressedOrDragging = true,
            ),
        )
        assertEquals(
            ConicLightMode.PLAYING,
            LockscreenSeekBarPolicy.resolveConicLightMode(
                enabled = true,
                playing = true,
                pressedOrDragging = false,
            ),
        )
        assertEquals(
            ConicLightMode.OFF,
            LockscreenSeekBarPolicy.resolveConicLightMode(
                enabled = true,
                playing = false,
                pressedOrDragging = false,
            ),
        )
    }

    @Test
    fun targetsForModeMatchColorOs17UniformsAndSpringResponses() {
        val playing = LockscreenSeekBarPolicy.targetsForMode(ConicLightMode.PLAYING)
        assertEquals(0.6f, playing.height, 1e-4f)
        assertEquals(0.6f, playing.heightFalloff, 1e-4f)
        assertEquals(0.2f, playing.coneK, 1e-4f)
        assertEquals(0.2f, playing.secondConeK, 1e-4f)
        assertEquals(0.008f, playing.w0, 1e-4f)
        assertEquals(1.0f, playing.alpha1, 1e-4f)
        assertEquals(0.6f, playing.alpha2, 1e-4f)
        assertEquals(0.9f, playing.geometryResponseSec, 1e-4f)
        assertEquals(0.3f, playing.alphaResponseSec, 1e-4f)

        val dragging = LockscreenSeekBarPolicy.targetsForMode(ConicLightMode.DRAGGING)
        assertEquals(0.2f, dragging.height, 1e-4f)
        assertEquals(2.0f, dragging.heightFalloff, 1e-4f)
        assertEquals(0.0f, dragging.coneK, 1e-4f)
        assertEquals(0.0f, dragging.secondConeK, 1e-4f)
        assertEquals(0.014f, dragging.w0, 1e-4f)
        assertEquals(0.3f, dragging.alpha1, 1e-4f)
        assertEquals(0.3f, dragging.alpha2, 1e-4f)
        assertEquals(0.4f, dragging.geometryResponseSec, 1e-4f)
        assertEquals(0.4f, dragging.alphaResponseSec, 1e-4f)

        val off = LockscreenSeekBarPolicy.targetsForMode(ConicLightMode.OFF)
        assertEquals(0.1f, off.height, 1e-4f)
        assertEquals(0.0f, off.heightFalloff, 1e-4f)
        assertEquals(0.0f, off.coneK, 1e-4f)
        assertEquals(0.0f, off.secondConeK, 1e-4f)
        assertEquals(0.0f, off.w0, 1e-4f)
        assertEquals(0.0f, off.alpha1, 1e-4f)
        assertEquals(0.0f, off.alpha2, 1e-4f)
        assertEquals(0.4f, off.geometryResponseSec, 1e-4f)
        assertEquals(0.4f, off.alphaResponseSec, 1e-4f)
    }

    @Test
    fun springStiffnessMatchesCouiResponseFormula() {
        fun expected(responseSec: Float): Float {
            val omega = (2.0 * PI / responseSec).toFloat()
            return omega * omega
        }
        assertEquals(expected(0.5f), LockscreenSeekBarPolicy.springStiffnessForResponse(0.5f), 0.05f)
        assertEquals(157.91f, LockscreenSeekBarPolicy.springStiffnessForResponse(0.5f), 0.1f)
        assertEquals(48.74f, LockscreenSeekBarPolicy.springStiffnessForResponse(0.9f), 0.1f)
        assertEquals(246.74f, LockscreenSeekBarPolicy.springStiffnessForResponse(0.4f), 0.1f)
        assertEquals(438.65f, LockscreenSeekBarPolicy.springStiffnessForResponse(0.3f), 0.1f)
        assertEquals(631.65f, LockscreenSeekBarPolicy.springStiffnessForResponse(0.25f), 0.1f)
    }

    @Test
    fun computeLeftEdgeAttenuationRampsLinearlyAndIsNanSafe() {
        assertEquals(0f, LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(Float.NaN), 1e-4f)
        assertEquals(0f, LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(-0.2f), 1e-4f)
        assertEquals(0f, LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(0f), 1e-4f)
        assertEquals(0.25f, LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(0.05f), 1e-4f)
        assertEquals(0.5f, LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(0.10f), 1e-4f)
        assertEquals(1f, LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(0.20f), 1e-4f)
        assertEquals(1f, LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(0.85f), 1e-4f)
    }

    @Test
    fun computeLeadingTipWidthMatchesPlaybackAndDraggingCaps() {
        val w = 1000f
        assertEquals(0f, LockscreenSeekBarPolicy.computeLeadingTipWidthPx(0f, 0.5f, true, false), 1e-3f)
        assertEquals(0f, LockscreenSeekBarPolicy.computeLeadingTipWidthPx(-10f, 0.5f, true, false), 1e-3f)

        // Playing: min(progressPx, width * 0.20)
        assertEquals(120f, LockscreenSeekBarPolicy.computeLeadingTipWidthPx(w, 0.12f, true, false), 1e-3f)
        assertEquals(200f, LockscreenSeekBarPolicy.computeLeadingTipWidthPx(w, 0.50f, true, false), 1e-3f)

        // Paused + dragging/pressed: min(progressPx, width * 0.10)
        assertEquals(60f, LockscreenSeekBarPolicy.computeLeadingTipWidthPx(w, 0.06f, false, true), 1e-3f)
        assertEquals(100f, LockscreenSeekBarPolicy.computeLeadingTipWidthPx(w, 0.50f, false, true), 1e-3f)

        // Paused + idle: 0
        assertEquals(0f, LockscreenSeekBarPolicy.computeLeadingTipWidthPx(w, 0.50f, false, false), 1e-3f)
    }

    @Test
    fun computeOverDragTranslationIsSymmetricBoundedAndMonotonic() {
        val density = 4f
        val maxBound = LockscreenSeekBarPolicy.OVER_DRAG_MAX_SHIFT_DP * density
        assertEquals(0f, LockscreenSeekBarPolicy.computeOverDragTranslationPx(0f, density), 1e-4f)
        assertEquals(0f, LockscreenSeekBarPolicy.computeOverDragTranslationPx(Float.NaN, density), 1e-4f)

        val smallPos = LockscreenSeekBarPolicy.computeOverDragTranslationPx(24f, density)
        val largePos = LockscreenSeekBarPolicy.computeOverDragTranslationPx(400f, density)
        val hugePos = LockscreenSeekBarPolicy.computeOverDragTranslationPx(10_000f, density)
        val smallNeg = LockscreenSeekBarPolicy.computeOverDragTranslationPx(-24f, density)

        assertTrue(smallPos > 0f && smallPos < largePos && largePos < maxBound)
        assertTrue(hugePos <= maxBound && hugePos > maxBound * 0.95f)
        assertEquals(-smallPos, smallNeg, 1e-4f)
    }

    @Test
    fun resolveActiveTrackColorCalibratesBrightLightCardWhileStayingOpaqueOnDarkCard() {
        val brightGlow = 0xFFFFE099.toInt()
        val darkCardColor = LockscreenSeekBarPolicy.resolveActiveTrackArgb(
            paletteGlowArgb = brightGlow,
            isDark = true,
            cardBackdropLuminance = 0.10f,
        )
        assertEquals(brightGlow or 0xFF000000.toInt(), darkCardColor)

        val lightCardColor = LockscreenSeekBarPolicy.resolveActiveTrackArgb(
            paletteGlowArgb = brightGlow,
            isDark = false,
            cardBackdropLuminance = 0.92f,
        )
        assertEquals(0xFF, (lightCardColor ushr 24) and 0xFF)
        assertTrue(
            AdaptiveAccentPolicy.relativeLuminance(lightCardColor) <
                AdaptiveAccentPolicy.relativeLuminance(brightGlow),
        )
    }

    @Test
    fun formatMediaTimeSecondsFormatsZeroAndMinutesCleanly() {
        assertEquals("00:00", LockscreenSeekBarPolicy.formatMediaTimeSeconds(-5L))
        assertEquals("00:00", LockscreenSeekBarPolicy.formatMediaTimeSeconds(0L))
        assertEquals("01:05", LockscreenSeekBarPolicy.formatMediaTimeSeconds(65L))
        assertEquals("61:01", LockscreenSeekBarPolicy.formatMediaTimeSeconds(3661L))
    }

    @Test
    fun resolveDisplayFractionReflectsLiveStateTransitionsWithoutZeroFallback() {
        assertEquals(
            0f,
            LockscreenSeekBarPolicy.resolveDisplayFraction(
                enabled = false,
                dragging = false,
                dragFraction = 0.7f,
                tapSeekActive = true,
                tapSeekFraction = 0.6f,
                livePositionMs = 90_000L,
                durationMs = 240_000L,
            ),
            1e-6f,
        )
        assertEquals(
            0.375f,
            LockscreenSeekBarPolicy.resolveDisplayFraction(
                enabled = true,
                dragging = false,
                dragFraction = 0f,
                tapSeekActive = false,
                tapSeekFraction = 0f,
                livePositionMs = 90_000L,
                durationMs = 240_000L,
            ),
            1e-6f,
        )
        assertEquals(
            0.5f,
            LockscreenSeekBarPolicy.resolveDisplayFraction(
                enabled = true,
                dragging = false,
                dragFraction = 0f,
                tapSeekActive = false,
                tapSeekFraction = 0f,
                livePositionMs = 90_000L,
                durationMs = 180_000L,
            ),
            1e-6f,
        )
        assertEquals(
            0.62f,
            LockscreenSeekBarPolicy.resolveDisplayFraction(
                enabled = true,
                dragging = false,
                dragFraction = 0.2f,
                tapSeekActive = true,
                tapSeekFraction = 0.62f,
                livePositionMs = 90_000L,
                durationMs = 240_000L,
            ),
            1e-6f,
        )
        assertEquals(
            0.84f,
            LockscreenSeekBarPolicy.resolveDisplayFraction(
                enabled = true,
                dragging = true,
                dragFraction = 0.84f,
                tapSeekActive = true,
                tapSeekFraction = 0.62f,
                livePositionMs = 90_000L,
                durationMs = 240_000L,
            ),
            1e-6f,
        )
        assertEquals(
            0f,
            LockscreenSeekBarPolicy.resolveDisplayFraction(
                enabled = true,
                dragging = false,
                dragFraction = 0f,
                tapSeekActive = false,
                tapSeekFraction = 0f,
                livePositionMs = 90_000L,
                durationMs = 0L,
            ),
            1e-6f,
        )
        assertEquals(
            0f,
            LockscreenSeekBarPolicy.resolveDisplayFraction(
                enabled = true,
                dragging = true,
                dragFraction = Float.NaN,
                tapSeekActive = false,
                tapSeekFraction = 0f,
                livePositionMs = 90_000L,
                durationMs = 240_000L,
            ),
            1e-6f,
        )
    }

    @Test
    fun resolveTapSeekStartFractionUsesLivePositionOrInterruptedTapVisualFraction() {
        assertEquals(
            0.375f,
            LockscreenSeekBarPolicy.resolveTapSeekStartFraction(
                enabled = true,
                tapSeekActive = false,
                tapSeekFraction = 0f,
                livePositionMs = 90_000L,
                durationMs = 240_000L,
            ),
            1e-6f,
        )
        assertEquals(
            0.62f,
            LockscreenSeekBarPolicy.resolveTapSeekStartFraction(
                enabled = true,
                tapSeekActive = true,
                tapSeekFraction = 0.62f,
                livePositionMs = 90_000L,
                durationMs = 240_000L,
            ),
            1e-6f,
        )
    }
}
