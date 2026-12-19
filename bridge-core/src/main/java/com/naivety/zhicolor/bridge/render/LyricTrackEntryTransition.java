package com.naivety.zhicolor.bridge.render;

import com.naivety.zhicolor.bridge.LyricWaitingDotsPolicy;

import java.util.Objects;

/**
 * Coordinates centered waiting/loading dots during asynchronous track-switch lyric fetches,
 * seamless morph handoff to active intro waiting dots (or smooth fade/shrink exit), and
 * staggered upward spring entry metrics shared by home-card and lockscreen lyric viewports.
 */
public final class LyricTrackEntryTransition {
    public static final float LOADING_BASE_SCALE = 1.65f;
    public static final float LOADING_BREATH_AMPLITUDE = 0.07f;
    public static final long LOADING_WAVE_PERIOD_MS = 1_350L;
    public static final long LOADING_BREATH_PERIOD_MS = 1_650L;
    public static final long LOADING_APPEAR_MS = 180L;
    public static final long MIN_VISIBLE_LOADING_FOR_HANDOFF_MS = 60L;
    public static final long MORPH_TO_INTRO_DOTS_MS = AppleLyricMotionPolicy.SCROLL_MS;
    public static final long MORPH_TO_CENTER_MS = 480L;
    public static final long CENTER_FADE_OUT_MS = 220L;
    public static final long IN_APP_STEP_DELAY_MS = AppleLyricMotionPolicy.LINE_DELAY_MS;
    public static final long LOCKSCREEN_STEP_DELAY_MS = 40L;
    public static final long ENTRY_ALPHA_DURATION_MS = 220L;

    private static final float APPEAR_START_SCALE_FACTOR = 0.70f;
    private static final float FADE_END_SCALE_FACTOR = 0.58f;
    private static final float MIN_WAVE_OPACITY = 0.28f;
    private static final float MAX_WAVE_OPACITY = 0.56f;

    private static final int MODE_IDLE = 0;
    private static final int MODE_LOADING_CENTER = 1;
    private static final int MODE_MORPH_TO_INTRO_ROW = 2;
    private static final int MODE_FADE_OUT_CENTER = 3;

    public static final class DotSnapshot {
        public boolean valid;
        public float pivotX;
        public float centerY;
        public float groupScale = 1f;
        public final float[] opacities = new float[LyricWaitingDotsPolicy.DOT_COUNT];

        public void clear() {
            valid = false;
            pivotX = 0f;
            centerY = 0f;
            groupScale = 1f;
            for (int i = 0; i < opacities.length; i++) {
                opacities[i] = 0f;
            }
        }

        public void copyFrom(DotSnapshot other) {
            if (other == null || !other.valid) {
                clear();
                return;
            }
            valid = true;
            pivotX = other.pivotX;
            centerY = other.centerY;
            groupScale = other.groupScale;
            System.arraycopy(other.opacities, 0, opacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
        }
    }

    public static final class DotsSample {
        public boolean visible;
        public int suppressTargetRowIndex = -1;
        public float pivotX;
        public float centerY;
        public float groupScale = 1f;
        public final float[] opacities = new float[LyricWaitingDotsPolicy.DOT_COUNT];

        public void clear() {
            visible = false;
            suppressTargetRowIndex = -1;
            pivotX = 0f;
            centerY = 0f;
            groupScale = 1f;
            for (int i = 0; i < opacities.length; i++) {
                opacities[i] = 0f;
            }
        }
    }

    private int mode = MODE_IDLE;
    private String loadingTrackKey = "";
    private long modeStartMs;
    private int morphTargetRowIndex = -1;
    private boolean renderedLoadingFrame;
    private boolean hasSnapshotCenter;
    private float startPivotX;
    private float startCenterY;
    private float startScale = LOADING_BASE_SCALE;
    private final float[] startOpacities = new float[LyricWaitingDotsPolicy.DOT_COUNT];

    private boolean originToCenterActive;
    private long originToCenterStartMs;
    private float originToCenterPivotX;
    private float originToCenterCenterY;
    private float originToCenterScale = 1f;
    private final float[] originToCenterOpacities = new float[LyricWaitingDotsPolicy.DOT_COUNT];

