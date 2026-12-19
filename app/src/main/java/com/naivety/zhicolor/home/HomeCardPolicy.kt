package com.naivety.zhicolor.home

import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure layout, typography, spring motion, readable color calibration, and alignment
 * helpers for the home screen music card and its lockscreen-parity lyric viewport.
 */
internal object HomeCardPolicy {
    private const val DARK_CARD_SURFACE_REF = 0xFF1A1C22.toInt()
    private const val LIGHT_CARD_SURFACE_REF = 0xFFECEEF3.toInt()
    private const val LIGHT_INK_FALLBACK = 0xFF181B20.toInt()
    private const val DARK_INK_FALLBACK = 0xFFFFFFFF.toInt()
    private const val LIGHT_GLOW_LUMINANCE_THRESHOLD = 0.25f
    private const val CRITICALLY_DAMPED_EPSILON = 1e-5f
    private const val SPRING_SETTLE_POS = 5e-4f
    private const val SPRING_SETTLE_VEL = 2e-3f
    const val TRACK_LYRIC_LOADING_TIMEOUT_MS = 3_000L

    data class CoverSizeDp(
        val widthDp: Float,
        val heightDp: Float,
    )

    data class CardTiltImpulse(
        val rotationXDeg: Float,
        val rotationYDeg: Float,
        val translationXPx: Float,
        val translationYPx: Float,
        val pressScale: Float,
        val normX: Float,
        val normY: Float,
    )

    data class SpringSample1D(
        val position: Float,
        val velocity: Float,
        val moving: Boolean,
    )

    data class CardLyricColors(
        val primaryArgb: Int,
        val glowArgb: Int,
        val glowAllowed: Boolean = true,
        val baseArgb: Int = 0xFFFFFFFF.toInt(),
    )

    data class SeekBarGlowSpec(
        val enabled: Boolean,
        val colorArgb: Int,
        val alpha: Float,
        val radiusDp: Float,
    )

    data class SkipRelayState(
        val exitingOffsetNorm: Float,
        val exitingScale: Float,
        val exitingAlpha: Float,
        val advancingOffsetNorm: Float,
        val emergingOffsetNorm: Float,
        val emergingScale: Float,
        val emergingAlpha: Float,
    )

    data class CardLyricStageState(
        val showLoadingDots: Boolean,
        val showNoLyricsNotice: Boolean,
        val shouldBindAssembledModel: Boolean,
    )

    fun resolveCardTrackKey(
        playerPackage: String,
        title: String?,
        artist: String?,
        songId: String?,
        songName: String?,
    ): String = HomeCardLyricBridge.buildCanonicalTrackKey(
        playerPackage,
        title,
        artist,
        songId,
        songName,
    )

    fun doesSongMatchTrack(
        songTitle: String?,
        songArtist: String?,
        trackTitle: String?,
        trackArtist: String?,
    ): Boolean = HomeCardLyricBridge.doesSongMatchTrack(
        songTitle,
        songArtist,
        trackTitle,
        trackArtist,
    )

    fun resolveCardLyricStage(
        mediaAvailable: Boolean,
        targetTrackKey: String,
        assembledTrackKey: String,
        assembledHasRows: Boolean,
        hasCandidateInput: Boolean,
        loadingTimedOut: Boolean,
        initialBuildPending: Boolean = false,
        resumeSyncing: Boolean = false,
    ): CardLyricStageState {
        if (!mediaAvailable) {
            return CardLyricStageState(
                showLoadingDots = false,
                showNoLyricsNotice = false,
                shouldBindAssembledModel = false,
            )
        }
        if (resumeSyncing) {
            return CardLyricStageState(
                showLoadingDots = true,
                showNoLyricsNotice = false,
                shouldBindAssembledModel = false,
            )
        }
        val hasMatchingLyrics = targetTrackKey.isNotEmpty() &&
            assembledTrackKey == targetTrackKey &&
            assembledHasRows
        if (hasMatchingLyrics) {
            return CardLyricStageState(
                showLoadingDots = false,
                showNoLyricsNotice = false,
                shouldBindAssembledModel = true,
            )
        }
        if (initialBuildPending && hasCandidateInput) {
            return CardLyricStageState(
                showLoadingDots = false,
                showNoLyricsNotice = false,
                shouldBindAssembledModel = false,
            )
        }
        val waiting = targetTrackKey.isNotEmpty() && (hasCandidateInput || !loadingTimedOut)
        return CardLyricStageState(
            showLoadingDots = waiting,
            showNoLyricsNotice = !waiting,
            shouldBindAssembledModel = false,
        )
    }

