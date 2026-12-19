package com.naivety.zhicolor.bridge;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugArea;
import com.naivety.zhicolor.bridge.diagnostics.BridgeEvents;
import com.naivety.zhicolor.bridge.diagnostics.StructuredBridgeLog;
import com.naivety.zhicolor.bridge.render.AppleLyricMotionPolicy;
import com.naivety.zhicolor.bridge.render.CharLiftGeometry;
import com.naivety.zhicolor.bridge.render.DrawFrame;
import com.naivety.zhicolor.bridge.render.LineProgressLiftMotion;
import com.naivety.zhicolor.bridge.render.LineTimedProgress;
import com.naivety.zhicolor.bridge.render.LyricDrawLayoutEngine;
import com.naivety.zhicolor.bridge.render.LyricDrawLine;
import com.naivety.zhicolor.bridge.render.LyricRevealFeatherPolicy;
import com.naivety.zhicolor.bridge.render.LyricSecondaryWindowPolicy;
import com.naivety.zhicolor.bridge.render.LyricTimingMode;
import com.naivety.zhicolor.bridge.render.LyricTranslationMarqueeMotion;
import com.naivety.zhicolor.bridge.render.LyricViewportMotionPolicy;
import com.naivety.zhicolor.bridge.render.LyricWakeRowPolicy;
import com.naivety.zhicolor.bridge.render.LyricWakeTransitionPolicy;
import com.naivety.zhicolor.bridge.render.LyricWrappedWindowMotion;
import com.naivety.zhicolor.bridge.render.SyllableLiftMotion;
import com.naivety.zhicolor.bridge.render.WordEmphasisGeometry;
import com.naivety.zhicolor.bridge.render.WordEmphasisMotion;
import com.naivety.zhicolor.bridge.render.WordLine;
import com.naivety.zhicolor.bridge.render.WordLyricModel;
import com.naivety.zhicolor.bridge.render.WordLyricRenderConstants;
import com.naivety.zhicolor.bridge.render.WordLyricRenderSupport;
import com.naivety.zhicolor.bridge.render.WordRange;
import com.naivety.zhicolor.bridge.render.ZhiToolLyricMotion;
import com.naivety.zhicolor.bridge.systemui.lyrics.LyricsRecyclerFieldAccessor;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.WeakHashMap;

final class OfficialLyricTextRenderer {
    private static final long AOD_WORD_PROGRESS_TO_LINE_ANIMATION_MS =
            LyricTimingTuningConstants.Aod.WORD_PROGRESS_TO_LINE_ANIMATION_MS;
    private final OfficialLyricRendererHost host;

    OfficialLyricTextRenderer() {
        this(OfficialLyricRendererHost.IDLE_DEFAULT);
    }

    OfficialLyricTextRenderer(OfficialLyricRendererHost host) {
        this.host = host == null ? OfficialLyricRendererHost.IDLE_DEFAULT : host;
        this.lineChangeElapsedMs = lyricAnimationTimeMillis();
    }

    private int fontChoice = LyricAppearanceSettings.APPLE;
    private final LyricAuxiliaryMotion auxiliaryMotion = new LyricAuxiliaryMotion();
    private final LyricAuxiliaryBlur auxiliaryBlur = new LyricAuxiliaryBlur();
    private long inAppSamplePositionMs = -1L;
    private boolean inAppScrubbingNow;
    private WordLine suppressedWaitingDotsLine;
    private final LyricRomanizationLayout romanizationLayouts = new LyricRomanizationLayout();
    private final Paint romanizationGeometryPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    void setInAppPlaybackContext(long positionMs, boolean scrubbingNow, boolean advancing) {
        inAppSamplePositionMs = positionMs;
        inAppScrubbingNow = scrubbingNow;
        setPlaybackAdvancing(advancing);
    }

    void setSuppressedWaitingDotsLine(WordLine line) {
        suppressedWaitingDotsLine = line;
    }

    int resolveInAppSlotHeight(TextView textView, WordLine line, float fallbackWidthPx) {
        return resolveSlotHeight(
                textView,
                line,
                resolveRenderableTranslation(line),
                false,
                fallbackWidthPx);
    }

    float resolveInAppMainAnchorCenter(View row, WordLine target) {
        TextView textView = OfficialLyricViewportSupport.findFirstTextView(row);
        MainRowGeometry geometry = mainGeometry(textView);
        if (geometry != null) {
            return geometry.focusCenter();
        }
        return estimateMainAnchor(row, target, false);
    }

    void beginInAppViewportDraw() {
        inAppViewportRowAnimating = false;
    }

    boolean isInAppLineSelfAnimating(WordLine line, long now) {
        if (line == null) {
            return false;
        }
        return line.isWaitingDots
                || line.visualFade.isRunning(now)
                || line.visualFocus.isRunning(now)
                || line.visualScale.isRunning(now)
                || line.highlightExit.isExiting()
                || line.highlightExit.isEntering(now)
                || line.visualSecondary.isRunning(now)
                || line.secondaryLayout.isRunning(now)
                || line.vocalLayout.isRunning(now)
                || line.vocalAppearance.isRunning(now)
                || line.waitingDotsLayout.isRunning(now)
                || line.wrappedWindow.isAnimating(now)
                || line.translationMarquee.isAnimating(now)
                || (line.secondaryLine != null && (line.secondaryLine.wrappedWindow.isAnimating(now)
                        || line.secondaryLine.translationMarquee.isAnimating(now)));
    }

    boolean isInAppAnimationRunning() {
        return inAppViewportRowAnimating
                || rowVisualAnimationRunning
                || auxiliaryMotion.running()
                || isModelSwitchRevealRunning()
                || wakeTransition.isRunning()
                || wakeTransition.isArmed();
    }

    boolean setAppearance(int nextFontChoice) {
        if (fontChoice == nextFontChoice) return false;
        fontChoice = nextFontChoice;
        configuredTypefaceCached = false;
        romanizationLayouts.clear();
        clearGlowCache();
        return true;
    }

    void resetInAppTrackState() {
        sampledPositions.clear();
        lastLine = null;
        scrubSweepModel = null;
        scrubSweepLastPosMs = -1L;
        scrubForwardOriginPosMs = -1L;
        scrubForwardOriginUpdatedAtMs = -1L;
        romanizationLayouts.clear();
        clearGlowCache();
        cancelModelSwitchReveal();
    }

