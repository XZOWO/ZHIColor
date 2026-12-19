package com.naivety.zhicolor.bridge;

import android.annotation.SuppressLint;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.RelativeLayout;

import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugArea;
import com.naivety.zhicolor.bridge.diagnostics.StructuredBridgeLog;
import com.naivety.zhicolor.bridge.render.LyricColorCrossfadeController;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Places and synchronizes the lockscreen translation toggle in the empty top-left corner of
 * ColorOS 17's expanded media-card {@code header_container}, mirroring the native top-right
 * {@code img_top_right_Immersive_icon} so the player's bottom-left favorite/like button stays
 * completely untouched.
 *
 * <p>On ColorOS 16 (where {@code header_container} does not exist and expanded cards keep
 * {@code img_album_art} visible at top-left), {@link #supportsHeaderTopLeftSlot(Context)}
 * returns {@code false} so the legacy binder path remains active.</p>
 */
final class LockscreenHeaderTranslationButtonController {

    interface Host {
        Context currentApplicationContext();

        boolean isFeatureEnabled();

        String currentPackageName();

        boolean userWantsButton(String packageName);

        boolean hasTranslations();

        boolean isTranslationEnabled(String packageName);

        String actionDescription(String packageName);

        Drawable createHeaderTranslationIconDrawable(String packageName);

        void onTranslationToggleClicked(String packageName);

        float currentCardDarkInkFraction();

        default void onHeaderButtonInteraction() {
        }

        default float currentCardRevealButtonAlpha() {
            return 1f;
        }

        default boolean isCardHiddenByImmersiveControls(ViewGroup cardRoot) {
            return false;
        }
    }

    static final String PLUGIN_PACKAGE = "com.oplus.systemui.plugins";
    static final String HEADER_BUTTON_TAG = "zhicolor_header_translation_button";
    static final String NOTIFICATION_CARD_NAME = "MP_Notification";
    static final String STATUS_BAR_CARD_NAME = "MP_StatusBar";

    static final int BUTTON_TOUCH_SIZE_DP = 40;
    static final int ICON_VISUAL_SIZE_DP = 22;
    static final int FALLBACK_TOP_RIGHT_SIZE_DP = 36;
    static final int FALLBACK_TOP_RIGHT_MARGIN_END_DP = 10;
    static final int FALLBACK_TOP_RIGHT_MARGIN_TOP_DP = -6;
    static final float PRESS_SCALE = 0.88f;
    static final float ACTIVE_ALPHA_THRESHOLD = 0.01f;
    static final float ALBUM_ART_BLOCKING_ALPHA = 0.35f;

    private static final long PRESS_DOWN_DURATION_MS = 110L;
    private static final long PRESS_UP_DURATION_MS = 260L;
    private static final long ICON_ALPHA_DURATION_MS = 180L;
    private static final long ROOT_SCAN_THROTTLE_MS = 50L;
    private static final int MAX_ANCESTOR_CARD_DEPTH = 6;
    private static final int MAX_ROOT_SCAN_NODES = 6_000;
    private static final PathInterpolator PRESS_DOWN_INTERPOLATOR = new PathInterpolator(0.2f, 0f, 0f, 1f);
    private static final OvershootInterpolator PRESS_UP_INTERPOLATOR = new OvershootInterpolator(1.25f);
    private static final PathInterpolator ICON_ALPHA_INTERPOLATOR = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    static final class Placement {
        final int widthPx;
        final int heightPx;
        final int marginStartPx;
        final int topMarginPx;
        final int paddingPx;

        Placement(int widthPx, int heightPx, int marginStartPx, int topMarginPx, int paddingPx) {
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.marginStartPx = marginStartPx;
            this.topMarginPx = topMarginPx;
            this.paddingPx = paddingPx;
        }
    }

    private static final class CardHeaderSlot {
        final WeakReference<RelativeLayout> header;
        final WeakReference<ViewGroup> cardRoot;
        final WeakReference<View> topRightIcon;
        final WeakReference<View> albumArt;
        ImageView button;
        ViewTreeObserver.OnPreDrawListener preDrawListener;
        Boolean lastPresentedEnabled;
        String lastIconPackage = "";
        float lastDarkInkFraction = -1f;
        float lastTopRightScaleX = 1f;
        float lastTopRightScaleY = 1f;
        float lastRevealScale = 1f;
        float pressScale = 1f;
        ValueAnimator pressAnimator;
        ValueAnimator iconAlphaAnimator;

        CardHeaderSlot(
                RelativeLayout header,
                ViewGroup cardRoot,
                View topRightIcon,
                View albumArt) {
            this.header = new WeakReference<>(header);
            this.cardRoot = new WeakReference<>(cardRoot);
            this.topRightIcon = new WeakReference<>(topRightIcon);
            this.albumArt = new WeakReference<>(albumArt);
        }
    }

    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private final WeakHashMap<ViewGroup, CardHeaderSlot> slots = new WeakHashMap<>();
    private final WeakHashMap<ViewGroup, Boolean> cardIsStatusBar = new WeakHashMap<>();
    private final WeakHashMap<View, Long> lastRootScanAt = new WeakHashMap<>();

    private final WeakHashMap<Class<?>, Field> bgDrawableFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Field> bgNameFieldCache = new WeakHashMap<>();

    private Boolean cachedSupported;
    private int cachedHeaderContainerId;
    private int cachedTopRightImmersiveIconId;
    private int cachedAlbumArtId;
    private int cachedResourcesHash;

    LockscreenHeaderTranslationButtonController(Host host) {
        this.host = host;
    }

    static boolean isHeaderTranslationButton(View view) {
        return view instanceof ImageView && HEADER_BUTTON_TAG.equals(view.getTag());
    }

    static Placement computeMirroredPlacement(
            int topRightWidthPx,
            int topRightHeightPx,
            int topRightMarginEndPx,
            int topRightTopMarginPx,
            float density) {
        float safeDensity = density > 0f ? density : 3f;
        int refW = topRightWidthPx > 0
                ? topRightWidthPx
                : dp(FALLBACK_TOP_RIGHT_SIZE_DP, safeDensity);
        int refH = topRightHeightPx > 0
                ? topRightHeightPx
                : dp(FALLBACK_TOP_RIGHT_SIZE_DP, safeDensity);
        int buttonSize = Math.max(dp(BUTTON_TOUCH_SIZE_DP, safeDensity), refW);
        int centerFromEdge = Math.max(0, topRightMarginEndPx) + (refW / 2);
        int centerFromPaddingTop = topRightTopMarginPx + (refH / 2);
        int marginStart = Math.max(0, centerFromEdge - (buttonSize / 2));
        int topMargin = centerFromPaddingTop - (buttonSize / 2);
        int iconSize = dp(ICON_VISUAL_SIZE_DP, safeDensity);
        int padding = Math.max(0, (buttonSize - iconSize) / 2);
        return new Placement(buttonSize, buttonSize, marginStart, topMargin, padding);
    }

    static boolean albumArtBlocksTopLeft(boolean visible, int width, int height, float alpha) {
        return visible && width > 0 && height > 0 && alpha > ALBUM_ART_BLOCKING_ALPHA;
    }

    static float computeRevealFactor(
            boolean albumArtVisible, int albumArtWidth, int albumArtHeight, float albumArtAlpha) {
        if (!albumArtVisible || albumArtWidth <= 0 || albumArtHeight <= 0 || albumArtAlpha <= 0f) {
            return 1f;
        }
        if (albumArtAlpha >= ALBUM_ART_BLOCKING_ALPHA) {
            return 0f;
        }
        float raw = 1f - (albumArtAlpha / ALBUM_ART_BLOCKING_ALPHA);
        return raw * raw * (3f - 2f * raw);
    }

    static boolean shouldShowHeaderButton(
            boolean featureEnabled,
            boolean userWantsButton,
            boolean hasTranslations,
            boolean isStatusBarCard,
            boolean cardVisible,
            boolean topRightVisible,
            boolean topRightClickable,
            float topRightAlpha,
            boolean albumArtBlocking) {
        return featureEnabled
                && userWantsButton
                && hasTranslations
                && !isStatusBarCard
                && cardVisible
                && topRightVisible
                && topRightClickable
                && topRightAlpha > ACTIVE_ALPHA_THRESHOLD
                && !albumArtBlocking;
    }

    private static int dp(int valueDp, float density) {
        return Math.round(valueDp * density);
    }

    private static float clamp01(float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            return 0f;
        }
        return Math.min(1f, value);
    }

    boolean supportsHeaderTopLeftSlot(Context context) {
        if (context == null) {
            return Boolean.TRUE.equals(cachedSupported);
        }
        synchronized (lock) {
            if (cachedSupported != null && cachedHeaderContainerId != 0
                    && cachedTopRightImmersiveIconId != 0 && cachedAlbumArtId != 0) {
                return cachedSupported;
            }
            try {
                Resources pluginResources = context.getPackageManager()
                        .getResourcesForApplication(PLUGIN_PACKAGE);
                if (pluginResources == null) {
                    cachedSupported = Boolean.FALSE;
                    return false;
                }
                int headerId = pluginResources.getIdentifier(
                        "header_container", "id", PLUGIN_PACKAGE);
                int topRightId = pluginResources.getIdentifier(
                        "img_top_right_Immersive_icon", "id", PLUGIN_PACKAGE);
                int albumId = pluginResources.getIdentifier(
                        "img_album_art", "id", PLUGIN_PACKAGE);
                cachedHeaderContainerId = headerId;
                cachedTopRightImmersiveIconId = topRightId;
                cachedAlbumArtId = albumId;
                cachedResourcesHash = System.identityHashCode(pluginResources);
                boolean supported = headerId != 0 && topRightId != 0 && albumId != 0;
                cachedSupported = supported;
                debug("CAPABILITY", "header top-left slot supported=" + supported
                        + ", headerId=" + headerId
                        + ", topRightId=" + topRightId
                        + ", albumId=" + albumId);
                return supported;
            } catch (Throwable error) {
                cachedSupported = Boolean.FALSE;
                return false;
            }
        }
    }

    void observeAttachedView(View view) {
        if (view == null) {
            return;
        }
        String simpleName = view.getClass().getSimpleName();
        if (simpleName.contains("MediaBackGroundView")) {
            String cardName = readCardNameFromBackgroundView(view);
            if (!TextUtils.isEmpty(cardName)) {
                onBackgroundViewName(view, cardName);
            }
            return;
        }
        if (!(view instanceof RelativeLayout)) {
            return;
        }
        int id = view.getId();
        if (id == View.NO_ID) {
            return;
        }
        if (!matchesHeaderContainer((RelativeLayout) view)) {
            return;
        }
        RelativeLayout header = (RelativeLayout) view;
        ViewGroup cardRoot = findCardContainer(header);
        if (cardRoot == null) {
            return;
        }
        CardHeaderSlot slot = registerSlot(header, cardRoot);
        if (slot == null) {
            return;
        }
        if (host.isFeatureEnabled()) {
            runOnMain(() -> {
                ensurePreDrawListener(slot);
                syncSlot(slot);
            });
        }
    }

    void observeDetachedView(View view) {
        if (!(view instanceof ViewGroup)) {
            return;
        }
        CardHeaderSlot slot;
        synchronized (lock) {
            slot = slots.get(view);
        }
        if (slot == null) {
            return;
        }
        detachPreDrawListener(slot, (ViewGroup) view);
        cancelPressAnimator(slot);
        cancelIconAlphaAnimator(slot);
        slot.lastRevealScale = 1f;
        slot.pressScale = 1f;
    }

    void onBackgroundViewName(Object bgView, String name) {
        if (!(bgView instanceof View) || TextUtils.isEmpty(name)) {
            return;
        }
        View view = (View) bgView;
        ViewGroup cardRoot = findCardContainer(view);
        if (cardRoot == null) {
            return;
        }
        boolean statusBar = STATUS_BAR_CARD_NAME.equals(name);
        synchronized (lock) {
            cardIsStatusBar.put(cardRoot, statusBar);
        }
        if (!host.isFeatureEnabled() && !statusBar) {
            return;
        }
        runOnMain(() -> {
            CardHeaderSlot slot = findSlotForCard(cardRoot);
            if (slot == null) {
                slot = discoverHeaderInCard(cardRoot);
            }
            if (slot == null) {
                return;
            }
            if (statusBar) {
                removeSlotButton(slot);
            } else if (host.isFeatureEnabled()) {
                ensurePreDrawListener(slot);
                syncSlot(slot);
            }
        });
    }

    void discoverNearAnchor(View anchor) {
        if (anchor == null) {
            return;
        }
        Context context = anchor.getContext();
        if (!supportsHeaderTopLeftSlot(context)) {
            return;
        }
        View root = anchor;
        for (int i = 0; i < 32; i++) {
            ViewParent parent = root.getParent();
            if (!(parent instanceof View)) {
                break;
            }
            root = (View) parent;
        }
        long now = SystemClock.elapsedRealtime();
        synchronized (lock) {
            Long lastAt = lastRootScanAt.get(root);
            if (lastAt != null && now - lastAt < ROOT_SCAN_THROTTLE_MS) {
                return;
            }
            lastRootScanAt.put(root, now);
        }

        ArrayList<View> stack = new ArrayList<>();
        ArrayList<CardHeaderSlot> foundSlots = new ArrayList<>();
        stack.add(root);
        int visited = 0;
        while (!stack.isEmpty() && visited < MAX_ROOT_SCAN_NODES) {
            View current = stack.remove(stack.size() - 1);
            visited++;
            if (current instanceof RelativeLayout && current.getId() != View.NO_ID
                    && matchesHeaderContainer((RelativeLayout) current)) {
                ViewGroup cardRoot = findCardContainer(current);
                if (cardRoot != null) {
                    CardHeaderSlot slot = registerSlot((RelativeLayout) current, cardRoot);
                    if (slot != null) {
                        foundSlots.add(slot);
                    }
                }
            } else if (current.getClass().getSimpleName().contains("MediaBackGroundView")) {
                String cardName = readCardNameFromBackgroundView(current);
                if (!TextUtils.isEmpty(cardName)) {
                    ViewGroup cardRoot = findCardContainer(current);
                    if (cardRoot != null) {
                        synchronized (lock) {
                            cardIsStatusBar.put(cardRoot, STATUS_BAR_CARD_NAME.equals(cardName));
                        }
                    }
                }
            }
            if (current instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) current;
                for (int i = group.getChildCount() - 1; i >= 0; i--) {
                    View child = group.getChildAt(i);
                    if (child != null) {
                        stack.add(child);
                    }
                }
            }
        }
        if (foundSlots.isEmpty() || !host.isFeatureEnabled()) {
            return;
        }
        runOnMain(() -> {
            for (CardHeaderSlot slot : foundSlots) {
                ensurePreDrawListener(slot);
                syncSlot(slot);
            }
        });
    }

    void refreshAll() {
        runOnMain(() -> {
            if (!host.isFeatureEnabled()) {
                removeAllImmediate();
                return;
            }
            for (CardHeaderSlot slot : snapshotSlots()) {
                RelativeLayout header = slot.header.get();
                if (header == null) {
                    continue;
                }
                if (isCardStatusBar(slot.cardRoot.get())) {
                    removeSlotButton(slot);
                    continue;
                }
                if (header.isAttachedToWindow()) {
                    ensurePreDrawListener(slot);
                    syncSlot(slot);
                }
            }
        });
    }

    void removeAll() {
        runOnMain(this::removeAllImmediate);
    }

    private void removeAllImmediate() {
        for (CardHeaderSlot slot : snapshotSlots()) {
            removeSlotButton(slot);
        }
    }

    private ArrayList<CardHeaderSlot> snapshotSlots() {
        ArrayList<CardHeaderSlot> list = new ArrayList<>();
        synchronized (lock) {
            Iterator<Map.Entry<ViewGroup, CardHeaderSlot>> it = slots.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<ViewGroup, CardHeaderSlot> entry = it.next();
                if (entry.getKey() == null || entry.getValue() == null) {
                    it.remove();
                    continue;
                }
                list.add(entry.getValue());
            }
        }
        return list;
    }

    private CardHeaderSlot findSlotForCard(ViewGroup cardRoot) {
        synchronized (lock) {
            for (CardHeaderSlot slot : slots.values()) {
                if (slot != null && slot.cardRoot.get() == cardRoot) {
                    return slot;
                }
            }
        }
        return null;
    }

    private CardHeaderSlot discoverHeaderInCard(ViewGroup cardRoot) {
        if (cardRoot == null) {
            return null;
        }
        Resources res = cardRoot.getResources();
        refreshIdsFromResources(res);
        int headerId;
        synchronized (lock) {
            headerId = cachedHeaderContainerId;
        }
        if (headerId == 0) {
            return null;
        }
        View candidate = cardRoot.findViewById(headerId);
        if (candidate instanceof RelativeLayout) {
            return registerSlot((RelativeLayout) candidate, cardRoot);
        }
        return null;
    }

    private CardHeaderSlot registerSlot(RelativeLayout header, ViewGroup cardRoot) {
        refreshIdsFromResources(header.getResources());
        int topRightId;
        int albumId;
        synchronized (lock) {
            topRightId = cachedTopRightImmersiveIconId;
            albumId = cachedAlbumArtId;
        }
        if (topRightId == 0 || albumId == 0) {
            return null;
        }
        View topRight = header.findViewById(topRightId);
        View albumArt = header.findViewById(albumId);
        if (topRight == null) {
            return null;
        }
        synchronized (lock) {
            CardHeaderSlot existing = slots.get(header);
            if (existing != null
                    && existing.cardRoot.get() == cardRoot
                    && existing.topRightIcon.get() == topRight
                    && existing.albumArt.get() == albumArt) {
                return existing;
            }
            CardHeaderSlot created = new CardHeaderSlot(header, cardRoot, topRight, albumArt);
            if (existing != null) {
                detachPreDrawListener(existing, header);
                cancelPressAnimator(existing);
                if (existing.button != null) {
                    created.button = existing.button;
                }
            }
            slots.put(header, created);
            return created;
        }
    }

    private boolean matchesHeaderContainer(RelativeLayout layout) {
        refreshIdsFromResources(layout.getResources());
        int expectedId;
        synchronized (lock) {
            expectedId = cachedHeaderContainerId;
        }
        if (expectedId != 0) {
            return layout.getId() == expectedId;
        }
        if (!supportsHeaderTopLeftSlot(layout.getContext())) {
            return false;
        }
        synchronized (lock) {
            return cachedHeaderContainerId != 0 && layout.getId() == cachedHeaderContainerId;
        }
    }

    private void refreshIdsFromResources(Resources resources) {
        if (resources == null) {
            return;
        }
        int identityHash = System.identityHashCode(resources);
        synchronized (lock) {
            if (identityHash == cachedResourcesHash
                    && cachedHeaderContainerId != 0
                    && cachedTopRightImmersiveIconId != 0
                    && cachedAlbumArtId != 0) {
                return;
            }
            try {
                int headerId = resources.getIdentifier("header_container", "id", PLUGIN_PACKAGE);
                int topRightId = resources.getIdentifier(
                        "img_top_right_Immersive_icon", "id", PLUGIN_PACKAGE);
                int albumId = resources.getIdentifier("img_album_art", "id", PLUGIN_PACKAGE);
                if (headerId != 0 && topRightId != 0 && albumId != 0) {
                    cachedHeaderContainerId = headerId;
                    cachedTopRightImmersiveIconId = topRightId;
                    cachedAlbumArtId = albumId;
                    cachedResourcesHash = identityHash;
                    cachedSupported = Boolean.TRUE;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void ensurePreDrawListener(CardHeaderSlot slot) {
        RelativeLayout header = slot.header.get();
        if (header == null || !header.isAttachedToWindow() || slot.preDrawListener != null) {
            return;
        }
        if (isCardStatusBar(slot.cardRoot.get())) {
            return;
        }
        ViewTreeObserver observer = header.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            return;
        }
        ViewTreeObserver.OnPreDrawListener listener = () -> syncSlot(slot);
        slot.preDrawListener = listener;
        observer.addOnPreDrawListener(listener);
    }

    private void detachPreDrawListener(CardHeaderSlot slot, ViewGroup header) {
        ViewTreeObserver.OnPreDrawListener listener = slot.preDrawListener;
        slot.preDrawListener = null;
        if (listener == null || header == null) {
            return;
        }
        try {
            ViewTreeObserver observer = header.getViewTreeObserver();
            if (observer != null && observer.isAlive()) {
                observer.removeOnPreDrawListener(listener);
            }
        } catch (Throwable ignored) {
        }
    }

    private void removeSlotButton(CardHeaderSlot slot) {
        RelativeLayout header = slot.header.get();
        detachPreDrawListener(slot, header);
        cancelPressAnimator(slot);
        cancelIconAlphaAnimator(slot);
        slot.lastRevealScale = 1f;
        slot.pressScale = 1f;
        slot.lastPresentedEnabled = null;
        slot.lastDarkInkFraction = -1f;
        slot.lastIconPackage = "";
        ImageView button = slot.button;
        slot.button = null;
        if (button != null) {
            button.setOnClickListener(null);
            button.setOnTouchListener(null);
            ViewParent parent = button.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(button);
            }
        } else if (header != null) {
            View tagged = header.findViewWithTag(HEADER_BUTTON_TAG);
            if (tagged != null) {
                header.removeView(tagged);
            }
        }
    }

    /**
     * Synchronizes visibility, mirrored geometry, alpha/scale, icon presentation, and contrast
     * ink for one card header.
     *
     * @return {@code true} unless an initial attach/show change requires the current frame to
     *         re-measure first.
     */
    private boolean syncSlot(CardHeaderSlot slot) {
        RelativeLayout header = slot.header.get();
        ViewGroup cardRoot = slot.cardRoot.get();
        View topRight = slot.topRightIcon.get();
        if (header == null || cardRoot == null || topRight == null || !header.isAttachedToWindow()) {
            return true;
        }
        if (!host.isFeatureEnabled()) {
            removeSlotButton(slot);
            return true;
        }

        boolean statusBarCard = isCardStatusBar(cardRoot);
        if (statusBarCard) {
            removeSlotButton(slot);
            return true;
        }

        String packageName = host.currentPackageName();
        View albumArt = slot.albumArt.get();
        boolean albumArtBlocking = albumArt != null && albumArtBlocksTopLeft(
                albumArt.getVisibility() == View.VISIBLE,
                albumArt.getWidth(),
                albumArt.getHeight(),
                albumArt.getAlpha());

        boolean cardVisible = LockscreenMediaCardContrastSynchronizer.isCardVisible(cardRoot);
        if (!cardVisible && host.isCardHiddenByImmersiveControls(cardRoot) && slot.button != null) {
            cancelPressAnimator(slot);
            slot.pressScale = 1f;
            return true;
        }
        boolean shouldShow = shouldShowHeaderButton(
                true,
                host.userWantsButton(packageName),
                host.hasTranslations(),
                false,
                cardVisible,
                topRight.getVisibility() == View.VISIBLE,
                topRight.isClickable(),
                topRight.getAlpha(),
                albumArtBlocking);

        if (!shouldShow) {
            if (slot.button != null) {
                cancelPressAnimator(slot);
                cancelIconAlphaAnimator(slot);
                slot.lastRevealScale = 1f;
                slot.pressScale = 1f;
                if (Float.compare(slot.button.getAlpha(), 0f) != 0) {
                    slot.button.setAlpha(0f);
                }
                if (slot.button.getVisibility() != View.INVISIBLE) {
                    slot.button.setVisibility(View.INVISIBLE);
                }
                if (slot.button.isClickable()) {
                    slot.button.setClickable(false);
                }
            }
            return true;
        }

        boolean needLayoutRelayout = false;
        ImageView button = slot.button;
        if (button == null || button.getParent() != header) {
            View existingTagged = header.findViewWithTag(HEADER_BUTTON_TAG);
            if (existingTagged instanceof ImageView) {
                button = (ImageView) existingTagged;
                slot.button = button;
            } else {
                button = createHeaderButton(header.getContext(), slot);
                slot.button = button;
                header.addView(button, buildLayoutParams(header, topRight, button));
                needLayoutRelayout = true;
            }
        }

        if (updateLayoutParamsAndPadding(button, header, topRight)) {
            needLayoutRelayout = true;
        }

        float revealFactor = albumArt == null
                ? 1f
                : computeRevealFactor(
                        albumArt.getVisibility() == View.VISIBLE,
                        albumArt.getWidth(),
                        albumArt.getHeight(),
                        albumArt.getAlpha());
        float effectiveAlpha = topRight.getAlpha() * revealFactor * clamp01(host.currentCardRevealButtonAlpha());
        if (Float.compare(button.getAlpha(), effectiveAlpha) != 0) {
            button.setAlpha(effectiveAlpha);
        }
        float topRightScaleX = topRight.getScaleX();
        float topRightScaleY = topRight.getScaleY();
        float revealScale = 0.88f + (0.12f * revealFactor);
        slot.lastTopRightScaleX = topRightScaleX;
        slot.lastTopRightScaleY = topRightScaleY;
        slot.lastRevealScale = revealScale;
        float desiredScaleX = topRightScaleX * revealScale * slot.pressScale;
        float desiredScaleY = topRightScaleY * revealScale * slot.pressScale;
        if (Float.compare(button.getScaleX(), desiredScaleX) != 0) {
            button.setScaleX(desiredScaleX);
        }
        if (Float.compare(button.getScaleY(), desiredScaleY) != 0) {
            button.setScaleY(desiredScaleY);
        }

        if (button.getVisibility() != View.VISIBLE) {
            button.setVisibility(View.VISIBLE);
        }
        if (!button.isClickable()) {
            button.setClickable(true);
        }

        syncButtonPresentation(button, slot, packageName);
        if (needLayoutRelayout && (button.getWidth() == 0 || button.getHeight() == 0)) {
            button.requestLayout();
            return false;
        }
        return true;
    }

    private void syncButtonPresentation(ImageView button, CardHeaderSlot slot, String packageName) {
        if (button.getDrawable() == null || !TextUtils.equals(slot.lastIconPackage, packageName)) {
            Drawable drawable = host.createHeaderTranslationIconDrawable(packageName);
            if (drawable != null) {
                button.setImageDrawable(drawable);
                slot.lastIconPackage = packageName == null ? "" : packageName;
                slot.lastPresentedEnabled = null;
            }
        }

        boolean enabled = host.isTranslationEnabled(packageName);
        Boolean previousEnabled = slot.lastPresentedEnabled;
        if (previousEnabled == null || previousEnabled != enabled) {
            slot.lastPresentedEnabled = enabled;
            int targetImageAlpha = TranslationActionPresentationPolicy.imageAlpha(enabled);
            if (previousEnabled == null || !ValueAnimator.areAnimatorsEnabled()) {
                cancelIconAlphaAnimator(slot);
                button.setImageAlpha(targetImageAlpha);
            } else {
                animateIconAlpha(button, slot, targetImageAlpha);
            }
        }
        String description = host.actionDescription(packageName);
        if (!TextUtils.equals(button.getContentDescription(), description)) {
            button.setContentDescription(description);
        }

        float darkInk = host.currentCardDarkInkFraction();
        if (Math.abs(darkInk - slot.lastDarkInkFraction) > 0.002f) {
            slot.lastDarkInkFraction = darkInk;
            if (darkInk <= 0.005f) {
                button.clearColorFilter();
            } else {
                int tint = LyricColorCrossfadeController.lerpArgb(
                        LockscreenMediaCardContrastSynchronizer.ICON_LIGHT_INK_ARGB,
                        LockscreenMediaCardContrastSynchronizer.ICON_DARK_INK_ARGB,
                        darkInk);
                button.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            }
        }
    }

    private ImageView createHeaderButton(Context context, CardHeaderSlot slot) {
        ImageView button = new ImageView(context);
        button.setTag(HEADER_BUTTON_TAG);
        button.setId(View.generateViewId());
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setFocusable(true);
        button.setClickable(true);
        button.setBackground(null);
        attachPressFeedback(button, slot);
        button.setOnClickListener(view -> {
            String pkg = host.currentPackageName();
            debug("CLICK", "header translation button clicked, package=" + pkg);
            host.onHeaderButtonInteraction();
            host.onTranslationToggleClicked(pkg);
            syncSlot(slot);
        });
        return button;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attachPressFeedback(ImageView button, CardHeaderSlot slot) {
        button.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                animatePressScale(button, slot, PRESS_SCALE, PRESS_DOWN_DURATION_MS);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                animatePressScale(button, slot, 1f, PRESS_UP_DURATION_MS);
            }
            return false;
        });
    }

    private void animatePressScale(
            ImageView button, CardHeaderSlot slot, float target, long durationMs) {
        cancelPressAnimator(slot);
        if (Math.abs(slot.pressScale - target) <= 0.001f) {
            slot.pressScale = target;
            button.setScaleX(slot.lastTopRightScaleX * slot.lastRevealScale * target);
            button.setScaleY(slot.lastTopRightScaleY * slot.lastRevealScale * target);
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(slot.pressScale, target);
        animator.setDuration(durationMs);
        animator.setInterpolator(target < 1f ? PRESS_DOWN_INTERPOLATOR : PRESS_UP_INTERPOLATOR);
        animator.addUpdateListener(anim -> {
            Object val = anim.getAnimatedValue();
            if (val instanceof Float) {
                slot.pressScale = (Float) val;
                button.setScaleX(slot.lastTopRightScaleX * slot.lastRevealScale * slot.pressScale);
                button.setScaleY(slot.lastTopRightScaleY * slot.lastRevealScale * slot.pressScale);
            }
        });
        slot.pressAnimator = animator;
        animator.start();
    }

    private static void cancelPressAnimator(CardHeaderSlot slot) {
        ValueAnimator animator = slot.pressAnimator;
        slot.pressAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }

    private static void animateIconAlpha(ImageView button, CardHeaderSlot slot, int targetAlpha) {
        cancelIconAlphaAnimator(slot);
        int startAlpha = button.getImageAlpha();
        if (startAlpha == targetAlpha) {
            return;
        }
        ValueAnimator animator = ValueAnimator.ofInt(startAlpha, targetAlpha);
        animator.setDuration(ICON_ALPHA_DURATION_MS);
        animator.setInterpolator(ICON_ALPHA_INTERPOLATOR);
        animator.addUpdateListener(anim -> {
            if (slot.iconAlphaAnimator != anim) {
                return;
            }
            Object val = anim.getAnimatedValue();
            if (val instanceof Integer) {
                button.setImageAlpha((Integer) val);
            }
        });
        slot.iconAlphaAnimator = animator;
        animator.start();
    }

    private static void cancelIconAlphaAnimator(CardHeaderSlot slot) {
        ValueAnimator animator = slot.iconAlphaAnimator;
        slot.iconAlphaAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }

    private RelativeLayout.LayoutParams buildLayoutParams(
            RelativeLayout header, View topRight, ImageView button) {
        Placement placement = computePlacementFromTopRight(header, topRight);
        RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(
                placement.widthPx, placement.heightPx);
        params.addRule(RelativeLayout.ALIGN_PARENT_START, RelativeLayout.TRUE);
        params.addRule(RelativeLayout.ALIGN_PARENT_TOP, RelativeLayout.TRUE);
        params.setMarginStart(placement.marginStartPx);
        params.topMargin = placement.topMarginPx;
        button.setPadding(
                placement.paddingPx,
                placement.paddingPx,
                placement.paddingPx,
                placement.paddingPx);
        return params;
    }

    private boolean updateLayoutParamsAndPadding(
            ImageView button, RelativeLayout header, View topRight) {
        Placement placement = computePlacementFromTopRight(header, topRight);
        boolean changed = false;
        ViewGroup.LayoutParams raw = button.getLayoutParams();
        RelativeLayout.LayoutParams params = raw instanceof RelativeLayout.LayoutParams
                ? (RelativeLayout.LayoutParams) raw
                : new RelativeLayout.LayoutParams(placement.widthPx, placement.heightPx);
        if (params.width != placement.widthPx) {
            params.width = placement.widthPx;
            changed = true;
        }
        if (params.height != placement.heightPx) {
            params.height = placement.heightPx;
            changed = true;
        }
        int[] rules = params.getRules();
        if (rules[RelativeLayout.ALIGN_PARENT_START] != RelativeLayout.TRUE) {
            params.addRule(RelativeLayout.ALIGN_PARENT_START, RelativeLayout.TRUE);
            changed = true;
        }
        if (rules[RelativeLayout.ALIGN_PARENT_TOP] != RelativeLayout.TRUE) {
            params.addRule(RelativeLayout.ALIGN_PARENT_TOP, RelativeLayout.TRUE);
            changed = true;
        }
        if (params.getMarginStart() != placement.marginStartPx) {
            params.setMarginStart(placement.marginStartPx);
            changed = true;
        }
        if (params.topMargin != placement.topMarginPx) {
            params.topMargin = placement.topMarginPx;
            changed = true;
        }
        if (changed) {
            button.setLayoutParams(params);
        }
        if (button.getPaddingLeft() != placement.paddingPx
                || button.getPaddingTop() != placement.paddingPx
                || button.getPaddingRight() != placement.paddingPx
                || button.getPaddingBottom() != placement.paddingPx) {
            button.setPadding(
                    placement.paddingPx,
                    placement.paddingPx,
                    placement.paddingPx,
                    placement.paddingPx);
            changed = true;
        }
        return changed;
    }

    private static Placement computePlacementFromTopRight(RelativeLayout header, View topRight) {
        float density = header.getResources().getDisplayMetrics().density;
        ViewGroup.LayoutParams lp = topRight.getLayoutParams();
        int lpW = lp != null && lp.width > 0 ? lp.width : 0;
        int lpH = lp != null && lp.height > 0 ? lp.height : 0;
        int refW = topRight.getWidth() > 0 ? topRight.getWidth() : lpW;
        int refH = topRight.getHeight() > 0 ? topRight.getHeight() : lpH;
        int refMarginEnd = dp(FALLBACK_TOP_RIGHT_MARGIN_END_DP, density);
        int refTopMargin = dp(FALLBACK_TOP_RIGHT_MARGIN_TOP_DP, density);
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
            if (mlp.getMarginEnd() >= 0) {
                refMarginEnd = mlp.getMarginEnd();
            }
            refTopMargin = mlp.topMargin;
        }
        return computeMirroredPlacement(refW, refH, refMarginEnd, refTopMargin, density);
    }

    void onCardArtworkReturning(LockscreenCardArtworkTransition binding, Object transition, View cover)
            throws ReflectiveOperationException {
        if (!(cover.getParent() instanceof RelativeLayout header)) return;
        CardHeaderSlot slot;
        synchronized (lock) {
            slot = slots.get(header);
        }
        if (slot == null || slot.albumArt.get() != cover || slot.cardRoot.get() == null
                || isCardStatusBar(slot.cardRoot.get())) return;
        ImageView button = slot.button;
        binding.excludeFromLayout(transition, cover, button != null && button.getParent() == header
                && isHeaderTranslationButton(button) ? button : null);
    }

    void onCardTransitionEntering(LockscreenCardArtworkTransition binding, Object transition, View cover)
            throws ReflectiveOperationException {
        if (!(cover.getParent() instanceof RelativeLayout header)) return;
        CardHeaderSlot slot;
        synchronized (lock) {
            slot = slots.get(header);
        }
        if (slot == null) {
            ViewGroup cardRoot = findCardContainer(header);
            if (cardRoot != null) {
                slot = registerSlot(header, cardRoot);
            }
        }
        if (slot == null || slot.albumArt.get() != cover || slot.cardRoot.get() == null
                || isCardStatusBar(slot.cardRoot.get())) return;
        ImageView button = slot.button;
        if ((button == null || button.getParent() != header)
                && slot.topRightIcon.get() != null
                && host.isFeatureEnabled()) {
            View existingTagged = header.findViewWithTag(HEADER_BUTTON_TAG);
            if (existingTagged instanceof ImageView) {
                button = (ImageView) existingTagged;
                slot.button = button;
            } else {
                String pkg = host.currentPackageName();
                View topRight = slot.topRightIcon.get();
                if (topRight != null && host.userWantsButton(pkg) && host.hasTranslations()) {
                    button = createHeaderButton(header.getContext(), slot);
                    button.setVisibility(View.INVISIBLE);
                    button.setAlpha(0f);
                    button.setClickable(false);
                    slot.button = button;
                    header.addView(button, buildLayoutParams(header, topRight, button));
                    syncButtonPresentation(button, slot, pkg);
                    ensurePreDrawListener(slot);
                }
            }
        }
        if (button != null && button.getParent() == header && isHeaderTranslationButton(button)) {
            binding.excludeViewFromLayout(transition, button);
        }
    }

    private boolean isCardStatusBar(ViewGroup cardRoot) {
        if (cardRoot == null) {
            return false;
        }
        synchronized (lock) {
            return Boolean.TRUE.equals(cardIsStatusBar.get(cardRoot));
        }
    }

    private static ViewGroup findCardContainer(View view) {
        ViewParent parent = view.getParent();
        for (int i = 0; i < MAX_ANCESTOR_CARD_DEPTH && parent instanceof ViewGroup; i++) {
            ViewGroup group = (ViewGroup) parent;
            if (group.getClass().getSimpleName().contains("MediaPlayerCardPageRootView")) {
                return group;
            }
            parent = parent.getParent();
        }
        return null;
    }

    private String readCardNameFromBackgroundView(View bgView) {
        Object drawable = readFieldValue(bgView, bgDrawableFieldCache, "F", "MultiLightDrawable");
        if (drawable == null) {
            return null;
        }
        Object name = readFieldValue(drawable, bgNameFieldCache, "b", null);
        return name instanceof String ? (String) name : null;
    }

    private Object readFieldValue(
            Object owner,
            WeakHashMap<Class<?>, Field> cache,
            String preferredName,
            String expectedTypeHint) {
        Class<?> type = owner.getClass();
        Field field = cache.get(type);
        if (field == null && !cache.containsKey(type)) {
            field = findField(type, preferredName, expectedTypeHint);
            cache.put(type, field);
        }
        if (field == null) {
            return null;
        }
        try {
            return field.get(owner);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field findField(Class<?> type, String name, String expectedTypeHint) {
        Class<?> cursor = type;
        while (cursor != null && cursor != Object.class) {
            try {
                Field f = cursor.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
            if (expectedTypeHint != null) {
                for (Field candidate : cursor.getDeclaredFields()) {
                    if (candidate.getType().getName().contains(expectedTypeHint)) {
                        candidate.setAccessible(true);
                        return candidate;
                    }
                }
            }
            cursor = cursor.getSuperclass();
        }
        return null;
    }

    private void runOnMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            mainHandler.post(action);
        }
    }

    private static void debug(String event, String message) {
        StructuredBridgeLog.debug(
                BridgeDebugArea.PLAYER_SPECIAL,
                "HEADER_TRANSLATION_" + event,
                () -> message);
    }
}