    fun shouldHoldPreviousViewportPosition(
        modelReady: Boolean,
        assembledTrackKey: String,
        targetTrackKey: String,
    ): Boolean = !modelReady && assembledTrackKey.isNotEmpty() && assembledTrackKey != targetTrackKey

    fun computeShapedCoverDp(
        imageWidthPx: Int,
        imageHeightPx: Int,
        maxEdgeDp: Float = 108f,
        fallbackSquareDp: Float = 96f,
    ): CoverSizeDp {
        if (imageWidthPx <= 0 || imageHeightPx <= 0) {
            return CoverSizeDp(fallbackSquareDp, fallbackSquareDp)
        }
        val minShortEdge = minOf(maxEdgeDp, 64f)
        val ratio = (imageWidthPx.toFloat() / imageHeightPx.toFloat()).coerceIn(0.45f, 2.25f)
        return if (ratio >= 1f) {
            CoverSizeDp(maxEdgeDp, (maxEdgeDp / ratio).coerceAtLeast(minShortEdge))
        } else {
            CoverSizeDp((maxEdgeDp * ratio).coerceAtLeast(minShortEdge), maxEdgeDp)
        }
    }

    fun computeCardTiltImpulse(
        localX: Float,
        localY: Float,
        widthPx: Float,
        heightPx: Float,
        density: Float,
        maxTiltDeg: Float = 10.5f,
    ): CardTiltImpulse {
        val w = widthPx.coerceAtLeast(1f)
        val h = heightPx.coerceAtLeast(1f)
        val nx = ((localX / w) * 2f - 1f).coerceIn(-1f, 1f)
        val ny = ((localY / h) * 2f - 1f).coerceIn(-1f, 1f)
        val radial = sqrt(nx * nx + ny * ny).coerceIn(0f, 1.42f)
        val safeDensity = density.coerceAtLeast(0.75f)
        return CardTiltImpulse(
            rotationXDeg = -ny * maxTiltDeg,
            rotationYDeg = nx * maxTiltDeg,
            translationXPx = nx * 4.2f * safeDensity,
            translationYPx = ny * 4.2f * safeDensity,
            pressScale = 1f - 0.024f * (0.35f + 0.65f * (radial / 1.42f)),
            normX = nx,
            normY = ny,
        )
    }

    fun springCoefficients(responseSeconds: Float, dampingRatio: Float): Pair<Float, Float> {
        val resp = responseSeconds.coerceIn(0.18f, 2.2f)
        val zeta = dampingRatio.coerceIn(0.45f, 1.2f)
        val omegaN = (2f * PI.toFloat()) / resp
        return (omegaN * omegaN) to (2f * zeta * omegaN)
    }

