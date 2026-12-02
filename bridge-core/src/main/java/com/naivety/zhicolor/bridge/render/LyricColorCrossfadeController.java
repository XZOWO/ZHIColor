package com.naivety.zhicolor.bridge.render;

/**
 * Pure-JVM smooth color crossfade controller shared by in-app and lockscreen lyric viewports
 * so backdrop-driven polarity/accent shifts animate fluidly instead of hard-snapping.
 */
public final class LyricColorCrossfadeController {
    public static final long DEFAULT_DURATION_MS = 480L;

    private final long durationMs;
    private boolean initialized;
    private boolean animating;
    private long startMs;

    private int fromPrimaryArgb = 0xFFFFFFFF;
    private int fromBaseArgb = 0xFFFFFFFF;
    private int fromGlowArgb = 0xFFFFD68A;
    private float fromGlowScale = 1f;

    private int targetPrimaryArgb = 0xFFFFFFFF;
    private int targetBaseArgb = 0xFFFFFFFF;
    private int targetGlowArgb = 0xFFFFD68A;
    private float targetGlowScale = 1f;

    private int currentPrimaryArgb = 0xFFFFFFFF;
    private int currentBaseArgb = 0xFFFFFFFF;
    private int currentGlowArgb = 0xFFFFD68A;
    private float currentGlowScale = 1f;

    public LyricColorCrossfadeController() {
        this(DEFAULT_DURATION_MS);
    }

    public LyricColorCrossfadeController(long durationMs) {
        this.durationMs = Math.max(1L, durationMs);
    }

    public boolean isInitialized() {
        return initialized;
    }

    public int currentPrimaryArgb() {
        return currentPrimaryArgb;
    }

    public int currentBaseArgb() {
        return currentBaseArgb;
    }

    public int currentGlowArgb() {
        return currentGlowArgb;
    }

    public float currentGlowScale() {
        return currentGlowScale;
    }

    public int targetPrimaryArgb() {
        return targetPrimaryArgb;
    }

    public int targetBaseArgb() {
        return targetBaseArgb;
    }

    public int targetGlowArgb() {
        return targetGlowArgb;
    }

    public float targetGlowScale() {
        return targetGlowScale;
    }

    /**
     * Sets a new target color set. First call or {@code animate == false} snaps immediately;
     * subsequent changes smoothly crossfade from the live sampled colors.
     *
     * @return {@code true} if targets changed or the current sampled state updated.
     */
    public boolean setTarget(
            int primaryArgb,
            int baseArgb,
            int glowArgb,
            float glowScale,
            long nowMs,
            boolean animate) {
        int opaquePrimary = primaryArgb | 0xFF000000;
        int opaqueBase = baseArgb | 0xFF000000;
        int opaqueGlow = glowArgb | 0xFF000000;
        float clampedGlowScale = clampUnit(glowScale);

        if (!initialized) {
            initialized = true;
            animating = false;
            fromPrimaryArgb = targetPrimaryArgb = currentPrimaryArgb = opaquePrimary;
            fromBaseArgb = targetBaseArgb = currentBaseArgb = opaqueBase;
            fromGlowArgb = targetGlowArgb = currentGlowArgb = opaqueGlow;
            fromGlowScale = targetGlowScale = currentGlowScale = clampedGlowScale;
            return true;
        }

        boolean targetChanged = targetPrimaryArgb != opaquePrimary
                || targetBaseArgb != opaqueBase
                || targetGlowArgb != opaqueGlow
                || Math.abs(targetGlowScale - clampedGlowScale) > 0.002f;
        if (!targetChanged) {
            if (!animate && animating) {
                snapToTarget();
                return true;
            }
            return false;
        }

        if (!animate) {
            targetPrimaryArgb = opaquePrimary;
            targetBaseArgb = opaqueBase;
            targetGlowArgb = opaqueGlow;
            targetGlowScale = clampedGlowScale;
            snapToTarget();
            return true;
        }

        // Capture live interpolated colors before retargeting so mid-flight reversals are seamless.
        sample(nowMs);
        fromPrimaryArgb = currentPrimaryArgb;
        fromBaseArgb = currentBaseArgb;
        fromGlowArgb = currentGlowArgb;
        fromGlowScale = currentGlowScale;

        targetPrimaryArgb = opaquePrimary;
        targetBaseArgb = opaqueBase;
        targetGlowArgb = opaqueGlow;
        targetGlowScale = clampedGlowScale;
        startMs = nowMs;
        animating = true;
        return true;
    }

