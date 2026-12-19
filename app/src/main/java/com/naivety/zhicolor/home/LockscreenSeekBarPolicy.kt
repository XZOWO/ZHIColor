package com.naivety.zhicolor.home

import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/**
 * Pure-JVM geometry, spring timing, conic-light uniform, and color calibration policy matching
 * the ColorOS 17 lockscreen media seekbar (`DirectionAwareSeekBar` / `COUIIntentSeekBar`).
 */
internal object LockscreenSeekBarPolicy {
    const val REST_TRACK_HEIGHT_DP = 4f
    const val ENLARGED_TRACK_HEIGHT_DP = 6f
    const val CONIC_OVERLAY_HEIGHT_DP = 112.5f
    const val CONIC_SIDE_PADDING_DP = 75f
    const val CONIC_SPOT_RADIUS_DP = 125f
    const val CONIC_AXIAL_FALLOFF = 2.0f
    const val CONIC_RADIAL_FALLOFF = 1.0f
    const val CONIC_THRESHOLD = 0.2f
    const val CONIC_ALPHA = 1.0f
    const val OVER_DRAG_MAX_SHIFT_DP = 8f
    const val COLOR_TRANSITION_MS = 380

    const val TIME_DARK_CARD_INK_ARGB = 0x8AFFFFFF.toInt()
    const val TIME_LIGHT_CARD_INK_ARGB = 0x9E181B20.toInt()
    const val TRACK_DARK_CARD_BG_ARGB = 0x2EFFFFFF.toInt()
    const val TRACK_LIGHT_CARD_BG_ARGB = 0x20181B20.toInt()

    const val ENLARGE_SPRING_RESPONSE_SEC = 0.5f
    const val TIP_ALPHA_SPRING_RESPONSE_SEC = 0.5f
    const val TAP_SEEK_SPRING_RESPONSE_SEC = 0.25f
    const val CONIC_PLAYING_GEO_RESPONSE_SEC = 0.9f
    const val CONIC_PLAYING_ALPHA_RESPONSE_SEC = 0.3f
    const val CONIC_DRAGGING_RESPONSE_SEC = 0.4f
    const val CONIC_OFF_RESPONSE_SEC = 0.4f

    enum class ConicLightMode {
        OFF,
        PLAYING,
        DRAGGING,
    }

    data class ConicLightTargets(
        val height: Float,
        val heightFalloff: Float,
        val coneK: Float,
        val secondConeK: Float,
        val w0: Float,
        val alpha1: Float,
        val alpha2: Float,
        val geometryResponseSec: Float,
        val alphaResponseSec: Float,
    )

    private val PLAYING_TARGETS = ConicLightTargets(
        height = 0.6f,
        heightFalloff = 0.6f,
        coneK = 0.2f,
        secondConeK = 0.2f,
        w0 = 0.008f,
        alpha1 = 1.0f,
        alpha2 = 0.6f,
        geometryResponseSec = CONIC_PLAYING_GEO_RESPONSE_SEC,
        alphaResponseSec = CONIC_PLAYING_ALPHA_RESPONSE_SEC,
    )

    private val DRAGGING_TARGETS = ConicLightTargets(
        height = 0.2f,
        heightFalloff = 2.0f,
        coneK = 0.0f,
        secondConeK = 0.0f,
        w0 = 0.014f,
        alpha1 = 0.3f,
        alpha2 = 0.3f,
        geometryResponseSec = CONIC_DRAGGING_RESPONSE_SEC,
        alphaResponseSec = CONIC_DRAGGING_RESPONSE_SEC,
    )

    private val OFF_TARGETS = ConicLightTargets(
        height = 0.1f,
        heightFalloff = 0.0f,
        coneK = 0.0f,
        secondConeK = 0.0f,
        w0 = 0.0f,
        alpha1 = 0.0f,
        alpha2 = 0.0f,
        geometryResponseSec = CONIC_OFF_RESPONSE_SEC,
        alphaResponseSec = CONIC_OFF_RESPONSE_SEC,
    )

    fun springStiffnessForResponse(responseSec: Float): Float {
        val safeResponse = responseSec.coerceAtLeast(0.05f)
        val omega = (2.0 * PI / safeResponse).toFloat()
        return omega * omega
    }

