package com.naivety.zhicolor.bridge;

/**
 * Pure policy decisions for keeping per-row lyric blur smooth during immersive
 * enter/exit transitions and lockscreen panel height animations.
 */
final class OfficialLyricBlurPolicy {
    /**
     * Threshold below which tiny peripheral distance blur collapses to zero so
     * adjacent rows keep {@code null} {@code RenderEffect} without an offscreen
     * layer, while still starting smoothly without a 0.55px snap.
     */
    static final float MIN_VISIBLE_BLUR_RADIUS_PX = 0.2f;

    /** Minimum parent {@code LyricsRecyclerView} blur radius (px) at which child blur churn is hidden. */
    static final float PARENT_BLUR_DEFER_MIN_RADIUS_PX = 12f;

    /** Minimum spatial-fade delta needed to redraw a row while height animates. */
    static final float ANIMATING_FADE_INVALIDATE_EPSILON = 0.012f;

    /** Minimum spatial-fade delta needed after height animation settles. */
    static final float SETTLED_FADE_INVALIDATE_EPSILON = 0.002f;

    /** Grace period waiting for the intro dots row child to lay out before aborting morph. */
    static final long MORPH_TARGET_MISS_GRACE_MS = 450L;

    private OfficialLyricBlurPolicy() {
    }

    static int quantizeBlurEffectMode(float blurRadius, boolean keepZeroBlurEffect) {
        return quantizeBlurEffectMode(blurRadius, keepZeroBlurEffect, false);
    }

    static int quantizeBlurEffectMode(
            float blurRadius, boolean keepZeroBlurEffect, boolean animating) {
        if (!Float.isFinite(blurRadius) || blurRadius < MIN_VISIBLE_BLUR_RADIUS_PX) {
            return keepZeroBlurEffect ? 1 : 0;
        }
        if (!animating) {
            return 1000 + Math.max(1, Math.round(blurRadius * 10f));
        }
        int tenths = blurRadius < 1.5f
                ? Math.max(2, Math.round(blurRadius * 5f) * 2)
                : Math.round(blurRadius * 2f) * 5;
        return 1000 + tenths;
    }

    static boolean isParentBlurRadiusDeferring(float parentBlurRadiusPx) {
        return Float.isFinite(parentBlurRadiusPx)
                && parentBlurRadiusPx >= PARENT_BLUR_DEFER_MIN_RADIUS_PX;
    }

    /**
     * Avoids stacking per-row {@code RenderEffect} churn on top of ColorOS's full-screen
     * {@code LyricsRecyclerView} blur animation while still allowing initial assignment,
     * clearing a row down to zero blur, or reconciling before the parent blur clears below 12px.
     */
    static boolean shouldDeferChildBlurDuringParentBlur(
            boolean parentBlurActive,
            Integer previousEffectMode,
            int targetEffectMode) {
        return shouldDeferChildBlurDuringParentBlur(
                parentBlurActive ? PARENT_BLUR_DEFER_MIN_RADIUS_PX : 0f,
                previousEffectMode,
                targetEffectMode);
    }

    static boolean shouldDeferChildBlurDuringParentBlur(
            float parentBlurRadiusPx,
            Integer previousEffectMode,
            int targetEffectMode) {
        return isParentBlurRadiusDeferring(parentBlurRadiusPx)
                && previousEffectMode != null
                && previousEffectMode > 1
                && targetEffectMode > 1;
    }

    static boolean shouldInvalidateRowForFadeDelta(
            boolean previousValid,
            float previousFade,
            float nextFade,
            boolean settled) {
        if (!previousValid || !Float.isFinite(previousFade) || !Float.isFinite(nextFade)) {
            return true;
        }
        boolean wasVisible = previousFade > 0.001f;
        boolean nowVisible = nextFade > 0.001f;
        if (wasVisible != nowVisible) {
            return true;
        }
        float epsilon = settled
                ? SETTLED_FADE_INVALIDATE_EPSILON
                : ANIMATING_FADE_INVALIDATE_EPSILON;
        return Math.abs(nextFade - previousFade) >= epsilon;
    }

    static boolean shouldAbortMissingMorphTarget(
            boolean hasTargetLine,
            long posMs,
            long targetEndTimeMs,
            long missingDurationMs,
            long graceMs) {
        if (!hasTargetLine) {
            return true;
        }
        if (targetEndTimeMs > 0L && posMs >= targetEndTimeMs) {
            return true;
        }
        return missingDurationMs >= graceMs;
    }
}