    private LyricRomanizationLayout.Entry romanizationLayout(TextView view, WordLine line,
            float width, boolean secondary) {
        romanizationGeometryPaint.set(translationPaint);
        if (secondary) romanizationGeometryPaint.setTextSize(translationPaint.getTextSize() * secondaryTextRatio());
        return romanizationLayouts.resolve(line, auxiliaryMotion.romanization > 0f, romanizationGeometryPaint, width,
                line == null ? drawingAlignment : LyricSecondaryLayoutPolicy.alignment(uiConfig.alignment,line.sourceAlignment),
                view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
    }

    private float romanizationHeight(TextView view, WordLine line, float width, boolean secondary) {
        LyricRomanizationLayout.Entry layout = romanizationLayout(view,line,width,secondary);
        return layout == null ? 0f : auxiliaryMotion.romanization
                * (OfficialLyricViewportSupport.dp(view.getContext(), 2f) + layout.height());
    }

    private float auxiliarySlide(TextView view, float amount) {
        return uiConfig.translationDisplayMode == LyricUiConfig.TRANSLATION_ALL_LINES
                ? 0f : OfficialLyricViewportSupport.dp(view.getContext(), TRANSLATION_TOGGLE_SLIDE_DP)
                * (1f - amount);
    }

    private void drawRomanizationPass(Canvas canvas, TextView view, LyricGroupDrawContext state,
            LyricRomanizationLayout.Entry layout, boolean secondary, float top, float appearance) {
        float amount = auxiliaryMotion.romanization;
        if (layout == null || amount <= 0.001f) return;
        float y = top + OfficialLyricViewportSupport.dp(view.getContext(), 2f)
                + auxiliarySlide(view, amount);
        int color = scaleAlpha(auxiliaryBaseColor(state), drawBaseFade * appearance * amount);
        if (auxiliaryMotion.romanizationBlur <= 0f) {
            layout.draw(canvas, view.getPaddingLeft(), y, color);
            return;
        }
        Canvas layer = auxiliaryBlur.begin(canvas, view, secondary
                ? LyricAuxiliaryBlur.SECONDARY_ROMANIZATION : LyricAuxiliaryBlur.ROMANIZATION,
                auxiliaryMotion.romanizationBlur, y, y + layout.height());
        BlurMaskFilter mask = auxiliaryBlur.softwareMask();
        try {
            if (mask != null) layout.paint.setMaskFilter(mask);
            layout.draw(layer, view.getPaddingLeft(), y, color);
        } finally {
            if (mask != null) layout.paint.setMaskFilter(null);
            if (!auxiliaryBlur.end(canvas)) layout.draw(canvas, view.getPaddingLeft(), y, color);
        }
    }

    long lyricAnimationTimeMillis() {
        return host.sampleAnimationTimeMillis();
    }
    private final WeakHashMap<WordLine, SampledPosition> sampledPositions = new WeakHashMap<>();
    private static final class SampledPosition {
        long time = Long.MIN_VALUE, position, glow;
    }

    // The leading word-progress edge is intentionally broad. It should read as a soft
    // illuminated wash, rather than a narrow rectangular scanner moving across the text.
    private static final float ACTIVE_FEATHER_WIDTH_FACTOR = 0.58f;
    private static final float GLOW_FEATHER_WIDTH_FACTOR = 0.74f;
    private static final int SOFTWARE_GLOW_FEATHER_BANDS = 12;
    // Keep the configured bloom warm and expressive; it is intentionally allowed to hug
    // the glyph a little more than the ultra-diffuse experiment did.
    private static final float SETTLED_GLOW_RADIUS_FACTOR = 1.22f;
    private static final float SETTLED_GLOW_ALPHA_FACTOR = 0.88f;
    private static final float WRAPPED_LINE_BASE_GAP_DP = 1f;
    // Sub-pixel lift is invisible; treat it as landed so the extra animation
    // frames stop instead of running forever behind a settled row.
    private static final float CHAR_LIFT_FRAME_EPSILON = 0.01f;
    private static int visibleMainDrawLines(WordLine line) {
        return line == null ? 2 : line.visibleWrappedLineLimit();
    }
    private static final long FOCUSED_REVEAL_ANIMATION_MS = 260L;
    private static final float TRANSLATION_TOGGLE_SLIDE_DP = 3f;
    private static final long TRANSLATION_TRANSIENT_MISS_GRACE_MS = 2_000L;
    private static final float TRANSLATION_SCROLL_START_PROGRESS = 0.08f;
    private static final float TRANSLATION_SCROLL_END_PROGRESS = 0.82f;
    private static final float MODEL_SWITCH_REVEAL_START_ALPHA = 0.76f;
    private final TextPaint inactivePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint playedPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint activePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint activeGlowPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint activeFeatherPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint translationPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint translationActivePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint translationFeatherPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final TextPaint glowRasterPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint glowBitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint introDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowFeatherMaskPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint.FontMetrics mainFontMetrics = new Paint.FontMetrics();
    private final Paint.FontMetrics translationFontMetrics = new Paint.FontMetrics();
    private final TextPaint secondaryGeometryPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint.FontMetrics secondaryFontMetrics = new Paint.FontMetrics();
    private final TextPaint secondaryTranslationGeometryPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics secondaryTranslationFontMetrics = new Paint.FontMetrics();
    private final Paint.FontMetrics glowFontMetrics = new Paint.FontMetrics();
    private final Rect opticalTextBounds = new Rect();
    private final Rect emphasisInkBounds = new Rect();
    private final Rect emphasisClipBounds = new Rect();
    private final LyricRevealFeatherPolicy.Bounds revealFeatherBounds =
            new LyricRevealFeatherPolicy.Bounds();
    private final LyricRevealFeatherPolicy.Bounds glowFeatherBounds =
            new LyricRevealFeatherPolicy.Bounds();
    private BlurMaskFilter emphasisMaskFilter;
    private int emphasisMaskRadiusKey;
    private final Matrix activeFeatherShaderMatrix = new Matrix();
    private final Matrix glowFeatherMaskShaderMatrix = new Matrix();
    private final LyricDrawLayoutEngine drawLayoutEngine =
            new LyricDrawLayoutEngine(
                    (text, start, end) -> inactivePaint.measureText(text, start, end));
    private final List<LyricDrawLine> drawLines = drawLayoutEngine.lines();
    // The engines pool mutable rows: building a vocal must never replace main rows.
    private final LyricDrawLayoutEngine secondaryDrawLayoutEngine =
            new LyricDrawLayoutEngine(
                    (text, start, end) -> secondaryGeometryPaint.measureText(text, start, end));
    private final List<LyricDrawLine> secondaryDrawLines = secondaryDrawLayoutEngine.lines();
    private final LyricSecondaryWindowPolicy.TextWidth secondaryTextWidth =
            (text, start, end) -> translationPaint.measureText(text, start, end);
    private LinearGradient activeFeatherShader;
    private String activeFeatherPrimaryColor;
    // A continuous alpha mask keeps the cached glyph glow soft at the progress boundary.
    private final LinearGradient glowFeatherMaskShader = new LinearGradient(
            0f,
            0f,
            1f,
            0f,
            new int[]{
                    0xFFFFFFFF,
                    0xFAFFFFFF,
                    0xE1FFFFFF,
                    0xA0FFFFFF,
                    0x52FFFFFF,
                    0x15FFFFFF,
                    0x00FFFFFF
            },
            new float[]{0f, 0.13f, 0.32f, 0.55f, 0.76f, 0.92f, 1f},
            Shader.TileMode.CLAMP);
    private final PorterDuffXfermode glowFeatherMaskXfermode =
            new PorterDuffXfermode(PorterDuff.Mode.DST_IN);
    private final GlowSegmentCache[] emphasisGlowSegmentCaches = createEmphasisGlowCaches();
    private static GlowSegmentCache[] createEmphasisGlowCaches() {
        GlowSegmentCache[] result = new GlowSegmentCache[32];
        for (int i = 0; i < result.length; i++) result[i] = new GlowSegmentCache();
        return result;
    }
    private final GlowSegmentCache[] glowSegmentCaches = {
            new GlowSegmentCache(),
            new GlowSegmentCache(),
            new GlowSegmentCache(),
            new GlowSegmentCache(),
            new GlowSegmentCache(),
            new GlowSegmentCache()
    };
    private long glowCacheUseCounter;
    private final GraphemeLayoutCache[] graphemeLayoutCaches = {
            new GraphemeLayoutCache(),
            new GraphemeLayoutCache(),
            new GraphemeLayoutCache(),
            new GraphemeLayoutCache()
    };
    private long graphemeCacheUseCounter;
    private final CharLiftState charLift = new CharLiftState();
    private final LyricDrawLine compactLiftLine = new LyricDrawLine();
    private final int[] compactLiftStarts = {0}, compactLiftEnds = {0};
    private final float[] compactLiftWidths = {0f};
    /**
     * Sticky after a lifted draw throws. A draw error reaching the
     * coordinator blacklists the binding and falls back to native rendering
     * for good, so this effect gives itself up instead.
     */
    private boolean charLiftUnavailable;
    private BlurMaskFilter glowMaskFilter;
    private int glowMaskRadiusKey = -1;
    private volatile boolean scrollScaleEnabled = LyricUiConfig.defaults().scaleEnabled;
    private volatile boolean inactiveBlurEnabled = LyricUiConfig.defaults().blurEnabled;
    private volatile boolean lineTimedProgressEnabled =
            LyricUiSettings.DEFAULT_LINE_TIMED_PROGRESS_ENABLED;
    private volatile boolean translationProgressEnabled =
            LyricUiSettings.DEFAULT_TRANSLATION_PROGRESS_ENABLED;
    private volatile boolean charLiftEnabled =
            LyricUiSettings.DEFAULT_CHAR_LIFT_ENABLED;
    private volatile int charLiftStrengthPercent =
            LyricUiSettings.DEFAULT_CHAR_LIFT_STRENGTH_PERCENT;
    volatile LyricUiConfig uiConfig = LyricUiConfig.defaults();
    private String baseLyricColorHex = "#FFFFFF";
    private String dynamicPrimaryColorHex;
    private String dynamicGlowColorHex;
    private float dynamicGlowAlphaScale = 1f;
    private volatile LyricUiPalette palette = LyricUiPalette.from(uiConfig, baseLyricColorHex);
    private volatile boolean aodLowFrameRateMode;
    private volatile boolean playbackAdvancing;
    private long lastOverflowStartLogAt;
    private long rowEmphasisPosition;
    private boolean rowEmphasisSelected;

    private WordLine lastLine;
    private long lineChangeElapsedMs;
    private WordLyricModel scrubSweepModel;
    private long scrubSweepLastPosMs = -1L;
    private long scrubForwardOriginPosMs = -1L;
    private long scrubForwardOriginUpdatedAtMs = -1L;
    private long lastRenderableTranslationLineTimeMillis = Long.MIN_VALUE;
    private String lastRenderableTranslationNormalizedText = "";
    private String lastRenderableTranslationText = "";
    private long lastRenderableTranslationAtElapsedMs = -1L;
    private final LyricWrappedWindowMotion.Sample mainLineWindow =
            new LyricWrappedWindowMotion.Sample();
    private final LyricWrappedWindowMotion.Sample secondaryLineWindow =
            new LyricWrappedWindowMotion.Sample();
    private final LyricTranslationMarqueeMotion.Sample translationMarqueeSample =
            new LyricTranslationMarqueeMotion.Sample();
    private Typeface configuredTypefaceSource;
    private Typeface configuredTypeface;
    private final OfficialLyricTypefaceResolver typefaceResolver = new OfficialLyricTypefaceResolver();
    private int configuredTypefaceWeight = Integer.MIN_VALUE;
    private boolean configuredTypefaceCached;
    private final LyricGroupDrawContext lyricGroupDrawContext =
            new LyricGroupDrawContext();
    private long modelSwitchRevealStartedAtMs = -1L;
    final LyricWakeTransitionPolicy wakeTransition =
            new LyricWakeTransitionPolicy(AOD_WORD_PROGRESS_TO_LINE_ANIMATION_MS);
    private float frameAodAmount;
    private float rowWakeActivation = 1f;
    private float rowBrightInkAmount;
    private float rowWakeFillAmount;
    private boolean rowBrightActive;
    private float mainProgressAodAmount;
    private LinearGradient wakeHighlightShader;
    private float wakeShaderX, wakeShaderWidth, wakeShaderReveal, wakeShaderAmount;
    private int wakeShaderColor;
    private float drawBaseFade = 1f;
    private float rowVisualFade = 1f;
    private float rowVisualBlurRadius = 0f;
    private boolean rowVisualAnimationRunning;
    private boolean inAppViewportRowAnimating;
    private final Rect lyricViewportRect = new Rect();
    private final Rect lyricClipBoundsRect = new Rect();
    private final LyricViewportMotionPolicy.ViewportBounds lyricViewportBounds =
            new LyricViewportMotionPolicy.ViewportBounds();
    private final RectF lyricRowBounds = new RectF();
    private final RectF lyricFocusBounds = new RectF();
    private final RectF lyricVisibleContentBounds = new RectF();
    private WeakReference<View> cachedViewportRecyclerRef;
    private long cachedViewportTimeMs = Long.MIN_VALUE;
    private int cachedViewportScaleActiveIndex = Integer.MIN_VALUE;
    private int cachedViewportWidth = -1;
    private int cachedViewportHeight = -1;
    private int cachedViewportChildCount = -1;
    private int cachedViewportMotionMode = -1;
    private int cachedViewportScrollY;
    private int cachedViewportFirstChildTop;
    private int cachedViewportTranslationY;
    private boolean cachedViewportAodMode;
    private boolean cachedViewportEntrySpringActive;
    private boolean cachedViewportParentBlurActive;
    private boolean cachedCascadeMoving;
    private boolean cachedViewportBoundsValid;
    private boolean cachedActiveFocusFound;
    private boolean cachedScrollMoving;
    private boolean cachedIsColorOs17Layout;
    private float cachedViewportTop;
    private float cachedViewportBottom;
    private float cachedActiveFocusCenter;
    private float cachedActiveFocusHeight;
    private int cachedColorOs17AnchorQ;
    private final WeakHashMap<TextView, RowViewportEffectState> rowViewportEffectStates =
            new WeakHashMap<>();
    private final ViewportAnchorFrame anchorFrameScratch = new ViewportAnchorFrame();
    private final float[] rowEffectsScratch = new float[2];

    private static final class RowViewportEffectState {
        boolean valid;
        boolean active;
        float focusAmount;
        float lastSpatialFade = 1f;
        int adapterPosition = -1;
        WeakReference<WordLyricModel> modelRef = new WeakReference<>(null);
        WeakReference<WordLine> lineRef = new WeakReference<>(null);
    }

    private static final class ViewportAnchorFrame {
        float viewportTop;
        float viewportBottom;
        boolean entrySpringActive;
        boolean activeFocusFound;
        float activeFocusCenter;
        float activeFocusHeight;
        boolean isC17;
        int c17AnchorQ;
        int activeIdx = Integer.MIN_VALUE;
        float trackingBlurScale = 1f;
        float maxBlurRadius;
    }
    static final WeakHashMap<TextView, MainRowGeometry> MAIN_ROW_GEOMETRY = new WeakHashMap<>();

    static final class MainRowGeometry {
        String boundText;
        int viewWidth;
        Typeface typeface;
        float nativeTextSize;
        float contentTop;
        float top;
        float mainHeight;
        float groupHeight;
        float introHeight;
        float introAmount;

        float focusCenter() {
            return LyricMainAnchorPolicy.focusCenter(top, mainHeight, introHeight, introAmount);
        }

        float focusHeight() {
            return LyricMainAnchorPolicy.focusHeight(mainHeight, introHeight, introAmount);
        }
    }

    static MainRowGeometry mainGeometry(TextView textView) {
        if (textView == null) return null;
        MainRowGeometry geometry = MAIN_ROW_GEOMETRY.get(textView);
        return geometry != null && geometry.viewWidth == textView.getWidth()
                && geometry.typeface == textView.getTypeface()
                && geometry.nativeTextSize == textView.getTextSize()
                && TextUtils.equals(geometry.boundText, textView.getText()) ? geometry : null;
    }

    private void rememberMainGeometry(TextView textView, WordLine line,
            float mainHeight, int collapsedHeight, float groupHeight) {
        rememberMainGeometry(textView, line, mainHeight, collapsedHeight, groupHeight, 0f);
    }

    private void rememberMainGeometry(TextView textView, WordLine line,
            float mainHeight, int collapsedHeight, float groupHeight,
            float secondaryAboveOffset) {
        MainRowGeometry geometry = MAIN_ROW_GEOMETRY.get(textView);
        if (geometry == null) {
            geometry = new MainRowGeometry();
            MAIN_ROW_GEOMETRY.put(textView, geometry);
        }
        float baseTop = LyricMainAnchorPolicy.mainTop(mainHeight, collapsedHeight);
        geometry.boundText = textView.getText().toString();
        geometry.viewWidth = textView.getWidth();
        geometry.typeface = textView.getTypeface();
        geometry.nativeTextSize = textView.getTextSize();
        geometry.contentTop = baseTop;
        geometry.top = LyricSecondaryLayoutPolicy.mainTopWithSecondaryAbove(
                baseTop, secondaryAboveOffset > 0f, secondaryAboveOffset);
        geometry.mainHeight = mainHeight;
        geometry.groupHeight = groupHeight;
        geometry.introHeight = 0f;
        geometry.introAmount = 0f;
        OfficialLyricViewportSupport.applyOfficialLyricScalePivot(textView, host.resolveScaleAlignment(textView, uiConfig.alignment));
    }

    float estimateMainAnchor(View row, WordLine target) {
        return estimateMainAnchor(row, target, false);
    }

    float estimateMainAnchor(View row, WordLine target, boolean useTargetSecondary) {
        TextView textView = OfficialLyricViewportSupport.findFirstTextView(row);
        if (textView == null || target == null) return -1f;
        if (target.isWaitingDots) {
            return estimateExpandedWaitingDotsHeight(textView) * 0.5f;
        }
        MainRowGeometry previous = MAIN_ROW_GEOMETRY.remove(textView);
        float oldPivotX = textView.getPivotX();
        float oldPivot = textView.getPivotY();
        try {
            measureSlotHeight(
                    textView,
                    target,
                    resolveRenderableTranslation(target),
                    false,
                    true,
                    false,
                    useTargetSecondary,
                    0f);
            MainRowGeometry measured = MAIN_ROW_GEOMETRY.get(textView);
            return measured == null ? -1f : OfficialLyricViewportSupport.lyricMainAnchorCenterInItem(row);
        } finally {
            if (previous == null) MAIN_ROW_GEOMETRY.remove(textView);
            else MAIN_ROW_GEOMETRY.put(textView, previous);
            textView.setPivotX(oldPivotX);
            textView.setPivotY(oldPivot);
        }
    }

    static boolean mapMainLyricBounds(View row, View recycler, RectF bounds, boolean content) {
        return mapMainLyricBounds(row, recycler, bounds, content, false);
    }

    static boolean mapMainLyricBounds(
            View row,
            View recycler,
            RectF bounds,
            boolean content,
            boolean ignoreDirectChildTranslationY) {
        TextView textView = OfficialLyricViewportSupport.findFirstTextView(row);
        MainRowGeometry geometry = mainGeometry(textView);
        if (geometry == null) {
            return mapLyricBounds(row, recycler, bounds, ignoreDirectChildTranslationY);
        }
        float center = geometry.focusCenter();
        float height = geometry.focusHeight();
        bounds.set(0f,
                content ? geometry.contentTop : center - height * 0.5f,
                textView.getWidth(),
                content ? geometry.contentTop + geometry.groupHeight : center + height * 0.5f);
        return mapLocalLyricBounds(textView, recycler, bounds, ignoreDirectChildTranslationY);
    }
    private final LyricViewportMotionPolicy.State viewportMotion =
            new LyricViewportMotionPolicy.State();
    private boolean viewportMoving;
    private volatile boolean forceOfficialSlotHeight;
    private int drawingAlignment = LyricUiConfig.ALIGN_CENTER;
    private long trackRevealStartedAtMs = -1L;

    synchronized void armTrackReveal() {
        trackRevealStartedAtMs = lyricAnimationTimeMillis();
        armModelSwitchReveal();
    }

    synchronized void cancelTrackReveal() {
        trackRevealStartedAtMs = -1L;
        cancelModelSwitchReveal();
    }

    boolean prepareSecondaryLayout(WordLyricModel model, int focusedIndex, long position,
            boolean animate, boolean playbackAdvancing) {
        return prepareSecondaryLayout(
                model, focusedIndex, position, animate, playbackAdvancing, -1, false, false);
    }

    boolean prepareSecondaryLayout(WordLyricModel model, int focusedIndex, long position,
            boolean animate, boolean playbackAdvancing, int targetPosHint) {
        return prepareSecondaryLayout(
                model, focusedIndex, position, animate, playbackAdvancing, targetPosHint,
                false, false);
    }

    boolean prepareSecondaryLayout(WordLyricModel model, int focusedIndex, long position,
            boolean animate, boolean playbackAdvancing, int targetPosHint,
            boolean suppressForScrub, boolean forceAnimateHandoff) {
        if (model == null) return false;
        long now = lyricAnimationTimeMillis();
        boolean useMotion = animate && !aodLowFrameRateMode
                && uiConfig.motionMode != LyricUiConfig.MOTION_OFF
                && android.animation.ValueAnimator.areAnimatorsEnabled();
        boolean animatedWaitingDots = !aodLowFrameRateMode
                && LyricMotionPolicy.animate(
                        uiConfig.motionMode,
                        false,
                        android.animation.ValueAnimator.areAnimatorsEnabled());
        boolean scrubbingNow = inAppScrubbingNow || host.isLyricScrubbingNow();
        boolean running = false;
        for (int i = 0; i < model.lines.size(); i++) {
            WordLine line = model.lines.get(i);
            if (line.isWaitingDots) {
                boolean active = !suppressForScrub && OfficialLyricViewportSupport.resolveWaitingDotsTargetActive(
                        line, i, focusedIndex, position, targetPosHint, animatedWaitingDots);
                float dotsTarget = active ? 1f : 0f;
                long focusStepLimit = scrubbingNow ? 8L : 1L;
                boolean adjacentDots = forceAnimateHandoff
                        || (line.waitingDotsLayoutInitialized
                        && (focusedIndex < 0
                                || line.waitingDotsLayoutFocusIndex < 0
                                || Math.abs((long) focusedIndex - line.waitingDotsLayoutFocusIndex) <= focusStepLimit));
                if (!line.waitingDotsLayoutInitialized || !useMotion || !adjacentDots) {
                    line.waitingDotsLayout.reset(dotsTarget);
                } else {
                    long duration = Math.max(1L, LyricWaitingDotsPolicy.expandCollapseMillis(uiConfig.motionMode));
                    boolean appleSpring = LyricMotionPolicy.appleMotion(uiConfig.motionMode);
                    line.waitingDotsLayout.retarget(dotsTarget, now, duration, true, appleSpring);
                }
                line.waitingDotsLayoutInitialized = true;
                line.waitingDotsLayoutFocusIndex = focusedIndex;
                running |= line.waitingDotsLayout.isRunning(now);
            }
            boolean focused = i == focusedIndex;
            float target = focused ? 1f : 0f;
            int secondaryStepLimit = scrubbingNow ? 8 : 1;
            boolean adjacent = forceAnimateHandoff
                    || (line.secondaryLayoutInitialized
                    && Math.abs((long) focusedIndex - line.secondaryLayoutFocusIndex) <= secondaryStepLimit);
            boolean useAppleLayoutSpring = LyricMotionPolicy.appleMotion(uiConfig.motionMode);
            if (!line.secondaryLayoutInitialized || !useMotion || !adjacent) {
                line.secondaryLayout.reset(target);
                line.visualSecondary.reset(target);
                line.secondaryFocus = focused;
                line.secondaryChangedAtMs = now;
            } else {
                line.secondaryLayout.retarget(target, now,
                        Math.max(1L, LyricMotionPolicy.scrollMillis(uiConfig.motionMode)),
                        true, useAppleLayoutSpring);
                if (line.secondaryFocus != focused) {
                    line.secondaryFocus = focused;
                    line.secondaryChangedAtMs = now;
                }
                boolean waiting = focused && now - line.secondaryChangedAtMs
                        < LyricMotionPolicy.secondaryDelayMillis(uiConfig.motionMode);
                if (!waiting) line.visualSecondary.retarget(target, now,
                        LyricMotionPolicy.secondaryMillis(uiConfig.motionMode), true);
                running |= waiting;
            }
            line.secondaryLayoutInitialized = true;
            line.secondaryLayoutFocusIndex = focusedIndex;
            running |= line.secondaryLayout.isRunning(now) || line.visualSecondary.isRunning(now);
            WordLine vocal = line.secondaryLine;
            boolean appleSecondaryMotion = LyricMotionPolicy.appleSecondaryMotion(uiConfig.secondaryMotionMode);
            boolean singing = focused || model.isSingingLine(i, position);
            boolean vocalVisible = !suppressForScrub && LyricSecondaryLayoutPolicy.isVocalVisible(
                    line, singing, position, appleSecondaryMotion);
            float vocalTarget = vocalVisible ? 1f : 0f;
            if (!useMotion || !adjacent) {
                line.vocalLayout.reset(vocalTarget);
                line.vocalAppearance.reset(vocalTarget);
                line.vocalChangedAtMs = now;
                line.vocalVisible = vocalVisible;
            } else {
                line.vocalLayout.retarget(vocalTarget, now,
                        LyricMotionPolicy.scrollMillis(uiConfig.motionMode), true, useAppleLayoutSpring);
                if (line.vocalVisible != vocalVisible) {
                    line.vocalVisible = vocalVisible;
                    line.vocalChangedAtMs = now;
                }
                if (appleSecondaryMotion) {
                    double stiffness = vocalVisible
                            ? LyricMotionPolicy.APPLE_SECONDARY_SHOW_STIFFNESS
                            : LyricMotionPolicy.APPLE_SECONDARY_HIDE_STIFFNESS;
                    double damping = vocalVisible
                            ? LyricMotionPolicy.APPLE_SECONDARY_SHOW_DAMPING
                            : LyricMotionPolicy.APPLE_SECONDARY_HIDE_DAMPING;
                    line.vocalAppearance.retargetSpring(vocalTarget, now, stiffness, damping, true);
                } else {
                    boolean waiting = vocalVisible && now - line.vocalChangedAtMs
                            < LyricMotionPolicy.secondaryDelayMillis(uiConfig.motionMode);
                    if (!waiting) line.vocalAppearance.retarget(vocalTarget, now,
                            LyricMotionPolicy.secondaryMillis(uiConfig.motionMode), true);
                    running |= waiting;
                }
            }
            long threshold = LyricSecondaryLayoutPolicy.secondaryThresholdMillis(vocal);
            running |= line.vocalLayout.isRunning(now) || line.vocalAppearance.isRunning(now)
                    || (!suppressForScrub && !appleSecondaryMotion && useMotion && playbackAdvancing && singing
                        && vocal != null && position < threshold);
        }
        return running;
    }

    private float focusLayoutAmount(WordLine line) {
        return line == null ? 0f : line.secondaryLayout.value(lyricAnimationTimeMillis());
    }

    float waitingDotsLayoutAmount(WordLine line) {
        if (line == null || !line.isWaitingDots) {
            return 1f;
        }
        if (!uiConfig.waitingDotsEnabled) {
            return 0f;
        }
        if (!line.waitingDotsLayoutInitialized) {
            long position = inAppSamplePositionMs >= 0L
                    ? inAppSamplePositionMs
                    : host.estimatePlaybackPositionMillis();
            boolean animatedDots = !aodLowFrameRateMode
                    && LyricMotionPolicy.animate(
                            uiConfig.motionMode,
                            false,
                            android.animation.ValueAnimator.areAnimatorsEnabled());
            float initial = position >= 0L
                    && LyricWaitingDotsPolicy.shouldExpandWaitingDotsLayout(
                            line, position, animatedDots)
                    ? 1f : 0f;
            line.waitingDotsLayout.reset(initial);
            line.waitingDotsLayoutInitialized = true;
            return initial;
        }
        return Math.max(0f, Math.min(1f, line.waitingDotsLayout.value(lyricAnimationTimeMillis())));
    }

    String renderableTranslationForLine(WordLine line) {
        return resolveRenderableTranslation(line);
    }

    int estimateExpandedWaitingDotsHeight(TextView textView) {
        if (textView == null) {
            return 0;
        }
        float mainSize = OfficialLyricViewportSupport.sp(textView.getContext(), LyricUiLayoutPolicy.mainTextSizeSp(uiConfig, true));
        return Math.max(1, Math.round(LyricWaitingDotsPolicy.rowHeight(mainSize, 0f)));
    }

    private float rowTranslationAmount(WordLine line, float enabledAmount) {
        return LyricSecondaryLayoutPolicy.translationAmount(
                uiConfig.translationDisplayMode == LyricUiConfig.TRANSLATION_ALL_LINES,
                enabledAmount, focusLayoutAmount(line));
    }

    private float secondaryTranslationAmount(WordLine line, float enabledAmount) {
        return line == null || line.secondaryLine == null
                || LyricAuxiliaryTextPolicy.translation(line.secondaryLine).isEmpty()
                ? 0f : rowTranslationAmount(line, enabledAmount);
    }

    private float secondaryTextRatio() {
        return uiConfig.secondaryFontRatioPercent / 100f;
    }

    private float secondaryTranslationHeight() {
        secondaryTranslationGeometryPaint.set(translationPaint);
        secondaryTranslationGeometryPaint.setTextSize(translationPaint.getTextSize() * secondaryTextRatio());
        secondaryTranslationGeometryPaint.getFontMetrics(secondaryTranslationFontMetrics);
        return LyricUiLayoutPolicy.fontOuterHeight(
                secondaryTranslationFontMetrics.top, secondaryTranslationFontMetrics.bottom);
    }

    private void setTranslationTextSize(float size) {
        translationPaint.setTextSize(size);
        translationActivePaint.setTextSize(size);
        translationFeatherPaint.setTextSize(size);
    }

    synchronized void armModelSwitchReveal() {
        modelSwitchRevealStartedAtMs = lyricAnimationTimeMillis();
    }

    synchronized void cancelModelSwitchReveal() {
        modelSwitchRevealStartedAtMs = -1L;
    }

    private boolean animateAuxiliary() {
        return LyricMotionPolicy.animate(uiConfig.motionMode, aodLowFrameRateMode,
                android.animation.ValueAnimator.areAnimatorsEnabled());
    }

    synchronized boolean setAuxiliaryMode(LyricAuxiliaryMode mode, boolean immediate) {
        if (!immediate && auxiliaryMotion.settledAt(mode)) return false;
        long duration = immediate || !animateAuxiliary() ? 0L : LyricMotionPolicy.scrollMillis(uiConfig.motionMode);
        return auxiliaryMotion.select(mode, duration == 0L ? 0L : lyricAnimationTimeMillis(), duration,
                LyricMotionPolicy.fullMotion(uiConfig.motionMode));
    }

    void setStyleOptions(
            boolean scrollScaleEnabled,
            boolean inactiveBlurEnabled,
            boolean lineTimedProgressEnabled,
            boolean translationProgressEnabled) {
        this.scrollScaleEnabled = scrollScaleEnabled;
        this.inactiveBlurEnabled = inactiveBlurEnabled;
        this.lineTimedProgressEnabled = lineTimedProgressEnabled;
        this.translationProgressEnabled = translationProgressEnabled;
    }

    void setInAppBaseColor(int baseArgb) {
        String nextHex = String.format(Locale.ROOT, "#%06X", baseArgb & 0x00FFFFFF);
        if (Objects.equals(baseLyricColorHex, nextHex)) {
            return;
        }
        baseLyricColorHex = nextHex;
        rebuildPalette();
    }

    /**
     * Smoothly overrides effective lyric primary, base, glow color, and glow alpha multiplier
     * without disturbing text layout caches (used for animated backdrop polarity transitions
     * on both Home card and Lockscreen Apple backdrop).
     */
    boolean setDynamicColorStyle(int primaryArgb, int baseArgb, int glowArgb, float glowAlphaScale) {
        String nextPrimaryHex = String.format(Locale.ROOT, "#%06X", primaryArgb & 0x00FFFFFF);
        String nextBaseHex = String.format(Locale.ROOT, "#%06X", baseArgb & 0x00FFFFFF);
        String nextGlowHex = String.format(Locale.ROOT, "#%06X", glowArgb & 0x00FFFFFF);
        float nextGlowScale = Math.max(0f, Math.min(1f, Float.isFinite(glowAlphaScale) ? glowAlphaScale : 1f));
        boolean primaryChanged = !Objects.equals(dynamicPrimaryColorHex, nextPrimaryHex);
        boolean baseChanged = !Objects.equals(baseLyricColorHex, nextBaseHex);
        boolean glowColorChanged = !Objects.equals(dynamicGlowColorHex, nextGlowHex);
        boolean glowScaleChanged = Math.abs(dynamicGlowAlphaScale - nextGlowScale) > 0.001f;
        if (!primaryChanged && !baseChanged && !glowColorChanged && !glowScaleChanged) {
            return false;
        }
        dynamicPrimaryColorHex = nextPrimaryHex;
        baseLyricColorHex = nextBaseHex;
        dynamicGlowColorHex = nextGlowHex;
        dynamicGlowAlphaScale = nextGlowScale;
        if (primaryChanged) {
            activeFeatherShader = null;
            activeFeatherPrimaryColor = null;
        }
        if (glowColorChanged) {
            clearGlowCache();
        }
        rebuildPalette();
        return true;
    }

    boolean clearDynamicColorStyle() {
        boolean hadOverride = dynamicPrimaryColorHex != null
                || dynamicGlowColorHex != null
                || !"#FFFFFF".equals(baseLyricColorHex)
                || Math.abs(dynamicGlowAlphaScale - 1f) > 0.001f;
        if (!hadOverride) {
            return false;
        }
        boolean glowChanged = dynamicGlowColorHex != null;
        dynamicPrimaryColorHex = null;
        dynamicGlowColorHex = null;
        baseLyricColorHex = "#FFFFFF";
        dynamicGlowAlphaScale = 1f;
        activeFeatherShader = null;
        activeFeatherPrimaryColor = null;
        if (glowChanged) {
            clearGlowCache();
        }
        rebuildPalette();
        return true;
    }

    private void rebuildPalette() {
        // Keep cached glowShadow raster at unit alpha; dynamicGlowAlphaScale modulates draw alpha cleanly.
        palette = LyricUiPalette.from(
                uiConfig,
                baseLyricColorHex,
                dynamicPrimaryColorHex,
                dynamicGlowColorHex,
                1f);
    }

    private String effectivePrimaryColorHex() {
        return dynamicPrimaryColorHex != null ? dynamicPrimaryColorHex : uiConfig.primaryColor;
    }

    int activeDotColorArgb() {
        return palette.active;
    }

    void setConfig(LyricUiConfig config) {
        if (config == null || config.equals(uiConfig)) return;
        LyricUiConfig previous = uiConfig;
        uiConfig = config;
        rebuildPalette();
        if (dynamicPrimaryColorHex == null && !config.primaryColor.equals(previous.primaryColor)) {
            activeFeatherShader = null;
            activeFeatherPrimaryColor = null;
        }
        scrollScaleEnabled = config.scaleEnabled;
        inactiveBlurEnabled = config.blurEnabled;
        lineTimedProgressEnabled = config.lineTimedProgressEnabled;
        translationProgressEnabled = config.translationProgressEnabled;
        charLiftEnabled = config.charLiftEnabled;
        charLiftStrengthPercent = config.charLiftStrengthPercent;
        clearGlowCache();
        if (host.isLayoutDiagnosticsEnabled()) {
            StructuredBridgeLog.info(
                    BridgeDebugArea.RENDERER,
                    BridgeEvents.RENDER_STATE_CHANGED,
                    "Updated lyric renderer config"
                    + " | previousAlignment=" + previous.alignment
                    + ", alignment=" + config.alignment
                    + ", fontSp10=" + config.mainFontTenthsSp
                    + ", lineSpacingDp10=" + config.lineSpacingTenthsDp
                    + ", wrappedLineSpacingDp10="
                    + config.wrappedLineSpacingTenthsDp);
        }
    }

    void setForceOfficialSlotHeight(boolean forceOfficialSlotHeight) {
        this.forceOfficialSlotHeight = forceOfficialSlotHeight;
    }

    void setPlaybackAdvancing(boolean advancing) {
        playbackAdvancing = advancing;
    }

    void setAodLowFrameRateMode(boolean aodLowFrameRateMode) {
        if (this.aodLowFrameRateMode == aodLowFrameRateMode) {
            return;
        }
        this.aodLowFrameRateMode = aodLowFrameRateMode;
        wakeTransition.setAod(aodLowFrameRateMode);
    }

    synchronized void finishTranslationLayoutChange() {
        auxiliaryMotion.finish();
    }

    // Sample once before measuring all rows. Drawing must consume the very same frame.
    synchronized boolean advanceTranslationLayoutAnimation() {
        if (!auxiliaryMotion.running()) return false;
        if (!animateAuxiliary()) auxiliaryMotion.finish();
        return auxiliaryMotion.advance(lyricAnimationTimeMillis());
    }

    boolean applySlotHeight(TextView textView, WordLine line) {
        return applySlotHeight(textView, line, false);
    }

    boolean applySlotHeight(TextView textView, WordLine line, boolean forceOfficialSlotHeight) {
        int height = resolveSlotHeight(
                textView,
                line,
                resolveRenderableTranslation(line),
                forceOfficialSlotHeight);
        if (height > 0 || (line != null && line.isWaitingDots)) {
            boolean changed = OfficialLyricViewportSupport.setOfficialLyricSlotHeight(textView, height, line != null && line.isWaitingDots);
            if (line != null && !line.isWaitingDots) {
                line.appliedSecondaryAmount = (line.secondaryLine != null
                        && !TextUtils.isEmpty(line.secondaryLine.text))
                        ? Math.max(0f, Math.min(1f, line.vocalLayout.value(lyricAnimationTimeMillis())))
                        : 0f;
            }
            return changed;
        }
        return false;
    }

    void draw(Canvas canvas, TextView textView, DrawFrame frame) {
        WordLine line = frame.line;
        long sampleTime = lyricAnimationTimeMillis();
        SampledPosition sampled = sampledPositions.get(line);
        if (sampled == null) {
            sampled = new SampledPosition();
            sampledPositions.put(line, sampled);
        }
        boolean scrubActive = inAppScrubbingNow || host.isScrubOrPostSeekActive();
        if (sampled.time != sampleTime
                || Math.abs(frame.position - sampled.position) > 500L
                || (scrubActive && frame.position != sampled.position)) {
            sampled.time = sampleTime;
            sampled.position = frame.position;
            sampled.glow = frame.glowPosition;
        }
        long position = sampled.position;
        long glowPosition = sampled.glow;
        if (canvas == null || textView == null || line == null || TextUtils.isEmpty(line.text)) {
            return;
        }
        if (textView.getWidth() <= 0 || textView.getHeight() <= 0) {
            return;
        }
        drawingAlignment = LyricSecondaryLayoutPolicy.alignment(uiConfig.alignment, line.sourceAlignment);
        if (lastLine != line) {
            lastLine = line;
            lineChangeElapsedMs = lyricAnimationTimeMillis();
        }

        String text = line.text;
        int leftPadding = textView.getPaddingLeft();
        int rightPadding = textView.getPaddingRight();
        float availableWidth = textView.getWidth() - leftPadding - rightPadding;
        if (availableWidth <= 1f) {
            return;
        }

        String renderableTranslation = resolveRenderableTranslation(line);
        boolean forceSlotHeight = forceOfficialSlotHeight && (frame.active || frame.focused);
        int fixedSlotHeight = resolveSlotHeight(
                textView,
                line,
                renderableTranslation,
                forceSlotHeight);
        if (fixedSlotHeight <= 0) {
            return;
        }
        // Binding/configuration and the shared translation-layout pass own row height.
        // Mutating LayoutParams from onDraw can make RecyclerView relayout while the
        // official SmoothScroller is settling, so drawing only consumes measured geometry.
        float availableHeight = textView.getHeight();
        if (availableHeight <= 0f) {
            return;
        }
        if ((line.isWaitingDots
                || (line.secondaryLine != null && !TextUtils.isEmpty(line.secondaryLine.text)))
                && Math.abs(availableHeight - fixedSlotHeight) > 1f
                && !aodLowFrameRateMode
                && textView.isLaidOut()
                && !textView.isLayoutRequested()) {
            host.requestSecondaryLyricLayoutRefresh();
        }
        boolean effectiveScrollScaleEnabled = scrollScaleEnabled;
        mainProgressAodAmount = 0f;
        // Advance custom opacity/blur state, but leave physical row scaling to the vendor
        // LyricsRecyclerView. Applying a second Canvas scale made the active row disagree with
        // the RecyclerView's n/animation state during page cross-fades and long seeks.
        resolveOfficialRowVisualState(textView, line, frame);
        float entryDrawAlpha = OfficialLyricViewportSupport.sampleEntryDrawAlpha(
                textView, sampleTime);
        drawBaseFade = resolveModelSwitchRevealAmount() * rowVisualFade * entryDrawAlpha;
        // Hidden holders still prepare their display lists. Only a visible focus/active
        // holder may advance the shared wake clock, so surface handoff cannot consume it.
        boolean wakeFrameVisible = textView.getWindowVisibility() == View.VISIBLE
                && OfficialLyricViewportSupport.isEffectivelyVisible(textView);
        if (frame.active || frame.focused
                || (line.aodVisualFocused && wakeTransition.amount() > 0f)) {
            if (wakeFrameVisible || !host.hasEffectivelyVisibleLyricSurface(null)) {
                wakeTransition.sample(lyricAnimationTimeMillis(), wakeFrameVisible,
                        uiConfig.motionMode != LyricUiConfig.MOTION_OFF
                                && android.animation.ValueAnimator.areAnimatorsEnabled());
            }
            frameAodAmount = wakeTransition.amount();
        } else {
            frameAodAmount = wakeTransition.amount();
        }
        if (aodLowFrameRateMode) line.aodVisualFocused = frame.focused;
        if (line.isWaitingDots) {
            try {
                if (line != suppressedWaitingDotsLine) {
                    drawWaitingDotsRow(
                            canvas,
                            textView,
                            frame,
                            line,
                            position,
                            wakeFrameVisible,
                            availableWidth,
                            availableHeight);
                }
            } finally {
                drawBaseFade = 1f;
            }
            return;
        }
        rowBrightActive = frame.active || line.highlightExit.isExiting();
        float brightActivation = line.highlightExit.highlightAmount();
        rowBrightInkAmount = rowBrightActive ? brightActivation : 0f;
        rowWakeActivation = LyricWakeRowPolicy.activation(
                line.aodVisualFocused, rowBrightActive, frameAodAmount, brightActivation);
        rowWakeFillAmount = LyricWakeRowPolicy.fillAmount(
                line.aodVisualFocused, rowBrightActive, frameAodAmount, brightActivation);
        boolean visualActiveLine = aodLowFrameRateMode ? frame.focused
                : rowBrightActive || (line.aodVisualFocused && frameAodAmount > 0f);
        float aodLineFillAmount = visualActiveLine
                ? resolveAodProgressToLineAmount(line)
                : 1f;

        float translationAmount = TextUtils.isEmpty(renderableTranslation)
                ? 0f
                : rowTranslationAmount(line, auxiliaryMotion.translation);
        boolean hasSecondaryText = line.secondaryLine != null
                && !TextUtils.isEmpty(line.secondaryLine.text);
        boolean compactSlot = !scrollScaleEnabled
                && !hasSecondaryText
                && TextUtils.isEmpty(renderableTranslation)
                && isCompactLyricSlot(textView, availableHeight);
        boolean untranslatedLayout = TextUtils.isEmpty(renderableTranslation) && !hasSecondaryText;
        configurePaints(textView, untranslatedLayout);
        float focusAmount = resolveFocusAmount(
                line,
                visualActiveLine,
                frame.focused,
                frame.activeIndex,
                effectiveScrollScaleEnabled);
        float appliedViewBlurRadius = resolveAppliedOfficialRowBlurRadius(textView, frame);
        OfficialLyricViewportSupport.applyFocusedOfficialLyricViewEffects(
                textView,
                appliedViewBlurRadius,
                inactiveBlurEnabled && appliedViewBlurRadius > 0f,
                host.isViewEffectAllowed(textView),
                host.isImmersiveLayoutAnimating(textView));
        boolean postSeekPhaseLocking = host.isPostSeekPhaseLocking();
        if ((frame.focused && focusAmount < 1f)
                || (wakeFrameVisible && (frame.active || frame.focused
                        || (line.aodVisualFocused && frameAodAmount > 0f)) && !aodLowFrameRateMode
                        && (wakeTransition.isRunning() || wakeTransition.isArmed()))
                || (!aodLowFrameRateMode && (rowVisualAnimationRunning || postSeekPhaseLocking))) {
            host.requestAnimationFrame(textView);
        }
        applyFade(1f, focusAmount);
        boolean lineAlreadySung = isLineAlreadySungForCharLift(
                frame.model,
                line,
                frame.lineIndex,
                frame.scaleActiveIndex,
                frame.active,
                position);
        try {
            if (compactSlot) {
                drawCompactLine(
                        canvas,
                        textView,
                        frame.model,
                        line,
                        position,
                        glowPosition,
                        visualActiveLine,
                        frame.active,
                        lineAlreadySung,
                        focusAmount,
                        aodLineFillAmount,
                        availableWidth,
                        availableHeight);
                return;
            }
            drawLyricGroup(
                    canvas,
                    textView,
                    frame.model,
                    line,
                    position,
                    glowPosition,
                    visualActiveLine,
                    frame.active,
                    lineAlreadySung,
                    availableWidth,
                    availableHeight,
                    focusAmount,
                    aodLineFillAmount,
                    translationAmount,
                    renderableTranslation);
            drawBaseFade = 1f;
            if (auxiliaryMotion.running()
                    || isModelSwitchRevealRunning()
                    || (!aodLowFrameRateMode && rowVisualAnimationRunning)) {
                host.requestAnimationFrame(textView);
            }
        } finally {
            drawBaseFade = 1f;
        }
    }

    private void drawWaitingDotsRow(
            Canvas canvas,
            TextView textView,
            DrawFrame frame,
            WordLine line,
            long position,
            boolean wakeFrameVisible,
            float availableWidth,
            float availableHeight) {
        configurePaints(textView, true);
        boolean visualActive = aodLowFrameRateMode
                ? frame.focused
                : frame.focused || (line.aodVisualFocused && frameAodAmount > 0f);
        float focusAmount = resolveFocusAmount(
                line, visualActive, frame.focused, frame.activeIndex, scrollScaleEnabled);
        float appliedViewBlurRadius = resolveAppliedOfficialRowBlurRadius(textView, frame);
        OfficialLyricViewportSupport.applyFocusedOfficialLyricViewEffects(
                textView,
                appliedViewBlurRadius,
                inactiveBlurEnabled && appliedViewBlurRadius > 0f,
                host.isViewEffectAllowed(textView),
                host.isImmersiveLayoutAnimating(textView));
        boolean scrubbingNow = inAppScrubbingNow || host.isLyricScrubbingNow();
        boolean playingAdvancing = host.isSecondaryPlaybackAdvancing(playbackAdvancing) || scrubbingNow;
        boolean fullWaitingMotion = LyricMotionPolicy.fullMotion(uiConfig.motionMode)
                && !aodLowFrameRateMode && android.animation.ValueAnimator.areAnimatorsEnabled();
        boolean postSeekPhaseLocking = host.isPostSeekPhaseLocking();
        if (!uiConfig.waitingDotsEnabled) {
            return;
        }
        if ((frame.focused && focusAmount < 1f)
                || (!aodLowFrameRateMode && (rowVisualAnimationRunning
                        || postSeekPhaseLocking
                        || (wakeFrameVisible && (frame.focused
                                || (line.aodVisualFocused && frameAodAmount > 0f))
                                && (wakeTransition.isRunning() || wakeTransition.isArmed()))
                        || LyricWaitingDotsPolicy.shouldAnimate(
                                line, position, playingAdvancing, fullWaitingMotion)))) {
            host.requestAnimationFrame(textView);
        }
        LyricWaitingDotsPolicy.DotFrameState dotState = LyricWaitingDotsPolicy.evaluateDots(
                line.timeMillis,
                line.endTimeMillis,
                position,
                fullWaitingMotion,
                playingAdvancing,
                line.waitingDotsPreEntered);
        if (!dotState.anyVisible) {
            return;
        }
        float mainSize = OfficialLyricViewportSupport.sp(textView.getContext(), LyricUiLayoutPolicy.mainTextSizeSp(uiConfig, true));
        float size = LyricWaitingDotsPolicy.boundedTextSize(mainSize, availableWidth);
        float baseRadius = size * (LyricWaitingDotsPolicy.DOT_DIAMETER_EM * 0.5f);
        float centerY = availableHeight * 0.5f;
        boolean rtl = textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float groupScale = dotState.groupScale;
        float groupPivotX = LyricWaitingDotsPolicy.groupCenterX(
                drawingAlignment,
                rtl,
                textView.getPaddingLeft(),
                availableWidth,
                size);
        int save = canvas.save();
        try {
            // Scale the entire 3-dot group uniformly around its center (matching Apple Music
            // InstrumentalContentLayer breathing & exit gather/shrink, where dots and gaps
            // expand/contract together instead of each dot pulsing in place).
            canvas.scale(groupScale, groupScale, groupPivotX, centerY);
            for (int i = 0; i < LyricWaitingDotsPolicy.DOT_COUNT; i++) {
                float alpha = dotState.opacities[i] * drawBaseFade;
                if (alpha <= 0.002f) {
                    continue;
                }
                float centerX = LyricWaitingDotsPolicy.dotCenterX(
                        i,
                        drawingAlignment,
                        rtl,
                        textView.getPaddingLeft(),
                        availableWidth,
                        size);
                introDotPaint.setColor(scaleAlpha(palette.active, alpha));
                canvas.drawCircle(centerX, centerY, baseRadius, introDotPaint);
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private synchronized String resolveRenderableTranslation(WordLine line) {
        if (line == null) {
            return "";
        }
        String translation = LyricAuxiliaryTextPolicy.translation(line);
        long now = lyricAnimationTimeMillis();
        if (!TextUtils.isEmpty(translation)) {
            lastRenderableTranslationLineTimeMillis = line.timeMillis;
            lastRenderableTranslationNormalizedText = line.normalizedText;
            lastRenderableTranslationText = translation;
            lastRenderableTranslationAtElapsedMs = now;
            return translation;
        }
        if (line.advancedTranslationProvided || !OfficialLyricViewportSupport.nullToEmpty(line.romanization).isEmpty()) return "";
        if (!TextUtils.isEmpty(line.normalizedText)
                && line.timeMillis == lastRenderableTranslationLineTimeMillis
                && line.normalizedText.equals(lastRenderableTranslationNormalizedText)
                && !TextUtils.isEmpty(lastRenderableTranslationText)
                && lastRenderableTranslationAtElapsedMs > 0L
                && now - lastRenderableTranslationAtElapsedMs
                <= TRANSLATION_TRANSIENT_MISS_GRACE_MS) {
            return lastRenderableTranslationText;
        }
        return "";
    }

    private synchronized void clearRenderableTranslationCache() {
        lastRenderableTranslationLineTimeMillis = Long.MIN_VALUE;
        lastRenderableTranslationNormalizedText = "";
        lastRenderableTranslationText = "";
        lastRenderableTranslationAtElapsedMs = -1L;
    }

    private synchronized float resolveModelSwitchRevealAmount() {
        if (aodLowFrameRateMode || uiConfig.motionMode == LyricUiConfig.MOTION_OFF
                || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            modelSwitchRevealStartedAtMs = -1L;
            return 1f;
        }
        if (modelSwitchRevealStartedAtMs < 0L) {
            return 1f;
        }
        long now = lyricAnimationTimeMillis();
        float rawProgress = Math.max(
                0f,
                Math.min(1f, (now - modelSwitchRevealStartedAtMs)
                        / (float) LyricMotionPolicy.songMillis(uiConfig.motionMode)));
        if (rawProgress >= 1f) {
            modelSwitchRevealStartedAtMs = -1L;
            return 1f;
        }
        return MODEL_SWITCH_REVEAL_START_ALPHA
                + (1f - MODEL_SWITCH_REVEAL_START_ALPHA) * ZhiToolLyricMotion.easeOutCubic(rawProgress);
    }

    private synchronized boolean isModelSwitchRevealRunning() {
        return modelSwitchRevealStartedAtMs >= 0L;
    }

    private float resolveFocusAmount(
            WordLine line, boolean activeLine, boolean focusedLine,
            int activeIndex, boolean effectiveScrollScaleEnabled) {
        return line == null ? 0f : line.visualFocus.value(lyricAnimationTimeMillis());
    }

    private float resolveOfficialRowVisualState(TextView textView, WordLine line, DrawFrame frame) {
        rowVisualFade = 1f;
        rowVisualBlurRadius = 0f;
        rowVisualAnimationRunning = false;
        if (line == null || frame == null) return 1f;
        long now = lyricAnimationTimeMillis();
        sampleLyricViewport(textView, frame);
        boolean scrubActive = inAppScrubbingNow || host.isLyricScrubbingNow();
        boolean motionEnabled = LyricMotionPolicy.animate(uiConfig.motionMode, aodLowFrameRateMode,
                android.animation.ValueAnimator.areAnimatorsEnabled());
        boolean attachedAndVisible = textView != null
                && textView.isAttachedToWindow()
                && textView.getWindowVisibility() == View.VISIBLE
                && motionEnabled;
        boolean animate = line.rowVisualScaleInitialized && attachedAndVisible;
        boolean exitAnimate = (line.rowVisualScaleInitialized || scrubActive) && attachedAndVisible;
        boolean timedHighlight = !WordLyricRenderSupport.shouldUseTimestampHighlight(frame.model, line)
                && shouldDrawWordProgressForVisual(line, 0f);
        long completionPosition = timedHighlight
                ? resolveCharLiftLineRevealEnd(frame.model, line) : frame.position;
        boolean allowPassThroughSweep = timedHighlight
                && updateAndCheckScrubPassThrough(frame, line, completionPosition, scrubActive, now);
        boolean wasExiting = line.highlightExit.isExiting();
        line.highlightExit.sample(frame.active, frame.position, now, exitAnimate,
                completionPosition, LyricMotionPolicy.focusMillis(uiConfig.motionMode),
                scrubActive, line.timeMillis, allowPassThroughSweep);
        if (!wasExiting && line.highlightExit.isExiting()) {
            LyricAuxiliaryVisualPolicy.synchronizeExit(
                    line, now, !LyricMotionPolicy.appleSecondaryMotion(uiConfig.secondaryMotionMode));
        }
        // Animate the focus change in time; sample spatial falloff directly from the
        // full-screen viewport so it follows the native scroll without trailing it.
        float fade = 1f;
        if (!uiConfig.inactiveRowFadeEnabled) {
            fade = 1f;
        } else if (!frame.focused && !frame.active) {
            fade = LyricVisualAlphaPolicy.inactiveRowFadeMultiplier(uiConfig);
        }
        float focus = frame.focused || frame.active ? 1f : 0f;
        line.visualFade.retarget(fade, now, LyricMotionPolicy.scrollMillis(uiConfig.motionMode), animate);
        line.visualFocus.retargetFocus(
                focus,
                now,
                LyricMotionPolicy.focusMillis(uiConfig.motionMode),
                animate,
                LyricMotionPolicy.appleMotion(uiConfig.motionMode));
        boolean scrubNeutralized = host.isLyricScrubScaleNeutralized();
        float inactiveScale = LockscreenIntegrationPolicy.officialInactiveRowScale(
                uiConfig.scaleEnabled, uiConfig.inactiveScalePercent);
        boolean rowScaleExpanded = !uiConfig.scaleEnabled
                || (!scrubNeutralized && (line.isWaitingDots
                        ? frame.focused
                        : (frame.active || frame.focused)));
        float targetScale = rowScaleExpanded ? 1f : inactiveScale;
        long scaleDuration = scrubNeutralized
                ? LyricScrubMotionController.TRACKING_BLUR_EXIT_MS
                : LyricMotionPolicy.focusMillis(uiConfig.motionMode);
        if (!line.visualScaleInitialized) {
            line.visualScale.reset(targetScale);
            line.visualScaleInitialized = true;
        } else {
            line.visualScale.retargetFocus(
                    targetScale,
                    now,
                    scaleDuration,
                    animate,
                    LyricMotionPolicy.appleMotion(uiConfig.motionMode));
        }
        float appliedScale = line.visualScale.value(now);
        if (host.moduleOwnsOfficialRowScale() && textView != null) {
            OfficialLyricViewportSupport.applyOfficialLyricScalePivot(
                    textView, host.resolveScaleAlignment(textView, uiConfig.alignment));
            if (Math.abs(textView.getScaleX() - appliedScale) > 0.0005f) {
                textView.setScaleX(appliedScale);
            }
            if (Math.abs(textView.getScaleY() - appliedScale) > 0.0005f) {
                textView.setScaleY(appliedScale);
            }
        }
        line.rowVisualScaleInitialized = true;
        line.rowVisualScaleActiveIndex = frame.scaleActiveIndex;
        float spatialFade = viewportMotion.opacity(frame.active,
                uiConfig.inactiveRowFadeEnabled, 1f);
        rowVisualFade = frame.active ? 1f
                : Math.max(0f, Math.min(1f, line.visualFade.value(now) * spatialFade));
        float focusAmount = line.visualFocus.value(now);
        float trackingBlurScale = host.sampleScrubTrackingBlurFactor(now);
        boolean trackingBlurAnimating = host.isScrubTrackingBlurAnimating(now);
        rowVisualBlurRadius = frame.active ? 0f
                : viewportMotion.blurRadius(false, inactiveBlurEnabled,
                uiConfig.blurRadiusTenthsPx / 10f) * (1f - focusAmount)
                * trackingBlurScale;
        View rowRecycler = OfficialLyricViewportSupport.findContainingLyricsRecyclerView(textView);
        if (textView != null
                && !(rowRecycler instanceof LyricsViewportContainer)) {
            RowViewportEffectState state = rowViewportEffectStates.get(textView);
            if (state == null) {
                state = new RowViewportEffectState();
                rowViewportEffectStates.put(textView, state);
            }
            View itemView = OfficialLyricViewportSupport.findLyricsRecyclerItemView(textView);
            int adapterPos = rowRecycler != null
                    ? OfficialLyricViewportSupport.readRecyclerChildPosition(
                            rowRecycler, itemView != null ? itemView : textView)
                    : frame.lineIndex;
            state.valid = true;
            state.active = frame.active;
            state.focusAmount = focusAmount;
            state.lastSpatialFade = spatialFade;
            state.adapterPosition = adapterPos;
            state.modelRef = new WeakReference<>(frame.model);
            state.lineRef = new WeakReference<>(line);
            OfficialLyricViewportSupport.bindViewVisualEffectIdentity(textView, adapterPos, line);
        }
        rowVisualAnimationRunning = line.visualFade.isRunning(now)
                || line.visualFocus.isRunning(now)
                || line.visualScale.isRunning(now)
                || line.highlightExit.isExiting()
                || line.highlightExit.isEntering(now)
                || line.visualSecondary.isRunning(now)
                || line.secondaryLayout.isRunning(now)
                || line.vocalLayout.isRunning(now)
                || line.vocalAppearance.isRunning(now)
                || line.waitingDotsLayout.isRunning(now)
                || line.wrappedWindow.isAnimating(now)
                || line.translationMarquee.isAnimating(now)
                || (line.secondaryLine != null && (line.secondaryLine.wrappedWindow.isAnimating(now)
                        || line.secondaryLine.translationMarquee.isAnimating(now)))
                || trackingBlurAnimating
                || viewportMoving;
        inAppViewportRowAnimating |= rowVisualAnimationRunning;
        return 1f;
    }

    private boolean updateAndCheckScrubPassThrough(
            DrawFrame frame,
            WordLine line,
            long completionPosition,
            boolean scrubActive,
            long now) {
        if (!scrubActive || frame == null || frame.model == null) {
            scrubSweepModel = null;
            scrubSweepLastPosMs = -1L;
            scrubForwardOriginPosMs = -1L;
            scrubForwardOriginUpdatedAtMs = -1L;
            return false;
        }
        if (scrubSweepModel != frame.model) {
            scrubSweepModel = frame.model;
            scrubSweepLastPosMs = frame.position;
            scrubForwardOriginPosMs = frame.position;
            scrubForwardOriginUpdatedAtMs = now;
        } else if (frame.position != scrubSweepLastPosMs) {
            if (scrubSweepLastPosMs >= 0L && frame.position > scrubSweepLastPosMs) {
                if (scrubForwardOriginPosMs < 0L || now - scrubForwardOriginUpdatedAtMs > 300L) {
                    scrubForwardOriginPosMs = scrubSweepLastPosMs;
                }
                scrubForwardOriginUpdatedAtMs = now;
            } else {
                scrubForwardOriginPosMs = frame.position;
                scrubForwardOriginUpdatedAtMs = now;
            }
            scrubSweepLastPosMs = frame.position;
        }
        if (line == null || line.isWaitingDots
                || scrubForwardOriginPosMs < 0L
                || now - scrubForwardOriginUpdatedAtMs > 300L
                || completionPosition <= line.timeMillis
                || frame.position < completionPosition) {
            return false;
        }
        int anchor = frame.activeIndex >= 0 ? frame.activeIndex : frame.scaleActiveIndex;
        if (anchor <= frame.lineIndex || anchor - frame.lineIndex > 3) {
            return false;
        }
        return scrubForwardOriginPosMs < completionPosition;
    }

    private void sampleLyricViewport(TextView textView, DrawFrame frame) {
        viewportMoving = false;
        View recycler = OfficialLyricViewportSupport.findContainingLyricsRecyclerView(textView);
        if (!(recycler instanceof ViewGroup)) {
            LyricViewportMotionPolicy.resolve(Float.NaN, Float.NaN, Float.NaN,
                    0f, 0f, 0f, viewportMotion);
            viewportMoving = false;
            return;
        }
        ViewGroup group = (ViewGroup) recycler;
        long nowMs = lyricAnimationTimeMillis();
        int recyclerWidth = recycler.getWidth();
        int recyclerHeight = recycler.getHeight();
        int curtainBlurHeight = host.resolveCurtainBlurViewportHeightPx(recycler);
        int effectiveViewportHeight = curtainBlurHeight > 0 ? curtainBlurHeight : recyclerHeight;
        int childCount = group.getChildCount();
        int scrollY = recycler.getScrollY();
        int firstChildTop = childCount > 0 && group.getChildAt(0) != null
                ? group.getChildAt(0).getTop()
                : 0;
        int recyclerTranslationY = Math.round(recycler.getTranslationY());
        boolean entrySpringActive = OfficialLyricViewportSupport.isSystemUiEntrySpringActive(recycler);
        boolean parentBlurActive = !(recycler instanceof LyricsViewportContainer)
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && OfficialLyricViewportSupport.isParentRecyclerBlurDeferring(recycler);
        boolean sameRecycler = cachedViewportRecyclerRef != null
                && cachedViewportRecyclerRef.get() == recycler;
        boolean cacheHit = sameRecycler
                && cachedViewportTimeMs == nowMs
                && cachedViewportScaleActiveIndex == frame.scaleActiveIndex
                && cachedViewportWidth == recyclerWidth
                && cachedViewportHeight == effectiveViewportHeight
                && cachedViewportChildCount == childCount
                && cachedViewportMotionMode == uiConfig.motionMode
                && cachedViewportScrollY == scrollY
                && cachedViewportFirstChildTop == firstChildTop
                && cachedViewportTranslationY == recyclerTranslationY
                && cachedViewportAodMode == aodLowFrameRateMode
                && cachedViewportEntrySpringActive == entrySpringActive
                && cachedViewportParentBlurActive == parentBlurActive;
        if (!cacheHit) {
            cachedViewportRecyclerRef = new WeakReference<>(recycler);
            cachedViewportTimeMs = nowMs;
            cachedViewportScaleActiveIndex = frame.scaleActiveIndex;
            cachedViewportWidth = recyclerWidth;
            cachedViewportHeight = effectiveViewportHeight;
            cachedViewportChildCount = childCount;
            cachedViewportMotionMode = uiConfig.motionMode;
            cachedViewportScrollY = scrollY;
            cachedViewportFirstChildTop = firstChildTop;
            cachedViewportTranslationY = recyclerTranslationY;
            cachedViewportAodMode = aodLowFrameRateMode;
            cachedViewportParentBlurActive = parentBlurActive;
            cachedCascadeMoving = OfficialLyricViewportSupport.updateAppleLyricCascade(
                    recycler,
                    group,
                    uiConfig.motionMode,
                    aodLowFrameRateMode,
                    inAppScrubbingNow || host.isLyricScrubbingNow(),
                    nowMs);
            entrySpringActive = OfficialLyricViewportSupport.isSystemUiEntrySpringActive(recycler);
            cachedViewportEntrySpringActive = entrySpringActive;
            boolean transientTransformOrClip =
                    curtainBlurHeight > 0
                    || hasViewportTransformOrClip(recycler, lyricClipBoundsRect);
            boolean localVisibleAvailable = !transientTransformOrClip
                    && recycler.getLocalVisibleRect(lyricViewportRect);
            cachedViewportBoundsValid = LyricViewportMotionPolicy.resolveViewportBounds(
                    effectiveViewportHeight,
                    recycler.getPaddingTop(),
                    recycler.getPaddingBottom(),
                    group.getClipToPadding(),
                    localVisibleAvailable,
                    lyricViewportRect.top,
                    lyricViewportRect.bottom,
                    transientTransformOrClip,
                    lyricViewportBounds);
            cachedViewportTop = lyricViewportBounds.top;
            cachedViewportBottom = lyricViewportBounds.bottom;
            cachedActiveFocusFound = false;
            cachedIsColorOs17Layout = false;
            cachedColorOs17AnchorQ = 0;
            if (cachedViewportBoundsValid) {
                for (int index = 0; index < childCount; index++) {
                    View child = group.getChildAt(index);
                    if (OfficialLyricViewportSupport.readRecyclerChildPosition(recycler, child) == frame.scaleActiveIndex
                            && mapMainLyricBounds(child, recycler, lyricFocusBounds, false, entrySpringActive)) {
                        cachedActiveFocusFound = true;
                        cachedActiveFocusCenter = lyricFocusBounds.centerY();
                        cachedActiveFocusHeight = lyricFocusBounds.height();
                        break;
                    }
                }
                if (!cachedActiveFocusFound) {
                    cachedIsColorOs17Layout =
                            LyricsRecyclerFieldAccessor.isColorOs17Layout(recycler.getClass());
                    if (cachedIsColorOs17Layout) {
                        cachedColorOs17AnchorQ =
                                OfficialLyricViewportSupport.readIntField(recycler, "q", Math.round(cachedViewportTop));
                    }
                }
            }
            Object state = OfficialLyricViewportSupport.invokeNoArgByName(recycler, "getScrollState");
            cachedScrollMoving = (!aodLowFrameRateMode && state instanceof Number
                    && ((Number) state).intValue() != 0);
        }
        if (!mapMainLyricBounds(textView, recycler, lyricRowBounds, false, cachedViewportEntrySpringActive)
                || !mapMainLyricBounds(textView, recycler, lyricVisibleContentBounds, true, cachedViewportEntrySpringActive)) {
            LyricViewportMotionPolicy.resolve(Float.NaN, Float.NaN, Float.NaN,
                    0f, 0f, 0f, viewportMotion);
            viewportMoving = cachedCascadeMoving;
            return;
        }
        if (!cachedViewportBoundsValid) {
            LyricViewportMotionPolicy.resolve(Float.NaN, Float.NaN, Float.NaN,
                    0f, 0f, 0f, viewportMotion);
            viewportMoving = cachedCascadeMoving;
            return;
        }
        float viewportTop = cachedViewportTop;
        float viewportBottom = cachedViewportBottom;
        float focusHeight = cachedActiveFocusFound
                ? cachedActiveFocusHeight
                : lyricRowBounds.height();
        float focusCenter = cachedActiveFocusFound
                ? cachedActiveFocusCenter
                : (cachedIsColorOs17Layout
                        ? cachedColorOs17AnchorQ + recycler.getPaddingTop()
                                + OfficialLyricViewportSupport.lyricMainAnchorCenterInItem(textView)
                        : viewportTop + focusHeight * 0.5f);
        LyricViewportMotionPolicy.resolveAnchored(lyricRowBounds.top, lyricRowBounds.bottom,
                lyricVisibleContentBounds.top, lyricVisibleContentBounds.bottom,
                focusCenter, focusHeight, viewportTop, viewportBottom, viewportMotion);
        viewportMoving = cachedScrollMoving || cachedCascadeMoving;
    }

    void clearRowViewportEffectStates() {
        rowViewportEffectStates.clear();
        cachedViewportHeight = -1;
    }

    void invalidateRowViewportEffectState(TextView textView) {
        if (textView != null) {
            rowViewportEffectStates.remove(textView);
        }
    }

    void syncSingleRowViewportBlur(
            View recycler,
            TextView tv,
            int adapterPosition,
            WordLyricModel model,
            WordLine line,
            boolean active,
            boolean animating) {
        if (tv == null
                || recycler == null
                || recycler instanceof LyricsViewportContainer
                || tv.getWidth() <= 0
                || tv.getHeight() <= 0
                || aodLowFrameRateMode) {
            return;
        }
        ViewportAnchorFrame anchor = anchorFrameScratch;
        if (!prepareViewportAnchorFrame(recycler, !animating, model, anchor)) {
            return;
        }
        float[] blurAndFade = rowEffectsScratch;
        float initialFocus = active ? 1f : 0f;
        if (!computeRowEffectsInViewport(recycler, tv, anchor, active, initialFocus, blurAndFade)) {
            return;
        }
        float nextBlur = blurAndFade[0];
        OfficialLyricViewportSupport.applyFocusedOfficialLyricViewEffects(
                tv,
                nextBlur,
                inactiveBlurEnabled && nextBlur > 0f,
                host.isViewEffectAllowed(tv),
                animating);
        OfficialLyricViewportSupport.bindViewVisualEffectIdentity(tv, adapterPosition, line);
    }

    /**
     * Updates distance blur and spatial opacity synchronously on layout bounds changes (such as
     * {@code LockscreenImmersiveControlsController} expanding/shrinking {@code OplusImmersiveBgContainer})
     * so blur stays frame-locked without full-text re-records on every layout step.
     */
    void syncViewportBlurForBoundsChange(
            View recycler, boolean forceSettled, WordLyricModel expectedModel) {
        if (!(recycler instanceof ViewGroup)
                || recycler instanceof LyricsViewportContainer
                || !recycler.isAttachedToWindow()
                || recycler.getWidth() <= 0
                || recycler.getHeight() <= 0
                || aodLowFrameRateMode) {
            return;
        }
        ViewportAnchorFrame anchor = anchorFrameScratch;
        if (!prepareViewportAnchorFrame(recycler, forceSettled, expectedModel, anchor)) {
            return;
        }
        cachedViewportHeight = -1;
        ViewGroup group = (ViewGroup) recycler;
        int childCount = group.getChildCount();
        float[] blurAndFade = rowEffectsScratch;
        boolean animating = !forceSettled;

        for (int index = 0; index < childCount; index++) {
            View child = group.getChildAt(index);
            TextView tv = OfficialLyricViewportSupport.findFirstTextView(child);
            if (tv == null || tv.getWidth() <= 0 || tv.getHeight() <= 0) {
                continue;
            }
            int childPos = OfficialLyricViewportSupport.readRecyclerChildPosition(recycler, child);
            RowViewportEffectState state = rowViewportEffectStates.get(tv);
            boolean stateMatches = state != null
                    && state.valid
                    && (expectedModel == null || state.modelRef.get() == expectedModel)
                    && (childPos < 0 || state.adapterPosition == childPos);
            boolean rowActive = stateMatches
                    ? state.active
                    : (anchor.activeIdx >= 0 && childPos == anchor.activeIdx);
            float rowFocus = stateMatches
                    ? state.focusAmount
                    : (rowActive ? 1f : 0f);
            boolean prevFadeValid = stateMatches;
            float prevFade = stateMatches ? state.lastSpatialFade : 1f;
            if (!computeRowEffectsInViewport(
                    recycler, tv, anchor, rowActive, rowFocus, blurAndFade)) {
                continue;
            }
            float nextBlur = blurAndFade[0];
            float nextSpatialFade = blurAndFade[1];
            OfficialLyricViewportSupport.applyFocusedOfficialLyricViewEffects(
                    tv,
                    nextBlur,
                    inactiveBlurEnabled && nextBlur > 0f,
                    host.isViewEffectAllowed(tv),
                    animating);
            boolean needInvalidate = OfficialLyricBlurPolicy.shouldInvalidateRowForFadeDelta(
                    prevFadeValid, prevFade, nextSpatialFade, forceSettled);
            if (needInvalidate || forceSettled) {
                if (stateMatches) {
                    state.lastSpatialFade = nextSpatialFade;
                }
                tv.invalidate();
            }
        }
    }

    private boolean prepareViewportAnchorFrame(
            View recycler,
            boolean forceSettled,
            WordLyricModel expectedModel,
            ViewportAnchorFrame out) {
        if (!(recycler instanceof ViewGroup)
                || !recycler.isAttachedToWindow()
                || recycler.getWidth() <= 0
                || recycler.getHeight() <= 0) {
            return false;
        }
        ViewGroup group = (ViewGroup) recycler;
        int childCount = group.getChildCount();
        if (childCount <= 0) {
            return false;
        }
        int curtainBlurHeight = forceSettled ? -1 : host.resolveCurtainBlurViewportHeightPx(recycler);
        int effectiveViewportHeight = curtainBlurHeight > 0 ? curtainBlurHeight : group.getHeight();
        boolean transientTransformOrClip =
                !forceSettled
                || curtainBlurHeight > 0
                || hasViewportTransformOrClip(recycler, lyricClipBoundsRect);
        boolean localVisibleAvailable = !transientTransformOrClip
                && recycler.getLocalVisibleRect(lyricViewportRect);
        if (!LyricViewportMotionPolicy.resolveViewportBounds(
                effectiveViewportHeight,
                recycler.getPaddingTop(),
                recycler.getPaddingBottom(),
                group.getClipToPadding(),
                localVisibleAvailable,
                lyricViewportRect.top,
                lyricViewportRect.bottom,
                transientTransformOrClip,
                lyricViewportBounds)) {
            return false;
        }
        out.viewportTop = lyricViewportBounds.top;
        out.viewportBottom = lyricViewportBounds.bottom;
        out.entrySpringActive = OfficialLyricViewportSupport.isSystemUiEntrySpringActive(recycler);
        out.activeFocusFound = false;
        out.activeFocusCenter = 0f;
        out.activeFocusHeight = 0f;
        out.activeIdx = cachedViewportScaleActiveIndex;
        for (int index = 0; index < childCount; index++) {
            View child = group.getChildAt(index);
            int childPos = OfficialLyricViewportSupport.readRecyclerChildPosition(recycler, child);
            boolean isActiveChild = out.activeIdx >= 0 && childPos == out.activeIdx;
            if (!isActiveChild) {
                TextView tv = OfficialLyricViewportSupport.findFirstTextView(child);
                RowViewportEffectState state = tv == null ? null : rowViewportEffectStates.get(tv);
                if (state != null
                        && state.valid
                        && state.active
                        && (expectedModel == null || state.modelRef.get() == expectedModel)
                        && (childPos < 0 || state.adapterPosition == childPos)) {
                    isActiveChild = true;
                    out.activeIdx = childPos >= 0 ? childPos : out.activeIdx;
                }
            }
            if (isActiveChild
                    && mapMainLyricBounds(child, recycler, lyricFocusBounds, false, out.entrySpringActive)) {
                out.activeFocusFound = true;
                out.activeFocusCenter = lyricFocusBounds.centerY();
                out.activeFocusHeight = lyricFocusBounds.height();
                break;
            }
        }
        out.isC17 = !out.activeFocusFound
                && LyricsRecyclerFieldAccessor.isColorOs17Layout(recycler.getClass());
        out.c17AnchorQ = out.isC17
                ? OfficialLyricViewportSupport.readIntField(recycler, "q", Math.round(out.viewportTop))
                : 0;
        long nowMs = lyricAnimationTimeMillis();
        out.trackingBlurScale = host.sampleScrubTrackingBlurFactor(nowMs);
        out.maxBlurRadius = uiConfig.blurRadiusTenthsPx / 10f;
        return true;
    }

    private boolean computeRowEffectsInViewport(
            View recycler,
            TextView tv,
            ViewportAnchorFrame anchor,
            boolean active,
            float focusAmount,
            float[] outBlurAndFade) {
        if (!mapMainLyricBounds(tv, recycler, lyricRowBounds, false, anchor.entrySpringActive)
                || !mapMainLyricBounds(tv, recycler, lyricVisibleContentBounds, true, anchor.entrySpringActive)) {
            return false;
        }
        float focusHeight = anchor.activeFocusFound ? anchor.activeFocusHeight : lyricRowBounds.height();
        float focusCenter = anchor.activeFocusFound
                ? anchor.activeFocusCenter
                : (anchor.isC17
                        ? anchor.c17AnchorQ + recycler.getPaddingTop()
                                + OfficialLyricViewportSupport.lyricMainAnchorCenterInItem(tv)
                        : anchor.viewportTop + focusHeight * 0.5f);
        LyricViewportMotionPolicy.resolveAnchored(
                lyricRowBounds.top,
                lyricRowBounds.bottom,
                lyricVisibleContentBounds.top,
                lyricVisibleContentBounds.bottom,
                focusCenter,
                focusHeight,
                anchor.viewportTop,
                anchor.viewportBottom,
                viewportMotion);
        outBlurAndFade[0] = active
                ? 0f
                : viewportMotion.blurRadius(false, inactiveBlurEnabled, anchor.maxBlurRadius)
                        * (1f - focusAmount)
                        * anchor.trackingBlurScale;
        outBlurAndFade[1] = viewportMotion.opacity(
                active, uiConfig.inactiveRowFadeEnabled, 1f);
        return true;
    }

    private static boolean hasViewportTransformOrClip(View recycler, Rect clipScratch) {
        View current = recycler;
        for (int depth = 0; current != null && depth < 32; depth++) {
            boolean hasPartialClipBounds = current.getClipBounds(clipScratch)
                    && (clipScratch.left > 0
                    || clipScratch.top > 0
                    || clipScratch.right < current.getWidth()
                    || clipScratch.bottom < current.getHeight());
            Matrix animationMatrix = current.getAnimationMatrix();
            boolean hasAnimationMatrix = animationMatrix != null
                    && !animationMatrix.isIdentity();
            boolean hasRenderEffect = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    && OfficialLyricViewportSupport.isParentRecyclerBlurDeferring(current);
            if (hasRenderEffect
                    || LyricViewportMotionPolicy.hasViewportTransformOrClip(
                    current.getTranslationX(),
                    current.getTranslationY(),
                    current.getScaleX(),
                    current.getScaleY(),
                    current.getRotation(),
                    current.getRotationX(),
                    current.getRotationY(),
                    hasPartialClipBounds,
                    hasAnimationMatrix)) {
                return true;
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent()
                    : null;
        }
        return false;
    }

    private static boolean mapLyricBounds(
            View child,
            View recycler,
            RectF bounds,
            boolean ignoreDirectChildTranslationY) {
        if (child == null) {
            return false;
        }
        bounds.set(0f, 0f, child.getWidth(), child.getHeight());
        return mapLocalLyricBounds(child, recycler, bounds, ignoreDirectChildTranslationY);
    }

    private static boolean mapLocalLyricBounds(
            View child,
            View recycler,
            RectF bounds,
            boolean ignoreDirectChildTranslationY) {
        View current = child;
        for (int depth = 0; current != recycler && depth < 12; depth++) {
            if (!(current.getParent() instanceof View)) return false;
            View parent = (View) current.getParent();
            current.getMatrix().mapRect(bounds);
            bounds.offset(current.getLeft() - parent.getScrollX(),
                    current.getTop() - parent.getScrollY());
            if (ignoreDirectChildTranslationY && parent == recycler) {
                bounds.offset(0f, -current.getTranslationY());
            }
            current = parent;
        }
        return current == recycler;
    }

    private float resolveAppliedOfficialRowBlurRadius(TextView textView, DrawFrame frame) {
        return rowVisualBlurRadius;
    }

    private void drawLyricGroup(
            Canvas canvas,
            TextView textView,
            WordLyricModel model,
            WordLine line,
            long position,
            long glowPosition,
            boolean activeLine,
            boolean sourceSelected,
            boolean lineAlreadySung,
            float availableWidth,
            float availableHeight,
            float focusAmount,
            float aodLineFillAmount,
            float translationAmount,
            String renderableTranslation) {
        LyricGroupDrawContext state = lyricGroupDrawContext;
        if (!prepareLyricGroupDraw(
                textView,
                model,
                line,
                position,
                glowPosition,
                activeLine,
                availableWidth,
                availableHeight,
                focusAmount,
                aodLineFillAmount,
                translationAmount,
                renderableTranslation,
                state)) {
            return;
        }

        state.liftSelected = sourceSelected;
        state.lineAlreadySung = lineAlreadySung;
        boolean mainOverflow = false;
        for (int i = 0; i < drawLines.size(); i++) {
            if (drawLines.get(i).width > state.availableWidth) {
                mainOverflow = true;
                break;
            }
        }
        float revealTranslateY = 0f;
        if (trackRevealStartedAtMs >= 0L) {
            boolean animate = !aodLowFrameRateMode
                    && uiConfig.motionMode != LyricUiConfig.MOTION_OFF
                    && android.animation.ValueAnimator.areAnimatorsEnabled();
            float progress = animate ? Math.min(1f, (lyricAnimationTimeMillis()
                    - trackRevealStartedAtMs) / (float) LyricMotionPolicy.songMillis(uiConfig.motionMode)) : 1f;
            if (progress < 1f) {
                revealTranslateY = OfficialLyricViewportSupport.dp(textView.getContext(), 24f)
                        * (1f - ZhiToolLyricMotion.easeOutCubic(progress));
                host.requestAnimationFrame(textView);
            } else trackRevealStartedAtMs = -1L;
        }
        float viewWidth = textView.getWidth();
        float viewHeight = textView.getHeight();
        int mainSave = canvas.save();
        try {
            if (revealTranslateY != 0f) {
                canvas.translate(0f, revealTranslateY);
            }
            canvas.clipRect(
                    mainOverflow ? textView.getPaddingLeft() : 0f,
                    0f,
                    mainOverflow ? viewWidth - textView.getPaddingRight() : viewWidth,
                    viewHeight);
            drawMainLyricPass(canvas, textView, state);
        } finally {
            canvas.restoreToCount(mainSave);
        }
        int auxSave = canvas.save();
        try {
            if (revealTranslateY != 0f) {
                canvas.translate(0f, revealTranslateY);
            }
            canvas.clipRect(
                    textView.getPaddingLeft(),
                    0f,
                    viewWidth - textView.getPaddingRight(),
                    viewHeight);
            applyFade(1f, state.focusAmount);
            if (state.romanizationHeight > 0f) {
                drawRomanizationPass(canvas, textView, state,
                        romanizationLayout(textView, state.line, state.availableWidth, false),
                        false, state.top + state.mainHeight, 1f);
            }
            drawTranslationPass(canvas, textView, state);
            drawSecondaryPass(canvas, textView, state);
        } finally {
            canvas.restoreToCount(auxSave);
        }
    }

    private boolean prepareLyricGroupDraw(
            TextView textView,
            WordLyricModel model,
            WordLine line,
            long position,
            long glowPosition,
            boolean activeLine,
            float availableWidth,
            float availableHeight,
            float focusAmount,
            float aodLineFillAmount,
            float translationAmount,
            String renderableTranslation,
            LyricGroupDrawContext state) {
        boolean sourceHasTranslation = !TextUtils.isEmpty(renderableTranslation);
        boolean sourceHasSecondary = line.secondaryLine != null
                && !TextUtils.isEmpty(line.secondaryLine.text);
        boolean untranslatedLayout = !sourceHasTranslation && !sourceHasSecondary;
        String text = line.text;
        buildDrawLines(line, text, availableWidth, false, untranslatedLayout);
        if (drawLines.isEmpty()) {
            return false;
        }

        boolean timestampHighlight = WordLyricRenderSupport.shouldUseTimestampHighlight(
                model,
                line);
        boolean drawProgress = activeLine
                && !timestampHighlight
                && shouldDrawWordProgressForVisual(line, aodLineFillAmount);
        float fullLineOverlayAmount = drawProgress
                ? aodLineFillAmount
                : 0f;
        int wordIndex = drawProgress ? line.findWordIndex(position) : -1;
        WordRange activeWord = wordIndex >= 0 && wordIndex < line.words.size()
                ? line.words.get(wordIndex)
                : null;
        int glowWordIndex = drawProgress ? line.findWordIndex(glowPosition) : -1;
        WordRange glowActiveWord =
                glowWordIndex >= 0 && glowWordIndex < line.words.size()
                        ? line.words.get(glowWordIndex)
                        : null;

        long windowPosition = line.highlightExit.isExiting()
                ? line.highlightExit.renderPosition()
                : position;
        WordRange windowActiveWord = activeWord;
        if (line.highlightExit.isExiting() && drawProgress) {
            int exitWordIndex = line.findWordIndex(windowPosition);
            if (exitWordIndex >= 0 && exitWordIndex < line.words.size()) {
                windowActiveWord = line.words.get(exitWordIndex);
            }
        }

        LyricWrappedWindowMotion.Sample lineWindow = resolveMainLineWindow(
                model, line, windowActiveWord, activeLine, availableWidth, windowPosition);
        int visibleMainLineCount = LyricUiLayoutPolicy.visibleMainLineCount(
                drawLines.size(),
                visibleMainDrawLines(line));

        inactivePaint.getFontMetrics(mainFontMetrics);
        Paint.FontMetrics mainMetrics = mainFontMetrics;
        float lineHeight = mainMetrics.descent - mainMetrics.ascent;
        float lineGap = visibleMainLineCount > 1
                ? LyricUiLayoutPolicy.addWrappedLineSpacing(
                        OfficialLyricViewportSupport.dp(textView.getContext(), WRAPPED_LINE_BASE_GAP_DP),
                        OfficialLyricViewportSupport.dp(
                                textView.getContext(),
                                LyricUiLayoutPolicy.wrappedLineSpacingTenthsDp(uiConfig)
                                        / 10f))
                : 0f;
        float translationGap = sourceHasTranslation
                ? OfficialLyricViewportSupport.dp(textView.getContext(), 2f)
                : 0f;
        translationPaint.getFontMetrics(translationFontMetrics);
        Paint.FontMetrics translationMetrics = translationFontMetrics;
        float mainHeight = LyricUiLayoutPolicy.mainTextBlockHeight(
                mainMetrics.top,
                mainMetrics.ascent,
                mainMetrics.descent,
                mainMetrics.bottom,
                visibleMainLineCount,
                lineGap);
        float translationHeight = sourceHasTranslation
                ? LyricUiLayoutPolicy.fontOuterHeight(
                        translationMetrics.top,
                        translationMetrics.bottom)
                : 0f;
        float secondaryAmount = line.secondaryLine == null ? 0f
                : Math.max(0f, Math.min(1f, line.vocalLayout.value(lyricAnimationTimeMillis())));
        float secondaryHeight = secondaryTextBlockHeight(textView, line.secondaryLine, availableWidth);
        int secondaryLineCount = line.secondaryLine == null ? 0
                : LyricUiLayoutPolicy.visibleMainLineCount(
                        secondaryDrawLines.size(), visibleMainDrawLines(line.secondaryLine));
        float secondaryGap = line.secondaryLine == null ? 0f : OfficialLyricViewportSupport.dp(textView.getContext(), 2f);
        float secondaryTranslationAmount = secondaryTranslationAmount(
                line, auxiliaryMotion.translation);
        float secondaryTranslationHeight = secondaryTranslationAmount > 0f
                ? secondaryTranslationHeight() : 0f;
        float secondaryTranslationGap = secondaryGap * secondaryTextRatio();
        boolean secondaryAboveMain = LyricSecondaryLayoutPolicy.isSecondaryAboveMain(line);
        float secondaryRomanizationHeight = romanizationHeight(textView, line.secondaryLine, availableWidth, true);
        float secondaryBlockSpan = (line.secondaryLine == null || TextUtils.isEmpty(line.secondaryLine.text))
                ? 0f
                : (secondaryHeight + secondaryRomanizationHeight
                        + (secondaryTranslationAmount > 0f
                                ? (secondaryTranslationGap + secondaryTranslationHeight) * secondaryTranslationAmount
                                : 0f));
        float baseTop = LyricMainAnchorPolicy.mainTop(mainHeight, line.slotHeightCollapsedValue);
        float mainRomanizationHeight = romanizationHeight(textView, line, availableWidth, false);
        float rawAboveOffset = secondaryAboveMain
                ? (secondaryGap + secondaryBlockSpan) * secondaryAmount
                : 0f;
        float nonSecondaryRequiredHeight = baseTop + mainHeight + mainRomanizationHeight
                + (sourceHasTranslation
                        ? (translationGap + translationHeight) * translationAmount
                        : 0f);
        float effectiveAboveOffset = LyricSecondaryLayoutPolicy.effectiveAboveMainOffset(
                rawAboveOffset, availableHeight, nonSecondaryRequiredHeight);
        float top = LyricSecondaryLayoutPolicy.mainTopWithSecondaryAbove(
                baseTop, secondaryAboveMain, effectiveAboveOffset);

        state.model = model;
        state.line = line;
        state.text = text;
        state.renderableTranslation = renderableTranslation;
        state.activeWord = activeWord;
        state.glowActiveWord = glowActiveWord;
        state.lineWindow = lineWindow;
        state.position = position;
        state.glowPosition = glowPosition;
        state.auxiliaryPosition = LyricAuxiliaryVisualPolicy.renderPosition(line, position);
        float auxiliaryBright = Math.min(rowBrightInkAmount,
                LyricAuxiliaryVisualPolicy.highlightAmount(line, rowBrightActive, focusAmount));
        state.auxiliaryProgress = (1f - frameAodAmount) * auxiliaryBright;
        state.auxiliaryHighlight = (line.aodVisualFocused ? frameAodAmount : 0f)
                + state.auxiliaryProgress;
        state.activeLine = activeLine;
        state.drawProgress = drawProgress;
        state.hasTranslation = translationAmount > 0.001f && sourceHasTranslation;
        state.wordIndex = wordIndex;
        state.glowWordIndex = glowWordIndex;
        state.visibleMainLineCount = visibleMainLineCount;
        state.availableWidth = availableWidth;
        state.focusAmount = focusAmount;
        state.fullLineOverlayAmount = fullLineOverlayAmount;
        state.baseTop = baseTop;
        state.top = top;
        state.secondaryAboveMain = secondaryAboveMain;
        state.mainHeight = mainHeight;
        state.romanizationHeight = mainRomanizationHeight;
        state.secondaryRomanizationHeight = secondaryRomanizationHeight;
        state.y = top - LyricUiLayoutPolicy.outwardFontTop(mainMetrics.top);
        state.lineHeight = lineHeight;
        state.lineGap = lineGap;
        state.translationGap = translationGap;
        state.translationMetricsTop = translationMetrics.top;
        state.translationAmount = translationAmount;
        state.translationHeight = translationHeight;
        state.secondaryAmount = secondaryAmount;
        state.secondaryGap = secondaryGap;
        state.secondaryHeight = secondaryHeight;
        state.secondaryLineCount = secondaryLineCount;
        state.secondaryMetricsTop = secondaryFontMetrics.top;
        state.secondaryLineHeight = secondaryFontMetrics.descent - secondaryFontMetrics.ascent;
        state.secondaryLineGap = secondaryWrappedLineGap(textView.getContext(), secondaryLineCount);
        state.secondaryTranslationAmount = secondaryTranslationAmount;
        state.secondaryTranslationHeight = secondaryTranslationHeight;
        state.secondaryTranslationGap = secondaryTranslationGap;
        state.secondaryTranslationMetricsTop = secondaryTranslationFontMetrics.top;
        return true;
    }

    private void drawMainLyricPass(
            Canvas canvas,
            TextView textView,
            LyricGroupDrawContext state) {
        LyricWrappedWindowMotion.Sample lineWindow = state.lineWindow;
        if (lineWindow != null && lineWindow.animating) {
            if (lineWindow.mode == LyricWrappedWindowMotion.MODE_LEGACY_CROSSFADE) {
                float slide = OfficialLyricViewportSupport.dp(textView.getContext(), LyricWrappedWindowMotion.LEGACY_SLIDE_DP);
                float direction =
                        lineWindow.currentStart >= lineWindow.previousStart ? 1f : -1f;
                drawMainLineWindow(
                        canvas,
                        textView,
                        state.model,
                        state.line,
                        state.text,
                        state.activeWord,
                        state.wordIndex,
                        state.glowActiveWord,
                        state.glowWordIndex,
                        state.y - direction * slide * lineWindow.progress,
                        state.lineHeight,
                        state.lineGap,
                        state.availableWidth,
                        state.position,
                        state.glowPosition,
                        state.activeLine,
                        state.liftSelected,
                        state.lineAlreadySung,
                        state.drawProgress,
                        state.fullLineOverlayAmount,
                        lineWindow.previousStart,
                        lineWindow.visibleCount,
                        state.focusAmount,
                        lineWindow.outgoingAlpha);
                drawMainLineWindow(
                        canvas,
                        textView,
                        state.model,
                        state.line,
                        state.text,
                        state.activeWord,
                        state.wordIndex,
                        state.glowActiveWord,
                        state.glowWordIndex,
                        state.y + direction * slide * (1f - lineWindow.progress),
                        state.lineHeight,
                        state.lineGap,
                        state.availableWidth,
                        state.position,
                        state.glowPosition,
                        state.activeLine,
                        state.liftSelected,
                        state.lineAlreadySung,
                        state.drawProgress,
                        state.fullLineOverlayAmount,
                        lineWindow.currentStart,
                        lineWindow.visibleCount,
                        state.focusAmount,
                        lineWindow.incomingAlpha);
                host.requestAnimationFrame(textView);
                return;
            }
            float viewHeight = textView.getHeight();
            boolean hasAboveContent = state.secondaryAboveMain && state.secondaryAmount > 0.001f;
            boolean hasBelowContent = state.hasTranslation
                    || state.romanizationHeight > 0f
                    || (!state.secondaryAboveMain && state.secondaryAmount > 0.001f);
            float clipTop = hasAboveContent
                    ? state.top
                    : Math.max(0f, state.top - OfficialLyricViewportSupport.dp(textView.getContext(), 4f));
            float clipBottom = hasBelowContent
                    ? Math.min(viewHeight, state.top + state.mainHeight + OfficialLyricViewportSupport.dp(textView.getContext(), 1f))
                    : Math.min(viewHeight, state.top + state.mainHeight + OfficialLyricViewportSupport.dp(textView.getContext(), 4f));
            int windowClipSave = canvas.save();
            try {
                if (clipBottom > clipTop) {
                    canvas.clipRect(0f, clipTop, textView.getWidth(), clipBottom);
                }
                if (lineWindow.mode == LyricWrappedWindowMotion.MODE_CONTINUOUS_SCROLL) {
                    drawMainLineContinuousWindow(
                            canvas,
                            textView,
                            state.model,
                            state.line,
                            state.text,
                            state.activeWord,
                            state.wordIndex,
                            state.glowActiveWord,
                            state.glowWordIndex,
                            state.y,
                            state.lineHeight,
                            state.lineGap,
                            state.availableWidth,
                            state.position,
                            state.glowPosition,
                            state.activeLine,
                            state.liftSelected,
                            state.lineAlreadySung,
                            state.drawProgress,
                            state.fullLineOverlayAmount,
                            lineWindow.continuousOffset,
                            lineWindow.visibleCount,
                            state.focusAmount);
                } else {
                    float rowStep = state.lineHeight + state.lineGap;
                    float slide = LyricWrappedWindowMotion.crossfadeTravelPx(rowStep);
                    float direction =
                            lineWindow.currentStart >= lineWindow.previousStart ? 1f : -1f;
                    drawMainLineWindow(
                            canvas,
                            textView,
                            state.model,
                            state.line,
                            state.text,
                            state.activeWord,
                            state.wordIndex,
                            state.glowActiveWord,
                            state.glowWordIndex,
                            state.y - direction * slide * lineWindow.progress,
                            state.lineHeight,
                            state.lineGap,
                            state.availableWidth,
                            state.position,
                            state.glowPosition,
                            state.activeLine,
                            state.liftSelected,
                            state.lineAlreadySung,
                            state.drawProgress,
                            state.fullLineOverlayAmount,
                            lineWindow.previousStart,
                            lineWindow.visibleCount,
                            state.focusAmount,
                            lineWindow.outgoingAlpha);
                    drawMainLineWindow(
                            canvas,
                            textView,
                            state.model,
                            state.line,
                            state.text,
                            state.activeWord,
                            state.wordIndex,
                            state.glowActiveWord,
                            state.glowWordIndex,
                            state.y + direction * slide * (1f - lineWindow.progress),
                            state.lineHeight,
                            state.lineGap,
                            state.availableWidth,
                            state.position,
                            state.glowPosition,
                            state.activeLine,
                            state.liftSelected,
                            state.lineAlreadySung,
                            state.drawProgress,
                            state.fullLineOverlayAmount,
                            lineWindow.currentStart,
                            lineWindow.visibleCount,
                            state.focusAmount,
                            lineWindow.incomingAlpha);
                }
            } finally {
                canvas.restoreToCount(windowClipSave);
            }
            host.requestAnimationFrame(textView);
            return;
        }

        int windowStart = lineWindow == null ? 0 : lineWindow.currentStart;
        drawMainLineWindow(
                canvas,
                textView,
                state.model,
                state.line,
                state.text,
                state.activeWord,
                state.wordIndex,
                state.glowActiveWord,
                state.glowWordIndex,
                state.y,
                state.lineHeight,
                state.lineGap,
                state.availableWidth,
                state.position,
                state.glowPosition,
                state.activeLine,
                state.liftSelected,
                state.lineAlreadySung,
                state.drawProgress,
                state.fullLineOverlayAmount,
                windowStart,
                state.visibleMainLineCount,
                state.focusAmount,
                1f);
    }

    private void drawTranslationPass(
            Canvas canvas,
            TextView textView,
            LyricGroupDrawContext state) {
        if (!state.hasTranslation) {
            return;
        }
        boolean allTranslations = uiConfig.translationDisplayMode == LyricUiConfig.TRANSLATION_ALL_LINES;
        float secondary = allTranslations ? 1f
                : state.line.visualSecondary.value(lyricAnimationTimeMillis());
        if (secondary <= 0.001f) return;
        float translationBaseline = state.top + state.mainHeight
                + auxiliaryMotion.translationOffset(state.romanizationHeight) + state.translationGap
                - LyricUiLayoutPolicy.outwardFontTop(state.translationMetricsTop)
                + auxiliarySlide(textView, state.translationAmount);
        int baseColor = auxiliaryBaseColor(state);
        float baseAlpha = state.translationAmount * drawBaseFade * secondary;
        float progressAlphaMultiplier = auxiliaryProgressAmount(state);
        int secondarySave = canvas.save();
        float secondaryScale = allTranslations || uiConfig.motionMode == LyricUiConfig.MOTION_REDUCED
                ? 1f : 0.5f + 0.5f * secondary;
        boolean rtl = textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float contentLeft = textView.getPaddingLeft();
        float contentRight = textView.getWidth() - textView.getPaddingRight();
        float pivotX = drawingAlignment == LyricUiConfig.ALIGN_CENTER
                ? (contentLeft + contentRight) * 0.5f
                : drawingAlignment == LyricUiConfig.ALIGN_END
                ? (rtl ? contentLeft : contentRight)
                : (rtl ? contentRight : contentLeft);
        canvas.scale(secondaryScale, secondaryScale, pivotX,
                translationBaseline + state.translationMetricsTop);
        drawTranslatedText(canvas, textView, state, false, translationBaseline, baseColor,
                baseAlpha, progressAlphaMultiplier);
        canvas.restoreToCount(secondarySave);
    }

    private void drawSecondaryPass(Canvas canvas, TextView textView, LyricGroupDrawContext state) {
        WordLine secondary = state.line.secondaryLine;
        if (secondary == null || TextUtils.isEmpty(secondary.text) || state.secondaryAmount <= 0.001f) return;
        float rawAppearance = state.line.vocalAppearance.value(lyricAnimationTimeMillis());
        if (rawAppearance <= 0.001f) return;
        float appearance = Math.max(0f, Math.min(1f, rawAppearance));
        float baseline = state.secondaryAboveMain
                ? state.baseTop - LyricUiLayoutPolicy.outwardFontTop(state.secondaryMetricsTop)
                : state.top + state.mainHeight + state.romanizationHeight
                        + (state.translationGap + state.translationHeight) * state.translationAmount
                        + state.secondaryGap - LyricUiLayoutPolicy.outwardFontTop(state.secondaryMetricsTop);
        float mainTranslationSize = translationPaint.getTextSize();
        setTranslationTextSize(inactivePaint.getTextSize() * secondaryTextRatio());
        int save = canvas.save();
        try {
            if (state.secondaryAboveMain && state.secondaryAmount < 0.999f) {
                canvas.clipRect(
                        0f,
                        Math.min(0f, state.baseTop),
                        textView.getWidth(),
                        Math.max(0f, state.top));
            }
            boolean appleSecondaryMotion = LyricMotionPolicy.appleSecondaryMotion(uiConfig.secondaryMotionMode);
            float scale = LyricSecondaryLayoutPolicy.secondaryScale(
                    appleSecondaryMotion,
                    uiConfig.motionMode == LyricUiConfig.MOTION_REDUCED,
                    appearance);
            canvas.scale(scale, scale, LyricUiLayoutPolicy.horizontalScalePivot(drawingAlignment,
                    textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL,
                    textView.getPaddingLeft(), state.availableWidth), baseline + state.secondaryMetricsTop);
            drawSecondaryTextBlock(canvas, textView, state, secondary, baseline, appearance);
            if (state.secondaryRomanizationHeight > 0f) {
                romanizationGeometryPaint.set(translationPaint);
                romanizationGeometryPaint.setTextSize(mainTranslationSize * secondaryTextRatio());
                LyricRomanizationLayout.Entry phonetic = romanizationLayouts.resolve(secondary,
                        true, romanizationGeometryPaint, state.availableWidth, drawingAlignment,
                        textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
                drawRomanizationPass(canvas, textView, state, phonetic, true,
                        baseline + LyricUiLayoutPolicy.outwardFontTop(state.secondaryMetricsTop)
                                + state.secondaryHeight, appearance);
            }
            // The vocal's translation is independent of its word-progress switch.
            if (state.secondaryTranslationAmount > 0.001f) {
                float translatedAppearance = uiConfig.translationDisplayMode == LyricUiConfig.TRANSLATION_ALL_LINES
                        ? 1f : state.line.visualSecondary.value(lyricAnimationTimeMillis());
                float alpha = drawBaseFade * appearance * state.secondaryTranslationAmount * translatedAppearance;
                int baseColor = auxiliaryBaseColor(state);
                float progressAlphaMultiplier = auxiliaryProgressAmount(state);
                float originalTextSize = translationPaint.getTextSize();
                setTranslationTextSize(originalTextSize * uiConfig.translationFontRatioPercent / 100f);
                try {
                    float translatedBaseline = baseline
                            + LyricUiLayoutPolicy.outwardFontTop(state.secondaryMetricsTop)
                            + state.secondaryHeight
                            + auxiliaryMotion.translationOffset(state.secondaryRomanizationHeight)
                            + state.secondaryTranslationGap
                            - LyricUiLayoutPolicy.outwardFontTop(state.secondaryTranslationMetricsTop)
                            + auxiliarySlide(textView, state.secondaryTranslationAmount);
                    drawTranslatedText(canvas, textView, state, true, translatedBaseline, baseColor,
                            alpha, progressAlphaMultiplier);
                } finally {
                    setTranslationTextSize(originalTextSize);
                }
            }
        } finally {
            setTranslationTextSize(mainTranslationSize);
            canvas.restoreToCount(save);
        }
    }

    private void drawSecondaryTextBlock(Canvas canvas, TextView textView,
            LyricGroupDrawContext state, WordLine secondary, float baseline, float appearance) {
        int count = state.secondaryLineCount;
        if (count <= 0) return;
        int clipSave = canvas.save();
        try {
            float top = baseline + LyricUiLayoutPolicy.outwardFontTop(state.secondaryMetricsTop);
            canvas.clipRect(textView.getPaddingLeft(), top,
                    textView.getWidth() - textView.getPaddingRight(), top + state.secondaryHeight);

                int target = LyricSecondaryWindowPolicy.targetStart(secondary, secondaryDrawLines,
                        secondaryTextWidth, state.auxiliaryPosition, visibleMainDrawLines(secondary));
                LyricWrappedWindowMotion.Sample window = resolveLineWindow(secondary, secondaryDrawLines,
                        secondaryLineWindow, state.activeLine, state.availableWidth, target);
                if (window.animating) {
                    if (window.mode == LyricWrappedWindowMotion.MODE_CONTINUOUS_SCROLL) {
                        drawSecondaryTextContinuousRows(canvas, textView, state, secondary, baseline,
                                window.continuousOffset, window.visibleCount, appearance);
                    } else {
                        float slide = window.mode == LyricWrappedWindowMotion.MODE_LEGACY_CROSSFADE
                                ? OfficialLyricViewportSupport.dp(textView.getContext(), LyricWrappedWindowMotion.LEGACY_SLIDE_DP)
                                : LyricWrappedWindowMotion.crossfadeTravelPx(
                                        state.secondaryLineHeight + state.secondaryLineGap);
                        float direction = window.currentStart >= window.previousStart ? 1f : -1f;
                        drawSecondaryTextRows(canvas, textView, state, secondary,
                                baseline - direction * slide * window.progress,
                                window.previousStart, window.visibleCount,
                                appearance * window.outgoingAlpha);
                        drawSecondaryTextRows(canvas, textView, state, secondary,
                                baseline + direction * slide * (1f - window.progress),
                                window.currentStart, window.visibleCount,
                                appearance * window.incomingAlpha);
                    }
                    host.requestAnimationFrame(textView);
                } else {
                    drawSecondaryTextRows(canvas, textView, state, secondary, baseline,
                            window.currentStart, count, appearance);
                }

            if (playbackAdvancing && state.activeLine && !aodLowFrameRateMode
                    && state.position < secondary.endTimeMillis
                    && (secondaryDrawLines.size() > count || uiConfig.secondaryProgressEnabled)) {
                host.requestAnimationFrame(textView);
            }
        } finally {
            canvas.restoreToCount(clipSave);
        }
    }

    private void drawSecondaryTextContinuousRows(Canvas canvas, TextView textView,
            LyricGroupDrawContext state, WordLine secondary, float baseline,
            float continuousOffset, int visibleCount, float appearance) {
        if (appearance <= 0.001f || visibleCount <= 0 || secondaryDrawLines.isEmpty()) return;
        float rowStep = state.secondaryLineHeight + state.secondaryLineGap;
        int firstRow = Math.max(0, (int) Math.floor(continuousOffset) - 1);
        int lastRow = Math.min(secondaryDrawLines.size() - 1,
                (int) Math.ceil(continuousOffset) + visibleCount);
        for (int i = firstRow; i <= lastRow; i++) {
            float rowOffset = i - continuousOffset;
            float rowAlpha = LyricWrappedWindowMotion.continuousRowAlpha(rowOffset, visibleCount);
            if (rowAlpha <= 0.004f) continue;
            float alpha = drawBaseFade * appearance * rowAlpha;
            translationPaint.setColor(scaleAlpha(auxiliaryBaseColor(state), alpha));
            translationActivePaint.setColor(scaleAlpha(palette.activeTranslationProgress,
                    alpha * auxiliaryProgressAmount(state)));
            translationFeatherPaint.setColor(translationActivePaint.getColor());
            LyricDrawLine row = secondaryDrawLines.get(i);
            float x = resolveTextX(textView, secondary.text, row.start, row.end,
                    translationPaint, row.width, state.availableWidth);
            float rowBaseline = baseline + rowOffset * rowStep;
            canvas.drawText(secondary.text, row.start, row.end, x, rowBaseline, translationPaint);
            if (state.activeLine && !aodLowFrameRateMode && uiConfig.secondaryProgressEnabled) {
                float reveal = LyricSecondaryWindowPolicy.rowRevealWidth(secondary,
                        secondaryDrawLines, i, secondaryTextWidth, state.auxiliaryPosition);
                drawRevealedText(canvas, secondary.text, row.start, row.end, x, rowBaseline,
                        row.width, reveal, translationActivePaint, translationFeatherPaint);
            }
        }
    }

    private void drawSecondaryTextRows(Canvas canvas, TextView textView,
            LyricGroupDrawContext state, WordLine secondary, float baseline,
            int startRow, int count, float appearance) {
        if (appearance <= 0.001f) return;
        float alpha = drawBaseFade * appearance;
        translationPaint.setColor(scaleAlpha(auxiliaryBaseColor(state), alpha));
        translationActivePaint.setColor(scaleAlpha(palette.activeTranslationProgress,
                alpha * auxiliaryProgressAmount(state)));
        translationFeatherPaint.setColor(translationActivePaint.getColor());
        int end = Math.min(secondaryDrawLines.size(), startRow + count);
        for (int i = startRow; i < end; i++) {
            LyricDrawLine row = secondaryDrawLines.get(i);
            float x = resolveTextX(textView, secondary.text, row.start, row.end,
                    translationPaint, row.width, state.availableWidth);
            canvas.drawText(secondary.text, row.start, row.end, x, baseline, translationPaint);
            if (state.activeLine && !aodLowFrameRateMode && uiConfig.secondaryProgressEnabled) {
                float reveal = LyricSecondaryWindowPolicy.rowRevealWidth(secondary,
                        secondaryDrawLines, i, secondaryTextWidth, state.auxiliaryPosition);
                drawRevealedText(canvas, secondary.text, row.start, row.end, x, baseline,
                        row.width, reveal, translationActivePaint, translationFeatherPaint);
            }
            baseline += state.secondaryLineHeight + state.secondaryLineGap;
        }
    }



    private int auxiliaryBaseColor(LyricGroupDrawContext state) {
        return LyricAuxiliaryVisualPolicy.baseColor(
                palette.inactiveTranslation, palette.activeTranslation, state.auxiliaryHighlight);
    }

    private float auxiliaryProgressAmount(LyricGroupDrawContext state) {
        return state.auxiliaryProgress;
    }


    private void drawTranslationLine(
            Canvas canvas,
            TextView textView,
            WordLyricModel model,
            WordLine line,
            String text,
            float x,
            float y,
            long position,
            boolean activeLine) {
        canvas.drawText(text, x, y, translationPaint);
        if (!activeLine
                || !shouldDrawTranslationProgress(line)
                || line == null
                || TextUtils.isEmpty(text)) {
            return;
        }
        float width = translationPaint.measureText(text);
        if (width <= 0f) {
            return;
        }
        float progress = resolveTranslationRevealProgress(model, line, position);
        float revealWidth = width * progress;
        if (revealWidth <= 0f) {
            if (progress < 1f && playbackAdvancing && !aodLowFrameRateMode) {
                host.requestAnimationFrame(textView);
            }
            return;
        }
        drawProgressGlow(
                canvas,
                line,
                text,
                0,
                text.length(),
                x,
                y,
                width,
                revealWidth,
                translationActivePaint);
        drawRevealedText(
                canvas,
                text,
                0,
                text.length(),
                x,
                y,
                width,
                revealWidth,
                translationActivePaint,
                translationFeatherPaint);
        if (progress < 1f && playbackAdvancing && !aodLowFrameRateMode) {
            host.requestAnimationFrame(textView);
        }
    }

    private boolean shouldDrawTranslationProgress(WordLine line) {
        return !aodLowFrameRateMode
                && translationProgressEnabled
                && line != null;
    }

    private float resolveTranslationRevealProgress(
            WordLyricModel model,
            WordLine line,
            long position) {
        if (line == null) {
            return 0f;
        }
        if (line.translationLine != null && line.translationLine != line) {
            return resolveTranslationRevealProgress(null, line.translationLine, position);
        }
        if (line.timingMode == LyricTimingMode.LINE_TIMED && lineTimedProgressEnabled) {
            return resolveLineElapsedProgress(model, line, position);
        }
        if (line.words == null || line.words.isEmpty() || TextUtils.isEmpty(line.text)) {
            return resolveLineElapsedProgress(model, line, position);
        }
        if (WordLyricRenderSupport.shouldHoldWordTimedReveal(line, position)) {
            return 0f;
        }
        int wordIndex = line.findWordIndex(position);
        if (wordIndex < 0 || wordIndex >= line.words.size()) {
            return resolveLineElapsedProgress(model, line, position);
        }
        if (wordIndex == line.words.size() - 1
                && position >= WordLyricRenderSupport.wordRevealEndMillis(model, line, wordIndex)) {
            return 1f;
        }
        WordRange activeWord = line.words.get(wordIndex);
        int activeStart = Math.max(0, Math.min(activeWord.start, line.text.length()));
        int activeEnd = Math.max(activeStart, Math.min(activeWord.end, line.text.length()));
        float fullWidth = inactivePaint.measureText(line.text);
        if (fullWidth <= 0f || activeStart >= activeEnd) {
            return resolveLineElapsedProgress(model, line, position);
        }
        float revealWidth = inactivePaint.measureText(line.text, 0, activeStart)
                + inactivePaint.measureText(line.text, activeStart, activeEnd)
                * WordLyricRenderSupport.wordRevealProgress(model, line, wordIndex, position);
        return Math.max(0f, Math.min(1f, revealWidth / fullWidth));
    }

    private float resolveLineElapsedProgress(
            WordLyricModel model,
            WordLine line,
            long position) {
        if (line == null) {
            return 0f;
        }
        long displayEndMillis = resolveLineDisplayEndMillis(model, line);
        long duration = Math.max(1L, displayEndMillis - line.timeMillis);
        return Math.max(
                0f,
                Math.min(1f, (position - line.timeMillis) / (float) duration));
    }

    private long resolveLineDisplayEndMillis(WordLyricModel model, WordLine line) {
        long displayEndMillis = line.endTimeMillis;
        if (model != null) {
            int lineIndex = model.indexOfLine(line);
            WordLine nextLine = lineIndex >= 0 ? model.lineAt(lineIndex + 1) : null;
            if (nextLine != null && nextLine.timeMillis > line.timeMillis
                    && !model.hasVerifiedOverlapAfter(line)) {
                displayEndMillis = nextLine.timeMillis;
            } else if (lineIndex >= 0
                    && line.timingMode == LyricTimingMode.LINE_TIMED
                    && displayEndMillis - line.timeMillis <= 1_000L) {
                WordLine previousLine = model.lineAt(lineIndex - 1);
                long previousLineIntervalMillis = previousLine == null
                        ? -1L
                        : line.timeMillis - previousLine.timeMillis;
                displayEndMillis = line.timeMillis
                        + LockscreenIntegrationPolicy.estimateFinalLineTimedDurationMillis(
                        previousLineIntervalMillis,
                        line.text);
            }
        }
        return Math.max(line.timeMillis + 1L, displayEndMillis);
    }

    private void drawTranslatedText(Canvas canvas, TextView view, LyricGroupDrawContext state,
            boolean secondary, float baseline, int baseColor, float alpha, float progressAlpha) {
        WordLine line = secondary ? state.line.secondaryLine : state.line;
        String text = secondary ? LyricAuxiliaryTextPolicy.translation(line) : state.renderableTranslation;
        boolean blur = auxiliaryMotion.translationBlur > 0f;
        Canvas layer = canvas;
        if (blur) {
            float top = baseline + (secondary ? state.secondaryTranslationMetricsTop : state.translationMetricsTop);
            layer = auxiliaryBlur.begin(canvas, view, secondary
                    ? LyricAuxiliaryBlur.SECONDARY_TRANSLATION : LyricAuxiliaryBlur.TRANSLATION,
                    auxiliaryMotion.translationBlur, top,
                    top + (secondary ? state.secondaryTranslationHeight : state.translationHeight));
        }
        BlurMaskFilter mask = blur ? auxiliaryBlur.softwareMask() : null;
        try {
            if (mask != null) setTranslationMask(mask);
            drawMarqueeTranslationLine(layer, view, secondary ? null : state.model, line, text,
                    baseline, state.auxiliaryPosition, state.activeLine, state.availableWidth,
                    baseColor, alpha, progressAlpha);
        } finally {
            if (mask != null) setTranslationMask(null);
            if (blur && !auxiliaryBlur.end(canvas)) {
                drawMarqueeTranslationLine(canvas, view, secondary ? null : state.model, line, text,
                        baseline, state.auxiliaryPosition, state.activeLine, state.availableWidth,
                        baseColor, alpha, progressAlpha);
            }
        }
    }

    private void setTranslationMask(BlurMaskFilter mask) {
        translationPaint.setMaskFilter(mask);
        translationActivePaint.setMaskFilter(mask);
        translationFeatherPaint.setMaskFilter(mask);
    }

    private void drawMarqueeTranslationLine(
            Canvas canvas,
            TextView textView,
            WordLyricModel model,
            WordLine line,
            String renderableTranslation,
            float baseline,
            long position,
            boolean activeLine,
            float availableWidth,
            int baseColor,
            float baseAlpha,
            float activeProgressAlphaMultiplier) {
        float translationWidth = translationPaint.measureText(renderableTranslation);
        float startX = resolveTextX(
                textView,
                renderableTranslation,
                0,
                renderableTranslation.length(),
                translationPaint,
                translationWidth,
                availableWidth);
        float overflow = translationWidth - availableWidth;
        boolean animateAllowed = !aodLowFrameRateMode
                && uiConfig.translationMarqueeEnabled
                && LyricMotionPolicy.animate(uiConfig.motionMode, false,
                        android.animation.ValueAnimator.areAnimatorsEnabled())
                && line != null
                && !TextUtils.isEmpty(renderableTranslation);
        float activeEasedProgress = 0f;
        if (animateAllowed && activeLine && overflow > 0.5f) {
            float lineProgress = resolveLineElapsedProgress(model, line, position);
            float scrollProgress = Math.max(
                    0f,
                    Math.min(
                            1f,
                            (lineProgress - TRANSLATION_SCROLL_START_PROGRESS)
                                    / (TRANSLATION_SCROLL_END_PROGRESS
                                    - TRANSLATION_SCROLL_START_PROGRESS)));
            activeEasedProgress = smoothStep(scrollProgress);
            if (scrollProgress < 1f) {
                host.requestAnimationFrame(textView);
            }
        }
        LyricTranslationMarqueeMotion.Sample sample;
        long now = lyricAnimationTimeMillis();
        if (line != null && uiConfig.translationMarqueeReturnEnabled) {
            boolean appleMotion = LyricMotionPolicy.appleMotion(uiConfig.motionMode);
            boolean reducedMotion = uiConfig.motionMode == LyricUiConfig.MOTION_REDUCED;
            boolean immediateSnap = inAppScrubbingNow || host.isLyricScrubbingNow();
            sample = line.translationMarquee.sample(
                    activeEasedProgress,
                    overflow,
                    availableWidth,
                    activeLine,
                    animateAllowed,
                    appleMotion,
                    reducedMotion,
                    immediateSnap,
                    now,
                    translationMarqueeSample);
        } else if (line != null) {
            sample = line.translationMarquee.sampleLegacy(
                    activeEasedProgress,
                    overflow,
                    activeLine,
                    animateAllowed,
                    now,
                    translationMarqueeSample);
        } else {
            sample = translationMarqueeSample;
            sample.mode = LyricTranslationMarqueeMotion.MODE_STATIC;
            sample.scrollProgress = 0f;
            sample.animating = false;
        }

        float direction = textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 1f : -1f;
        float wakeScale = 1f - frameAodAmount;
        if (sample.animating
                && sample.mode == LyricTranslationMarqueeMotion.MODE_CROSSFADE_GLIDE
                && overflow > 0.5f) {
            float travel = LyricTranslationMarqueeMotion.crossfadeTravelPx(overflow, availableWidth)
                    * wakeScale;
            if (sample.outgoingAlpha > 0.004f) {
                float outAlpha = baseAlpha * sample.outgoingAlpha;
                translationPaint.setColor(scaleAlpha(baseColor, outAlpha));
                translationActivePaint.setColor(scaleAlpha(
                        palette.activeTranslationProgress,
                        outAlpha * activeProgressAlphaMultiplier));
                translationFeatherPaint.setColor(translationActivePaint.getColor());
                float outX = startX + direction
                        * (overflow * sample.fromProgress * wakeScale - travel * sample.progress);
                drawTranslationLine(
                        canvas, textView, model, line, renderableTranslation,
                        outX, baseline, position, activeLine);
            }
            if (sample.incomingAlpha > 0.004f) {
                float inAlpha = baseAlpha * sample.incomingAlpha;
                translationPaint.setColor(scaleAlpha(baseColor, inAlpha));
                translationActivePaint.setColor(scaleAlpha(
                        palette.activeTranslationProgress,
                        inAlpha * activeProgressAlphaMultiplier));
                translationFeatherPaint.setColor(translationActivePaint.getColor());
                float inX = startX + direction * travel * (1f - sample.progress);
                drawTranslationLine(
                        canvas, textView, model, line, renderableTranslation,
                        inX, baseline, position, activeLine);
            }
            host.requestAnimationFrame(textView);
            return;
        }

        translationPaint.setColor(scaleAlpha(baseColor, baseAlpha));
        translationActivePaint.setColor(scaleAlpha(
                palette.activeTranslationProgress,
                baseAlpha * activeProgressAlphaMultiplier));
        translationFeatherPaint.setColor(translationActivePaint.getColor());
        float translationX = overflow > 0.5f
                ? startX + direction * overflow * sample.scrollProgress * wakeScale
                : startX;
        drawTranslationLine(
                canvas, textView, model, line, renderableTranslation,
                translationX, baseline, position, activeLine);
        if (sample.animating) {
            host.requestAnimationFrame(textView);
        }
    }

    int peekSlotHeight(TextView textView, WordLine line) {
        return measureSlotHeight(
                textView,
                line,
                resolveRenderableTranslation(line),
                false,
                false,
                false,
                false,
                0f);
    }

    int resolveSlotHeight(
            TextView textView,
            WordLine line,
            String renderableTranslation,
            boolean forceOfficialSlotHeight) {
        return resolveSlotHeight(textView, line, renderableTranslation, forceOfficialSlotHeight, 0f);
    }

    int resolveSlotHeight(
            TextView textView,
            WordLine line,
            String renderableTranslation,
            boolean forceOfficialSlotHeight,
            float fallbackWidthPx) {
        return measureSlotHeight(
                textView,
                line,
                renderableTranslation,
                forceOfficialSlotHeight,
                true,
                true,
                false,
                fallbackWidthPx);
    }

    private int measureSlotHeight(
            TextView textView,
            WordLine line,
            String renderableTranslation,
            boolean forceOfficialSlotHeight,
            boolean commitGeometry,
            boolean commitLineCache,
            boolean useTargetSecondary,
            float fallbackWidthPx) {
        if (textView == null || line == null) {
            return 0;
        }
        Context context = textView.getContext();
        int fallbackHeight = OfficialLyricViewportSupport.dp(context, WordLyricRenderConstants.LYRIC_SLOT_HEIGHT_DP);
        float availableWidth = resolveAvailableWidth(textView, fallbackWidthPx);
        if (line.isWaitingDots) {
            configureGeometryPaints(textView, true);
            int expandedHeight = estimateExpandedWaitingDotsHeight(textView);
            int dotsHeight = Math.max(0, Math.round(expandedHeight * waitingDotsLayoutAmount(line)));
            if (commitGeometry && textView.getWidth() > 0) {
                rememberMainGeometry(textView, line, dotsHeight, dotsHeight, dotsHeight, 0f);
            }
            if (commitLineCache) {
                int widthKey = availableWidth > 1f ? Math.max(1, Math.round(availableWidth)) : -1;
                int baseTextSizeKey = Math.max(1, Math.round(inactivePaint.getTextSize() * 10f));
                int typographyKey = 31 * uiConfig.fontWeight
                        + (uiConfig.glowEnabled ? uiConfig.glowRadiusPercent : 0);
                line.slotHeightWidthKey = widthKey;
                line.slotHeightBaseTextSizeKey = baseTextSizeKey;
                line.slotHeightTypographyKey = typographyKey;
                line.slotHeightTranslationHash = 0;
                line.slotHeightTranslationLength = 0;
                line.slotHeightTranslationAmountKey = 0;
                line.slotHeightScrollScaleEnabled = scrollScaleEnabled;
                line.slotHeightForceOfficial = forceOfficialSlotHeight;
                line.slotHeightCollapsedValue = 0;
                line.slotHeightExpandedValue = expandedHeight;
                line.slotHeightValue = dotsHeight;
            }
            return dotsHeight;
        }
        if (availableWidth <= 1f || TextUtils.isEmpty(line.text)) {
            return fallbackHeight;
        }

        boolean sourceHasTranslation = !TextUtils.isEmpty(renderableTranslation);
        boolean sourceHasSecondary = line.secondaryLine != null
                && !TextUtils.isEmpty(line.secondaryLine.text);
        boolean untranslatedLayout = !sourceHasTranslation && !sourceHasSecondary;
        configureGeometryPaints(textView, untranslatedLayout);
        int widthKey = Math.max(1, Math.round(availableWidth));
        int baseTextSizeKey = Math.max(1, Math.round(inactivePaint.getTextSize() * 10f));
        // The enclosing module advances one shared layout amount before each frame,
        // then updates every bound row together. This avoids holder draw order making
        // neighboring rows use different heights during the same translation frame.
        float focusAmountForRow = useTargetSecondary
                ? Math.max(0f, Math.min(1f, line.secondaryLayout.target()))
                : focusLayoutAmount(line);
        float translationAmount = sourceHasTranslation
                ? LyricSecondaryLayoutPolicy.translationAmount(
                        uiConfig.translationDisplayMode == LyricUiConfig.TRANSLATION_ALL_LINES,
                        auxiliaryMotion.translation,
                        focusAmountForRow)
                : 0f;
        float secondaryAmount = sourceHasSecondary
                ? Math.max(0f, Math.min(1f,
                        useTargetSecondary
                                ? line.vocalLayout.target()
                                : line.vocalLayout.value(lyricAnimationTimeMillis())))
                : 0f;
        float secondaryTranslationAmount = (line.secondaryLine == null
                || LyricAuxiliaryTextPolicy.translation(line.secondaryLine).isEmpty())
                ? 0f
                : LyricSecondaryLayoutPolicy.translationAmount(
                        uiConfig.translationDisplayMode == LyricUiConfig.TRANSLATION_ALL_LINES,
                        auxiliaryMotion.translation,
                        focusAmountForRow);
        int translationAmountKey = Math.round(translationAmount * 1000f);
        int translationHash = sourceHasTranslation ? renderableTranslation.hashCode() : 0;
        int typographyKey = 31 * Math.round(translationPaint.getTextSize() * 10f)
                + uiConfig.fontWeight;
        typographyKey = 31 * typographyKey
                + (uiConfig.glowEnabled ? uiConfig.glowRadiusPercent : 0);
        typographyKey = 31 * typographyKey + uiConfig.wrappedLineSpacingTenthsDp;
        typographyKey = 31 * typographyKey + uiConfig.secondaryFontRatioPercent;
        buildDrawLines(line, line.text, availableWidth, false, untranslatedLayout);
        if (drawLines.isEmpty()) {
            return fallbackHeight;
        }

        int fullMainLineCount = drawLines.size();
        int visibleMainLineCount = LyricUiLayoutPolicy.visibleMainLineCount(
                fullMainLineCount,
                visibleMainDrawLines(line));

        inactivePaint.getFontMetrics(mainFontMetrics);
        Paint.FontMetrics mainMetrics = mainFontMetrics;
        float lineHeight = mainMetrics.descent - mainMetrics.ascent;
        float lineGap = visibleMainLineCount > 1
                ? LyricUiLayoutPolicy.addWrappedLineSpacing(
                        OfficialLyricViewportSupport.dp(context, WRAPPED_LINE_BASE_GAP_DP),
                        OfficialLyricViewportSupport.dp(
                                context,
                                LyricUiLayoutPolicy.wrappedLineSpacingTenthsDp(uiConfig)
                                        / 10f))
                : 0f;
        float mainHeight = LyricUiLayoutPolicy.mainTextBlockHeight(
                mainMetrics.top,
                mainMetrics.ascent,
                mainMetrics.descent,
                mainMetrics.bottom,
                visibleMainLineCount,
                lineGap);

        float secondaryContribution = 0f;
        if (sourceHasTranslation || sourceHasSecondary) {
            translationPaint.getFontMetrics(translationFontMetrics);
            Paint.FontMetrics translationMetrics = translationFontMetrics;
            float translationHeight = LyricUiLayoutPolicy.fontOuterHeight(
                    translationMetrics.top,
                    translationMetrics.bottom);
            secondaryContribution = OfficialLyricViewportSupport.dp(context, 2f) + translationHeight;
        }
        float vocalContribution = sourceHasSecondary
                ? secondaryVocalBaseContribution(textView, line.secondaryLine, availableWidth)
                : 0f;
        float phoneticContribution = romanizationHeight(textView,line,availableWidth,false);
        float expandedGroupHeight = mainHeight + phoneticContribution
                + (sourceHasTranslation ? secondaryContribution : 0f) + vocalContribution;
        float secondaryTranslationContribution =
                secondaryVocalTranslationContribution(context, secondaryTranslationAmount);
        expandedGroupHeight += secondaryTranslationContribution;

        // Variable-height rows are safe as long as a row's height is content/config
        // driven and does not change when focus, progress, AOD, blur, or scale animates.
        // Keep the same padding for scale presets so bold glyphs and glow are not
        // clipped at the TextView/item boundary.
        int minHeight = scrollScaleEnabled && forceOfficialSlotHeight ? fallbackHeight
                : OfficialLyricViewportSupport.dp(context, WordLyricRenderConstants.LYRIC_SLOT_MIN_HEIGHT_DP);
        int verticalPadding = OfficialLyricViewportSupport.dp(context, WordLyricRenderConstants.LYRIC_SLOT_VERTICAL_PADDING_DP);
        if (uiConfig.glowEnabled) {
            int glowDrawingRoom = Math.round(
                    inactivePaint.getTextSize()
                            * uiConfig.glowRadiusPercent
                            / 50f)
                    + OfficialLyricViewportSupport.dp(context, 2f);
            verticalPadding = Math.max(verticalPadding, glowDrawingRoom);
        }
        int collapsedHeight = LyricUiLayoutPolicy.requiredSlotHeight(
                mainHeight,
                verticalPadding,
                OfficialLyricViewportSupport.dp(context, WordLyricRenderConstants.LYRIC_SLOT_BOTTOM_SAFETY_DP),
                minHeight);
        int expandedHeight = LyricMainAnchorPolicy.slotHeight(collapsedHeight, mainHeight, expandedGroupHeight);
        float fullSecondarySpan = sourceHasSecondary
                ? vocalContribution + secondaryTranslationContribution * secondaryTranslationAmount
                : 0f;
        float groupHeight = phoneticContribution + LyricSecondaryLayoutPolicy.groupHeight(mainHeight,
                        sourceHasTranslation ? secondaryContribution : 0f, translationAmount,
                        fullSecondarySpan,
                        secondaryAmount);
        int resolvedHeight = LyricMainAnchorPolicy.slotHeight(collapsedHeight, mainHeight, groupHeight);
        float secondaryAboveOffset = (sourceHasSecondary
                && LyricSecondaryLayoutPolicy.isSecondaryAboveMain(line))
                ? fullSecondarySpan * secondaryAmount
                : 0f;
        if (commitGeometry) {
            rememberMainGeometry(
                    textView, line, mainHeight, collapsedHeight, groupHeight, secondaryAboveOffset);
        }
        if (commitLineCache) {
            line.slotHeightWidthKey = widthKey;
            line.slotHeightBaseTextSizeKey = baseTextSizeKey;
            line.slotHeightTypographyKey = typographyKey;
            line.slotHeightTranslationHash = translationHash;
            line.slotHeightTranslationLength = renderableTranslation.length();
            line.slotHeightTranslationAmountKey = translationAmountKey;
            line.slotHeightScrollScaleEnabled = scrollScaleEnabled;
            line.slotHeightForceOfficial = forceOfficialSlotHeight;
            line.slotHeightCollapsedValue = collapsedHeight;
            line.slotHeightExpandedValue = expandedHeight;
            line.slotHeightValue = resolvedHeight;
        }
        return resolvedHeight;
    }

    float estimateSecondaryVocalContribution(TextView textView, WordLine line) {
        if (textView == null
                || line == null
                || line.isWaitingDots
                || line.secondaryLine == null
                || TextUtils.isEmpty(line.secondaryLine.text)) {
            return 0f;
        }
        float availableWidth = resolveAvailableWidth(textView, 0f);
        if (availableWidth <= 1f || TextUtils.isEmpty(line.text)) {
            return 0f;
        }
        configureGeometryPaints(textView, false);
        float secondaryTranslationAmount = secondaryTranslationAmount(
                line, auxiliaryMotion.translation);
        float vocalBase = secondaryVocalBaseContribution(
                textView, line.secondaryLine, availableWidth);
        float secondaryTrans = secondaryVocalTranslationContribution(
                textView.getContext(), secondaryTranslationAmount);
        return vocalBase + secondaryTrans * secondaryTranslationAmount;
    }

    private float secondaryVocalBaseContribution(
            TextView textView, WordLine secondaryLine, float availableWidth) {
        if (secondaryLine == null || TextUtils.isEmpty(secondaryLine.text)) {
            return 0f;
        }
        return OfficialLyricViewportSupport.dp(textView.getContext(), 2f)
                + secondaryTextBlockHeight(textView, secondaryLine, availableWidth)
                + romanizationHeight(textView, secondaryLine, availableWidth, true);
    }

    private float secondaryVocalTranslationContribution(
            Context context, float secondaryTranslationAmount) {
        return secondaryTranslationAmount > 0f
                ? OfficialLyricViewportSupport.dp(context, 2f) * secondaryTextRatio() + secondaryTranslationHeight()
                : 0f;
    }

    private float resolveAvailableWidth(TextView textView, float fallbackWidthPx) {
        if (textView == null) {
            return 0f;
        }
        int leftPadding = textView.getPaddingLeft();
        int rightPadding = textView.getPaddingRight();
        float availableWidth = textView.getWidth() - leftPadding - rightPadding;
        if (availableWidth <= 1f) {
            View itemView = OfficialLyricViewportSupport.findLyricsRecyclerItemView(textView);
            if (itemView != null && itemView != textView) {
                availableWidth = itemView.getWidth() - leftPadding - rightPadding;
            }
        }
        if (availableWidth <= 1f) {
            View recycler = OfficialLyricViewportSupport.findContainingLyricsRecyclerView(textView);
            if (recycler != null && recycler.getWidth() > 0) {
                int recyclerContentWidth = recycler.getWidth()
                        - recycler.getPaddingLeft()
                        - recycler.getPaddingRight();
                availableWidth = recyclerContentWidth - leftPadding - rightPadding;
            }
        }
        if (availableWidth <= 1f && fallbackWidthPx > 1f) {
            availableWidth = fallbackWidthPx - leftPadding - rightPadding;
        }
        return availableWidth;
    }

    private LyricWrappedWindowMotion.Sample resolveMainLineWindow(
            WordLyricModel model,
            WordLine line,
            WordRange activeWord,
            boolean activeLine,
            float availableWidth,
            long position) {
        return resolveLineWindow(line, drawLines, mainLineWindow, activeLine, availableWidth,
                targetMainLineWindowStart(model, line, activeWord, drawLines.size(), position));
    }

    private LyricWrappedWindowMotion.Sample resolveLineWindow(
            WordLine line,
            List<LyricDrawLine> rows,
            LyricWrappedWindowMotion.Sample output,
            boolean activeLine,
            float availableWidth,
            int targetStart) {
        int totalLines = rows.size();
        int visibleLimit = visibleMainDrawLines(line);
        int layoutKey = mainLineWindowLayoutKey(line, availableWidth);
        long now = lyricAnimationTimeMillis();
        if (line == null) {
            int count = LyricUiLayoutPolicy.visibleMainLineCount(totalLines, visibleLimit);
            return LyricWrappedWindowMotion.staticSample(0, count, output);
        }
        boolean systemAnimators = android.animation.ValueAnimator.areAnimatorsEnabled();
        boolean holdForWakeBlend = !aodLowFrameRateMode && frameAodAmount > 0f;
        LyricWrappedWindowMotion.Sample sample;
        if (uiConfig.wrappedWindowMotionEnabled) {
            boolean animateAllowed = LyricMotionPolicy.animate(
                    uiConfig.motionMode,
                    aodLowFrameRateMode,
                    systemAnimators);
            boolean appleMotion = LyricMotionPolicy.appleMotion(uiConfig.motionMode);
            boolean reducedMotion = uiConfig.motionMode == LyricUiConfig.MOTION_REDUCED;
            boolean immediateSnap = inAppScrubbingNow || host.isLyricScrubbingNow();
            sample = line.wrappedWindow.sample(
                    layoutKey,
                    totalLines,
                    visibleLimit,
                    targetStart,
                    activeLine,
                    animateAllowed,
                    appleMotion,
                    reducedMotion,
                    holdForWakeBlend,
                    immediateSnap,
                    now,
                    output);
        } else {
            boolean fullMotionAllowed = !aodLowFrameRateMode
                    && LyricMotionPolicy.fullMotion(uiConfig.motionMode)
                    && systemAnimators;
            sample = line.wrappedWindow.sampleLegacy(
                    layoutKey,
                    totalLines,
                    visibleLimit,
                    targetStart,
                    activeLine,
                    fullMotionAllowed,
                    holdForWakeBlend,
                    now,
                    output);
        }
        line.mainLineWindowLayoutKey = line.wrappedWindow.layoutKey();
        line.mainLineWindowStart = line.wrappedWindow.currentStart();
        line.mainLineWindowPreviousStart = line.wrappedWindow.previousStart();
        line.mainLineWindowChangedAtMs = line.wrappedWindow.changedAtMs();
        return sample;
    }

    private static int mainLineWindowLayoutKey(WordLine line, float availableWidth) {
        int key = Math.max(1, Math.round(availableWidth));
        key = 31 * key + (line == null ? 0 : line.rendererLayoutTextSizeKey);
        key = 31 * key + (line == null ? 0 : line.rendererLayoutCount);
        key = 31 * key + (line == null
                ? 0
                : System.identityHashCode(line.rendererLayoutTypeface));
        return key;
    }

    private int targetMainLineWindowStart(
            WordLyricModel model,
            WordLine line,
            WordRange activeWord,
            int totalLines,
            long position) {
        if (line != null && line.timingMode == LyricTimingMode.LINE_TIMED) {
            if (!lineTimedProgressEnabled && !aodLowFrameRateMode) {
                return 0;
            }
            return LockscreenIntegrationPolicy.lineTimedSlidingWindowStart(
                    position,
                    line.timeMillis,
                    resolveLineDisplayEndMillis(model, line),
                    line.rendererLayoutWidths,
                    totalLines,
                    visibleMainDrawLines(line));
        }
        if (activeWord == null) {
            return 0;
        }
        for (int i = 0; i < drawLines.size(); i++) {
            LyricDrawLine drawLine = drawLines.get(i);
            if (activeWord.end > drawLine.start && activeWord.start < drawLine.end) {
                return LockscreenIntegrationPolicy.clampSlidingWindowStart(
                        i,
                        totalLines,
                        visibleMainDrawLines(line));
            }
        }
        return 0;
    }

    private float resolveAodProgressToLineAmount(WordLine line) {
        if (!canDrawWordProgress(line)) {
            return aodLowFrameRateMode ? 1f : 0f;
        }
        return rowWakeFillAmount;
    }

    private boolean shouldDrawWordProgressForVisual(WordLine line, float aodLineFillAmount) {
        return canDrawWordProgress(line);
    }

    private boolean canDrawWordProgress(WordLine line) {
        if (line == null) return false;
        if (line.timingMode == LyricTimingMode.LINE_TIMED) {
            return lineTimedProgressEnabled && !TextUtils.isEmpty(line.text);
        }
        return line.words != null && !line.words.isEmpty();
    }

    private void drawMainLineWindow(
            Canvas canvas,
            TextView textView,
            WordLyricModel model,
            WordLine line,
            String text,
            WordRange activeWord,
            int wordIndex,
            WordRange glowActiveWord,
            int glowWordIndex,
            float y,
            float lineHeight,
            float lineGap,
            float availableWidth,
            long position,
            long glowPosition,
            boolean activeLine,
            boolean liftSelected,
            boolean lineAlreadySung,
            boolean drawProgress,
            float fullLineOverlayAmount,
            int windowStart,
            int count,
            float focusAmount,
            float alpha) {
        if (alpha <= 0.01f || count <= 0) {
            return;
        }
        // Lift uses real source timing and selection, never the highlight completion clock.
        long liftPosition = position;
        boolean exitingHighlight = line.highlightExit.isExiting();
        if (exitingHighlight) {
            // Each text lane consumes this row's shared exit sample while retaining
            // its own word/translation timing. Layout controllers keep their own clocks.
            position = line.highlightExit.renderPosition();
            glowPosition = position;
            activeLine = true;
            drawProgress = !WordLyricRenderSupport.shouldUseTimestampHighlight(model, line)
                    && shouldDrawWordProgressForVisual(line, 0f);
            wordIndex = drawProgress ? line.findWordIndex(position) : -1;
            activeWord = wordIndex >= 0 && wordIndex < line.words.size()
                    ? line.words.get(wordIndex) : null;
            glowWordIndex = wordIndex;
            glowActiveWord = activeWord;
            fullLineOverlayAmount = rowWakeFillAmount;
        }
        applyFade(alpha, focusAmount);
        mainProgressAodAmount = fullLineOverlayAmount;
        int start = Math.max(0, Math.min(windowStart, drawLines.size()));
        int end = Math.min(drawLines.size(), start + count);
        rowEmphasisPosition = liftPosition;
        rowEmphasisSelected = liftSelected;
        if (exitingHighlight) {
            liftPosition = Math.max(liftPosition, position);
        } else if (lineAlreadySung) {
            liftPosition = Math.max(liftPosition, resolveCharLiftLineRevealEnd(model, line));
        }
        if (line.timingMode == LyricTimingMode.LINE_TIMED) {
            liftPosition = position;
            liftSelected |= exitingHighlight;
        }
        liftSelected |= exitingHighlight || lineAlreadySung;
        beginCharLiftLine(model, line, textView, text, liftPosition, liftSelected, false);
        float lineY = y;
        for (int i = start; i < end; i++) {
            LyricDrawLine drawLine = drawLines.get(i);
            float segmentWidth = drawLine.width;
            float x = resolveTextX(
                    textView,
                    text,
                    drawLine.start,
                    drawLine.end,
                    inactivePaint,
                    segmentWidth,
                    availableWidth);
            drawSegment(
                    canvas,
                    model,
                    line,
                    text,
                    drawLine,
                    activeWord,
                    wordIndex,
                    glowActiveWord,
                    glowWordIndex,
                    x,
                    lineY,
                    position,
                    glowPosition,
                    activeLine,
                    drawProgress,
                    fullLineOverlayAmount);
            lineY += lineHeight + lineGap;
        }
        // An already-triggered spring can finish during pause, then owns no more frames.
        if (charLift.lineActive && (charLift.motion.isRunning() || charLift.emphasis.isRunning())) {
            host.requestAnimationFrame(textView);
        }
    }

    private void drawMainLineContinuousWindow(
            Canvas canvas,
            TextView textView,
            WordLyricModel model,
            WordLine line,
            String text,
            WordRange activeWord,
            int wordIndex,
            WordRange glowActiveWord,
            int glowWordIndex,
            float y,
            float lineHeight,
            float lineGap,
            float availableWidth,
            long position,
            long glowPosition,
            boolean activeLine,
            boolean liftSelected,
            boolean lineAlreadySung,
            boolean drawProgress,
            float fullLineOverlayAmount,
            float continuousOffset,
            int visibleCount,
            float focusAmount) {
        if (visibleCount <= 0 || drawLines.isEmpty()) {
            return;
        }
        long liftPosition = position;
        boolean exitingHighlight = line.highlightExit.isExiting();
        if (exitingHighlight) {
            position = line.highlightExit.renderPosition();
            glowPosition = position;
            activeLine = true;
            drawProgress = !WordLyricRenderSupport.shouldUseTimestampHighlight(model, line)
                    && shouldDrawWordProgressForVisual(line, 0f);
            wordIndex = drawProgress ? line.findWordIndex(position) : -1;
            activeWord = wordIndex >= 0 && wordIndex < line.words.size()
                    ? line.words.get(wordIndex) : null;
            glowWordIndex = wordIndex;
            glowActiveWord = activeWord;
            fullLineOverlayAmount = rowWakeFillAmount;
        }
        mainProgressAodAmount = fullLineOverlayAmount;
        rowEmphasisPosition = liftPosition;
        rowEmphasisSelected = liftSelected;
        if (exitingHighlight) {
            liftPosition = Math.max(liftPosition, position);
        } else if (lineAlreadySung) {
            liftPosition = Math.max(liftPosition, resolveCharLiftLineRevealEnd(model, line));
        }
        if (line.timingMode == LyricTimingMode.LINE_TIMED) {
            liftPosition = position;
            liftSelected |= exitingHighlight;
        }
        liftSelected |= exitingHighlight || lineAlreadySung;
        beginCharLiftLine(model, line, textView, text, liftPosition, liftSelected, false);

        float rowStep = lineHeight + lineGap;
        int firstRow = Math.max(0, (int) Math.floor(continuousOffset) - 1);
        int lastRow = Math.min(drawLines.size() - 1, (int) Math.ceil(continuousOffset) + visibleCount);
        for (int i = firstRow; i <= lastRow; i++) {
            float rowOffset = i - continuousOffset;
            float rowAlpha = LyricWrappedWindowMotion.continuousRowAlpha(rowOffset, visibleCount);
            if (rowAlpha <= 0.004f) {
                continue;
            }
            applyFade(rowAlpha, focusAmount);
            LyricDrawLine drawLine = drawLines.get(i);
            float segmentWidth = drawLine.width;
            float x = resolveTextX(
                    textView,
                    text,
                    drawLine.start,
                    drawLine.end,
                    inactivePaint,
                    segmentWidth,
                    availableWidth);
            drawSegment(
                    canvas,
                    model,
                    line,
                    text,
                    drawLine,
                    activeWord,
                    wordIndex,
                    glowActiveWord,
                    glowWordIndex,
                    x,
                    y + rowOffset * rowStep,
                    position,
                    glowPosition,
                    activeLine,
                    drawProgress,
                    fullLineOverlayAmount);
        }
        if (charLift.lineActive && (charLift.motion.isRunning() || charLift.emphasis.isRunning())) {
            host.requestAnimationFrame(textView);
        }
    }

    private boolean isLineAlreadySungForCharLift(
            WordLyricModel model,
            WordLine line,
            int lineIndex,
            int scaleActiveIndex,
            boolean active,
            long position) {
        if (line == null
                || active
                || line.highlightExit.isExiting()
                || position < line.timeMillis) {
            return false;
        }
        if (lineIndex >= 0 && scaleActiveIndex > lineIndex) {
            return true;
        }
        if (line.timingMode == LyricTimingMode.LINE_TIMED) {
            return position >= resolveCharLiftLineRevealEnd(model, line);
        }
        return line.words != null && !line.words.isEmpty()
                && position >= resolveCharLiftLineRevealEnd(model, line);
    }

    /** Source syllables and line-progress crossings both trigger independent UI-clock springs. */
    private void beginCharLiftLine(
            WordLyricModel model, WordLine line, TextView textView, String text,
            long position, boolean selected, boolean compact) {
        charLift.reset();
        if (line == null) return;
        boolean liftEnabled = charLiftEnabled && charLiftStrengthPercent > 0;
        boolean emphasisEnabled = uiConfig.wordEmphasisEnabled
                && line.timingMode == LyricTimingMode.WORD_TIMED;
        if ((!liftEnabled && !emphasisEnabled) || charLiftUnavailable
                || aodLowFrameRateMode
                || !LyricMotionPolicy.fullMotion(uiConfig.motionMode)
                || !android.animation.ValueAnimator.areAnimatorsEnabled()
                || (line.timingMode == LyricTimingMode.LINE_TIMED && !lineTimedProgressEnabled)
                || "transliteration".equals(line.sourceRole) || "romanization".equals(line.sourceRole)
                || (line.timingMode == LyricTimingMode.WORD_TIMED
                && (line.words == null || line.words.isEmpty())) || TextUtils.isEmpty(text)
                || WordLyricRenderSupport.shouldUseTimestampHighlight(model, line)) {
            line.syllableLift.reset();
            line.wordEmphasis.reset();
            line.resetLineProgressLift();
            return;
        }
        try {
            boolean allowScrubVelocity = inAppScrubbingNow
                    || host.isLyricScrubbingNow()
                    || line.highlightExit.isExiting();
            if (line.timingMode == LyricTimingMode.WORD_TIMED) {
                line.syllableLift.setAllowScrubVelocity(allowScrubVelocity);
                if (liftEnabled) line.syllableLift.sample(position, lyricAnimationTimeMillis(), selected, true);
                else line.syllableLift.reset();
                charLift.motion = line.syllableLift;
                line.wordEmphasis.setAllowScrubVelocity(allowScrubVelocity);
                if (emphasisEnabled) line.wordEmphasis.sample(rowEmphasisPosition, lyricAnimationTimeMillis(),
                        rowEmphasisSelected, true, line.sourceLanguage, uiConfig.chineseTailEmphasisEnabled);
                else line.wordEmphasis.reset();
            } else {
                line.wordEmphasis.reset();
                charLift.motion = resolveLineProgressLift(model, line, text, compact).motion;
                charLift.motion.setAllowScrubVelocity(allowScrubVelocity);
                charLift.motion.sample(position, lyricAnimationTimeMillis(), selected, true);
            }
            charLift.emphasis = line.wordEmphasis;
            charLift.emphasisStrength = emphasisEnabled
                    ? LyricWakeTransitionPolicy.liftAmount(1f, frameAodAmount) : 0f;
            charLift.emphasisGlowRadius = OfficialLyricViewportSupport.dp(textView.getContext(), WordEmphasisGeometry.EMPHASIS_GLOW_RADIUS_DP);
            charLift.line = line;
            charLift.maxLift = liftEnabled ? LyricWakeTransitionPolicy.liftAmount(
                    OfficialLyricViewportSupport.dp(textView.getContext(), SyllableLiftMotion.LIFT_DP)
                            * charLiftStrengthPercent / 100f, frameAodAmount) : 0f;
            charLift.lineActive = charLift.maxLift > CHAR_LIFT_FRAME_EPSILON
                    || charLift.emphasisStrength > CHAR_LIFT_FRAME_EPSILON;
        } catch (RuntimeException error) {
            StructuredBridgeLog.warn(BridgeDebugArea.RENDERER, BridgeEvents.CHAR_LIFT_UNAVAILABLE,
                    "Syllable lift disabled until the next cache reset: " + error);
            charLiftUnavailable = true;
            charLift.reset();
        }
    }

    /** Layout misses alone measure visual crossing thresholds; canonical words stay untouched. */
    private LineProgressLiftMotion resolveLineProgressLift(
            WordLyricModel model, WordLine line, String text, boolean compact) {
        int[] starts = line.rendererLayoutStarts, ends = line.rendererLayoutEnds;
        float[] widths = line.rendererLayoutWidths;
        int count = line.rendererLayoutCount;
        if (compact) {
            compactLiftStarts[0] = 0;
            compactLiftEnds[0] = text.length();
            compactLiftWidths[0] = compactLiftLine.width;
            starts = compactLiftStarts; ends = compactLiftEnds; widths = compactLiftWidths; count = 1;
        }
        long end = resolveLineDisplayEndMillis(model, line);
        int textSizeKey = Math.max(1, Math.round(inactivePaint.getTextSize() * 10f));
        Typeface typeface = inactivePaint.getTypeface();
        LineProgressLiftMotion cached = compact ? line.compactLineProgressLift : line.lineProgressLift;
        if (cached != null && cached.matches(line.timeMillis, end, textSizeKey, typeface,
                starts, ends, widths, count)) return cached;
        int[] boundaries = CharLiftGeometry.graphemeBoundaries(text, 0, text.length());
        float[] flowStarts = new float[Math.max(0, boundaries.length - 1)];
        float totalWidth = 0f;
        for (int i = 0; i < count; i++) totalWidth += widths[i];
        int segment = 0;
        float beforeWidth = 0f;
        for (int i = 0; i < flowStarts.length && count > 0; i++) {
            while (segment + 1 < count && boundaries[i] >= ends[segment]) {
                beforeWidth += widths[segment++];
            }
            int boundary = Math.max(starts[segment], Math.min(ends[segment], boundaries[i]));
            flowStarts[i] = beforeWidth + Math.max(0f, Math.min(widths[segment],
                    inactivePaint.measureText(text, starts[segment], boundary)));
        }
        cached = new LineProgressLiftMotion(line.timeMillis, end, textSizeKey, typeface,
                starts, ends, widths, count, boundaries, flowStarts, totalWidth);
        if (compact) line.compactLineProgressLift = cached;
        else line.lineProgressLift = cached;
        return cached;
    }

    /** Reveal completion remains a property of the highlight, not the lift spring. */
    private long resolveCharLiftLineRevealEnd(WordLyricModel model, WordLine line) {
        if (line == null) {
            return 0L;
        }
        if (line.timingMode == LyricTimingMode.LINE_TIMED || line.words == null || line.words.isEmpty()) {
            return resolveLineDisplayEndMillis(model, line);
        }
        return WordLyricRenderSupport.wordRevealEndMillis(
                model,
                line,
                line.words.size() - 1);
    }

    private static float smoothStep(float progress) {
        float value = Math.max(0f, Math.min(1f, progress));
        return value * value * (3f - 2f * value);
    }

    private static float interpolate(float from, float to, float amount) {
        float clamped = Math.max(0f, Math.min(1f, amount));
        return from + (to - from) * clamped;
    }

    private static float smootherStep(float progress) {
        float value = Math.max(0f, Math.min(1f, progress));
        return value * value * value * (value * (value * 6f - 15f) + 10f);
    }

    private void drawCompactLine(
            Canvas canvas, TextView textView, WordLyricModel model, WordLine line,
            long position, long glowPosition, boolean activeLine, boolean sourceSelected,
            boolean lineAlreadySung,
            float focusAmount, float aodLineFillAmount, float availableWidth, float availableHeight) {
        long liftPosition = position;
        if (line.highlightExit.isExiting()) {
            activeLine = true;
            position = line.highlightExit.renderPosition();
            glowPosition = position;
            aodLineFillAmount = rowWakeFillAmount;
        }
        float originalSize = inactivePaint.getTextSize();
        fitSingleLineText(textView, line.text, availableWidth, originalSize, OfficialLyricViewportSupport.sp(textView.getContext(), 10f));
        applyFade(1f, focusAmount);
        inactivePaint.getFontMetrics(mainFontMetrics);
        float outerHeight = LyricUiLayoutPolicy.fontOuterHeight(mainFontMetrics.top, mainFontMetrics.bottom);
        float y = textView.getPaddingTop() + Math.max(0f, (availableHeight - outerHeight) / 2f)
                - LyricUiLayoutPolicy.outwardFontTop(mainFontMetrics.top);
        compactLiftLine.start = 0;
        compactLiftLine.end = line.text.length();
        compactLiftLine.width = inactivePaint.measureText(line.text);
        float x = resolveTextX(textView, line.text, 0, line.text.length(), inactivePaint,
                compactLiftLine.width, availableWidth);
        rowEmphasisPosition = liftPosition;
        rowEmphasisSelected = sourceSelected;
        if (line.highlightExit.isExiting()) {
            liftPosition = Math.max(liftPosition, position);
        } else if (lineAlreadySung) {
            liftPosition = Math.max(liftPosition, resolveCharLiftLineRevealEnd(model, line));
        }
        if (line.timingMode == LyricTimingMode.LINE_TIMED) {
            liftPosition = position;
            sourceSelected |= line.highlightExit.isExiting();
        }
        sourceSelected |= line.highlightExit.isExiting() || lineAlreadySung;
        beginCharLiftLine(model, line, textView, line.text, liftPosition, sourceSelected, true);
        int save = canvas.save();
        try {
            boolean compactOverflow = compactLiftLine.width > availableWidth;
            canvas.clipRect(
                    compactOverflow ? textView.getPaddingLeft() : 0f,
                    0f,
                    compactOverflow ? textView.getWidth() - textView.getPaddingRight() : textView.getWidth(),
                    textView.getHeight());
            boolean drawProgress = activeLine
                    && !WordLyricRenderSupport.shouldUseTimestampHighlight(model, line)
                    && shouldDrawWordProgressForVisual(line, aodLineFillAmount);
            int wordIndex = drawProgress ? line.findWordIndex(position) : -1;
            int glowIndex = drawProgress ? line.findWordIndex(glowPosition) : -1;
            WordRange word = wordIndex >= 0 ? line.words.get(wordIndex) : null;
            WordRange glowWord = glowIndex >= 0 ? line.words.get(glowIndex) : null;
            mainProgressAodAmount = aodLineFillAmount;
            drawSegment(canvas, model, line, line.text, compactLiftLine, word, wordIndex,
                    glowWord, glowIndex, x, y, position, glowPosition,
                    activeLine, drawProgress, aodLineFillAmount);
            if (charLift.lineActive && (charLift.motion.isRunning() || charLift.emphasis.isRunning())) host.requestAnimationFrame(textView);
        } finally {
            canvas.restoreToCount(save);
            if (inactivePaint.getTextSize() != originalSize) setTextSize(originalSize);
        }
    }

    private void fitSingleLineText(TextView textView, String text, float availableWidth, float originalSize, float minimumSize) {
        float width = inactivePaint.measureText(text);
        if (width > availableWidth) {
            float fitted = Math.max(minimumSize, originalSize * availableWidth / Math.max(1f, width));
            inactivePaint.setTextSize(fitted);
            playedPaint.setTextSize(fitted);
            activePaint.setTextSize(fitted);
            activeGlowPaint.setTextSize(fitted);
            activeFeatherPaint.setTextSize(fitted);
            translationPaint.setTextSize(fitted * 0.70f);
        }
    }

    private void drawSegment(
            Canvas canvas,
            WordLyricModel model,
            WordLine line,
            String text,
            LyricDrawLine drawLine,
            WordRange activeWord,
            int wordIndex,
            WordRange glowActiveWord,
            int glowWordIndex,
            float x,
            float y,
            long position,
            long glowPosition,
            boolean activeLine,
            boolean drawProgress,
            float fullLineOverlayAmount) {
        boolean timestampHighlight = activeLine
                && !drawProgress
                && WordLyricRenderSupport.shouldUseTimestampHighlight(model, line);
        TextPaint basePaint = timestampHighlight
                ? inactivePaint
                : activeLine && !drawProgress && !line.highlightExit.isExiting()
                        && rowWakeActivation >= 1f
                ? activePaint : inactivePaint;
        float segmentWidth = drawLine.width;
        float revealWidth = drawProgress
                ? resolveWordRevealWidthForSegment(
                model,
                line,
                text,
                drawLine,
                activeWord,
                wordIndex,
                position,
                segmentWidth)
                : 0f;
        boolean lifted = charLift.lineActive
                && prepareSyllableLiftSegment(line, text, drawLine);
        int baseColor = basePaint.getColor();
        float baseAodAmount = fullLineOverlayAmount * rowWakeActivation;
        if (drawProgress) basePaint.setColor(scaleAlpha(baseColor, 1f - baseAodAmount));
        boolean fadingPlainActive = activeLine && !drawProgress && !timestampHighlight
                && (rowWakeActivation < 1f || line.highlightExit.isExiting());
        if (fadingPlainActive) basePaint.setColor(scaleAlpha(baseColor, 1f - rowWakeActivation));
        if (lifted) {
            drawLiftedGraphemes(
                    canvas,
                    text,
                    drawLine,
                    x,
                    y,
                    basePaint,
                    segmentWidth,
                    revealWidth,
                    false);
        } else {
            canvas.drawText(text, drawLine.start, drawLine.end, x, y, basePaint);
        }
        basePaint.setColor(baseColor);
        if (!drawProgress) {
            if (timestampHighlight) {
                drawProgressGlow(
                        canvas,
                        line,
                        text,
                        drawLine.start,
                        drawLine.end,
                        x,
                        y,
                        drawLine.width,
                        drawLine.width);
                canvas.drawText(
                        text,
                        drawLine.start,
                        drawLine.end,
                        x,
                        y,
                        activePaint);
            } else if (line.highlightExit.isExiting() || fadingPlainActive) {
                if (lifted) drawLiftedGraphemes(canvas, text, drawLine, x, y, activePaint,
                        segmentWidth, revealWidth, false);
                else canvas.drawText(text, drawLine.start, drawLine.end, x, y, activePaint);
            }
            return;
        }

        if (activeWord == null && line.timingMode != LyricTimingMode.LINE_TIMED) {
            if (fullLineOverlayAmount > 0f) {
                if (lifted) {
                    drawLiftedGraphemes(canvas, text, drawLine, x, y, basePaint, segmentWidth, 0f, true);
                } else {
                    drawRevealedText(canvas, text, drawLine.start, drawLine.end, x, y, segmentWidth, 0f);
                }
            }
            return;
        }

        float glowRevealWidth = revealWidth;
        if (glowPosition != position) {
            glowRevealWidth = resolveWordRevealWidthForSegment(
                    model,
                    line,
                    text,
                    drawLine,
                    glowActiveWord,
                    glowWordIndex,
                    glowPosition,
                    segmentWidth);
        }
        if (glowRevealWidth > 0f) {
            if (lifted) {
                drawSyllableLiftLayer(canvas, line, text, drawLine, x, y, basePaint,
                        segmentWidth, glowRevealWidth, 2);
            } else {
            drawProgressGlow(
                    canvas,
                    line,
                    text,
                    drawLine.start,
                    drawLine.end,
                    x,
                    y,
                    segmentWidth,
                    glowRevealWidth);
            }
        }
        if (revealWidth > 0f || fullLineOverlayAmount > 0f) {
            if (lifted) {
                drawLiftedGraphemes(
                        canvas,
                        text,
                        drawLine,
                        x,
                        y,
                        basePaint,
                        segmentWidth,
                        revealWidth,
                        true);
            } else {
                drawRevealedText(
                        canvas,
                        text,
                        drawLine.start,
                        drawLine.end,
                        x,
                        y,
                        segmentWidth,
                        revealWidth);
            }
        }
    }

    /**
     * Revealed width of {@code drawLine} for one word, including the cheap
     * fully-before / fully-after answers. Only the highlight uses reveal width;
     * syllable transforms have their own finite animation clock.
     */
    private float resolveWordRevealWidthForSegment(
            WordLyricModel model,
            WordLine line,
            String text,
            LyricDrawLine drawLine,
            WordRange word,
            int wordIndex,
            long position,
            float segmentWidth) {
        // A line-only reveal does not depend on the synthetic whole-row WordRange.
        // In particular, an early selected row remains dark until its own timestamp.
        if (line.timingMode == LyricTimingMode.LINE_TIMED && lineTimedProgressEnabled) {
            float totalWidth = 0f, beforeWidth = 0f;
            if (drawLine == compactLiftLine) {
                totalWidth = segmentWidth;
            } else {
                for (LyricDrawLine candidate : drawLines) {
                    totalWidth += candidate.width;
                    if (candidate.start < drawLine.start) beforeWidth += candidate.width;
                }
            }
            return LineTimedProgress.revealWidth(position, line.timeMillis,
                    resolveLineDisplayEndMillis(model, line), totalWidth, beforeWidth, segmentWidth);
        }
        if (word == null) {
            return 0f;
        }
        if (drawLine.end <= word.start) {
            return segmentWidth;
        }
        if (drawLine.start >= word.end) {
            return 0f;
        }
        return resolveSegmentRevealWidth(
                model,
                line,
                text,
                drawLine,
                word,
                wordIndex,
                position);
    }

    /** Resolve shaping geometry on cache misses; waiting segments keep one whole draw. */
    private boolean prepareSyllableLiftSegment(WordLine line, String text, LyricDrawLine drawLine) {
        float[] widths = resolveGraphemePrefixWidths(line, text, drawLine);
        if (widths == null || charLift.boundaries == null) return false;
        charLift.prefixWidths = widths;
        for (int i = 0; i + 1 < charLift.boundaries.length; i++) {
            if (Math.abs(charLift.motion.amountForCharacter(charLift.boundaries[i])
                    * charLift.maxLift) > CHAR_LIFT_FRAME_EPSILON
                    || charLift.emphasis.amountForCharacter(charLift.boundaries[i])
                    * charLift.emphasisStrength > CHAR_LIFT_FRAME_EPSILON
                    || charLift.emphasis.glowAmountForCharacter(charLift.boundaries[i])
                    * charLift.emphasisStrength > CHAR_LIFT_FRAME_EPSILON) return true;
        }
        return false;
    }

    private void drawLiftedGraphemes(
            Canvas canvas, String text, LyricDrawLine drawLine, float x, float y,
            TextPaint basePaint, float segmentWidth, float revealWidth, boolean revealedLayer) {
        drawSyllableLiftLayer(canvas, charLift.line, text, drawLine, x, y, basePaint,
                segmentWidth, revealWidth, revealedLayer ? 1 : 0);
    }

    /**
     * Adjacent glyphs sharing one source-syllable transform are clipped as a group.
     * Every pass draws the original shaped segment; base, glow and reveal share
     * the exact same sample, including across a wrap. No letter clocks are invented.
     */
    private void drawSyllableLiftLayer(
            Canvas canvas, WordLine line, String text, LyricDrawLine drawLine,
            float x, float y, TextPaint basePaint, float segmentWidth, float revealWidth, int layer) {
        float[] widths = charLift.prefixWidths;
        int[] boundaries = charLift.boundaries;
        if (widths == null || boundaries == null) return;
        if (!charLift.lineActive) {
            if (layer == 2) drawProgressGlow(canvas, line, text, drawLine.start, drawLine.end, x, y, segmentWidth, revealWidth);
            else if (layer == 1) drawRevealedText(canvas, text, drawLine.start, drawLine.end, x, y, segmentWidth, revealWidth);
            else canvas.drawText(text, drawLine.start, drawLine.end, x, y, basePaint);
            return;
        }
        inactivePaint.getFontMetrics(mainFontMetrics);
        float headroom = Math.max(0f, y + mainFontMetrics.top);
        canvas.getClipBounds(emphasisClipBounds);
        try {
            int count = boundaries.length - 1;
            for (int first = 0; first < count;) {
                float amount = charLift.motion.amountForCharacter(boundaries[first]);
                float emphasis = Math.max(0f, charLift.emphasis.amountForCharacter(boundaries[first])
                        * charLift.emphasisStrength);
                float emphasisGlow = Math.max(0f, charLift.emphasis.glowAmountForCharacter(boundaries[first])
                        * charLift.emphasisStrength);
                boolean chineseTail = emphasis > CHAR_LIFT_FRAME_EPSILON
                        && charLift.emphasis.isChineseTailForCharacter(boundaries[first]);
                int wordStart = emphasis > CHAR_LIFT_FRAME_EPSILON
                        ? charLift.emphasis.wordStartForCharacter(boundaries[first]) : -1;
                int wordEnd = emphasis > CHAR_LIFT_FRAME_EPSILON
                        ? charLift.emphasis.wordEndForCharacter(boundaries[first]) : -1;
                int end = first + 1;
                while (end < count && !chineseTail) {
                    float nextAmount = charLift.motion.amountForCharacter(boundaries[end]);
                    float nextEmphasis = Math.max(0f, charLift.emphasis.amountForCharacter(boundaries[end])
                            * charLift.emphasisStrength);
                    float nextGlow = Math.max(0f, charLift.emphasis.glowAmountForCharacter(boundaries[end])
                            * charLift.emphasisStrength);
                    if (emphasis <= CHAR_LIFT_FRAME_EPSILON && emphasisGlow <= CHAR_LIFT_FRAME_EPSILON) {
                        if (nextAmount != amount
                                || nextEmphasis > CHAR_LIFT_FRAME_EPSILON
                                || nextGlow > CHAR_LIFT_FRAME_EPSILON) {
                            break;
                        }
                    } else {
                        if (charLift.emphasis.isChineseTailForCharacter(boundaries[end])
                                || Math.abs(nextAmount - amount) > 1e-4f
                                || Math.abs(nextEmphasis - emphasis) > 1e-4f
                                || Math.abs(nextGlow - emphasisGlow) > 1e-4f
                                || charLift.emphasis.wordStartForCharacter(boundaries[end]) != wordStart
                                || charLift.emphasis.wordEndForCharacter(boundaries[end]) != wordEnd) {
                            break;
                        }
                    }
                    end++;
                }
                float left = WordEmphasisGeometry.expandedLeftClip(
                        x, widths, charLift.inkLefts, charLift.inkRights, first);
                float right = WordEmphasisGeometry.expandedRightClip(
                        x, widths, charLift.inkLefts, charLift.inkRights, end, canvas.getWidth());
                float pivotX = x + (widths[first] + widths[end]) / 2f;
                int a = first, b = end;
                if (emphasis > CHAR_LIFT_FRAME_EPSILON) {
                    while (a > 0 && boundaries[a] > wordStart) a--;
                    while (b < count && boundaries[b] < wordEnd) b++;
                    pivotX = x + (widths[a] + widths[b]) / 2f;
                }
                float pivotY = y + (mainFontMetrics.ascent + mainFontMetrics.descent) / 2f;
                float topDistance = Math.max(1f, pivotY - y - mainFontMetrics.top);
                float lift = Math.min(charLift.maxLift * amount, headroom);
                float scale = 1f + Math.min(0.14f * emphasis, Math.max(0f, headroom - lift) / topDistance);
                float outwardOffset = 0f;
                if (emphasis > CHAR_LIFT_FRAME_EPSILON && charLift.spacingSafe
                        && charLift.emphasis.isChineseTailForCharacter(boundaries[first])
                        && end == first + 1) {
                    float inkLeft = x + charLift.inkLefts[first];
                    float inkRight = x + charLift.inkRights[first];
                    float inkWidth = inkRight - inkLeft;
                    boolean preceding = charLift.hasPrecedingInk[first];
                    float limit = emphasisClipBounds.right;
                    for (int next = end; next < count; next++) {
                        if (charLift.inkRights[next] <= charLift.inkLefts[next]) continue;
                        float followingLeft = x + charLift.inkLefts[next];
                        float gap = Math.max(0f, followingLeft - inkRight);
                        limit = Math.min(limit, followingLeft - Math.min(1f, gap * 0.25f));
                        break;
                    }
                    if (preceding) {
                        scale = WordEmphasisGeometry.fitScale(scale, inkWidth,
                                Math.max(0f, limit - inkRight), true);
                    } else {
                        scale = WordEmphasisGeometry.fitCenteredScale(scale,
                                Math.max(0f, pivotX - inkLeft), Math.max(0f, inkRight - pivotX),
                                Math.max(0f, inkLeft - emphasisClipBounds.left),
                                Math.max(0f, limit - inkRight));
                    }
                    outwardOffset = WordEmphasisGeometry.outwardOffset(scale,
                            widths[end] - widths[first], charLift.inkLefts[first] - widths[first], preceding);
                } else if (emphasis > CHAR_LIFT_FRAME_EPSILON && !chineseTail && emphasisClipBounds.width() > 0) {
                    float minInk = widths[a];
                    float maxInk = widths[b];
                    boolean hasInk = false;
                    for (int k = a; k < b; k++) {
                        if (charLift.inkRights[k] > charLift.inkLefts[k]) {
                            minInk = hasInk ? Math.min(minInk, charLift.inkLefts[k]) : charLift.inkLefts[k];
                            maxInk = hasInk ? Math.max(maxInk, charLift.inkRights[k]) : charLift.inkRights[k];
                            hasInk = true;
                        }
                    }
                    float inkLeft = x + minInk;
                    float inkRight = x + maxInk;
                    scale = WordEmphasisGeometry.fitCenteredScale(scale,
                            Math.max(0f, pivotX - inkLeft), Math.max(0f, inkRight - pivotX),
                            Math.max(0f, inkLeft - emphasisClipBounds.left),
                            Math.max(0f, emphasisClipBounds.right - inkRight));
                }
                int save = canvas.save();
                try {
                    canvas.translate(outwardOffset, -lift);
                    if (emphasis > CHAR_LIFT_FRAME_EPSILON) {
                        canvas.scale(scale, scale, pivotX, pivotY);
                    }
                    if (amount > 0f && amount < 1f) {
                        canvas.rotate(WordLyricRenderConstants.CHAR_LIFT_SUBPIXEL_TILT_DEGREES, x + widths[first], y);
                    }
                    // Blur an isolated source mask before applying the ink-cell clip.
                    if (layer == 1 && emphasisGlow > CHAR_LIFT_FRAME_EPSILON) {
                        float maskOverhangCap = Math.max(2f, activePaint.getTextSize() * 0.25f);
                        float leftMaskExpand = first == 0 ? maskOverhangCap
                                : Math.min(maskOverhangCap, Math.max(0f, x + widths[first] - left));
                        float rightMaskExpand = end == count ? maskOverhangCap
                                : Math.min(maskOverhangCap, Math.max(0f, right - (x + widths[end])));
                        drawWordEmphasisGlow(canvas, line, text, drawLine, boundaries[first], boundaries[end],
                                x, y, widths[first], widths[end] - widths[first],
                                leftMaskExpand, rightMaskExpand, emphasisGlow);
                    }
                    canvas.clipRect(left, 0f, right, canvas.getHeight());
                    if (layer == 2) {
                        drawProgressGlow(canvas, line, text, drawLine.start, drawLine.end,
                                x, y, segmentWidth, revealWidth);
                    } else if (layer == 1) {
                        drawRevealedText(canvas, text, drawLine.start, drawLine.end,
                                x, y, segmentWidth, revealWidth);
                    } else {
                        canvas.drawText(text, drawLine.start, drawLine.end, x, y, basePaint);
                    }
                } finally {
                    canvas.restoreToCount(save);
                }
                first = end;
            }
        } catch (RuntimeException error) {
            StructuredBridgeLog.warn(BridgeDebugArea.RENDERER, BridgeEvents.CHAR_LIFT_UNAVAILABLE,
                    "Syllable lift disabled until the next cache reset: " + error);
            charLiftUnavailable = true;
            charLift.lineActive = false;
            if (layer == 2) {
                drawProgressGlow(canvas, line, text, drawLine.start, drawLine.end, x, y, segmentWidth, revealWidth);
            } else if (layer == 1) {
                drawRevealedText(canvas, text, drawLine.start, drawLine.end, x, y, segmentWidth, revealWidth);
            } else {
                canvas.drawText(text, drawLine.start, drawLine.end, x, y, basePaint);
            }
        }
    }

    /**
     * Advance width from {@code drawLine.start} to every grapheme boundary
     * in the segment, measured with the same paint the reveal width uses.
     * Cached per segment: the boundary walk and the prefix measurements are
     * far too expensive to repeat every frame.
     */
    private float[] resolveGraphemePrefixWidths(
            WordLine line,
            String text,
            LyricDrawLine drawLine) {
        if (line == null || TextUtils.isEmpty(text) || drawLine.start >= drawLine.end) {
            return null;
        }
        int textSizeKey = Math.max(1, Math.round(inactivePaint.getTextSize() * 10f));
        Typeface typeface = inactivePaint.getTypeface();
        GraphemeLayoutCache target = null;
        for (GraphemeLayoutCache cache : graphemeLayoutCaches) {
            if (cache.matches(
                    line, text, drawLine.start, drawLine.end, textSizeKey, typeface)) {
                cache.lastUsed = ++graphemeCacheUseCounter;
                charLift.boundaries = cache.boundaries;
                charLift.inkLefts = cache.inkLefts;
                charLift.inkRights = cache.inkRights;
                charLift.hasPrecedingInk = cache.hasPrecedingInk;
                charLift.spacingSafe = cache.spacingSafe;
                return cache.prefixWidths;
            }
            if (target == null || cache.lastUsed < target.lastUsed) {
                target = cache;
            }
        }
        if (target == null) {
            return null;
        }
        int[] boundaries = CharLiftGeometry.graphemeBoundaries(
                text, drawLine.start, drawLine.end);
        if (boundaries.length < 2) {
            return null;
        }
        float[] prefixWidths = new float[boundaries.length];
        for (int i = 1; i < boundaries.length; i++) {
            prefixWidths[i] = inactivePaint.measureText(text, drawLine.start, boundaries[i]);
        }
        int glyphCount = boundaries.length - 1;
        float[] inkLefts = new float[glyphCount], inkRights = new float[glyphCount];
        boolean[] hasPrecedingInk = new boolean[glyphCount];
        boolean inkSeen = false;
        for (int i = 0; i < glyphCount; i++) {
            inactivePaint.getTextBounds(text, boundaries[i], boundaries[i + 1], emphasisInkBounds);
            inkLefts[i] = prefixWidths[i] + emphasisInkBounds.left;
            inkRights[i] = emphasisInkBounds.isEmpty() ? inkLefts[i]
                    : prefixWidths[i] + emphasisInkBounds.right;
            hasPrecedingInk[i] = inkSeen;
            inkSeen |= !emphasisInkBounds.isEmpty();
        }
        boolean spacingSafe = new java.text.Bidi(text.substring(drawLine.start, drawLine.end),
                java.text.Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).isLeftToRight();
        target.inkLefts = charLift.inkLefts = inkLefts;
        target.inkRights = charLift.inkRights = inkRights;
        target.hasPrecedingInk = charLift.hasPrecedingInk = hasPrecedingInk;
        target.spacingSafe = charLift.spacingSafe = spacingSafe;
        target.line = line;
        target.text = text;
        target.start = drawLine.start;
        target.end = drawLine.end;
        target.textSizeKey = textSizeKey;
        target.typeface = typeface;
        target.prefixWidths = prefixWidths;
        target.boundaries = boundaries;
        charLift.boundaries = boundaries;
        target.lastUsed = ++graphemeCacheUseCounter;
        return prefixWidths;
    }

    private float resolveSegmentRevealWidth(
            WordLyricModel model,
            WordLine line,
            String text,
            LyricDrawLine drawLine,
            WordRange activeWord,
            int wordIndex,
            long position) {
        int activeStart = Math.max(0, Math.min(activeWord.start, text.length()));
        int activeEnd = Math.max(activeStart, Math.min(activeWord.end, text.length()));
        int segmentActiveStart = Math.max(drawLine.start, activeStart);
        int segmentActiveEnd = Math.min(drawLine.end, activeEnd);
        if (segmentActiveStart >= segmentActiveEnd) {
            return drawLine.end <= activeStart
                    ? inactivePaint.measureText(text, drawLine.start, drawLine.end)
                    : 0f;
        }

        float activeWidth = inactivePaint.measureText(text, segmentActiveStart, segmentActiveEnd);
        float beforeActiveInSegment = inactivePaint.measureText(
                text,
                drawLine.start,
                segmentActiveStart);

        if (activeStart >= drawLine.start && activeEnd <= drawLine.end) {
            return beforeActiveInSegment
                    + activeWidth * resolveWordRevealProgress(model, line, wordIndex, position);
        }

        float totalActiveWidth = 0f;
        float activeWidthBeforeSegment = 0f;
        for (LyricDrawLine candidate : drawLines) {
            int start = Math.max(candidate.start, activeStart);
            int end = Math.min(candidate.end, activeEnd);
            if (start >= end) {
                continue;
            }
            float width = inactivePaint.measureText(text, start, end);
            if (candidate.end <= drawLine.start) {
                activeWidthBeforeSegment += width;
            }
            totalActiveWidth += width;
        }
        if (totalActiveWidth <= 0f) {
            return 0f;
        }

        float revealedActiveWidth =
                totalActiveWidth * resolveWordRevealProgress(model, line, wordIndex, position);
        float revealedInsideSegment = Math.max(
                0f,
                Math.min(activeWidth, revealedActiveWidth - activeWidthBeforeSegment));
        return beforeActiveInSegment + revealedInsideSegment;
    }

    private float resolveWordRevealProgress(
            WordLyricModel model,
            WordLine line,
            int wordIndex,
            long position) {
        if (line == null) {
            return 0f;
        }
        return WordLyricRenderSupport.wordRevealProgress(model, line, wordIndex, position);
    }

    private void drawProgressGlow(
            Canvas canvas,
            WordLine line,
            String text,
            int start,
            int end,
            float x,
            float y,
            float segmentWidth,
            float revealWidth) {
        drawProgressGlow(
                canvas,
                line,
                text,
                start,
                end,
                x,
                y,
                segmentWidth,
                revealWidth,
                activePaint);
    }

    private void drawProgressGlow(
            Canvas canvas,
            WordLine line,
            String text,
            int start,
            int end,
            float x,
            float y,
            float segmentWidth,
            float revealWidth,
            TextPaint progressPaint) {
        if (TextUtils.isEmpty(text) || start >= end || segmentWidth <= 0f || revealWidth <= 0f) {
            return;
        }

        float visibleWidth = Math.max(0f, Math.min(segmentWidth, revealWidth));
        if (visibleWidth <= 0f) {
            return;
        }

        float segmentLeft = x;
        float glowPad = Math.max(1f, progressPaint.getTextSize() * 0.22f);
        float featherWidth = Math.max(
                6f,
                progressPaint.getTextSize() * GLOW_FEATHER_WIDTH_FACTOR);
        LyricRevealFeatherPolicy.resolve(
                segmentLeft,
                segmentWidth,
                visibleWidth,
                featherWidth * 0.58f,
                featherWidth * 0.78f,
                glowPad,
                glowPad,
                glowFeatherBounds);
        if (!glowFeatherBounds.visible) {
            return;
        }
        int paintAlpha = (progressPaint.getColor() >>> 24) & 0xFF;
        if (progressPaint == activePaint) {
            paintAlpha = Math.round(paintAlpha * (1f - mainProgressAodAmount));
        }
        paintAlpha = Math.round(paintAlpha * dynamicGlowAlphaScale);
        if (paintAlpha <= 0) return;

        GlowSegmentCache glowCache = obtainGlowSegmentCache(
                line,
                text,
                start,
                end,
                segmentWidth,
                glowPad,
                progressPaint);
        if (glowCache == null || glowCache.bitmap == null) {
            return;
        }
        float bitmapLeft = x - glowCache.padding;
        float bitmapTop = y - glowCache.baseline;
        if (glowFeatherBounds.solid) {
            drawGlowBitmapBand(
                    canvas,
                    glowCache,
                    bitmapLeft,
                    bitmapTop,
                    glowFeatherBounds.clipLeft,
                    glowFeatherBounds.clipRight,
                    paintAlpha);
            return;
        }

        // Keep the bloom a little behind and in front of the actual reveal point. The
        // foreground text uses the same wide, soft transition, so this reads as one wet
        // highlight instead of two independently moving vertical edges.
        float solidEnd = Math.min(glowFeatherBounds.clipRight, glowFeatherBounds.featherStart);
        if (solidEnd > glowFeatherBounds.clipLeft) {
            drawGlowBitmapBand(
                    canvas,
                    glowCache,
                    bitmapLeft,
                    bitmapTop,
                    glowFeatherBounds.clipLeft,
                    solidEnd,
                    paintAlpha);
        }
        float featherClipLeft = Math.max(glowFeatherBounds.clipLeft, glowFeatherBounds.featherStart);
        float featherClipRight = Math.min(glowFeatherBounds.clipRight, glowFeatherBounds.featherEnd);
        if (featherClipRight > featherClipLeft) {
            if (canvas.isHardwareAccelerated()) {
                drawContinuousGlowFeather(
                        canvas,
                        glowCache,
                        bitmapLeft,
                        bitmapTop,
                        glowFeatherBounds.featherStart,
                        glowFeatherBounds.featherEnd,
                        featherClipLeft,
                        featherClipRight,
                        paintAlpha);
            } else {
                // Software canvases cannot reliably compose DST_IN through a saveLayer. Keep a
                // denser, eased fallback so they retain the same visual intent without seams.
                drawSoftwareGlowFeather(
                        canvas,
                        glowCache,
                        bitmapLeft,
                        bitmapTop,
                        glowFeatherBounds.featherStart,
                        glowFeatherBounds.featherEnd,
                        featherClipLeft,
                        featherClipRight,
                        paintAlpha);
            }
        }
        glowBitmapPaint.setAlpha(255);
    }

    private void drawContinuousGlowFeather(
            Canvas canvas,
            GlowSegmentCache glowCache,
            float bitmapLeft,
            float bitmapTop,
            float featherStart,
            float featherEnd,
            float featherClipLeft,
            float featherClipRight,
            int paintAlpha) {
        if (featherClipRight <= featherClipLeft || featherEnd <= featherStart || paintAlpha <= 0) {
            return;
        }
        int layerSave = canvas.saveLayer(
                featherClipLeft,
                0f,
                featherClipRight,
                canvas.getHeight(),
                null);
        try {
            drawGlowBitmapBand(
                    canvas,
                    glowCache,
                    bitmapLeft,
                    bitmapTop,
                    featherClipLeft,
                    featherClipRight,
                    paintAlpha);
            float featherSpan = Math.max(1f, featherEnd - featherStart);
            glowFeatherMaskShaderMatrix.setScale(featherSpan, 1f);
            glowFeatherMaskShaderMatrix.postTranslate(featherStart, 0f);
            glowFeatherMaskShader.setLocalMatrix(glowFeatherMaskShaderMatrix);
            glowFeatherMaskPaint.setShader(glowFeatherMaskShader);
            glowFeatherMaskPaint.setXfermode(glowFeatherMaskXfermode);
            canvas.drawRect(
                    featherClipLeft,
                    0f,
                    featherClipRight,
                    canvas.getHeight(),
                    glowFeatherMaskPaint);
        } finally {
            glowFeatherMaskPaint.setXfermode(null);
            glowFeatherMaskPaint.setShader(null);
            canvas.restoreToCount(layerSave);
        }
    }

    private void drawSoftwareGlowFeather(
            Canvas canvas,
            GlowSegmentCache glowCache,
            float bitmapLeft,
            float bitmapTop,
            float featherStart,
            float featherEnd,
            float featherClipLeft,
            float featherClipRight,
            int paintAlpha) {
        for (int band = 0; band < SOFTWARE_GLOW_FEATHER_BANDS; band++) {
            float startAmount = band / (float) SOFTWARE_GLOW_FEATHER_BANDS;
            float endAmount = (band + 1f) / SOFTWARE_GLOW_FEATHER_BANDS;
            float bandLeft = Math.max(
                    featherClipLeft,
                    featherStart + (featherEnd - featherStart) * startAmount);
            float bandRight = Math.min(
                    featherClipRight,
                    featherStart + (featherEnd - featherStart) * endAmount);
            if (bandRight <= bandLeft) {
                continue;
            }
            float alphaAmount = 1f - smootherStep(
                    (band + 0.5f) / SOFTWARE_GLOW_FEATHER_BANDS);
            drawGlowBitmapBand(
                    canvas,
                    glowCache,
                    bitmapLeft,
                    bitmapTop,
                    bandLeft,
                    bandRight,
                    Math.round(paintAlpha * alphaAmount));
        }
    }

    private void drawGlowBitmapBand(
            Canvas canvas,
            GlowSegmentCache glowCache,
            float bitmapLeft,
            float bitmapTop,
            float clipLeft,
            float clipRight,
            int alpha) {
        if (canvas == null
                || glowCache == null
                || glowCache.bitmap == null
                || clipRight <= clipLeft
                || alpha <= 0) {
            return;
        }
        glowBitmapPaint.setAlpha(Math.max(0, Math.min(255, alpha)));
        int save = canvas.save();
        try {
            canvas.clipRect(clipLeft, 0f, clipRight, canvas.getHeight());
            canvas.drawBitmap(glowCache.bitmap, bitmapLeft, bitmapTop, glowBitmapPaint);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    /** A glyph-local mask keeps the full shaping context, then lets the bloom extend beyond its cell. */
    private void drawWordEmphasisGlow(Canvas canvas, WordLine line, String text, LyricDrawLine row,
            int start, int end, float x, float y, float prefix, float advance,
            float leftExpand, float rightExpand, float amount) {
        if (!uiConfig.glowEnabled || uiConfig.glowIntensityPercent <= 0) return;
        if (dynamicGlowAlphaScale <= 0.005f) return;
        GlowSegmentCache cache = obtainEmphasisGlowCache(
                line, text, row, start, end, prefix, advance, leftExpand, rightExpand);
        if (cache == null || cache.bitmap == null) return;
        int alpha = Math.round(((activePaint.getColor() >>> 24) & 255)
                * WordEmphasisGeometry.EMPHASIS_GLOW_ALPHA * amount
                * (uiConfig.glowIntensityPercent / 100f)
                * dynamicGlowAlphaScale);
        glowBitmapPaint.setAlpha(Math.max(0, Math.min(255, alpha)));
        canvas.drawBitmap(cache.bitmap, x + prefix - cache.padding, y - cache.baseline, glowBitmapPaint);
    }

    private GlowSegmentCache obtainEmphasisGlowCache(WordLine line, String text, LyricDrawLine row,
            int start, int end, float prefix, float advance, float leftExpand, float rightExpand) {
        if (advance <= 0f || start >= end) return null;
        int sizeKey = Math.max(1, Math.round(activePaint.getTextSize() * 10f));
        int widthKey = Math.max(1, Math.round(advance * 10f));
        int radiusKey = Math.max(1, Math.round(charLift.emphasisGlowRadius * 10f));
        Typeface typeface = activePaint.getTypeface();
        GlowSegmentCache target = null;
        for (GlowSegmentCache cache : emphasisGlowSegmentCaches) {
            if (cache.matches(line, text, start, end, sizeKey, widthKey, typeface)
                    && cache.contextStart == row.start && cache.contextEnd == row.end
                    && cache.radiusKey == radiusKey) {
                cache.lastUsed = ++glowCacheUseCounter;
                return cache;
            }
            if (target == null || cache.lastUsed < target.lastUsed) target = cache;
        }
        if (target == null) return null;
        if (emphasisMaskFilter == null || emphasisMaskRadiusKey != radiusKey) {
            emphasisMaskFilter = new BlurMaskFilter(charLift.emphasisGlowRadius, BlurMaskFilter.Blur.NORMAL);
            emphasisMaskRadiusKey = radiusKey;
        }
        glowRasterPaint.set(activePaint);
        glowRasterPaint.setStyle(Paint.Style.FILL);
        glowRasterPaint.clearShadowLayer();
        glowRasterPaint.setShader(null);
        glowRasterPaint.setColorFilter(null);
        glowRasterPaint.setMaskFilter(null);
        glowRasterPaint.setColor(0xFFFFFFFF);
        glowRasterPaint.getFontMetrics(glowFontMetrics);
        float safeLeftExpand = Math.max(0f, leftExpand);
        float safeRightExpand = Math.max(0f, rightExpand);
        int extraMaskPad = (int) Math.ceil(Math.max(safeLeftExpand, safeRightExpand));
        int padding = Math.max(2, (int) Math.ceil(charLift.emphasisGlowRadius * 2.2f)) + extraMaskPad;
        float baseline = padding - LyricUiLayoutPolicy.outwardFontTop(glowFontMetrics.top);
        int width = Math.max(1, (int) Math.ceil(advance) + padding * 2 + 2);
        int height = Math.max(1, (int) LyricUiLayoutPolicy.fontOuterHeight(
                glowFontMetrics.top, glowFontMetrics.bottom) + padding * 2 + 2);
        target.ensureBitmap(width, height);
        target.ensureMaskBitmap(width, height);
        if (target.bitmap == null || target.maskBitmap == null) return null;
        target.bitmap.eraseColor(0);
        target.maskBitmap.eraseColor(0);
        int save = target.maskCanvas.save();
        try {
            target.maskCanvas.clipRect(
                    padding - safeLeftExpand,
                    0f,
                    padding + advance + safeRightExpand,
                    height);
            target.maskCanvas.drawText(text, row.start, row.end, padding - prefix, baseline, glowRasterPaint);
        } finally {
            target.maskCanvas.restoreToCount(save);
        }
        try {
            glowRasterPaint.setColor(palette.glowShadow);
            glowRasterPaint.setMaskFilter(emphasisMaskFilter);
            target.canvas.drawBitmap(target.maskBitmap, 0f, 0f, glowRasterPaint);
        } finally {
            glowRasterPaint.setMaskFilter(null);
        }
        target.line = line; target.text = text; target.typeface = typeface;
        target.start = start; target.end = end;
        target.contextStart = row.start; target.contextEnd = row.end; target.radiusKey = radiusKey;
        target.textSizeKey = sizeKey; target.widthKey = widthKey;
        target.padding = padding; target.baseline = baseline; target.lastUsed = ++glowCacheUseCounter;
        return target;
    }

    private GlowSegmentCache obtainGlowSegmentCache(
            WordLine line,
            String text,
            int start,
            int end,
            float segmentWidth,
            float glowPad,
            TextPaint progressPaint) {
        if (line == null || TextUtils.isEmpty(text) || start >= end) {
            return null;
        }
        int textSizeKey = Math.max(1, Math.round(progressPaint.getTextSize() * 10f));
        int widthKey = Math.max(1, Math.round(segmentWidth));
        Typeface typeface = progressPaint.getTypeface();
        GlowSegmentCache target = null;
        for (GlowSegmentCache cache : glowSegmentCaches) {
            if (cache.matches(line, text, start, end, textSizeKey, widthKey, typeface)) {
                cache.lastUsed = ++glowCacheUseCounter;
                return cache;
            }
            if (target == null || cache.lastUsed < target.lastUsed) {
                target = cache;
            }
        }
        if (target == null) {
            return null;
        }

        if (!uiConfig.glowEnabled || uiConfig.glowIntensityPercent <= 0) {
            return null;
        }
        float glowRadius = Math.max(
                2f,
                progressPaint.getTextSize()
                        * uiConfig.glowRadiusPercent
                        / 100f
                        * SETTLED_GLOW_RADIUS_FACTOR);
        int radiusKey = Math.max(1, Math.round(glowRadius * 10f));
        if (glowMaskFilter == null || glowMaskRadiusKey != radiusKey) {
            glowMaskFilter = new BlurMaskFilter(glowRadius, BlurMaskFilter.Blur.NORMAL);
            glowMaskRadiusKey = radiusKey;
        }
        int padding = Math.max(2, (int) Math.ceil(Math.max(glowPad, glowRadius * 2.2f)));
        glowRasterPaint.setTypeface(typeface);
        glowRasterPaint.setTextSize(progressPaint.getTextSize());
        glowRasterPaint.setStyle(Paint.Style.FILL);
        glowRasterPaint.clearShadowLayer();
        glowRasterPaint.setShader(null);
        glowRasterPaint.setColorFilter(null);
        glowRasterPaint.getFontMetrics(glowFontMetrics);
        float baseline = padding
                - LyricUiLayoutPolicy.outwardFontTop(glowFontMetrics.top);
        int requiredWidth = Math.max(1, (int) Math.ceil(segmentWidth) + padding * 2 + 2);
        int requiredHeight = Math.max(
                1,
                (int) LyricUiLayoutPolicy.fontOuterHeight(
                        glowFontMetrics.top,
                        glowFontMetrics.bottom)
                        + padding * 2
                        + 2);
        target.ensureBitmap(requiredWidth, requiredHeight);
        if (target.bitmap == null || target.canvas == null) {
            return null;
        }
        target.bitmap.eraseColor(0);
        int rasterSave = target.canvas.save();
        try {
            target.canvas.clipRect(0, 0, requiredWidth, requiredHeight);
            glowRasterPaint.setColor(scaleAlpha(
                    palette.glowShadow,
                    SETTLED_GLOW_ALPHA_FACTOR));
            glowRasterPaint.setMaskFilter(glowMaskFilter);
            target.canvas.drawText(text, start, end, padding, baseline, glowRasterPaint);
        } finally {
            glowRasterPaint.setMaskFilter(null);
            target.canvas.restoreToCount(rasterSave);
        }
        // The opaque active glyph is drawn immediately after this cached bloom. Do not add
        // a second unblurred fill underneath it: its anti-aliased edge is what made the
        // settled highlight look like it had a visible outline.

        target.line = line;
        target.text = text;
        target.start = start;
        target.end = end;
        target.textSizeKey = textSizeKey;
        target.widthKey = widthKey;
        target.typeface = typeface;
        target.padding = padding;
        target.baseline = baseline;
        target.lastUsed = ++glowCacheUseCounter;
        return target;
    }

    void clearGlowCache() {
        MAIN_ROW_GEOMETRY.clear();
        for (GlowSegmentCache cache : glowSegmentCaches) {
            cache.clear();
        }
        for (GlowSegmentCache cache : emphasisGlowSegmentCaches) {
            cache.clear();
        }
        for (GraphemeLayoutCache cache : graphemeLayoutCaches) {
            cache.clear();
        }
        charLift.reset();
        charLiftUnavailable = false;
        clearRenderableTranslationCache();
    }

    private void drawRevealedText(
            Canvas canvas,
            String text,
            int start,
            int end,
            float x,
            float y,
            float segmentWidth,
            float revealWidth) {
        if (mainProgressAodAmount > 0f) {
            drawWakeBlendedHighlight(canvas, text, start, end, x, y, segmentWidth, revealWidth);
            return;
        }
        drawRevealedText(
                canvas,
                text,
                start,
                end,
                x,
                y,
                segmentWidth,
                revealWidth,
                activePaint,
                activeFeatherPaint);
    }

    private void drawWakeBlendedHighlight(Canvas canvas, String text, int start, int end,
            float x, float y, float width, float reveal) {
        if (TextUtils.isEmpty(text) || start >= end || width <= 0f) return;
        float amount = mainProgressAodAmount;
        int originalColor = activePaint.getColor();
        if (amount >= 1f || reveal >= width) {
            canvas.drawText(text, start, end, x, y, activePaint);
            return;
        }
        if (reveal <= 0f) {
            activePaint.setColor(scaleAlpha(originalColor, amount));
        } else {
            // One highlighter mask, rather than two overlapping active layers:
            // sung ink stays bright, while unsung ink fades to its normal base.
            if (wakeHighlightShader == null || wakeShaderX != x || wakeShaderWidth != width
                    || wakeShaderReveal != reveal || wakeShaderAmount != amount
                    || wakeShaderColor != originalColor) {
                float feather = Math.max(1f, activePaint.getTextSize() * ACTIVE_FEATHER_WIDTH_FACTOR);
                float backFeather = feather * 0.65f;
                float frontFeather = feather * 0.85f;
                float overhangPad = Math.min(
                        Math.max(2f, activePaint.getTextSize() * 0.25f),
                        frontFeather * 0.5f);
                LyricRevealFeatherPolicy.resolve(
                        x,
                        width,
                        reveal,
                        backFeather,
                        frontFeather,
                        overhangPad,
                        overhangPad,
                        revealFeatherBounds);
                float from = revealFeatherBounds.featherStart;
                float to = revealFeatherBounds.featherEnd;
                int[] colors = new int[palette.activeFeatherColors.length];
                for (int i = 0; i < colors.length; i++) {
                    float wordMask = ((palette.activeFeatherColors[i] >>> 24) & 0xff) / 255f;
                    int alpha = Math.round(255f * LyricWakeTransitionPolicy.highlightAmount(wordMask, amount));
                    colors[i] = (originalColor & 0x00ffffff) | (alpha << 24);
                }
                wakeHighlightShader = new LinearGradient(from, 0f, to, 0f, colors,
                        new float[]{0f, 0.13f, 0.32f, 0.55f, 0.76f, 0.92f, 1f}, Shader.TileMode.CLAMP);
                wakeShaderX = x;
                wakeShaderWidth = width;
                wakeShaderReveal = reveal;
                wakeShaderAmount = amount;
                wakeShaderColor = originalColor;
            }
            activePaint.setShader(wakeHighlightShader);
        }
        try {
            canvas.drawText(text, start, end, x, y, activePaint);
        } finally {
            activePaint.setShader(null);
            activePaint.setColor(originalColor);
        }
    }

    private LinearGradient resolveActiveFeatherShader() {
        String primaryColor = effectivePrimaryColorHex();
        if (activeFeatherShader == null
                || !primaryColor.equals(activeFeatherPrimaryColor)) {
            activeFeatherShader = new LinearGradient(
                    0f,
                    0f,
                    1f,
                    0f,
                    palette.activeFeatherColors,
                    new float[]{0f, 0.13f, 0.32f, 0.55f, 0.76f, 0.92f, 1f},
                    Shader.TileMode.CLAMP);
            activeFeatherPrimaryColor = primaryColor;
        }
        return activeFeatherShader;
    }

    private void drawRevealedText(
            Canvas canvas,
            String text,
            int start,
            int end,
            float x,
            float y,
            float segmentWidth,
            float revealWidth,
            TextPaint revealPaint,
            TextPaint featherPaint) {
        if (TextUtils.isEmpty(text) || start >= end || segmentWidth <= 0f || revealWidth <= 0f) {
            return;
        }

        float featherWidth = Math.max(1f, revealPaint.getTextSize() * ACTIVE_FEATHER_WIDTH_FACTOR);
        float backFeather = featherWidth * 0.65f;
        float frontFeather = featherWidth * 0.85f;
        float overhangPad = Math.min(
                Math.max(2f, revealPaint.getTextSize() * 0.25f),
                frontFeather * 0.5f);
        LyricRevealFeatherPolicy.resolve(
                x,
                segmentWidth,
                revealWidth,
                backFeather,
                frontFeather,
                overhangPad,
                overhangPad,
                revealFeatherBounds);
        if (!revealFeatherBounds.visible) {
            return;
        }

        if (revealFeatherBounds.solid) {
            canvas.drawText(text, start, end, x, y, revealPaint);
            return;
        }

        float solidEnd = Math.min(revealFeatherBounds.clipRight, revealFeatherBounds.featherStart);
        if (solidEnd > revealFeatherBounds.clipLeft) {
            int solidSave = canvas.save();
            try {
                canvas.clipRect(revealFeatherBounds.clipLeft, 0f, solidEnd, canvas.getHeight());
                canvas.drawText(text, start, end, x, y, revealPaint);
            } finally {
                canvas.restoreToCount(solidSave);
            }
        }

        float featherClipLeft = Math.max(revealFeatherBounds.clipLeft, revealFeatherBounds.featherStart);
        float featherClipRight = Math.min(revealFeatherBounds.clipRight, revealFeatherBounds.featherEnd);
        if (featherClipRight <= featherClipLeft) {
            return;
        }

        float featherSpan = Math.max(1f, revealFeatherBounds.featherEnd - revealFeatherBounds.featherStart);
        activeFeatherShaderMatrix.setScale(featherSpan, 1f);
        activeFeatherShaderMatrix.postTranslate(revealFeatherBounds.featherStart, 0f);
        LinearGradient featherShader = resolveActiveFeatherShader();
        featherShader.setLocalMatrix(activeFeatherShaderMatrix);
        featherPaint.setAlpha((revealPaint.getColor() >>> 24) & 0xFF);
        featherPaint.setShader(featherShader);
        int featherSave = canvas.save();
        try {
            canvas.clipRect(featherClipLeft, 0f, featherClipRight, canvas.getHeight());
            canvas.drawText(text, start, end, x, y, featherPaint);
        } finally {
            canvas.restoreToCount(featherSave);
            featherPaint.setShader(null);
        }
    }

    private void buildDrawLines(
            WordLine line,
            String text,
            float availableWidth,
            boolean singleLine,
            boolean balanceUntranslatedText) {
        int textSizeKey = Math.max(1, Math.round(inactivePaint.getTextSize() * 10f));
        drawLayoutEngine.build(
                line,
                text,
                availableWidth,
                singleLine,
                balanceUntranslatedText,
                textSizeKey,
                inactivePaint.getTypeface());
    }

    private float secondaryWrappedLineGap(Context context, int count) {
        return count > 1 ? secondaryTextRatio() * LyricUiLayoutPolicy.addWrappedLineSpacing(
                OfficialLyricViewportSupport.dp(context, WRAPPED_LINE_BASE_GAP_DP),
                OfficialLyricViewportSupport.dp(context, LyricUiLayoutPolicy.wrappedLineSpacingTenthsDp(uiConfig) / 10f)) : 0f;
    }

    private float secondaryTextBlockHeight(TextView textView, WordLine line, float width) {
        if (line == null || TextUtils.isEmpty(line.text)) return 0f;
        secondaryGeometryPaint.set(inactivePaint);
        secondaryGeometryPaint.setTextSize(inactivePaint.getTextSize() * secondaryTextRatio());
        secondaryDrawLayoutEngine.build(line, line.text, width, false, false,
                Math.max(1, Math.round(secondaryGeometryPaint.getTextSize() * 10f)),
                secondaryGeometryPaint.getTypeface());
        int count = LyricUiLayoutPolicy.visibleMainLineCount(
                secondaryDrawLines.size(), visibleMainDrawLines(line));
        secondaryGeometryPaint.getFontMetrics(secondaryFontMetrics);
        return LyricUiLayoutPolicy.mainTextBlockHeight(
                secondaryFontMetrics.top, secondaryFontMetrics.ascent,
                secondaryFontMetrics.descent, secondaryFontMetrics.bottom,
                count, secondaryWrappedLineGap(textView.getContext(), count));
    }

    private static boolean isCompactLyricSlot(TextView textView, float availableHeight) {
        return availableHeight <= OfficialLyricViewportSupport.dp(textView.getContext(), 52f);
    }

    private void configurePaints(TextView textView, boolean untranslatedLayout) {
        Typeface typeface = resolveConfiguredTypeface(typefaceResolver.resolve(
                OfficialLyricViewportSupport.findContainingLyricsRecyclerView(textView), textView.getTypeface()));
        if (inactivePaint.getTypeface() != typeface
                || playedPaint.getTypeface() != typeface
                || activePaint.getTypeface() != typeface
                || activeGlowPaint.getTypeface() != typeface
                || activeFeatherPaint.getTypeface() != typeface
                || translationPaint.getTypeface() != typeface
                || translationActivePaint.getTypeface() != typeface
                || translationFeatherPaint.getTypeface() != typeface) {
            inactivePaint.setTypeface(typeface);
            playedPaint.setTypeface(typeface);
            activePaint.setTypeface(typeface);
            activeGlowPaint.setTypeface(typeface);
            activeFeatherPaint.setTypeface(typeface);
            translationPaint.setTypeface(typeface);
            translationActivePaint.setTypeface(typeface);
            translationFeatherPaint.setTypeface(typeface);
        }
        // Always plan at the configured full-size typography. Native focus changes
        // own the View transform, never the glyph metrics or wrapped-line breaks.
        float textSize = OfficialLyricViewportSupport.sp(textView.getContext(),
                LyricUiLayoutPolicy.mainTextSizeSp(uiConfig, untranslatedLayout));
        float translationRatio = uiConfig.translationFontRatioPercent / 100f;
        if (LyricPaintState.needsTextSizeSync(
                textSize,
                translationRatio,
                inactivePaint.getTextSize(),
                playedPaint.getTextSize(),
                activePaint.getTextSize(),
                activeGlowPaint.getTextSize(),
                activeFeatherPaint.getTextSize(),
                translationPaint.getTextSize(),
                translationActivePaint.getTextSize(),
                translationFeatherPaint.getTextSize())) {
            setTextSize(textSize);
        }
        // Reveal drawing clears these after use. Reset only the two paints that can carry
        // a transient shader so an interrupted draw cannot leak it into the next frame.
        activeFeatherPaint.setShader(null);
        translationFeatherPaint.setShader(null);
    }

    private void setTextSize(float size) {
        inactivePaint.setTextSize(size);
        playedPaint.setTextSize(size);
        activePaint.setTextSize(size);
        activeGlowPaint.setTextSize(size);
        activeFeatherPaint.setTextSize(size);
        float translationRatio = uiConfig.translationFontRatioPercent / 100f;
        translationPaint.setTextSize(size * translationRatio);
        translationActivePaint.setTextSize(size * translationRatio);
        translationFeatherPaint.setTextSize(size * translationRatio);
    }

    private float resolveTextX(TextView textView, float measuredWidth, float availableWidth) {
        float left = textView.getPaddingLeft();
        if (measuredWidth > availableWidth) {
            long now = lyricAnimationTimeMillis();
            if (host.isVerboseDiagnosticsEnabled()
                    && now - lastOverflowStartLogAt >= 3_000L) {
                lastOverflowStartLogAt = now;
                StructuredBridgeLog.info(
                        BridgeDebugArea.RENDERER,
                        BridgeEvents.RENDER_STATE_CHANGED,
                        "Wide lyric uses logical-start overflow policy"
                                + " | alignment=" + uiConfig.alignment
                                + ", measuredWidth=" + measuredWidth
                                + ", availableWidth=" + availableWidth
                                + ", layoutDirection=" + textView.getLayoutDirection());
            }
            return textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                    ? left + availableWidth - measuredWidth
                    : left;
        }
        boolean rtl = textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        if (drawingAlignment == LyricUiConfig.ALIGN_CENTER) {
            return left + (availableWidth - measuredWidth) / 2f;
        }
        if (drawingAlignment == LyricUiConfig.ALIGN_END) {
            return rtl ? left : left + availableWidth - measuredWidth;
        }
        return rtl ? left + availableWidth - measuredWidth : left;
    }

    private float resolveTextX(
            TextView textView,
            String text,
            int start,
            int end,
            TextPaint paint,
            float measuredWidth,
            float availableWidth) {
        float mathematicalX = resolveTextX(textView, measuredWidth, availableWidth);
        if (drawingAlignment != LyricUiConfig.ALIGN_CENTER
                || measuredWidth > availableWidth
                || paint == null
                || TextUtils.isEmpty(text)) {
            return mathematicalX;
        }
        int safeStart = Math.max(0, Math.min(start, text.length()));
        int safeEnd = Math.max(safeStart, Math.min(end, text.length()));
        if (safeStart >= safeEnd) {
            return mathematicalX;
        }
        opticalTextBounds.setEmpty();
        paint.getTextBounds(text, safeStart, safeEnd, opticalTextBounds);
        if (opticalTextBounds.isEmpty()) {
            return mathematicalX;
        }
        return LyricUiLayoutPolicy.opticallyCenteredBaselineX(
                textView.getPaddingLeft(),
                availableWidth,
                opticalTextBounds.left,
                opticalTextBounds.right);
    }

    private void configureGeometryPaints(TextView textView, boolean untranslatedLayout) {
        Typeface typeface = resolveConfiguredTypeface(typefaceResolver.resolve(
                OfficialLyricViewportSupport.findContainingLyricsRecyclerView(textView), textView.getTypeface()));
        inactivePaint.setTypeface(typeface);
        translationPaint.setTypeface(typeface);
        float mainSize = OfficialLyricViewportSupport.sp(
                textView.getContext(),
                LyricUiLayoutPolicy.mainTextSizeSp(uiConfig, untranslatedLayout));
        inactivePaint.setTextSize(mainSize);
        translationPaint.setTextSize(
                mainSize * uiConfig.translationFontRatioPercent / 100f);
    }

    private Typeface resolveConfiguredTypeface(Typeface officialTypeface) {
        if (fontChoice == LyricAppearanceSettings.APPLE) officialTypeface = AppleLyricTypeface.resolve(true);
        int weight = uiConfig.fontWeight;
        if (configuredTypefaceCached
                && configuredTypefaceSource == officialTypeface
                && configuredTypefaceWeight == weight) {
            return configuredTypeface;
        }
        Typeface resolved;
        if (weight == LyricUiConfig.WEIGHT_SYSTEM) {
            resolved = officialTypeface;
        } else if (weight == LyricUiConfig.WEIGHT_BOLD) {
            resolved = Typeface.create(officialTypeface, Typeface.BOLD);
        } else if (weight == LyricUiConfig.WEIGHT_MEDIUM && Build.VERSION.SDK_INT >= 28) {
            resolved = Typeface.create(officialTypeface, 500, false);
        } else {
            resolved = Typeface.create(officialTypeface, Typeface.NORMAL);
        }
        configuredTypefaceSource = officialTypeface;
        configuredTypefaceWeight = weight;
        configuredTypeface = resolved;
        configuredTypefaceCached = true;
        return resolved;
    }

    private void applyFade(float fade) {
        applyFade(fade, 0f);
    }

    private void applyFade(float fade, float focusAmount) {
        float resolvedFade = fade * drawBaseFade;
        float amount = Math.max(0f, Math.min(1f, focusAmount));
        int inactiveColor = palette.inactive;
        int focusedColor = palette.focusedInactive;
        int activeColor = palette.active;
        int playedColor = palette.played;
        int glowFill = palette.glowFill;
        inactivePaint.setColor(scaleAlpha(blendColor(inactiveColor, focusedColor, amount), resolvedFade));
        playedPaint.setColor(scaleAlpha(playedColor, resolvedFade));
        activePaint.setColor(scaleAlpha(activeColor, resolvedFade * rowWakeActivation));
        activeGlowPaint.setColor(scaleAlpha(glowFill, resolvedFade * rowWakeActivation * dynamicGlowAlphaScale));
        activeFeatherPaint.setColor(scaleAlpha(activeColor, resolvedFade * rowWakeActivation));
        translationPaint.setColor(scaleAlpha(blendColor(inactiveColor, focusedColor, amount), resolvedFade));
        translationActivePaint.setColor(scaleAlpha(activeColor, resolvedFade));
        translationFeatherPaint.setColor(scaleAlpha(activeColor, resolvedFade));
    }

    private static int blendColor(int fromColor, int toColor, float amount) {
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

    private static int scaleAlpha(int color, float scale) {
        int alpha = Math.round(((color >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, scale)));
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static final class GlowSegmentCache {
        Bitmap bitmap;
        Canvas canvas;
        Bitmap maskBitmap;
        Canvas maskCanvas;
        int contextStart, contextEnd, radiusKey;
        WordLine line;
        String text;
        Typeface typeface;
        int start;
        int end;
        int textSizeKey;
        int widthKey;
        int padding;
        float baseline;
        long lastUsed;

        boolean matches(
                WordLine candidateLine,
                String candidateText,
                int candidateStart,
                int candidateEnd,
                int candidateTextSizeKey,
                int candidateWidthKey,
                Typeface candidateTypeface) {
            return bitmap != null
                    && !bitmap.isRecycled()
                    && line == candidateLine
                    && TextUtils.equals(text, candidateText)
                    && start == candidateStart
                    && end == candidateEnd
                    && textSizeKey == candidateTextSizeKey
                    && widthKey == candidateWidthKey
                    && typeface == candidateTypeface;
        }

        void ensureBitmap(int width, int height) {
            boolean replace = bitmap == null
                    || bitmap.isRecycled()
                    || bitmap.getWidth() < width
                    || bitmap.getHeight() < height;
            if (!replace) {
                return;
            }
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            canvas = new Canvas(bitmap);
        }

        void ensureMaskBitmap(int width, int height) {
            if (maskBitmap == null || maskBitmap.isRecycled()
                    || maskBitmap.getWidth() < width || maskBitmap.getHeight() < height) {
                maskBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
                maskCanvas = new Canvas(maskBitmap);
            }
        }

        void clear() {
            line = null;
            text = null;
            typeface = null;
            contextStart = contextEnd = radiusKey = -1;
            lastUsed = 0L;
        }
    }

    /** Per-draw scratch; persistent spring state belongs to WordLine. */
    private static final class CharLiftState {
        boolean lineActive;
        WordLine line;
        SyllableLiftMotion motion;
        WordEmphasisMotion emphasis;
        float emphasisStrength;
        float emphasisGlowRadius;
        float maxLift;
        float[] prefixWidths;
        int[] boundaries;
        float[] inkLefts, inkRights;
        boolean[] hasPrecedingInk;
        boolean spacingSafe;
        void reset() {
            lineActive = false;
            line = null;
            motion = null;
            emphasis = null;
            emphasisStrength = 0f;
            emphasisGlowRadius = 0f;
            maxLift = 0f;
            prefixWidths = null;
            boundaries = null;
            inkLefts = inkRights = null;
            hasPrecedingInk = null;
            spacingSafe = false;
        }
    }

    private static final class GraphemeLayoutCache {
        WordLine line;
        String text;
        Typeface typeface;
        int start;
        int end;
        int textSizeKey;
        float[] prefixWidths;
        float[] inkLefts, inkRights;
        boolean[] hasPrecedingInk;
        boolean spacingSafe;
        int[] boundaries;
        long lastUsed;

        boolean matches(
                WordLine candidateLine,
                String candidateText,
                int candidateStart,
                int candidateEnd,
                int candidateTextSizeKey,
                Typeface candidateTypeface) {
            return prefixWidths != null
                    && line == candidateLine
                    && TextUtils.equals(text, candidateText)
                    && start == candidateStart
                    && end == candidateEnd
                    && textSizeKey == candidateTextSizeKey
                    && typeface == candidateTypeface;
        }

        void clear() {
            line = null;
            text = null;
            typeface = null;
            prefixWidths = null;
            boundaries = null;
            inkLefts = inkRights = null;
            hasPrecedingInk = null;
            spacingSafe = false;
            lastUsed = 0L;
        }
    }

    private static final class LyricGroupDrawContext {
        float romanizationHeight, secondaryRomanizationHeight;
        WordLyricModel model;
        WordLine line;
        String text;
        String renderableTranslation;
        WordRange activeWord;
        WordRange glowActiveWord;
        LyricWrappedWindowMotion.Sample lineWindow;
        long position;
        long glowPosition;
        long auxiliaryPosition;
        float auxiliaryHighlight;
        float auxiliaryProgress;
        boolean activeLine;
        boolean liftSelected;
        boolean lineAlreadySung;
        boolean drawProgress;
        boolean hasTranslation;
        int wordIndex;
        int glowWordIndex;
        int visibleMainLineCount;
        float availableWidth;
        float focusAmount;
        float fullLineOverlayAmount;
        float baseTop;
        float top;
        boolean secondaryAboveMain;
        float mainHeight;
        float y;
        float lineHeight;
        float lineGap;
        float translationGap;
        float translationMetricsTop;
        float translationAmount;
        float translationHeight;
        float secondaryAmount;
        float secondaryGap;
        float secondaryHeight;
        int secondaryLineCount;
        float secondaryMetricsTop;
        float secondaryLineHeight;
        float secondaryLineGap;
        float secondaryTranslationAmount;
        float secondaryTranslationHeight;
        float secondaryTranslationGap;
        float secondaryTranslationMetricsTop;
    }

}