    private boolean hasViewportCenter;
    private float lastViewportCenterX;
    private float lastViewportCenterY;
    private boolean hasLiveSample;
    private boolean liveMotionApple = true;
    private float livePivotX;
    private float liveCenterY;
    private float liveScale = LOADING_BASE_SCALE;
    private final float[] liveOpacities = new float[LyricWaitingDotsPolicy.DOT_COUNT];
    private final float[] scratchOpacities = new float[LyricWaitingDotsPolicy.DOT_COUNT];

    public void reset() {
        mode = MODE_IDLE;
        loadingTrackKey = "";
        modeStartMs = 0L;
        morphTargetRowIndex = -1;
        renderedLoadingFrame = false;
        hasSnapshotCenter = false;
        startPivotX = 0f;
        startCenterY = 0f;
        startScale = LOADING_BASE_SCALE;
        originToCenterActive = false;
        originToCenterStartMs = 0L;
        originToCenterPivotX = 0f;
        originToCenterCenterY = 0f;
        originToCenterScale = 1f;
        hasViewportCenter = false;
        lastViewportCenterX = 0f;
        lastViewportCenterY = 0f;
        hasLiveSample = false;
        livePivotX = 0f;
        liveCenterY = 0f;
        liveScale = LOADING_BASE_SCALE;
        for (int i = 0; i < startOpacities.length; i++) {
            startOpacities[i] = 0f;
            originToCenterOpacities[i] = 0f;
            liveOpacities[i] = 0f;
            scratchOpacities[i] = 0f;
        }
    }

    public boolean isLoading() {
        return mode == MODE_LOADING_CENTER;
    }

    public boolean isMorphingToIntroRow() {
        return mode == MODE_MORPH_TO_INTRO_ROW;
    }

    public boolean isFadingOutCenter() {
        return mode == MODE_FADE_OUT_CENTER;
    }

    public boolean isActive() {
        return mode != MODE_IDLE;
    }

    public boolean isLoadingOrActive() {
        return mode != MODE_IDLE;
    }

    public int morphTargetRowIndex() {
        return mode == MODE_MORPH_TO_INTRO_ROW ? morphTargetRowIndex : -1;
    }

    public void updateLoadingState(
            boolean loadingActive,
            String trackKey,
            long nowMs,
            boolean motionEnabled) {
        updateLoadingState(loadingActive, trackKey, nowMs, motionEnabled, null);
    }

    public void updateLoadingState(
            boolean loadingActive,
            String trackKey,
            long nowMs,
            boolean motionEnabled,
            DotSnapshot liveOrigin) {
        String safeTrackKey = trackKey == null ? "" : trackKey;
        if (loadingActive) {
            if (mode == MODE_LOADING_CENTER) {
                if (!Objects.equals(loadingTrackKey, safeTrackKey)) {
                    loadingTrackKey = safeTrackKey;
                }
                return;
            }
            if (motionEnabled && (mode == MODE_MORPH_TO_INTRO_ROW || mode == MODE_FADE_OUT_CENTER)) {
                if (snapshotMorphOrFadeToStart(nowMs, liveOrigin)) {
                    enterLoadingFromStart(safeTrackKey, nowMs);
                    return;
                }
            }
            if (motionEnabled && liveOrigin != null && liveOrigin.valid) {
                applyOriginToStart(liveOrigin);
                enterLoadingFromStart(safeTrackKey, nowMs);
                return;
            }
            mode = MODE_LOADING_CENTER;
            loadingTrackKey = safeTrackKey;
            modeStartMs = nowMs;
            morphTargetRowIndex = -1;
            renderedLoadingFrame = false;
            hasSnapshotCenter = false;
            originToCenterActive = false;
            hasLiveSample = false;
            return;
        }
        if (mode == MODE_LOADING_CENTER) {
            long elapsed = Math.max(0L, nowMs - modeStartMs);
            if (motionEnabled && (renderedLoadingFrame || elapsed >= MIN_VISIBLE_LOADING_FOR_HANDOFF_MS)) {
                snapshotLoadingToStart(nowMs);
                originToCenterActive = false;
                mode = MODE_FADE_OUT_CENTER;
                modeStartMs = nowMs;
                morphTargetRowIndex = -1;
            } else {
                reset();
            }
            return;
        }
        if (mode == MODE_MORPH_TO_INTRO_ROW) {
            if (motionEnabled && snapshotMorphOrFadeToStart(nowMs, liveOrigin)) {
                originToCenterActive = false;
                mode = MODE_FADE_OUT_CENTER;
                modeStartMs = nowMs;
                morphTargetRowIndex = -1;
            } else {
                reset();
            }
            return;
        }
        if (mode == MODE_IDLE && motionEnabled && liveOrigin != null && liveOrigin.valid) {
            applyOriginToStart(liveOrigin);
            originToCenterActive = false;
            mode = MODE_FADE_OUT_CENTER;
            modeStartMs = nowMs;
            morphTargetRowIndex = -1;
        }
    }

