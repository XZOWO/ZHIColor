package com.naivety.zhicolor.ui.components.background

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Synthesizes a curated multi-tone luminous ambient aurora texture for [ArtworkGlRenderer]
 * when no music is playing, so the app displays a flowing iridescent backdrop instead of a
 * flat solid white/black screen and transitions seamlessly into real album artwork.
 */
internal object AmbientFlowArtwork {
    const val IDLE_TRACK_KEY_LIGHT = "__ambient_idle_light__"
    const val IDLE_TRACK_KEY_DARK = "__ambient_idle_dark__"
    private const val TEXTURE_SIZE = 256

    @Volatile private var cachedLight: ImageBitmap? = null
    @Volatile private var cachedDark: ImageBitmap? = null

    private data class ColorCloud(
        val cx: Float,
        val cy: Float,
        val radius: Float,
        val r: Float,
        val g: Float,
        val b: Float,
        val weight: Float,
    )

    private val lightClouds = arrayOf(
        ColorCloud(0.20f, 0.22f, 0.50f, 142f, 198f, 252f, 0.92f), // luminous cerulean sky
        ColorCloud(0.82f, 0.20f, 0.48f, 198f, 174f, 250f, 0.88f), // iris lavender
        ColorCloud(0.26f, 0.78f, 0.52f, 146f, 228f, 236f, 0.88f), // glacier aqua
        ColorCloud(0.80f, 0.76f, 0.48f, 250f, 186f, 212f, 0.85f), // rose champagne
        ColorCloud(0.52f, 0.48f, 0.40f, 244f, 248f, 255f, 0.54f), // pearlescent silk highlight
    )

    private val darkClouds = arrayOf(
        ColorCloud(0.20f, 0.22f, 0.50f, 44f, 98f, 230f, 0.95f),  // sapphire cobalt
        ColorCloud(0.82f, 0.20f, 0.48f, 142f, 70f, 234f, 0.90f), // amethyst violet
        ColorCloud(0.26f, 0.78f, 0.52f, 28f, 196f, 210f, 0.88f), // aurora teal
        ColorCloud(0.80f, 0.76f, 0.48f, 216f, 76f, 142f, 0.84f), // ember rose
        ColorCloud(0.52f, 0.48f, 0.40f, 68f, 84f, 198f, 0.54f),  // indigo mist
    )

    fun trackKey(systemDark: Boolean): String =
        if (systemDark) IDLE_TRACK_KEY_DARK else IDLE_TRACK_KEY_LIGHT

    fun obtain(systemDark: Boolean): ImageBitmap {
        if (systemDark) {
            cachedDark?.let { return it }
            synchronized(this) {
                cachedDark?.let { return it }
                return buildImageBitmap(dark = true).also { cachedDark = it }
            }
        }
        cachedLight?.let { return it }
        synchronized(this) {
            cachedLight?.let { return it }
            return buildImageBitmap(dark = false).also { cachedLight = it }
        }
    }

    private fun buildImageBitmap(dark: Boolean): ImageBitmap {
        val pixels = generatePixels(TEXTURE_SIZE, TEXTURE_SIZE, dark)
        val bitmap = Bitmap.createBitmap(TEXTURE_SIZE, TEXTURE_SIZE, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, TEXTURE_SIZE, 0, 0, TEXTURE_SIZE, TEXTURE_SIZE)
        return bitmap.asImageBitmap()
    }

    /** Pure-JVM pixel generator suitable for direct unit testing of chromaticity and luminance. */
    fun generatePixels(width: Int, height: Int, dark: Boolean): IntArray {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val pixels = IntArray(safeW * safeH)
        val clouds = if (dark) darkClouds else lightClouds
        val baseR = if (dark) 16f else 222f
        val baseG = if (dark) 26f else 232f
        val baseB = if (dark) 52f else 250f
        val baseWeight = 0.55f

        for (y in 0 until safeH) {
            val ny = (y + 0.5f) / safeH.toFloat()
            val rowOffset = y * safeW
            for (x in 0 until safeW) {
                val nx = (x + 0.5f) / safeW.toFloat()
                // Subtle diagonal harmonic ripple keeps color bands fluid during slow rotation.
                val swirl = 0.035f * sin((nx * 4.2f + ny * 3.1f) * 3.1415927f)
                val sx = nx + swirl
                val sy = ny - swirl * 0.8f

                var sumW = baseWeight
                var accR = baseR * baseWeight
                var accG = baseG * baseWeight
                var accB = baseB * baseWeight

                for (cloud in clouds) {
                    val dx = sx - cloud.cx
                    val dy = sy - cloud.cy
                    val invR = 1f / cloud.radius
                    val d2 = (dx * dx + dy * dy) * (invR * invR)
                    val w = cloud.weight * exp(-1.65f * d2)
                    sumW += w
                    accR += cloud.r * w
                    accG += cloud.g * w
                    accB += cloud.b * w
                }

                val ri = (accR / sumW).roundToInt().coerceIn(0, 255)
                val gi = (accG / sumW).roundToInt().coerceIn(0, 255)
                val bi = (accB / sumW).roundToInt().coerceIn(0, 255)
                pixels[rowOffset + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        return pixels
    }
}
