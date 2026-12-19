package com.naivety.zhicolor.ui.components.background

import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleBackdropParityTest {

    @Test
    fun iosUniformDefaultsMatchMediaCoreUiConstants() {
        assertEquals(0.5f, ArtworkGlRenderer.blackScrimAlpha(dark = true), 1e-6f)
        assertEquals(0.35f, ArtworkGlRenderer.blackScrimAlpha(dark = false), 1e-6f)
        assertEquals(0.1f, ArtworkGlRenderer.whiteScrimAlpha(), 1e-6f)
        assertEquals(85f, ArtworkGlRenderer.blurRadiusDp(wide = false), 1e-6f)
        assertEquals(120f, ArtworkGlRenderer.blurRadiusDp(wide = true), 1e-6f)
    }

    @Test
    fun gaussianKernelsSumToOneWithNoTruncationUpToDensityFour() {
        val densities = listOf(2f, 3f, 3.5f, 4f)
        for (wide in listOf(false, true)) {
            val baseDp = ArtworkGlRenderer.blurRadiusDp(wide)
            for (density in densities) {
                val sigma = baseDp * density / 8f
                val kernel = ArtworkGlRenderer.gaussianKernel(sigma)
                val expectedRadius = ceil(3.0 * sigma).toInt()
                val expectedPairs = (expectedRadius + 1) / 2
                assertTrue("Expected non-empty kernel for sigma=$sigma", kernel.tapCount in 1..96)
                assertEquals("Unexpected truncation for wide=$wide density=$density", expectedPairs, kernel.tapCount)

                var weightSum = kernel.centerWeight.toDouble()
                var previousOffset = 0f
                for (i in 0 until kernel.tapCount) {
                    val offset = kernel.pairedTaps[i * 2]
                    val pairWeight = kernel.pairedTaps[i * 2 + 1]
                    assertTrue("Offset $offset must increase and fit within 192", offset > previousOffset && offset <= 192f)
                    assertTrue("Weight must stay non-negative", pairWeight >= 0f)
                    previousOffset = offset
                    weightSum += 2.0 * pairWeight
                }
                assertEquals("Kernel weight sum drifted for sigma=$sigma", 1.0, weightSum, 1e-4)
            }
        }
    }

    @Test
    fun zeroBorderNormalizedConvolutionPreservesBorderColorsAndOutOfGamutDynamicRange() {
        val size = 160
        val sigma = 85f * 3f / 8f
        val kernel = ArtworkGlRenderer.gaussianKernel(sigma)
        // Simulates high-saturation rotation output (e.g. >1 and <0 channels) in RGBA16F.
        val srcR = 1.45f
        val srcG = -0.35f
        val srcB = 0.42f

        fun sampleZeroBorder(u: Float, value: Float): Float =
            if (u < 0f || u > 1f) 0f else value

        fun convolve1D(pixelIndex: Int, value: Float): Float {
            val u = (pixelIndex + 0.5f) / size.toFloat()
            val invN = 1f / size.toFloat()
            var sum = sampleZeroBorder(u, value) * kernel.centerWeight
            for (i in 0 until kernel.tapCount) {
                val offset = kernel.pairedTaps[i * 2] * invN
                val weight = kernel.pairedTaps[i * 2 + 1]
                sum += (sampleZeroBorder(u + offset, value) + sampleZeroBorder(u - offset, value)) * weight
            }
            return sum
        }

        for (x in listOf(0, 1, size / 2, size - 1)) {
            val r = convolve1D(x, srcR)
            val g = convolve1D(x, srcG)
            val b = convolve1D(x, srcB)
            val a = convolve1D(x, 1f)
            if (x == 0 || x == size - 1) {
                assertTrue("Zero-border convolution must attenuate alpha at edge (x=$x, a=$a)", a < 0.7f)
            }
            val normR = r / a
            val normG = g / a
            val normB = b / a
            assertEquals(srcR, normR, 1e-4f)
            assertEquals(srcG, normG, 1e-4f)
            assertEquals(srcB, normB, 1e-4f)

            val liftedR = normR + (1f - normR) * ArtworkGlRenderer.whiteScrimAlpha()
            val liftedG = normG + (1f - normG) * ArtworkGlRenderer.whiteScrimAlpha()
            val liftedB = normB + (1f - normB) * ArtworkGlRenderer.whiteScrimAlpha()
            assertEquals(1.405f, liftedR, 1e-4f)
            assertEquals(-0.215f, liftedG, 1e-4f)
            assertEquals(0.478f, liftedB, 1e-4f)
            assertEquals(1f, liftedR.coerceIn(0f, 1f), 1e-6f)
            assertEquals(0f, liftedG.coerceIn(0f, 1f), 1e-6f)
            assertEquals(0.478f, liftedB.coerceIn(0f, 1f), 1e-4f)
        }
    }
}
