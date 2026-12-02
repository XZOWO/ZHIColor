package com.naivety.zhicolor.bridge;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class AppleBackdropGlowColorPolicyTest {
    private static int[] filledGrid(int argb) {
        int[] samples = new int[AppleBackdropGlowColorPolicy.SAMPLE_COUNT];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = argb;
        }
        return samples;
    }

    private static float hueOf(int argb) {
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float g = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float delta = max - min;
        if (delta <= 1.0e-5f) {
            return 0.0f;
        }
        float hue;
        if (max == r) {
            hue = 60.0f * (((g - b) / delta) % 6.0f);
        } else if (max == g) {
            hue = 60.0f * (((b - r) / delta) + 2.0f);
        } else {
            hue = 60.0f * (((r - g) / delta) + 4.0f);
        }
        return hue < 0.0f ? hue + 360.0f : hue;
    }

    private static float saturationOf(int argb) {
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float g = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        return max <= 1.0e-5f ? 0.0f : ((max - min) / max);
    }

    private static float valueOf(int argb) {
        int max = Math.max((argb >>> 16) & 0xFF, Math.max((argb >>> 8) & 0xFF, argb & 0xFF));
        return max / 255.0f;
    }

    @Test
    public void extractsMatchingTone80HueForSolidBackdrops() {
        int redGlow = AppleBackdropGlowColorPolicy.extractGlowColor(
                filledGrid(0xFFC82828),
                AppleBackdropGlowColorPolicy.GRID_COLS,
                AppleBackdropGlowColorPolicy.GRID_ROWS);
        assertNotEquals(0, redGlow);
        assertTrue("Expected red hue, got " + hueOf(redGlow),
                hueOf(redGlow) <= 20.0f || hueOf(redGlow) >= 340.0f);
        assertTrue("Expected Tone-80 brightness >= 0.84", valueOf(redGlow) >= 0.84f);

        int greenGlow = AppleBackdropGlowColorPolicy.extractGlowColor(
                filledGrid(0xFF28B848),
                AppleBackdropGlowColorPolicy.GRID_COLS,
                AppleBackdropGlowColorPolicy.GRID_ROWS);
        assertTrue("Expected green hue around 132, got " + hueOf(greenGlow),
                Math.abs(hueOf(greenGlow) - 132.0f) <= 20.0f);
    }

    @Test
    public void compensatesLowerHalfPinchScrimDarkening() {
        int[] samples = new int[AppleBackdropGlowColorPolicy.SAMPLE_COUNT];
        for (int row = 0; row < AppleBackdropGlowColorPolicy.GRID_ROWS; row++) {
            float ny = (row + 0.5f) / AppleBackdropGlowColorPolicy.GRID_ROWS;
            float scrimFactor = ny <= 0.5f ? 1.0f : Math.max(0.6f, 1.0f - 0.4f * ((ny - 0.5f) * 2.0f));
            int r = row < 8 ? 16 : Math.round(210 * scrimFactor);
            int g = row < 8 ? 16 : Math.round(60 * scrimFactor);
            int b = row < 8 ? 16 : Math.round(40 * scrimFactor);
            int color = 0xFF000000 | (r << 16) | (g << 8) | b;
            for (int col = 0; col < AppleBackdropGlowColorPolicy.GRID_COLS; col++) {
                samples[row * AppleBackdropGlowColorPolicy.GRID_COLS + col] = color;
            }
        }

        int glow = AppleBackdropGlowColorPolicy.extractGlowColor(
                samples,
                AppleBackdropGlowColorPolicy.GRID_COLS,
                AppleBackdropGlowColorPolicy.GRID_ROWS);
        assertTrue("Expected warm orange-red hue, got " + hueOf(glow),
                hueOf(glow) <= 28.0f || hueOf(glow) >= 345.0f);
        assertTrue("Expected scrim-compensated high brightness", valueOf(glow) >= 0.85f);
    }

    @Test
    public void weightsControlAreaBandOverUpperRows() {
        int[] samples = new int[AppleBackdropGlowColorPolicy.SAMPLE_COUNT];
        for (int row = 0; row < AppleBackdropGlowColorPolicy.GRID_ROWS; row++) {
            int rowColor = row < 6 ? 0xFFE68A1E : 0xFF1CC8B8;
            for (int col = 0; col < AppleBackdropGlowColorPolicy.GRID_COLS; col++) {
                samples[row * AppleBackdropGlowColorPolicy.GRID_COLS + col] = rowColor;
            }
        }

        int glow = AppleBackdropGlowColorPolicy.extractGlowColor(
                samples,
                AppleBackdropGlowColorPolicy.GRID_COLS,
                AppleBackdropGlowColorPolicy.GRID_ROWS);
        float hue = hueOf(glow);
        assertTrue("Expected control-area teal hue ~174, got " + hue,
                hue >= 145.0f && hue <= 205.0f);
    }

    @Test
    public void fallsBackToSilverWhiteOnAchromaticBackdrop() {
        int glow = AppleBackdropGlowColorPolicy.extractGlowColor(
                filledGrid(0xFF424242),
                AppleBackdropGlowColorPolicy.GRID_COLS,
                AppleBackdropGlowColorPolicy.GRID_ROWS);
        assertTrue("Expected low saturation for grayscale, got " + saturationOf(glow),
                saturationOf(glow) <= 0.10f);
        assertTrue("Expected luminous silver-white fallback, got " + valueOf(glow),
                valueOf(glow) >= 0.84f);
    }

    @Test
    public void boostsBlueVioletLuminosityAndSaturation() {
        int glow = AppleBackdropGlowColorPolicy.extractGlowColor(
                filledGrid(0xFF3A449C),
                AppleBackdropGlowColorPolicy.GRID_COLS,
                AppleBackdropGlowColorPolicy.GRID_ROWS);
        assertTrue("Expected blue-violet hue boost, got sat=" + saturationOf(glow) + ", val=" + valueOf(glow),
                saturationOf(glow) >= 0.55f && valueOf(glow) >= 0.88f);
    }

    @Test
    public void blendAndSignificanceFilterFrameNoise() {
        int start = 0xFFFF8080;
        int target = 0xFF80FFFF;
        assertEquals(start, AppleBackdropGlowColorPolicy.blendGlowColor(start, target, 0.0f));
        assertEquals(target, AppleBackdropGlowColorPolicy.blendGlowColor(start, target, 1.0f));
        assertEquals(0, AppleBackdropGlowColorPolicy.blendGlowColor(start, 0, 0.5f));
        assertEquals(target, AppleBackdropGlowColorPolicy.blendGlowColor(0, target, 0.5f));

        assertFalse(AppleBackdropGlowColorPolicy.isSignificantColorChange(0xFFE08060, 0xFFE38262));
        assertTrue(AppleBackdropGlowColorPolicy.isSignificantColorChange(0xFFE08060, 0xFF6080E0));
        assertTrue(AppleBackdropGlowColorPolicy.isSignificantColorChange(0, 0xFFE08060));
    }
}