    fun evaluateSpring1D(
        origin: Float,
        originVelocity: Float,
        target: Float,
        stiffness: Float,
        damping: Float,
        elapsedSec: Float,
    ): SpringSample1D {
        if (!elapsedSec.isFinite() || elapsedSec <= 0f) {
            val moving = abs(origin - target) > SPRING_SETTLE_POS || abs(originVelocity) > SPRING_SETTLE_VEL
            return SpringSample1D(origin, originVelocity, moving)
        }
        if (elapsedSec >= 6.0f || stiffness <= 0f) {
            return SpringSample1D(target, 0f, false)
        }
        val x0 = (origin - target).toDouble()
        val v0 = originVelocity.toDouble()
        val k = stiffness.toDouble()
        val c = damping.coerceAtLeast(0f).toDouble()
        val t = elapsedSec.toDouble()
        val alpha = c * 0.5
        val disc = alpha * alpha - k

        val disp: Double
        val vel: Double
        when {
            abs(disc) <= CRITICALLY_DAMPED_EPSILON * k -> {
                val omega = sqrt(k)
                val decay = exp(-omega * t)
                val coeff = v0 + omega * x0
                disp = decay * (x0 + coeff * t)
                vel = decay * (v0 - omega * coeff * t)
            }
            disc < 0.0 -> {
                val omegaD = sqrt(-disc)
                val b = (v0 + alpha * x0) / omegaD
                val decay = exp(-alpha * t)
                val cs = cos(omegaD * t)
                val sn = sin(omegaD * t)
                disp = decay * (x0 * cs + b * sn)
                vel = decay * (v0 * cs - ((alpha * v0 + k * x0) / omegaD) * sn)
            }
            else -> {
                val gamma = sqrt(disc)
                val r1 = -alpha + gamma
                val r2 = -alpha - gamma
                val a = (v0 - r2 * x0) / (2.0 * gamma)
                val b = x0 - a
                val e1 = exp(r1 * t)
                val e2 = exp(r2 * t)
                disp = a * e1 + b * e2
                vel = a * r1 * e1 + b * r2 * e2
            }
        }
        val pos = (target + disp).toFloat()
        val velF = vel.toFloat()
        if (!pos.isFinite() || !velF.isFinite() ||
            (abs(disp) <= SPRING_SETTLE_POS && abs(vel) <= SPRING_SETTLE_VEL)
        ) {
            return SpringSample1D(target, 0f, false)
        }
        return SpringSample1D(pos, velF, true)
    }

    /**
     * Resolves main lyric font size in tenths of sp for the card viewport:
     * 1:1 with lockscreen in portrait, scaled down slightly in compact landscape.
     */
    fun computeCardMainFontTenthsSp(mainFontTenthsSp: Int, compactLandscape: Boolean): Int {
        val clamped = mainFontTenthsSp.coerceIn(180, 280)
        return if (compactLandscape) {
            (clamped * 0.78f).roundToInt().coerceIn(150, 210)
        } else {
            clamped
        }
    }

    fun effectiveCardSurfaceArgb(
        isDark: Boolean,
        cardBackdropLuminance: Float? = null,
    ): Int {
        if (cardBackdropLuminance == null || !cardBackdropLuminance.isFinite()) {
            return if (isDark) DARK_CARD_SURFACE_REF else LIGHT_CARD_SURFACE_REF
        }
        val backdropLum = cardBackdropLuminance.coerceIn(0f, 1f)
        val compositeLum = if (isDark) {
            (0.70f * backdropLum + 0.015f).coerceIn(0.015f, 0.72f)
        } else {
            (0.58f * backdropLum + 0.39f).coerceIn(0.39f, 0.97f)
        }
        return neutralGrayFromRelativeLuminance(compositeLum)
    }

    private fun neutralGrayFromRelativeLuminance(luminance: Float): Int {
        val l = luminance.coerceIn(0f, 1f)
        val srgb = if (l <= 0.0031308f) {
            l * 12.92f
        } else {
            1.055f * l.pow(1f / 2.4f) - 0.055f
        }
        val ch = (srgb.coerceIn(0f, 1f) * 255f).roundToInt()
        return (0xFF shl 24) or (ch shl 16) or (ch shl 8) or ch
    }