    public void onLyricsArrived(
            int activeIntroDotsRowIndex,
            long nowMs,
            boolean motionEnabled) {
        onLyricsArrived(activeIntroDotsRowIndex, nowMs, motionEnabled, null);
    }

    public void onLyricsArrived(
            int activeIntroDotsRowIndex,
            long nowMs,
            boolean motionEnabled,
            DotSnapshot liveOrigin) {
        if (!motionEnabled) {
            reset();
            return;
        }
        if (mode == MODE_LOADING_CENTER) {
            long elapsed = Math.max(0L, nowMs - modeStartMs);
            if (!renderedLoadingFrame
                    && !originToCenterActive
                    && (liveOrigin == null || !liveOrigin.valid)
                    && elapsed < MIN_VISIBLE_LOADING_FOR_HANDOFF_MS) {
                reset();
                return;
            }
            if (!renderedLoadingFrame
                    && !originToCenterActive
                    && liveOrigin != null
                    && liveOrigin.valid) {
                applyOriginToStart(liveOrigin);
            } else {
                snapshotLoadingToStart(nowMs);
            }
            originToCenterActive = false;
            if (activeIntroDotsRowIndex >= 0) {
                mode = MODE_MORPH_TO_INTRO_ROW;
                modeStartMs = nowMs;
                morphTargetRowIndex = activeIntroDotsRowIndex;
            } else {
                mode = MODE_FADE_OUT_CENTER;
                modeStartMs = nowMs;
                morphTargetRowIndex = -1;
            }
            return;
        }
        if (mode == MODE_MORPH_TO_INTRO_ROW) {
            if (!snapshotMorphOrFadeToStart(nowMs, liveOrigin)) {
                reset();
                return;
            }
            originToCenterActive = false;
            if (activeIntroDotsRowIndex >= 0) {
                mode = MODE_MORPH_TO_INTRO_ROW;
                modeStartMs = nowMs;
                morphTargetRowIndex = activeIntroDotsRowIndex;
            } else {
                mode = MODE_FADE_OUT_CENTER;
                modeStartMs = nowMs;
                morphTargetRowIndex = -1;
            }
            return;
        }
        if (mode == MODE_FADE_OUT_CENTER) {
            long elapsed = Math.max(0L, nowMs - modeStartMs);
            if (elapsed >= CENTER_FADE_OUT_MS) {
                if (liveOrigin != null && liveOrigin.valid) {
                    applyOriginToStart(liveOrigin);
                    originToCenterActive = false;
                    if (activeIntroDotsRowIndex >= 0) {
                        mode = MODE_MORPH_TO_INTRO_ROW;
                        modeStartMs = nowMs;
                        morphTargetRowIndex = activeIntroDotsRowIndex;
                    } else {
                        mode = MODE_FADE_OUT_CENTER;
                        modeStartMs = nowMs;
                        morphTargetRowIndex = -1;
                    }
                } else {
                    reset();
                }
                return;
            }
            if (activeIntroDotsRowIndex >= 0) {
                if (snapshotMorphOrFadeToStart(nowMs, liveOrigin)) {
                    originToCenterActive = false;
                    mode = MODE_MORPH_TO_INTRO_ROW;
                    modeStartMs = nowMs;
                    morphTargetRowIndex = activeIntroDotsRowIndex;
                } else {
                    reset();
                }
            }
            return;
        }
        if (liveOrigin != null && liveOrigin.valid) {
            applyOriginToStart(liveOrigin);
            originToCenterActive = false;
            if (activeIntroDotsRowIndex >= 0) {
                mode = MODE_MORPH_TO_INTRO_ROW;
                modeStartMs = nowMs;
                morphTargetRowIndex = activeIntroDotsRowIndex;
            } else {
                mode = MODE_FADE_OUT_CENTER;
                modeStartMs = nowMs;
                morphTargetRowIndex = -1;
            }
            return;
        }
        reset();
    }

