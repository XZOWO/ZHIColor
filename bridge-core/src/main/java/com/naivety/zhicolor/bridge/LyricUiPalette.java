package com.naivety.zhicolor.bridge;

/** Immutable parsed renderer colors for one {@link LyricUiConfig} snapshot. */
final class LyricUiPalette {
    final int inactive;
    final int focusedInactive;
    final int active;
    final int played;
    final int activeTranslation;
    final int inactiveTranslation;
    final int activeTranslationProgress;
    final int glowShadow;
    final int glowFill;
    final int[] activeFeatherColors;

    private LyricUiPalette(
            int inactive,
            int focusedInactive,
            int active,
            int played,
            int activeTranslation,
            int inactiveTranslation,
            int activeTranslationProgress,
            int glowShadow,
            int glowFill,
            int[] activeFeatherColors) {
        this.inactive = inactive;
        this.focusedInactive = focusedInactive;
        this.active = active;
        this.played = played;
        this.activeTranslation = activeTranslation;
        this.inactiveTranslation = inactiveTranslation;
        this.activeTranslationProgress = activeTranslationProgress;
        this.glowShadow = glowShadow;
        this.glowFill = glowFill;
        this.activeFeatherColors = activeFeatherColors;
    }

    static LyricUiPalette from(LyricUiConfig config) {
        return from(config, "#FFFFFF");
    }

    static LyricUiPalette from(LyricUiConfig config, String baseColorHex) {
        return from(config, baseColorHex, null, null, 1f);
    }

    static LyricUiPalette from(
            LyricUiConfig config,
            String baseColorHex,
            String primaryColorOverrideHex,
            String glowColorOverrideHex,
            float glowScale) {
        LyricUiConfig safeConfig = config == null ? LyricUiConfig.defaults() : config;
        String effectivePrimary = primaryColorOverrideHex != null ? primaryColorOverrideHex : safeConfig.primaryColor;
        String effectiveGlow = glowColorOverrideHex != null ? glowColorOverrideHex : safeConfig.glowColor;
        return new LyricUiPalette(
                LyricUiColors.inactive(safeConfig, baseColorHex),
                LyricUiColors.focusedInactive(safeConfig, baseColorHex),
                LyricUiColors.active(safeConfig, effectivePrimary),
                LyricUiColors.played(safeConfig, effectivePrimary),
                LyricUiColors.activeTranslation(safeConfig, baseColorHex),
                LyricUiColors.translationBase(safeConfig, false, baseColorHex),
                LyricUiColors.activeTranslationProgress(safeConfig, effectivePrimary),
                LyricUiColors.glowShadow(safeConfig, effectiveGlow, glowScale),
                LyricUiColors.glowFill(safeConfig, effectivePrimary, glowScale),
                LyricUiColors.activeFeatherColors(effectivePrimary));
    }

    int translationBase(boolean activeLine) {
        return activeLine ? activeTranslation : inactiveTranslation;
    }
}
