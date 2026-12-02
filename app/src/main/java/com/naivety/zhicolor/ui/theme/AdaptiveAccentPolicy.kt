package com.naivety.zhicolor.ui.theme

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import com.naivety.zhicolor.bridge.AppleBackdropGlowColorPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
internal data class BackdropLuminanceSnapshot(
    val headerLuminance: Float,
    val cardLuminance: Float,
    val overallLuminance: Float,
)

@Immutable
internal data class AdaptiveAccentArgb(
    val accent: Int,
    val accentHighlight: Int,
    val onAccent: Int,
    val accentText: Int,
    val accentContainer: Int,
    val isChromatic: Boolean,
    val glowColor: Int = accentHighlight,
)

@Immutable
internal data class AdaptiveControlsPalette(
    val accent: Color,
    val accentHighlight: Color,
    val onAccent: Color,
    val accentText: Color,
    val accentContainer: Color,
    val isChromatic: Boolean,
    val glowColor: Color = accentHighlight,
)

internal val LocalAdaptivePalette = compositionLocalOf {
    AdaptiveAccentPolicy.neutral(isDark = false).toComposePalette()
}

internal fun AdaptiveAccentArgb.toComposePalette(): AdaptiveControlsPalette = AdaptiveControlsPalette(
    accent = Color(accent),
    accentHighlight = Color(accentHighlight),
    onAccent = Color(onAccent),
    accentText = Color(accentText),
    accentContainer = Color(accentContainer),
    isChromatic = isChromatic,
    glowColor = Color(glowColor),
)

internal fun AdaptiveControlsPalette.toArgb(): AdaptiveAccentArgb = AdaptiveAccentArgb(
    accent = accent.toArgb(),
    accentHighlight = accentHighlight.toArgb(),
    onAccent = onAccent.toArgb(),
    accentText = accentText.toArgb(),
    accentContainer = accentContainer.toArgb(),
    isChromatic = isChromatic,
    glowColor = glowColor.toArgb(),
)

/**
 * Computes cover-reactive, WCAG-contrast-checked control accents with neutral glass fallbacks.
 * Never falls back to a hardcoded blue when artwork is absent or monochrome.
 */
internal object AdaptiveAccentPolicy {
    private const val HUE_BINS = 24
    private const val BIN_DEG = 360f / HUE_BINS
    private const val DARK_CARD_REF = 0xFF1C1D20.toInt()
    private const val LIGHT_CARD_REF = 0xFFEFEFF2.toInt()
    private const val PURE_WHITE = 0xFFFFFFFF.toInt()
    private const val DARK_INK = 0xFF14161A.toInt()
    const val BACKDROP_DARK_ENTER_LUMINANCE = 0.29f
    const val BACKDROP_DARK_INITIAL_LUMINANCE = 0.32f
    const val BACKDROP_DARK_EXIT_LUMINANCE = 0.35f

    fun neutral(isDark: Boolean): AdaptiveAccentArgb = if (isDark) {
        AdaptiveAccentArgb(
            accent = 0xFFDCE1EA.toInt(),
            accentHighlight = 0xFFF2F5FA.toInt(),
            onAccent = DARK_INK,
            accentText = 0xFFEDF0F5.toInt(),
            accentContainer = 0x2EDCE1EA,
            isChromatic = false,
            glowColor = 0xFFE4E7ED.toInt(),
        )
    } else {
        AdaptiveAccentArgb(
            accent = 0xFF23262C.toInt(),
            accentHighlight = 0xFF393E47.toInt(),
            onAccent = PURE_WHITE,
            accentText = 0xFF1C1F24.toInt(),
            accentContainer = 0x1F23262C,
            isChromatic = false,
            glowColor = 0xFF47505E.toInt(),
        )
    }