    public boolean sampleDotsOverlay(
            long nowMs,
            float viewportCenterX,
            float viewportCenterY,
            float targetPivotX,
            float targetCenterY,
            float targetGroupScale,
            float[] targetOpacities,
            boolean motionApple,
            DotsSample out) {
        if (out == null) {
            return false;
        }
        out.clear();
        if (mode == MODE_IDLE) {
            return false;
        }
        hasViewportCenter = true;
        lastViewportCenterX = viewportCenterX;
        lastViewportCenterY = viewportCenterY;
        liveMotionApple = motionApple;
        long elapsed = Math.max(0L, nowMs - modeStartMs);
        if (mode == MODE_LOADING_CENTER) {
            renderedLoadingFrame = true;
            out.visible = true;
            out.suppressTargetRowIndex = -1;
            if (originToCenterActive) {
                long returnElapsed = Math.max(0L, nowMs - originToCenterStartMs);
                float targetCenterScale = evaluateLoadingGroupScaleFull(elapsed);
                evaluateLoadingDotOpacitiesFull(elapsed, scratchOpacities);
                if (returnElapsed >= MORPH_TO_CENTER_MS) {
                    originToCenterActive = false;
                    out.pivotX = viewportCenterX;
                    out.centerY = viewportCenterY;
                    out.groupScale = targetCenterScale;
                    System.arraycopy(scratchOpacities, 0, out.opacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
                } else {
                    float raw = clampUnit(returnElapsed / (float) MORPH_TO_CENTER_MS);
                    float sPos = motionApple
                            ? AppleLyricMotionPolicy.springValue(raw)
                            : ZhiToolLyricMotion.easeOutCubic(raw);
                    float sAlpha = clampUnit(ZhiToolLyricMotion.easeOutCubic(raw));
                    out.pivotX = originToCenterPivotX + (viewportCenterX - originToCenterPivotX) * sPos;
                    out.centerY = originToCenterCenterY + (viewportCenterY - originToCenterCenterY) * sPos;
                    out.groupScale = Math.max(
                            0.05f,
                            originToCenterScale + (targetCenterScale - originToCenterScale) * sPos);
                    for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                        out.opacities[i] = clampUnit(lerp(originToCenterOpacities[i], scratchOpacities[i], sAlpha));
                    }
                }
            } else {
                out.pivotX = viewportCenterX;
                out.centerY = viewportCenterY;
                out.groupScale = evaluateLoadingGroupScale(elapsed);
                evaluateLoadingDotOpacities(elapsed, out.opacities);
            }
            hasSnapshotCenter = true;
            startPivotX = out.pivotX;
            startCenterY = out.centerY;
            startScale = out.groupScale;
            System.arraycopy(out.opacities, 0, startOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
            recordLiveSample(out);
            return true;
        }

        float originX = hasSnapshotCenter ? startPivotX : viewportCenterX;
        float originY = hasSnapshotCenter ? startCenterY : viewportCenterY;

        if (mode == MODE_MORPH_TO_INTRO_ROW) {
            if (elapsed >= MORPH_TO_INTRO_DOTS_MS) {
                reset();
                out.clear();
                return false;
            }
            float raw = clampUnit(elapsed / (float) MORPH_TO_INTRO_DOTS_MS);
            float sPos = motionApple
                    ? AppleLyricMotionPolicy.springValue(raw)
                    : ZhiToolLyricMotion.easeOutCubic(raw);
            float sAlpha = clampUnit(ZhiToolLyricMotion.easeOutCubic(raw));

            out.visible = true;
            out.suppressTargetRowIndex = morphTargetRowIndex;
            out.pivotX = originX + (targetPivotX - originX) * sPos;
            out.centerY = originY + (targetCenterY - originY) * sPos;
            out.groupScale = Math.max(0.05f, startScale + (targetGroupScale - startScale) * sPos);
            for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                float targetAlpha = targetOpacities != null && i < targetOpacities.length
                        ? targetOpacities[i]
                        : startOpacities[i];
                out.opacities[i] = clampUnit(lerp(startOpacities[i], targetAlpha, sAlpha));
            }
            recordLiveSample(out);
            return true;
        }

        if (mode == MODE_FADE_OUT_CENTER) {
            if (elapsed >= CENTER_FADE_OUT_MS) {
                reset();
                out.clear();
                return false;
            }
            float t = clampUnit(ZhiToolLyricMotion.easeOutCubic(
                    clampUnit(elapsed / (float) CENTER_FADE_OUT_MS)));
            out.visible = true;
            out.suppressTargetRowIndex = -1;
            out.pivotX = originX;
            out.centerY = originY;
            out.groupScale = Math.max(0.05f, startScale * lerp(1f, FADE_END_SCALE_FACTOR, t));
            for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                out.opacities[i] = clampUnit(startOpacities[i] * (1f - t));
            }
            recordLiveSample(out);
            return true;
        }

