package com.naivety.zhicolor.bridge;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Sole writer of ColorOS {@code NotificationCapsuleContainer} alpha/translationY/touch-blocking
 * for both immersive-mode hiding and iOS-style single-line notification summary mode.
 *
 * <p>Uses a lightweight sibling overlay view ({@link SummaryRowView}) aligned to the actual
 * capsule pill bounds (via {@code sharedHostView1}, {@code CapsuleCardControl#getCapsulePosition()},
 * or {@code getMarginBottom()} + {@code CapsuleConfig}) so tapping the summary smoothly crossfades
 * to the untouched native capsule (regular notifications, fluid cloud cards, ears, swipe, expand).</p>
 */
final class LockscreenNotificationCapsuleController
        implements LockscreenImmersiveControlsController.NotificationCapsuleImmersiveBridge {
    private static final String SUMMARY_VIEW_TAG = "zhicolor_lockscreen_notif_summary";
    private static final String CAPSULE_ITEM_VIEW_CLASS =
            "com.oplus.systemui.notification.lockscreen.capsule.CapsuleItemView";
    private static final String CAPSULE_NOTIF_DATA_CLASS =
            "com.oplus.systemui.notification.lockscreen.notification.CapsuleNotificationData";
    private static final String CAPSULE_SEEDING_DATA_CLASS =
            "com.oplus.systemui.notification.lockscreen.seedling.CapsuleSeedingData";
    private static final String GROUP_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.GroupEntry";
    private static final String CAPSULE_CONFIG_CLASS =
            "com.oplus.systemui.notification.lockscreen.config.CapsuleConfig";
    private static final String EXTRA_IMMERSIVE_KEY = "immersive_key";
    private static final int CARD_TYPE_IMMERSIVE_MEDIA = 2;
    private static final int EXT_STATE_IMMERSIVE = 2;
    private static final double MAX_FRAME_DT_SEC = 0.05;
    private static final int ICON_CACHE_MAX_ENTRIES = 32;
    private static final Object MISSING_MEMBER = new Object();

    interface SafeBoundsProvider {
        boolean computeBounds(View parentView, int[] outSafeLeftRight);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LockscreenNotificationCapsulePolicy.StateMachine stateMachine =
            new LockscreenNotificationCapsulePolicy.StateMachine();
    private final LockscreenNotificationCapsulePolicy.DampedSpring1D touchAlphaSpring =
            LockscreenNotificationCapsulePolicy.DampedSpring1D.createTouchReleaseSpring();
    private final LockscreenNotificationCapsulePolicy.DampedSpring1D modeSwitchSpring =
            LockscreenNotificationCapsulePolicy.DampedSpring1D.createModeSwitchSpring();
    private final LockscreenNotificationCapsulePolicy.DampedSpring1D summaryEntranceSpring =
            LockscreenNotificationCapsulePolicy.DampedSpring1D.createSummaryEntranceSpring();
    private final LockscreenNotificationCapsulePolicy.DampedSpring1D aodDockSpring =
            LockscreenNotificationCapsulePolicy.DampedSpring1D.createAodDockSpring();

    private final LruCache<String, Bitmap> roundedIconCache =
            new LruCache<>(ICON_CACHE_MAX_ENTRIES);

    // Reflection caches kept strictly inside this controller (BridgeArchitectureGuardTest).
    private final WeakHashMap<Class<?>, Object> viewFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> notifDataCtrlFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> extStateCtrlFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> isLightColorFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> extStateEventMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> isKeyguardStateFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> stateFlowValueMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> extEventNewStateMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> extEventExtraMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getImmersiveCardMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> immersiveCardFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getKeyMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getRowMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> entryFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getStackViewMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> stackViewFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> sharedHostView1FieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> leftEarViewFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> rightEarViewFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> sharedHostView2FieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getMarginBottomMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getAnimatorHelperMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getAmbientStateMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> isStackStateFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getCapsulePositionMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getItemHeightMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getItemWidthMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getEntryMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getNotifContainerMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getCurrentViewMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> dataControllerFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getInnerDataMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getNumViewMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> cardControllerFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getNotifCountMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getMediaCountMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getReportDataListMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getPkgMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> lastEntriesFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> lastAggregateDataFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> mediaPlayerDataHelperFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getMediaPackageNamesMethodCache =
            new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getSummaryMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getSbnMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getCustomRowEntryMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getPackageNameMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> getUserIdMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> ambientStateFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> showingEntryMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> cardTypeFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> lazyGetMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> configInstanceFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> configItemHeightMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> configItemWidthMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> userHandleOfMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> aodProgressFieldCache = new WeakHashMap<>();

    private final int[] scratchLocation = new int[2];
    private final int[] scratchSafeBounds = new int[2];
    private final Rect scratchPillRectInParent = new Rect();
    private final Rect scratchPillRectOnScreen = new Rect();
    private final List<LockscreenNotificationCapsulePolicy.AppIdentity> scratchRegularApps =
            new ArrayList<>(8);
    private final List<LockscreenNotificationCapsulePolicy.AppIdentity> scratchSeedingApps =
            new ArrayList<>(4);

    private WeakReference<Context> appContextRef = new WeakReference<>(null);
    private WeakReference<Object> containerControllerRef = new WeakReference<>(null);
    private WeakReference<ViewGroup> capsuleContainerRef = new WeakReference<>(null);
    private WeakReference<View> sharedHostView1Ref = new WeakReference<>(null);
    private WeakReference<Object> capsuleCardControlRef = new WeakReference<>(null);
    private WeakReference<Object> notifDataControllerRef = new WeakReference<>(null);
    private WeakReference<Object> extStateManagerRef = new WeakReference<>(null);
    private WeakReference<ViewGroup> immersiveBgContainerRef = new WeakReference<>(null);
    private WeakReference<View> boundCardViewRef = new WeakReference<>(null);
    private WeakReference<Object> boundInnerDataRef = new WeakReference<>(null);
    private WeakReference<View> trackedImmersiveCardRef = new WeakReference<>(null);
    private WeakReference<SummaryRowView> summaryViewRef = new WeakReference<>(null);

    private ViewTreeObserver.OnPreDrawListener preDrawGuard;
    private View.OnLayoutChangeListener containerLayoutListener;
    private View.OnLayoutChangeListener hostLayoutListener;
    private View.OnLayoutChangeListener summaryLayoutListener;

    private boolean showAppIcons =
            LyricAppearanceSettings.DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS;
    private boolean systemLightWallpaper;
    private Boolean adaptiveBackdropLight;
    private boolean hasExtStateSignal;
    private boolean extStateIsImmersive;
    private String extStateImmersiveKey = "";
    private boolean immersiveBgShowingMedia;
    private boolean lyricModeHint;

    private LockscreenNotificationCapsulePolicy.SummarySnapshot lastSnapshot =
            LockscreenNotificationCapsulePolicy.SummarySnapshot.EMPTY;

    // Immersive curtain state pushed solely by LockscreenImmersiveControlsController.
    private boolean immersiveHideEnabled;
    private boolean immersiveHiddenOrAnimating;
    private boolean immersiveControlsHidden;
    private boolean immersivePendingSilentRestore;
    private boolean immersiveSettled = true;
    private boolean immersiveRevealing;
    private double immersiveOpacityTarget = 1.0;
    private float immersiveVisualOpacity = 1f;
    private float immersiveTranslationYPx;
    private float immersiveLayoutProgress;
    private boolean lastImmersiveControlsHidden;
    private boolean lastReportedReserveBottomSpace;
    private boolean externalAodProgressActive;
    private float externalAodProgress;

    // Baseline state captured from SystemUI for NotificationCapsuleContainer.
    private boolean capsuleBaseCaptured;
    private float baseCapsuleAlpha = 1f;
    private float baseCapsuleTranslationY;
    private float baseCapsuleScaleX = 1f;
    private float baseCapsuleScaleY = 1f;
    private float baseCapsulePivotX;
    private float baseCapsulePivotY;
    private float lastAppliedCapsuleAlpha = Float.NaN;
    private float lastAppliedCapsuleTranslationY = Float.NaN;
    private int managedCapsuleWriteDepth;

    private boolean crossfadeRevealing;
    private boolean choreographerPosted;
    private long lastFrameNanos;
    private boolean refreshScheduled;
    private boolean trackingOutsideCollapseTap;
    private float outsideTapDownRawX;
    private float outsideTapDownRawY;
    private int cachedTouchSlopPx = -1;

    private Runnable userInteractionCallback;
    private SafeBoundsProvider safeBoundsProvider;
    private Runnable notificationPresenceChangedCallback;

    private final Runnable deferredRefreshRunnable = () -> {
        refreshScheduled = false;
        refreshDataAndVisuals();
    };

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            choreographerPosted = false;
            stepAnimations(frameTimeNanos);
        }
    };

    void setUserInteractionCallback(Runnable callback) {
        userInteractionCallback = callback;
    }

    void setSafeBoundsProvider(SafeBoundsProvider provider) {
        safeBoundsProvider = provider;
    }

    void setNotificationPresenceChangedCallback(Runnable callback) {
        notificationPresenceChangedCallback = callback;
    }

    void onSettingsChanged(LyricAppearanceSettings settings, Context context) {
        rememberContext(context);
        LyricAppearanceSettings effective =
                settings == null ? LyricAppearanceSettings.inactive() : settings;
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            showAppIcons = effective.lockscreenMusicNotificationAppIcons;
            stateMachine.onFeatureEnabledChanged(
                    effective.lockscreenMusicNotificationTextLine);
            if (!effective.lockscreenMusicNotificationTextLine) {
                modeSwitchSpring.retarget(1.0, true);
                summaryEntranceSpring.retarget(1.0, true);
                touchAlphaSpring.retarget(1.0, true);
                externalAodProgressActive = false;
                externalAodProgress = 0f;
                aodDockSpring.retarget(0.0, true);
                crossfadeRevealing = false;
                cancelChoreographer();
                hideAndDetachSummaryView();
                applyCurrentVisuals();
                notifyNotificationPresenceIfChanged();
            } else {
                refreshDataAndVisualsFrom(prevMode, true, true);
            }
        });
    }

    void observeContainerController(Object controller) {
        if (controller == null) {
            return;
        }
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            containerControllerRef = new WeakReference<>(controller);
            Object notifCtrl = unwrapLazy(readObjectField(
                    controller, notifDataCtrlFieldCache, "capsuleNotifDataController"));
            if (notifCtrl != null) {
                notifDataControllerRef = new WeakReference<>(notifCtrl);
            }
            Object extCtrl = unwrapLazy(readObjectField(
                    controller, extStateCtrlFieldCache, "lockScreenExtStateController"));
            if (extCtrl != null) {
                extStateManagerRef = new WeakReference<>(extCtrl);
                syncFromExtStateManager(extCtrl, -1, null);
            }
            Boolean light = readBooleanFieldOrNull(
                    controller, isLightColorFieldCache, "isLightColor");
            if (light != null) {
                systemLightWallpaper = light;
            }
            Object viewObj = readObjectField(controller, viewFieldCache, "view");
            if (viewObj instanceof ViewGroup) {
                attachCapsuleContainer((ViewGroup) viewObj);
            }
            refreshDataAndVisualsFrom(prevMode, true, extCtrl == null);
        });
    }

    void onContainerControllerDetached(Object controller) {
        runOnMain(() -> {
            if (controller != null && controller == containerControllerRef.get()) {
                ViewGroup container = capsuleContainerRef.get();
                if (container != null) {
                    onContainerDetached(container);
                } else {
                    restoreAll();
                }
            }
        });
    }

    void onContainerDetached(ViewGroup container) {
        runOnMain(() -> {
            if (container != null && container == capsuleContainerRef.get()) {
                detachListeners(container);
                restoreCapsuleBaseline(container);
                hideAndDetachSummaryView();
                capsuleContainerRef = new WeakReference<>(null);
                sharedHostView1Ref = new WeakReference<>(null);
                trackedImmersiveCardRef = new WeakReference<>(null);
                capsuleBaseCaptured = false;
                lastAppliedCapsuleAlpha = Float.NaN;
                lastAppliedCapsuleTranslationY = Float.NaN;
            }
        });
    }

    void observeCapsuleCardControl(Object cardControl) {
        if (cardControl != null && capsuleCardControlRef.get() != cardControl) {
            capsuleCardControlRef = new WeakReference<>(cardControl);
        }
    }

    void observeImmersiveBgContainer(ViewGroup bgContainer) {
        if (bgContainer == null) {
            return;
        }
        rememberContext(bgContainer.getContext());
        immersiveBgContainerRef = new WeakReference<>(bgContainer);
        boolean showingMedia = isImmersiveBgShowingMedia(bgContainer);
        if (showingMedia != immersiveBgShowingMedia) {
            immersiveBgShowingMedia = showingMedia;
            runOnMain(() -> {
                LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
                syncLockscreenMusicActiveAndApply(prevMode, true);
                scheduleDeferredRefresh();
            });
        } else if (showingMedia && !stateMachine.isKeyguardLocked()) {
            runOnMain(() -> {
                LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
                syncLockscreenMusicActiveAndApply(prevMode, true);
                scheduleDeferredRefresh();
            });
        }
    }

    void onImmersiveCardUpdated(ViewGroup container, View immersiveCard) {
        runOnMain(() -> {
            if (container != null && capsuleContainerRef.get() == null) {
                attachCapsuleContainer(container);
            }
            trackedImmersiveCardRef = new WeakReference<>(immersiveCard);
            scheduleDeferredRefresh();
        });
    }

    void onLyricModeHintChanged(boolean active, boolean keyguardLocked, Context context) {
        rememberContext(context);
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            lyricModeHint = active;
            stateMachine.onKeyguardLockedChanged(keyguardLocked);
            syncLockscreenMusicActiveAndApply(prevMode, true);
        });
    }

    void onExtStateManagerUpdated(Object manager, int explicitNewState, Bundle explicitExtra) {
        if (manager == null) {
            return;
        }
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            extStateManagerRef = new WeakReference<>(manager);
            syncFromExtStateManager(manager, explicitNewState, explicitExtra);
            refreshDataAndVisualsFrom(prevMode, true, false);
            scheduleDeferredRefresh();
        });
    }

    void onImmersiveCardControlHide(int toState, boolean keyguardLocked) {
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            stateMachine.onKeyguardLockedChanged(keyguardLocked);
            if (toState == 0 || toState == 1 || toState == 3) {
                extStateIsImmersive = false;
                extStateImmersiveKey = "";
                trackedImmersiveCardRef = new WeakReference<>(null);
                immersiveBgShowingMedia = false;
                lyricModeHint = false;
            }
            syncLockscreenMusicActiveAndApply(prevMode, toState != 3);
        });
    }

    void onSystemUiSuppressionChanged(boolean suppressed) {
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            if (stateMachine.onSystemUiSuppressedChanged(suppressed)) {
                if (!suppressed && stateMachine.isTextModeEligible() && !lastSnapshot.isEmpty()) {
                    ensureSummaryViewMounted(capsuleContainerRef.get());
                    updateSummaryVisualContent();
                }
                handleModeTransition(prevMode, !suppressed);
            }
            applyCurrentVisuals();
        });
    }

    void onScreenOff() {
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            trackingOutsideCollapseTap = false;
            stateMachine.onScreenOff();
            handleModeTransition(prevMode, false);
            externalAodProgressActive = false;
            aodDockSpring.retarget(1.0, true);
            settleAllSpringsAndStopChoreographer();
            if (stateMachine.isTextModeEligible() && !lastSnapshot.isEmpty()) {
                ensureSummaryViewMounted(capsuleContainerRef.get());
                updateSummaryVisualContent();
            }
            applyCurrentVisuals();
        });
    }

    void onScreenOn(boolean keyguardLocked) {
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            trackingOutsideCollapseTap = false;
            Object extCtrl = extStateManagerRef.get();
            if (extCtrl != null) {
                syncFromExtStateManager(extCtrl, -1, null);
            }
            stateMachine.onScreenOn(keyguardLocked);
            if (!externalAodProgressActive) {
                aodDockSpring.retarget(
                        0.0, !areAnimatorsEnabled() || immersiveLayoutProgress >= 0.999f);
            }
            refreshDataAndVisualsFrom(prevMode, false, false);
            if (!aodDockSpring.isSettled()) {
                ensureChoreographer();
            }
        });
    }

    void onAodChanged(boolean aodActive) {
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            if (aodActive) {
                trackingOutsideCollapseTap = false;
            }
            stateMachine.onAodChanged(aodActive);
            handleModeTransition(prevMode, false);
            if (aodActive) {
                modeSwitchSpring.retarget(modeSwitchSpring.target(), true);
                summaryEntranceSpring.retarget(summaryEntranceSpring.target(), true);
                touchAlphaSpring.retarget(1.0, true);
                crossfadeRevealing = false;
                if (!externalAodProgressActive) {
                    aodDockSpring.retarget(1.0, !areAnimatorsEnabled() || !stateMachine.isScreenOn());
                }
                if (aodDockSpring.isSettled()) {
                    cancelChoreographer();
                } else {
                    ensureChoreographer();
                }
            } else {
                if (stateMachine.isScreenOn() && !externalAodProgressActive) {
                    aodDockSpring.retarget(
                            0.0, !areAnimatorsEnabled() || immersiveLayoutProgress >= 0.999f);
                }
                if (!aodDockSpring.isSettled()) {
                    ensureChoreographer();
                }
            }
            if (stateMachine.isTextModeEligible() && !lastSnapshot.isEmpty()) {
                ensureSummaryViewMounted(capsuleContainerRef.get());
                updateSummaryVisualContent();
            }
            applyCurrentVisuals();
        });
    }

    void onExternalAodProgress(ViewGroup container, float rawProgress) {
        float clamped = LockscreenImmersiveControlsPolicy.clamp01(rawProgress);
        if (container != null && capsuleContainerRef.get() == null) {
            attachCapsuleContainer(container);
        }
        float prev = externalAodProgress;
        externalAodProgress = clamped;
        if (clamped > 0.001f && clamped < 0.999f) {
            externalAodProgressActive = true;
            aodDockSpring.retarget(clamped, true);
        } else if (externalAodProgressActive) {
            aodDockSpring.retarget(clamped, true);
            externalAodProgressActive = false;
        }
        if (Math.abs(clamped - prev) > 0.001f) {
            applySummaryAlphaAndTranslation();
        }
    }

    void onUserPresent() {
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            trackingOutsideCollapseTap = false;
            extStateIsImmersive = false;
            extStateImmersiveKey = "";
            trackedImmersiveCardRef = new WeakReference<>(null);
            immersiveBgShowingMedia = false;
            lyricModeHint = false;
            externalAodProgressActive = false;
            externalAodProgress = 0f;
            aodDockSpring.retarget(0.0, true);
            if (stateMachine.onUserPresent()) {
                handleModeTransition(prevMode, false);
            }
            applyCurrentVisuals();
        });
    }

    void onSystemWallpaperLightChanged(boolean isLight) {
        runOnMain(() -> {
            systemLightWallpaper = isLight;
            updateSummaryVisualContent();
        });
    }

    void onAdaptiveBackdropLightChanged(Boolean isLight) {
        runOnMain(() -> {
            adaptiveBackdropLight = isLight;
            updateSummaryVisualContent();
        });
    }

    void onExternalCapsuleVisibility(ViewGroup container, int visibility) {
        if (container != null && capsuleContainerRef.get() == null) {
            attachCapsuleContainer(container);
        }
        LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
        boolean visible = visibility == View.VISIBLE;
        if (stateMachine.onCapsuleContainerVisibleChanged(visible)) {
            if (visible && stateMachine.isTextModeEligible() && !lastSnapshot.isEmpty()) {
                ensureSummaryViewMounted(container != null ? container : capsuleContainerRef.get());
                updateSummaryVisualContent();
            }
            handleModeTransition(prevMode, visible);
        }
        if (!visible) {
            SummaryRowView summary = summaryViewRef.get();
            if (summary != null) {
                summary.setVisibility(View.INVISIBLE);
            }
        } else {
            scheduleDeferredRefresh();
        }
        applyCurrentVisuals();
        notifyNotificationPresenceIfChanged();
    }

    void onCapsuleContainerShowingChanged(ViewGroup container, boolean showing) {
        if (container != null && capsuleContainerRef.get() == null) {
            attachCapsuleContainer(container);
        }
        LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
        boolean changed = stateMachine.onStackExpandedChanged(!showing);
        if (changed) {
            if (showing && stateMachine.isTextModeEligible() && !lastSnapshot.isEmpty()) {
                ensureSummaryViewMounted(container != null ? container : capsuleContainerRef.get());
                updateSummaryVisualContent();
            }
            handleModeTransition(prevMode, showing);
            applyCurrentVisuals();
        }
    }

    void onStackAnimationTriggered() {
        runOnMain(() -> {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            if (stateMachine.onStackExpandedChanged(true)) {
                handleModeTransition(prevMode, false);
            }
            applyCurrentVisuals();
        });
    }

    void onCapsuleChildrenChanged(ViewGroup container) {
        if (container != null && capsuleContainerRef.get() == null) {
            attachCapsuleContainer(container);
        }
        scheduleDeferredRefresh();
    }

    void onNotificationCardBound(View cardView, Object innerData) {
        if (cardView != null) {
            rememberContext(cardView.getContext());
            boundCardViewRef = new WeakReference<>(cardView);
            Object ctrl = readObjectField(cardView, cardControllerFieldCache, "controller");
            if (ctrl != null) {
                notifDataControllerRef = new WeakReference<>(ctrl);
            }
        }
        if (innerData != null) {
            boundInnerDataRef = new WeakReference<>(innerData);
        }
        scheduleDeferredRefresh();
    }

    void onNotificationContainerUpdated(View containerView) {
        if (containerView != null) {
            rememberContext(containerView.getContext());
            Object ctrl = readObjectField(
                    containerView, dataControllerFieldCache, "dataController");
            if (ctrl != null) {
                notifDataControllerRef = new WeakReference<>(ctrl);
            }
            Object card = invokeNoArgCached(
                    containerView, getCurrentViewMethodCache, "getCurrentView");
            if (card instanceof View) {
                boundCardViewRef = new WeakReference<>((View) card);
                Object inner = invokeNoArgCached(card, getInnerDataMethodCache, "getInnerData");
                if (inner != null) {
                    boundInnerDataRef = new WeakReference<>(inner);
                }
            }
        }
        scheduleDeferredRefresh();
    }

    boolean isManagedCapsuleContainer(View container) {
        return container != null && container == capsuleContainerRef.get();
    }

    boolean isApplyingManagedCapsuleVisual() {
        return managedCapsuleWriteDepth > 0;
    }

    float onExternalCapsuleAlphaFromController(Object controller, float incomingAlpha) {
        ViewGroup container = capsuleContainerRef.get();
        if (container == null && controller != null) {
            Object viewObj = readObjectField(controller, viewFieldCache, "view");
            if (viewObj instanceof ViewGroup) {
                container = (ViewGroup) viewObj;
            }
        }
        return onExternalCapsuleAlpha(container, incomingAlpha);
    }

    void onExternalCapsuleScaleWithPivot(
            Object controller, float scale, float pivotX, float pivotY) {
        if (controller == null) {
            return;
        }
        ViewGroup container = capsuleContainerRef.get();
        if (container == null) {
            Object viewObj = readObjectField(controller, viewFieldCache, "view");
            if (viewObj instanceof ViewGroup) {
                container = (ViewGroup) viewObj;
            }
        }
        if (container != null && capsuleContainerRef.get() == null) {
            attachCapsuleContainer(container);
        }
        if (Float.isFinite(scale)) {
            baseCapsuleScaleX = scale;
            baseCapsuleScaleY = scale;
            capsuleBaseCaptured = true;
        }
        if (Float.isFinite(pivotX)) {
            baseCapsulePivotX = pivotX;
        }
        if (Float.isFinite(pivotY)) {
            baseCapsulePivotY = pivotY;
        }
        observeContainerController(controller);
        if (shouldManageCapsuleVisual()) {
            applyCurrentVisuals();
        }
    }

    float onExternalCapsuleAlpha(ViewGroup container, float incomingAlpha) {
        if (container == null) {
            return incomingAlpha;
        }
        if (capsuleContainerRef.get() == null) {
            attachCapsuleContainer(container);
        }
        if (Float.isFinite(incomingAlpha)) {
            baseCapsuleAlpha = LockscreenImmersiveControlsPolicy.clamp01(incomingAlpha);
            capsuleBaseCaptured = true;
        }
        if (!shouldManageCapsuleVisual()) {
            return incomingAlpha;
        }
        float rewritten = computeFinalCapsuleAlpha();
        lastAppliedCapsuleAlpha = rewritten;
        applySummaryAlphaAndTranslation();
        return rewritten;
    }

    boolean shouldBlockCapsuleTouch(ViewGroup container) {
        if (container != null && capsuleContainerRef.get() == null) {
            attachCapsuleContainer(container);
        }
        return shouldBlockNativeCapsuleTouchInternal();
    }

    boolean shouldOverrideIsInCapsuleAreaFalse() {
        return shouldBlockNativeCapsuleTouchInternal();
    }

    boolean isTrackingOutsideCollapseTap() {
        return stateMachine.isUserRevealedCapsule()
                && stateMachine.isTextModeEligible()
                && stateMachine.isScreenOn()
                && !stateMachine.isAodActive()
                && !isImmersiveBlockActive();
    }

    void onShadeWindowTouchEvent(
            MotionEvent event, LockscreenImmersiveControlsController immersiveController) {
        if (event == null || !isTrackingOutsideCollapseTap()) {
            trackingOutsideCollapseTap = false;
            return;
        }
        int action = event.getActionMasked();
        float rawX = event.getRawX();
        float rawY = event.getRawY();
        if (action == MotionEvent.ACTION_DOWN) {
            boolean insideCapsule = isPointInsidePillOnScreen(rawX, rawY, 48f, 16f);
            boolean insideCard = immersiveController != null
                    && immersiveController.isPointInsideControlCard(rawX, rawY);
            if (insideCapsule || insideCard) {
                trackingOutsideCollapseTap = false;
            } else {
                trackingOutsideCollapseTap = true;
                outsideTapDownRawX = rawX;
                outsideTapDownRawY = rawY;
            }
            return;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (trackingOutsideCollapseTap) {
                float dx = rawX - outsideTapDownRawX;
                float dy = rawY - outsideTapDownRawY;
                int slop = resolveTouchSlopPx();
                if ((dx * dx + dy * dy) > (float) slop * (float) slop) {
                    trackingOutsideCollapseTap = false;
                }
            }
            return;
        }
        if (action == MotionEvent.ACTION_UP) {
            if (trackingOutsideCollapseTap) {
                trackingOutsideCollapseTap = false;
                LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
                if (stateMachine.onOutsideBlankTap()) {
                    handleModeTransition(prevMode, true);
                    applyCurrentVisuals();
                }
            }
            return;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            trackingOutsideCollapseTap = false;
        }
    }

    @Override
    public void onImmersiveCurtainStateChanged(
            boolean hideEnabled,
            boolean hiddenOrAnimating,
            boolean controlsHidden,
            boolean pendingSilentRestore,
            boolean settled,
            boolean revealing,
            double opacityTarget,
            float visualOpacity,
            float curtainTranslationYPx,
            double layoutProgress) {
        this.immersiveHideEnabled = hideEnabled;
        this.immersiveHiddenOrAnimating = hideEnabled && hiddenOrAnimating;
        this.immersiveControlsHidden = hideEnabled && controlsHidden;
        this.immersivePendingSilentRestore = hideEnabled && pendingSilentRestore;
        this.immersiveSettled = !hideEnabled || settled;
        this.immersiveRevealing = hideEnabled && revealing;
        this.immersiveOpacityTarget = hideEnabled ? opacityTarget : 1.0;
        this.immersiveVisualOpacity = hideEnabled ? visualOpacity : 1f;
        this.immersiveTranslationYPx = hideEnabled ? curtainTranslationYPx : 0f;
        this.immersiveLayoutProgress = LockscreenImmersiveControlsPolicy.clamp01(layoutProgress);

        boolean enteredHidden = controlsHidden && !this.lastImmersiveControlsHidden;
        this.lastImmersiveControlsHidden = controlsHidden;

        if (!hideEnabled && enteredHidden) {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            if (stateMachine.onImmersiveControlsSettledHidden()) {
                handleModeTransition(prevMode, true);
            }
        } else if (hideEnabled && controlsHidden && settled) {
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode = stateMachine.currentMode();
            if (stateMachine.onImmersiveControlsSettledHidden()) {
                handleModeTransition(prevMode, false);
            }
        }
        applyCurrentVisuals();
    }

    @Override
    public boolean isPointInsideHiddenCapsuleArea(float rawX, float rawY) {
        if (!isImmersiveBlockActive()) {
            return false;
        }
        return isPointInsidePillOnScreen(
                rawX,
                rawY,
                LockscreenNotificationCapsulePolicy.TOUCH_PADDING_DP,
                LockscreenNotificationCapsulePolicy.TOUCH_PADDING_DP);
    }

    @Override
    public boolean shouldReserveImmersiveBottomSpace() {
        return LockscreenNotificationCapsulePolicy.shouldReserveImmersiveBottomSpace(
                stateMachine.totalCount(),
                stateMachine.isCapsuleContainerVisible(),
                stateMachine.isFeatureEnabled());
    }

    private void notifyNotificationPresenceIfChanged() {
        boolean reserve = shouldReserveImmersiveBottomSpace();
        if (reserve == lastReportedReserveBottomSpace) {
            return;
        }
        lastReportedReserveBottomSpace = reserve;
        Runnable callback = notificationPresenceChangedCallback;
        if (callback != null) {
            try {
                callback.run();
            } catch (Throwable ignored) {
            }
        }
    }

    void restoreAll() {
        runOnMain(() -> {
            mainHandler.removeCallbacks(deferredRefreshRunnable);
            refreshScheduled = false;
            cancelChoreographer();
            trackingOutsideCollapseTap = false;
            immersiveHideEnabled = false;
            immersiveHiddenOrAnimating = false;
            immersiveControlsHidden = false;
            immersivePendingSilentRestore = false;
            immersiveSettled = true;
            immersiveRevealing = false;
            immersiveOpacityTarget = 1.0;
            immersiveVisualOpacity = 1f;
            immersiveTranslationYPx = 0f;
            immersiveLayoutProgress = 0f;
            lastImmersiveControlsHidden = false;
            hasExtStateSignal = false;
            extStateIsImmersive = false;
            extStateImmersiveKey = "";
            trackedImmersiveCardRef = new WeakReference<>(null);
            immersiveBgShowingMedia = false;
            lyricModeHint = false;
            adaptiveBackdropLight = null;
            lastSnapshot = LockscreenNotificationCapsulePolicy.SummarySnapshot.EMPTY;
            stateMachine.reset();
            modeSwitchSpring.retarget(1.0, true);
            summaryEntranceSpring.retarget(1.0, true);
            touchAlphaSpring.retarget(1.0, true);
            externalAodProgressActive = false;
            externalAodProgress = 0f;
            aodDockSpring.retarget(0.0, true);
            crossfadeRevealing = false;
            ViewGroup container = capsuleContainerRef.get();
            if (container != null) {
                detachListeners(container);
                restoreCapsuleBaseline(container);
            }
            hideAndDetachSummaryView();
            roundedIconCache.evictAll();
            capsuleBaseCaptured = false;
            lastAppliedCapsuleAlpha = Float.NaN;
            lastAppliedCapsuleTranslationY = Float.NaN;
            notifyNotificationPresenceIfChanged();
        });
    }

    private void attachCapsuleContainer(ViewGroup container) {
        rememberContext(container.getContext());
        ViewGroup prev = capsuleContainerRef.get();
        if (prev != null && prev != container) {
            detachListeners(prev);
            restoreCapsuleBaseline(prev);
            hideAndDetachSummaryView();
            capsuleBaseCaptured = false;
        }
        capsuleContainerRef = new WeakReference<>(container);
        if (!capsuleBaseCaptured) {
            float alpha = container.getAlpha();
            baseCapsuleAlpha = Float.isFinite(alpha)
                    ? LockscreenImmersiveControlsPolicy.clamp01(alpha) : 1f;
            baseCapsuleTranslationY = container.getTranslationY();
            float sx = container.getScaleX();
            float sy = container.getScaleY();
            float px = container.getPivotX();
            float py = container.getPivotY();
            baseCapsuleScaleX = Float.isFinite(sx) ? sx : 1f;
            baseCapsuleScaleY = Float.isFinite(sy) ? sy : 1f;
            baseCapsulePivotX = Float.isFinite(px) ? px : 0f;
            baseCapsulePivotY = Float.isFinite(py) ? py : 0f;
            capsuleBaseCaptured = true;
        }
        Object hostObj = readObjectField(container, sharedHostView1FieldCache, "sharedHostView1");
        View host = hostObj instanceof View ? (View) hostObj : null;
        if (host != sharedHostView1Ref.get()) {
            detachHostLayoutListener(sharedHostView1Ref.get());
            sharedHostView1Ref = new WeakReference<>(host);
            if (host != null) {
                hostLayoutListener = (v, l, t, r, b, ol, ot, or, ob) -> repositionSummaryView();
                host.addOnLayoutChangeListener(hostLayoutListener);
            }
        }
        if (containerLayoutListener == null) {
            containerLayoutListener =
                    (v, l, t, r, b, ol, ot, or, ob) -> repositionSummaryView();
            container.addOnLayoutChangeListener(containerLayoutListener);
        }
        ensurePreDrawGuard(container);
        stateMachine.onCapsuleContainerVisibleChanged(container.getVisibility() == View.VISIBLE);
        float initAod = readFloatField(container, aodProgressFieldCache, "aodProgress", 0f);
        if (Float.isFinite(initAod) && initAod > 0.001f) {
            float clampedAod = LockscreenImmersiveControlsPolicy.clamp01(initAod);
            externalAodProgress = clampedAod;
            externalAodProgressActive = clampedAod < 0.999f;
            aodDockSpring.retarget(clampedAod, true);
        }
    }

    private void ensurePreDrawGuard(ViewGroup container) {
        if (preDrawGuard != null || container == null || !container.isAttachedToWindow()) {
            return;
        }
        ViewTreeObserver observer = container.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            return;
        }
        preDrawGuard = () -> {
            if (shouldManageCapsuleVisual()) {
                applyCurrentVisuals();
            }
            return true;
        };
        observer.addOnPreDrawListener(preDrawGuard);
    }

    private void detachListeners(ViewGroup container) {
        if (preDrawGuard != null && container != null) {
            try {
                ViewTreeObserver observer = container.getViewTreeObserver();
                if (observer != null && observer.isAlive()) {
                    observer.removeOnPreDrawListener(preDrawGuard);
                }
            } catch (Throwable ignored) {
            }
        }
        preDrawGuard = null;
        if (containerLayoutListener != null && container != null) {
            try {
                container.removeOnLayoutChangeListener(containerLayoutListener);
            } catch (Throwable ignored) {
            }
        }
        containerLayoutListener = null;
        detachHostLayoutListener(sharedHostView1Ref.get());
    }

    private void detachHostLayoutListener(View host) {
        if (hostLayoutListener != null && host != null) {
            try {
                host.removeOnLayoutChangeListener(hostLayoutListener);
            } catch (Throwable ignored) {
            }
        }
        hostLayoutListener = null;
    }

    private void scheduleDeferredRefresh() {
        if (refreshScheduled) {
            return;
        }
        refreshScheduled = true;
        mainHandler.post(deferredRefreshRunnable);
    }

    private void refreshDataAndVisuals() {
        refreshDataAndVisualsFrom(stateMachine.currentMode(), true, true);
    }

    private void refreshDataAndVisualsFrom(
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode,
            boolean allowAnimate,
            boolean pollExtState) {
        ViewGroup container = capsuleContainerRef.get();
        if (container != null) {
            stateMachine.onCapsuleContainerVisibleChanged(container.getVisibility() == View.VISIBLE);
            Object animHelper = invokeNoArgCached(
                    container, getAnimatorHelperMethodCache, "getAnimatorHelper");
            Object ambient = animHelper == null
                    ? null
                    : invokeNoArgCached(animHelper, getAmbientStateMethodCache, "getAmbientState");
            if (ambient != null) {
                Boolean isStack = readBooleanFieldOrNull(
                        ambient, isStackStateFieldCache, "isStackState");
                if (isStack != null) {
                    stateMachine.onStackExpandedChanged(isStack);
                }
            }
        }
        Object extCtrl = extStateManagerRef.get();
        if (pollExtState && extCtrl != null) {
            syncFromExtStateManager(extCtrl, -1, null);
        } else if (extCtrl == null) {
            Context ctx = container != null ? container.getContext() : appContextRef.get();
            if (ctx != null) {
                stateMachine.onKeyguardLockedChanged(isKeyguardLocked(ctx));
            }
        }
        stateMachine.onLockscreenMusicActiveChanged(computeDesiredLockscreenMusicActive());

        LockscreenNotificationCapsulePolicy.SummarySnapshot next = collectSnapshot(container);
        lastSnapshot = next;
        stateMachine.onCountChanged(next.totalCount);
        handleModeTransition(prevMode, allowAnimate && !next.isEmpty());
        if (stateMachine.isTextModeEligible() && !next.isEmpty()) {
            ensureSummaryViewMounted(container);
            updateSummaryVisualContent();
            repositionSummaryView();
        } else {
            SummaryRowView summary = summaryViewRef.get();
            if (summary != null && next.isEmpty()) {
                summary.setVisibility(View.INVISIBLE);
            }
        }
        applyCurrentVisuals();
        notifyNotificationPresenceIfChanged();
    }

    private LockscreenNotificationCapsulePolicy.SummarySnapshot collectSnapshot(ViewGroup container) {
        int regularCount = 0;
        int seedingCount = 0;
        scratchRegularApps.clear();
        scratchSeedingApps.clear();
        Object activeDataCtrl = notifDataControllerRef.get();
        Object activeCardInner = null;
        View activeCardView = null;
        boolean hasActiveNotificationCapsuleChild = false;

        if (container != null) {
            Object leftEar = readObjectField(container, leftEarViewFieldCache, "leftEarView");
            Object rightEar = readObjectField(container, rightEarViewFieldCache, "rightEarView");
            Object host1 = readObjectField(container, sharedHostView1FieldCache, "sharedHostView1");
            Object host2 = readObjectField(container, sharedHostView2FieldCache, "sharedHostView2");
            View ambientImmersiveCard = resolveAmbientImmersiveCard(container);
            View trackedImmersiveCard = trackedImmersiveCardRef.get();
            String activeImmersiveKey = resolveActiveImmersiveKey();
            Object activeImmersiveStackRow = resolveActiveImmersiveStackRow();
            int childCount = container.getChildCount();
            for (int i = 0; i < childCount; i++) {
                View child = container.getChildAt(i);
                if (child == null
                        || child == leftEar
                        || child == rightEar
                        || child == host1
                        || child == host2
                        || !hasClassOrSuper(child.getClass(), CAPSULE_ITEM_VIEW_CLASS)) {
                    continue;
                }
                Object entry = invokeNoArgCached(child, getEntryMethodCache, "getEntry");
                if (entry == null) {
                    continue;
                }
                boolean isGone = child.getVisibility() == View.GONE;
                if (hasClassOrSuper(entry.getClass(), CAPSULE_SEEDING_DATA_CLASS)) {
                    Object rowEntry = invokeNoArgCached(
                            entry, getCustomRowEntryMethodCache, "getCustomRowEntry");
                    String entryKey = resolveCapsuleItemKey(child, rowEntry);
                    Object seedingRow = invokeNoArgCached(entry, getRowMethodCache, "getRow");
                    boolean matchesAmbient =
                            ambientImmersiveCard != null && child == ambientImmersiveCard;
                    boolean matchesTracked =
                            trackedImmersiveCard != null && child == trackedImmersiveCard;
                    boolean matchesRow =
                            activeImmersiveStackRow != null && seedingRow == activeImmersiveStackRow;
                    if (LockscreenNotificationCapsulePolicy.shouldExcludeSeedingCapsule(
                            matchesAmbient,
                            matchesTracked,
                            entryKey,
                            activeImmersiveKey,
                            matchesRow,
                            isGone)) {
                        continue;
                    }
                    seedingCount++;
                    if (rowEntry != null) {
                        String pkg = readStringNoArg(
                                rowEntry, getPackageNameMethodCache, "getPackageName");
                        int userId = readIntNoArg(rowEntry, getUserIdMethodCache, "getUserId", 0);
                        if (!pkg.isEmpty()) {
                            scratchSeedingApps.add(
                                    new LockscreenNotificationCapsulePolicy.AppIdentity(pkg, userId));
                        }
                    }
                } else if (hasClassOrSuper(entry.getClass(), CAPSULE_NOTIF_DATA_CLASS)) {
                    if (isGone) {
                        continue;
                    }
                    hasActiveNotificationCapsuleChild = true;
                    Object notifContainer = invokeNoArgCached(
                            entry, getNotifContainerMethodCache, "getCapsuleNotificationContainerView");
                    if (notifContainer != null) {
                        if (activeDataCtrl == null) {
                            activeDataCtrl = readObjectField(
                                    notifContainer, dataControllerFieldCache, "dataController");
                        }
                        Object currentCard = invokeNoArgCached(
                                notifContainer, getCurrentViewMethodCache, "getCurrentView");
                        if (currentCard instanceof View) {
                            activeCardView = (View) currentCard;
                            Object inner = invokeNoArgCached(
                                    currentCard, getInnerDataMethodCache, "getInnerData");
                            if (inner != null) {
                                activeCardInner = inner;
                            }
                        }
                    }
                }
            }
            if (!hasActiveNotificationCapsuleChild) {
                boundCardViewRef = new WeakReference<>(null);
                boundInnerDataRef = new WeakReference<>(null);
            } else {
                if (activeCardView == null) {
                    activeCardView = boundCardViewRef.get();
                }
                if (activeCardInner == null) {
                    activeCardInner = boundInnerDataRef.get();
                }
            }
        } else {
            activeCardView = boundCardViewRef.get();
            activeCardInner = boundInnerDataRef.get();
            hasActiveNotificationCapsuleChild = activeCardView != null || activeCardInner != null;
        }

        if (hasActiveNotificationCapsuleChild) {
            if (activeCardInner == null && activeDataCtrl != null) {
                activeCardInner = readObjectField(
                        activeDataCtrl, lastAggregateDataFieldCache, "lastAggregateData");
            }
            if (activeCardInner != null) {
                regularCount = Math.max(
                        0, readIntNoArg(activeCardInner, getNotifCountMethodCache, "getNotifCount", 0));
            }
            if (regularCount <= 0 && activeCardView != null) {
                Object numView = invokeNoArgCached(activeCardView, getNumViewMethodCache, "getNumView");
                if (numView instanceof TextView) {
                    CharSequence txt = ((TextView) numView).getText();
                    regularCount = parsePositiveDigits(txt);
                }
            }

            if (activeDataCtrl != null) {
                collectAppsFromLastEntries(activeDataCtrl, scratchRegularApps);
            }
            if (scratchRegularApps.isEmpty() && activeCardInner != null) {
                Object reportList = invokeNoArgCached(
                        activeCardInner, getReportDataListMethodCache, "getReportDataList");
                if (reportList instanceof List<?>) {
                    for (Object item : (List<?>) reportList) {
                        if (item == null) {
                            continue;
                        }
                        String pkg = readStringNoArg(item, getPkgMethodCache, "getPkg");
                        if (!pkg.isEmpty()) {
                            scratchRegularApps.add(
                                    new LockscreenNotificationCapsulePolicy.AppIdentity(pkg, 0));
                        }
                    }
                }
            }
            if (activeDataCtrl != null && activeCardInner != null) {
                int mediaCount = readIntNoArg(
                        activeCardInner, getMediaCountMethodCache, "getMediaCount", 0);
                if (mediaCount > 0) {
                    Object mediaHelper = unwrapLazy(readObjectField(
                            activeDataCtrl, mediaPlayerDataHelperFieldCache, "mediaPlayerDataHelper"));
                    if (mediaHelper != null) {
                        Object pkgs = invokeNoArgCached(
                                mediaHelper, getMediaPackageNamesMethodCache, "getMediaPackageNames");
                        if (pkgs instanceof List<?>) {
                            for (Object pkgObj : (List<?>) pkgs) {
                                if (pkgObj instanceof String && !((String) pkgObj).isEmpty()) {
                                    scratchRegularApps.add(
                                            new LockscreenNotificationCapsulePolicy.AppIdentity(
                                                    (String) pkgObj, 0));
                                }
                            }
                        }
                    }
                }
            }
        }

        return LockscreenNotificationCapsulePolicy.aggregate(
                regularCount, scratchRegularApps, seedingCount, scratchSeedingApps);
    }

    private void collectAppsFromLastEntries(
            Object dataCtrl, List<LockscreenNotificationCapsulePolicy.AppIdentity> outApps) {
        Object lastEntriesObj = readObjectField(dataCtrl, lastEntriesFieldCache, "lastEntries");
        if (!(lastEntriesObj instanceof List<?>)) {
            return;
        }
        for (Object item : (List<?>) lastEntriesObj) {
            if (item == null) {
                continue;
            }
            Object notifEntry = item;
            if (hasClassOrSuper(item.getClass(), GROUP_ENTRY_CLASS)) {
                Object summary = invokeNoArgCached(item, getSummaryMethodCache, "getSummary");
                if (summary != null) {
                    notifEntry = summary;
                }
            }
            Object sbnObj = invokeNoArgCached(notifEntry, getSbnMethodCache, "getSbn");
            if (sbnObj instanceof StatusBarNotification) {
                StatusBarNotification sbn = (StatusBarNotification) sbnObj;
                String pkg = sbn.getPackageName();
                if (pkg != null && !pkg.isEmpty()) {
                    int userId = 0;
                    UserHandle handle = sbn.getUser();
                    if (handle != null) {
                        userId = handle.hashCode();
                    }
                    outApps.add(new LockscreenNotificationCapsulePolicy.AppIdentity(pkg, userId));
                }
            }
        }
    }

    private void syncFromExtStateManager(
            Object manager, int explicitNewState, Bundle explicitExtra) {
        if (manager == null) {
            return;
        }
        Boolean keyguardFlag = readBooleanFieldOrNull(
                manager, isKeyguardStateFieldCache, "isKeyguardState");
        if (keyguardFlag != null) {
            stateMachine.onKeyguardLockedChanged(keyguardFlag);
        }
        int state = explicitNewState;
        Object currentEvent = null;
        if (state < 0) {
            currentEvent = resolveCurrentExtStateEvent(manager);
            if (currentEvent != null) {
                state = readIntNoArg(currentEvent, extEventNewStateMethodCache, "getNewState", -1);
            }
        }
        if (state >= 0) {
            hasExtStateSignal = true;
            extStateIsImmersive = (state == EXT_STATE_IMMERSIVE);
            if (state == EXT_STATE_IMMERSIVE) {
                String key = readBundleString(explicitExtra, EXTRA_IMMERSIVE_KEY);
                if (key.isEmpty()) {
                    if (currentEvent == null) {
                        currentEvent = resolveCurrentExtStateEvent(manager);
                    }
                    if (currentEvent != null) {
                        Object extraObj = invokeNoArgCached(
                                currentEvent, extEventExtraMethodCache, "getExtra");
                        if (extraObj instanceof Bundle) {
                            key = readBundleString((Bundle) extraObj, EXTRA_IMMERSIVE_KEY);
                        }
                    }
                }
                if (!key.isEmpty()) {
                    extStateImmersiveKey = key;
                }
            } else {
                extStateImmersiveKey = "";
                trackedImmersiveCardRef = new WeakReference<>(null);
                immersiveBgShowingMedia = false;
            }
        }
    }

    private Object resolveCurrentExtStateEvent(Object manager) {
        Object stateFlow = invokeNoArgCached(
                manager, extStateEventMethodCache, "getExtStateEvent");
        return stateFlow == null
                ? null
                : invokeNoArgCached(stateFlow, stateFlowValueMethodCache, "getValue");
    }

    private View resolveAmbientImmersiveCard(ViewGroup container) {
        if (container == null) {
            return null;
        }
        Object animHelper = invokeNoArgCached(
                container, getAnimatorHelperMethodCache, "getAnimatorHelper");
        Object ambient = animHelper == null
                ? null
                : invokeNoArgCached(animHelper, getAmbientStateMethodCache, "getAmbientState");
        if (ambient == null) {
            return null;
        }
        Object card = invokeNoArgCached(ambient, getImmersiveCardMethodCache, "getImmersiveCard");
        if (card == null) {
            card = readObjectField(ambient, immersiveCardFieldCache, "immersiveCard");
        }
        return card instanceof View ? (View) card : null;
    }

    private String resolveActiveImmersiveKey() {
        if (!extStateImmersiveKey.isEmpty()) {
            return extStateImmersiveKey;
        }
        Object showing = resolveShowingMediaEntry(immersiveBgContainerRef.get());
        if (showing == null) {
            return "";
        }
        Object rowEntry = invokeNoArgCached(showing, getEntryMethodCache, "getEntry");
        if (rowEntry == null) {
            rowEntry = readObjectField(showing, entryFieldCache, "entry");
        }
        return rowEntry == null ? "" : readStringNoArg(rowEntry, getKeyMethodCache, "getKey");
    }

    private Object resolveActiveImmersiveStackRow() {
        Object showing = resolveShowingMediaEntry(immersiveBgContainerRef.get());
        if (showing == null) {
            return null;
        }
        Object stackView = invokeNoArgCached(showing, getStackViewMethodCache, "getStackView");
        if (stackView == null) {
            stackView = readObjectField(showing, stackViewFieldCache, "stackView");
        }
        return stackView;
    }

    private String resolveCapsuleItemKey(View child, Object rowEntry) {
        String key = readStringNoArg(child, getKeyMethodCache, "getKey");
        if (key.isEmpty() && rowEntry != null) {
            key = readStringNoArg(rowEntry, getKeyMethodCache, "getKey");
        }
        return key;
    }

    private static String readBundleString(Bundle bundle, String key) {
        if (bundle == null || key == null) {
            return "";
        }
        try {
            String value = bundle.getString(key);
            return value == null ? "" : value.trim();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private boolean computeDesiredLockscreenMusicActive() {
        if (hasExtStateSignal) {
            return extStateIsImmersive;
        }
        boolean musicActive = immersiveBgShowingMedia || lyricModeHint;
        if (!musicActive
                && (!stateMachine.isScreenOn() || stateMachine.isAodActive())
                && stateMachine.isLockscreenMusicActive()) {
            return true;
        }
        return musicActive;
    }

    private void syncLockscreenMusicActiveAndApply(
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode, boolean allowAnimate) {
        stateMachine.onLockscreenMusicActiveChanged(computeDesiredLockscreenMusicActive());
        LockscreenNotificationCapsulePolicy.DisplayMode nextMode = stateMachine.currentMode();
        if (nextMode != prevMode) {
            if (stateMachine.isTextModeEligible() && !lastSnapshot.isEmpty()) {
                ensureSummaryViewMounted(capsuleContainerRef.get());
                updateSummaryVisualContent();
            }
            handleModeTransition(prevMode, allowAnimate);
            applyCurrentVisuals();
        }
    }

    private boolean isImmersiveBgShowingMedia(ViewGroup bgContainer) {
        return resolveShowingMediaEntry(bgContainer) != null;
    }

    private Object resolveShowingMediaEntry(ViewGroup bgContainer) {
        if (bgContainer == null) {
            return null;
        }
        Object ambientState = readObjectField(bgContainer, ambientStateFieldCache, "ambientState");
        if (ambientState == null) {
            return null;
        }
        Object showing = invokeNoArgCached(
                ambientState, showingEntryMethodCache, "getShowingEntry");
        if (showing == null) {
            return null;
        }
        return readIntField(showing, cardTypeFieldCache, "cardType", -1)
                        == CARD_TYPE_IMMERSIVE_MEDIA
                ? showing
                : null;
    }

    private void settleAllSpringsAndStopChoreographer() {
        modeSwitchSpring.retarget(modeSwitchSpring.target(), true);
        summaryEntranceSpring.retarget(summaryEntranceSpring.target(), true);
        touchAlphaSpring.retarget(1.0, true);
        aodDockSpring.retarget(aodDockSpring.target(), true);
        crossfadeRevealing = false;
        cancelChoreographer();
    }

    private void handleModeTransition(
            LockscreenNotificationCapsulePolicy.DisplayMode prevMode, boolean allowAnimate) {
        LockscreenNotificationCapsulePolicy.DisplayMode nextMode = stateMachine.currentMode();
        boolean animators = areAnimatorsEnabled();
        boolean screenInteractive = stateMachine.isScreenOn() && !stateMachine.isAodActive();

        if (nextMode == LockscreenNotificationCapsulePolicy.DisplayMode.HIDDEN_EMPTY) {
            crossfadeRevealing = false;
            modeSwitchSpring.retarget(1.0, true);
            summaryEntranceSpring.retarget(1.0, true);
            touchAlphaSpring.retarget(1.0, true);
            return;
        }

        if (nextMode == LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT) {
            boolean canAnimate = allowAnimate && animators && screenInteractive && stateMachine.isKeyguardLocked();
            if (prevMode == nextMode) {
                if (modeSwitchSpring.target() > 0.5) {
                    crossfadeRevealing = false;
                    modeSwitchSpring.retarget(0.0, !canAnimate);
                    if (!canAnimate) {
                        summaryEntranceSpring.retarget(1.0, true);
                        touchAlphaSpring.retarget(1.0, true);
                    } else {
                        ensureChoreographer();
                    }
                }
                return;
            }
            crossfadeRevealing = false;
            if (!canAnimate) {
                modeSwitchSpring.retarget(0.0, true);
                summaryEntranceSpring.retarget(1.0, true);
                touchAlphaSpring.retarget(1.0, true);
                return;
            }
            if (prevMode == LockscreenNotificationCapsulePolicy.DisplayMode.HIDDEN_EMPTY) {
                // Keep native capsule strictly hidden while summary glides up into place.
                modeSwitchSpring.retarget(0.0, true);
                summaryEntranceSpring.retarget(0.0, true);
                summaryEntranceSpring.retarget(1.0, false);
                touchAlphaSpring.retarget(1.0, true);
            } else {
                summaryEntranceSpring.retarget(1.0, summaryEntranceSpring.value() >= 0.999);
                modeSwitchSpring.retarget(0.0, false);
                boolean hiddenNow = LockscreenNotificationCapsulePolicy.textCrossfadeOpacity(
                        modeSwitchSpring.value()) <= 0.002f;
                touchAlphaSpring.retarget(1.0, hiddenNow);
            }
            ensureChoreographer();
            return;
        }

        // nextMode == REVEALED_CAPSULE
        boolean canStayAnimated = animators
                && stateMachine.isFeatureEnabled()
                && stateMachine.isKeyguardLocked()
                && screenInteractive
                && !stateMachine.isSystemUiSuppressed()
                && !stateMachine.isStackExpanded()
                && stateMachine.isCapsuleContainerVisible();
        if (prevMode == nextMode) {
            if (modeSwitchSpring.target() < 0.5
                    || (!modeSwitchSpring.isSettled() && !canStayAnimated)) {
                crossfadeRevealing = false;
                modeSwitchSpring.retarget(1.0, true);
                summaryEntranceSpring.retarget(1.0, true);
                touchAlphaSpring.retarget(1.0, true);
            }
            return;
        }
        boolean canAnimateExit = allowAnimate
                && prevMode == LockscreenNotificationCapsulePolicy.DisplayMode.COLLAPSED_TEXT
                && canStayAnimated;
        if (!canAnimateExit) {
            crossfadeRevealing = false;
            modeSwitchSpring.retarget(1.0, true);
            summaryEntranceSpring.retarget(1.0, true);
            touchAlphaSpring.retarget(1.0, true);
            return;
        }
        crossfadeRevealing = true;
        if (summaryEntranceSpring.value() < 0.999) {
            summaryEntranceSpring.retarget(0.0, false);
        } else {
            summaryEntranceSpring.retarget(1.0, true);
        }
        modeSwitchSpring.retarget(1.0, false);
        ensureChoreographer();
    }

    private void ensureSummaryViewMounted(ViewGroup container) {
        if (container == null) {
            return;
        }
        ViewParent rawParent = container.getParent();
        if (!(rawParent instanceof ViewGroup)) {
            return;
        }
        ViewGroup parent = (ViewGroup) rawParent;
        SummaryRowView existing = summaryViewRef.get();
        if (existing != null && existing.getParent() == parent) {
            return;
        }
        if (existing != null) {
            detachSummaryView(existing);
        }
        View tagged = parent.findViewWithTag(SUMMARY_VIEW_TAG);
        if (tagged instanceof SummaryRowView) {
            summaryViewRef = new WeakReference<>((SummaryRowView) tagged);
            return;
        }
        SummaryRowView summary = new SummaryRowView(container.getContext());
        summary.setTag(SUMMARY_VIEW_TAG);
        summary.setVisibility(View.INVISIBLE);
        summaryLayoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                repositionSummaryView();
            }
        };
        summary.addOnLayoutChangeListener(summaryLayoutListener);

        ViewGroup.LayoutParams lp;
        if (parent instanceof FrameLayout) {
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.START);
            lp = flp;
        } else {
            lp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        int insertIndex = parent.indexOfChild(container);
        if (insertIndex >= 0 && insertIndex + 1 <= parent.getChildCount()) {
            parent.addView(summary, insertIndex + 1, lp);
        } else {
            parent.addView(summary, lp);
        }
        summaryViewRef = new WeakReference<>(summary);
    }

    private void hideAndDetachSummaryView() {
        SummaryRowView summary = summaryViewRef.get();
        if (summary != null) {
            detachSummaryView(summary);
        }
        summaryViewRef = new WeakReference<>(null);
    }

    private void detachSummaryView(SummaryRowView summary) {
        if (summaryLayoutListener != null) {
            try {
                summary.removeOnLayoutChangeListener(summaryLayoutListener);
            } catch (Throwable ignored) {
            }
        }
        summaryLayoutListener = null;
        ViewParent parent = summary.getParent();
        if (parent instanceof ViewGroup) {
            try {
                ((ViewGroup) parent).removeView(summary);
            } catch (Throwable ignored) {
            }
        }
    }

    private void updateSummaryVisualContent() {
        SummaryRowView summary = summaryViewRef.get();
        if (summary == null) {
            return;
        }
        boolean isLightBg = stateMachine.isScreenOn()
                && !stateMachine.isAodActive()
                && (adaptiveBackdropLight != null ? adaptiveBackdropLight : systemLightWallpaper);
        int textColor = LockscreenNotificationCapsulePolicy.resolveTextColor(isLightBg);
        int shadowColor = LockscreenNotificationCapsulePolicy.resolveShadowColor(isLightBg);
        boolean isZh = isChineseLocale(summary.getContext());
        String countText = LockscreenNotificationCapsulePolicy.formatCountText(
                lastSnapshot.totalCount, isZh);
        int maxAllowedWidth = computeSummaryMaxWidthPx(summary);
        summary.bindContent(
                countText,
                lastSnapshot.uniqueApps,
                showAppIcons && !lastSnapshot.uniqueApps.isEmpty(),
                textColor,
                shadowColor,
                maxAllowedWidth);
    }

    private int computeSummaryMaxWidthPx(View summary) {
        ViewGroup container = capsuleContainerRef.get();
        if (container == null || !(container.getParent() instanceof ViewGroup)) {
            return dp(summary.getContext(), 220f);
        }
        ViewGroup parent = (ViewGroup) container.getParent();
        int parentWidth = parent.getWidth();
        if (parentWidth <= 0) {
            return dp(summary.getContext(), 220f);
        }
        SafeBoundsProvider provider = safeBoundsProvider;
        if (provider != null && provider.computeBounds(parent, scratchSafeBounds)) {
            return Math.max(dp(summary.getContext(), 88f), scratchSafeBounds[1] - scratchSafeBounds[0]);
        }
        return Math.max(dp(summary.getContext(), 120f), parentWidth - dp(summary.getContext(), 40f));
    }

    private void repositionSummaryView() {
        SummaryRowView summary = summaryViewRef.get();
        ViewGroup container = capsuleContainerRef.get();
        if (summary == null || container == null || !(container.getParent() instanceof ViewGroup)) {
            return;
        }
        if (!computePillRectInParent(container, scratchPillRectInParent)) {
            return;
        }
        ViewGroup parent = (ViewGroup) container.getParent();
        int parentWidth = parent.getWidth();
        int safeLeft = dp(container.getContext(), 20f);
        int safeRight = Math.max(safeLeft + dp(container.getContext(), 88f),
                parentWidth - dp(container.getContext(), 20f));
        SafeBoundsProvider provider = safeBoundsProvider;
        if (provider != null && provider.computeBounds(parent, scratchSafeBounds)) {
            safeLeft = scratchSafeBounds[0];
            safeRight = scratchSafeBounds[1];
        }
        float centerX = scratchPillRectInParent.exactCenterX();
        float centerY = scratchPillRectInParent.exactCenterY();
        int w = summary.getWidth() > 0 ? summary.getWidth() : summary.getMeasuredWidth();
        int h = summary.getHeight() > 0 ? summary.getHeight() : summary.getMeasuredHeight();
        if (w <= 0 || h <= 0) {
            int maxW = Math.max(dp(container.getContext(), 88f), safeRight - safeLeft);
            summary.measure(
                    View.MeasureSpec.makeMeasureSpec(maxW, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            w = summary.getMeasuredWidth();
            h = summary.getMeasuredHeight();
        }
        float density = container.getResources().getDisplayMetrics().density;
        double switchProgress = LockscreenImmersiveControlsPolicy.clamp01(modeSwitchSpring.value());
        double entranceHide = 1.0 - LockscreenImmersiveControlsPolicy.clamp01(
                summaryEntranceSpring.value());
        double combinedHide = Math.max(switchProgress, entranceHide);
        float textScale = LockscreenNotificationCapsulePolicy.textSwitchScale(combinedHide);
        if (immersiveHideEnabled && immersiveHiddenOrAnimating) {
            textScale *= LockscreenNotificationCapsulePolicy.textSwitchScale(
                    immersiveLayoutProgress);
        }
        float textSwitchTy = LockscreenNotificationCapsulePolicy.textSwitchTranslationYPx(
                combinedHide, density);
        float tx = centerX - (w * 0.5f);
        if (tx < safeLeft) {
            tx = safeLeft;
        } else if (tx + w > safeRight) {
            tx = Math.max(safeLeft, safeRight - w);
        }
        double aodVal = externalAodProgressActive ? externalAodProgress : aodDockSpring.value();
        float dockProgress = LockscreenNotificationCapsulePolicy.resolveDockProgress(
                immersiveLayoutProgress, aodVal, immersiveHideEnabled);
        float dockOffsetYPx = LockscreenNotificationCapsulePolicy.computeDockedTextOffsetYPx(
                centerY,
                parent.getHeight(),
                resolveNavigationBarBottomInsetPx(parent),
                summary.visualContentHeightPx(),
                density,
                dockProgress);
        float ty = centerY - (h * 0.5f)
                + textSwitchTy
                + (immersiveHideEnabled ? immersiveTranslationYPx : dockOffsetYPx);
        if (w > 0 && h > 0) {
            float pivotX = w * 0.5f;
            float pivotY = h * 0.5f;
            if (Float.compare(summary.getPivotX(), pivotX) != 0) {
                summary.setPivotX(pivotX);
            }
            if (Float.compare(summary.getPivotY(), pivotY) != 0) {
                summary.setPivotY(pivotY);
            }
        }
        if (Float.compare(summary.getScaleX(), textScale) != 0) {
            summary.setScaleX(textScale);
        }
        if (Float.compare(summary.getScaleY(), textScale) != 0) {
            summary.setScaleY(textScale);
        }
        if (Float.compare(summary.getTranslationX(), tx) != 0) {
            summary.setTranslationX(tx);
        }
        if (Float.compare(summary.getTranslationY(), ty) != 0) {
            summary.setTranslationY(ty);
        }
    }

    private boolean computePillRectInParent(ViewGroup container, Rect outRect) {
        if (container == null || container.getWidth() <= 0 || container.getHeight() <= 0) {
            return false;
        }
        int offsetX = container.getLeft();
        int offsetY = container.getTop();
        Object hostObj = sharedHostView1Ref.get();
        if (hostObj instanceof View) {
            View host = (View) hostObj;
            if (host.getWidth() > 0 && host.getHeight() > 0) {
                outRect.set(
                        offsetX + host.getLeft(),
                        offsetY + host.getTop(),
                        offsetX + host.getRight(),
                        offsetY + host.getBottom());
                return true;
            }
        }
        Object cardCtrl = capsuleCardControlRef.get();
        if (cardCtrl != null) {
            Object rawRect = invokeNoArgCached(
                    cardCtrl, getCapsulePositionMethodCache, "getCapsulePosition");
            if (rawRect instanceof Rect && !((Rect) rawRect).isEmpty()) {
                Rect r = (Rect) rawRect;
                outRect.set(offsetX + r.left, offsetY + r.top, offsetX + r.right, offsetY + r.bottom);
                return true;
            }
        }
        Context ctx = container.getContext();
        int itemHeight = resolveCapsuleItemHeight(ctx);
        int itemWidth = Math.min(container.getWidth(), resolveCapsuleItemWidth(ctx));
        int marginBottom = readIntNoArg(
                container, getMarginBottomMethodCache, "getMarginBottom", dp(ctx, 24f));
        int left = offsetX + (container.getWidth() - itemWidth) / 2;
        int top = offsetY + Math.max(0, container.getHeight() - itemHeight - Math.max(0, marginBottom));
        outRect.set(left, top, left + itemWidth, top + itemHeight);
        return true;
    }

    private boolean isPointInsidePillOnScreen(
            float rawX, float rawY, float extraPadHDp, float extraPadVDp) {
        ViewGroup container = capsuleContainerRef.get();
        if (container == null || !container.isAttachedToWindow()) {
            return false;
        }
        if (!computePillRectInParent(container, scratchPillRectInParent)) {
            return false;
        }
        ViewParent parent = container.getParent();
        if (!(parent instanceof View)) {
            return false;
        }
        ((View) parent).getLocationOnScreen(scratchLocation);
        int padH = dp(container.getContext(), extraPadHDp);
        int padV = dp(container.getContext(), extraPadVDp);
        int minH = dp(container.getContext(), LockscreenNotificationCapsulePolicy.MIN_TOUCH_HEIGHT_DP);
        int left = scratchLocation[0] + scratchPillRectInParent.left - padH;
        int top = scratchLocation[1] + scratchPillRectInParent.top - padV;
        int right = scratchLocation[0] + scratchPillRectInParent.right + padH;
        int bottom = scratchLocation[1] + scratchPillRectInParent.bottom + padV;
        if (bottom - top < minH) {
            int extra = (minH - (bottom - top)) / 2;
            top -= extra;
            bottom += extra;
        }
        scratchPillRectOnScreen.set(left, top, right, bottom);
        return !scratchPillRectOnScreen.isEmpty()
                && rawX >= scratchPillRectOnScreen.left
                && rawX <= scratchPillRectOnScreen.right
                && rawY >= scratchPillRectOnScreen.top
                && rawY <= scratchPillRectOnScreen.bottom;
    }

    private boolean shouldManageCapsuleVisual() {
        return stateMachine.isTextModeEligible()
                || !modeSwitchSpring.isSettled()
                || !summaryEntranceSpring.isSettled()
                || (immersiveHideEnabled && immersiveHiddenOrAnimating);
    }

    private boolean isImmersiveBlockActive() {
        return LockscreenImmersiveControlsPolicy.shouldBlockCapsuleTouchDuringImmersive(
                immersiveHideEnabled,
                immersivePendingSilentRestore,
                immersiveControlsHidden,
                immersiveOpacityTarget,
                immersiveVisualOpacity);
    }

    private boolean shouldBlockNativeCapsuleTouchInternal() {
        boolean crossfadeToTextActive = !modeSwitchSpring.isSettled()
                && modeSwitchSpring.target() < 0.5;
        return LockscreenNotificationCapsulePolicy.shouldBlockNativeCapsuleTouch(
                stateMachine.isTextModeActive(),
                crossfadeToTextActive,
                isImmersiveBlockActive());
    }

    private float computeFinalCapsuleAlpha() {
        if (!stateMachine.isTextModeEligible() && modeSwitchSpring.isSettled()) {
            return LockscreenImmersiveControlsPolicy.resolveCapsuleImmersiveAlpha(
                    baseCapsuleAlpha,
                    immersiveVisualOpacity,
                    immersiveOpacityTarget,
                    immersiveRevealing);
        }
        float crossfadeOpacity =
                LockscreenNotificationCapsulePolicy.capsuleCrossfadeOpacity(modeSwitchSpring.value());
        return LockscreenNotificationCapsulePolicy.resolveFinalCapsuleAlpha(
                baseCapsuleAlpha,
                crossfadeOpacity,
                crossfadeRevealing,
                modeSwitchSpring.target(),
                immersiveVisualOpacity,
                immersiveHideEnabled && immersiveHiddenOrAnimating,
                immersiveRevealing,
                immersiveOpacityTarget);
    }

    private void applyCurrentVisuals() {
        ViewGroup container = capsuleContainerRef.get();
        if (container != null && container.isAttachedToWindow()) {
            ensurePreDrawGuard(container);
            if (!shouldManageCapsuleVisual()) {
                restoreCapsuleBaseline(container);
            } else {
                double switchProgress = (!stateMachine.isTextModeEligible()
                        && modeSwitchSpring.isSettled())
                        ? 1.0
                        : modeSwitchSpring.value();
                float density = container.getResources().getDisplayMetrics().density;
                float switchScale =
                        LockscreenNotificationCapsulePolicy.capsuleSwitchScale(switchProgress);
                float switchTransY =
                        LockscreenNotificationCapsulePolicy.capsuleSwitchTranslationYPx(
                                switchProgress, density);
                float desiredAlpha = computeFinalCapsuleAlpha();
                float desiredTranslationY = baseCapsuleTranslationY
                        + switchTransY
                        + (immersiveHideEnabled ? immersiveTranslationYPx : 0f);
                managedCapsuleWriteDepth++;
                try {
                    if (Math.abs(switchScale - 1f) > 0.0005f) {
                        boolean hasPill = computePillRectInParent(
                                container, scratchPillRectInParent);
                        float pivotX = hasPill
                                ? (scratchPillRectInParent.exactCenterX() - container.getLeft())
                                : (container.getWidth() * 0.5f);
                        float pivotY = hasPill
                                ? (scratchPillRectInParent.exactCenterY() - container.getTop())
                                : (container.getHeight() * 0.5f);
                        if (Float.compare(container.getPivotX(), pivotX) != 0) {
                            container.setPivotX(pivotX);
                        }
                        if (Float.compare(container.getPivotY(), pivotY) != 0) {
                            container.setPivotY(pivotY);
                        }
                        float desiredScaleX = baseCapsuleScaleX * switchScale;
                        float desiredScaleY = baseCapsuleScaleY * switchScale;
                        if (Float.compare(container.getScaleX(), desiredScaleX) != 0) {
                            container.setScaleX(desiredScaleX);
                        }
                        if (Float.compare(container.getScaleY(), desiredScaleY) != 0) {
                            container.setScaleY(desiredScaleY);
                        }
                    } else {
                        if (Float.compare(container.getScaleX(), baseCapsuleScaleX) != 0) {
                            container.setScaleX(baseCapsuleScaleX);
                        }
                        if (Float.compare(container.getScaleY(), baseCapsuleScaleY) != 0) {
                            container.setScaleY(baseCapsuleScaleY);
                        }
                        if (Float.compare(container.getPivotX(), baseCapsulePivotX) != 0) {
                            container.setPivotX(baseCapsulePivotX);
                        }
                        if (Float.compare(container.getPivotY(), baseCapsulePivotY) != 0) {
                            container.setPivotY(baseCapsulePivotY);
                        }
                    }
                    if (Float.compare(container.getAlpha(), desiredAlpha) != 0) {
                        container.setAlpha(desiredAlpha);
                    }
                    if (Float.compare(container.getTranslationY(), desiredTranslationY) != 0) {
                        container.setTranslationY(desiredTranslationY);
                    }
                    lastAppliedCapsuleAlpha = desiredAlpha;
                    lastAppliedCapsuleTranslationY = desiredTranslationY;
                } finally {
                    managedCapsuleWriteDepth--;
                }
            }
        }
        applySummaryAlphaAndTranslation();
    }

    private void applySummaryAlphaAndTranslation() {
        SummaryRowView summary = summaryViewRef.get();
        if (summary == null) {
            return;
        }
        boolean exitAnimating = !modeSwitchSpring.isSettled()
                && modeSwitchSpring.target() > 0.5
                && stateMachine.isFeatureEnabled()
                && stateMachine.isKeyguardLocked()
                && stateMachine.isScreenOn()
                && !stateMachine.isAodActive()
                && !stateMachine.isSystemUiSuppressed()
                && !stateMachine.isStackExpanded()
                && stateMachine.isCapsuleContainerVisible();
        if ((!stateMachine.isTextModeEligible() && !exitAnimating) || lastSnapshot.isEmpty()) {
            if (summary.getVisibility() != View.INVISIBLE) {
                summary.setVisibility(View.INVISIBLE);
            }
            if (summary.isClickable()) {
                summary.setClickable(false);
            }
            touchAlphaSpring.retarget(1.0, true);
            return;
        }
        float textCrossfade =
                LockscreenNotificationCapsulePolicy.textCrossfadeOpacity(modeSwitchSpring.value());
        float entranceAlpha = LockscreenNotificationCapsulePolicy.summaryEntranceOpacity(
                summaryEntranceSpring.value());
        float touchAlpha = LockscreenImmersiveControlsPolicy.clamp01(touchAlphaSpring.value());
        float immAlpha = (immersiveHideEnabled && immersiveHiddenOrAnimating)
                ? LockscreenImmersiveControlsPolicy.clamp01(immersiveVisualOpacity)
                : 1f;
        float baseAlpha = capsuleBaseCaptured
                ? LockscreenImmersiveControlsPolicy.clamp01(baseCapsuleAlpha)
                : 1f;
        float desiredAlpha = textCrossfade * entranceAlpha * touchAlpha * immAlpha * baseAlpha;
        boolean interactive = stateMachine.isInteractiveTextMode()
                && !isImmersiveBlockActive()
                && textCrossfade > 0.25f
                && entranceAlpha > 0.25f
                && baseAlpha > 0.1f;
        int desiredVis = desiredAlpha > 0.002f ? View.VISIBLE : View.INVISIBLE;
        if (summary.getVisibility() != desiredVis) {
            summary.setVisibility(desiredVis);
        }
        if (Float.compare(summary.getAlpha(), desiredAlpha) != 0) {
            summary.setAlpha(desiredAlpha);
        }
        if (summary.isClickable() != interactive) {
            summary.setClickable(interactive);
        }
        if (desiredVis == View.INVISIBLE && modeSwitchSpring.target() > 0.5) {
            touchAlphaSpring.retarget(1.0, true);
        }
        repositionSummaryView();
    }

    private void restoreCapsuleBaseline(ViewGroup container) {
        if (!capsuleBaseCaptured || container == null) {
            return;
        }
        managedCapsuleWriteDepth++;
        try {
            if (Float.compare(container.getScaleX(), baseCapsuleScaleX) != 0) {
                container.setScaleX(baseCapsuleScaleX);
            }
            if (Float.compare(container.getScaleY(), baseCapsuleScaleY) != 0) {
                container.setScaleY(baseCapsuleScaleY);
            }
            if (Float.compare(container.getPivotX(), baseCapsulePivotX) != 0) {
                container.setPivotX(baseCapsulePivotX);
            }
            if (Float.compare(container.getPivotY(), baseCapsulePivotY) != 0) {
                container.setPivotY(baseCapsulePivotY);
            }
            if (Float.compare(container.getAlpha(), baseCapsuleAlpha) != 0) {
                container.setAlpha(baseCapsuleAlpha);
            }
            if (Float.compare(container.getTranslationY(), baseCapsuleTranslationY) != 0) {
                container.setTranslationY(baseCapsuleTranslationY);
            }
            lastAppliedCapsuleAlpha = Float.NaN;
            lastAppliedCapsuleTranslationY = Float.NaN;
        } finally {
            managedCapsuleWriteDepth--;
        }
    }

    private void stepAnimations(long frameTimeNanos) {
        long prev = lastFrameNanos;
        lastFrameNanos = frameTimeNanos;
        double dtSec = prev > 0L
                ? Math.min(MAX_FRAME_DT_SEC, Math.max(0.0, (frameTimeNanos - prev) / 1_000_000_000.0))
                : (1.0 / 60.0);
        boolean touchActive = touchAlphaSpring.advance(dtSec);
        boolean switchActive = modeSwitchSpring.advance(dtSec);
        boolean entranceActive = summaryEntranceSpring.advance(dtSec);
        boolean aodDockActive = aodDockSpring.advance(dtSec);
        if (!switchActive) {
            crossfadeRevealing = false;
            if (modeSwitchSpring.target() > 0.5 && summaryEntranceSpring.target() < 0.5) {
                summaryEntranceSpring.retarget(1.0, true);
                entranceActive = false;
            }
        }
        applyCurrentVisuals();
        if (touchActive || switchActive || entranceActive || aodDockActive) {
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

    private Bitmap loadRoundedAppIcon(
            Context context, LockscreenNotificationCapsulePolicy.AppIdentity app, int sizePx, float radiusPx) {
        if (context == null || app == null || app.packageName.isEmpty() || sizePx <= 0) {
            return null;
        }
        String key = app.cacheKey() + ":" + sizePx;
        Bitmap cached = roundedIconCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        try {
            PackageManager pm = context.getPackageManager();
            Drawable raw = pm.getApplicationIcon(app.packageName);
            if (app.userId > 0) {
                UserHandle userHandle = resolveUserHandle(app.userId);
                if (userHandle != null) {
                    try {
                        Drawable badged = pm.getUserBadgedIcon(raw, userHandle);
                        if (badged != null) {
                            raw = badged;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            Bitmap src = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas srcCanvas = new Canvas(src);
            raw.setBounds(0, 0, sizePx, sizePx);
            raw.draw(srcCanvas);

            Bitmap rounded = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas outCanvas = new Canvas(rounded);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            BitmapShader shader = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix matrix = new Matrix();
            shader.setLocalMatrix(matrix);
            paint.setShader(shader);
            outCanvas.drawRoundRect(0f, 0f, sizePx, sizePx, radiusPx, radiusPx, paint);
            src.recycle();
            roundedIconCache.put(key, rounded);
            return rounded;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressLint("PrivateApi")
    private UserHandle resolveUserHandle(int userId) {
        Object cached = userHandleOfMethodCache.get(UserHandle.class);
        if (cached == MISSING_MEMBER) {
            return null;
        }
        Method method = cached instanceof Method ? (Method) cached : null;
        if (method == null) {
            try {
                method = UserHandle.class.getDeclaredMethod("of", int.class);
                method.setAccessible(true);
                userHandleOfMethodCache.put(UserHandle.class, method);
            } catch (Throwable ignored) {
                userHandleOfMethodCache.put(UserHandle.class, MISSING_MEMBER);
                return null;
            }
        }
        try {
            Object res = method.invoke(null, userId);
            return res instanceof UserHandle ? (UserHandle) res : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int resolveCapsuleItemHeight(Context context) {
        Object cardCtrl = capsuleCardControlRef.get();
        if (cardCtrl != null) {
            int h = readIntNoArg(cardCtrl, getItemHeightMethodCache, "getItemHeight", 0);
            if (h > 0) {
                return h;
            }
        }
        int cfgH = readCapsuleConfigInt(context, configItemHeightMethodCache, "getItemHeight");
        return cfgH > 0 ? cfgH : dp(context, 44f);
    }

    private int resolveCapsuleItemWidth(Context context) {
        Object cardCtrl = capsuleCardControlRef.get();
        if (cardCtrl != null) {
            int w = readIntNoArg(cardCtrl, getItemWidthMethodCache, "getItemWidth", 0);
            if (w > 0) {
                return w;
            }
        }
        int cfgW = readCapsuleConfigInt(context, configItemWidthMethodCache, "getItemWidth");
        return cfgW > 0 ? cfgW : dp(context, 220f);
    }

    private int readCapsuleConfigInt(
            Context context, WeakHashMap<Class<?>, Object> methodCache, String methodName) {
        if (context == null) {
            return 0;
        }
        try {
            Class<?> configClass = Class.forName(
                    CAPSULE_CONFIG_CLASS, false, context.getClassLoader());
            Object cachedField = configInstanceFieldCache.get(configClass);
            if (cachedField == MISSING_MEMBER) {
                return 0;
            }
            Field instanceField = cachedField instanceof Field ? (Field) cachedField : null;
            if (instanceField == null) {
                instanceField = configClass.getDeclaredField("INSTANCE");
                instanceField.setAccessible(true);
                configInstanceFieldCache.put(configClass, instanceField);
            }
            Object instance = instanceField.get(null);
            return instance == null ? 0 : readIntNoArg(instance, methodCache, methodName, 0);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private final class SummaryRowView extends LinearLayout {
        private final View dotView;
        private final LinearLayout iconsContainer;
        private final TextView overflowBadgeView;
        private final TextView labelView;
        private final int iconSizePx;
        private final float iconRadiusPx;
        private final int iconGapPx;
        private final int iconGroupGapPx;
        private final int dotSizePx;
        private final int dotGapPx;
        private final int touchPadPx;
        private boolean trackingTap;
        private float downX;
        private float downY;

        SummaryRowView(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setClipChildren(false);
            setClipToPadding(false);

            iconSizePx = dp(context, LockscreenNotificationCapsulePolicy.ICON_SIZE_DP);
            iconRadiusPx = LockscreenNotificationCapsulePolicy.ICON_CORNER_RADIUS_DP
                    * context.getResources().getDisplayMetrics().density;
            iconGapPx = dp(context, LockscreenNotificationCapsulePolicy.ICON_GAP_DP);
            iconGroupGapPx = dp(context, LockscreenNotificationCapsulePolicy.ICON_GROUP_TEXT_GAP_DP);
            dotSizePx = dp(context, LockscreenNotificationCapsulePolicy.DOT_SIZE_DP);
            dotGapPx = dp(context, LockscreenNotificationCapsulePolicy.DOT_TEXT_GAP_DP);
            touchPadPx = dp(context, LockscreenNotificationCapsulePolicy.TOUCH_PADDING_DP);

            setPadding(touchPadPx, touchPadPx, touchPadPx, touchPadPx);
            setMinimumHeight(dp(context, LockscreenNotificationCapsulePolicy.MIN_TOUCH_HEIGHT_DP));

            dotView = new View(context);
            GradientDrawable dotDrawable = new GradientDrawable();
            dotDrawable.setShape(GradientDrawable.OVAL);
            dotDrawable.setColor(LockscreenNotificationCapsulePolicy.LIGHT_TEXT_COLOR);
            dotView.setBackground(dotDrawable);
            LayoutParams dotLp = new LayoutParams(dotSizePx, dotSizePx);
            dotLp.setMarginEnd(dotGapPx);
            addView(dotView, dotLp);

            iconsContainer = new LinearLayout(context);
            iconsContainer.setOrientation(HORIZONTAL);
            iconsContainer.setGravity(Gravity.CENTER_VERTICAL);
            LayoutParams iconsLp = new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            iconsLp.setMarginEnd(iconGroupGapPx);
            iconsContainer.setVisibility(View.GONE);
            addView(iconsContainer, iconsLp);

            overflowBadgeView = new TextView(context);
            overflowBadgeView.setSingleLine(true);
            overflowBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            overflowBadgeView.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
            overflowBadgeView.setVisibility(View.GONE);

            labelView = new TextView(context);
            labelView.setSingleLine(true);
            labelView.setIncludeFontPadding(false);
            labelView.setEllipsize(TextUtils.TruncateAt.END);
            labelView.setGravity(Gravity.CENTER_VERTICAL);
            labelView.setTextSize(
                    TypedValue.COMPLEX_UNIT_SP, LockscreenNotificationCapsulePolicy.TEXT_SIZE_SP);
            labelView.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
            addView(labelView, new LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        float visualContentHeightPx() {
            int labelH = labelView.getHeight() > 0
                    ? labelView.getHeight()
                    : labelView.getMeasuredHeight();
            int dotH = dotView.getVisibility() == View.VISIBLE
                    ? (dotView.getHeight() > 0 ? dotView.getHeight() : dotView.getMeasuredHeight())
                    : 0;
            int iconsH = iconsContainer.getVisibility() == View.VISIBLE
                    ? (iconsContainer.getHeight() > 0
                            ? iconsContainer.getHeight()
                            : iconsContainer.getMeasuredHeight())
                    : 0;
            return Math.max(labelH, Math.max(dotH, iconsH));
        }

        void bindContent(
                String countText,
                List<LockscreenNotificationCapsulePolicy.AppIdentity> apps,
                boolean useAppIcons,
                int textColor,
                int shadowColor,
                int maxAllowedWidthPx) {
            labelView.setText(countText);
            labelView.setTextColor(textColor);
            float shadowRadius = 3f * getResources().getDisplayMetrics().density;
            float shadowDy = 1f * getResources().getDisplayMetrics().density;
            labelView.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor);

            overflowBadgeView.setTextColor(textColor);
            overflowBadgeView.setShadowLayer(shadowRadius, 0f, shadowDy, shadowColor);

            if (dotView.getBackground() instanceof GradientDrawable) {
                ((GradientDrawable) dotView.getBackground()).setColor(textColor);
            }

            if (!useAppIcons || apps == null || apps.isEmpty()) {
                iconsContainer.setVisibility(View.GONE);
                iconsContainer.removeAllViews();
                dotView.setVisibility(View.VISIBLE);
                return;
            }

            float textWidth = labelView.getPaint().measureText(countText);
            int availableIconsWidth = Math.max(
                    0,
                    maxAllowedWidthPx
                            - (touchPadPx * 2)
                            - (int) Math.ceil(textWidth)
                            - iconGroupGapPx);
            int estimatedBadgeWidth =
                    (int) Math.ceil(overflowBadgeView.getPaint().measureText("+" + apps.size()))
                            + dp(getContext(), 2f);
            int visibleCount = LockscreenNotificationCapsulePolicy.computeVisibleIconCount(
                    apps.size(), availableIconsWidth, iconSizePx, iconGapPx, estimatedBadgeWidth);
            if (visibleCount <= 0) {
                iconsContainer.setVisibility(View.GONE);
                iconsContainer.removeAllViews();
                dotView.setVisibility(View.VISIBLE);
                return;
            }

            dotView.setVisibility(View.GONE);
            iconsContainer.setVisibility(View.VISIBLE);
            iconsContainer.removeAllViews();
            int rendered = 0;
            for (int i = 0; i < visibleCount; i++) {
                Bitmap icon = loadRoundedAppIcon(getContext(), apps.get(i), iconSizePx, iconRadiusPx);
                if (icon == null) {
                    continue;
                }
                ImageView iv = new ImageView(getContext());
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setImageBitmap(icon);
                LayoutParams lp = new LayoutParams(iconSizePx, iconSizePx);
                if (rendered > 0) {
                    lp.setMarginStart(iconGapPx);
                }
                iconsContainer.addView(iv, lp);
                rendered++;
            }
            if (rendered == 0) {
                iconsContainer.setVisibility(View.GONE);
                dotView.setVisibility(View.VISIBLE);
                return;
            }
            int remaining = apps.size() - visibleCount;
            if (remaining > 0) {
                overflowBadgeView.setText("+" + remaining);
                overflowBadgeView.setVisibility(View.VISIBLE);
                LayoutParams badgeLp = new LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.setMarginStart(iconGapPx);
                iconsContainer.addView(overflowBadgeView, badgeLp);
            } else {
                overflowBadgeView.setVisibility(View.GONE);
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event == null
                    || !isClickable()
                    || !stateMachine.isInteractiveTextMode()
                    || isImmersiveBlockActive()) {
                return false;
            }
            int action = event.getActionMasked();
            float x = event.getX();
            float y = event.getY();
            int slop = resolveTouchSlopPx();
            if (action == MotionEvent.ACTION_DOWN) {
                trackingTap = true;
                downX = x;
                downY = y;
                touchAlphaSpring.retarget(
                        LockscreenNotificationCapsulePolicy.TOUCH_PRESSED_ALPHA, false);
                applySummaryAlphaAndTranslation();
                ensureChoreographer();
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (trackingTap) {
                    float dx = x - downX;
                    float dy = y - downY;
                    boolean inside = x >= -slop && x <= getWidth() + slop
                            && y >= -slop && y <= getHeight() + slop;
                    if (!inside || (dx * dx + dy * dy) > (float) slop * (float) slop) {
                        trackingTap = false;
                        touchAlphaSpring.retarget(1.0, false);
                        ensureChoreographer();
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                boolean validTap = trackingTap;
                trackingTap = false;
                boolean switched = false;
                if (validTap) {
                    Runnable interaction = userInteractionCallback;
                    if (interaction != null) {
                        try {
                            interaction.run();
                        } catch (Throwable ignored) {
                        }
                    }
                    LockscreenNotificationCapsulePolicy.DisplayMode prevMode =
                            stateMachine.currentMode();
                    if (stateMachine.onSummaryClicked()) {
                        switched = true;
                        handleModeTransition(prevMode, true);
                    }
                }
                if (!switched) {
                    touchAlphaSpring.retarget(1.0, false);
                }
                applyCurrentVisuals();
                ensureChoreographer();
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                trackingTap = false;
                touchAlphaSpring.retarget(1.0, false);
                ensureChoreographer();
                return true;
            }
            return super.onTouchEvent(event);
        }
    }

    private static int parsePositiveDigits(CharSequence text) {
        if (text == null || text.length() == 0) {
            return 0;
        }
        int val = 0;
        boolean found = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                val = val * 10 + (c - '0');
                found = true;
                if (val >= LockscreenNotificationCapsulePolicy.MAX_NOTIFICATION_COUNT) {
                    return LockscreenNotificationCapsulePolicy.MAX_NOTIFICATION_COUNT;
                }
            } else if (found) {
                break;
            }
        }
        return found ? val : 0;
    }

    private static boolean isChineseLocale(Context context) {
        Locale locale = null;
        if (context != null && context.getResources() != null) {
            locale = context.getResources().getConfiguration().getLocales().get(0);
        }
        if (locale == null) {
            locale = Locale.getDefault();
        }
        return locale != null && "zh".equalsIgnoreCase(locale.getLanguage());
    }

    private Object unwrapLazy(Object maybeLazy) {
        if (maybeLazy == null) {
            return null;
        }
        String className = maybeLazy.getClass().getName();
        if (className.startsWith("dagger.") || className.endsWith("Lazy")) {
            Object value = invokeNoArgCached(maybeLazy, lazyGetMethodCache, "get");
            return value != null ? value : maybeLazy;
        }
        return maybeLazy;
    }

    private static boolean hasClassOrSuper(Class<?> type, String className) {
        for (Class<?> cursor = type; cursor != null && cursor != Object.class;
                cursor = cursor.getSuperclass()) {
            if (className.equals(cursor.getName())) {
                return true;
            }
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

    private Boolean readBooleanFieldOrNull(
            Object instance, WeakHashMap<Class<?>, Object> cache, String fieldName) {
        Field field = resolveField(instance.getClass(), cache, fieldName);
        if (field == null) {
            return null;
        }
        try {
            return field.getBoolean(instance);
        } catch (Throwable ignored) {
            return null;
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

    private static int resolveNavigationBarBottomInsetPx(View view) {
        if (view == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return 0;
        }
        WindowInsets insets = view.getRootWindowInsets();
        if (insets == null) {
            return 0;
        }
        return Math.max(
                0, insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom);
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
        for (Class<?> cursor = type; cursor != null && cursor != Object.class;
                cursor = cursor.getSuperclass()) {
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
            for (Class<?> cursor = type; cursor != null && cursor != Object.class;
                    cursor = cursor.getSuperclass()) {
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

    private int readIntNoArg(
            Object instance, WeakHashMap<Class<?>, Object> cache, String methodName, int fallback) {
        Object val = invokeNoArgCached(instance, cache, methodName);
        return val instanceof Number ? ((Number) val).intValue() : fallback;
    }

    private String readStringNoArg(
            Object instance, WeakHashMap<Class<?>, Object> cache, String methodName) {
        Object val = invokeNoArgCached(instance, cache, methodName);
        return val instanceof String ? ((String) val).trim() : "";
    }

    private static boolean isKeyguardLocked(Context context) {
        if (context == null) {
            return false;
        }
        try {
            KeyguardManager km =
                    (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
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
        Context ctx = appContextRef.get();
        if (ctx != null) {
            cachedTouchSlopPx = ViewConfiguration.get(ctx).getScaledTouchSlop();
            return Math.max(8, cachedTouchSlopPx);
        }
        return 24;
    }

    private static boolean areAnimatorsEnabled() {
        try {
            return ValueAnimator.areAnimatorsEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static int dp(Context context, float value) {
        if (context == null || context.getResources() == null) {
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