    /**
     * Calibrates a Tone-80 optical glow color matching lockscreen `AppleBackdropGlowColorPolicy`
     * for dark backgrounds, with a legible airy chroma-balanced counterpart for light themes.
     */
    fun resolveOpticalGlowArgb(
        tone80DarkGlow: Int,
        fallbackHighlight: Int,
        isDark: Boolean,
    ): Int {
        val raw = if (tone80DarkGlow != 0) (tone80DarkGlow or 0xFF000000.toInt()) else fallbackHighlight
        if (isDark) return raw
        val hsl = FloatArray(3)
        rgbToHsl(raw, hsl)
        val lightSat = (hsl[1] * 0.85f).coerceIn(0.06f, 0.72f)
        val lightL = (hsl[2] * 0.56f).coerceIn(0.32f, 0.52f)
        return hslToArgb(hsl[0], lightSat, lightL)
    }

    fun fromPixels(pixels: IntArray, isDark: Boolean): AdaptiveAccentArgb {
        if (pixels.isEmpty()) return neutral(isDark)

        val binWeights = FloatArray(HUE_BINS)
        val binSin = FloatArray(HUE_BINS)
        val binCos = FloatArray(HUE_BINS)
        val binSatWeight = FloatArray(HUE_BINS)
        val hsl = FloatArray(3)
        var opaqueCount = 0
        var chromaticCount = 0

        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha < 128) continue
            opaqueCount++
            rgbToHsl(pixel, hsl)
            val hue = hsl[0]
            val sat = hsl[1]
            val light = hsl[2]
            if (sat < 0.14f || light < 0.08f || light > 0.94f) continue
            chromaticCount++

