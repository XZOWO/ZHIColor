package com.naivety.zhicolor.bridge;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class LockscreenAppleContrastPolicyTest {

    @Test
    public void samplesDistinctLyricsAndCardZones() {
        int cols = 12;
        int rows = 16;
        int[] samples = new int[cols * rows];
        // Upper 60% bright white (lyrics zone), lower 40% dark navy (card zone)
        for (int r = 0; r < rows; r++) {
            int color = r < 10 ? 0xFFF2F4F8 : 0xFF141824;
            Arrays.fill(samples, r * cols, (r + 1) * cols, color);
        }

        LockscreenAppleContrastPolicy.ZoneLuminance zones =
                LockscreenAppleContrastPolicy.sampleBackdropZoneLuminance(samples, cols, rows);
        assertTrue("Lyrics zone should be bright: " + zones.lyricsLuminance,
                zones.lyricsLuminance > 0.70f);
        assertTrue("Card zone should be dark: " + zones.cardLuminance,
                zones.cardLuminance < 0.12f);
    }

    @Test
    public void hysteresisPreventsOscillationAndHonorsSafetyGates() {
        // Inactive Apple backdrop or AOD always forces lightBackdrop = false.
        assertFalse(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(false, false, 0.90f, true));
        assertFalse(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(true, true, 0.90f, true));
        assertFalse(LockscreenAppleContrastPolicy.resolveCardLightBackdrop(false, false, 0.90f, true));
        assertFalse(LockscreenAppleContrastPolicy.resolveCardLightBackdrop(true, true, 0.90f, true));

        // Initial evaluation enters light above initial threshold.
        assertTrue(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(true, false, 0.34f, null));
        assertFalse(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(true, false, 0.30f, null));

        // Hysteresis band [0.29, 0.35): stays dark until >= 0.35, stays light until <= 0.29.
        assertFalse(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(true, false, 0.33f, false));
        assertTrue(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(true, false, 0.36f, false));
        assertTrue(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(true, false, 0.31f, true));
        assertFalse(LockscreenAppleContrastPolicy.resolveLyricsLightBackdrop(true, false, 0.28f, true));
    }

    @Test
    public void whiteDefaultLyricsSwitchToHighContrastDarkInkOnWhiteBackdrop() {
        LyricUiConfig defaults = LyricUiConfig.defaults();
        LockscreenAppleContrastPolicy.ResolvedLyricColors darkMode =
                LockscreenAppleContrastPolicy.resolveLockscreenLyricColors(defaults, false, 0.15f);
        assertFalse(darkMode.darkTextActive);
        assertEquals(0xFFFFFFFF, darkMode.baseArgb);
        assertEquals(1f, darkMode.glowScale, 0.001f);

        LockscreenAppleContrastPolicy.ResolvedLyricColors lightMode =
                LockscreenAppleContrastPolicy.resolveLockscreenLyricColors(defaults, true, 0.88f);
        assertTrue(lightMode.darkTextActive);
        assertEquals(LockscreenAppleContrastPolicy.DARK_INK_RGB, lightMode.baseArgb);
        assertEquals(LockscreenAppleContrastPolicy.DARK_INK_RGB, lightMode.primaryArgb);
        assertEquals(0f, lightMode.glowScale, 0.001f);
        assertTrue("Dark ink on bright backdrop must meet strong WCAG contrast",
                LockscreenAppleContrastPolicy.contrastRatio(lightMode.primaryArgb, 0xFFECEEF2) >= 10f);
    }

    @Test
    public void brightChromaticCustomPrimaryDarkensForLegibilityOnBrightBackdrop() {
        LyricUiConfig yellowPrimary = new LyricUiConfig.Builder(LyricUiConfig.defaults())
                .primaryColor("#FFEE88")
                .build();
        LockscreenAppleContrastPolicy.ResolvedLyricColors resolved =
                LockscreenAppleContrastPolicy.resolveLockscreenLyricColors(yellowPrimary, true, 0.85f);
        assertTrue(resolved.darkTextActive);
        assertEquals(LockscreenAppleContrastPolicy.DARK_INK_RGB, resolved.baseArgb);
        float contrast = LockscreenAppleContrastPolicy.contrastRatio(resolved.primaryArgb, 0xFFE8EAEE);
        assertTrue("Darkened chromatic primary must maintain >= 3.5:1 contrast, got " + contrast,
                contrast >= 3.5f);
    }
}
