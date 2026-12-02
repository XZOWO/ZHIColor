package com.naivety.zhicolor.bridge;

/**
 * Pure-JVM backdrop luminance sensing and WCAG contrast calibration for the lockscreen
 * Apple artwork backdrop, ensuring both lockscreen lyrics and media card text/icons adapt
 * cleanly when a bright/white Apple background is rendered.
 */
public final class LockscreenAppleContrastPolicy {
    public static final float LYRICS_LIGHT_ENTER_LUMINANCE = 0.35f;
    public static final float LYRICS_LIGHT_INITIAL_LUMINANCE = 0.32f;
    public static final float LYRICS_LIGHT_EXIT_LUMINANCE = 0.29f;

    public static final float CARD_LIGHT_ENTER_LUMINANCE = 0.36f;
    public static final float CARD_LIGHT_INITIAL_LUMINANCE = 0.33f;
    public static final float CARD_LIGHT_EXIT_LUMINANCE = 0.29f;

    public static final int DARK_INK_RGB = 0xFF181B20;
    public static final int LIGHT_INK_RGB = 0xFFFFFFFF;
    private static final float LIGHT_GLOW_LUMINANCE_THRESHOLD = 0.25f;

    private LockscreenAppleContrastPolicy() {
    }

    public static final class ZoneLuminance {
        public final float lyricsLuminance;
        public final float cardLuminance;
        public final float overallLuminance;

        public ZoneLuminance(float lyricsLuminance, float cardLuminance, float overallLuminance) {
            this.lyricsLuminance = clampUnit(lyricsLuminance);
            this.cardLuminance = clampUnit(cardLuminance);
            this.overallLuminance = clampUnit(overallLuminance);
        }
    }

    public static final class ResolvedLyricColors {
        public final int primaryArgb;
        public final int baseArgb;
        public final int glowArgb;
        public final float glowScale;
        public final boolean darkTextActive;

        public ResolvedLyricColors(
                int primaryArgb,
                int baseArgb,
                int glowArgb,
                float glowScale,
                boolean darkTextActive) {
            this.primaryArgb = primaryArgb | 0xFF000000;
            this.baseArgb = baseArgb | 0xFF000000;
            this.glowArgb = glowArgb | 0xFF000000;
            this.glowScale = clampUnit(glowScale);
            this.darkTextActive = darkTextActive;
        }
    }

    /**
     * Samples zone luminances directly from the rendered Apple backdrop grid (e.g. 12x16)
     * without extra bitmap reads.
     */
    public static ZoneLuminance sampleBackdropZoneLuminance(int[] samples, int cols, int rows) {
        if (samples == null || cols <= 0 || rows <= 0 || samples.length < cols * rows) {
            return new ZoneLuminance(0f, 0f, 0f);
        }
        int lyricsStartRow = Math.min(rows - 1, Math.max(0, Math.round(rows * 0.08f)));
        int lyricsEndRow = Math.max(lyricsStartRow + 1, Math.min(rows, Math.round(rows * 0.68f)));
        int cardStartRow = Math.min(rows - 1, Math.max(0, Math.round(rows * 0.62f)));
        int cardEndRow = Math.max(cardStartRow + 1, Math.min(rows, Math.round(rows * 0.94f)));
        int colStart = cols >= 4 ? 1 : 0;
        int colEnd = cols >= 4 ? (cols - 1) : cols;

        float lyricsSum = 0f;
        int lyricsCount = 0;
        float cardSum = 0f;
        int cardCount = 0;
        float overallSum = 0f;
        int overallCount = 0;

        for (int r = 0; r < rows; r++) {
            int rowBase = r * cols;
            boolean inLyricsY = r >= lyricsStartRow && r < lyricsEndRow;
            boolean inCardY = r >= cardStartRow && r < cardEndRow;
            for (int c = 0; c < cols; c++) {
                int argb = samples[rowBase + c];
                if (((argb >>> 24) & 0xFF) < 8) {
                    continue;
                }
                float lum = relativeLuminance(argb);
                overallSum += lum;
                overallCount++;
                if (c >= colStart && c < colEnd) {
                    if (inLyricsY) {
                        lyricsSum += lum;
                        lyricsCount++;
                    }
                    if (inCardY) {
                        cardSum += lum;
                        cardCount++;
                    }
                }
            }
        }
        float overall = overallCount > 0 ? overallSum / overallCount : 0f;
        float lyrics = lyricsCount > 0 ? lyricsSum / lyricsCount : overall;
        float card = cardCount > 0 ? cardSum / cardCount : overall;
        return new ZoneLuminance(lyrics, card, overall);
    }