    /**
     * Resolves primary lyric, base/inactive lyric, glow color, and whether glow should render
     * on the effective card glass surface (driven by real backdrop luminance + card glass veil).
     */
    fun resolveReadableLyricColors(
        primaryColorHex: String?,
        glowColorHex: String?,
        isDark: Boolean,
        cardBackdropLuminance: Float? = null,
    ): CardLyricColors {
        val rawPrimary = parseOpaqueHexRgb(primaryColorHex, DARK_INK_FALLBACK)
        val rawGlow = parseOpaqueHexRgb(glowColorHex, 0xFFFFD68A.toInt())
        val surfaceRef = effectiveCardSurfaceArgb(isDark, cardBackdropLuminance)
        val contrast = AdaptiveAccentPolicy.contrastRatio(rawPrimary, surfaceRef)
        if (isDark) {
            val primary = if (contrast >= 2.8f) {
                rawPrimary
            } else {
                val hsl = FloatArray(3)
                AdaptiveAccentPolicy.rgbToHsl(rawPrimary, hsl)
                if (hsl[1] < 0.14f) {
                    DARK_INK_FALLBACK
                } else {
                    val sat = hsl[1].coerceIn(0.45f, 0.85f)
                    var lightness = 0.74f
                    var candidate = AdaptiveAccentPolicy.hslToArgb(hsl[0], sat, lightness)
                    while (lightness < 0.88f &&
                        AdaptiveAccentPolicy.contrastRatio(candidate, surfaceRef) < 3.5f
                    ) {
                        lightness += 0.04f
                        candidate = AdaptiveAccentPolicy.hslToArgb(hsl[0], sat, lightness)
                    }
                    candidate
                }
            }
            return CardLyricColors(
                primaryArgb = primary,
                glowArgb = rawGlow,
                glowAllowed = true,
                baseArgb = DARK_INK_FALLBACK,
            )
        }
        val primary = if (contrast >= 3.0f) {
            rawPrimary
        } else {
            val hsl = FloatArray(3)
            AdaptiveAccentPolicy.rgbToHsl(rawPrimary, hsl)
            if (hsl[1] < 0.14f) {
                LIGHT_INK_FALLBACK
            } else {
                val sat = hsl[1].coerceIn(0.45f, 0.85f)
                var lightness = 0.28f
                var candidate = AdaptiveAccentPolicy.hslToArgb(hsl[0], sat, lightness)
                while (lightness > 0.16f &&
                    AdaptiveAccentPolicy.contrastRatio(candidate, surfaceRef) < 3.5f
                ) {
                    lightness -= 0.04f
                    candidate = AdaptiveAccentPolicy.hslToArgb(hsl[0], sat, lightness)
                }
                candidate
            }
        }
        val glow = AdaptiveAccentPolicy.resolveOpticalGlowArgb(rawGlow, primary, isDark = false)
        val glowAllowed = AdaptiveAccentPolicy.relativeLuminance(primary) >= LIGHT_GLOW_LUMINANCE_THRESHOLD
        return CardLyricColors(
            primaryArgb = primary,
            glowArgb = glow,
            glowAllowed = glowAllowed,
            baseArgb = LIGHT_INK_FALLBACK,
        )
    }

    fun resolveCardAlignment(configuredAlignment: Int, sourceAlignment: Int): Int =
        HomeCardLyricBridge.resolveAlignment(configuredAlignment, sourceAlignment)