            val lightFactor = (1f - abs(2f * light - 1f).pow(1.6f)).coerceIn(0.05f, 1f)
            val weight = sat.pow(1.35f) * lightFactor
            val bin = ((hue / BIN_DEG).toInt()).coerceIn(0, HUE_BINS - 1)
            val rad = hue * (PI.toFloat() / 180f)
            binWeights[bin] += weight
            binCos[bin] += cos(rad) * weight
            binSin[bin] += sin(rad) * weight
            binSatWeight[bin] += sat * weight
        }

        if (opaqueCount == 0 || chromaticCount < opaqueCount * 0.10f) {
            return neutral(isDark)
        }

        var bestBin = 0
        var bestWeight = -1f
        for (b in 0 until HUE_BINS) {
            if (binWeights[b] > bestWeight) {
                bestWeight = binWeights[b]
                bestBin = b
            }
        }
        if (bestWeight <= 0.01f) return neutral(isDark)

        var totalWeight = 0f
        var sumCos = 0f
        var sumSin = 0f
        var sumSat = 0f
        for (offset in -1..1) {
            val idx = (bestBin + offset + HUE_BINS) % HUE_BINS
            totalWeight += binWeights[idx]
            sumCos += binCos[idx]
            sumSin += binSin[idx]
            sumSat += binSatWeight[idx]
        }
        if (totalWeight <= 0.01f) return neutral(isDark)

        var avgHue = (atan2(sumSin, sumCos) * (180f / PI.toFloat()))
        if (avgHue < 0f) avgHue += 360f
        val avgSat = (sumSat / totalWeight).coerceIn(0f, 1f)
        return fromChromaticHue(avgHue, avgSat, isDark)
    }

    internal fun fromChromaticHue(hueDeg: Float, rawSaturation: Float, isDark: Boolean): AdaptiveAccentArgb {
        val hue = ((hueDeg % 360f) + 360f) % 360f
        val sat = (0.48f + (rawSaturation.coerceIn(0.14f, 1f) - 0.14f) / 0.86f * 0.28f)
            .coerceIn(0.48f, 0.76f)
        val warmGold = hue in 38f..72f
        val baseLightness = if (isDark) {
            val raw = 0.56f + if (warmGold) 0.06f else 0f
            raw.coerceIn(0.50f, 0.66f)
        } else {
            val raw = 0.42f + if (warmGold) 0.05f else 0f
            raw.coerceIn(0.36f, 0.48f)
        }
        val highlightLightness = (baseLightness + 0.08f).coerceAtMost(0.84f)

        val accent = hslToArgb(hue, sat, baseLightness)
        val accentHighlight = hslToArgb(hue, (sat * 1.03f).coerceAtMost(0.80f), highlightLightness)
        val whiteContrast = contrastRatio(PURE_WHITE, accent)
        val darkContrast = contrastRatio(DARK_INK, accent)
        val onAccent = if (whiteContrast >= 3.2f || whiteContrast >= darkContrast) PURE_WHITE else DARK_INK

        val surfaceRef = if (isDark) DARK_CARD_REF else LIGHT_CARD_REF
        val accentText = solveContrastTextArgb(hue, sat, isDark, surfaceRef)
        val containerAlpha = if (isDark) 0x2E else 0x21
        val accentContainer = (containerAlpha shl 24) or (accent and 0x00FFFFFF)

        return AdaptiveAccentArgb(
            accent = accent,
            accentHighlight = accentHighlight,
            onAccent = onAccent,
            accentText = accentText,
            accentContainer = accentContainer,
            isChromatic = true,
        )
    }

    fun harmonizedInactiveTrackArgb(
        isDark: Boolean,
        artworkActive: Boolean,
        palette: AdaptiveAccentArgb,
    ): Int {
        val base = if (isDark) 0xFF3A3D45.toInt() else 0xFFD8DCE4.toInt()
        val alpha = when {
            artworkActive && isDark -> 0xA8
            artworkActive -> 0xBC
            isDark -> 0xE6
            else -> 0xEC
        }
        val ratio = if (palette.isChromatic) {
            if (isDark) 0.14f else 0.12f
        } else {
            0f
        }
        return blendRgb(base, palette.accent, ratio, alpha)
    }

    fun blendRgb(baseArgb: Int, tintArgb: Int, ratio: Float, alpha: Int): Int {
        val t = ratio.coerceIn(0f, 1f)
        val a = alpha.coerceIn(0, 255)
        val br = (baseArgb ushr 16) and 0xFF
        val bg = (baseArgb ushr 8) and 0xFF
        val bb = baseArgb and 0xFF
        val tr = (tintArgb ushr 16) and 0xFF
        val tg = (tintArgb ushr 8) and 0xFF
        val tb = tintArgb and 0xFF
        val r = (br + (tr - br) * t).roundToInt().coerceIn(0, 255)
        val g = (bg + (tg - bg) * t).roundToInt().coerceIn(0, 255)
        val b = (bb + (tb - bb) * t).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun solveContrastTextArgb(hue: Float, sat: Float, isDark: Boolean, surfaceRef: Int): Int {
        val textSat = if (isDark) min(sat, 0.72f) else sat.coerceIn(0.52f, 0.78f)
        if (isDark) {
            var low = 0.60f
            var high = 0.92f
            repeat(10) {
                val mid = (low + high) * 0.5f
                if (contrastRatio(hslToArgb(hue, textSat, mid), surfaceRef) >= 4.7f) {
                    high = mid
                } else {
                    low = mid
                }
            }
            return hslToArgb(hue, textSat, high)
        } else {
            var low = 0.16f
            var high = 0.46f
            repeat(10) {
                val mid = (low + high) * 0.5f
                if (contrastRatio(hslToArgb(hue, textSat, mid), surfaceRef) >= 4.7f) {
                    low = mid
                } else {
                    high = mid
                }
            }
            return hslToArgb(hue, textSat, low)
        }
    }

    fun contrastRatio(fgArgb: Int, bgArgb: Int): Float {
        val l1 = relativeLuminance(fgArgb)
        val l2 = relativeLuminance(bgArgb)
        val brighter = max(l1, l2)
        val darker = min(l1, l2)
        return (brighter + 0.05f) / (darker + 0.05f)
    }

    fun sampleBackdropLuminance(
        pixels: IntArray,
        width: Int,
        height: Int,
    ): BackdropLuminanceSnapshot {
        if (pixels.isEmpty() || width <= 0 || height <= 0 || pixels.size < width * height) {
            return BackdropLuminanceSnapshot(0f, 0f, 0f)
        }
        val stepX = max(1, (width + 15) / 16)
        val stepY = max(1, (height + 23) / 24)
        val headerEndY = max(1, (height * 0.18f).roundToInt().coerceAtMost(height))
        val cardStartX = (width * 0.08f).toInt().coerceIn(0, width - 1)
        val cardEndX = max(cardStartX + 1, (width * 0.92f).roundToInt().coerceAtMost(width))
        val cardStartY = (height * 0.18f).toInt().coerceIn(0, height - 1)
        val cardEndY = max(cardStartY + 1, (height * 0.80f).roundToInt().coerceAtMost(height))

        var headerSum = 0f
        var headerCount = 0
        var cardSum = 0f
        var cardCount = 0
        var overallSum = 0f
        var overallCount = 0

        var y = 0
        while (y < height) {
            val rowOffset = y * width
            val inHeader = y < headerEndY
            val inCardY = y in cardStartY until cardEndY
            var x = 0
            while (x < width) {
                val lum = relativeLuminance(pixels[rowOffset + x])
                overallSum += lum
                overallCount++
                if (inHeader) {
                    headerSum += lum
                    headerCount++
                }
                if (inCardY && x in cardStartX until cardEndX) {
                    cardSum += lum
                    cardCount++
                }
                x += stepX
            }
            y += stepY
        }

        val overall = if (overallCount > 0) overallSum / overallCount else 0f
        val header = if (headerCount > 0) headerSum / headerCount else overall
        val card = if (cardCount > 0) cardSum / cardCount else overall
        return BackdropLuminanceSnapshot(
            headerLuminance = header.coerceIn(0f, 1f),
            cardLuminance = card.coerceIn(0f, 1f),
            overallLuminance = overall.coerceIn(0f, 1f),
        )
    }

    fun sampleBitmapLuminance(bitmap: Bitmap): BackdropLuminanceSnapshot? = runCatching {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@runCatching null
        val w = bitmap.width
        val h = bitmap.height
        val cols = min(w, 16)
        val rows = min(h, 24)
        val sampled = IntArray(cols * rows)
        for (ry in 0 until rows) {
            val sy = ((ry + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
            val rowOffset = ry * cols
            for (rx in 0 until cols) {
                val sx = ((rx + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
                sampled[rowOffset + rx] = bitmap.getPixel(sx, sy)
            }
        }
        sampleBackdropLuminance(sampled, cols, rows)
    }.getOrNull()

    /**
     * Estimates rendered GL backdrop luminance directly from cover pixels prior to async PBO readback,
     * mirroring ArtworkGlRenderer exposure, scrim, and whiteLift uniforms.
     */
    fun estimateBackdropLuminanceFromCover(
        pixels: IntArray,
        width: Int,
        height: Int,
        systemDark: Boolean,
    ): BackdropLuminanceSnapshot {
        if (pixels.isEmpty() || width <= 0 || height <= 0 || pixels.size < width * height) {
            return BackdropLuminanceSnapshot(0f, 0f, 0f)
        }
        val blackScrim = if (systemDark) 0.50f else 0.12f
        val whiteLift = if (systemDark) 0.10f else 0f
        val exposure = if (systemDark) 0f else 0.24f
        val transformed = IntArray(pixels.size)
        for (y in 0 until height) {
            val glFragCoordNormY = 1f - ((y + 0.5f) / height.toFloat())
            val lowerHalfFactor = 1f - 0.4f * (1f - 2f * glFragCoordNormY).coerceIn(0f, 1f)
            val rowOffset = y * width
            for (x in 0 until width) {
                val argb = pixels[rowOffset + x]
                var r = (((argb ushr 16) and 0xFF) / 255f) * (1f - blackScrim)
                var g = (((argb ushr 8) and 0xFF) / 255f) * (1f - blackScrim)
                var b = ((argb and 0xFF) / 255f) * (1f - blackScrim)
                if (whiteLift > 0f) {
                    r += (1f - r) * whiteLift
                    g += (1f - g) * whiteLift
                    b += (1f - b) * whiteLift
                }
                r *= lowerHalfFactor
                g *= lowerHalfFactor
                b *= lowerHalfFactor
                if (exposure > 0f) {
                    val peak = max(r, max(g, b))
                    val gain = (1f + exposure) / (1f + exposure * peak)
                    r *= gain
                    g *= gain
                    b *= gain
                }
                val ri = (r.coerceIn(0f, 1f) * 255f).roundToInt()
                val gi = (g.coerceIn(0f, 1f) * 255f).roundToInt()
                val bi = (b.coerceIn(0f, 1f) * 255f).roundToInt()
                transformed[rowOffset + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        return sampleBackdropLuminance(transformed, width, height)
    }

    fun resolveZoneDark(
        systemDark: Boolean,
        artworkActive: Boolean,
        zoneLuminance: Float?,
        previousDark: Boolean? = null,
    ): Boolean {
        if (!artworkActive || zoneLuminance == null || !zoneLuminance.isFinite()) {
            return systemDark
        }
        return when (previousDark) {
            true -> zoneLuminance < BACKDROP_DARK_EXIT_LUMINANCE
            false -> zoneLuminance <= BACKDROP_DARK_ENTER_LUMINANCE
            null -> zoneLuminance <= BACKDROP_DARK_INITIAL_LUMINANCE
        }
    }

    fun resolveEffectiveDark(
        systemDark: Boolean,
        artworkActive: Boolean,
        snapshot: BackdropLuminanceSnapshot?,
        previousDark: Boolean? = null,
    ): Boolean {
        if (!artworkActive || snapshot == null) {
            return systemDark
        }
        val bodyLuminance = (0.65f * snapshot.cardLuminance + 0.35f * snapshot.overallLuminance).coerceIn(0f, 1f)
        return resolveZoneDark(systemDark, true, bodyLuminance, previousDark)
    }

    fun relativeLuminance(argb: Int): Float {
        fun linear(channel: Int): Float {
            val s = channel / 255f
            return if (s <= 0.04045f) s / 12.92f else ((s + 0.055f) / 1.055f).pow(2.4f)
        }
        val r = linear((argb ushr 16) and 0xFF)
        val g = linear((argb ushr 8) and 0xFF)
        val b = linear(argb and 0xFF)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    fun rgbToHsl(argb: Int, out: FloatArray) {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxVal = max(r, max(g, b))
        val minVal = min(r, min(g, b))
        val delta = maxVal - minVal
        val l = (maxVal + minVal) * 0.5f
        val s = if (delta < 1e-5f) 0f else delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        val h = when {
            delta < 1e-5f -> 0f
            maxVal == r -> 60f * (((g - b) / delta) % 6f)
            maxVal == g -> 60f * ((b - r) / delta + 2f)
            else -> 60f * ((r - g) / delta + 4f)
        }.let { if (it < 0f) it + 360f else it }
        out[0] = h
        out[1] = s.coerceIn(0f, 1f)
        out[2] = l.coerceIn(0f, 1f)
    }

    fun hslToArgb(hueDeg: Float, saturation: Float, lightness: Float): Int {
        val h = ((hueDeg % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c * 0.5f
        val (rf, gf, bf) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((rf + m).coerceIn(0f, 1f) * 255f).roundToInt()
        val g = ((gf + m).coerceIn(0f, 1f) * 255f).roundToInt()
        val b = ((bf + m).coerceIn(0f, 1f) * 255f).roundToInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

@Composable
internal fun rememberArtworkAccentPalette(
    cover: ImageBitmap?,
    active: Boolean,
    isDark: Boolean,
): AdaptiveControlsPalette {
    val targetArgb by produceState(
        initialValue = AdaptiveAccentPolicy.neutral(isDark),
        cover,
        active,
        isDark,
    ) {
        value = if (active && cover != null) {
            withContext(Dispatchers.Default) {
                extractPaletteFromImage(cover, isDark)
            }
        } else {
            AdaptiveAccentPolicy.neutral(isDark)
        }
    }

    val spec = tween<Color>(durationMillis = ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing)
    val accent by animateColorAsState(Color(targetArgb.accent), spec, label = "accent")
    val accentHighlight by animateColorAsState(Color(targetArgb.accentHighlight), spec, label = "accentHighlight")
    val onAccent by animateColorAsState(Color(targetArgb.onAccent), spec, label = "onAccent")
    val accentText by animateColorAsState(Color(targetArgb.accentText), spec, label = "accentText")
    val accentContainer by animateColorAsState(Color(targetArgb.accentContainer), spec, label = "accentContainer")
    val glowColor by animateColorAsState(Color(targetArgb.glowColor), spec, label = "glowColor")
    return AdaptiveControlsPalette(
        accent = accent,
        accentHighlight = accentHighlight,
        onAccent = onAccent,
        accentText = accentText,
        accentContainer = accentContainer,
        isChromatic = targetArgb.isChromatic,
        glowColor = glowColor,
    )
}

@Composable
internal fun rememberCoverBackdropLuminance(
    cover: ImageBitmap?,
    active: Boolean,
    systemDark: Boolean,
): BackdropLuminanceSnapshot? {
    val estimated by produceState<BackdropLuminanceSnapshot?>(
        initialValue = null,
        cover,
        active,
        systemDark,
    ) {
        value = if (active && cover != null) {
            withContext(Dispatchers.Default) {
                estimateLuminanceFromImage(cover, systemDark)
            }
        } else {
            null
        }
    }
    return estimated
}

private fun estimateLuminanceFromImage(
    cover: ImageBitmap,
    systemDark: Boolean,
): BackdropLuminanceSnapshot? = runCatching {
    val src = cover.asAndroidBitmap()
    if (src.isRecycled || src.width <= 0 || src.height <= 0) return@runCatching null
    val sampleSize = 24
    val scaled = if (src.width == sampleSize && src.height == sampleSize) {
        src
    } else {
        Bitmap.createScaledBitmap(src, sampleSize, sampleSize, true)
    }
    val pixels = IntArray(scaled.width * scaled.height)
    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    val w = scaled.width
    val h = scaled.height
    if (scaled !== src) scaled.recycle()
    AdaptiveAccentPolicy.estimateBackdropLuminanceFromCover(pixels, w, h, systemDark)
}.getOrNull()

private fun extractPaletteFromImage(cover: ImageBitmap, isDark: Boolean): AdaptiveAccentArgb = runCatching {
    val src = cover.asAndroidBitmap()
    if (src.isRecycled || src.width <= 0 || src.height <= 0) {
        return AdaptiveAccentPolicy.neutral(isDark)
    }
    val sampleSize = 24
    val scaled = if (src.width == sampleSize && src.height == sampleSize) {
        src
    } else {
        Bitmap.createScaledBitmap(src, sampleSize, sampleSize, true)
    }
    val pixels = IntArray(scaled.width * scaled.height)
    scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    if (scaled !== src) scaled.recycle()
    val base = AdaptiveAccentPolicy.fromPixels(pixels, isDark)

    val glowCols = AppleBackdropGlowColorPolicy.GRID_COLS
    val glowRows = AppleBackdropGlowColorPolicy.GRID_ROWS
    val glowBmp = Bitmap.createScaledBitmap(src, glowCols, glowRows, true)
    val glowPixels = IntArray(glowCols * glowRows)
    glowBmp.getPixels(glowPixels, 0, glowCols, 0, 0, glowCols, glowRows)
    if (glowBmp !== src) glowBmp.recycle()
    val tone80 = AppleBackdropGlowColorPolicy.extractGlowColor(glowPixels, glowCols, glowRows)
    val resolvedGlow = AdaptiveAccentPolicy.resolveOpticalGlowArgb(tone80, base.accentHighlight, isDark)
    base.copy(glowColor = resolvedGlow)
}.getOrElse { AdaptiveAccentPolicy.neutral(isDark) }
