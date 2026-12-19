package com.naivety.zhicolor.bridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.naivety.zhicolor.bridge.render.AppleLyricMotionPolicy;
import com.naivety.zhicolor.bridge.render.DrawFrame;
import com.naivety.zhicolor.bridge.render.LyricColorCrossfadeController;
import com.naivety.zhicolor.bridge.render.LyricTrackEntryTransition;
import com.naivety.zhicolor.bridge.render.WordLine;
import com.naivety.zhicolor.bridge.render.WordLyricModel;
import com.naivety.zhicolor.bridge.render.WordLyricRenderConstants;
import com.naivety.zhicolor.bridge.render.ZhiToolLyricMotion;

import java.util.ArrayDeque;
import java.util.Objects;

/**
 * In-app continuous scrolling multi-line lyric viewport driven directly by the
 * shared {@link OfficialLyricTextRenderer}, layout policies, cascade physics,
 * and vertical edge fade.
 */
public final class InAppLyricViewportView extends ViewGroup implements LyricsViewportContainer {

    public interface PositionProvider {
        long positionMillis();
    }

    private static final int WINDOW_ABOVE_COUNT = 7;
    private static final int WINDOW_BELOW_COUNT = 9;
    private static final int INSTANT_JUMP_LINE_THRESHOLD = 8;
    private static final float IN_APP_APPLE_TOP_FADE_MAX_FRACTION = 0.16f;
    private static final float IN_APP_DEFAULT_FADE_MAX_FRACTION = 0.36f;