    /**
     * Advances the crossfade to {@code nowMs}.
     *
     * @return {@code true} if any sampled color/scale changed on this step.
     */
    public boolean sample(long nowMs) {
        if (!initialized || !animating) {
            return false;
        }
        long elapsed = nowMs - startMs;
        float raw = elapsed <= 0L ? 0f : Math.min(1f, (float) elapsed / (float) durationMs);
        float eased = fastOutSlowIn(raw);

        int nextPrimary = lerpRgb(fromPrimaryArgb, targetPrimaryArgb, eased);
        int nextBase = lerpRgb(fromBaseArgb, targetBaseArgb, eased);
        int nextGlow = lerpRgb(fromGlowArgb, targetGlowArgb, eased);
        float nextScale = fromGlowScale + (targetGlowScale - fromGlowScale) * eased;

        if (raw >= 1f) {
            nextPrimary = targetPrimaryArgb;
            nextBase = targetBaseArgb;
            nextGlow = targetGlowArgb;
            nextScale = targetGlowScale;
            animating = false;
        }

        boolean changed = nextPrimary != currentPrimaryArgb
                || nextBase != currentBaseArgb
                || nextGlow != currentGlowArgb
                || Math.abs(nextScale - currentGlowScale) > 0.001f;
        currentPrimaryArgb = nextPrimary;
        currentBaseArgb = nextBase;
        currentGlowArgb = nextGlow;
        currentGlowScale = nextScale;
        return changed;
    }

    public boolean isAnimating(long nowMs) {
        if (!initialized || !animating) {
            return false;
        }
        return (nowMs - startMs) < durationMs;
    }

    public void reset() {
        initialized = false;
        animating = false;
        startMs = 0L;
        fromPrimaryArgb = targetPrimaryArgb = currentPrimaryArgb = 0xFFFFFFFF;
        fromBaseArgb = targetBaseArgb = currentBaseArgb = 0xFFFFFFFF;
        fromGlowArgb = targetGlowArgb = currentGlowArgb = 0xFFFFD68A;
        fromGlowScale = targetGlowScale = currentGlowScale = 1f;
    }

    private void snapToTarget() {
        animating = false;
        fromPrimaryArgb = currentPrimaryArgb = targetPrimaryArgb;
        fromBaseArgb = currentBaseArgb = targetBaseArgb;
        fromGlowArgb = currentGlowArgb = targetGlowArgb;
        fromGlowScale = currentGlowScale = targetGlowScale;
    }

    /** Matches Material/Compose FastOutSlowIn cubic-bezier(0.4, 0.0, 0.2, 1.0). */
    public static float fastOutSlowIn(float x) {
        if (x <= 0f) return 0f;
        if (x >= 1f) return 1f;
        float lo = 0f;
        float hi = 1f;
        for (int i = 0; i < 10; i++) {
            float mid = (lo + hi) * 0.5f;
            float omt = 1f - mid;
            float px = 3f * omt * omt * mid * 0.4f
                    + 3f * omt * mid * mid * 0.2f
                    + mid * mid * mid;
            if (px < x) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        float t = (lo + hi) * 0.5f;
        float omt = 1f - t;
        return 3f * omt * t * t + t * t * t;
    }

    public static int lerpRgb(int fromArgb, int toArgb, float fraction) {
        float t = clampUnit(fraction);
        int fr = (fromArgb >>> 16) & 0xFF;
        int fg = (fromArgb >>> 8) & 0xFF;
        int fb = fromArgb & 0xFF;
        int tr = (toArgb >>> 16) & 0xFF;
        int tg = (toArgb >>> 8) & 0xFF;
        int tb = toArgb & 0xFF;
        int r = Math.max(0, Math.min(255, Math.round(fr + (tr - fr) * t)));
        int g = Math.max(0, Math.min(255, Math.round(fg + (tg - fg) * t)));
        int b = Math.max(0, Math.min(255, Math.round(fb + (tb - fb) * t)));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    public static int lerpArgb(int fromArgb, int toArgb, float fraction) {
        float t = clampUnit(fraction);
        int fa = (fromArgb >>> 24) & 0xFF;
        int fr = (fromArgb >>> 16) & 0xFF;
        int fg = (fromArgb >>> 8) & 0xFF;
        int fb = fromArgb & 0xFF;
        int ta = (toArgb >>> 24) & 0xFF;
        int tr = (toArgb >>> 16) & 0xFF;
        int tg = (toArgb >>> 8) & 0xFF;
        int tb = toArgb & 0xFF;
        int a = Math.max(0, Math.min(255, Math.round(fa + (ta - fa) * t)));
        int r = Math.max(0, Math.min(255, Math.round(fr + (tr - fr) * t)));
        int g = Math.max(0, Math.min(255, Math.round(fg + (tg - fg) * t)));
        int b = Math.max(0, Math.min(255, Math.round(fb + (tb - fb) * t)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float clampUnit(float value) {
        if (!Float.isFinite(value)) return 0f;
        return Math.max(0f, Math.min(1f, value));
    }
}