    public static boolean resolveLyricsLightBackdrop(
            boolean appleBackdropActive,
            boolean aodActive,
            float lyricsLuminance,
            Boolean previousLightBackdrop) {
        if (!appleBackdropActive || aodActive || !Float.isFinite(lyricsLuminance) || lyricsLuminance < 0f) {
            return false;
        }
        if (previousLightBackdrop == null) {
            return lyricsLuminance > LYRICS_LIGHT_INITIAL_LUMINANCE;
        }
        return previousLightBackdrop
                ? lyricsLuminance > LYRICS_LIGHT_EXIT_LUMINANCE
                : lyricsLuminance >= LYRICS_LIGHT_ENTER_LUMINANCE;
    }

    public static boolean resolveCardLightBackdrop(
            boolean appleBackdropActive,
            boolean aodActive,
            float cardLuminance,
            Boolean previousLightBackdrop) {
        if (!appleBackdropActive || aodActive || !Float.isFinite(cardLuminance) || cardLuminance < 0f) {
            return false;
        }
        if (previousLightBackdrop == null) {
            return cardLuminance > CARD_LIGHT_INITIAL_LUMINANCE;
        }
        return previousLightBackdrop
                ? cardLuminance > CARD_LIGHT_EXIT_LUMINANCE
                : cardLuminance >= CARD_LIGHT_ENTER_LUMINANCE;
    }

    public static ResolvedLyricColors resolveLockscreenLyricColors(
            LyricUiConfig config,
            boolean lightBackdrop,
            float lyricsLuminance) {
        LyricUiConfig safe = config == null ? LyricUiConfig.defaults() : config;
        int rawPrimary = parseOpaqueHexRgb(safe.primaryColor, LIGHT_INK_RGB);
        int rawGlow = parseOpaqueHexRgb(safe.glowColor, 0xFFFFD68A);
        if (!lightBackdrop) {
            return new ResolvedLyricColors(rawPrimary, LIGHT_INK_RGB, rawGlow, 1f, false);
        }

        float refLum = Float.isFinite(lyricsLuminance) && lyricsLuminance > 0f
                ? Math.max(0.45f, Math.min(0.96f, lyricsLuminance))
                : 0.78f;
        int surfaceRef = neutralGrayFromRelativeLuminance(refLum);
        int primary;
        if (contrastRatio(rawPrimary, surfaceRef) >= 3.2f) {
            primary = rawPrimary;
        } else {
            float[] hsl = new float[3];
            rgbToHsl(rawPrimary, hsl);
            if (hsl[1] < 0.14f) {
                primary = DARK_INK_RGB;
            } else {
                float sat = Math.max(0.45f, Math.min(0.85f, hsl[1]));
                float lightness = 0.28f;
                int candidate = hslToArgb(hsl[0], sat, lightness);
                while (lightness > 0.14f && contrastRatio(candidate, surfaceRef) < 3.6f) {
                    lightness -= 0.04f;
                    candidate = hslToArgb(hsl[0], sat, lightness);
                }
                primary = candidate;
            }
        }

        int lightGlow = adaptGlowForLightBackdrop(rawGlow);
        float glowScale = relativeLuminance(primary) >= LIGHT_GLOW_LUMINANCE_THRESHOLD ? 0.55f : 0f;
        return new ResolvedLyricColors(primary, DARK_INK_RGB, lightGlow, glowScale, true);
    }

    public static float relativeLuminance(int argb) {
        float r = srgbToLinear((argb >>> 16) & 0xFF);
        float g = srgbToLinear((argb >>> 8) & 0xFF);
        float b = srgbToLinear(argb & 0xFF);
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }

    public static float contrastRatio(int fgArgb, int bgArgb) {
        float l1 = relativeLuminance(fgArgb);
        float l2 = relativeLuminance(bgArgb);
        float brighter = Math.max(l1, l2);
        float darker = Math.min(l1, l2);
        return (brighter + 0.05f) / (darker + 0.05f);
    }

    private static int adaptGlowForLightBackdrop(int rawGlow) {
        float[] hsl = new float[3];
        rgbToHsl(rawGlow, hsl);
        float sat = Math.max(0.06f, Math.min(0.72f, hsl[1] * 0.85f));
        float light = Math.max(0.32f, Math.min(0.52f, hsl[2] * 0.56f));
        return hslToArgb(hsl[0], sat, light);
    }

    private static float srgbToLinear(int channel) {
        float s = Math.max(0, Math.min(255, channel)) / 255f;
        return s <= 0.04045f ? s / 12.92f : (float) Math.pow((s + 0.055f) / 1.055f, 2.4);
    }

    private static int neutralGrayFromRelativeLuminance(float luminance) {
        float l = clampUnit(luminance);
        float srgb = l <= 0.0031308f
                ? l * 12.92f
                : (float) (1.055 * Math.pow(l, 1.0 / 2.4) - 0.055);
        int ch = Math.max(0, Math.min(255, Math.round(clampUnit(srgb) * 255f)));
        return 0xFF000000 | (ch << 16) | (ch << 8) | ch;
    }

    private static int parseOpaqueHexRgb(String hex, int fallbackArgb) {
        if (hex == null) return fallbackArgb;
        String trimmed = hex.trim();
        if (trimmed.length() != 7 || trimmed.charAt(0) != '#') return fallbackArgb;
        try {
            return 0xFF000000 | Integer.parseInt(trimmed.substring(1), 16);
        } catch (NumberFormatException ignored) {
            return fallbackArgb;
        }
    }

    private static void rgbToHsl(int argb, float[] out) {
        float r = ((argb >>> 16) & 0xFF) / 255f;
        float g = ((argb >>> 8) & 0xFF) / 255f;
        float b = (argb & 0xFF) / 255f;
        float maxVal = Math.max(r, Math.max(g, b));
        float minVal = Math.min(r, Math.min(g, b));
        float delta = maxVal - minVal;
        float l = (maxVal + minVal) * 0.5f;
        float s = delta < 1e-5f ? 0f : delta / Math.max(1e-5f, 1f - Math.abs(2f * l - 1f));
        float h;
        if (delta < 1e-5f) {
            h = 0f;
        } else if (maxVal == r) {
            h = 60f * (((g - b) / delta) % 6f);
        } else if (maxVal == g) {
            h = 60f * ((b - r) / delta + 2f);
        } else {
            h = 60f * ((r - g) / delta + 4f);
        }
        if (h < 0f) h += 360f;
        out[0] = h;
        out[1] = clampUnit(s);
        out[2] = clampUnit(l);
    }

    private static int hslToArgb(float hueDeg, float saturation, float lightness) {
        float h = ((hueDeg % 360f) + 360f) % 360f;
        float s = clampUnit(saturation);
        float l = clampUnit(lightness);
        float c = (1f - Math.abs(2f * l - 1f)) * s;
        float x = c * (1f - Math.abs((h / 60f) % 2f - 1f));
        float m = l - c * 0.5f;
        float rf;
        float gf;
        float bf;
        if (h < 60f) {
            rf = c; gf = x; bf = 0f;
        } else if (h < 120f) {
            rf = x; gf = c; bf = 0f;
        } else if (h < 180f) {
            rf = 0f; gf = c; bf = x;
        } else if (h < 240f) {
            rf = 0f; gf = x; bf = c;
        } else if (h < 300f) {
            rf = x; gf = 0f; bf = c;
        } else {
            rf = c; gf = 0f; bf = x;
        }
        int r = Math.max(0, Math.min(255, Math.round(clampUnit(rf + m) * 255f)));
        int g = Math.max(0, Math.min(255, Math.round(clampUnit(gf + m) * 255f)));
        int b = Math.max(0, Math.min(255, Math.round(clampUnit(bf + m) * 255f)));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static float clampUnit(float value) {
        if (!Float.isFinite(value)) return 0f;
        return Math.max(0f, Math.min(1f, value));
    }
}