    private final LyricAnimationFrameScheduler frameScheduler;
    private final LyricScrubMotionController.TrackingBlurTransition trackingBlurTransition =
            new LyricScrubMotionController.TrackingBlurTransition();
    private final OfficialLyricViewportSupport.InAppFrameHeader frameHeader =
            new OfficialLyricViewportSupport.InAppFrameHeader();
    private final LyricTrackEntryTransition entryTransition = new LyricTrackEntryTransition();
    private final LyricColorCrossfadeController colorCrossfade = new LyricColorCrossfadeController();
    private final LyricTrackEntryTransition.DotsSample dotsOverlaySample =
            new LyricTrackEntryTransition.DotsSample();
    private final LyricTrackEntryTransition.DotSnapshot liveSlotDotsSnapshot =
            new LyricTrackEntryTransition.DotSnapshot();
    private final LyricTrackEntryTransition.DotSnapshot pendingTrackSwitchOrigin =
            new LyricTrackEntryTransition.DotSnapshot();
    private final LyricTrackEntryTransition.DotSnapshot targetDotsGeometryScratch =
            new LyricTrackEntryTransition.DotSnapshot();
    private final Paint loadingDotsPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] targetDotOpacitiesScratch =
            new float[LyricWaitingDotsPolicy.DOT_COUNT];
    private final OfficialLyricTextRenderer renderer;
    private final ArrayDeque<LyricRowTextView> recycledRows = new ArrayDeque<>();
    private final SparseArray<LyricRowTextView> activeRows = new SparseArray<>();
    private int[] scratchSlotHeights = new int[24];
    private int[] scratchRowGaps = new int[24];
    private final Paint edgeFadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final LinearGradient topFadeShader = new LinearGradient(
            0f, 0f, 0f, 1f, 0x00FFFFFF, 0xFFFFFFFF, Shader.TileMode.CLAMP);
    private final LinearGradient bottomFadeShader = new LinearGradient(
            0f, 0f, 0f, 1f, 0xFFFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
    private final Matrix edgeShaderMatrix = new Matrix();

    private WordLyricModel model;
    private HomeCardLyricBridge.CardConfig cardConfig = HomeCardLyricBridge.CardConfig.defaults();
    private LyricUiConfig effectiveUiConfig = LyricUiConfig.defaults();
    private int primaryArgb = 0xFFFFFFFF;
    private int baseArgb = 0xFFFFFFFF;
    private int glowArgb = 0xFFFFD68A;
    private boolean glowAllowed = true;
    private int effectiveMainFontTenthsSp = LyricUiConfig.defaults().mainFontTenthsSp;
    private boolean playing;
    private boolean scrubbing;
    private long scrubPositionMs;
    private boolean holdPositionForPendingTrackSwitch;
    private long lastSampledPlaybackPosMs;
    private PositionProvider positionProvider;
    private boolean compactLandscape;
    private boolean rtlLayout;
    private String trackKey = "";

    private int currentScrollAnchorIndex = -1;
    private int scrollState = 0; // 0 = IDLE, 2 = SETTLING (matches RecyclerView without triggering drag reset)
    private float scrollCarryStartPx;
    private long scrollStartElapsedMs;
    private long scrollDurationMs;
    private boolean scrollAnimating;
    private boolean needsInitialTrackSnap = true;
    private boolean frameStepScheduled;
    private boolean layoutForceDirty = true;
    private boolean lastLayoutGeometryChanged = true;
    private boolean settledFullPassDone;
    private boolean inDispatchDraw;

    private LyricScrubMotionController.ScrollSession scrubSession;
    private WordLyricModel scrubSessionModel;
    private int scrubSessionWidth = -1;
    private int scrubSessionHeight = -1;
    private boolean scrubSessionApplePosition;
    private boolean wasEffectiveScrubbing;
    private final int[] scrubRowOffsetScratch = new int[2];

    private boolean lastSecondaryAnimating;
    private boolean lastCascadeAnimating;
    private int lastAnchorForWindow = -1;
    private int lastRenderedWindowStart = -1;
    private int lastRenderedWindowEnd = -1;
    private float lastTopFadePx;
    private float lastBottomFadePx;
    private boolean hadAttachedDraw;
    private boolean loadingLyrics;
    private String lastContentTrackKey = "";
    private boolean hadLoadingOrEmptyOnCurrentTrack;
    private boolean pendingTrackEntryRise;
    private int suppressedDotsRowIndex = -1;

    private final Runnable frameStepRunnable = this::performScheduledFrameStep;

    public InAppLyricViewportView(Context context) {
        super(context);
        frameScheduler = new LyricAnimationFrameScheduler(
                () -> effectiveUiConfig == null ? 0 : effectiveUiConfig.maxRefreshRateHz);
        renderer = new OfficialLyricTextRenderer(createRendererHost());
        setClickable(false);
        setFocusable(false);
        setLongClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setClipChildren(true);
        setClipToPadding(false);
        setWillNotDraw(false);
        edgeFadePaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        return false;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    public void setHoldPositionForPendingTrackSwitch(boolean hold) {
        this.holdPositionForPendingTrackSwitch = hold;
    }

    public void bind(
            WordLyricModel nextModel,
            HomeCardLyricBridge.CardConfig nextCardConfig,
            int nextPrimaryArgb,
            int nextBaseArgb,
            int nextGlowArgb,
            boolean nextGlowAllowed,
            int nextEffectiveMainFontTenthsSp,
            boolean nextPlaying,
            boolean nextScrubbing,
            long nextScrubPositionMs,
            PositionProvider nextPositionProvider,
            boolean nextCompactLandscape,
            boolean nextRtlLayout,
            String nextTrackKey) {
        bind(
                nextModel,
                nextCardConfig,
                nextPrimaryArgb,
                nextBaseArgb,
                nextGlowArgb,
                nextGlowAllowed,
                nextEffectiveMainFontTenthsSp,
                nextPlaying,
                nextScrubbing,
                nextScrubPositionMs,
                nextPositionProvider,
                nextCompactLandscape,
                nextRtlLayout,
                nextTrackKey,
                false);
    }

    public void bind(
            WordLyricModel nextModel,
            HomeCardLyricBridge.CardConfig nextCardConfig,
            int nextPrimaryArgb,
            int nextBaseArgb,
            int nextGlowArgb,
            boolean nextGlowAllowed,
            int nextEffectiveMainFontTenthsSp,
            boolean nextPlaying,
            boolean nextScrubbing,
            long nextScrubPositionMs,
            PositionProvider nextPositionProvider,
            boolean nextCompactLandscape,
            boolean nextRtlLayout,
            String nextTrackKey,
            boolean nextLoadingLyrics) {
        HomeCardLyricBridge.CardConfig safeConfig = nextCardConfig == null
                ? HomeCardLyricBridge.CardConfig.defaults()
                : nextCardConfig;
        String safeTrackKey = nextTrackKey == null ? "" : nextTrackKey;
        boolean hasNextLines = nextModel != null && !nextModel.lines.isEmpty();
        boolean modelChanged = this.model != nextModel || !Objects.equals(this.trackKey, safeTrackKey);
        boolean loadingChanged = this.loadingLyrics != nextLoadingLyrics;
        boolean layoutConfigChanged = !safeConfig.equals(this.cardConfig)
                || this.effectiveMainFontTenthsSp != nextEffectiveMainFontTenthsSp
                || this.compactLandscape != nextCompactLandscape
                || this.rtlLayout != nextRtlLayout;
        boolean colorTargetChanged = this.primaryArgb != nextPrimaryArgb
                || this.baseArgb != nextBaseArgb
                || this.glowArgb != nextGlowArgb
                || this.glowAllowed != nextGlowAllowed;
        long providerPosMs = nextPositionProvider != null
                ? Math.max(0L, nextPositionProvider.positionMillis())
                : -1L;
        boolean pausedPositionChanged = !nextPlaying
                && !nextScrubbing
                && providerPosMs >= 0L
                && Math.abs(providerPosMs - lastSampledPlaybackPosMs) > 16L;
        boolean stateChanged = this.playing != nextPlaying
                || this.scrubbing != nextScrubbing
                || (nextScrubbing && this.scrubPositionMs != nextScrubPositionMs)
                || pausedPositionChanged;

        LyricTrackEntryTransition.DotSnapshot capturedSlotDots = null;
        if (modelChanged || !hasNextLines) {
            if (captureVisibleSlotDotsSnapshot(lastSampledPlaybackPosMs, liveSlotDotsSnapshot)) {
                capturedSlotDots = liveSlotDotsSnapshot;
            }
        }

        this.model = nextModel;
        this.cardConfig = safeConfig;
        this.primaryArgb = nextPrimaryArgb;
        this.baseArgb = nextBaseArgb;
        this.glowArgb = nextGlowArgb;
        this.glowAllowed = nextGlowAllowed;
        this.effectiveMainFontTenthsSp = Math.max(120, Math.min(280, nextEffectiveMainFontTenthsSp));
        this.playing = nextPlaying;
        this.scrubbing = nextScrubbing;
        this.scrubPositionMs = Math.max(0L, nextScrubPositionMs);
        this.positionProvider = nextPositionProvider;
        this.compactLandscape = nextCompactLandscape;
        this.rtlLayout = nextRtlLayout;
        this.trackKey = safeTrackKey;
        this.loadingLyrics = nextLoadingLyrics;

        LyricUiConfig nextUi = safeConfig.uiConfig.buildUpon()
                .mainFontTenthsSp(this.effectiveMainFontTenthsSp)
                .build();
        boolean uiChanged = !nextUi.equals(this.effectiveUiConfig);
        if (uiChanged) {
            boolean enterSpringDisabled = this.effectiveUiConfig != null
                    && this.effectiveUiConfig.lyricEnterSpringEnabled
                    && !nextUi.lyricEnterSpringEnabled;
            this.effectiveUiConfig = nextUi;
            renderer.setConfig(nextUi);
            if (enterSpringDisabled) {
                OfficialLyricViewportSupport.resetInAppAppleCascade(this);
            }
        }
        renderer.setAppearance(safeConfig.appearanceFontChoice());
        renderer.setAuxiliaryMode(LyricAuxiliaryMode.of(
                safeConfig.translationEnabled, safeConfig.romanizationEnabled), modelChanged);

        boolean entryMotionAllowed = nextUi.motionMode != LyricUiConfig.MOTION_OFF
                && ValueAnimator.areAnimatorsEnabled();
        long nowMs = SystemClock.elapsedRealtime();
        boolean colorAnimAllowed = ValueAnimator.areAnimatorsEnabled();
        boolean colorCrossfadeChanged = colorCrossfade.setTarget(
                nextPrimaryArgb,
                nextBaseArgb,
                nextGlowArgb,
                nextGlowAllowed ? 1f : 0f,
                nowMs,
                colorAnimAllowed);
        applyCrossfadedRendererColors(nowMs);
        if (!hasNextLines) {
            pendingTrackSwitchOrigin.clear();
            if (!safeTrackKey.isEmpty() && (nextLoadingLyrics || !lastContentTrackKey.isEmpty())) {
                hadLoadingOrEmptyOnCurrentTrack = true;
            }
            entryTransition.updateLoadingState(
                    nextLoadingLyrics,
                    safeTrackKey,
                    nowMs,
                    entryMotionAllowed,
                    capturedSlotDots);
        }

        if (modelChanged) {
            resetScrubMotionState();
            renderer.resetInAppTrackState();
            OfficialLyricViewportSupport.resetInAppAppleCascade(this);
            detachAllActiveRows();
            frameHeader.clear();
            currentScrollAnchorIndex = -1;
            lastAnchorForWindow = -1;
            lastSampledPlaybackPosMs = 0L;
            scrollCarryStartPx = 0f;
            scrollAnimating = false;
            scrollState = 0;
            needsInitialTrackSnap = true;
            hadAttachedDraw = false;
            layoutForceDirty = true;
            lastLayoutGeometryChanged = true;
            settledFullPassDone = false;
            if (hasNextLines) {
                if (capturedSlotDots != null) {
                    pendingTrackSwitchOrigin.copyFrom(capturedSlotDots);
                } else {
                    pendingTrackSwitchOrigin.clear();
                }
                boolean switchedFromPriorContent = !lastContentTrackKey.isEmpty()
                        && !Objects.equals(lastContentTrackKey, safeTrackKey);
                pendingTrackEntryRise = switchedFromPriorContent
                        || hadLoadingOrEmptyOnCurrentTrack
                        || entryTransition.isLoadingOrActive()
                        || pendingTrackSwitchOrigin.valid;
                lastContentTrackKey = safeTrackKey;
                hadLoadingOrEmptyOnCurrentTrack = false;
            } else {
                pendingTrackSwitchOrigin.clear();
                pendingTrackEntryRise = false;
            }
        } else {
            if (hasNextLines) {
                lastContentTrackKey = safeTrackKey;
                hadLoadingOrEmptyOnCurrentTrack = false;
            }
            if (layoutConfigChanged || uiChanged) {
                layoutForceDirty = true;
                settledFullPassDone = false;
            }
            if (stateChanged || colorTargetChanged || colorCrossfadeChanged) {
                settledFullPassDone = false;
            }
        }

        if (getWidth() > 0 && getHeight() > 0) {
            if (hasNextLines) {
                if (modelChanged || layoutConfigChanged || uiChanged || stateChanged || needsInitialTrackSnap) {
                    syncWindowAndLayout(!needsInitialTrackSnap && !modelChanged);
                }
                invalidateViewportAndVisibleRows();
            } else if (modelChanged || loadingChanged || colorTargetChanged || colorCrossfadeChanged || entryTransition.isActive()) {
                invalidate();
            }
        } else if (modelChanged || layoutConfigChanged || loadingChanged || entryTransition.isActive()) {
            requestLayout();
        }
        if (modelChanged || layoutConfigChanged || stateChanged || loadingChanged
                || colorTargetChanged || colorCrossfadeChanged || shouldContinueFrameLoop()) {
            scheduleFrameStep();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (shouldContinueFrameLoop()) {
            scheduleFrameStep();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopFrameStep();
        resetScrubMotionState();
        OfficialLyricViewportSupport.resetInAppAppleCascade(this);
        entryTransition.reset();
        colorCrossfade.reset();
        dotsOverlaySample.clear();
        liveSlotDotsSnapshot.clear();
        pendingTrackSwitchOrigin.clear();
        targetDotsGeometryScratch.clear();
        pendingTrackEntryRise = false;
        hadLoadingOrEmptyOnCurrentTrack = false;
        suppressedDotsRowIndex = -1;
        frameHeader.clear();
        scrollAnimating = false;
        scrollState = 0;
        settledFullPassDone = false;
        inDispatchDraw = false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int measuredWidth = MeasureSpec.getSize(widthMeasureSpec);
        int measuredHeight = MeasureSpec.getSize(heightMeasureSpec);
        setMeasuredDimension(measuredWidth, measuredHeight);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if ((r - l) <= 0 || (b - t) <= 0) {
            return;
        }
        if (changed) {
            layoutForceDirty = true;
            settledFullPassDone = false;
        }
        syncWindowAndLayout(hadAttachedDraw && !needsInitialTrackSnap);
        invalidateViewportAndVisibleRows();
        if (shouldContinueFrameLoop()) {
            scheduleFrameStep();
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int viewWidth = getWidth();
        int viewHeight = getHeight();
        if (viewWidth <= 0 || viewHeight <= 0) {
            return;
        }
        long nowMs = SystemClock.elapsedRealtime();
        long posMs = samplePlaybackPositionMillis();
        applyCrossfadedRendererColors(nowMs);
        if (model == null || model.lines.isEmpty()) {
            if (!loadingLyrics && !entryTransition.isActive()) {
                return;
            }
            hadAttachedDraw = true;
            sampleEntryDotsOverlay(nowMs, posMs, viewWidth, viewHeight);
            if (dotsOverlaySample.visible) {
                drawEntryDotsSample(canvas, viewWidth, dotsOverlaySample);
            }
            if (shouldContinueFrameLoop()) {
                scheduleFrameStep();
            }
            return;
        }
        hadAttachedDraw = true;
        boolean effectiveScrub = isEffectiveScrubbing();
        boolean motionAllowed = effectiveUiConfig.motionMode != LyricUiConfig.MOTION_OFF;
        renderer.beginInAppViewportDraw();
        renderer.setInAppPlaybackContext(posMs, effectiveScrub, playing || effectiveScrub);
        frameHeader.populate(model, posMs, motionAllowed);

        lastCascadeAnimating = OfficialLyricViewportSupport.stepInAppAppleCascade(
                this,
                effectiveUiConfig.motionMode,
                effectiveScrub,
                nowMs);
        sampleEntryDotsOverlay(nowMs, posMs, viewWidth, viewHeight);
        suppressedDotsRowIndex = dotsOverlaySample.visible
                ? dotsOverlaySample.suppressTargetRowIndex
                : -1;

        computeActiveEdgeFades(viewHeight);
        boolean applyEdgeMask = lastTopFadePx >= 1f || lastBottomFadePx >= 1f;
        int saveCount = applyEdgeMask
                ? canvas.saveLayer(0f, 0f, viewWidth, viewHeight, null)
                : canvas.save();
        inDispatchDraw = true;
        try {
            super.dispatchDraw(canvas);
            if (dotsOverlaySample.visible) {
                drawEntryDotsSample(canvas, viewWidth, dotsOverlaySample);
            }
            if (applyEdgeMask) {
                drawVerticalEdgeFades(canvas, viewWidth, viewHeight);
            }
        } finally {
            suppressedDotsRowIndex = -1;
            inDispatchDraw = false;
            canvas.restoreToCount(saveCount);
        }

        if (shouldContinueFrameLoop()) {
            scheduleFrameStep();
        }
    }

    @Override
    public int getChildAdapterPosition(View child) {
        if (child instanceof LyricRowTextView) {
            return ((LyricRowTextView) child).adapterPosition;
        }
        return -1;
    }

    @Override
    public int getCascadeSeedChildPosition(View child) {
        if (child instanceof LyricRowTextView) {
            LyricRowTextView row = (LyricRowTextView) child;
            return row.hasLaidOutPosition ? row.adapterPosition : -1;
        }
        return -1;
    }

    @Override
    public int getScrollState() {
        return scrollState;
    }

    @Override
    public int resolveChildScaleAlignment(TextView child) {
        int configured = effectiveUiConfig == null ? LyricUiConfig.ALIGN_CENTER : effectiveUiConfig.alignment;
        if (configured != LyricUiConfig.ALIGN_DEFAULT) {
            return configured;
        }
        int sourceAlignment = LyricUiConfig.ALIGN_CENTER;
        if (child instanceof LyricRowTextView && ((LyricRowTextView) child).boundLine != null) {
            sourceAlignment = ((LyricRowTextView) child).boundLine.sourceAlignment;
        }
        return LyricSecondaryLayoutPolicy.alignment(configured, sourceAlignment);
    }

    @Override
    public void requestViewportAnimationFrame() {
        if (!isAttachedToWindow()) {
            return;
        }
        scheduleFrameStep();
    }

    private void performScheduledFrameStep() {
        frameStepScheduled = false;
        if (!isAttachedToWindow() || getWindowVisibility() != VISIBLE || getVisibility() != VISIBLE) {
            return;
        }
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        if (model != null && !model.lines.isEmpty()) {
            syncWindowAndLayout(!needsInitialTrackSnap);
            invalidateViewportAndVisibleRows();
        } else if (loadingLyrics || entryTransition.isActive()) {
            invalidate();
        } else {
            return;
        }
        if (shouldContinueFrameLoop()) {
            scheduleFrameStep();
        }
    }

    private void scheduleFrameStep() {
        if (frameStepScheduled || !isAttachedToWindow()) {
            return;
        }
        frameStepScheduled = true;
        frameScheduler.post(frameStepRunnable);
    }

    private void stopFrameStep() {
        frameStepScheduled = false;
        frameScheduler.cancel(frameStepRunnable);
    }

    private boolean isEffectiveScrubbing() {
        return scrubbing && cardConfig.scrubSyncEnabled;
    }

    private long samplePlaybackPositionMillis() {
        if (isEffectiveScrubbing()) {
            long pos = Math.max(0L, scrubPositionMs);
            lastSampledPlaybackPosMs = pos;
            return pos;
        }
        if (holdPositionForPendingTrackSwitch) {
            return lastSampledPlaybackPosMs;
        }
        PositionProvider provider = positionProvider;
        long pos = provider == null ? 0L : Math.max(0L, provider.positionMillis());
        lastSampledPlaybackPosMs = pos;
        return pos;
    }

    private void ensureScratchCapacity(int count) {
        if (scratchSlotHeights.length >= count && scratchRowGaps.length >= count) {
            return;
        }
        int next = Math.max(count, Math.max(scratchSlotHeights.length, 12) * 2);
        scratchSlotHeights = new int[next];
        scratchRowGaps = new int[next];
    }

    private static boolean layoutRowIfChanged(
            LyricRowTextView child,
            int top,
            int width,
            int height) {
        int bottom = top + height;
        boolean changed = !child.hasLaidOutPosition
                || child.getLeft() != 0
                || child.getTop() != top
                || child.getRight() != width
                || child.getBottom() != bottom;
        if (changed) {
            child.layout(0, top, width, bottom);
            child.hasLaidOutPosition = true;
        }
        return changed;
    }

    private void syncWindowAndLayout(boolean allowAnimations) {
        int viewportWidth = getWidth();
        int viewportHeight = getHeight();
        if (viewportWidth <= 0 || viewportHeight <= 0 || model == null || model.lines.isEmpty()) {
            return;
        }
        long nowMs = SystemClock.elapsedRealtime();
        long posMs = samplePlaybackPositionMillis();
        boolean effectiveScrub = isEffectiveScrubbing();
        boolean motionEnabled = allowAnimations && effectiveUiConfig.motionMode != LyricUiConfig.MOTION_OFF;
        boolean animateAllowed = motionEnabled && !effectiveScrub;

        int lineCount = model.lines.size();
        int anchorIndex = OfficialLyricViewportSupport.resolveInAppFocusAnchorIndex(model, posMs);
        if (anchorIndex < 0 || anchorIndex >= lineCount) {
            anchorIndex = Math.max(0, model.displayIndexAt(posMs));
        }

        renderer.setInAppPlaybackContext(posMs, effectiveScrub, playing || effectiveScrub);
        lastSecondaryAnimating = renderer.prepareSecondaryLayout(
                model,
                anchorIndex,
                posMs,
                motionEnabled,
                playing || effectiveScrub,
                anchorIndex,
                false,
                false);
        boolean translationAnimating = renderer.advanceTranslationLayoutAnimation();
        lastSecondaryAnimating |= translationAnimating;

        int normalSpacingPx = dp(LyricUiLayoutPolicy.lineSpacingTenthsDp(effectiveUiConfig) / 10f);
        int minPitchPx = dp(4f);

        if (effectiveScrub && !wasEffectiveScrubbing) {
            wasEffectiveScrubbing = true;
            scrollCarryStartPx = 0f;
            scrollAnimating = false;
            OfficialLyricViewportSupport.resetInAppAppleCascade(this);
            trackingBlurTransition.enterTracking(nowMs, motionEnabled);
            LyricScrubMotionController.ScrollSession session =
                    ensureScrubSession(viewportWidth, viewportHeight, normalSpacingPx);
            if (session != null) {
                float[] obs = calibrateScrubMapFromActiveRows(session, viewportHeight);
                session.enterDragging(obs[0], obs[1] > 0.5f, nowMs, motionEnabled);
            }
        } else if (!effectiveScrub && wasEffectiveScrubbing) {
            wasEffectiveScrubbing = false;
            LyricScrubMotionController.ScrollSession session =
                    ensureScrubSession(viewportWidth, viewportHeight, normalSpacingPx);
            if (session != null) {
                session.beginSettle(anchorIndex, nowMs, effectiveUiConfig.motionMode, motionEnabled);
            } else {
                trackingBlurTransition.leaveTracking(nowMs, motionEnabled);
            }
        } else if (effectiveScrub && (scrubSession == null || !scrubSession.isActive())) {
            LyricScrubMotionController.ScrollSession session =
                    ensureScrubSession(viewportWidth, viewportHeight, normalSpacingPx);
            if (session != null) {
                float[] obs = calibrateScrubMapFromActiveRows(session, viewportHeight);
                session.enterDragging(obs[0], obs[1] > 0.5f, nowMs, motionEnabled);
            }
        }

        if (effectiveScrub && scrubSession != null) {
            double continuousRow = LyricScrubMotionController.continuousAdapterPosition(
                    model, posMs, true);
            scrubSession.updateDragTarget(continuousRow, nowMs);
        }

        boolean scrubSessionActive = scrubSession != null && scrubSession.isActive();
        int cameraCenterRow = anchorIndex;
        if (scrubSessionActive) {
            scrubSession.map().computePositionAndOffset(scrubSession.positionY(), scrubRowOffsetScratch);
            cameraCenterRow = Math.max(0, Math.min(lineCount - 1, scrubRowOffsetScratch[0]));
        }

        int refPrev = (!scrubSessionActive
                && lastAnchorForWindow >= 0 && lastAnchorForWindow < lineCount
                && Math.abs(anchorIndex - lastAnchorForWindow) <= INSTANT_JUMP_LINE_THRESHOLD)
                ? lastAnchorForWindow
                : cameraCenterRow;
        int minFocus = Math.min(cameraCenterRow, refPrev);
        int maxFocus = Math.max(cameraCenterRow, refPrev);
        if (scrubSessionActive && Math.abs(anchorIndex - cameraCenterRow) <= INSTANT_JUMP_LINE_THRESHOLD) {
            minFocus = Math.min(minFocus, anchorIndex);
            maxFocus = Math.max(maxFocus, anchorIndex);
        }
        int winStart = Math.max(0, minFocus - WINDOW_ABOVE_COUNT);
        int winEnd = Math.min(lineCount - 1, maxFocus + WINDOW_BELOW_COUNT);

        // Snapshot existing layout top of the new anchor BEFORE updating the window if it exists.
        LyricRowTextView existingAnchorView = activeRows.get(anchorIndex);
        boolean hadExistingAnchorTop = existingAnchorView != null
                && existingAnchorView.getParent() == this
                && existingAnchorView.hasLaidOutPosition;
        float preSwitchAnchorTop = hadExistingAnchorTop ? existingAnchorView.getTop() : Float.NaN;

        // Snapshot one currently laid-out child inside [winStart, winEnd] BEFORE reconciling/calibrating
        // so any newly added/resized rows above it preserve exact screen coordinates with zero jump.
        int preRefRow = -1;
        int preRefTop = 0;
        if (scrubSessionActive) {
            int preferredRow = scrubSession.settleTargetRow() >= 0
                    ? scrubSession.settleTargetRow()
                    : anchorIndex;
            LyricRowTextView preferredView = activeRows.get(preferredRow);
            if (preferredRow >= winStart && preferredRow <= winEnd
                    && preferredView != null && preferredView.hasLaidOutPosition
                    && preferredView.boundLine != null
                    && (!preferredView.boundLine.isWaitingDots || preferredView.getHeight() > 0)) {
                preRefRow = preferredRow;
                preRefTop = preferredView.getTop();
            } else {
                for (int idx = winStart; idx <= winEnd; idx++) {
                    LyricRowTextView candidate = activeRows.get(idx);
                    if (candidate != null && candidate.hasLaidOutPosition && candidate.boundLine != null
                            && (!candidate.boundLine.isWaitingDots || candidate.getHeight() > 0)) {
                        preRefRow = idx;
                        preRefTop = candidate.getTop();
                        break;
                    }
                }
            }
        }

        boolean anyGeometryChanged = layoutForceDirty;
        if (reconcileWindowChildren(winStart, winEnd, viewportWidth)) {
            anyGeometryChanged = true;
        }
        if (lastRenderedWindowStart != winStart || lastRenderedWindowEnd != winEnd) {
            anyGeometryChanged = true;
        }
        lastRenderedWindowStart = winStart;
        lastRenderedWindowEnd = winEnd;
        lastAnchorForWindow = anchorIndex;

        int windowCount = winEnd - winStart + 1;
        ensureScratchCapacity(windowCount);
        int[] slotHeights = scratchSlotHeights;
        int[] rowGaps = scratchRowGaps;
        int widthSpec = MeasureSpec.makeMeasureSpec(viewportWidth, MeasureSpec.EXACTLY);

        for (int idx = winStart; idx <= winEnd; idx++) {
            int offset = idx - winStart;
            LyricRowTextView child = activeRows.get(idx);
            WordLine line = model.lines.get(idx);
            if (child == null || line == null) {
                slotHeights[offset] = 0;
                rowGaps[offset] = 0;
                continue;
            }
            int slotHeight = renderer.resolveInAppSlotHeight(child, line, viewportWidth);
            if (!line.isWaitingDots && slotHeight <= 0) {
                slotHeight = dp(WordLyricRenderConstants.LYRIC_SLOT_HEIGHT_DP);
            }
            slotHeight = Math.max(0, slotHeight);
            slotHeights[offset] = slotHeight;
            boolean needsMeasure = layoutForceDirty
                    || child.measureDirty
                    || !child.hasLaidOutPosition
                    || child.getMeasuredWidth() != viewportWidth
                    || child.getMeasuredHeight() != slotHeight;
            if (needsMeasure) {
                child.measure(widthSpec, MeasureSpec.makeMeasureSpec(slotHeight, MeasureSpec.EXACTLY));
                child.measureDirty = false;
                anyGeometryChanged = true;
            }

            int gapAfter;
            if (idx == lineCount - 1) {
                gapAfter = 0;
            } else if (line.isWaitingDots) {
                gapAfter = Math.round(normalSpacingPx * renderer.waitingDotsLayoutAmount(line));
            } else {
                gapAfter = normalSpacingPx;
            }
            if (slotHeight + gapAfter < minPitchPx && !(line.isWaitingDots && slotHeight == 0)) {
                gapAfter = Math.max(-slotHeight, minPitchPx - slotHeight);
            }
            rowGaps[offset] = gapAfter;
        }

        if (scrubSessionActive) {
            LyricScrubMotionController.VirtualScrollMap map = scrubSession.map();
            for (int idx = winStart; idx <= winEnd; idx++) {
                int offset = idx - winStart;
                LyricRowTextView child = activeRows.get(idx);
                WordLine line = model.lines.get(idx);
                if (child == null || line == null) {
                    continue;
                }
                float mainCenter = renderer.resolveInAppMainAnchorCenter(child, line);
                if (!Float.isFinite(mainCenter) || mainCenter < 0f) {
                    mainCenter = slotHeights[offset] * 0.5f;
                }
                int rowRestingTop = computeRestingAnchorTop(idx, mainCenter, viewportHeight);
                map.updateMeasuredRow(idx, slotHeights[offset] + rowGaps[offset], rowRestingTop, true);
            }
            int settleRow = scrubSession.settleTargetRow();
            boolean targetLaidOut = settleRow >= winStart && settleRow <= winEnd;
            if (settleRow >= 0 && settleRow < lineCount && !targetLaidOut) {
                int fallbackIdx = Math.max(0, Math.min(windowCount - 1, cameraCenterRow - winStart));
                float fallbackCenter = slotHeights[fallbackIdx] > 0
                        ? slotHeights[fallbackIdx] * 0.5f
                        : dp(22f);
                map.updateTopOffset(settleRow, computeRestingAnchorTop(
                        settleRow, fallbackCenter, viewportHeight));
            }
            boolean hasObserved = preRefRow >= 0;
            float observedY = hasObserved ? map.observedScrollY(preRefRow, preRefTop) : 0f;
            LyricScrubMotionController.StepResult step = scrubSession.step(
                    nowMs, observedY, hasObserved, targetLaidOut);
            if (step.justReleasedHandoff) {
                trackingBlurTransition.leaveTracking(nowMs, motionEnabled);
            }
            for (int idx = winStart; idx <= winEnd; idx++) {
                int offset = idx - winStart;
                LyricRowTextView child = activeRows.get(idx);
                if (child == null) {
                    continue;
                }
                int top = Math.round(map.cumulativeStart(idx) - step.nextScrollY);
                if (layoutRowIfChanged(child, top, viewportWidth, slotHeights[offset])) {
                    anyGeometryChanged = true;
                }
            }
            scrubSession.recordAppliedRecyclerY(step.nextScrollY, false);
            if (currentScrollAnchorIndex != anchorIndex || needsInitialTrackSnap) {
                anyGeometryChanged = true;
            }
            currentScrollAnchorIndex = anchorIndex;
            needsInitialTrackSnap = false;
            scrollCarryStartPx = 0f;
            scrollAnimating = false;
            scrollState = step.active ? 2 : 0;
            if (pendingTrackEntryRise) {
                pendingTrackEntryRise = false;
                pendingTrackSwitchOrigin.clear();
                entryTransition.reset();
            }
            layoutForceDirty = false;
            if (anyGeometryChanged) {
                lastLayoutGeometryChanged = true;
                settledFullPassDone = false;
            }
            return;
        }

        int anchorOffset = anchorIndex - winStart;
        LyricRowTextView anchorChild = activeRows.get(anchorIndex);
        WordLine anchorLine = model.lines.get(anchorIndex);
        float anchorMainCenter = anchorChild != null && anchorLine != null
                ? renderer.resolveInAppMainAnchorCenter(anchorChild, anchorLine)
                : slotHeights[anchorOffset] * 0.5f;
        if (!Float.isFinite(anchorMainCenter) || anchorMainCenter < 0f) {
            anchorMainCenter = slotHeights[anchorOffset] * 0.5f;
        }

        int restingAnchorTop = computeRestingAnchorTop(
                anchorIndex,
                anchorMainCenter,
                viewportHeight);

        if (currentScrollAnchorIndex != anchorIndex || needsInitialTrackSnap) {
            anyGeometryChanged = true;
            boolean shouldSnap;
            if (needsInitialTrackSnap || currentScrollAnchorIndex < 0) {
                shouldSnap = true;
            } else {
                shouldSnap = !animateAllowed
                        || Math.abs(anchorIndex - currentScrollAnchorIndex) > INSTANT_JUMP_LINE_THRESHOLD;
            }
            if (shouldSnap) {
                scrollCarryStartPx = 0f;
                scrollAnimating = false;
                scrollState = 0;
                OfficialLyricViewportSupport.resetInAppAppleCascade(this);
            } else {
                float oldTopOfNewAnchor = preSwitchAnchorTop;
                if (!hadExistingAnchorTop) {
                    oldTopOfNewAnchor = estimateAnchorTopFromPreviousLayout(
                            winStart,
                            winEnd,
                            slotHeights,
                            rowGaps,
                            anchorIndex);
                }
                if (Float.isFinite(oldTopOfNewAnchor)) {
                    float deltaScrollUpPx = oldTopOfNewAnchor - restingAnchorTop;
                    scrollDurationMs = resolveScrollDurationMs(effectiveUiConfig.motionMode);
                    if (Math.abs(deltaScrollUpPx) >= 0.5f && scrollDurationMs > 0L) {
                        OfficialLyricViewportSupport.startInAppAppleCascade(
                                this,
                                anchorIndex,
                                deltaScrollUpPx,
                                effectiveUiConfig.motionMode,
                                false);
                        scrollCarryStartPx = deltaScrollUpPx;
                        scrollStartElapsedMs = nowMs;
                        scrollAnimating = true;
                        scrollState = 2;
                    } else {
                        scrollCarryStartPx = 0f;
                        scrollAnimating = false;
                        scrollState = 0;
                        OfficialLyricViewportSupport.resetInAppAppleCascade(this);
                    }
                } else {
                    scrollCarryStartPx = 0f;
                    scrollAnimating = false;
                    scrollState = 0;
                    OfficialLyricViewportSupport.resetInAppAppleCascade(this);
                }
            }
            currentScrollAnchorIndex = anchorIndex;
            needsInitialTrackSnap = false;
        }

        float currentCarryPx = evaluateScrollCarryPx(nowMs);
        int anchorTop = Math.round(restingAnchorTop + currentCarryPx);

        if (anchorChild != null && layoutRowIfChanged(anchorChild, anchorTop, viewportWidth, slotHeights[anchorOffset])) {
            anyGeometryChanged = true;
        }

        int cursorTop = anchorTop;
        for (int idx = anchorIndex - 1; idx >= winStart; idx--) {
            int offset = idx - winStart;
            cursorTop -= rowGaps[offset] + slotHeights[offset];
            LyricRowTextView child = activeRows.get(idx);
            if (child != null && layoutRowIfChanged(child, cursorTop, viewportWidth, slotHeights[offset])) {
                anyGeometryChanged = true;
            }
        }

        int cursorBottom = anchorTop + slotHeights[anchorOffset] + rowGaps[anchorOffset];
        for (int idx = anchorIndex + 1; idx <= winEnd; idx++) {
            int offset = idx - winStart;
            LyricRowTextView child = activeRows.get(idx);
            int top = cursorBottom;
            if (child != null && layoutRowIfChanged(child, top, viewportWidth, slotHeights[offset])) {
                anyGeometryChanged = true;
            }
            cursorBottom = top + slotHeights[offset] + rowGaps[offset];
        }

        if (pendingTrackEntryRise || entryTransition.isLoading()) {
            boolean shouldRiseRows = pendingTrackEntryRise;
            pendingTrackEntryRise = false;
            boolean canAnimateEntry = effectiveUiConfig.motionMode != LyricUiConfig.MOTION_OFF
                    && ValueAnimator.areAnimatorsEnabled()
                    && !effectiveScrub;
            int activeIntroDotsRow = resolveActiveIntroDotsRowIndex(anchorIndex, posMs, canAnimateEntry);
            LyricTrackEntryTransition.DotSnapshot trackOrigin = pendingTrackSwitchOrigin.valid
                    ? pendingTrackSwitchOrigin
                    : null;
            entryTransition.onLyricsArrived(activeIntroDotsRow, nowMs, canAnimateEntry, trackOrigin);
            pendingTrackSwitchOrigin.clear();
            int stationaryRow = -1;
            if (activeIntroDotsRow >= 0 && entryTransition.isMorphingToIntroRow()) {
                stationaryRow = activeIntroDotsRow;
                WordLine targetDotsLine = model.lines.get(activeIntroDotsRow);
                if (targetDotsLine != null) {
                    targetDotsLine.waitingDotsPreEntered = true;
                }
            }
            if (shouldRiseRows && canAnimateEntry && effectiveUiConfig.lyricEnterSpringEnabled) {
                int leadPos = resolveEntryLeadPosition(winStart, winEnd, stationaryRow, anchorIndex);
                OfficialLyricViewportSupport.startInAppEntryRise(
                        this,
                        leadPos,
                        stationaryRow,
                        effectiveUiConfig.motionMode,
                        nowMs);
                anyGeometryChanged = true;
            }
        }

        layoutForceDirty = false;
        if (anyGeometryChanged) {
            lastLayoutGeometryChanged = true;
            settledFullPassDone = false;
        }
    }

    private int resolveActiveIntroDotsRowIndex(int anchorIndex, long posMs, boolean animatedDots) {
        if (model == null || anchorIndex < 0 || anchorIndex >= model.lines.size()) {
            return -1;
        }
        WordLine line = model.lines.get(anchorIndex);
        if (line != null
                && line.isWaitingDots
                && OfficialLyricViewportSupport.resolveWaitingDotsTargetActive(
                        line, anchorIndex, anchorIndex, posMs, anchorIndex, animatedDots)) {
            return anchorIndex;
        }
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, posMs);
        if (activeDots != null) {
            int idx = model.indexOfLine(activeDots);
            if (idx >= 0 && OfficialLyricViewportSupport.resolveWaitingDotsTargetActive(
                    activeDots, idx, anchorIndex, posMs, anchorIndex, animatedDots)) {
                return idx;
            }
        }
        return -1;
    }

    private int resolveEntryLeadPosition(
            int winStart,
            int winEnd,
            int stationaryRow,
            int anchorIndex) {
        if (stationaryRow >= 0) {
            return stationaryRow + 1;
        }
        for (int idx = winStart; idx <= winEnd; idx++) {
            LyricRowTextView child = activeRows.get(idx);
            if (child != null && child.hasLaidOutPosition && child.getBottom() > 0) {
                return idx;
            }
        }
        return Math.max(0, anchorIndex);
    }

    private void resetScrubMotionState() {
        wasEffectiveScrubbing = false;
        trackingBlurTransition.reset();
        if (scrubSession != null) {
            scrubSession.cancel();
            scrubSession = null;
        }
        scrubSessionModel = null;
        scrubSessionWidth = -1;
        scrubSessionHeight = -1;
    }

    private LyricScrubMotionController.ScrollSession ensureScrubSession(
            int viewportWidth,
            int viewportHeight,
            int normalSpacingPx) {
        if (model == null || model.lines.isEmpty() || viewportWidth <= 0 || viewportHeight <= 0) {
            return null;
        }
        int lineCount = model.lines.size();
        boolean applePos = cardConfig.applePosition;
        if (scrubSession != null
                && scrubSessionModel == model
                && scrubSessionWidth == viewportWidth
                && scrubSessionHeight == viewportHeight
                && scrubSessionApplePosition == applePos
                && scrubSession.map().rowCount() == lineCount) {
            return scrubSession;
        }
        boolean[] waitingFlags = new boolean[lineCount];
        for (int i = 0; i < lineCount; i++) {
            WordLine line = model.lines.get(i);
            waitingFlags[i] = line != null && line.isWaitingDots;
        }
        int defaultRowHeight = Math.max(1, dp(WordLyricRenderConstants.LYRIC_SLOT_MIN_HEIGHT_DP));
        int defaultPitch = Math.max(1, defaultRowHeight + Math.max(0, normalSpacingPx));
        int defaultTopOffset = computeRestingAnchorTop(
                lineCount > 1 ? 1 : 0, defaultRowHeight * 0.5f, viewportHeight);
        LyricScrubMotionController.VirtualScrollMap map =
                new LyricScrubMotionController.VirtualScrollMap(
                        lineCount, waitingFlags, defaultPitch, 0, defaultTopOffset);
        if (lineCount > 0) {
            map.updateTopOffset(0, computeRestingAnchorTop(0, defaultRowHeight * 0.5f, viewportHeight));
        }
        LyricScrubMotionController.ScrollSession session =
                new LyricScrubMotionController.ScrollSession(map);
        scrubSession = session;
        scrubSessionModel = model;
        scrubSessionWidth = viewportWidth;
        scrubSessionHeight = viewportHeight;
        scrubSessionApplePosition = applePos;
        return session;
    }

    private float[] calibrateScrubMapFromActiveRows(
            LyricScrubMotionController.ScrollSession session,
            int viewportHeight) {
        float[] result = new float[]{0f, 0f};
        if (session == null || model == null) {
            return result;
        }
        LyricScrubMotionController.VirtualScrollMap map = session.map();
        int lineCount = model.lines.size();
        int normalSpacingPx = dp(LyricUiLayoutPolicy.lineSpacingTenthsDp(effectiveUiConfig) / 10f);
        int minPitchPx = dp(4f);
        int preferredRefRow = -1;
        int preferredRefTop = 0;
        int fallbackRefRow = -1;
        int fallbackRefTop = 0;
        for (int i = 0; i < activeRows.size(); i++) {
            int pos = activeRows.keyAt(i);
            LyricRowTextView child = activeRows.valueAt(i);
            WordLine line = pos >= 0 && pos < lineCount ? model.lines.get(pos) : null;
            if (child == null || line == null || !child.hasLaidOutPosition) {
                continue;
            }
            int height = Math.max(0, child.getHeight());
            if (height <= 0 && !line.isWaitingDots) {
                continue;
            }
            int gapAfter = pos == lineCount - 1 ? 0
                    : (line.isWaitingDots
                    ? Math.round(normalSpacingPx * renderer.waitingDotsLayoutAmount(line))
                    : normalSpacingPx);
            if (height + gapAfter < minPitchPx && !(line.isWaitingDots && height == 0)) {
                gapAfter = Math.max(-height, minPitchPx - height);
            }
            float mainCenter = renderer.resolveInAppMainAnchorCenter(child, line);
            if (!Float.isFinite(mainCenter) || mainCenter < 0f) {
                mainCenter = height * 0.5f;
            }
            int rowTopOffset = computeRestingAnchorTop(pos, mainCenter, viewportHeight);
            map.updateMeasuredRow(pos, height + gapAfter, rowTopOffset, true);
            if (pos == currentScrollAnchorIndex && (!line.isWaitingDots || height > 0)) {
                preferredRefRow = pos;
                preferredRefTop = child.getTop();
            }
            if (fallbackRefRow < 0 && (!line.isWaitingDots || height > 0)) {
                fallbackRefRow = pos;
                fallbackRefTop = child.getTop();
            }
        }
        int chosenRow = preferredRefRow >= 0 ? preferredRefRow : fallbackRefRow;
        int chosenTop = preferredRefRow >= 0 ? preferredRefTop : fallbackRefTop;
        if (chosenRow >= 0) {
            result[0] = map.observedScrollY(chosenRow, chosenTop);
            result[1] = 1f;
        }
        return result;
    }

    private float estimateAnchorTopFromPreviousLayout(
            int winStart,
            int winEnd,
            int[] slotHeights,
            int[] rowGaps,
            int targetAnchorIndex) {
        LyricRowTextView prevView = activeRows.get(currentScrollAnchorIndex);
        if (prevView == null || !prevView.hasLaidOutPosition
                || currentScrollAnchorIndex < winStart
                || currentScrollAnchorIndex > winEnd) {
            return Float.NaN;
        }
        float top = prevView.getTop();
        if (targetAnchorIndex > currentScrollAnchorIndex) {
            for (int i = currentScrollAnchorIndex; i < targetAnchorIndex; i++) {
                int off = i - winStart;
                top += slotHeights[off] + rowGaps[off];
            }
        } else {
            for (int i = currentScrollAnchorIndex - 1; i >= targetAnchorIndex; i--) {
                int off = i - winStart;
                top -= slotHeights[off] + rowGaps[off];
            }
        }
        return top;
    }

    static int resolveInAppFadeLengthPx(
            int viewportHeight,
            boolean forTop,
            boolean applePosition,
            boolean verticalFadeEnabled,
            int requestedFadePx) {
        if (!verticalFadeEnabled || viewportHeight <= 0) {
            return 0;
        }
        int requested = Math.max(0, requestedFadePx);
        float maxFraction = forTop && applePosition
                ? IN_APP_APPLE_TOP_FADE_MAX_FRACTION
                : IN_APP_DEFAULT_FADE_MAX_FRACTION;
        return Math.min(requested, Math.max(0, Math.round(viewportHeight * maxFraction)));
    }

    static int resolveInAppAppleTopInsetPx(
            int viewportHeight,
            int topFadeLengthPx,
            int minBaseTopPx,
            int fadeClearancePx) {
        int minTopPx = Math.max(
                Math.max(0, minBaseTopPx),
                Math.max(0, topFadeLengthPx) + Math.max(0, fadeClearancePx));
        return LyricPositionPolicy.appleTopInsetPx(viewportHeight, minTopPx);
    }

    private int computeRestingAnchorTop(
            int anchorIndex,
            float anchorMainCenter,
            int viewportHeight) {
        if (cardConfig.applePosition) {
            int fadeLengthPx = resolveConfiguredFadeLengthPx(viewportHeight, true);
            int topInset = resolveInAppAppleTopInsetPx(
                    viewportHeight,
                    fadeLengthPx,
                    dp(compactLandscape ? 12f : 18f),
                    dp(2f));
            if (anchorIndex == 0) {
                return topInset;
            }
            int desiredCenter = LyricPositionPolicy.desiredCenterPx(
                    true, viewportHeight, 0, topInset, anchorMainCenter);
            return Math.round(desiredCenter - anchorMainCenter);
        }
        return Math.round(viewportHeight * 0.5f - anchorMainCenter);
    }

    private int resolveConfiguredFadeLengthPx(int viewportHeight, boolean forTop) {
        int requested = dp(effectiveUiConfig.verticalFadeLengthTenthsDp / 10f);
        return resolveInAppFadeLengthPx(
                viewportHeight,
                forTop,
                cardConfig.applePosition,
                effectiveUiConfig.verticalFadeEnabled,
                requested);
    }

    private void computeActiveEdgeFades(int viewportHeight) {
        if (!effectiveUiConfig.verticalFadeEnabled
                || viewportHeight <= dp(36f)
                || model == null
                || model.lines.isEmpty()) {
            lastTopFadePx = 0f;
            lastBottomFadePx = 0f;
            return;
        }
        int topMaxPx = resolveConfiguredFadeLengthPx(viewportHeight, true);
        int bottomMaxPx = resolveConfiguredFadeLengthPx(viewportHeight, false);

        float topStrength;
        if (lastRenderedWindowStart > 0) {
            topStrength = 1f;
        } else {
            LyricRowTextView firstView = activeRows.get(lastRenderedWindowStart);
            if (firstView == null || !firstView.hasLaidOutPosition) {
                topStrength = 0f;
            } else {
                float firstVisualTop = firstView.getTop() + firstView.getTranslationY();
                float encroach = topMaxPx - firstVisualTop;
                topStrength = topMaxPx > 0 ? clampUnit(encroach / topMaxPx) : 0f;
            }
        }

        float bottomStrength;
        int lastModelIndex = model.lines.size() - 1;
        if (lastRenderedWindowEnd < lastModelIndex) {
            bottomStrength = 1f;
        } else {
            LyricRowTextView lastView = activeRows.get(lastRenderedWindowEnd);
            if (lastView == null || !lastView.hasLaidOutPosition) {
                bottomStrength = 0f;
            } else {
                float lastVisualBottom = lastView.getBottom() + lastView.getTranslationY();
                float encroach = lastVisualBottom - (viewportHeight - bottomMaxPx);
                bottomStrength = bottomMaxPx > 0 ? clampUnit(encroach / bottomMaxPx) : 0f;
            }
        }

        lastTopFadePx = topMaxPx * topStrength;
        lastBottomFadePx = bottomMaxPx * bottomStrength;
    }

    private void drawVerticalEdgeFades(Canvas canvas, int width, int height) {
        if (lastTopFadePx >= 1f) {
            edgeShaderMatrix.reset();
            edgeShaderMatrix.setScale(1f, lastTopFadePx);
            topFadeShader.setLocalMatrix(edgeShaderMatrix);
            edgeFadePaint.setShader(topFadeShader);
            canvas.drawRect(0f, 0f, width, lastTopFadePx, edgeFadePaint);
        }
        if (lastBottomFadePx >= 1f) {
            float bottomTop = Math.max(0f, height - lastBottomFadePx);
            edgeShaderMatrix.reset();
            edgeShaderMatrix.setScale(1f, lastBottomFadePx);
            edgeShaderMatrix.postTranslate(0f, bottomTop);
            bottomFadeShader.setLocalMatrix(edgeShaderMatrix);
            edgeFadePaint.setShader(bottomFadeShader);
            canvas.drawRect(0f, bottomTop, width, height, edgeFadePaint);
        }
    }

    private float evaluateScrollCarryPx(long nowMs) {
        if (!scrollAnimating || scrollDurationMs <= 0L) {
            scrollAnimating = false;
            scrollState = 0;
            return 0f;
        }
        long elapsed = nowMs - scrollStartElapsedMs;
        if (elapsed >= scrollDurationMs) {
            scrollAnimating = false;
            scrollCarryStartPx = 0f;
            scrollState = 0;
            return 0f;
        }
        float raw = elapsed <= 0L ? 0f : (float) elapsed / (float) scrollDurationMs;
        float progress = LyricMotionPolicy.appleMotion(effectiveUiConfig.motionMode)
                ? AppleLyricMotionPolicy.springValue(raw)
                : ZhiToolLyricMotion.easeOutCubic(raw);
        return scrollCarryStartPx * (1f - progress);
    }

    private static long resolveScrollDurationMs(int motionMode) {
        if (motionMode == LyricUiConfig.MOTION_OFF) {
            return 0L;
        }
        return LyricMotionPolicy.appleMotion(motionMode)
                ? AppleLyricMotionPolicy.SCROLL_MS
                : LyricMotionPolicy.scrollMillis(motionMode);
    }

    private boolean reconcileWindowChildren(int winStart, int winEnd, int viewportWidth) {
        boolean windowChanged = false;
        for (int i = activeRows.size() - 1; i >= 0; i--) {
            int pos = activeRows.keyAt(i);
            if (pos < winStart || pos > winEnd) {
                LyricRowTextView view = activeRows.valueAt(i);
                activeRows.removeAt(i);
                recycleRowView(view);
                windowChanged = true;
            }
        }

        int horizontalPad = dp(compactLandscape ? 8f : 16f);
        float textSizePx = sp(LyricUiLayoutPolicy.mainTextSizeSp(effectiveUiConfig, true));
        Typeface baseTypeface = cardConfig.appleFont
                ? AppleLyricTypeface.resolve(false)
                : Typeface.DEFAULT;
        int targetDir = rtlLayout ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR;

        for (int pos = winStart; pos <= winEnd; pos++) {
            WordLine line = model.lines.get(pos);
            LyricRowTextView child = activeRows.get(pos);
            boolean rebind = child == null;
            if (child == null) {
                child = obtainRowView();
                activeRows.put(pos, child);
                windowChanged = true;
            }
            if (child.getParent() == null) {
                int insertIndex = Math.min(pos - winStart, getChildCount());
                addViewInLayout(child, insertIndex, generateDefaultLayoutParams(), true);
                windowChanged = true;
            }
            if (rebind || child.boundLine != line) {
                child.hasLaidOutPosition = false;
                child.measureDirty = true;
                child.setScaleX(1f);
                child.setScaleY(1f);
                child.setTranslationY(0f);
                child.setAlpha(1f);
                OfficialLyricViewportSupport.clearInAppRowVisualEffects(child);
                windowChanged = true;
            }
            child.adapterPosition = pos;
            child.boundLine = line;
            if (child.getPaddingLeft() != horizontalPad || child.getPaddingRight() != horizontalPad
                    || child.getPaddingTop() != 0 || child.getPaddingBottom() != 0) {
                child.setPadding(horizontalPad, 0, horizontalPad, 0);
                child.measureDirty = true;
                windowChanged = true;
            }
            if (child.getLayoutDirection() != targetDir) {
                child.setLayoutDirection(targetDir);
                child.measureDirty = true;
                windowChanged = true;
            }
            if (child.getTypeface() != baseTypeface) {
                child.setTypeface(baseTypeface);
                child.measureDirty = true;
                windowChanged = true;
            }
            if (Math.abs(child.getTextSize() - textSizePx) > 0.25f) {
                child.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textSizePx);
                child.measureDirty = true;
                windowChanged = true;
            }
            CharSequence targetText = line == null ? ""
                    : (line.isWaitingDots
                    ? LyricTextSanitizer.WAITING_DOTS_MARKER
                    : (!TextUtils.isEmpty(line.displayText) ? line.displayText : line.text));
            if (!TextUtils.equals(child.getText(), targetText)) {
                child.setText(targetText);
                child.measureDirty = true;
                windowChanged = true;
            }
        }
        return windowChanged;
    }

    private void detachAllActiveRows() {
        for (int i = activeRows.size() - 1; i >= 0; i--) {
            LyricRowTextView view = activeRows.valueAt(i);
            recycleRowView(view);
        }
        activeRows.clear();
        removeAllViewsInLayout();
    }

    private LyricRowTextView obtainRowView() {
        LyricRowTextView pooled = recycledRows.pollFirst();
        if (pooled != null) {
            return pooled;
        }
        return new LyricRowTextView(getContext(), this);
    }

    private void recycleRowView(LyricRowTextView view) {
        if (view == null) {
            return;
        }
        if (view.getParent() != null) {
            removeViewInLayout(view);
        }
        view.adapterPosition = -1;
        view.boundLine = null;
        view.hasLaidOutPosition = false;
        view.measureDirty = true;
        view.setScaleX(1f);
        view.setScaleY(1f);
        view.setTranslationY(0f);
        view.setAlpha(1f);
        OfficialLyricViewportSupport.clearInAppRowVisualEffects(view);
        if (recycledRows.size() < 24) {
            recycledRows.addLast(view);
        }
    }

    void drawChildRow(Canvas canvas, LyricRowTextView child) {
        if (model == null || child == null || child.boundLine == null) {
            return;
        }
        int lineIndex = child.adapterPosition;
        if (suppressedDotsRowIndex >= 0 && lineIndex == suppressedDotsRowIndex) {
            return;
        }
        if (lineIndex < 0 || lineIndex >= model.lines.size()) {
            return;
        }
        WordLine line = child.boundLine;
        boolean motionAllowed = effectiveUiConfig.motionMode != LyricUiConfig.MOTION_OFF;
        DrawFrame frame;
        if (inDispatchDraw && frameHeader.matches(model, frameHeader.positionMs, motionAllowed)) {
            frame = frameHeader.toDrawFrame(line, lineIndex);
        } else {
            long posMs = samplePlaybackPositionMillis();
            boolean effectiveScrub = isEffectiveScrubbing();
            renderer.setInAppPlaybackContext(posMs, effectiveScrub, playing || effectiveScrub);
            frame = OfficialLyricViewportSupport.createInAppDrawFrame(
                    model,
                    line,
                    lineIndex,
                    posMs,
                    motionAllowed);
        }
        if (frame != null) {
            renderer.draw(canvas, child, frame);
        }
    }

    private OfficialLyricRendererHost createRendererHost() {
        return new OfficialLyricRendererHost() {
            @Override
            public long sampleAnimationTimeMillis() {
                return frameScheduler == null
                        ? SystemClock.elapsedRealtime()
                        : frameScheduler.sampleTimeMillis();
            }

            @Override
            public long estimatePlaybackPositionMillis() {
                return samplePlaybackPositionMillis();
            }

            @Override
            public boolean isScrubOrPostSeekActive() {
                return isEffectiveScrubbing() || (scrubSession != null && scrubSession.isActive());
            }

            @Override
            public boolean isLyricScrubbingNow() {
                return isEffectiveScrubbing();
            }

            @Override
            public boolean isSecondaryPlaybackAdvancing(boolean fallbackPlaybackAdvancing) {
                return playing || isEffectiveScrubbing();
            }

            @Override
            public boolean isLyricScrubScaleNeutralized() {
                return isEffectiveScrubbing() || trackingBlurTransition.target() < 0.5f;
            }

            @Override
            public boolean moduleOwnsOfficialRowScale() {
                return true;
            }

            @Override
            public float sampleScrubTrackingBlurFactor(long nowMs) {
                return trackingBlurTransition.sample(nowMs);
            }

            @Override
            public boolean isScrubTrackingBlurAnimating(long nowMs) {
                return trackingBlurTransition.isAnimating(nowMs);
            }

            @Override
            public void requestAnimationFrame(View view) {
                requestViewportAnimationFrame();
            }

            @Override
            public int resolveScaleAlignment(TextView textView, int configuredAlignment) {
                return resolveChildScaleAlignment(textView);
            }

            @Override
            public boolean isViewEffectAllowed(View view) {
                return true;
            }
        };
    }

    private void invalidateViewportAndVisibleRows() {
        long nowMs = SystemClock.elapsedRealtime();
        long posMs = samplePlaybackPositionMillis();
        boolean effectiveScrub = isEffectiveScrubbing();
        boolean viewportWideMotion = lastLayoutGeometryChanged
                || effectiveScrub
                || loadingLyrics
                || entryTransition.isActive()
                || colorCrossfade.isAnimating(nowMs)
                || (scrubSession != null && scrubSession.isActive())
                || trackingBlurTransition.isAnimating(nowMs)
                || scrollAnimating
                || lastCascadeAnimating
                || lastSecondaryAnimating
                || renderer.isInAppAnimationRunning();
        boolean fullPass = viewportWideMotion || !settledFullPassDone;

        invalidate();
        int h = getHeight();
        int pad = dp(48f);
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            View child = getChildAt(i);
            if (!(child instanceof LyricRowTextView) || child.getVisibility() != VISIBLE) {
                continue;
            }
            float top = child.getTop() + child.getTranslationY();
            float bottom = child.getBottom() + child.getTranslationY();
            if (h > 0 && (bottom < -pad || top > h + pad)) {
                continue;
            }
            if (fullPass) {
                child.invalidate();
                continue;
            }
            LyricRowTextView row = (LyricRowTextView) child;
            WordLine bound = row.boundLine;
            boolean timelineActive = bound != null
                    && bound.timeMillis <= posMs
                    && bound.endTimeMillis >= posMs;
            if (row.adapterPosition == currentScrollAnchorIndex
                    || timelineActive
                    || renderer.isInAppLineSelfAnimating(bound, nowMs)) {
                row.invalidate();
            }
        }
        settledFullPassDone = !viewportWideMotion;
        lastLayoutGeometryChanged = false;
    }

    private boolean shouldContinueFrameLoop() {
        if (!isAttachedToWindow()) {
            return false;
        }
        long nowMs = SystemClock.elapsedRealtime();
        if (loadingLyrics || entryTransition.isActive() || colorCrossfade.isAnimating(nowMs)) {
            return true;
        }
        if (model == null || model.lines.isEmpty()) {
            return false;
        }
        return playing
                || isEffectiveScrubbing()
                || (scrubSession != null && scrubSession.isActive())
                || trackingBlurTransition.isAnimating(nowMs)
                || scrollAnimating
                || lastSecondaryAnimating
                || lastCascadeAnimating
                || renderer.isInAppAnimationRunning();
    }

    private void sampleEntryDotsOverlay(
            long nowMs,
            long posMs,
            int viewportWidth,
            int viewportHeight) {
        dotsOverlaySample.clear();
        if (!entryTransition.isActive() && !loadingLyrics) {
            return;
        }
        float centerX = viewportWidth * 0.5f;
        float centerY = viewportHeight * 0.5f;
        float targetPivotX = centerX;
        float targetCenterY = centerY;
        float targetGroupScale = 1f;
        for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
            targetDotOpacitiesScratch[i] = 0f;
        }

        int targetRowIdx = entryTransition.morphTargetRowIndex();
        if (targetRowIdx >= 0 && model != null && targetRowIdx < model.lines.size()) {
            WordLine targetLine = model.lines.get(targetRowIdx);
            LyricRowTextView targetRow = activeRows.get(targetRowIdx);
            if (resolveRowWaitingDotsGeometry(
                    targetRow,
                    targetLine,
                    posMs,
                    false,
                    false,
                    targetDotsGeometryScratch)) {
                targetPivotX = targetDotsGeometryScratch.pivotX;
                targetCenterY = targetDotsGeometryScratch.centerY;
                targetGroupScale = targetDotsGeometryScratch.groupScale;
                System.arraycopy(
                        targetDotsGeometryScratch.opacities,
                        0,
                        targetDotOpacitiesScratch,
                        0,
                        LyricWaitingDotsPolicy.DOT_COUNT);
            } else {
                entryTransition.onLyricsArrived(
                        -1,
                        nowMs,
                        effectiveUiConfig.motionMode != LyricUiConfig.MOTION_OFF
                                && ValueAnimator.areAnimatorsEnabled());
            }
        }

        boolean motionApple = LyricMotionPolicy.appleMotion(effectiveUiConfig.motionMode);
        entryTransition.sampleDotsOverlay(
                nowMs,
                centerX,
                centerY,
                targetPivotX,
                targetCenterY,
                targetGroupScale,
                targetDotOpacitiesScratch,
                motionApple,
                dotsOverlaySample);
    }

    private boolean captureVisibleSlotDotsSnapshot(
            long posMs,
            LyricTrackEntryTransition.DotSnapshot out) {
        if (out == null) {
            return false;
        }
        out.clear();
        if (model == null || model.lines.isEmpty() || getWidth() <= 0 || getHeight() <= 0) {
            return false;
        }
        if (entryTransition.isActive() && !entryTransition.isMorphingToIntroRow()) {
            return false;
        }
        boolean animatedDots = effectiveUiConfig != null
                && effectiveUiConfig.motionMode != LyricUiConfig.MOTION_OFF
                && ValueAnimator.areAnimatorsEnabled();
        int candidateIdx = -1;
        if (currentScrollAnchorIndex >= 0 && currentScrollAnchorIndex < model.lines.size()) {
            candidateIdx = resolveActiveIntroDotsRowIndex(currentScrollAnchorIndex, posMs, animatedDots);
        }
        if (candidateIdx < 0) {
            WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, posMs);
            if (activeDots != null) {
                candidateIdx = model.indexOfLine(activeDots);
            }
        }
        if (candidateIdx < 0 || candidateIdx >= model.lines.size()) {
            return false;
        }
        WordLine line = model.lines.get(candidateIdx);
        LyricRowTextView row = activeRows.get(candidateIdx);
        return resolveRowWaitingDotsGeometry(row, line, posMs, true, true, out);
    }

    private boolean resolveRowWaitingDotsGeometry(
            LyricRowTextView row,
            WordLine line,
            long posMs,
            boolean requireInViewport,
            boolean requireVisibleOpacities,
            LyricTrackEntryTransition.DotSnapshot out) {
        if (out == null) {
            return false;
        }
        out.clear();
        if (line == null || !line.isWaitingDots || row == null || !row.hasLaidOutPosition) {
            return false;
        }
        int rowW = row.getWidth();
        int rowH = row.getHeight();
        if (rowW <= 0 || rowH <= 0) {
            return false;
        }
        if (requireInViewport) {
            float visualTop = row.getTop() + row.getTranslationY();
            float visualBottom = row.getBottom() + row.getTranslationY();
            if (visualBottom <= 0f || visualTop >= getHeight()) {
                return false;
            }
        }
        int availW = Math.max(1, rowW - row.getPaddingLeft() - row.getPaddingRight());
        int availH = Math.max(1, rowH - row.getPaddingTop() - row.getPaddingBottom());
        float mainSize = OfficialLyricViewportSupport.sp(
                getContext(), LyricUiLayoutPolicy.mainTextSizeSp(effectiveUiConfig, true));
        float boundedSize = LyricWaitingDotsPolicy.boundedTextSize(mainSize, availW);
        int resolvedAlignment = resolveChildScaleAlignment(row);
        boolean rtl = row.getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        float pivotX = LyricWaitingDotsPolicy.groupCenterX(
                resolvedAlignment,
                rtl,
                row.getLeft() + row.getPaddingLeft(),
                availW,
                boundedSize);
        float centerY = row.getTop()
                + row.getTranslationY()
                + row.getPaddingTop()
                + availH * 0.5f;
        boolean fullMotion = LyricMotionPolicy.fullMotion(effectiveUiConfig.motionMode)
                && ValueAnimator.areAnimatorsEnabled();
        LyricWaitingDotsPolicy.DotFrameState dotState = LyricWaitingDotsPolicy.evaluateDots(
                line.timeMillis,
                line.endTimeMillis,
                posMs,
                fullMotion,
                playing || isEffectiveScrubbing(),
                line.waitingDotsPreEntered);
        if (requireVisibleOpacities) {
            if (!dotState.anyVisible || dotState.groupScale <= 0.05f) {
                return false;
            }
            float maxAlpha = 0f;
            for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                if (dotState.opacities[i] > maxAlpha) {
                    maxAlpha = dotState.opacities[i];
                }
            }
            if (maxAlpha <= 0.01f) {
                return false;
            }
        }
        out.valid = true;
        out.pivotX = pivotX;
        out.centerY = centerY;
        out.groupScale = dotState.groupScale;
        for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
            out.opacities[i] = dotState.opacities[i];
        }
        return true;
    }

    private void drawEntryDotsSample(
            Canvas canvas,
            int viewportWidth,
            LyricTrackEntryTransition.DotsSample sample) {
        if (sample == null || !sample.visible || viewportWidth <= 0) {
            return;
        }
        int horizontalPad = dp(compactLandscape ? 8f : 16f);
        float availWidth = Math.max(1f, viewportWidth - horizontalPad * 2f);
        float mainSize = OfficialLyricViewportSupport.sp(
                getContext(), LyricUiLayoutPolicy.mainTextSizeSp(effectiveUiConfig, true));
        float boundedSize = LyricWaitingDotsPolicy.boundedTextSize(mainSize, availWidth);
        if (boundedSize <= 0f) {
            return;
        }
        float radius = boundedSize * (LyricWaitingDotsPolicy.DOT_DIAMETER_EM * 0.5f);
        float pitch = boundedSize * LyricWaitingDotsPolicy.DOT_PITCH_EM;
        int activeAlphaByte = LyricVisualAlphaPolicy.activeAlpha(effectiveUiConfig);
        int activeRgb = (colorCrossfade.isInitialized()
                ? colorCrossfade.currentPrimaryArgb()
                : primaryArgb) & 0x00FFFFFF;

        int save = canvas.save();
        try {
            canvas.scale(sample.groupScale, sample.groupScale, sample.pivotX, sample.centerY);
            for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                float dotAlpha = clampUnit(sample.opacities[i]);
                if (dotAlpha <= 0.002f) {
                    continue;
                }
                int visualOrder = rtlLayout ? (LyricWaitingDotsPolicy.DOT_COUNT - 1 - i) : i;
                float cx = sample.pivotX
                        + (visualOrder - (LyricWaitingDotsPolicy.DOT_COUNT - 1) * 0.5f) * pitch;
                int finalAlpha = Math.max(0, Math.min(255, Math.round(activeAlphaByte * dotAlpha)));
                loadingDotsPaint.setColor(activeRgb | (finalAlpha << 24));
                canvas.drawCircle(cx, sample.centerY, radius, loadingDotsPaint);
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private void applyCrossfadedRendererColors(long nowMs) {
        colorCrossfade.sample(nowMs);
        if (colorCrossfade.isInitialized()) {
            renderer.setDynamicColorStyle(
                    colorCrossfade.currentPrimaryArgb(),
                    colorCrossfade.currentBaseArgb(),
                    colorCrossfade.currentGlowArgb(),
                    colorCrossfade.currentGlowScale());
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private float sp(float value) {
        return android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP,
                value,
                getResources().getDisplayMetrics());
    }

    private static float clampUnit(float value) {
        return Math.max(0f, Math.min(1f, value));
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
    }

    private static final class LyricRowTextView extends TextView {
        private final InAppLyricViewportView owner;
        int adapterPosition = -1;
        WordLine boundLine;
        boolean hasLaidOutPosition;
        boolean measureDirty = true;

        LyricRowTextView(Context context, InAppLyricViewportView owner) {
            super(context);
            this.owner = owner;
            setIncludeFontPadding(false);
            setMinHeight(0);
            setMinimumHeight(0);
            setClickable(false);
            setFocusable(false);
            setLongClickable(false);
            setWillNotDraw(false);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return false;
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            owner.drawChildRow(canvas, this);
        }
    }
}
