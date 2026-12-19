package com.naivety.zhicolor.bridge;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityManager;

import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugArea;
import com.naivety.zhicolor.bridge.diagnostics.BridgeEvents;
import com.naivety.zhicolor.bridge.diagnostics.StructuredBridgeLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Coordinates ColorOS 17 lockscreen playback-card auto-hide and lyrics viewport expansion
 * inside SystemUI using weak view references, reversible property snapshots, and Apple's
 * dual-spring physics from {@link LockscreenImmersiveControlsPolicy}.
 */
final class LockscreenImmersiveControlsController {
    private static final String NOTIFICATION_CARD_NAME = "MP_Notification";
    private static final String STATUS_BAR_CARD_NAME = "MP_StatusBar";
    private static final String CUSTOM_ROW_CLASS =
            "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow";
    private static final String CARD_PAGE_ROOT_CLASS =
            "com.oplus.systemui.plugins.shared.template.section.media.MediaPlayerCardPageRootView";
    private static final String IMMERSIVE_BG_CONTAINER_CLASS =
            "com.oplus.systemui.notification.lockscreen.immersive.OplusImmersiveBgContainer";
    private static final int CARD_TYPE_IMMERSIVE_MEDIA = 2;
    private static final double MAX_FRAME_DT_SEC = 0.05;
    private static final long[] POST_WAKE_SETTLE_DELAYS_MS = new long[]{ 150L, 450L, 850L };
    private static final long[] SILENT_RESTORE_CHECK_DELAYS_MS = new long[]{ 80L, 180L, 320L, 550L };
    private static final Object MISSING_MEMBER = new Object();

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LockscreenImmersiveControlsPolicy.StateMachine stateMachine =
            new LockscreenImmersiveControlsPolicy.StateMachine();
    private final LockscreenImmersiveControlsPolicy.Spring1D layoutSpring =
            new LockscreenImmersiveControlsPolicy.Spring1D(0.0);
    private final LockscreenImmersiveControlsPolicy.Spring1D opacitySpring =
            new LockscreenImmersiveControlsPolicy.Spring1D(1.0);

    private final WeakHashMap<ViewGroup, CardVisualRecord> cardRecords = new WeakHashMap<>();
    private final WeakHashMap<View, ShortcutVisualRecord> shortcutRecords = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, BgContainerRecord> bgContainers = new WeakHashMap<>();
    private final WeakHashMap<View, WeakReference<ViewGroup>> recyclerToBgContainer =
            new WeakHashMap<>();

    private final WeakHashMap<Class<?>, Object> ambientStateFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> clockBottomFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> cardBottomMarginFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> entriesMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> showingEntryMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> cardTypeFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> entryViewMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> entryStackViewMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> contentHeightMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getStartButtonMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getEndButtonMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> findStartButtonMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> findEndButtonMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getBottomAreaControllerMethodCache =
            new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getMBackgroundNormalMethodCache =
            new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getExtMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getViewBlurProxyMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getBlurAmountMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> setBlurAmountMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getBlurTypeMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> blurTypeFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> setDrawableAlphaMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> mDrawableAlphaFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> currentTranslationYFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getViewStateMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> viewStateAlphaFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> viewStateYTranslationFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> viewStateScaleXFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> viewStateScaleYFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> viewStateHiddenFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> viewStateGoneFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> expandableViewExFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> expandableViewExGetViewMethodCache =
            new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> resetTouchScaleMethodCache = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> pendingSettledBlurSync = new WeakHashMap<>();
    private int nextSettledBlurSyncGeneration;
    private int managedCardWriteDepth;
    private boolean lastRequestedExtraEndpointReached;
    private volatile boolean anyCurtainClipActive;

    private final int[] scratchLocation = new int[2];
    private final Rect scratchRect = new Rect();

    private boolean choreographerPosted;
    private long lastFrameNanos;
    private boolean lastLayoutSpringActive;
    private long revealStartedAtMs = -1L;
    private float lastNotifiedRevealButtonAlpha = -1f;
    private boolean revealingTransition;
    private boolean lastPublishedHiddenState;
    private boolean pointerDownActive;
    private boolean pendingSilentRestore;
    private boolean pendingSilentRestoreShortcuts;
    private long silentRestoreStartedAtMs = -1L;
    private boolean trackingHiddenCardTap;
    private float hiddenTapDownRawX;
    private float hiddenTapDownRawY;
    private int cachedTouchSlopPx = -1;
    private int cachedStartButtonId;
    private int cachedEndButtonId;
    private volatile boolean lastKnownTimedLyrics;
    private volatile boolean lastKnownPlaying;
    private WeakReference<Context> appContextRef = new WeakReference<>(null);
    private WeakReference<ViewGroup> statusBarCardRef = new WeakReference<>(null);
    private WeakReference<ViewGroup> bottomAreaViewRef = new WeakReference<>(null);
    private WeakReference<Object> bottomAreaControllerRef = new WeakReference<>(null);
    private WeakReference<Object> styleBaseUIControllerRef = new WeakReference<>(null);
    interface NotificationCapsuleImmersiveBridge {
        void onImmersiveCurtainStateChanged(
                boolean hideEnabled,
                boolean hiddenOrAnimating,
                boolean controlsHidden,
                boolean pendingSilentRestore,
                boolean settled,
                boolean revealing,
                double opacityTarget,
                float visualOpacity,
                float curtainTranslationYPx,
                double layoutProgress);

        boolean isPointInsideHiddenCapsuleArea(float rawX, float rawY);

        boolean shouldReserveImmersiveBottomSpace();
    }

    private NotificationCapsuleImmersiveBridge notificationCapsuleBridge;
    private Runnable revealVisualTickCallback;
    private Runnable postWakeReconcileCallback;
    private Runnable layoutSettledCallback;
    private Runnable maxExpandChangedCallback;
    private Runnable prepareBeforeExpandCallback;
    private Consumer<View> curtainVisualBoundsChangedCallback;

    private final Runnable idleTimerRunnable = () -> {
        long now = SystemClock.elapsedRealtime();
        applyTransition(stateMachine.onIdleTimerFired(now), now);
    };

    private final Runnable postWakeSettleRunnable = () -> {
        Runnable reconcile = postWakeReconcileCallback;
        if (reconcile != null) {
            try {
                reconcile.run();
            } catch (Throwable ignored) {
            }
        }
        if (stateMachine.areControlsHidden()) {
            enforceCurrentVisualOnAllTargets();
            requestBgContainersLayoutIfChanged(true);
        }
    };

