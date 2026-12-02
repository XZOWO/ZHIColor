package com.naivety.zhicolor.bridge.systemui.artwork;

import com.naivety.zhicolor.bridge.LyricAppearanceSettings;

/**
 * Pure coordination policy between lockscreen background modes (SYSTEM, SYSTEM_SHAPED, APPLE)
 * and Dynamic Artwork mount surfaces (fullscreen background, shaped foreground dual-slot, C16, card).
 */
public final class ArtworkBackgroundModePolicy {
    public enum Mode {
        SYSTEM,
        SYSTEM_SHAPED,
        APPLE;

        public static Mode fromBackgroundChoice(int choice) {
            if (choice == LyricAppearanceSettings.APPLE) return APPLE;
            if (choice == LyricAppearanceSettings.SYSTEM_SHAPED) return SYSTEM_SHAPED;
            return SYSTEM;
        }
    }

    public record Decision(
            boolean allowFullscreenBackground,
            boolean allowForegroundSlot,
            boolean allowC16Immersive,
            boolean allowCard,
            boolean forceShapedForApple,
            String reason) {}

    private ArtworkBackgroundModePolicy() {}

    public static Decision decide(
            Mode mode,
            boolean appleBackdropActiveForPackage,
            boolean systemShapedActiveForPackage,
            boolean artworkImmersiveEnabled) {
        if (mode == Mode.APPLE && appleBackdropActiveForPackage) {
            return new Decision(
                    false,
                    true,
                    true,
                    true,
                    true,
                    "apple_backdrop_foreground_only");
        }
        if (mode == Mode.SYSTEM_SHAPED && systemShapedActiveForPackage) {
            return new Decision(
                    false,
                    true,
                    true,
                    true,
                    false,
                    "system_shaped_foreground_only");
        }
        return new Decision(
                true,
                true,
                true,
                true,
                false,
                "native_full");
    }
}