    /**
     * Resolves lockscreen-parity optical glow parameters for the home playback progress bar.
     */
    fun computeSeekBarGlowSpec(
        mediaEnabled: Boolean,
        lyricGlowEnabled: Boolean,
        glowIntensityPercent: Int,
        glowRadiusPercent: Int,
        paletteGlowArgb: Int,
        playing: Boolean,
        dragging: Boolean,
        isDark: Boolean,
        cardBackdropLuminance: Float? = null,
    ): SeekBarGlowSpec {
        if (!mediaEnabled || !lyricGlowEnabled || glowIntensityPercent <= 0) {
            return SeekBarGlowSpec(enabled = false, colorArgb = 0, alpha = 0f, radiusDp = 0f)
        }
        val surfaceRef = effectiveCardSurfaceArgb(isDark, cardBackdropLuminance)
        val surfaceLum = AdaptiveAccentPolicy.relativeLuminance(surfaceRef)
        val isBrightLightCard = !isDark && surfaceLum > 0.62f
        val colorArgb = if (isBrightLightCard) {
            AdaptiveAccentPolicy.resolveOpticalGlowArgb(paletteGlowArgb, paletteGlowArgb, isDark = false)
        } else {
            paletteGlowArgb or 0xFF000000.toInt()
        }

        val clampedRadiusPct = glowRadiusPercent.coerceIn(10, 24)
        val baseRadiusDp = 5.0f + (clampedRadiusPct - 10) * 0.45f
        val motionRadiusFactor = when {
            dragging -> 1.22f
            playing -> 1.08f
            else -> 0.82f
        }
        val radiusDp = baseRadiusDp * motionRadiusFactor

        val intensityFrac = glowIntensityPercent.coerceIn(0, 100) / 100f
        val stateAlpha = when {
            dragging -> 0.82f
            playing -> 0.68f
            else -> 0.42f
        }
        val polarityScale = if (isDark) 1f else 0.48f
        val brightLightScale = if (isBrightLightCard) 0.38f else 1f
        val alpha = (intensityFrac * stateAlpha * polarityScale * brightLightScale).coerceIn(0f, 1f)
        val active = alpha > 0.01f && radiusDp > 0.5f
        return SeekBarGlowSpec(
            enabled = active,
            colorArgb = if (active) colorArgb else 0,
            alpha = alpha,
            radiusDp = radiusDp,
        )
    }

    /**
     * Computes the 3-wedge relay geometry inspired by iOS Apple Music's forward/backward
     * conveyor state machine: `progress=0` and `progress=1` render identical resting pairs.
     */
    fun computeSkipRelayState(progress: Float): SkipRelayState {
        val rawT = if (progress.isFinite()) progress.coerceIn(-0.35f, 1.35f) else 0f
        val t = rawT.coerceIn(0f, 1f)
        val advOffset = -0.24f + 0.48f * rawT
        val exitOffset = 0.24f + 0.44f * rawT
        val exitPhase = (t / 0.48f).coerceIn(0f, 1f)
        val exitEase = 1f - (1f - exitPhase) * (1f - exitPhase)
        val exitScale = (1f - exitEase).coerceIn(0f, 1f)
        val exitAlpha = (1f - exitPhase).coerceIn(0f, 1f)

        val enterOffset = -0.68f + 0.44f * rawT
        val enterScalePhase = (t / 0.75f).coerceIn(0f, 1f)
        val enterScale = 1f - (1f - enterScalePhase) * (1f - enterScalePhase) * (1f - enterScalePhase)
        val enterAlpha = (t / 0.55f).coerceIn(0f, 1f)

        return SkipRelayState(
            exitingOffsetNorm = exitOffset,
            exitingScale = exitScale,
            exitingAlpha = exitAlpha,
            advancingOffsetNorm = advOffset,
            emergingOffsetNorm = enterOffset,
            emergingScale = enterScale.coerceIn(0f, 1f),
            emergingAlpha = enterAlpha,
        )
    }

    internal fun parseOpaqueHexRgb(hex: String?, fallbackArgb: Int): Int {
        val raw = hex?.trim().orEmpty()
        if (raw.length != 7 || raw[0] != '#') return fallbackArgb
        var rgb = 0
        for (i in 1 until 7) {
            val digit = when (val c = raw[i]) {
                in '0'..'9' -> c - '0'
                in 'a'..'f' -> c - 'a' + 10
                in 'A'..'F' -> c - 'A' + 10
                else -> return fallbackArgb
            }
            rgb = (rgb shl 4) or digit
        }
        return (0xFF shl 24) or rgb
    }
}
