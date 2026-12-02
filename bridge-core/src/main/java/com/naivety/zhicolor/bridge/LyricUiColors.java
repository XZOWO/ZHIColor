package com.naivety.zhicolor.bridge;

final class LyricUiColors {
    private static final String BASE_LYRIC_COLOR = "#FFFFFF";
    private static final int PLAYED_ALPHA = 0xF0;
    private static final int GLOW_SHADOW_ALPHA = 0xBA;
    private static final int GLOW_FILL_ALPHA = 0x32;

    private LyricUiColors() {
    }

    static int inactive(LyricUiConfig config) {
        return inactive(config, BASE_LYRIC_COLOR);
    }

    static int inactive(LyricUiConfig config, String baseColorHex) {
        return withAlpha(
                normalizeBaseColorHex(baseColorHex),
                LyricVisualAlphaPolicy.inactiveMainAlpha(config));
    }

    static int focusedInactive(LyricUiConfig config) {
        return focusedInactive(config, BASE_LYRIC_COLOR);
    }

    static int focusedInactive(LyricUiConfig config, String baseColorHex) {
        return withAlpha(
                normalizeBaseColorHex(baseColorHex),
                LyricVisualAlphaPolicy.currentUnrevealedAlpha(config));
    }

    static int active(LyricUiConfig config) {
        return active(config, config.primaryColor);
    }

    static int active(LyricUiConfig config, String primaryColorHex) {
        return withAlpha(
                normalizeColorHex(primaryColorHex, config.primaryColor),
                LyricVisualAlphaPolicy.activeAlpha(config));
    }

    static int played(LyricUiConfig config) {
        return played(config, config.primaryColor);
    }

    static int played(LyricUiConfig config, String primaryColorHex) {
        return withAlpha(normalizeColorHex(primaryColorHex, config.primaryColor), PLAYED_ALPHA);
    }

    static int[] activeFeatherColors(LyricUiConfig config) {
        return activeFeatherColors(config.primaryColor);
    }

    static int[] activeFeatherColors(String primaryColorHex) {
        String safe = normalizeColorHex(primaryColorHex, BASE_LYRIC_COLOR);
        return new int[]{
                withAlpha(safe, 0xFF),
                withAlpha(safe, 0xF6),
                withAlpha(safe, 0xD9),
                withAlpha(safe, 0x9A),
                withAlpha(safe, 0x48),
                withAlpha(safe, 0x10),
                withAlpha(safe, 0x00)
        };
    }

    static int activeTranslation(LyricUiConfig config) {
        return activeTranslation(config, BASE_LYRIC_COLOR);
    }

    static int activeTranslation(LyricUiConfig config, String baseColorHex) {
        return withAlpha(
                normalizeBaseColorHex(baseColorHex),
                LyricVisualAlphaPolicy.activeTranslationAlpha(config));
    }

    static int activeTranslationProgress(LyricUiConfig config) {
        return activeTranslationProgress(config, config.primaryColor);
    }

    static int activeTranslationProgress(LyricUiConfig config, String primaryColorHex) {
        return withAlpha(
                normalizeColorHex(primaryColorHex, config.primaryColor),
                LyricVisualAlphaPolicy.activeTranslationProgressAlpha(config));
    }

    static int translationBase(LyricUiConfig config, boolean activeLine) {
        return translationBase(config, activeLine, BASE_LYRIC_COLOR);
    }

    static int translationBase(LyricUiConfig config, boolean activeLine, String baseColorHex) {
        return activeLine
                ? activeTranslation(config, baseColorHex)
                : withAlpha(
                        normalizeBaseColorHex(baseColorHex),
                        LyricVisualAlphaPolicy.inactiveTranslationAlpha(config));
    }

    static int glowShadow(LyricUiConfig config) {
        return glowShadow(config, config.glowColor, 1f);
    }

    static int glowShadow(LyricUiConfig config, String glowColorHex, float glowScale) {
        float clampedScale = Math.max(0f, Math.min(1f, glowScale));
        int alpha = config.glowEnabled
                ? Math.round(GLOW_SHADOW_ALPHA * (config.glowIntensityPercent / 100f) * clampedScale)
                : 0;
        return withAlpha(normalizeColorHex(glowColorHex, config.glowColor), Math.max(0, Math.min(255, alpha)));
    }

    static int glowFill(LyricUiConfig config) {
        return glowFill(config, config.primaryColor, 1f);
    }

    static int glowFill(LyricUiConfig config, String primaryColorHex, float glowScale) {
        float clampedScale = Math.max(0f, Math.min(1f, glowScale));
        int alpha = config.glowEnabled
                ? Math.round(GLOW_FILL_ALPHA * (config.glowIntensityPercent / 100f) * clampedScale)
                : 0;
        return withAlpha(normalizeColorHex(primaryColorHex, config.primaryColor), Math.max(0, Math.min(255, alpha)));
    }

    private static String normalizeBaseColorHex(String baseColorHex) {
        return normalizeColorHex(baseColorHex, BASE_LYRIC_COLOR);
    }

    private static String normalizeColorHex(String colorHex, String fallbackHex) {
        String safeFallback = fallbackHex != null && fallbackHex.length() == 7 && fallbackHex.charAt(0) == '#'
                ? fallbackHex
                : BASE_LYRIC_COLOR;
        if (colorHex == null || colorHex.length() != 7 || colorHex.charAt(0) != '#') {
            return safeFallback;
        }
        try {
            Integer.parseInt(colorHex.substring(1), 16);
            return colorHex;
        } catch (NumberFormatException ignored) {
            return safeFallback;
        }
    }

    private static int withAlpha(String rgb, int alpha) {
        int value = Integer.parseInt(rgb.substring(1), 16);
        return (alpha << 24) | value;
    }

    static int blend(int fromColor, int toColor, float amount) {
        float progress = Math.max(0f, Math.min(1f, amount));
        int fromA = (fromColor >>> 24) & 0xFF;
        int fromR = (fromColor >>> 16) & 0xFF;
        int fromG = (fromColor >>> 8) & 0xFF;
        int fromB = fromColor & 0xFF;
        int toA = (toColor >>> 24) & 0xFF;
        int toR = (toColor >>> 16) & 0xFF;
        int toG = (toColor >>> 8) & 0xFF;
        int toB = toColor & 0xFF;
        int a = Math.round(fromA + (toA - fromA) * progress);
        int r = Math.round(fromR + (toR - fromR) * progress);
        int g = Math.round(fromG + (toG - fromG) * progress);
        int b = Math.round(fromB + (toB - fromB) * progress);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