    fun resolveConicLightMode(
        enabled: Boolean,
        playing: Boolean,
        pressedOrDragging: Boolean,
    ): ConicLightMode = when {
        !enabled -> ConicLightMode.OFF
        pressedOrDragging -> ConicLightMode.DRAGGING
        playing -> ConicLightMode.PLAYING
        else -> ConicLightMode.OFF
    }

    fun targetsForMode(mode: ConicLightMode): ConicLightTargets = when (mode) {
        ConicLightMode.PLAYING -> PLAYING_TARGETS
        ConicLightMode.DRAGGING -> DRAGGING_TARGETS
        ConicLightMode.OFF -> OFF_TARGETS
    }

    fun computeLeftEdgeAttenuation(progress: Float): Float {
        if (!progress.isFinite() || progress <= 0f) return 0f
        if (progress >= 0.2f) return 1f
        return (progress / 0.2f).coerceIn(0f, 1f)
    }

    fun computeLeadingTipWidthPx(
        trackWidthPx: Float,
        progress: Float,
        playing: Boolean,
        pressedOrDragging: Boolean,
    ): Float {
        if (!trackWidthPx.isFinite() || trackWidthPx <= 0f || !progress.isFinite()) return 0f
        val clampedProgress = progress.coerceIn(0f, 1f)
        val progressPx = trackWidthPx * clampedProgress
        if (progressPx <= 0f) return 0f
        return when {
            playing -> minOf(progressPx, trackWidthPx * 0.20f)
            pressedOrDragging -> minOf(progressPx, trackWidthPx * 0.10f)
            else -> 0f
        }
    }

    fun computeOverDragTranslationPx(overDragPx: Float, density: Float): Float {
        if (!overDragPx.isFinite() || overDragPx == 0f || !density.isFinite() || density <= 0f) {
            return 0f
        }
        val maxShiftPx = OVER_DRAG_MAX_SHIFT_DP * density
        val sign = if (overDragPx >= 0f) 1f else -1f
        return sign * maxShiftPx * (1f - exp(-abs(overDragPx) / (maxShiftPx * 4.5f)))
    }

    fun resolveActiveTrackArgb(
        paletteGlowArgb: Int,
        isDark: Boolean,
        cardBackdropLuminance: Float?,
    ): Int {
        val surfaceRef = HomeCardPolicy.effectiveCardSurfaceArgb(isDark, cardBackdropLuminance)
        val surfaceLum = AdaptiveAccentPolicy.relativeLuminance(surfaceRef)
        return if (!isDark && surfaceLum > 0.62f) {
            AdaptiveAccentPolicy.resolveOpticalGlowArgb(
                tone80DarkGlow = paletteGlowArgb,
                fallbackHighlight = paletteGlowArgb,
                isDark = false,
            ) or 0xFF000000.toInt()
        } else {
            paletteGlowArgb or 0xFF000000.toInt()
        }
    }

    fun formatMediaTimeSeconds(totalSec: Long): String {
        if (totalSec <= 0L) return "00:00"
        return "%02d:%02d".format(totalSec / 60L, totalSec % 60L)
    }

    fun resolveDisplayFraction(
        enabled: Boolean,
        dragging: Boolean,
        dragFraction: Float,
        tapSeekActive: Boolean,
        tapSeekFraction: Float,
        livePositionMs: Long,
        durationMs: Long,
    ): Float {
        if (!enabled) return 0f
        if (dragging) return dragFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (tapSeekActive) return tapSeekFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        if (durationMs <= 0L) return 0f
        return (livePositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun resolveTapSeekStartFraction(
        enabled: Boolean,
        tapSeekActive: Boolean,
        tapSeekFraction: Float,
        livePositionMs: Long,
        durationMs: Long,
    ): Float = resolveDisplayFraction(
        enabled = enabled,
        dragging = false,
        dragFraction = 0f,
        tapSeekActive = tapSeekActive,
        tapSeekFraction = tapSeekFraction,
        livePositionMs = livePositionMs,
        durationMs = durationMs,
    )
}