    private final Runnable silentRestoreCheckRunnable = () -> {
        if (!pendingSilentRestore) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long elapsed = silentRestoreStartedAtMs > 0L ? Math.max(0L, now - silentRestoreStartedAtMs) : 550L;
        tryFlushPendingSilentRestore(elapsed >= 500L);
    };

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            choreographerPosted = false;
            stepAnimations(frameTimeNanos);
        }
    };

    private static final class BgContainerRecord {
        final WeakReference<ViewGroup> containerRef;
        WeakReference<View> entryViewRef = new WeakReference<>(null);
        WeakReference<ViewGroup> stackRowRef = new WeakReference<>(null);
        WeakReference<View> cachedLyricsRecyclerRef = new WeakReference<>(null);
        boolean recyclerCacheDirty = true;
        int lastBaseHeightPx;
        int lastCardHeightPx;
        int lastMaxExpandPx;
        int layoutExtraBottomPx;
        int visibleExtraBottomPx;
        boolean curtainTrimActive;
        boolean curtainTrimApplied;
        boolean pendingReleaseClipAfterLayout;
        int curtainAppliedTrimPx;
        final List<WeakReference<View>> curtainChain = new ArrayList<>(8);
        Rect[] curtainClipRects;
        int lastCurtainBlurSyncExtraPx = -1;
        long lastCurtainBlurSyncMs;
        ViewTreeObserver.OnPreDrawListener curtainPreDrawGuard;
        long lastTargetRefreshMs;

        BgContainerRecord(ViewGroup container) {
            this.containerRef = new WeakReference<>(container);
        }
    }

    private final class CardVisualRecord {
        final WeakReference<ViewGroup> cardRef;
        final WeakHashMap<View, Integer> childVisibilities = new WeakHashMap<>();
        WeakReference<View> backgroundViewRef = new WeakReference<>(null);
        WeakReference<Object> blurProxyRef = new WeakReference<>(null);
        boolean dirty;
        boolean savedClickable;
        float baseAlpha = 1f;
        float baseTranslationY;
        float baseScaleX = 1f;
        float baseScaleY = 1f;
        float basePivotX;
        float basePivotY;
        float savedElevation;
        float savedTranslationZ;
        int savedDrawableAlpha = 255;
        float savedBlurAmount;
        boolean separateBlurProxyFade = true;
        boolean scaleModified;
        boolean pivotModified;
        float lastAppliedAlpha = Float.NaN;
        float lastAppliedTranslationY = Float.NaN;
        float lastAppliedScaleX = Float.NaN;
        float lastAppliedScaleY = Float.NaN;
        float lastAppliedDeltaY;
        float lastAppliedBlurAmount = Float.NaN;
        int lastAppliedDrawableAlpha = -1;
        ViewTreeObserver.OnPreDrawListener preDrawGuard;

        CardVisualRecord(ViewGroup card) {
            this.cardRef = new WeakReference<>(card);
        }

        void ensureCaptured(ViewGroup card) {
            if (!dirty) {
                dirty = true;
                savedClickable = card.isClickable();
                savedElevation = card.getElevation();
                savedTranslationZ = card.getTranslationZ();
                SystemUiCardState vs = readSystemUiCardState(card);
                float currentAlpha = card.getAlpha();
                if (vs.hasState && Float.isFinite(vs.alpha)) {
                    baseAlpha = (vs.alpha <= 0.01f
                            && card.getVisibility() == View.VISIBLE
                            && Float.isFinite(currentAlpha)
                            && currentAlpha > 0.01f)
                            ? currentAlpha
                            : LockscreenImmersiveControlsPolicy.clamp01(vs.alpha);
                } else {
                    baseAlpha = (card.getVisibility() == View.VISIBLE
                            && (!Float.isFinite(currentAlpha) || currentAlpha <= 0.01f))
                            ? 1f : currentAlpha;
                }
                baseTranslationY = (vs.hasState && Float.isFinite(vs.yTranslation))
                        ? vs.yTranslation : card.getTranslationY();
                baseScaleX = (vs.hasState && Float.isFinite(vs.scaleX) && vs.scaleX > 0.1f)
                        ? vs.scaleX : card.getScaleX();
                baseScaleY = (vs.hasState && Float.isFinite(vs.scaleY) && vs.scaleY > 0.1f)
                        ? vs.scaleY : card.getScaleY();
                basePivotX = card.getPivotX();
                basePivotY = card.getPivotY();
                scaleModified = false;
                pivotModified = false;
                lastAppliedAlpha = Float.NaN;
                lastAppliedTranslationY = Float.NaN;
                lastAppliedScaleX = Float.NaN;
                lastAppliedScaleY = Float.NaN;
                lastAppliedDeltaY = 0f;
                resetCardTouchScaleIfNeeded(card);
                captureBackgroundAccess(card);
            } else if (backgroundViewRef.get() == null) {
                captureBackgroundAccess(card);
            }
            int count = card.getChildCount();
            for (int i = 0; i < count; i++) {
                View child = card.getChildAt(i);
                if (child != null && !childVisibilities.containsKey(child)) {
                    childVisibilities.put(child, child.getVisibility());
                }
            }
            ensurePreDrawGuard(card);
        }

        private void captureBackgroundAccess(ViewGroup card) {
            View bgView = null;
            Object rawBg = invokeNoArgCached(
                    card, getMBackgroundNormalMethodCache, "getMBackgroundNormal");
            if (rawBg instanceof View) {
                bgView = (View) rawBg;
            } else {
                int count = card.getChildCount();
                for (int i = 0; i < count; i++) {
                    View child = card.getChildAt(i);
                    if (child != null && child.getClass().getSimpleName()
                            .contains("NotificationBackgroundView")) {
                        bgView = child;
                        break;
                    }
                }
            }
            backgroundViewRef = new WeakReference<>(bgView);
            blurProxyRef = new WeakReference<>(null);
            savedDrawableAlpha = 255;
            savedBlurAmount = 0f;
            separateBlurProxyFade = false;
            lastAppliedDrawableAlpha = -1;
            lastAppliedBlurAmount = Float.NaN;
            if (bgView == null) {
                return;
            }
            int alpha = readIntField(bgView, mDrawableAlphaFieldCache, "mDrawableAlpha", 255);
            savedDrawableAlpha = Math.max(0, Math.min(255, alpha));
            Object ext = invokeNoArgCached(bgView, getExtMethodCache, "getExt");
            Object proxySource = ext != null ? ext : bgView;
            Object blurProxy = invokeNoArgCached(
                    proxySource, getViewBlurProxyMethodCache, "getViewBlurProxy");
            if (blurProxy != null) {
                blurProxyRef = new WeakReference<>(blurProxy);
                Object blurType = invokeNoArgCached(
                        blurProxy, getBlurTypeMethodCache, "getBlurType");
                if (blurType == null) {
                    blurType = readObjectField(blurProxy, blurTypeFieldCache, "blurType");
                }
                Class<?> proxyClass = blurProxy.getClass();
                boolean hasBlurTypeApi = blurType != null
                        || (getBlurTypeMethodCache.get(proxyClass) != MISSING_MEMBER)
                        || (blurTypeFieldCache.get(proxyClass) != MISSING_MEMBER);
                String blurTypeClassName = blurType != null ? blurType.getClass().getName() : null;
                separateBlurProxyFade = LockscreenImmersiveControlsPolicy.requiresSeparateBlurProxyFade(
                        blurTypeClassName, hasBlurTypeApi);
                float blurAmount = invokeFloatNoArgCached(
                        blurProxy, getBlurAmountMethodCache, "getBlurAmount", 0f);
                if (Float.isFinite(blurAmount) && blurAmount > 0.01f) {
                    savedBlurAmount = blurAmount;
                }
            }
        }

        private void syncBaseFromSystemUi(ViewGroup card, Object explicitViewState) {
            SystemUiCardState vs = explicitViewState != null
                    ? readSystemUiCardStateFromViewState(explicitViewState)
                    : readSystemUiCardState(card);
            if (vs.hasState) {
                if (Float.isFinite(vs.alpha)) {
                    baseAlpha = LockscreenImmersiveControlsPolicy.clamp01(vs.alpha);
                } else {
                    baseAlpha = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                            card.getAlpha(), baseAlpha, lastAppliedAlpha, 0.01f);
                }
                if (Float.isFinite(vs.yTranslation)
                        && (explicitViewState != null
                        || Float.isNaN(lastAppliedTranslationY)
                        || Math.abs(card.getTranslationY() - lastAppliedTranslationY) <= 0.5f)) {
                    baseTranslationY = vs.yTranslation;
                } else {
                    baseTranslationY = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                            card.getTranslationY(), baseTranslationY, lastAppliedTranslationY, 0.5f);
                }
                if (Float.isFinite(vs.scaleX) && vs.scaleX > 0.1f) {
                    baseScaleX = vs.scaleX;
                } else if (card.getScaleX() > 0.1f) {
                    baseScaleX = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                            card.getScaleX(), baseScaleX, lastAppliedScaleX, 0.005f);
                }
                if (Float.isFinite(vs.scaleY) && vs.scaleY > 0.1f) {
                    baseScaleY = vs.scaleY;
                } else if (card.getScaleY() > 0.1f) {
                    baseScaleY = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                            card.getScaleY(), baseScaleY, lastAppliedScaleY, 0.005f);
                }
            } else {
                baseAlpha = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                        card.getAlpha(), baseAlpha, lastAppliedAlpha, 0.01f);
                baseTranslationY = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                        card.getTranslationY(), baseTranslationY, lastAppliedTranslationY, 0.5f);
                if (card.getScaleX() > 0.1f) {
                    baseScaleX = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                            card.getScaleX(), baseScaleX, lastAppliedScaleX, 0.005f);
                }
                if (card.getScaleY() > 0.1f) {
                    baseScaleY = LockscreenImmersiveControlsPolicy.resolveTrackedBaseValue(
                            card.getScaleY(), baseScaleY, lastAppliedScaleY, 0.005f);
                }
            }
        }

        void applyVisual(
                float visualOpacity,
                float blurFraction,
                float translationYPx,
                float scale,
                boolean hitBlocked,
                boolean childrenVisible,
                boolean forceExactPosition) {
            ViewGroup card = cardRef.get();
            if (card == null) {
                return;
            }
            ensureCaptured(card);
            syncBaseFromSystemUi(card, null);

            float desiredAlpha = LockscreenImmersiveControlsPolicy.resolveCardAppliedAlpha(
                    baseAlpha,
                    visualOpacity,
                    opacitySpring.target(),
                    revealingTransition,
                    separateBlurProxyFade);
            float desiredTranslationY = baseTranslationY + translationYPx;
            float desiredScaleX = baseScaleX * scale;
            float desiredScaleY = baseScaleY * scale;

            managedCardWriteDepth++;
            try {
                boolean atAlphaEndpoint = desiredAlpha <= 0.001f
                        || desiredAlpha >= 0.999f
                        || Math.abs(desiredAlpha - baseAlpha) <= 0.001f;
                if (atAlphaEndpoint
                        ? Float.compare(card.getAlpha(), desiredAlpha) != 0
                        : Math.abs(card.getAlpha() - desiredAlpha) > 0.0005f) {
                    card.setAlpha(desiredAlpha);
                }
                if (Math.abs(scale - 1f) > 0.0005f) {
                    float cardWidth = card.getWidth();
                    float cardHeight = card.getHeight();
                    if (cardWidth > 0f && cardHeight > 0f) {
                        float pivotX = cardWidth * 0.5f;
                        float pivotY = cardHeight * LockscreenImmersiveControlsPolicy.CARD_PIVOT_Y_FRACTION;
                        if (Float.compare(card.getPivotX(), pivotX) != 0) {
                            card.setPivotX(pivotX);
                        }
                        if (Float.compare(card.getPivotY(), pivotY) != 0) {
                            card.setPivotY(pivotY);
                        }
                        pivotModified = true;
                    }
                    boolean atScaleXEndpoint = Math.abs(desiredScaleX - baseScaleX) <= 0.001f
                            || Math.abs(desiredScaleX - 1f) <= 0.001f;
                    if (atScaleXEndpoint
                            ? Float.compare(card.getScaleX(), desiredScaleX) != 0
                            : Math.abs(card.getScaleX() - desiredScaleX) > 0.0005f) {
                        card.setScaleX(desiredScaleX);
                    }
                    boolean atScaleYEndpoint = Math.abs(desiredScaleY - baseScaleY) <= 0.001f
                            || Math.abs(desiredScaleY - 1f) <= 0.001f;
                    if (atScaleYEndpoint
                            ? Float.compare(card.getScaleY(), desiredScaleY) != 0
                            : Math.abs(card.getScaleY() - desiredScaleY) > 0.0005f) {
                        card.setScaleY(desiredScaleY);
                    }
                    scaleModified = true;
                } else if (scaleModified) {
                    if (Float.compare(card.getScaleX(), baseScaleX) != 0) {
                        card.setScaleX(baseScaleX);
                    }
                    if (Float.compare(card.getScaleY(), baseScaleY) != 0) {
                        card.setScaleY(baseScaleY);
                    }
                    if (pivotModified) {
                        if (Float.compare(card.getPivotX(), basePivotX) != 0) {
                            card.setPivotX(basePivotX);
                        }
                        if (Float.compare(card.getPivotY(), basePivotY) != 0) {
                            card.setPivotY(basePivotY);
                        }
                        pivotModified = false;
                    }
                    scaleModified = false;
                }
                applyCardTranslationY(
                        card,
                        desiredTranslationY,
                        forceExactPosition || visualOpacity <= 0.001f || visualOpacity >= 0.999f,
                        false);
                float targetElevation = savedElevation * visualOpacity;
                float targetTranslationZ = savedTranslationZ * visualOpacity;
                boolean atElevEndpoint = targetElevation <= 0.01f
                        || Math.abs(targetElevation - savedElevation) <= 0.01f;
                if (atElevEndpoint
                        ? Float.compare(card.getElevation(), targetElevation) != 0
                        : Math.abs(card.getElevation() - targetElevation) > 0.25f) {
                    card.setElevation(targetElevation);
                }
                boolean atTransZEndpoint = targetTranslationZ <= 0.01f
                        || Math.abs(targetTranslationZ - savedTranslationZ) <= 0.01f;
                if (atTransZEndpoint
                        ? Float.compare(card.getTranslationZ(), targetTranslationZ) != 0
                        : Math.abs(card.getTranslationZ() - targetTranslationZ) > 0.25f) {
                    card.setTranslationZ(targetTranslationZ);
                }
                boolean targetClickable = !hitBlocked && savedClickable;
                if (card.isClickable() != targetClickable) {
                    card.setClickable(targetClickable);
                }

                lastAppliedAlpha = desiredAlpha;
                lastAppliedTranslationY = desiredTranslationY;
                lastAppliedScaleX = desiredScaleX;
                lastAppliedScaleY = desiredScaleY;
                lastAppliedDeltaY = translationYPx;

                View bgView = backgroundViewRef.get();
                if (separateBlurProxyFade) {
                    if (bgView != null) {
                        int targetDrawableAlpha = Math.max(
                                0, Math.min(255, Math.round(savedDrawableAlpha * visualOpacity)));
                        int currentDrawableAlpha = readIntField(
                                bgView, mDrawableAlphaFieldCache, "mDrawableAlpha", -1);
                        if (lastAppliedDrawableAlpha != targetDrawableAlpha
                                || (currentDrawableAlpha >= 0 && currentDrawableAlpha != targetDrawableAlpha)) {
                            invokeSetIntCached(
                                    bgView,
                                    setDrawableAlphaMethodCache,
                                    "setDrawableAlpha",
                                    targetDrawableAlpha);
                            lastAppliedDrawableAlpha = targetDrawableAlpha;
                        }
                    }
                    Object blurProxy = blurProxyRef.get();
                    if (blurProxy != null && savedBlurAmount > 0.01f) {
                        float currentBlur = invokeFloatNoArgCached(
                                blurProxy, getBlurAmountMethodCache, "getBlurAmount", savedBlurAmount);
                        savedBlurAmount = LockscreenImmersiveControlsPolicy.resolveSavedBlurAmount(
                                currentBlur,
                                savedBlurAmount,
                                lastAppliedBlurAmount,
                                visualOpacity,
                                baseAlpha);
                        if (savedBlurAmount > 0.01f) {
                            float desiredBlur = Math.max(
                                    0f, Math.min(savedBlurAmount, savedBlurAmount * blurFraction));
                            if (LockscreenImmersiveControlsPolicy.shouldApplyCardBlurAmount(
                                    currentBlur, desiredBlur, savedBlurAmount, lastAppliedBlurAmount)) {
                                invokeSetFloatCached(
                                        blurProxy,
                                        setBlurAmountMethodCache,
                                        "setBlurAmount",
                                        desiredBlur);
                                lastAppliedBlurAmount = desiredBlur;
                            }
                        }
                    }
                }

                int count = card.getChildCount();
                for (int i = 0; i < count; i++) {
                    View child = card.getChildAt(i);
                    if (child == null) {
                        continue;
                    }
                    Integer savedVisibilityObj = childVisibilities.get(child);
                    int savedVisibility;
                    if (savedVisibilityObj == null) {
                        savedVisibility = child.getVisibility();
                        childVisibilities.put(child, savedVisibility);
                    } else {
                        savedVisibility = savedVisibilityObj;
                    }
                    boolean isBgChild = (child == bgView) || isNotificationBackgroundChild(child);
                    if (!childrenVisible) {
                        if (LockscreenImmersiveControlsPolicy.shouldHideCardChildWhenSettled(isBgChild)
                                && child.getVisibility() == View.VISIBLE) {
                            child.setVisibility(View.INVISIBLE);
                        }
                    } else if (savedVisibility == View.VISIBLE && child.getVisibility() != View.VISIBLE) {
                        child.setVisibility(View.VISIBLE);
                    }
                }
            } finally {
                managedCardWriteDepth--;
            }
        }

        void restore() {
            ViewGroup card = cardRef.get();
            detachPreDrawGuard(card);
            if (!dirty) {
                childVisibilities.clear();
                return;
            }
            if (card != null) {
                syncBaseFromSystemUi(card, null);
                managedCardWriteDepth++;
                try {
                    boolean zeroBaseAlpha = baseAlpha <= 0.01f;
                    float restoreAlpha = zeroBaseAlpha ? 0f : baseAlpha;
                    if (Float.compare(card.getAlpha(), restoreAlpha) != 0) {
                        card.setAlpha(restoreAlpha);
                    }
                    if (scaleModified) {
                        if (Float.compare(card.getScaleX(), baseScaleX) != 0) {
                            card.setScaleX(baseScaleX);
                        }
                        if (Float.compare(card.getScaleY(), baseScaleY) != 0) {
                            card.setScaleY(baseScaleY);
                        }
                    }
                    if (pivotModified) {
                        if (Float.compare(card.getPivotX(), basePivotX) != 0) {
                            card.setPivotX(basePivotX);
                        }
                        if (Float.compare(card.getPivotY(), basePivotY) != 0) {
                            card.setPivotY(basePivotY);
                        }
                    }
                    applyCardTranslationY(card, baseTranslationY, true, true);
                    float restoreElevation = zeroBaseAlpha ? 0f : savedElevation;
                    float restoreTranslationZ = zeroBaseAlpha ? 0f : savedTranslationZ;
                    if (Float.compare(card.getElevation(), restoreElevation) != 0) {
                        card.setElevation(restoreElevation);
                    }
                    if (Float.compare(card.getTranslationZ(), restoreTranslationZ) != 0) {
                        card.setTranslationZ(restoreTranslationZ);
                    }
                    if (card.isClickable() != savedClickable) {
                        card.setClickable(savedClickable);
                    }
                    View bgView = backgroundViewRef.get();
                    if (bgView != null && lastAppliedDrawableAlpha >= 0) {
                        int restoreDrawableAlpha = zeroBaseAlpha ? 0 : savedDrawableAlpha;
                        int currentDrawableAlpha = readIntField(
                                bgView, mDrawableAlphaFieldCache, "mDrawableAlpha", -1);
                        if (currentDrawableAlpha != restoreDrawableAlpha) {
                            invokeSetIntCached(
                                    bgView,
                                    setDrawableAlphaMethodCache,
                                    "setDrawableAlpha",
                                    restoreDrawableAlpha);
                        }
                    }
                    Object blurProxy = blurProxyRef.get();
                    if (blurProxy != null && !Float.isNaN(lastAppliedBlurAmount) && savedBlurAmount > 0.01f) {
                        float currentBlur = invokeFloatNoArgCached(
                                blurProxy, getBlurAmountMethodCache, "getBlurAmount", savedBlurAmount);
                        savedBlurAmount = LockscreenImmersiveControlsPolicy.resolveSavedBlurAmount(
                                currentBlur,
                                savedBlurAmount,
                                lastAppliedBlurAmount,
                                zeroBaseAlpha ? 0f : 1f,
                                baseAlpha);
                        float restoreBlur = zeroBaseAlpha ? 0f : savedBlurAmount;
                        if (!Float.isFinite(currentBlur) || Math.abs(currentBlur - restoreBlur) > 0.002f) {
                            invokeSetFloatCached(
                                    blurProxy,
                                    setBlurAmountMethodCache,
                                    "setBlurAmount",
                                    restoreBlur);
                        }
                    }
                    int count = card.getChildCount();
                    for (int i = 0; i < count; i++) {
                        View child = card.getChildAt(i);
                        Integer savedVis = child == null ? null : childVisibilities.get(child);
                        if (child != null && savedVis != null && child.getVisibility() != savedVis) {
                            child.setVisibility(savedVis);
                        }
                    }
                } finally {
                    managedCardWriteDepth--;
                }
            }
            childVisibilities.clear();
            backgroundViewRef = new WeakReference<>(null);
            blurProxyRef = new WeakReference<>(null);
            separateBlurProxyFade = true;
            scaleModified = false;
            pivotModified = false;
            lastAppliedAlpha = Float.NaN;
            lastAppliedTranslationY = Float.NaN;
            lastAppliedScaleX = Float.NaN;
            lastAppliedScaleY = Float.NaN;
            lastAppliedDeltaY = 0f;
            lastAppliedBlurAmount = Float.NaN;
            lastAppliedDrawableAlpha = -1;
            dirty = false;
        }

        void ensurePreDrawGuard(ViewGroup card) {
            if (preDrawGuard != null) {
                return;
            }
            preDrawGuard = attachPreDrawGuard(card, () -> {
                if (dirty) {
                    enforceCurrentVisualOnRecord(this);
                }
            });
        }

        void detachPreDrawGuard(ViewGroup card) {
            ViewTreeObserver.OnPreDrawListener listener = preDrawGuard;
            preDrawGuard = null;
            detachPreDrawListener(card, listener);
        }
    }

    private final class ShortcutVisualRecord {
        final WeakReference<View> viewRef;
        boolean dirty;
        float savedAlpha;
        float savedTranslationY;
        float savedScaleX;
        float savedScaleY;
        float savedPivotX;
        float savedPivotY;
        boolean savedClickable;
        boolean savedLongClickable;
        int savedVisibility;
        boolean scaleModified;
        boolean pivotModified;
        ViewTreeObserver.OnPreDrawListener preDrawGuard;

        ShortcutVisualRecord(View view) {
            this.viewRef = new WeakReference<>(view);
        }

        boolean ensureCaptured(View view) {
            if (!dirty) {
                if (view.getVisibility() != View.VISIBLE) {
                    return false;
                }
                dirty = true;
                float currentAlpha = view.getAlpha();
                savedAlpha = Float.isFinite(currentAlpha) && currentAlpha > 0.01f ? currentAlpha : 1f;
                savedTranslationY = view.getTranslationY();
                savedScaleX = view.getScaleX();
                savedScaleY = view.getScaleY();
                savedPivotX = view.getPivotX();
                savedPivotY = view.getPivotY();
                savedClickable = view.isClickable();
                savedLongClickable = view.isLongClickable();
                savedVisibility = View.VISIBLE;
                scaleModified = false;
                pivotModified = false;
            }
            ensurePreDrawGuard(view);
            return true;
        }

        void applyVisual(
                float opacity,
                float translationYPx,
                float scale,
                boolean hitBlocked) {
            View view = viewRef.get();
            if (view == null || !ensureCaptured(view)) {
                return;
            }
            float desiredAlpha = savedAlpha * opacity;
            float desiredTranslationY = savedTranslationY + translationYPx;
            float desiredScaleX = savedScaleX * scale;
            float desiredScaleY = savedScaleY * scale;

            if (Float.compare(view.getAlpha(), desiredAlpha) != 0) {
                view.setAlpha(desiredAlpha);
            }
            if (Math.abs(scale - 1f) > 0.0005f) {
                int width = view.getWidth();
                int height = view.getHeight();
                if (width > 0 && height > 0) {
                    float pivotX = width * 0.5f;
                    float pivotY = height * 0.5f;
                    if (Float.compare(view.getPivotX(), pivotX) != 0) {
                        view.setPivotX(pivotX);
                    }
                    if (Float.compare(view.getPivotY(), pivotY) != 0) {
                        view.setPivotY(pivotY);
                    }
                    pivotModified = true;
                }
                if (Float.compare(view.getScaleX(), desiredScaleX) != 0) {
                    view.setScaleX(desiredScaleX);
                }
                if (Float.compare(view.getScaleY(), desiredScaleY) != 0) {
                    view.setScaleY(desiredScaleY);
                }
                scaleModified = true;
            } else if (scaleModified) {
                if (Float.compare(view.getScaleX(), savedScaleX) != 0) {
                    view.setScaleX(savedScaleX);
                }
                if (Float.compare(view.getScaleY(), savedScaleY) != 0) {
                    view.setScaleY(savedScaleY);
                }
                if (pivotModified) {
                    if (Float.compare(view.getPivotX(), savedPivotX) != 0) {
                        view.setPivotX(savedPivotX);
                    }
                    if (Float.compare(view.getPivotY(), savedPivotY) != 0) {
                        view.setPivotY(savedPivotY);
                    }
                    pivotModified = false;
                }
                scaleModified = false;
            }
            if (Float.compare(view.getTranslationY(), desiredTranslationY) != 0) {
                view.setTranslationY(desiredTranslationY);
            }
            boolean targetClickable = !hitBlocked && savedClickable;
            boolean targetLongClickable = !hitBlocked && savedLongClickable;
            if (view.isClickable() != targetClickable) {
                view.setClickable(targetClickable);
            }
            if (view.isLongClickable() != targetLongClickable) {
                view.setLongClickable(targetLongClickable);
            }
            if (hitBlocked) {
                if (view.getVisibility() == View.VISIBLE) {
                    view.setVisibility(View.INVISIBLE);
                }
            } else if (view.getVisibility() == View.INVISIBLE && savedVisibility == View.VISIBLE) {
                view.setVisibility(View.VISIBLE);
            }
        }

        void restore() {
            View view = viewRef.get();
            detachPreDrawGuard(view);
            if (!dirty) {
                return;
            }
            if (view != null) {
                if (Float.compare(view.getAlpha(), savedAlpha) != 0) {
                    view.setAlpha(savedAlpha);
                }
                if (scaleModified) {
                    if (Float.compare(view.getScaleX(), savedScaleX) != 0) {
                        view.setScaleX(savedScaleX);
                    }
                    if (Float.compare(view.getScaleY(), savedScaleY) != 0) {
                        view.setScaleY(savedScaleY);
                    }
                }
                if (pivotModified) {
                    if (Float.compare(view.getPivotX(), savedPivotX) != 0) {
                        view.setPivotX(savedPivotX);
                    }
                    if (Float.compare(view.getPivotY(), savedPivotY) != 0) {
                        view.setPivotY(savedPivotY);
                    }
                }
                if (Float.compare(view.getTranslationY(), savedTranslationY) != 0) {
                    view.setTranslationY(savedTranslationY);
                }
                if (view.isClickable() != savedClickable) {
                    view.setClickable(savedClickable);
                }
                if (view.isLongClickable() != savedLongClickable) {
                    view.setLongClickable(savedLongClickable);
                }
                if (view.getVisibility() == View.INVISIBLE && savedVisibility == View.VISIBLE) {
                    view.setVisibility(View.VISIBLE);
                }
            }
            scaleModified = false;
            pivotModified = false;
            dirty = false;
        }

        void ensurePreDrawGuard(View view) {
            if (preDrawGuard != null) {
                return;
            }
            preDrawGuard = attachPreDrawGuard(view, () -> {
                if (dirty) {
                    enforceCurrentVisualOnShortcutRecord(this);
                }
            });
        }

        void detachPreDrawGuard(View view) {
            ViewTreeObserver.OnPreDrawListener listener = preDrawGuard;
            preDrawGuard = null;
            detachPreDrawListener(view, listener);
        }
    }

    private static ViewTreeObserver.OnPreDrawListener attachPreDrawGuard(
            View target, Runnable onDirtyPreDraw) {
        if (target == null || !target.isAttachedToWindow()) {
            return null;
        }
        ViewTreeObserver observer = target.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            return null;
        }
        ViewTreeObserver.OnPreDrawListener listener = () -> {
            onDirtyPreDraw.run();
            return true;
        };
        observer.addOnPreDrawListener(listener);
        return listener;
    }

    private static void detachPreDrawListener(
            View target, ViewTreeObserver.OnPreDrawListener listener) {
        if (listener == null || target == null) {
            return;
        }
        try {
            ViewTreeObserver observer = target.getViewTreeObserver();
            if (observer != null && observer.isAlive()) {
                observer.removeOnPreDrawListener(listener);
            }
        } catch (Throwable ignored) {
        }
    }

    boolean isFeatureEnabled() {
        return stateMachine.isFeatureEnabled();
    }

    boolean isTrackingUserActivity() {
        return stateMachine.isFeatureEnabled()
                && (stateMachine.isLyricModeActive()
                || pointerDownActive
                || stateMachine.isPointerDown()
                || trackingHiddenCardTap
                || stateMachine.areControlsHidden()
                || !layoutSpring.isSettled()
                || !opacitySpring.isSettled());
    }

    boolean isLyricModeActive() {
        return stateMachine.isLyricModeActive();
    }

    boolean needsInteractiveWakeHeal() {
        return stateMachine.isFeatureEnabled()
                && (!stateMachine.isScreenOn()
                || stateMachine.isAodActive()
                || stateMachine.isInSleepOrAodSession());
    }

    boolean lastKnownHasTimedLyrics() {
        return lastKnownTimedLyrics;
    }

    boolean lastKnownPlaying() {
        return lastKnownPlaying;
    }

    float currentRevealButtonAlpha() {
        if (revealStartedAtMs <= 0L) {
            return 1f;
        }
        long elapsed = Math.max(0L, SystemClock.elapsedRealtime() - revealStartedAtMs);
        float alpha = LockscreenImmersiveControlsPolicy.translationButtonRevealAlpha(true, elapsed);
        if (alpha >= 0.999f) {
            revealStartedAtMs = -1L;
            return 1f;
        }
        return alpha;
    }

    int extraBottomPxForRecycler(View recyclerView) {
        if (recyclerView == null || !stateMachine.isFeatureEnabled() || bgContainers.isEmpty()) {
            return 0;
        }
        BgContainerRecord record = resolveBgContainerForRecycler(recyclerView);
        if (record == null) {
            return 0;
        }
        // During clipBounds curtain animation LyricsRecyclerView layout stays at H_full so
        // computeActiveLyricsRecyclerDesiredCenter keeps baseHeight = height - layoutExtra invariant.
        int value = (record.curtainTrimActive || record.pendingReleaseClipAfterLayout)
                ? record.layoutExtraBottomPx
                : record.visibleExtraBottomPx;
        return Math.max(0, value);
    }

    boolean isVisualCurtainActiveForRecycler(View recyclerView) {
        if (recyclerView == null || !stateMachine.isFeatureEnabled() || bgContainers.isEmpty()) {
            return false;
        }
        BgContainerRecord record = resolveBgContainerForRecycler(recyclerView);
        return record != null && (record.curtainTrimActive || record.pendingReleaseClipAfterLayout);
    }

    boolean hasActiveCurtainClip() {
        return anyCurtainClipActive;
    }

    int resolveCurtainClipBottomPx(View recyclerView) {
        if (!anyCurtainClipActive
                || recyclerView == null
                || !stateMachine.isFeatureEnabled()
                || bgContainers.isEmpty()) {
            return -1;
        }
        BgContainerRecord record = resolveBgContainerForRecycler(recyclerView);
        if (record == null
                || (!record.curtainTrimActive && !record.pendingReleaseClipAfterLayout)
                || record.curtainAppliedTrimPx <= 0) {
            return -1;
        }
        int height = recyclerView.getHeight();
        return height > record.curtainAppliedTrimPx ? height - record.curtainAppliedTrimPx : -1;
    }

    int resolveCurtainBlurViewportHeightPx(View recyclerView) {
        if (!anyCurtainClipActive
                || recyclerView == null
                || !stateMachine.isFeatureEnabled()
                || bgContainers.isEmpty()) {
            return -1;
        }
        BgContainerRecord record = resolveBgContainerForRecycler(recyclerView);
        if (record == null
                || (!record.curtainTrimActive && !record.pendingReleaseClipAfterLayout)
                || record.layoutExtraBottomPx <= 0) {
            return -1;
        }
        int syncedExtra;
        if (record.pendingReleaseClipAfterLayout) {
            syncedExtra = 0;
        } else if (record.lastCurtainBlurSyncExtraPx >= 0) {
            syncedExtra = record.lastCurtainBlurSyncExtraPx;
        } else {
            float density = recyclerView.getResources() != null
                    ? recyclerView.getResources().getDisplayMetrics().density
                    : 3f;
            syncedExtra = LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(
                    record.visibleExtraBottomPx, record.layoutExtraBottomPx, density);
        }
        return LockscreenImmersiveControlsPolicy.resolveCurtainBlurViewportHeightPx(
                recyclerView.getHeight(), record.layoutExtraBottomPx, syncedExtra);
    }

    void onImmersiveBgContainerBeforeLayout(ViewGroup bgContainer) {
        // clipBounds survives OplusImmersiveBgContainer#onLayout unchanged; keep pre-draw trim intact.
    }

    void onImmersiveBgContainerLaidOut(ViewGroup bgContainer) {
        if (bgContainer == null) {
            return;
        }
        BgContainerRecord record = bgContainers.get(bgContainer);
        if (record == null) {
            return;
        }
        View entryView = record.entryViewRef.get();
        View visibleRecycler = resolveVisibleLyricsRecycler(record, entryView);
        if (record.pendingReleaseClipAfterLayout) {
            if (record.layoutExtraBottomPx <= 0
                    || (!record.curtainTrimActive
                            && record.layoutExtraBottomPx == record.visibleExtraBottomPx)) {
                releaseCurtainTrim(bgContainer, record, true);
                if (visibleRecycler != null) {
                    pendingSettledBlurSync.remove(visibleRecycler);
                    notifyLayoutSettled();
                }
            } else {
                applyCurtainTrim(record, record.curtainAppliedTrimPx);
            }
            return;
        }
        if (!record.curtainTrimActive || record.layoutExtraBottomPx <= 0) {
            return;
        }
        if (entryView == null
                || visibleRecycler == null
                || !captureCurtainChain(record, entryView, visibleRecycler, record.layoutExtraBottomPx)) {
            releaseCurtainTrim(bgContainer, record, true);
            return;
        }
        int trimPx = LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(
                record.layoutExtraBottomPx, record.visibleExtraBottomPx);
        applyCurtainTrim(record, trimPx);
        ensureCurtainPreDrawGuard(bgContainer, record);
        if (record.lastCurtainBlurSyncExtraPx < 0) {
            float density = bgContainer.getResources() != null
                    ? bgContainer.getResources().getDisplayMetrics().density
                    : 3f;
            int quantizedExtra = LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(
                    record.visibleExtraBottomPx, record.layoutExtraBottomPx, density);
            record.lastCurtainBlurSyncExtraPx = quantizedExtra;
            record.lastCurtainBlurSyncMs = SystemClock.elapsedRealtime();
            Consumer<View> callback = curtainVisualBoundsChangedCallback;
            if (callback != null) {
                try {
                    callback.accept(visibleRecycler);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    int maxExpandPxForRecycler(View recyclerView) {
        if (recyclerView == null || !stateMachine.isFeatureEnabled()) {
            return 0;
        }
        BgContainerRecord record = resolveBgContainerForRecycler(recyclerView);
        if (record == null) {
            registerBgContainerFromRecycler(recyclerView);
            record = resolveBgContainerForRecycler(recyclerView);
        }
        if (record == null) {
            return 0;
        }
        if (record.lastMaxExpandPx > 0) {
            return record.lastMaxExpandPx;
        }
        ViewGroup bgContainer = record.containerRef.get();
        View entryView = record.entryViewRef.get();
        ViewGroup stackRow = record.stackRowRef.get();
        if (bgContainer != null && entryView != null && entryView.isAttachedToWindow()) {
            int computed = computeMaxExpandPx(bgContainer, record, entryView, stackRow);
            if (computed > 0) {
                record.lastMaxExpandPx = computed;
                return computed;
            }
        }
        return Math.max(0, record.lastCardHeightPx);
    }

    boolean isApplyingManagedCardVisual() {
        return managedCardWriteDepth > 0;
    }

    boolean shouldInterceptViewStateAnimateTo(ViewGroup card) {
        return card != null && !pendingSilentRestore && isCardActivelyManaged(card);
    }

    void prepareManagedCardForViewStateAnimateTo(ViewGroup card) {
        CardVisualRecord record = card == null ? null : cardRecords.get(card);
        if (record == null || !record.dirty) {
            return;
        }
        managedCardWriteDepth++;
        try {
            if (Float.isFinite(record.baseAlpha)
                    && Float.compare(card.getAlpha(), record.baseAlpha) != 0) {
                card.setAlpha(record.baseAlpha);
            }
            if (record.scaleModified) {
                if (record.baseScaleX > 0.1f
                        && Float.compare(card.getScaleX(), record.baseScaleX) != 0) {
                    card.setScaleX(record.baseScaleX);
                }
                if (record.baseScaleY > 0.1f
                        && Float.compare(card.getScaleY(), record.baseScaleY) != 0) {
                    card.setScaleY(record.baseScaleY);
                }
            }
            applyCardTranslationY(card, record.baseTranslationY, true, false);
        } finally {
            managedCardWriteDepth--;
        }
    }

    void onManagedCardViewStateApplied(ViewGroup card, Object viewState) {
        CardVisualRecord record = card == null ? null : cardRecords.get(card);
        if (record == null || !record.dirty) {
            return;
        }
        record.syncBaseFromSystemUi(card, viewState);
        enforceCurrentVisualOnRecord(record);
    }

    float onExternalCardSetTranslationY(ViewGroup card, float incomingY) {
        CardVisualRecord record = card == null ? null : cardRecords.get(card);
        if (record == null || !record.dirty) {
            return incomingY;
        }
        SystemUiCardState vs = readSystemUiCardState(card);
        record.baseTranslationY = LockscreenImmersiveControlsPolicy.resolveExternalCardBaseTranslationY(
                vs.hasState, vs.yTranslation, incomingY, record.baseTranslationY);
        float rewritten = record.baseTranslationY + record.lastAppliedDeltaY;
        record.lastAppliedTranslationY = rewritten;
        return rewritten;
    }

    boolean shouldBlockCardTouch(ViewGroup card) {
        if (card == null || card == statusBarCardRef.get()) {
            return false;
        }
        boolean managed = isCardActivelyManaged(card);
        float currentOpacity =
                LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(opacitySpring.value());
        return LockscreenImmersiveControlsPolicy.shouldBlockCardTouch(
                pendingSilentRestore,
                managed,
                stateMachine.areControlsHidden(),
                opacitySpring.target(),
                currentOpacity);
    }

    boolean shouldBlockExpandableViewExTouch(Object expandableViewEx) {
        if (expandableViewEx == null) {
            return false;
        }
        Object view = invokeNoArgCached(
                expandableViewEx, expandableViewExGetViewMethodCache, "getView");
        return view instanceof ViewGroup && shouldBlockCardTouch((ViewGroup) view);
    }

    private void resetCardTouchScaleIfNeeded(ViewGroup card) {
        if (card == null) {
            return;
        }
        Object ex = readObjectField(card, expandableViewExFieldCache, "mExpandableViewEx");
        if (ex != null) {
            invokeOneArgCached(
                    ex,
                    resetTouchScaleMethodCache,
                    "resetTouchScaleImmediately",
                    String.class,
                    "zhicolor");
        }
    }

    float decoupleCustomRowCurrentTranslationY(ViewGroup card, float targetY) {
        if (card == null) {
            return Float.NaN;
        }
        Field currentTyField = resolveField(
                card.getClass(), currentTranslationYFieldCache, "currentTranslationY");
        if (currentTyField == null || currentTyField.getType() != float.class) {
            return Float.NaN;
        }
        try {
            float prevCurrentTy = currentTyField.getFloat(card);
            float decoy = targetY > 1_000_000f ? targetY - 1024f : targetY + 1024f;
            currentTyField.setFloat(card, decoy);
            return prevCurrentTy;
        } catch (Throwable ignored) {
            return Float.NaN;
        }
    }

    void restoreCustomRowCurrentTranslationY(ViewGroup card, float savedValue) {
        if (card == null || !Float.isFinite(savedValue)) {
            return;
        }
        Field currentTyField = resolveField(
                card.getClass(), currentTranslationYFieldCache, "currentTranslationY");
        if (currentTyField == null || currentTyField.getType() != float.class) {
            return;
        }
        try {
            currentTyField.setFloat(card, savedValue);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isNotificationBackgroundChild(View child) {
        if (child == null) {
            return false;
        }
        String simpleName = child.getClass().getSimpleName();
        return simpleName.contains("NotificationBackgroundView")
                || simpleName.contains("NotificationOverlayBackgroundView");
    }

    boolean hasPendingSettledBlurSync(View recyclerView) {
        return peekPendingSettledBlurSyncGeneration(recyclerView) > 0;
    }

    int peekPendingSettledBlurSyncGeneration(View recyclerView) {
        if (recyclerView == null) {
            return 0;
        }
        Integer generation = pendingSettledBlurSync.get(recyclerView);
        return generation != null && generation.intValue() > 0 ? generation.intValue() : 0;
    }

    boolean consumePendingSettledBlurSync(View recyclerView) {
        return recyclerView != null && pendingSettledBlurSync.remove(recyclerView) != null;
    }

    boolean consumePendingSettledBlurSyncIfGeneration(View recyclerView, int generation) {
        if (recyclerView == null || generation <= 0) {
            return false;
        }
        Integer current = pendingSettledBlurSync.get(recyclerView);
        if (current == null || current.intValue() != generation) {
            return false;
        }
        pendingSettledBlurSync.remove(recyclerView);
        return true;
    }

    boolean isCardActivelyManaged(ViewGroup card) {
        CardVisualRecord record = card == null ? null : cardRecords.get(card);
        return record != null && record.dirty;
    }

    boolean isCardHiddenByImmersiveControls(View cardRoot) {
        if (cardRoot == null || !stateMachine.isFeatureEnabled()) {
            return false;
        }
        boolean hidingOrAnimating = stateMachine.areControlsHidden()
                || pendingSilentRestore
                || layoutSpring.value() > 0.0005
                || opacitySpring.value() < 0.9995;
        if (!hidingOrAnimating) {
            return false;
        }
        for (Map.Entry<ViewGroup, CardVisualRecord> entry : cardRecords.entrySet()) {
            ViewGroup card = entry.getKey();
            CardVisualRecord record = entry.getValue();
            if (card != null
                    && record != null
                    && record.dirty
                    && (card == cardRoot || isDescendantOf(cardRoot, card))) {
                return true;
            }
        }
        return false;
    }

    void onCardBackgroundRebuilt(ViewGroup card) {
        if (card == null) {
            return;
        }
        CardVisualRecord record = cardRecords.get(card);
        if (record == null || !record.dirty) {
            return;
        }
        int prevSavedAlpha = record.savedDrawableAlpha;
        float prevSavedBlur = record.savedBlurAmount;
        record.captureBackgroundAccess(card);
        if (prevSavedAlpha > 0 && record.savedDrawableAlpha <= 0) {
            record.savedDrawableAlpha = prevSavedAlpha;
        }
        if (prevSavedBlur > 0.01f && record.savedBlurAmount <= 0.01f) {
            record.savedBlurAmount = prevSavedBlur;
        }
        record.lastAppliedDrawableAlpha = -1;
        record.lastAppliedBlurAmount = Float.NaN;
        enforceCurrentVisualOnRecord(record);
    }

    private void applyCardTranslationY(
            ViewGroup card,
            float targetY,
            boolean forceExact,
            boolean syncCurrentTranslationYOnFinish) {
        if (!Float.isFinite(targetY)) {
            return;
        }
        float currentY = card.getTranslationY();
        if (forceExact ? (Float.compare(currentY, targetY) == 0) : (Math.abs(currentY - targetY) <= 0.05f)) {
            if (syncCurrentTranslationYOnFinish) {
                restoreCustomRowCurrentTranslationY(card, targetY);
            }
            return;
        }
        float prevCurrentTy = decoupleCustomRowCurrentTranslationY(card, targetY);
        if (Float.isFinite(prevCurrentTy)) {
            try {
                // OplusCustomRow#setTranslationY invalidates mBackgroundNormal and invokes
                // updateResource() whenever |currentTranslationY - y| <= 10px.
                card.setTranslationY(targetY);
            } finally {
                restoreCustomRowCurrentTranslationY(
                        card, syncCurrentTranslationYOnFinish ? targetY : prevCurrentTy);
            }
            return;
        }
        card.setTranslationY(targetY);
    }

    boolean isLayoutAnimatingForRecycler(View recyclerView) {
        return recyclerView != null
                && stateMachine.isFeatureEnabled()
                && !layoutSpring.isSettled()
                && resolveBgContainerForRecycler(recyclerView) != null;
    }

    void onSettingsChanged(LyricAppearanceSettings settings, Context context) {
        rememberContext(context);
        LyricAppearanceSettings effective = settings == null ? LyricAppearanceSettings.inactive() : settings;
        runOnMain(() -> {
            if (!effective.immersiveLyricControls) {
                cancelPendingSilentRestore();
            }
            long now = SystemClock.elapsedRealtime();
            LockscreenImmersiveControlsPolicy.Transition transition = stateMachine.onSettingsChanged(
                    effective.immersiveLyricControls,
                    effective.immersiveHideBottomShortcuts,
                    effective.immersiveHideNotificationCapsule,
                    effective.immersiveRevealOnTrackChange,
                    effective.immersiveRevealOnScreenOffTrackChange,
                    effective.immersiveIdleDelaySeconds,
                    now);
            applyTransition(transition, now);
            if (!effective.immersiveHideBottomShortcuts) {
                restoreAllBottomShortcuts();
                requestBgContainersLayoutIfChanged(true);
            } else if (shouldApplyShortcutVisuals()) {
                enforceCurrentVisualOnAllShortcuts();
                requestBgContainersLayoutIfChanged(true);
            }
            if (!effective.immersiveHideNotificationCapsule) {
                pushNotificationCapsuleCurtainState();
                invalidateBgContainerMaxExpandAndRelayout();
            } else if (stateMachine.isFeatureEnabled()) {
                pushNotificationCapsuleCurtainState();
                invalidateBgContainerMaxExpandAndRelayout();
            }
        });
    }

    void onLyricModeChanged(
            boolean active,
            boolean keyguardLocked,
            boolean playing,
            boolean hasTimedLyrics,
            Context context) {
        rememberContext(context);
        if (active) {
            lastKnownPlaying = playing;
            lastKnownTimedLyrics = hasTimedLyrics;
        }
        runOnMain(() -> {
            if (active) {
                cancelPendingSilentRestore();
            }
            long now = SystemClock.elapsedRealtime();
            boolean a11y = isAccessibilityTouchExplorationEnabled(context);
            applyTransition(
                    stateMachine.onLyricModeChanged(
                            active, keyguardLocked, playing, hasTimedLyrics, a11y, now),
                    now);
        });
    }

    void onLyricsRecyclerVisible(
            View recycler,
            boolean keyguardLocked,
            boolean playing,
            boolean hasTimedLyrics) {
        if (recycler == null) {
            return;
        }
        rememberContext(recycler.getContext());
        lastKnownPlaying = playing;
        lastKnownTimedLyrics = hasTimedLyrics;
        runOnMain(() -> {
            cancelPendingSilentRestore();
            registerBgContainerFromRecycler(recycler);
            invalidateRecyclerCaches(recycler, true);
            long now = SystemClock.elapsedRealtime();
            boolean a11y = isAccessibilityTouchExplorationEnabled(recycler.getContext());
            applyTransition(
                    stateMachine.onLyricModeChanged(
                            true, keyguardLocked, playing, hasTimedLyrics, a11y, now),
                    now);
        });
    }

    void onLyricsRecyclerHidden(View recycler) {
        Context ctx = recycler != null ? recycler.getContext() : appContextRef.get();
        onLyricsRecyclerHidden(recycler, isKeyguardLockedFromContext(ctx));
    }

    void onLyricsRecyclerHidden(View recycler, boolean keyguardLocked) {
        if (recycler != null) {
            rememberContext(recycler.getContext());
        }
        runOnMain(() -> {
            if (recycler != null) {
                recyclerToBgContainer.remove(recycler);
                invalidateRecyclerCaches(recycler, false);
            }
            if (hasAnyVisibleLyricsRecycler(recycler)) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            boolean a11y = isAccessibilityTouchExplorationEnabled(appContextRef.get());
            applyTransition(
                    stateMachine.onLyricModeChanged(
                            false, keyguardLocked, lastKnownPlaying, lastKnownTimedLyrics, a11y, now),
                    now);
        });
    }

    void onImmersiveCardControlHide(
            int toState, boolean animate, String reason, boolean keyguardLocked) {
        if (!stateMachine.isFeatureEnabled()) {
            return;
        }
        runOnMain(() -> {
            if (!stateMachine.isLyricModeActive() && !stateMachine.areControlsHidden()) {
                return;
            }
            LockscreenImmersiveControlsPolicy.ImmersiveExitTarget target = !keyguardLocked
                    ? LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.DISMISS_KEYGUARD
                    : LockscreenImmersiveControlsPolicy.classifyImmersiveHideTarget(
                            toState, animate, reason);
            boolean midRevealHide = target
                    != LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.RETURN_TO_STACK
                    && !stateMachine.areControlsHidden()
                    && opacitySpring.value() < 0.98
                    && hasAnyDirtyCardRecord();
            long now = SystemClock.elapsedRealtime();
            LockscreenImmersiveControlsPolicy.Transition transition =
                    stateMachine.onImmersiveHideStarted(target, now);
            applyTransition(transition, now);
            if (midRevealHide && !pendingSilentRestore) {
                boolean deferShortcuts = target
                        != LockscreenImmersiveControlsPolicy.ImmersiveExitTarget.COLLAPSE_TO_CAPSULE
                        || !keyguardLocked
                        || stateMachine.isSystemUiSuppressed();
                enterPendingSilentRestore(deferShortcuts, now);
            }
        });
    }

    void onSystemUiImmersiveSuppressionChanged(boolean suppressed) {
        if (!stateMachine.isFeatureEnabled()) {
            return;
        }
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            applyTransition(stateMachine.onSystemUiSuppressionChanged(suppressed, now), now);
        });
    }

    void onPlaybackStateChanged(boolean keyguardLocked, boolean playing, boolean hasTimedLyrics) {
        lastKnownPlaying = playing;
        lastKnownTimedLyrics = hasTimedLyrics;
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            boolean a11y = isAccessibilityTouchExplorationEnabled(appContextRef.get());
            applyTransition(
                    stateMachine.onEnvironmentStateChanged(
                            keyguardLocked, playing, hasTimedLyrics, a11y, now),
                    now);
        });
    }

    void onTrackChanged(String trackKey) {
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            applyTransition(stateMachine.onTrackChanged(trackKey, now), now);
        });
    }

    void onScrubbingChanged(boolean scrubbing) {
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            applyTransition(stateMachine.onScrubbingChanged(scrubbing, now), now);
        });
    }

    void onScreenOff() {
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            cancelPostWakeSettle();
            if (pendingSilentRestore) {
                cancelPendingSilentRestore();
                restoreAllCardRecords();
            }
            trackingHiddenCardTap = false;
            pointerDownActive = false;
            applyTransition(stateMachine.onScreenOff(now), now);
        });
    }

    void onAodChanged(boolean aodActive) {
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            if (aodActive) {
                cancelPostWakeSettle();
                trackingHiddenCardTap = false;
                pointerDownActive = false;
            }
            applyTransition(stateMachine.onAodChanged(aodActive, now), now);
            if (!aodActive) {
                if (stateMachine.areControlsHidden()) {
                    enforceCurrentVisualOnAllTargets();
                    requestBgContainersLayoutIfChanged(true);
                }
                schedulePostWakeSettle();
            }
        });
    }

    void onScreenOn(boolean keyguardLocked) {
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            trackingHiddenCardTap = false;
            pointerDownActive = false;
            applyTransition(stateMachine.onScreenOn(keyguardLocked, now), now);
            if (stateMachine.areControlsHidden()) {
                enforceCurrentVisualOnAllTargets();
                requestBgContainersLayoutIfChanged(true);
            }
            schedulePostWakeSettle();
        });
    }

    void onScreenOn(
            boolean keyguardLocked,
            View visibleRecycler,
            boolean playing,
            boolean hasTimedLyrics,
            Context context) {
        rememberContext(context);
        if (visibleRecycler != null) {
            lastKnownPlaying = playing;
            lastKnownTimedLyrics = hasTimedLyrics;
        }
        runOnMain(() -> {
            if (visibleRecycler != null) {
                registerBgContainerFromRecycler(visibleRecycler);
            }
            long now = SystemClock.elapsedRealtime();
            boolean a11y = isAccessibilityTouchExplorationEnabled(context);
            boolean wasSleepingOrAod = !stateMachine.isScreenOn()
                    || stateMachine.isAodActive()
                    || stateMachine.isInSleepOrAodSession();
            if (wasSleepingOrAod) {
                trackingHiddenCardTap = false;
                pointerDownActive = false;
            }
            applyTransition(
                    stateMachine.onScreenOn(
                            keyguardLocked,
                            visibleRecycler != null,
                            playing,
                            hasTimedLyrics,
                            a11y,
                            now),
                    now);
            if (stateMachine.areControlsHidden()) {
                enforceCurrentVisualOnAllTargets();
                requestBgContainersLayoutIfChanged(true);
            }
            schedulePostWakeSettle();
        });
    }

    void reconcileActiveWakeState(
            boolean keyguardLocked,
            View visibleRecycler,
            boolean playing,
            boolean hasTimedLyrics,
            Context context) {
        rememberContext(context);
        if (visibleRecycler != null) {
            lastKnownPlaying = playing;
            lastKnownTimedLyrics = hasTimedLyrics;
        }
        runOnMain(() -> {
            if (visibleRecycler != null) {
                registerBgContainerFromRecycler(visibleRecycler);
            }
            long now = SystemClock.elapsedRealtime();
            boolean a11y = isAccessibilityTouchExplorationEnabled(context);
            boolean wasSleepingOrAod = !stateMachine.isScreenOn()
                    || stateMachine.isAodActive()
                    || stateMachine.isInSleepOrAodSession();
            if (wasSleepingOrAod) {
                trackingHiddenCardTap = false;
                pointerDownActive = false;
            }
            applyTransition(
                    stateMachine.reconcileActiveWakeState(
                            keyguardLocked,
                            visibleRecycler != null,
                            playing,
                            hasTimedLyrics,
                            a11y,
                            now),
                    now);
            if (stateMachine.areControlsHidden()) {
                enforceCurrentVisualOnAllTargets();
                requestBgContainersLayoutIfChanged(true);
            }
        });
    }

    void onUserPresent() {
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            cancelPostWakeSettle();
            trackingHiddenCardTap = false;
            pointerDownActive = false;
            boolean midRevealUnlock = !stateMachine.areControlsHidden()
                    && opacitySpring.value() < 0.98
                    && hasAnyDirtyCardRecord();
            applyTransition(stateMachine.onUserPresent(now), now);
            if (midRevealUnlock && !pendingSilentRestore) {
                enterPendingSilentRestore(true, now);
            }
        });
    }

    void onUserInteraction() {
        runOnMain(() -> {
            long now = SystemClock.elapsedRealtime();
            applyTransition(stateMachine.onUserInteraction(now), now);
        });
    }

    void onLockscreenTouchEvent(MotionEvent event) {
        if (event == null || !stateMachine.isFeatureEnabled()) {
            return;
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (pointerDownActive || stateMachine.isPointerDown()) {
                handleTouchActivity(action);
            }
            return;
        }
        if (!stateMachine.isLyricModeActive()
                || !stateMachine.isScreenOn()
                || stateMachine.isAodActive()) {
            return;
        }
        handleTouchActivity(action);
    }

    /**
     * Observes root shade touch stream for pointer-down pauses, fresh post-interaction countdowns,
     * and safe interception of taps inside the vacated bottom card region while hidden.
     *
     * @return {@code true} when an {@code ACTION_UP} wake-tap inside the hidden card region was
     *         consumed (caller should cancel child touch tracking instead of forwarding UP)
     */
    boolean onShadeWindowTouchEvent(MotionEvent event) {
        if (event == null) {
            trackingHiddenCardTap = false;
            return false;
        }
        int action = event.getActionMasked();
        if (!stateMachine.isScreenOn() || stateMachine.isAodActive() || !isTrackingUserActivity()) {
            trackingHiddenCardTap = false;
            if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                    && (pointerDownActive || stateMachine.isPointerDown())) {
                handleTouchActivity(action);
            }
            return false;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            if (stateMachine.isLyricModeActive()) {
                handleTouchActivity(action);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            handleTouchActivity(action);
        }

        boolean hiddenOrHiding = stateMachine.isLyricModeActive()
                && (stateMachine.areControlsHidden() || opacitySpring.target() < 0.5);
        if (!hiddenOrHiding) {
            trackingHiddenCardTap = false;
            return false;
        }

        if (action == MotionEvent.ACTION_DOWN) {
            boolean insideHiddenCard = isPointInsideHiddenCard(event.getRawX(), event.getRawY());
            boolean insideHiddenShortcut =
                    isPointInsideHiddenBottomShortcut(event.getRawX(), event.getRawY());
            NotificationCapsuleImmersiveBridge capsuleBridge = notificationCapsuleBridge;
            boolean insideHiddenCapsule = capsuleBridge != null
                    && stateMachine.isHideNotificationCapsule()
                    && capsuleBridge.isPointInsideHiddenCapsuleArea(
                            event.getRawX(), event.getRawY());
            if (insideHiddenCard || insideHiddenShortcut || insideHiddenCapsule) {
                enforceCurrentVisualOnAllTargets();
                trackingHiddenCardTap = true;
                hiddenTapDownRawX = event.getRawX();
                hiddenTapDownRawY = event.getRawY();
            } else {
                trackingHiddenCardTap = false;
            }
            return false;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (trackingHiddenCardTap) {
                float dx = event.getRawX() - hiddenTapDownRawX;
                float dy = event.getRawY() - hiddenTapDownRawY;
                int slop = resolveTouchSlopPx();
                if ((dx * dx + dy * dy) > (float) slop * (float) slop) {
                    trackingHiddenCardTap = false;
                }
            }
            return false;
        }
        if (action == MotionEvent.ACTION_UP) {
            if (trackingHiddenCardTap) {
                trackingHiddenCardTap = false;
                long now = SystemClock.elapsedRealtime();
                applyTransition(stateMachine.onWakeTap(now), now);
                return true;
            }
            return false;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            trackingHiddenCardTap = false;
        }
        return false;
    }

    boolean tryConsumeWakeTapGesture(Object gestureTypeArg) {
        if (!stateMachine.isFeatureEnabled()
                || !stateMachine.isLyricModeActive()
                || !stateMachine.isScreenOn()
                || stateMachine.isAodActive()) {
            return false;
        }
        String gestureName = gestureTypeArg instanceof Enum
                ? ((Enum<?>) gestureTypeArg).name()
                : null;
        boolean hiddenOrHiding = stateMachine.areControlsHidden() || opacitySpring.target() < 0.5;
        if (!LockscreenImmersiveControlsPolicy.shouldInterceptGestureName(hiddenOrHiding, gestureName)) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        trackingHiddenCardTap = false;
        applyTransition(stateMachine.onWakeTap(now), now);
        return true;
    }

    void observeNotificationCardFromBackgroundView(View bgView) {
        if (bgView == null) {
            return;
        }
        rememberContext(bgView.getContext());
        ViewGroup customRow = findAncestorByClassName(bgView, CUSTOM_ROW_CLASS, 10);
        ViewGroup fallbackCard = findAncestorByClassName(bgView, CARD_PAGE_ROOT_CLASS, 6);
        ViewGroup target = customRow != null ? customRow : fallbackCard;
        if (target == null) {
            return;
        }
        runOnMain(() -> registerCardContainer(target, customRow != null));
    }

    void forgetStatusBarCardFromBackgroundView(View bgView) {
        if (bgView == null) {
            return;
        }
        ViewGroup customRow = findAncestorByClassName(bgView, CUSTOM_ROW_CLASS, 10);
        ViewGroup fallbackCard = findAncestorByClassName(bgView, CARD_PAGE_ROOT_CLASS, 6);
        ViewGroup target = customRow != null ? customRow : fallbackCard;
        if (target == null) {
            return;
        }
        runOnMain(() -> {
            statusBarCardRef = new WeakReference<>(target);
            CardVisualRecord removed = cardRecords.remove(target);
            if (removed != null) {
                removed.restore();
            }
        });
    }

    void observeBottomAreaBinding(
            ViewGroup bottomAreaView, Object bottomAreaController, Object styleBaseUIController) {
        if (bottomAreaView == null && bottomAreaController == null && styleBaseUIController == null) {
            return;
        }
        if (bottomAreaView != null) {
            rememberContext(bottomAreaView.getContext());
        }
        runOnMain(() -> {
            if (bottomAreaView != null) {
                bottomAreaViewRef = new WeakReference<>(bottomAreaView);
            }
            if (bottomAreaController != null) {
                bottomAreaControllerRef = new WeakReference<>(bottomAreaController);
            }
            if (styleBaseUIController != null) {
                styleBaseUIControllerRef = new WeakReference<>(styleBaseUIController);
            }
            refreshBottomShortcutTargets();
            if (shouldApplyShortcutVisuals()) {
                enforceCurrentVisualOnAllShortcuts();
            }
        });
    }

    void observeBottomAreaView(ViewGroup bottomAreaView) {
        if (bottomAreaView == null) {
            return;
        }
        rememberContext(bottomAreaView.getContext());
        runOnMain(() -> {
            bottomAreaViewRef = new WeakReference<>(bottomAreaView);
            refreshBottomShortcutTargets();
            if (shouldApplyShortcutVisuals()) {
                enforceCurrentVisualOnAllShortcuts();
            }
        });
    }

    void observeStyleBaseUIController(Object styleBaseUIController) {
        if (styleBaseUIController == null) {
            return;
        }
        runOnMain(() -> {
            styleBaseUIControllerRef = new WeakReference<>(styleBaseUIController);
            refreshBottomShortcutTargets();
            if (shouldApplyShortcutVisuals()) {
                enforceCurrentVisualOnAllShortcuts();
            }
        });
    }

    void observeTouchHandler(Object touchHandler) {
        if (touchHandler == null || bottomAreaControllerRef.get() != null) {
            return;
        }
        Object controller = invokeNoArgCached(
                touchHandler, getBottomAreaControllerMethodCache, "getKeyguardBottomAreaController");
        if (controller == null) {
            return;
        }
        runOnMain(() -> {
            if (bottomAreaControllerRef.get() == null) {
                bottomAreaControllerRef = new WeakReference<>(controller);
            }
            refreshBottomShortcutTargets();
            if (shouldApplyShortcutVisuals()) {
                enforceCurrentVisualOnAllShortcuts();
            }
        });
    }

    void observeAttachedView(View view) {
        if (!(view instanceof ViewGroup) || !stateMachine.isFeatureEnabled()) {
            return;
        }
        ViewGroup group = (ViewGroup) view;
        CardVisualRecord cardRecord = cardRecords.get(group);
        if (cardRecord != null
                && (pendingSilentRestore
                || stateMachine.areControlsHidden()
                || !layoutSpring.isSettled()
                || !opacitySpring.isSettled())) {
            enforceCurrentVisualOnRecord(cardRecord);
        }
        BgContainerRecord bgRecord = bgContainers.get(group);
        if (bgRecord != null) {
            refreshBgContainerTargets(group, bgRecord);
        }
    }

    void observeDetachedView(View view) {
        if (view == null) {
            return;
        }
        pendingSettledBlurSync.remove(view);
        invalidateRecyclerCaches(view, false);
        if (view == bottomAreaViewRef.get()) {
            bottomAreaViewRef = new WeakReference<>(null);
        }
        ShortcutVisualRecord shortcutRecord = shortcutRecords.remove(view);
        if (shortcutRecord != null) {
            shortcutRecord.restore();
        }
        if (!(view instanceof ViewGroup)) {
            return;
        }
        CardVisualRecord cardRecord = cardRecords.get(view);
        if (cardRecord != null) {
            cardRecord.detachPreDrawGuard((ViewGroup) view);
        }
        BgContainerRecord bgRecord = bgContainers.remove(view);
        if (bgRecord != null) {
            releaseCurtainTrim((ViewGroup) view, bgRecord, true);
            bgRecord.lastMaxExpandPx = 0;
            bgRecord.layoutExtraBottomPx = 0;
            bgRecord.visibleExtraBottomPx = 0;
        }
    }

    void onImmersiveBgContainerMeasured(
            ViewGroup bgContainer, int widthMeasureSpec, int heightMeasureSpec) {
        if (bgContainer == null) {
            return;
        }
        rememberContext(bgContainer.getContext());
        BgContainerRecord record = bgContainers.get(bgContainer);
        if (record == null) {
            record = new BgContainerRecord(bgContainer);
            bgContainers.put(bgContainer, record);
        }
        View entryView = record.entryViewRef.get();
        ViewGroup stackRow = record.stackRowRef.get();
        long nowMs = SystemClock.elapsedRealtime();
        boolean animating = !layoutSpring.isSettled() || !opacitySpring.isSettled();
        if (entryView == null
                || !entryView.isAttachedToWindow()
                || stackRow == null
                || !stackRow.isAttachedToWindow()
                || cardRecords.isEmpty()
                || (!animating && (nowMs - record.lastTargetRefreshMs) >= 250L)) {
            refreshBgContainerTargets(bgContainer, record);
            entryView = record.entryViewRef.get();
            stackRow = record.stackRowRef.get();
        }
        if (entryView == null || !entryView.isAttachedToWindow()) {
            releaseCurtainTrim(bgContainer, record, true);
            record.lastBaseHeightPx = 0;
            record.lastMaxExpandPx = 0;
            record.layoutExtraBottomPx = 0;
            record.visibleExtraBottomPx = 0;
            return;
        }

        int baseHeight = entryView.getMeasuredHeight();
        record.lastBaseHeightPx = baseHeight;
        Object ambientState = readObjectField(bgContainer, ambientStateFieldCache, "ambientState");
        boolean hasShowingEntry = ambientState == null
                || invokeNoArgCached(ambientState, showingEntryMethodCache, "getShowingEntry") != null;
        if (!stateMachine.isFeatureEnabled()
                || !hasShowingEntry
                || resolveVisibleLyricsRecycler(record, entryView) == null) {
            releaseCurtainTrim(bgContainer, record, true);
            record.lastMaxExpandPx = 0;
            record.layoutExtraBottomPx = 0;
            record.visibleExtraBottomPx = 0;
            return;
        }

        int prevMaxExpand = record.lastMaxExpandPx;
        int maxExpandPx = computeMaxExpandPx(bgContainer, record, entryView, stackRow);
        record.lastMaxExpandPx = maxExpandPx;
        if (maxExpandPx != prevMaxExpand && maxExpandPx > 0) {
            Runnable callback = maxExpandChangedCallback;
            if (callback != null) {
                mainHandler.post(callback);
            }
        }
        if (maxExpandPx <= 0) {
            releaseCurtainTrim(bgContainer, record, true);
            record.layoutExtraBottomPx = 0;
            record.visibleExtraBottomPx = 0;
            return;
        }

        double progress = layoutSpring.value();
        if (record.curtainTrimActive) {
            int newHeight = baseHeight + maxExpandPx;
            int childWidthSpec = View.MeasureSpec.makeMeasureSpec(
                    Math.max(0, entryView.getMeasuredWidth()), View.MeasureSpec.EXACTLY);
            int childHeightSpec = View.MeasureSpec.makeMeasureSpec(newHeight, View.MeasureSpec.EXACTLY);
            entryView.measure(childWidthSpec, childHeightSpec);
            record.layoutExtraBottomPx = maxExpandPx;
            record.visibleExtraBottomPx =
                    LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(progress, maxExpandPx);
            return;
        }

        if (progress <= 0.0005) {
            record.layoutExtraBottomPx = 0;
            record.visibleExtraBottomPx = 0;
            return;
        }

        int desiredExtraBottomPx =
                LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(progress, maxExpandPx);
        if (desiredExtraBottomPx <= 0) {
            record.layoutExtraBottomPx = 0;
            record.visibleExtraBottomPx = 0;
            return;
        }

        int newHeight = baseHeight + desiredExtraBottomPx;
        int childWidthSpec = View.MeasureSpec.makeMeasureSpec(
                Math.max(0, entryView.getMeasuredWidth()), View.MeasureSpec.EXACTLY);
        int childHeightSpec = View.MeasureSpec.makeMeasureSpec(newHeight, View.MeasureSpec.EXACTLY);
        entryView.measure(childWidthSpec, childHeightSpec);
        record.layoutExtraBottomPx = desiredExtraBottomPx;
        record.visibleExtraBottomPx = desiredExtraBottomPx;
    }

    private int computeMaxExpandPx(
            ViewGroup bgContainer, BgContainerRecord record, View entryView, ViewGroup stackRow) {
        int baseHeight = record.lastBaseHeightPx > 0
                ? record.lastBaseHeightPx
                : entryView.getMeasuredHeight();
        if (baseHeight <= 0) {
            return 0;
        }
        int cardHeight = record.lastCardHeightPx;
        if (stackRow != null) {
            int measured = readCardContentHeight(stackRow);
            if (measured > 0) {
                cardHeight = measured;
                record.lastCardHeightPx = measured;
            }
        }
        int clockBottom = Math.max(
                0, readIntField(bgContainer, clockBottomFieldCache, "logImmersiveClockBottom", 0));
        int cardBottomMargin = Math.max(
                0, readIntField(bgContainer, cardBottomMarginFieldCache, "logImmersiveCardBottomMargin", 0));
        int safeBottom = dp(bgContainer.getContext(), 20f);
        NotificationCapsuleImmersiveBridge capsuleBridge = notificationCapsuleBridge;
        boolean reserveBottomSpace = !stateMachine.isHideNotificationCapsule()
                && capsuleBridge != null
                && capsuleBridge.shouldReserveImmersiveBottomSpace();
        return LockscreenImmersiveControlsPolicy.resolveMaxExpandPx(
                baseHeight,
                bgContainer.getMeasuredHeight(),
                clockBottom,
                cardHeight,
                cardBottomMargin,
                safeBottom,
                stateMachine.isHideBottomShortcuts() && !reserveBottomSpace);
    }

    void setNotificationCapsuleBridge(NotificationCapsuleImmersiveBridge bridge) {
        notificationCapsuleBridge = bridge;
    }

    void onNotificationPresenceChanged() {
        runOnMain(() -> {
            if (!stateMachine.isFeatureEnabled() || stateMachine.isHideNotificationCapsule()) {
                return;
            }
            invalidateBgContainerMaxExpandAndRelayout();
        });
    }

    private void invalidateBgContainerMaxExpandAndRelayout() {
        for (Map.Entry<ViewGroup, BgContainerRecord> entry :
                new ArrayList<>(bgContainers.entrySet())) {
            ViewGroup container = entry.getKey();
            BgContainerRecord record = entry.getValue();
            if (container == null || record == null || !container.isAttachedToWindow()) {
                continue;
            }
            if (record.curtainTrimActive) {
                releaseCurtainTrim(container, record, false);
            }
            View entryView = record.entryViewRef.get();
            View visibleRecycler = entryView == null
                    ? null
                    : resolveVisibleLyricsRecycler(record, entryView);
            if (visibleRecycler != null) {
                enqueuePendingSettledBlurSync(visibleRecycler);
            }
            container.requestLayout();
        }
    }

    void setRevealVisualTickCallback(Runnable callback) {
        revealVisualTickCallback = callback;
    }

    void setPostWakeReconcileCallback(Runnable callback) {
        postWakeReconcileCallback = callback;
    }

    void setLayoutSettledCallback(Runnable callback) {
        layoutSettledCallback = callback;
    }

    void setMaxExpandChangedCallback(Runnable callback) {
        maxExpandChangedCallback = callback;
    }

    void setPrepareBeforeExpandCallback(Runnable callback) {
        prepareBeforeExpandCallback = callback;
    }

    void setCurtainVisualBoundsChangedCallback(Consumer<View> callback) {
        curtainVisualBoundsChangedCallback = callback;
    }

    private void notifyLayoutSettled() {
        Runnable callback = layoutSettledCallback;
        if (callback == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                callback.run();
            } catch (Throwable ignored) {
            }
        } else {
            mainHandler.post(callback);
        }
    }

    private void schedulePostWakeSettle() {
        mainHandler.removeCallbacks(postWakeSettleRunnable);
        for (long delayMs : POST_WAKE_SETTLE_DELAYS_MS) {
            mainHandler.postDelayed(postWakeSettleRunnable, delayMs);
        }
    }

    private void cancelPostWakeSettle() {
        mainHandler.removeCallbacks(postWakeSettleRunnable);
    }

    private boolean isRevealButtonAnimating() {
        return revealStartedAtMs > 0L && currentRevealButtonAlpha() < 0.999f;
    }

    private void notifyRevealVisualTick() {
        Runnable callback = revealVisualTickCallback;
        if (callback == null) {
            return;
        }
        float currentAlpha = currentRevealButtonAlpha();
        if (Math.abs(currentAlpha - lastNotifiedRevealButtonAlpha) <= 0.001f) {
            return;
        }
        lastNotifiedRevealButtonAlpha = currentAlpha;
        try {
            callback.run();
        } catch (Throwable ignored) {
        }
    }

    void restoreAll() {
        runOnMain(() -> {
            cancelPendingSilentRestore();
            cancelPostWakeSettle();
            cancelIdleTimer();
            cancelChoreographer();
            trackingHiddenCardTap = false;
            pointerDownActive = false;
            lastKnownTimedLyrics = false;
            lastKnownPlaying = false;
            revealStartedAtMs = -1L;
            lastNotifiedRevealButtonAlpha = -1f;
            revealingTransition = false;
            lastPublishedHiddenState = false;
            stateMachine.reset();
            layoutSpring.retarget(0.0, false, true);
            opacitySpring.retarget(1.0, false, true);
            restoreAllCardRecords();
            restoreAllBottomShortcuts();
            pushNotificationCapsuleRestoreState();
            clearAllBgExtraBottom();
            notifyRevealVisualTick();
        });
    }

    private void handleTouchActivity(int action) {
        long now = SystemClock.elapsedRealtime();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!pointerDownActive) {
                pointerDownActive = true;
                applyTransition(stateMachine.onPointerDown(now), now);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (pointerDownActive || stateMachine.isPointerDown()) {
                pointerDownActive = false;
                applyTransition(stateMachine.onPointerUp(now), now);
            }
        }
    }

    private void applyTransition(
            LockscreenImmersiveControlsPolicy.Transition transition, long nowMs) {
        if (transition == null) {
            return;
        }
        cancelIdleTimer();
        if (transition.hasTimer()) {
            mainHandler.postDelayed(idleTimerRunnable, transition.nextTimerDelayMs);
        }

        boolean hidden = transition.controlsHidden;
        boolean animatorsEnabled = areAnimatorsEnabled();
        boolean immediate = transition.immediate || !animatorsEnabled;

        if (transition.deferSilentRestore && !hidden) {
            revealStartedAtMs = -1L;
            revealingTransition = false;
            publishTransitionLogIfNeeded(transition, false, true);
            enterPendingSilentRestore(transition.deferRestoreShortcuts, nowMs);
            return;
        }
        if (pendingSilentRestore) {
            if (!hidden && (!transition.stateChanged || transition.immediate)) {
                return;
            }
            cancelPendingSilentRestore();
        }

        double targetLayout = hidden ? 1.0 : 0.0;
        double targetOpacity = hidden ? 0.0 : 1.0;

        if (!hidden && (lastPublishedHiddenState || opacitySpring.value() < 0.99)) {
            revealingTransition = !immediate;
        } else if (hidden || immediate) {
            revealingTransition = false;
        }
        // Keep the top-left translation icon locked directly to OplusCustomRow alpha like
        // native card controls instead of restarting an independent 150ms+220ms fade timer.
        revealStartedAtMs = -1L;

        publishTransitionLogIfNeeded(transition, hidden, immediate);

        // Use Spring A (k=300, c=40) for both layout and opacity on hide and reveal so the card
        // and lyric viewport stay tightly synchronized with full C1 continuity on reversal.
        layoutSpring.retarget(targetLayout, false, immediate);
        opacitySpring.retarget(targetOpacity, false, immediate);

        if (transition.stateChanged || revealStartedAtMs > 0L) {
            if (transition.stateChanged) {
                lastNotifiedRevealButtonAlpha = -1f;
            }
            notifyRevealVisualTick();
        }

        if (immediate) {
            cancelChoreographer();
            if (!hidden) {
                restoreAllCardRecords();
                restoreAllBottomShortcuts();
                pushNotificationCapsuleRestoreState();
                requestBgContainersLayoutIfChanged(true);
            } else {
                Runnable prepare = prepareBeforeExpandCallback;
                if (prepare != null) {
                    try {
                        prepare.run();
                    } catch (Throwable ignored) {
                    }
                }
                enforceCurrentVisualOnAllTargets();
                requestBgContainersLayoutIfChanged(true);
            }
            notifyLayoutSettled();
            return;
        }

        if (hidden) {
            Runnable prepare = prepareBeforeExpandCallback;
            if (prepare != null) {
                try {
                    prepare.run();
                } catch (Throwable ignored) {
                }
            }
        }
        enforceCurrentVisualOnAllTargets();
        requestBgContainersLayoutIfChanged(false);
        if (!layoutSpring.isSettled() || !opacitySpring.isSettled() || isRevealButtonAnimating()) {
            ensureChoreographer();
        }
    }

    private void stepAnimations(long frameTimeNanos) {
        long prev = lastFrameNanos;
        lastFrameNanos = frameTimeNanos;
        double dtSec = prev > 0L
                ? Math.min(MAX_FRAME_DT_SEC, Math.max(0.0, (frameTimeNanos - prev) / 1_000_000_000.0))
                : (1.0 / 60.0);

        boolean layoutActive = layoutSpring.advance(dtSec);
        boolean opacityActive = opacitySpring.advance(dtSec);
        boolean layoutJustSettled = lastLayoutSpringActive && !layoutActive;
        lastLayoutSpringActive = layoutActive;
        boolean notifyReveal = revealStartedAtMs > 0L;
        boolean revealAnimating = isRevealButtonAnimating();

        if (!stateMachine.areControlsHidden()
                && !layoutActive
                && !opacityActive
                && !revealAnimating
                && layoutSpring.value() <= 0.0005
                && opacitySpring.value() >= 0.9995) {
            revealStartedAtMs = -1L;
            revealingTransition = false;
            restoreAllCardRecords();
            restoreAllBottomShortcuts();
            pushNotificationCapsuleRestoreState();
            requestBgContainersLayoutIfChanged(true);
            if (layoutJustSettled) {
                notifyLayoutSettled();
            }
            notifyRevealVisualTick();
            lastFrameNanos = 0L;
            return;
        }

        enforceCurrentVisualOnAllTargets();
        boolean requestedAny = requestBgContainersLayoutIfChanged(!layoutActive);
        if (layoutJustSettled || (requestedAny && lastRequestedExtraEndpointReached)) {
            notifyLayoutSettled();
        }
        if (notifyReveal || revealAnimating) {
            notifyRevealVisualTick();
        }

        if (layoutActive || opacityActive || revealAnimating) {
            ensureChoreographer();
        } else {
            lastFrameNanos = 0L;
        }
    }

    private void ensureChoreographer() {
        if (choreographerPosted) {
            return;
        }
        choreographerPosted = true;
        if (lastFrameNanos == 0L) {
            lastFrameNanos = System.nanoTime();
        }
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    private void cancelChoreographer() {
        if (choreographerPosted) {
            choreographerPosted = false;
            Choreographer.getInstance().removeFrameCallback(frameCallback);
        }
        lastFrameNanos = 0L;
    }

    private void cancelIdleTimer() {
        mainHandler.removeCallbacks(idleTimerRunnable);
    }

    private boolean shouldApplyShortcutVisuals() {
        return stateMachine.isFeatureEnabled()
                && stateMachine.isHideBottomShortcuts()
                && (stateMachine.areControlsHidden()
                || layoutSpring.value() > 0.0005
                || opacitySpring.value() < 0.9995);
    }

    private void enforceCurrentVisualOnAllTargets() {
        enforceCurrentVisualOnAllCards();
        if (stateMachine.isFeatureEnabled() && stateMachine.isHideBottomShortcuts()) {
            enforceCurrentVisualOnAllShortcuts();
        } else {
            restoreAllBottomShortcuts();
        }
        pushNotificationCapsuleCurtainState();
    }

    private void pushNotificationCapsuleRestoreState() {
        NotificationCapsuleImmersiveBridge bridge = notificationCapsuleBridge;
        if (bridge == null) {
            return;
        }
        bridge.onImmersiveCurtainStateChanged(
                false, false, false, false, true, false, 1.0, 1f, 0f, 0.0);
    }

    private void pushNotificationCapsuleCurtainState() {
        NotificationCapsuleImmersiveBridge bridge = notificationCapsuleBridge;
        if (bridge == null) {
            return;
        }
        if (!stateMachine.isFeatureEnabled() || !stateMachine.isHideNotificationCapsule()) {
            boolean controlsHidden = stateMachine.isFeatureEnabled() && stateMachine.areControlsHidden();
            boolean settled = layoutSpring.isSettled() && opacitySpring.isSettled();
            double layoutVal = stateMachine.isFeatureEnabled() ? layoutSpring.value() : 0.0;
            bridge.onImmersiveCurtainStateChanged(
                    false, false, controlsHidden, false, settled, false, 1.0, 1f, 0f, layoutVal);
            return;
        }
        if (pendingSilentRestore) {
            bridge.onImmersiveCurtainStateChanged(
                    true, true, false, true, true, false, 0.0, 0f, 0f, 1.0);
            return;
        }
        double layoutVal = layoutSpring.value();
        double opacityVal = opacitySpring.value();
        boolean hiddenOrAnimating = stateMachine.areControlsHidden()
                || layoutVal > 0.0005
                || opacityVal < 0.9995;
        if (!hiddenOrAnimating) {
            bridge.onImmersiveCurtainStateChanged(
                    true, false, false, false, true, false, 1.0, 1f, 0f, 0.0);
            return;
        }
        Context ctx = appContextRef.get();
        float density = (ctx != null && ctx.getResources() != null)
                ? ctx.getResources().getDisplayMetrics().density
                : 3f;
        float visualOpacity =
                LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(opacityVal);
        float translationY =
                LockscreenImmersiveControlsPolicy.curtainNotificationCapsuleTranslationYPx(
                        layoutVal, density);
        boolean settled = layoutSpring.isSettled() && opacitySpring.isSettled();
        bridge.onImmersiveCurtainStateChanged(
                true,
                true,
                stateMachine.areControlsHidden(),
                false,
                settled,
                revealingTransition,
                opacitySpring.target(),
                visualOpacity,
                translationY,
                layoutVal);
    }

    private void enforceCurrentVisualOnAllCards() {
        refreshAllBgContainerTargets();
        pruneDeadCards();
        for (CardVisualRecord record : new ArrayList<>(cardRecords.values())) {
            enforceCurrentVisualOnRecord(record);
        }
    }

    private void refreshAllBgContainerTargets() {
        if (bgContainers.isEmpty()) {
            return;
        }
        long nowMs = SystemClock.elapsedRealtime();
        boolean animating = !layoutSpring.isSettled() || !opacitySpring.isSettled();
        for (Map.Entry<ViewGroup, BgContainerRecord> entry : new ArrayList<>(bgContainers.entrySet())) {
            ViewGroup container = entry.getKey();
            BgContainerRecord record = entry.getValue();
            if (container != null && record != null && container.isAttachedToWindow()) {
                View entryView = record.entryViewRef.get();
                ViewGroup stackRow = record.stackRowRef.get();
                if (entryView == null
                        || !entryView.isAttachedToWindow()
                        || stackRow == null
                        || !stackRow.isAttachedToWindow()
                        || cardRecords.isEmpty()
                        || (!animating && (nowMs - record.lastTargetRefreshMs) >= 250L)) {
                    refreshBgContainerTargets(container, record);
                }
            }
        }
    }

    private void enforceCurrentVisualOnAllShortcuts() {
        refreshBottomShortcutTargets();
        for (ShortcutVisualRecord record : new ArrayList<>(shortcutRecords.values())) {
            enforceCurrentVisualOnShortcutRecord(record);
        }
    }

    private void enforceCurrentVisualOnShortcutRecord(ShortcutVisualRecord record) {
        if (record == null) {
            return;
        }
        View view = record.viewRef.get();
        if (view == null || !view.isAttachedToWindow()) {
            record.detachPreDrawGuard(view);
            shortcutRecords.remove(view);
            return;
        }
        if (!stateMachine.isFeatureEnabled() || !stateMachine.isHideBottomShortcuts()) {
            record.restore();
            return;
        }
        if (pendingSilentRestore) {
            if (!pendingSilentRestoreShortcuts || !view.isShown()) {
                record.restore();
                return;
            }
            record.applyVisual(0f, 0f, 1f, true);
            return;
        }
        double layoutVal = layoutSpring.value();
        double opacityVal = opacitySpring.value();
        if (!stateMachine.areControlsHidden() && layoutVal <= 0.0005 && opacityVal >= 0.9995) {
            record.restore();
            return;
        }
        float opacity = LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(opacityVal);
        float density = view.getResources().getDisplayMetrics().density;
        float translationY =
                LockscreenImmersiveControlsPolicy.curtainShortcutTranslationYPx(layoutVal, density);
        float scale = 1f;
        boolean hitBlocked = LockscreenImmersiveControlsPolicy.isCardHitBlocked(opacity);
        record.applyVisual(opacity, translationY, scale, hitBlocked);
    }

    private void restoreAllBottomShortcuts() {
        for (ShortcutVisualRecord record : new ArrayList<>(shortcutRecords.values())) {
            if (record != null) {
                record.restore();
            }
        }
    }

    private void refreshBottomShortcutTargets() {
        Set<View> active = new LinkedHashSet<>(4);
        Object styleCtrl = styleBaseUIControllerRef.get();
        if (styleCtrl != null) {
            addShortcutCandidate(active, invokeNoArgCached(
                    styleCtrl, getStartButtonMethodCache, "getStartButton"));
            addShortcutCandidate(active, invokeNoArgCached(
                    styleCtrl, getEndButtonMethodCache, "getEndButton"));
        }
        Object bottomCtrl = bottomAreaControllerRef.get();
        if (bottomCtrl != null) {
            addShortcutCandidate(active, invokeNoArgCached(
                    bottomCtrl, findStartButtonMethodCache, "findStartButton"));
            addShortcutCandidate(active, invokeNoArgCached(
                    bottomCtrl, findEndButtonMethodCache, "findEndButton"));
        }
        ViewGroup bottomArea = bottomAreaViewRef.get();
        if (bottomArea != null && active.isEmpty()) {
            Context ctx = bottomArea.getContext();
            int startId = resolveSystemUiViewId(ctx, "start_button", true);
            if (startId != 0) {
                addShortcutCandidate(active, bottomArea.findViewById(startId));
            }
            int endId = resolveSystemUiViewId(ctx, "end_button", false);
            if (endId != 0) {
                addShortcutCandidate(active, bottomArea.findViewById(endId));
            }
        }

        Iterator<Map.Entry<View, ShortcutVisualRecord>> it = shortcutRecords.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<View, ShortcutVisualRecord> entry = it.next();
            View existing = entry.getKey();
            if (existing == null
                    || !existing.isAttachedToWindow()
                    || (!active.isEmpty() && !active.contains(existing))) {
                if (entry.getValue() != null) {
                    entry.getValue().restore();
                }
                it.remove();
            }
        }
        for (View candidate : active) {
            if (!shortcutRecords.containsKey(candidate)) {
                shortcutRecords.put(candidate, new ShortcutVisualRecord(candidate));
            }
        }
    }

    private static void addShortcutCandidate(Set<View> target, Object candidate) {
        if (candidate instanceof View) {
            View view = (View) candidate;
            if (view.isAttachedToWindow()) {
                target.add(view);
            }
        }
    }

    @SuppressLint("DiscouragedApi") // Looks up ColorOS SystemUI start_button/end_button IDs at runtime.
    private int resolveSystemUiViewId(Context context, String name, boolean isStart) {
        int cached = isStart ? cachedStartButtonId : cachedEndButtonId;
        if (cached != 0) {
            return cached;
        }
        Context target = context != null ? context : appContextRef.get();
        if (target == null || target.getResources() == null) {
            return 0;
        }
        int id = target.getResources().getIdentifier(name, "id", "com.android.systemui");
        if (id == 0 && target.getPackageName() != null) {
            id = target.getResources().getIdentifier(name, "id", target.getPackageName());
        }
        if (id != 0) {
            if (isStart) {
                cachedStartButtonId = id;
            } else {
                cachedEndButtonId = id;
            }
        }
        return id;
    }

    private void enforceCurrentVisualOnRecord(CardVisualRecord record) {
        if (record == null) {
            return;
        }
        ViewGroup card = record.cardRef.get();
        if (card == null || card == statusBarCardRef.get()) {
            return;
        }
        if (pendingSilentRestore) {
            if (isCardReadyForSilentRestore(card)) {
                record.restore();
                return;
            }
            record.applyVisual(0f, 0f, 0f, 1f, true, false, true);
            return;
        }
        double layoutVal = layoutSpring.value();
        double opacityVal = opacitySpring.value();
        if (!stateMachine.areControlsHidden() && layoutVal <= 0.0005 && opacityVal >= 0.9995) {
            record.restore();
            return;
        }
        float opacity = LockscreenImmersiveControlsPolicy.synchronizedCardVisualOpacity(opacityVal);
        float blurFraction = LockscreenImmersiveControlsPolicy.cardBlurFraction(
                opacity, revealingTransition);
        float density = card.getResources().getDisplayMetrics().density;
        int maxExpandPx = resolveCardMaxExpandPx(card);
        int cardHeightPx = resolveCardHeightPx(card);
        float translationY = LockscreenImmersiveControlsPolicy.curtainCardTranslationYPx(
                layoutVal, maxExpandPx, cardHeightPx, density);
        float scale = 1f;
        boolean hitBlocked = LockscreenImmersiveControlsPolicy.isCardHitBlocked(opacity);
        boolean settled = layoutSpring.isSettled() && opacitySpring.isSettled();
        boolean childrenVisible = LockscreenImmersiveControlsPolicy.resolveCardChildrenVisible(
                hitBlocked, settled);
        record.applyVisual(opacity, blurFraction, translationY, scale, hitBlocked, childrenVisible, settled);
    }

    private BgContainerRecord findBgContainerRecordForCard(ViewGroup card) {
        BgContainerRecord fallback = null;
        for (BgContainerRecord record : bgContainers.values()) {
            if (record == null) {
                continue;
            }
            ViewGroup container = record.containerRef.get();
            if (container == null || !container.isAttachedToWindow()) {
                continue;
            }
            if (card != null && record.stackRowRef.get() == card) {
                return record;
            }
            if (fallback == null && record.lastMaxExpandPx > 0) {
                fallback = record;
            }
        }
        return fallback;
    }

    private int resolveCardMaxExpandPx(ViewGroup card) {
        BgContainerRecord record = findBgContainerRecordForCard(card);
        if (record == null) {
            return 0;
        }
        if (record.lastMaxExpandPx > 0) {
            return record.lastMaxExpandPx;
        }
        ViewGroup container = record.containerRef.get();
        View entryView = record.entryViewRef.get();
        ViewGroup stackRow = record.stackRowRef.get();
        if (container != null && entryView != null && entryView.isAttachedToWindow()) {
            int computed = computeMaxExpandPx(container, record, entryView, stackRow);
            if (computed > 0) {
                record.lastMaxExpandPx = computed;
                return computed;
            }
        }
        return 0;
    }

    private int resolveCardHeightPx(ViewGroup card) {
        BgContainerRecord record = findBgContainerRecordForCard(card);
        if (record != null && record.lastCardHeightPx > 0) {
            return record.lastCardHeightPx;
        }
        return card == null ? 0 : readCardContentHeight(card);
    }

    private void restoreAllCardRecords() {
        for (CardVisualRecord record : new ArrayList<>(cardRecords.values())) {
            if (record != null) {
                record.restore();
            }
        }
        restoreAllBottomShortcuts();
    }

    private boolean requestBgContainersLayoutIfChanged(boolean forceSettled) {
        double progress = layoutSpring.value();
        boolean requestedAny = false;
        lastRequestedExtraEndpointReached = false;
        long nowMs = SystemClock.elapsedRealtime();
        Iterator<Map.Entry<ViewGroup, BgContainerRecord>> it = bgContainers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<ViewGroup, BgContainerRecord> entry = it.next();
            ViewGroup container = entry.getKey();
            BgContainerRecord record = entry.getValue();
            if (container == null || record == null || !container.isAttachedToWindow()) {
                if (record != null) {
                    releaseCurtainTrim(container, record, true);
                }
                it.remove();
                continue;
            }
            View entryView = record.entryViewRef.get();
            if (entryView == null) {
                releaseCurtainTrim(container, record, true);
                if (record.layoutExtraBottomPx != 0 || record.visibleExtraBottomPx != 0) {
                    record.layoutExtraBottomPx = 0;
                    record.visibleExtraBottomPx = 0;
                    container.requestLayout();
                    requestedAny = true;
                }
                continue;
            }
            int maxExpand = record.lastMaxExpandPx > 0
                    ? record.lastMaxExpandPx
                    : Math.max(0, record.lastCardHeightPx);
            int targetExtra = (!stateMachine.isFeatureEnabled() || progress <= 0.0005)
                    ? 0
                    : LockscreenImmersiveControlsPolicy.synchronizedExtraBottomPx(progress, maxExpand);
            boolean reachedEndpoint = forceSettled
                    || (stateMachine.areControlsHidden()
                            ? (maxExpand > 0 && targetExtra >= maxExpand)
                            : (targetExtra == 0));

            if (forceSettled || reachedEndpoint) {
                if (targetExtra == 0) {
                    if (record.layoutExtraBottomPx != 0 || record.visibleExtraBottomPx != 0) {
                        record.visibleExtraBottomPx = 0;
                        View visibleRecycler = resolveVisibleLyricsRecycler(record, entryView);
                        if ((!forceSettled || container.isLaidOut())
                                && (record.curtainTrimActive || record.pendingReleaseClipAfterLayout)
                                && record.layoutExtraBottomPx > 0) {
                            applyCurtainTrim(record, record.layoutExtraBottomPx);
                            releaseCurtainTrim(container, record, false);
                        } else {
                            releaseCurtainTrim(container, record, true);
                            record.layoutExtraBottomPx = 0;
                        }
                        if (visibleRecycler != null) {
                            enqueuePendingSettledBlurSync(visibleRecycler);
                            lastRequestedExtraEndpointReached = true;
                        }
                        container.requestLayout();
                        requestedAny = true;
                    } else {
                        releaseCurtainTrim(container, record, true);
                    }
                    continue;
                }
                // Settled hidden (or forced endpoint with targetExtra > 0).
                if ((record.curtainTrimActive || record.pendingReleaseClipAfterLayout)
                        && record.layoutExtraBottomPx == maxExpand
                        && targetExtra == maxExpand) {
                    releaseCurtainTrim(container, record, true);
                    record.visibleExtraBottomPx = maxExpand;
                    View visibleRecycler = resolveVisibleLyricsRecycler(record, entryView);
                    if (visibleRecycler != null) {
                        pendingSettledBlurSync.remove(visibleRecycler);
                        lastRequestedExtraEndpointReached = true;
                    }
                    requestedAny = true;
                    continue;
                }
                releaseCurtainTrim(container, record, true);
                if (targetExtra != record.layoutExtraBottomPx || targetExtra != record.visibleExtraBottomPx) {
                    View visibleRecycler = resolveVisibleLyricsRecycler(record, entryView);
                    if (visibleRecycler == null) {
                        if (record.layoutExtraBottomPx != 0 || record.visibleExtraBottomPx != 0) {
                            record.layoutExtraBottomPx = 0;
                            record.visibleExtraBottomPx = 0;
                            container.requestLayout();
                            requestedAny = true;
                        }
                        continue;
                    }
                    enqueuePendingSettledBlurSync(visibleRecycler);
                    lastRequestedExtraEndpointReached = true;
                    container.requestLayout();
                    requestedAny = true;
                }
                continue;
            }

            // Animating between 0 and maxExpandPx.
            if (maxExpand <= 0) {
                releaseCurtainTrim(container, record, true);
                continue;
            }
            View visibleRecycler = resolveVisibleLyricsRecycler(record, entryView);
            if (visibleRecycler == null) {
                releaseCurtainTrim(container, record, true);
                if (record.layoutExtraBottomPx != 0 || record.visibleExtraBottomPx != 0) {
                    record.layoutExtraBottomPx = 0;
                    record.visibleExtraBottomPx = 0;
                    container.requestLayout();
                    requestedAny = true;
                }
                continue;
            }
            if (record.layoutExtraBottomPx == maxExpand) {
                record.pendingReleaseClipAfterLayout = false;
                if (!record.curtainTrimActive) {
                    if (captureCurtainChain(record, entryView, visibleRecycler, maxExpand)) {
                        record.curtainTrimActive = true;
                        record.lastCurtainBlurSyncExtraPx = -1;
                        record.lastCurtainBlurSyncMs = nowMs;
                        ensureCurtainPreDrawGuard(container, record);
                    }
                }
                if (record.curtainTrimActive) {
                    int trimPx = LockscreenImmersiveControlsPolicy.curtainVisualTrimPx(
                            record.layoutExtraBottomPx, targetExtra);
                    applyCurtainTrim(record, trimPx);
                    record.visibleExtraBottomPx = targetExtra;
                    float density = container.getResources() != null
                            ? container.getResources().getDisplayMetrics().density
                            : 3f;
                    int quantizedExtra = LockscreenImmersiveControlsPolicy.quantizeCurtainBlurExtraPx(
                            targetExtra, record.layoutExtraBottomPx, density);
                    if (quantizedExtra != record.lastCurtainBlurSyncExtraPx) {
                        record.lastCurtainBlurSyncExtraPx = quantizedExtra;
                        record.lastCurtainBlurSyncMs = nowMs;
                        Consumer<View> callback = curtainVisualBoundsChangedCallback;
                        if (callback != null) {
                            try {
                                callback.accept(visibleRecycler);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                    continue;
                }
                // Fallback if hierarchy chain could not be captured.
                if (Math.abs(targetExtra - record.layoutExtraBottomPx)
                        >= LockscreenImmersiveControlsPolicy.BG_EXPAND_ANIMATING_MIN_DELTA_PX) {
                    container.requestLayout();
                    requestedAny = true;
                }
                continue;
            }

            // Frame 0 expand: switch to H_full once so subsequent frames clip at 120fps with zero layout.
            record.curtainTrimActive = true;
            record.curtainTrimApplied = false;
            record.pendingReleaseClipAfterLayout = false;
            record.visibleExtraBottomPx = targetExtra;
            record.lastCurtainBlurSyncExtraPx = -1;
            container.requestLayout();
            requestedAny = true;
        }
        return requestedAny;
    }

    private void enqueuePendingSettledBlurSync(View visibleRecycler) {
        if (++nextSettledBlurSyncGeneration <= 0) {
            nextSettledBlurSyncGeneration = 1;
        }
        pendingSettledBlurSync.put(visibleRecycler, nextSettledBlurSyncGeneration);
    }

    private boolean captureCurtainChain(
            BgContainerRecord record, View entryView, View recycler, int fullExtraPx) {
        if (record == null || entryView == null || recycler == null || fullExtraPx <= 0) {
            return false;
        }
        List<View> chain = new ArrayList<>(8);
        View cursor = recycler;
        boolean reachedEntry = false;
        for (int depth = 0; cursor != null && depth < 12; depth++) {
            int height = cursor.getBottom() - cursor.getTop();
            if (height <= fullExtraPx) {
                return false;
            }
            chain.add(cursor);
            if (cursor == entryView) {
                reachedEntry = true;
                break;
            }
            ViewParent parent = cursor.getParent();
            cursor = parent instanceof View ? (View) parent : null;
        }
        if (!reachedEntry || chain.isEmpty()) {
            return false;
        }
        if (record.curtainClipRects != null
                && record.curtainClipRects.length == chain.size()
                && record.curtainChain.size() == chain.size()) {
            boolean sameChain = true;
            for (int i = 0; i < chain.size(); i++) {
                if (record.curtainChain.get(i).get() != chain.get(i)) {
                    sameChain = false;
                    break;
                }
            }
            if (sameChain) {
                return true;
            }
        }
        for (WeakReference<View> prevRef : record.curtainChain) {
            View prev = prevRef.get();
            if (prev != null && !chain.contains(prev) && prev.getClipBounds(scratchRect)) {
                prev.setClipBounds(null);
            }
        }
        record.curtainChain.clear();
        record.curtainClipRects = new Rect[chain.size()];
        for (int i = 0; i < chain.size(); i++) {
            record.curtainChain.add(new WeakReference<>(chain.get(i)));
            record.curtainClipRects[i] = new Rect();
        }
        return true;
    }

    private void applyCurtainTrim(BgContainerRecord record, int trimPx) {
        if (record == null || record.curtainClipRects == null) {
            return;
        }
        int safeTrim = Math.max(0, trimPx);
        boolean trimChanged = !record.curtainTrimApplied || record.curtainAppliedTrimPx != safeTrim;
        int size = Math.min(record.curtainChain.size(), record.curtainClipRects.length);
        for (int i = 0; i < size; i++) {
            View v = record.curtainChain.get(i).get();
            if (v == null || !v.isAttachedToWindow()) {
                continue;
            }
            if (safeTrim <= 0) {
                if (v.getClipBounds(scratchRect)) {
                    v.setClipBounds(null);
                }
                continue;
            }
            int w = v.getWidth();
            int h = v.getHeight();
            if (w <= 0 || h <= 0) {
                continue;
            }
            int targetH = Math.max(1, h - safeTrim);
            Rect r = record.curtainClipRects[i];
            r.set(0, 0, w, targetH);
            if (!v.getClipBounds(scratchRect) || !r.equals(scratchRect)) {
                v.setClipBounds(r);
            }
        }
        record.curtainAppliedTrimPx = safeTrim;
        record.curtainTrimApplied = true;
        refreshAnyCurtainClipActive();
        if (trimChanged && !record.curtainChain.isEmpty()) {
            View recycler = record.curtainChain.get(0).get();
            if (recycler != null && recycler.isAttachedToWindow() && recycler.isVerticalFadingEdgeEnabled()) {
                recycler.invalidate();
            }
        }
    }

    private void ensureCurtainPreDrawGuard(ViewGroup container, BgContainerRecord record) {
        if (container == null || record == null || record.curtainPreDrawGuard != null) {
            return;
        }
        record.curtainPreDrawGuard = attachPreDrawGuard(container, () -> {
            if (record.pendingReleaseClipAfterLayout) {
                View entryView = record.entryViewRef.get();
                if (record.layoutExtraBottomPx <= 0
                        && (entryView == null
                                || record.lastBaseHeightPx <= 0
                                || entryView.getHeight() <= record.lastBaseHeightPx + 1)) {
                    releaseCurtainTrim(container, record, true);
                } else {
                    applyCurtainTrim(record, record.curtainAppliedTrimPx);
                }
                return;
            }
            if (record.curtainTrimActive && record.curtainTrimApplied) {
                applyCurtainTrim(record, record.curtainAppliedTrimPx);
            }
        });
    }

    private void releaseCurtainTrim(
            ViewGroup container, BgContainerRecord record, boolean clearClipNow) {
        if (record == null) {
            return;
        }
        if (!clearClipNow && !record.curtainChain.isEmpty()) {
            record.curtainTrimActive = false;
            record.pendingReleaseClipAfterLayout = true;
            ensureCurtainPreDrawGuard(container, record);
            refreshAnyCurtainClipActive();
            return;
        }
        for (int i = 0; i < record.curtainChain.size(); i++) {
            View v = record.curtainChain.get(i).get();
            if (v != null && v.getClipBounds(scratchRect)) {
                v.setClipBounds(null);
                if (i == 0 && v.isAttachedToWindow() && v.isVerticalFadingEdgeEnabled()) {
                    v.invalidate();
                }
            }
        }
        ViewTreeObserver.OnPreDrawListener listener = record.curtainPreDrawGuard;
        record.curtainPreDrawGuard = null;
        detachPreDrawListener(container, listener);
        record.curtainChain.clear();
        record.curtainClipRects = null;
        record.curtainTrimActive = false;
        record.curtainTrimApplied = false;
        record.pendingReleaseClipAfterLayout = false;
        record.curtainAppliedTrimPx = 0;
        record.lastCurtainBlurSyncExtraPx = -1;
        refreshAnyCurtainClipActive();
    }

    private void refreshAnyCurtainClipActive() {
        boolean active = false;
        for (BgContainerRecord rec : bgContainers.values()) {
            if (rec != null && (rec.curtainTrimActive || rec.pendingReleaseClipAfterLayout)) {
                active = true;
                break;
            }
        }
        anyCurtainClipActive = active;
    }

    private void clearAllBgExtraBottom() {
        for (Map.Entry<ViewGroup, BgContainerRecord> entry : new ArrayList<>(bgContainers.entrySet())) {
            ViewGroup container = entry.getKey();
            BgContainerRecord record = entry.getValue();
            if (record != null) {
                releaseCurtainTrim(container, record, true);
                if (record.layoutExtraBottomPx != 0 || record.visibleExtraBottomPx != 0) {
                    record.layoutExtraBottomPx = 0;
                    record.visibleExtraBottomPx = 0;
                    if (container != null && container.isAttachedToWindow()) {
                        container.requestLayout();
                    }
                }
            }
        }
    }

    private void registerCardContainer(ViewGroup target, boolean isCanonicalRow) {
        if (target == null || target == statusBarCardRef.get()) {
            return;
        }
        if (isCanonicalRow) {
            // If an inner MediaPlayerCardPageRootView fallback record existed, restore & replace it.
            for (Iterator<Map.Entry<ViewGroup, CardVisualRecord>> it = cardRecords.entrySet().iterator();
                    it.hasNext(); ) {
                Map.Entry<ViewGroup, CardVisualRecord> existing = it.next();
                ViewGroup view = existing.getKey();
                if (view != null && view != target && isDescendantOf(view, target)) {
                    existing.getValue().restore();
                    it.remove();
                }
            }
        } else {
            for (ViewGroup existing : cardRecords.keySet()) {
                if (existing != null && existing != target && isDescendantOf(target, existing)) {
                    return;
                }
            }
        }
        CardVisualRecord record = cardRecords.get(target);
        if (record == null) {
            record = new CardVisualRecord(target);
            cardRecords.put(target, record);
        }
        if (pendingSilentRestore
                || stateMachine.areControlsHidden()
                || !layoutSpring.isSettled()
                || !opacitySpring.isSettled()) {
            enforceCurrentVisualOnRecord(record);
        }
    }

    private void publishTransitionLogIfNeeded(
            LockscreenImmersiveControlsPolicy.Transition transition,
            boolean hidden,
            boolean immediate) {
        if (transition.stateChanged || lastPublishedHiddenState != hidden) {
            lastPublishedHiddenState = hidden;
            StructuredBridgeLog.info(
                    BridgeDebugArea.MEDIA,
                    BridgeEvents.SURFACE_STATE_CHANGED,
                    "Lockscreen immersive controls "
                            + (hidden ? "hidden" : "visible")
                            + ", immediate=" + immediate);
        }
    }

    private boolean hasAnyDirtyCardRecord() {
        for (CardVisualRecord record : cardRecords.values()) {
            if (record != null && record.dirty) {
                return true;
            }
        }
        return false;
    }

    private void enterPendingSilentRestore(boolean includeShortcuts, long nowMs) {
        mainHandler.removeCallbacks(silentRestoreCheckRunnable);
        cancelIdleTimer();
        cancelChoreographer();
        pendingSilentRestore = true;
        pendingSilentRestoreShortcuts = includeShortcuts;
        silentRestoreStartedAtMs = nowMs;
        layoutSpring.retarget(0.0, false, true);
        opacitySpring.retarget(0.0, true, true);
        clearAllBgExtraBottom();
        if (!includeShortcuts) {
            restoreAllBottomShortcuts();
        }
        tryFlushPendingSilentRestore(false);
        if (!pendingSilentRestore) {
            return;
        }
        enforceCurrentVisualOnAllCards();
        if (includeShortcuts) {
            enforceCurrentVisualOnAllShortcuts();
        }
        pushNotificationCapsuleCurtainState();
        notifyRevealVisualTick();
        for (long delayMs : SILENT_RESTORE_CHECK_DELAYS_MS) {
            mainHandler.postDelayed(silentRestoreCheckRunnable, delayMs);
        }
    }

    private void cancelPendingSilentRestore() {
        mainHandler.removeCallbacks(silentRestoreCheckRunnable);
        pendingSilentRestore = false;
        pendingSilentRestoreShortcuts = false;
        silentRestoreStartedAtMs = -1L;
    }

    private void tryFlushPendingSilentRestore(boolean allowFallbackRestore) {
        if (!pendingSilentRestore) {
            return;
        }
        boolean waitingAny = false;
        boolean unlockedFallback = allowFallbackRestore && !stateMachine.isKeyguardLocked();
        for (CardVisualRecord record : new ArrayList<>(cardRecords.values())) {
            if (record == null || !record.dirty) {
                continue;
            }
            ViewGroup card = record.cardRef.get();
            boolean systemZeroOrOff = isCardReadyForSilentRestore(card);
            boolean capsuleSafeRestore = allowFallbackRestore
                    && !pendingSilentRestoreShortcuts
                    && !stateMachine.areControlsHidden()
                    && !stateMachine.isLyricModeActive()
                    && !stateMachine.isSystemUiSuppressed()
                    && (card == null || !readSystemUiCardState(card).systemHidden);
            if (systemZeroOrOff || unlockedFallback || capsuleSafeRestore) {
                record.restore();
            } else {
                waitingAny = true;
            }
        }
        if (pendingSilentRestoreShortcuts) {
            for (ShortcutVisualRecord record : new ArrayList<>(shortcutRecords.values())) {
                if (record == null || !record.dirty) {
                    continue;
                }
                View view = record.viewRef.get();
                if (view == null
                        || !view.isAttachedToWindow()
                        || !view.isShown()
                        || unlockedFallback) {
                    record.restore();
                } else {
                    waitingAny = true;
                }
            }
        }
        if (!waitingAny || unlockedFallback) {
            cancelPendingSilentRestore();
            opacitySpring.retarget(1.0, false, true);
            pushNotificationCapsuleCurtainState();
        }
    }

    private boolean isCardReadyForSilentRestore(ViewGroup card) {
        if (card == null || !card.isAttachedToWindow() || !card.isShown()) {
            return true;
        }
        return readSystemUiCardState(card).alphaZero;
    }

    private SystemUiCardState readSystemUiCardState(ViewGroup card) {
        Object viewState = invokeNoArgCached(card, getViewStateMethodCache, "getViewState");
        return readSystemUiCardStateFromViewState(viewState);
    }

    private SystemUiCardState readSystemUiCardStateFromViewState(Object viewState) {
        if (viewState == null) {
            return SystemUiCardState.NONE;
        }
        boolean hidden = readBooleanField(viewState, viewStateHiddenFieldCache, "hidden", false);
        boolean gone = readBooleanField(viewState, viewStateGoneFieldCache, "gone", false);
        float alpha = readFloatField(viewState, viewStateAlphaFieldCache, "mAlpha", Float.NaN);
        float yTranslation = readFloatField(
                viewState, viewStateYTranslationFieldCache, "mYTranslation", Float.NaN);
        float scaleX = readFloatField(viewState, viewStateScaleXFieldCache, "mScaleX", Float.NaN);
        float scaleY = readFloatField(viewState, viewStateScaleYFieldCache, "mScaleY", Float.NaN);
        boolean alphaZero = Float.isFinite(alpha) && alpha <= 0.01f;
        boolean systemHidden = hidden || gone || alphaZero;
        return new SystemUiCardState(true, systemHidden, alphaZero, alpha, yTranslation, scaleX, scaleY);
    }

    private static final class SystemUiCardState {
        static final SystemUiCardState NONE =
                new SystemUiCardState(false, false, false, 1f, Float.NaN, Float.NaN, Float.NaN);
        final boolean hasState;
        final boolean systemHidden;
        final boolean alphaZero;
        final float alpha;
        final float yTranslation;
        final float scaleX;
        final float scaleY;

        SystemUiCardState(
                boolean hasState,
                boolean systemHidden,
                boolean alphaZero,
                float alpha,
                float yTranslation,
                float scaleX,
                float scaleY) {
            this.hasState = hasState;
            this.systemHidden = systemHidden;
            this.alphaZero = alphaZero;
            this.alpha = alpha;
            this.yTranslation = yTranslation;
            this.scaleX = scaleX;
            this.scaleY = scaleY;
        }
    }

    private void pruneDeadCards() {
        Iterator<Map.Entry<ViewGroup, CardVisualRecord>> it = cardRecords.entrySet().iterator();
        while (it.hasNext()) {
            ViewGroup view = it.next().getKey();
            if (view == null || view == statusBarCardRef.get()) {
                it.remove();
            }
        }
    }

    private boolean isPointInsideHiddenBottomShortcut(float rawX, float rawY) {
        if (!stateMachine.isHideBottomShortcuts()) {
            return false;
        }
        for (ShortcutVisualRecord record : shortcutRecords.values()) {
            if (record == null || !record.dirty) {
                continue;
            }
            View view = record.viewRef.get();
            if (view == null
                    || !view.isAttachedToWindow()
                    || view.getWidth() <= 0
                    || view.getHeight() <= 0) {
                continue;
            }
            view.getLocationOnScreen(scratchLocation);
            int left = scratchLocation[0];
            int top = scratchLocation[1];
            scratchRect.set(left, top, left + view.getWidth(), top + view.getHeight());
            if (!scratchRect.isEmpty()
                    && rawX >= scratchRect.left
                    && rawX <= scratchRect.right
                    && rawY >= scratchRect.top
                    && rawY <= scratchRect.bottom) {
                return true;
            }
        }
        return false;
    }

    boolean isPointInsideControlCard(float rawX, float rawY) {
        for (ViewGroup card : cardRecords.keySet()) {
            if (card == null
                    || card == statusBarCardRef.get()
                    || !card.isAttachedToWindow()
                    || !card.isShown()
                    || card.getAlpha() <= 0.01f) {
                continue;
            }
            card.getLocationOnScreen(scratchLocation);
            int left = scratchLocation[0];
            int top = scratchLocation[1];
            scratchRect.set(left, top, left + card.getWidth(), top + card.getHeight());
            if (!scratchRect.isEmpty()
                    && rawX >= scratchRect.left
                    && rawX <= scratchRect.right
                    && rawY >= scratchRect.top
                    && rawY <= scratchRect.bottom) {
                return true;
            }
        }
        return false;
    }

    boolean computeBottomShortcutSafeHorizontalBounds(View parentView, int[] outSafeLeftRight) {
        if (parentView == null
                || outSafeLeftRight == null
                || outSafeLeftRight.length < 2
                || parentView.getWidth() <= 0) {
            return false;
        }
        parentView.getLocationOnScreen(scratchLocation);
        int parentLeftOnScreen = scratchLocation[0];
        int parentWidth = parentView.getWidth();
        int midpoint = parentWidth / 2;
        int clearancePx = dp(parentView.getContext(), 8f);
        int safeLeft = dp(parentView.getContext(), 20f);
        int safeRight = parentWidth - dp(parentView.getContext(), 20f);
        boolean foundAny = false;
        for (View view : shortcutRecords.keySet()) {
            if (view == null
                    || !view.isAttachedToWindow()
                    || view.getVisibility() != View.VISIBLE
                    || view.getAlpha() <= 0.05f
                    || view.getWidth() <= 0) {
                continue;
            }
            view.getLocationOnScreen(scratchLocation);
            int viewLeft = scratchLocation[0] - parentLeftOnScreen;
            int viewRight = viewLeft + view.getWidth();
            int centerX = (viewLeft + viewRight) / 2;
            foundAny = true;
            if (centerX < midpoint) {
                safeLeft = Math.max(safeLeft, viewRight + clearancePx);
            } else {
                safeRight = Math.min(safeRight, viewLeft - clearancePx);
            }
        }
        if (!foundAny || safeRight <= safeLeft) {
            return false;
        }
        outSafeLeftRight[0] = safeLeft;
        outSafeLeftRight[1] = safeRight;
        return true;
    }

    private boolean isPointInsideHiddenCard(float rawX, float rawY) {
        for (Map.Entry<ViewGroup, CardVisualRecord> entry : cardRecords.entrySet()) {
            ViewGroup card = entry.getKey();
            CardVisualRecord record = entry.getValue();
            if (card == null || !card.isAttachedToWindow() || !card.isShown()) {
                continue;
            }
            if (card == statusBarCardRef.get()) {
                continue;
            }
            card.getLocationOnScreen(scratchLocation);
            int left = scratchLocation[0];
            int offsetY = record != null ? Math.round(record.lastAppliedDeltaY) : 0;
            int top = scratchLocation[1] - offsetY;
            scratchRect.set(left, top, left + card.getWidth(), top + card.getHeight());
            if (!scratchRect.isEmpty()
                    && rawX >= scratchRect.left
                    && rawX <= scratchRect.right
                    && rawY >= scratchRect.top
                    && rawY <= scratchRect.bottom) {
                return true;
            }
        }
        return false;
    }

    private void refreshBgContainerTargets(ViewGroup bgContainer, BgContainerRecord record) {
        record.lastTargetRefreshMs = SystemClock.elapsedRealtime();
        Object ambientState = readObjectField(bgContainer, ambientStateFieldCache, "ambientState");
        if (ambientState == null) {
            return;
        }
        Object targetEntry = null;
        Object rawList = invokeNoArgCached(ambientState, entriesMethodCache, "getAllSizeNormalEntries");
        if (rawList instanceof List<?>) {
            for (Object item : (List<?>) rawList) {
                if (item != null && readIntField(item, cardTypeFieldCache, "cardType", -1) == CARD_TYPE_IMMERSIVE_MEDIA) {
                    targetEntry = item;
                    break;
                }
            }
        }
        if (targetEntry == null) {
            Object showing = invokeNoArgCached(ambientState, showingEntryMethodCache, "getShowingEntry");
            if (showing != null && readIntField(showing, cardTypeFieldCache, "cardType", -1) == CARD_TYPE_IMMERSIVE_MEDIA) {
                targetEntry = showing;
            }
        }
        if (targetEntry == null) {
            return;
        }
        Object entryViewObj = invokeNoArgCached(targetEntry, entryViewMethodCache, "getView");
        if (entryViewObj instanceof View) {
            record.entryViewRef = new WeakReference<>((View) entryViewObj);
        }
        record.recyclerCacheDirty = true;
        Object stackViewObj = invokeNoArgCached(targetEntry, entryStackViewMethodCache, "getStackView");
        if (stackViewObj instanceof ViewGroup) {
            ViewGroup stackRow = (ViewGroup) stackViewObj;
            record.stackRowRef = new WeakReference<>(stackRow);
            registerCardContainer(stackRow, true);
            int measured = readCardContentHeight(stackRow);
            if (measured > 0) {
                record.lastCardHeightPx = measured;
            }
        }
    }

    private void registerBgContainerFromRecycler(View recycler) {
        if (recycler == null) {
            return;
        }
        ViewGroup bgContainer = findAncestorByClassName(recycler, IMMERSIVE_BG_CONTAINER_CLASS, 14);
        if (bgContainer == null) {
            return;
        }
        recyclerToBgContainer.put(recycler, new WeakReference<>(bgContainer));
        BgContainerRecord record = bgContainers.get(bgContainer);
        if (record == null) {
            record = new BgContainerRecord(bgContainer);
            bgContainers.put(bgContainer, record);
        }
        refreshBgContainerTargets(bgContainer, record);
    }

    private BgContainerRecord resolveBgContainerForRecycler(View recyclerView) {
        WeakReference<ViewGroup> cachedRef = recyclerToBgContainer.get(recyclerView);
        ViewGroup cachedContainer = cachedRef == null ? null : cachedRef.get();
        if (cachedContainer != null) {
            BgContainerRecord rec = bgContainers.get(cachedContainer);
            if (rec != null) {
                return rec;
            }
        }
        View cursor = recyclerView;
        for (int depth = 0; cursor != null && depth < 14; depth++) {
            if (cursor instanceof ViewGroup) {
                BgContainerRecord found = bgContainers.get((ViewGroup) cursor);
                if (found != null) {
                    recyclerToBgContainer.put(recyclerView, new WeakReference<>((ViewGroup) cursor));
                    return found;
                }
            }
            ViewParent parent = cursor.getParent();
            cursor = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private int readCardContentHeight(View stackView) {
        Object heightObj = invokeNoArgCached(
                stackView, contentHeightMethodCache, "getContentLayoutMeasuredHeight");
        if (heightObj instanceof Number) {
            int val = ((Number) heightObj).intValue();
            if (val > 0) {
                return val;
            }
        }
        return stackView.getMeasuredHeight();
    }

    private void invalidateRecyclerCaches(View view, boolean includeNullCached) {
        for (BgContainerRecord record : bgContainers.values()) {
            if (record == null) {
                continue;
            }
            if (view == null) {
                record.recyclerCacheDirty = true;
                continue;
            }
            View entryView = record.entryViewRef.get();
            View cached = record.cachedLyricsRecyclerRef.get();
            if (entryView == view
                    || cached == view
                    || (includeNullCached && cached == null)
                    || isDescendantOrSelf(view, entryView)) {
                record.recyclerCacheDirty = true;
            }
        }
    }

    private View resolveVisibleLyricsRecycler(BgContainerRecord record, View entryView) {
        if (record == null || entryView == null || !entryView.isAttachedToWindow()) {
            return null;
        }
        if (!record.recyclerCacheDirty) {
            View cached = record.cachedLyricsRecyclerRef.get();
            if (cached != null) {
                if (cached.isAttachedToWindow() && isDescendantOrSelf(entryView, cached)) {
                    return cached.getVisibility() == View.VISIBLE ? cached : null;
                }
            } else {
                return null;
            }
        }
        View found = findVisibleLyricsRecycler(entryView);
        record.cachedLyricsRecyclerRef = new WeakReference<>(found);
        record.recyclerCacheDirty = false;
        return found;
    }

    private static boolean isDescendantOrSelf(View ancestor, View target) {
        if (ancestor == null || target == null) {
            return false;
        }
        View cursor = target;
        for (int depth = 0; cursor != null && depth < 16; depth++) {
            if (cursor == ancestor) {
                return true;
            }
            ViewParent parent = cursor.getParent();
            cursor = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private View findVisibleLyricsRecycler(View root) {
        if (root == null) {
            return null;
        }
        if (OfficialLyricViewportSupport.isLyricsRecyclerView(root)) {
            return (root.getVisibility() == View.VISIBLE && root.isAttachedToWindow()) ? root : null;
        }
        if (!(root instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) root;
        int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            View found = findVisibleLyricsRecycler(group.getChildAt(i));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private boolean hasAnyVisibleLyricsRecycler(View excludedRecycler) {
        for (ViewGroup container : new ArrayList<>(bgContainers.keySet())) {
            BgContainerRecord record = bgContainers.get(container);
            View entryView = record == null ? null : record.entryViewRef.get();
            if (entryView != null && hasVisibleOtherLyricsRecycler(entryView, excludedRecycler)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasVisibleOtherLyricsRecycler(View root, View excluded) {
        if (root == null || root == excluded) {
            return false;
        }
        if (OfficialLyricViewportSupport.isLyricsRecyclerView(root)) {
            return root.getVisibility() == View.VISIBLE && root.isAttachedToWindow();
        }
        if (!(root instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) root;
        int count = group.getChildCount();
        for (int i = 0; i < count; i++) {
            if (hasVisibleOtherLyricsRecycler(group.getChildAt(i), excluded)) {
                return true;
            }
        }
        return false;
    }

    private static ViewGroup findAncestorByClassName(View start, String targetClassName, int maxDepth) {
        View cursor = start;
        for (int depth = 0; cursor != null && depth < maxDepth; depth++) {
            if (cursor instanceof ViewGroup && hasClassOrSuper(cursor.getClass(), targetClassName)) {
                return (ViewGroup) cursor;
            }
            ViewParent parent = cursor.getParent();
            cursor = parent instanceof View ? (View) parent : null;
        }
        return null;
    }

    private static boolean hasClassOrSuper(Class<?> type, String className) {
        for (Class<?> cursor = type; cursor != null && cursor != Object.class; cursor = cursor.getSuperclass()) {
            if (className.equals(cursor.getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDescendantOf(View child, ViewGroup ancestor) {
        ViewParent parent = child.getParent();
        for (int depth = 0; parent != null && depth < 16; depth++) {
            if (parent == ancestor) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    private Object readObjectField(
            Object instance, WeakHashMap<Class<?>, Object> cache, String fieldName) {
        Field field = resolveField(instance.getClass(), cache, fieldName);
        if (field == null) {
            return null;
        }
        try {
            return field.get(instance);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean readBooleanField(
            Object instance, WeakHashMap<Class<?>, Object> cache, String fieldName, boolean fallback) {
        Field field = resolveField(instance.getClass(), cache, fieldName);
        if (field == null) {
            return fallback;
        }
        try {
            return field.getBoolean(instance);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private float readFloatField(
            Object instance, WeakHashMap<Class<?>, Object> cache, String fieldName, float fallback) {
        Field field = resolveField(instance.getClass(), cache, fieldName);
        if (field == null) {
            return fallback;
        }
        try {
            return field.getFloat(instance);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private int readIntField(
            Object instance, WeakHashMap<Class<?>, Object> cache, String fieldName, int fallback) {
        Field field = resolveField(instance.getClass(), cache, fieldName);
        if (field == null) {
            return fallback;
        }
        try {
            return field.getInt(instance);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private Field resolveField(
            Class<?> type, WeakHashMap<Class<?>, Object> cache, String fieldName) {
        Object cached = cache.get(type);
        if (cached == MISSING_MEMBER) {
            return null;
        }
        if (cached instanceof Field) {
            return (Field) cached;
        }
        for (Class<?> cursor = type; cursor != null && cursor != Object.class; cursor = cursor.getSuperclass()) {
            try {
                Field field = cursor.getDeclaredField(fieldName);
                field.setAccessible(true);
                cache.put(type, field);
                return field;
            } catch (NoSuchFieldException ignored) {
            }
        }
        cache.put(type, MISSING_MEMBER);
        return null;
    }

    private Object invokeNoArgCached(
            Object instance, WeakHashMap<Class<?>, Object> cache, String methodName) {
        if (instance == null) {
            return null;
        }
        Class<?> type = instance.getClass();
        Object cached = cache.get(type);
        if (cached == MISSING_MEMBER) {
            return null;
        }
        Method method = cached instanceof Method ? (Method) cached : null;
        if (method == null) {
            for (Class<?> cursor = type; cursor != null && cursor != Object.class; cursor = cursor.getSuperclass()) {
                try {
                    method = cursor.getDeclaredMethod(methodName);
                    method.setAccessible(true);
                    cache.put(type, method);
                    break;
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (method == null) {
                cache.put(type, MISSING_MEMBER);
                return null;
            }
        }
        try {
            return method.invoke(instance);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private float invokeFloatNoArgCached(
            Object instance, WeakHashMap<Class<?>, Object> cache, String methodName, float fallback) {
        Object val = invokeNoArgCached(instance, cache, methodName);
        if (val instanceof Number) {
            return ((Number) val).floatValue();
        }
        return fallback;
    }

    private void invokeSetIntCached(
            Object instance, WeakHashMap<Class<?>, Object> cache, String methodName, int value) {
        invokeOneArgCached(instance, cache, methodName, int.class, Integer.valueOf(value));
    }

    private void invokeSetFloatCached(
            Object instance, WeakHashMap<Class<?>, Object> cache, String methodName, float value) {
        invokeOneArgCached(instance, cache, methodName, float.class, Float.valueOf(value));
    }

    private void invokeOneArgCached(
            Object instance,
            WeakHashMap<Class<?>, Object> cache,
            String methodName,
            Class<?> paramType,
            Object value) {
        if (instance == null) {
            return;
        }
        Class<?> type = instance.getClass();
        Object cached = cache.get(type);
        if (cached == MISSING_MEMBER) {
            return;
        }
        Method method = cached instanceof Method ? (Method) cached : null;
        if (method == null) {
            for (Class<?> cursor = type; cursor != null && cursor != Object.class; cursor = cursor.getSuperclass()) {
                try {
                    method = cursor.getDeclaredMethod(methodName, paramType);
                    method.setAccessible(true);
                    cache.put(type, method);
                    break;
                } catch (NoSuchMethodException ignored) {
                }
            }
            if (method == null) {
                cache.put(type, MISSING_MEMBER);
                return;
            }
        }
        try {
            method.invoke(instance, value);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isKeyguardLockedFromContext(Context context) {
        if (context == null) {
            return false;
        }
        try {
            android.app.KeyguardManager km =
                    (android.app.KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void rememberContext(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        appContextRef = new WeakReference<>(app != null ? app : context);
    }

    private int resolveTouchSlopPx() {
        if (cachedTouchSlopPx > 0) {
            return cachedTouchSlopPx;
        }
        Context context = appContextRef.get();
        if (context != null) {
            cachedTouchSlopPx = ViewConfiguration.get(context).getScaledTouchSlop();
            return Math.max(8, cachedTouchSlopPx);
        }
        return 24;
    }

    private boolean isAccessibilityTouchExplorationEnabled(Context context) {
        Context target = context != null ? context : appContextRef.get();
        if (target == null) {
            return false;
        }
        try {
            AccessibilityManager manager =
                    (AccessibilityManager) target.getSystemService(Context.ACCESSIBILITY_SERVICE);
            return manager != null && manager.isTouchExplorationEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean areAnimatorsEnabled() {
        try {
            return ValueAnimator.areAnimatorsEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static int dp(Context context, float value) {
        if (context == null) {
            return Math.round(value * 3f);
        }
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private void runOnMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            mainHandler.post(action);
        }
    }
}