        return false;
    }

    public static int computeInAppEntryCarryPx(
            int step,
            int viewportHeightPx,
            float density) {
        float safeDensity = sanitizeDensity(density);
        int clampedStep = Math.max(0, Math.min(AppleLyricMotionPolicy.MAX_CASCADE_STEPS, step));
        int baseRise = Math.max(
                Math.round(112f * safeDensity),
                Math.round(Math.max(0, viewportHeightPx) * 0.50f));
        return baseRise + clampedStep * Math.round(12f * safeDensity);
    }

    public static int computeLockscreenEntryCarryPx(
            int step,
            int recyclerHeightPx,
            float density,
            boolean oemContainerRising) {
        float safeDensity = sanitizeDensity(density);
        int clampedStep = Math.max(0, Math.min(AppleLyricMotionPolicy.MAX_CASCADE_STEPS, step));
        if (oemContainerRising) {
            return Math.round((20f + clampedStep * 28f) * safeDensity);
        }
        int baseRise = Math.max(
                Math.round(112f * safeDensity),
                Math.round(Math.max(0, recyclerHeightPx) * 0.52f));
        return baseRise + clampedStep * Math.round(18f * safeDensity);
    }

    public static float sampleEntryTranslationY(
            float carryPx,
            long elapsedMs,
            long durationMs,
            long delayMs,
            float dampingRatio,
            float responseSeconds) {
        return AppleLyricMotionPolicy.cascadeRowTranslationY(
                0f,
                carryPx,
                elapsedMs,
                durationMs,
                delayMs,
                dampingRatio,
                responseSeconds);
    }

    public static float sampleEntryAlpha(long elapsedMs, long delayMs) {
        long safeDelay = Math.max(0L, delayMs);
        if (elapsedMs <= safeDelay) {
            return 0f;
        }
        long alphaElapsed = elapsedMs - safeDelay;
        if (alphaElapsed >= ENTRY_ALPHA_DURATION_MS) {
            return 1f;
        }
        return clampUnit(ZhiToolLyricMotion.easeOutCubic(
                alphaElapsed / (float) ENTRY_ALPHA_DURATION_MS));
    }

    private void applyOriginToStart(DotSnapshot origin) {
        hasSnapshotCenter = true;
        startPivotX = origin.pivotX;
        startCenterY = origin.centerY;
        startScale = Math.max(0.05f, Float.isFinite(origin.groupScale) ? origin.groupScale : 1f);
        for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
            startOpacities[i] = clampUnit(origin.opacities[i]);
        }
        hasLiveSample = true;
        livePivotX = startPivotX;
        liveCenterY = startCenterY;
        liveScale = startScale;
        System.arraycopy(startOpacities, 0, liveOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
    }

    private void enterLoadingFromStart(String safeTrackKey, long nowMs) {
        originToCenterActive = true;
        originToCenterStartMs = nowMs;
        originToCenterPivotX = startPivotX;
        originToCenterCenterY = startCenterY;
        originToCenterScale = Math.max(0.05f, startScale);
        System.arraycopy(startOpacities, 0, originToCenterOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);

        mode = MODE_LOADING_CENTER;
        loadingTrackKey = safeTrackKey;
        modeStartMs = nowMs;
        morphTargetRowIndex = -1;
        renderedLoadingFrame = true;
    }

    private boolean snapshotMorphOrFadeToStart(long nowMs, DotSnapshot liveOriginFallback) {
        if (mode == MODE_MORPH_TO_INTRO_ROW) {
            long elapsed = Math.max(0L, nowMs - modeStartMs);
            if (elapsed >= MORPH_TO_INTRO_DOTS_MS) {
                if (liveOriginFallback != null && liveOriginFallback.valid) {
                    applyOriginToStart(liveOriginFallback);
                    return true;
                }
                if (hasLiveSample && hasVisibleOpacity(liveOpacities)) {
                    hasSnapshotCenter = true;
                    startPivotX = livePivotX;
                    startCenterY = liveCenterY;
                    startScale = Math.max(0.05f, liveScale);
                    System.arraycopy(liveOpacities, 0, startOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
                    return true;
                }
                return false;
            }
            if (hasLiveSample) {
                hasSnapshotCenter = true;
                startPivotX = livePivotX;
                startCenterY = liveCenterY;
                startScale = Math.max(0.05f, liveScale);
                System.arraycopy(liveOpacities, 0, startOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
            }
            return hasSnapshotCenter || hasViewportCenter;
        }
        if (mode == MODE_FADE_OUT_CENTER) {
            long elapsed = Math.max(0L, nowMs - modeStartMs);
            if (elapsed >= CENTER_FADE_OUT_MS) {
                return false;
            }
            float t = clampUnit(ZhiToolLyricMotion.easeOutCubic(
                    clampUnit(elapsed / (float) CENTER_FADE_OUT_MS)));
            if (!hasSnapshotCenter && hasViewportCenter) {
                hasSnapshotCenter = true;
                startPivotX = lastViewportCenterX;
                startCenterY = lastViewportCenterY;
            }
            startScale = Math.max(0.05f, startScale * lerp(1f, FADE_END_SCALE_FACTOR, t));
            for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                startOpacities[i] = clampUnit(startOpacities[i] * (1f - t));
            }
            hasLiveSample = hasSnapshotCenter;
            livePivotX = startPivotX;
            liveCenterY = startCenterY;
            liveScale = startScale;
            System.arraycopy(startOpacities, 0, liveOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
            return hasSnapshotCenter;
        }
        return false;
    }

    private static boolean hasVisibleOpacity(float[] opacities) {
        if (opacities == null) {
            return false;
        }
        for (float opacity : opacities) {
            if (opacity > 0.005f) {
                return true;
            }
        }
        return false;
    }

    private void snapshotLoadingToStart(long nowMs) {
        long elapsed = Math.max(0L, nowMs - modeStartMs);
        if (originToCenterActive) {
            long returnElapsed = Math.max(0L, nowMs - originToCenterStartMs);
            float targetCenterScale = evaluateLoadingGroupScaleFull(elapsed);
            evaluateLoadingDotOpacitiesFull(elapsed, scratchOpacities);
            if (hasViewportCenter) {
                if (returnElapsed >= MORPH_TO_CENTER_MS) {
                    hasSnapshotCenter = true;
                    startPivotX = lastViewportCenterX;
                    startCenterY = lastViewportCenterY;
                    startScale = targetCenterScale;
                    System.arraycopy(scratchOpacities, 0, startOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
                } else {
                    float raw = clampUnit(returnElapsed / (float) MORPH_TO_CENTER_MS);
                    float sPos = liveMotionApple
                            ? AppleLyricMotionPolicy.springValue(raw)
                            : ZhiToolLyricMotion.easeOutCubic(raw);
                    float sAlpha = clampUnit(ZhiToolLyricMotion.easeOutCubic(raw));
                    hasSnapshotCenter = true;
                    startPivotX = originToCenterPivotX + (lastViewportCenterX - originToCenterPivotX) * sPos;
                    startCenterY = originToCenterCenterY + (lastViewportCenterY - originToCenterCenterY) * sPos;
                    startScale = Math.max(
                            0.05f,
                            originToCenterScale + (targetCenterScale - originToCenterScale) * sPos);
                    for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                        startOpacities[i] = clampUnit(lerp(originToCenterOpacities[i], scratchOpacities[i], sAlpha));
                    }
                }
            } else {
                hasSnapshotCenter = true;
                startPivotX = originToCenterPivotX;
                startCenterY = originToCenterCenterY;
                startScale = Math.max(0.05f, originToCenterScale);
                System.arraycopy(originToCenterOpacities, 0, startOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
            }
        } else {
            if (hasViewportCenter) {
                hasSnapshotCenter = true;
                startPivotX = lastViewportCenterX;
                startCenterY = lastViewportCenterY;
            }
            startScale = evaluateLoadingGroupScale(elapsed);
            evaluateLoadingDotOpacities(elapsed, startOpacities);
        }
        hasLiveSample = hasSnapshotCenter;
        livePivotX = startPivotX;
        liveCenterY = startCenterY;
        liveScale = startScale;
        System.arraycopy(startOpacities, 0, liveOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
    }

    private void recordLiveSample(DotsSample sample) {
        hasLiveSample = true;
        livePivotX = sample.pivotX;
        liveCenterY = sample.centerY;
        liveScale = sample.groupScale;
        System.arraycopy(sample.opacities, 0, liveOpacities, 0, LyricWaitingDotsPolicy.DOT_COUNT);
    }

    private static float evaluateLoadingGroupScaleFull(long elapsedMs) {
        double breathPhase = (2.0 * Math.PI * (elapsedMs % LOADING_BREATH_PERIOD_MS))
                / (double) LOADING_BREATH_PERIOD_MS;
        float breathFactor = 1f + LOADING_BREATH_AMPLITUDE * (float) Math.sin(breathPhase);
        return LOADING_BASE_SCALE * breathFactor;
    }

    private static float evaluateLoadingGroupScale(long elapsedMs) {
        float appearRaw = clampUnit(elapsedMs / (float) LOADING_APPEAR_MS);
        float appear = clampUnit(ZhiToolLyricMotion.easeOutCubic(appearRaw));
        return evaluateLoadingGroupScaleFull(elapsedMs) * lerp(APPEAR_START_SCALE_FACTOR, 1f, appear);
    }

    private static void evaluateLoadingDotOpacitiesFull(long elapsedMs, float[] out) {
        double baseCycle = (elapsedMs % LOADING_WAVE_PERIOD_MS) / (double) LOADING_WAVE_PERIOD_MS;
        for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
            double dotPhase = baseCycle - (i / (double) LyricWaitingDotsPolicy.DOT_COUNT);
            float wave = 0.5f - 0.5f * (float) Math.cos(2.0 * Math.PI * dotPhase);
            out[i] = clampUnit(lerp(MIN_WAVE_OPACITY, MAX_WAVE_OPACITY, wave));
        }
    }

    private static void evaluateLoadingDotOpacities(long elapsedMs, float[] out) {
        float appearRaw = clampUnit(elapsedMs / (float) LOADING_APPEAR_MS);
        float appear = clampUnit(ZhiToolLyricMotion.easeOutCubic(appearRaw));
        evaluateLoadingDotOpacitiesFull(elapsedMs, out);
        for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
            out[i] = clampUnit(out[i] * appear);
        }
    }

    private static float sanitizeDensity(float density) {
        return Float.isFinite(density) && density > 0f ? density : 1f;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float clampUnit(float value) {
        if (!Float.isFinite(value)) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, value));
    }
}
