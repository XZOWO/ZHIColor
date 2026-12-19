package com.naivety.zhicolor.bridge;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.PorterDuff;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.PathInterpolator;
import android.widget.AdapterView;
import android.widget.ImageView;
import android.widget.TextView;
import com.naivety.zhicolor.bridge.render.LyricColorCrossfadeController;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Adapts ColorOS lockscreen media card ({@code MP_Notification} / {@code MediaPlayerCardPageRootView})
 * foreground text and monochrome control icons smoothly between native white and dark charcoal
 * ink when the Apple backdrop renders a bright/white surface behind the card.
 */
public final class LockscreenMediaCardContrastSynchronizer {
    static final String NOTIFICATION_CARD_NAME = "MP_Notification";
    static final long TRANSITION_DURATION_MS = LyricColorCrossfadeController.DEFAULT_DURATION_MS;

    static final int TITLE_DARK_INK_ARGB = 0xEB181B20;
    static final int SUBTITLE_DARK_INK_ARGB = 0xA8181B20;
    static final int TIME_DARK_INK_ARGB = 0x9E181B20;
    static final int ICON_DARK_INK_ARGB = 0xDF181B20;
    static final int ICON_LIGHT_INK_ARGB = 0xFFFFFFFF;

    private static final int ROLE_NONE = 0;
    private static final int ROLE_TITLE = 1;
    private static final int ROLE_SUBTITLE = 2;
    private static final int ROLE_TIME = 3;
    private static final int MAX_ID_NAME_CACHE = 256;
    private static final PathInterpolator FAST_OUT_SLOW_IN =
            new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private final WeakHashMap<ViewGroup, Boolean> cardContainers = new WeakHashMap<>();
    private final WeakHashMap<TextView, SavedTextColor> savedTextColors = new WeakHashMap<>();
    private final WeakHashMap<ImageView, Boolean> tintedIcons = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Field> drawableFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Field> nameFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Field> lottieImageFieldCache = new WeakHashMap<>();
    private final HashMap<Integer, String> entryNameCache = new HashMap<>();

    private Boolean cardLightBackdrop;
    private float darkInkFraction;
    private float targetDarkInkFraction;
    private ValueAnimator contrastAnimator;
    private final ThreadLocal<Boolean> applyingTitleFallback = ThreadLocal.withInitial(() -> Boolean.FALSE);

    public float currentDarkInkFraction() {
        return darkInkFraction;
    }

    public boolean isDarkInkTargetActive() {
        return targetDarkInkFraction > 0.5f;
    }

    boolean hasTrackedViews() {
        return !cardContainers.isEmpty() || !savedTextColors.isEmpty() || !tintedIcons.isEmpty();
    }

    boolean tracksView(Object view) {
        return view != null
                && (cardContainers.containsKey(view)
                || savedTextColors.containsKey(view)
                || tintedIcons.containsKey(view));
    }

    /**
     * Synchronizes card foreground ink against the active lockscreen Apple backdrop luminance.
     * Immediately restores native white on AOD or when animators are disabled.
     */
    public void sync(boolean activeAppleBackdrop, float cardLuminance, boolean aodActive) {
        boolean nextLight = LockscreenAppleContrastPolicy.resolveCardLightBackdrop(
                activeAppleBackdrop, aodActive, cardLuminance, cardLightBackdrop);
        if (!activeAppleBackdrop || aodActive) {
            cardLightBackdrop = null;
        } else {
            cardLightBackdrop = nextLight;
        }
        float nextTarget = nextLight ? 1f : 0f;
        boolean animatorsEnabled;
        try {
            animatorsEnabled = ValueAnimator.areAnimatorsEnabled();
        } catch (Throwable ignored) {
            animatorsEnabled = false;
        }
        boolean immediate = aodActive || !animatorsEnabled;

        if (Math.abs(nextTarget - targetDarkInkFraction) <= 0.001f) {
            if (immediate && Math.abs(darkInkFraction - nextTarget) > 0.001f) {
                cancelAnimator();
                darkInkFraction = nextTarget;
                reapplyAllCards();
            } else if (darkInkFraction > 0.005f && contrastAnimator == null) {
                reapplyAllCards();
            }
            return;
        }

        targetDarkInkFraction = nextTarget;
        if (immediate || Math.abs(darkInkFraction - nextTarget) <= 0.001f) {
            cancelAnimator();
            darkInkFraction = nextTarget;
            reapplyAllCards();
            return;
        }

        startTransition(darkInkFraction, nextTarget);
    }

    public void reapplyIfActive() {
        if (darkInkFraction > 0.005f) {
            reapplyAllCards();
        }
    }

    /**
     * Intercepts blank text updates on lockscreen media card title slots ({@code title_text_a} /
     * {@code title_text_b}) so the card displays the song title instead of staying blank before
     * the first lyric line arrives or on songs without lyrics. Once a non-blank lyric arrives,
     * this returns {@code null} immediately in O(1) so live lyrics display normally.
     */
    public String resolveCardTitleFallbackIfBlank(
            TextView textView,
            CharSequence incomingText,
            String providerSongName,
            String providerArtist,
            String lastStableTitle,
            String lastStableArtist) {
        if (textView == null
                || Boolean.TRUE.equals(applyingTitleFallback.get())
                || !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(incomingText)
                || Looper.myLooper() != Looper.getMainLooper()
                || cardContainers.isEmpty()) {
            return null;
        }
        String entryName = resolveEntryName(textView);
        if (!"title_text_a".equals(entryName) && !"title_text_b".equals(entryName)) {
            return null;
        }
        ViewGroup card = findRegisteredAncestorCard(textView);
        if (card == null) {
            return null;
        }
        String siblingTitleName = "title_text_a".equals(entryName) ? "title_text_b" : "title_text_a";
        TextView siblingTitle = findTextViewByEntryName(card, siblingTitleName, 0);
        if (siblingTitle != null
                && siblingTitle.getVisibility() == View.VISIBLE
                && !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(siblingTitle.getText())) {
            // Twin crossfade slot already displays visible text; don't overwrite the hidden slot.
            return null;
        }
        CharSequence cardArtist = findVisibleCardSubtitle(card);
        return LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                incomingText,
                cardArtist,
                providerSongName,
                providerArtist,
                lastStableTitle,
                lastStableArtist);
    }

    /**
     * When the subtitle slot ({@code content_text_a} / {@code content_text_b}) updates after the
     * title slots were already cleared to blank, backfills the visible title slot with the song title.
     */
    public void onCardSubtitleTextUpdated(
            TextView textView,
            String providerSongName,
            String providerArtist,
            String lastStableTitle,
            String lastStableArtist) {
        if (textView == null
                || Boolean.TRUE.equals(applyingTitleFallback.get())
                || Looper.myLooper() != Looper.getMainLooper()
                || cardContainers.isEmpty()) {
            return;
        }
        String entryName = resolveEntryName(textView);
        if (!"content_text_a".equals(entryName) && !"content_text_b".equals(entryName)) {
            return;
        }
        CharSequence artistText = textView.getText();
        if (LockscreenEmptyTitleFallbackPolicy.isBlankTitle(artistText)) {
            return;
        }
        ViewGroup card = findRegisteredAncestorCard(textView);
        if (card == null || !isCardVisible(card)) {
            return;
        }
        TextView titleA = findTextViewByEntryName(card, "title_text_a", 0);
        TextView titleB = findTextViewByEntryName(card, "title_text_b", 0);
        boolean aHasText = titleA != null
                && titleA.getVisibility() == View.VISIBLE
                && !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(titleA.getText());
        boolean bHasText = titleB != null
                && titleB.getVisibility() == View.VISIBLE
                && !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(titleB.getText());
        if (aHasText || bHasText) {
            return;
        }
        TextView targetTitle = (titleA != null && titleA.getVisibility() == View.VISIBLE)
                ? titleA
                : ((titleB != null && titleB.getVisibility() == View.VISIBLE) ? titleB : titleA);
        if (targetTitle == null) {
            return;
        }
        String fallback = LockscreenEmptyTitleFallbackPolicy.resolveFallbackTitle(
                "",
                artistText,
                providerSongName,
                providerArtist,
                lastStableTitle,
                lastStableArtist);
        if (fallback == null) {
            return;
        }
        applyingTitleFallback.set(Boolean.TRUE);
        try {
            targetTitle.setText(fallback);
        } catch (RuntimeException ignored) {
        } finally {
            applyingTitleFallback.set(Boolean.FALSE);
        }
    }

    private CharSequence findVisibleCardSubtitle(ViewGroup card) {
        TextView contentA = findTextViewByEntryName(card, "content_text_a", 0);
        if (contentA != null && contentA.getVisibility() == View.VISIBLE
                && !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(contentA.getText())) {
            return contentA.getText();
        }
        TextView contentB = findTextViewByEntryName(card, "content_text_b", 0);
        if (contentB != null && contentB.getVisibility() == View.VISIBLE
                && !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(contentB.getText())) {
            return contentB.getText();
        }
        if (contentA != null && !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(contentA.getText())) {
            return contentA.getText();
        }
        if (contentB != null && !LockscreenEmptyTitleFallbackPolicy.isBlankTitle(contentB.getText())) {
            return contentB.getText();
        }
        return "";
    }

    private TextView findTextViewByEntryName(View view, String targetEntryName, int depth) {
        if (view == null || depth > 8) {
            return null;
        }
        if (view instanceof TextView) {
            return targetEntryName.equals(resolveEntryName(view)) ? (TextView) view : null;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                TextView found = findTextViewByEntryName(group.getChildAt(i), targetEntryName, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Fast-path hook from {@code TextView.setText}: if dark ink is active and OEM reset the text
     * color on a tracked card label, re-applies the blended ink immediately on the same frame.
     */
    public void onTextViewTextUpdated(TextView textView) {
        if (textView == null
                || darkInkFraction <= 0.005f
                || Looper.myLooper() != Looper.getMainLooper()
                || savedTextColors.isEmpty()) {
            return;
        }
        SavedTextColor saved = savedTextColors.get(textView);
        if (saved == null) {
            return;
        }
        int desired = blendTextColor(saved.nativeDefaultColor, saved.role, darkInkFraction);
        if (textView.getCurrentTextColor() != desired) {
            textView.setTextColor(desired);
        }
    }

    public void observeAttachedView(View view) {
        if (view == null) {
            return;
        }
        String simpleName = view.getClass().getSimpleName();
        if (simpleName.contains("MediaBackGroundView")) {
            Object drawable = readDrawableField(view);
            String name = drawable != null ? readStringField(drawable, "b") : null;
            onBackgroundViewName(view, name);
            return;
        }
        if (darkInkFraction <= 0.005f) {
            return;
        }
        if (view instanceof ViewGroup && cardContainers.containsKey(view)) {
            if (isCardVisible(view)) {
                applyContrastToTree(view, darkInkFraction, 0);
            }
            return;
        }
        if (view instanceof TextView || view instanceof ImageView
                || simpleName.contains("OplusLottieAnimationView")) {
            ViewGroup owner = findRegisteredAncestorCard(view);
            if (owner != null && isCardVisible(owner)) {
                applyContrastToSingleOrBranch(view, darkInkFraction);
            }
        }
    }

    public void onBackgroundViewName(Object bgView, String name) {
        if (!(bgView instanceof View)) {
            return;
        }
        View view = (View) bgView;
        ViewGroup cardRoot = findCardContainer(view);
        if (cardRoot == null) {
            return;
        }
        if (NOTIFICATION_CARD_NAME.equals(name)) {
            cardContainers.put(cardRoot, Boolean.TRUE);
            if (darkInkFraction > 0.005f && isCardVisible(cardRoot)) {
                applyContrastToTree(cardRoot, darkInkFraction, 0);
            }
        } else if (name != null && cardContainers.remove(cardRoot) != null) {
            applyContrastToTree(cardRoot, 0f, 0);
        }
    }

    public void reset() {
        cancelAnimator();
        cardLightBackdrop = null;
        darkInkFraction = 0f;
        targetDarkInkFraction = 0f;
        restoreAllSavedViews();
        cardContainers.clear();
        savedTextColors.clear();
        tintedIcons.clear();
        drawableFieldCache.clear();
        nameFieldCache.clear();
        lottieImageFieldCache.clear();
        entryNameCache.clear();
    }

    private void startTransition(float from, float to) {
        cancelAnimator();
        ValueAnimator animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(TRANSITION_DURATION_MS);
        animator.setInterpolator(FAST_OUT_SLOW_IN);
        animator.addUpdateListener(animation -> {
            Object val = animation.getAnimatedValue();
            if (val instanceof Float) {
                darkInkFraction = Math.max(0f, Math.min(1f, (Float) val));
                reapplyAllCards();
            }
        });
        animator.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (contrastAnimator == animator) {
                    contrastAnimator = null;
                    darkInkFraction = targetDarkInkFraction;
                    reapplyAllCards();
                }
            }

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                if (contrastAnimator == animator) {
                    contrastAnimator = null;
                }
            }
        });
        contrastAnimator = animator;
        animator.start();
    }

    private void cancelAnimator() {
        ValueAnimator existing = contrastAnimator;
        contrastAnimator = null;
        if (existing != null) {
            existing.cancel();
        }
    }

    private void reapplyAllCards() {
        if (darkInkFraction <= 0.005f) {
            restoreAllSavedViews();
            return;
        }
        Iterator<Map.Entry<ViewGroup, Boolean>> it = cardContainers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<ViewGroup, Boolean> entry = it.next();
            ViewGroup card = entry.getKey();
            if (card == null) {
                it.remove();
                continue;
            }
            if (isCardVisible(card)) {
                applyContrastToTree(card, darkInkFraction, 0);
            }
        }
    }

    private void restoreAllSavedViews() {
        if (!savedTextColors.isEmpty()) {
            Iterator<Map.Entry<TextView, SavedTextColor>> it = savedTextColors.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<TextView, SavedTextColor> entry = it.next();
                TextView tv = entry.getKey();
                SavedTextColor saved = entry.getValue();
                if (tv != null && saved != null && saved.nativeColors != null) {
                    try {
                        tv.setTextColor(saved.nativeColors);
                    } catch (RuntimeException ignored) {
                    }
                }
                it.remove();
            }
        }
        if (!tintedIcons.isEmpty()) {
            Iterator<Map.Entry<ImageView, Boolean>> it = tintedIcons.entrySet().iterator();
            while (it.hasNext()) {
                ImageView iv = it.next().getKey();
                if (iv != null) {
                    try {
                        iv.clearColorFilter();
                    } catch (RuntimeException ignored) {
                    }
                }
                it.remove();
            }
        }
    }

    private void applyContrastToTree(View view, float fraction, int depth) {
        if (view == null || depth > 8) {
            return;
        }
        String simpleName = view.getClass().getSimpleName();
        if (simpleName.contains("LyricsRecyclerView")) {
            return;
        }
        if (applyContrastToSingleOrBranch(view, fraction)) {
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                applyContrastToTree(group.getChildAt(i), fraction, depth + 1);
            }
        }
    }

    /**
     * @return {@code true} if {@code view} was handled as a leaf or self-contained icon container
     *         (no need to traverse deeper children).
     */
    private boolean applyContrastToSingleOrBranch(View view, float fraction) {
        if (LockscreenHeaderTranslationButtonController.isHeaderTranslationButton(view)) {
            applyIconContrast((ImageView) view, fraction);
            return true;
        }
        if (view instanceof TextView) {
            applyTextViewContrast((TextView) view, fraction);
            return true;
        }
        String entryName = resolveEntryName(view);
        if (isMonochromeControlIconName(entryName)) {
            ImageView iconView = resolveIconImageView(view);
            if (iconView != null) {
                applyIconContrast(iconView, fraction);
            }
            return true;
        }
        return false;
    }

    private void applyTextViewContrast(TextView tv, float fraction) {
        int role = resolveTextRole(tv);
        if (role == ROLE_NONE) {
            return;
        }
        if (fraction <= 0.005f) {
            SavedTextColor saved = savedTextColors.remove(tv);
            if (saved != null && saved.nativeColors != null) {
                try {
                    tv.setTextColor(saved.nativeColors);
                } catch (RuntimeException ignored) {
                }
            }
            return;
        }
        SavedTextColor saved = savedTextColors.get(tv);
        if (saved == null) {
            ColorStateList nativeColors = tv.getTextColors();
            if (nativeColors == null) {
                return;
            }
            int nativeDefault = nativeColors.getDefaultColor();
            if (LockscreenAppleContrastPolicy.relativeLuminance(nativeDefault) < 0.45f) {
                return;
            }
            saved = new SavedTextColor(nativeColors, nativeDefault, role);
            savedTextColors.put(tv, saved);
        }
        int blended = blendTextColor(saved.nativeDefaultColor, saved.role, fraction);
        if (tv.getCurrentTextColor() != blended) {
            try {
                tv.setTextColor(blended);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void applyIconContrast(ImageView iconView, float fraction) {
        if (fraction <= 0.005f) {
            if (tintedIcons.remove(iconView) != null) {
                try {
                    iconView.clearColorFilter();
                } catch (RuntimeException ignored) {
                }
            }
            return;
        }
        int tint = LyricColorCrossfadeController.lerpArgb(
                ICON_LIGHT_INK_ARGB, ICON_DARK_INK_ARGB, fraction);
        try {
            iconView.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            tintedIcons.put(iconView, Boolean.TRUE);
        } catch (RuntimeException ignored) {
        }
    }

    static int blendTextColor(int nativeArgb, int role, float fraction) {
        int targetArgb;
        switch (role) {
            case ROLE_TITLE:
                targetArgb = TITLE_DARK_INK_ARGB;
                break;
            case ROLE_TIME:
                targetArgb = TIME_DARK_INK_ARGB;
                break;
            case ROLE_SUBTITLE:
            default:
                targetArgb = SUBTITLE_DARK_INK_ARGB;
                break;
        }
        return LyricColorCrossfadeController.lerpArgb(nativeArgb, targetArgb, fraction);
    }

    private int resolveTextRole(TextView tv) {
        String entryName = resolveEntryName(tv);
        if ("title_text_a".equals(entryName) || "title_text_b".equals(entryName)) {
            return ROLE_TITLE;
        }
        if ("content_text_a".equals(entryName) || "content_text_b".equals(entryName)) {
            return ROLE_SUBTITLE;
        }
        if ("tv_time".equals(entryName) || "tv_duration".equals(entryName)) {
            return ROLE_TIME;
        }
        String simpleName = tv.getClass().getSimpleName();
        if (simpleName.contains("TimeTextView")) {
            return ROLE_TIME;
        }
        if (simpleName.contains("LiveAlertTextView")) {
            float density = tv.getResources() != null
                    ? tv.getResources().getDisplayMetrics().density
                    : 3f;
            float spApprox = density > 0f ? (tv.getTextSize() / density) : 14f;
            return spApprox >= 15.5f ? ROLE_TITLE : ROLE_SUBTITLE;
        }
        return ROLE_NONE;
    }

    static boolean isMonochromeControlIconName(String entryName) {
        if (entryName == null || entryName.isEmpty()) {
            return false;
        }
        return "btn_prev".equals(entryName)
                || "btn_play_pause".equals(entryName)
                || "btn_next".equals(entryName)
                || "btn_right".equals(entryName)
                || "img_top_right_icon".equals(entryName)
                || "img_top_right_Immersive_icon".equals(entryName);
    }

    private ImageView resolveIconImageView(View view) {
        if (view instanceof ImageView) {
            return (ImageView) view;
        }
        ImageView reflected = readLottieImageView(view);
        if (reflected != null) {
            return reflected;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count; i++) {
                View child = group.getChildAt(i);
                if (child instanceof ImageView) {
                    return (ImageView) child;
                }
            }
        }
        return null;
    }

    private ImageView readLottieImageView(View owner) {
        Class<?> type = owner.getClass();
        Field field = lottieImageFieldCache.get(type);
        if (field == null && !lottieImageFieldCache.containsKey(type)) {
            field = findField(type, "lottieView", "ImageView");
            lottieImageFieldCache.put(type, field);
        }
        if (field == null) {
            return null;
        }
        try {
            Object val = field.get(owner);
            return val instanceof ImageView ? (ImageView) val : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String resolveEntryName(View view) {
        int id = view.getId();
        if (id == View.NO_ID) {
            return "";
        }
        String cached = entryNameCache.get(id);
        if (cached != null) {
            return cached;
        }
        String resolved = "";
        Resources res = view.getResources();
        if (res != null) {
            try {
                resolved = res.getResourceEntryName(id);
                if (resolved == null) {
                    resolved = "";
                }
            } catch (RuntimeException ignored) {
                resolved = "";
            }
        }
        if (entryNameCache.size() < MAX_ID_NAME_CACHE) {
            entryNameCache.put(id, resolved);
        }
        return resolved;
    }

    private ViewGroup findRegisteredAncestorCard(View view) {
        ViewParent parent = view.getParent();
        for (int i = 0; i < 6 && parent instanceof ViewGroup; i++) {
            ViewGroup group = (ViewGroup) parent;
            if (cardContainers.containsKey(group)) {
                return group;
            }
            if (isCardBoundaryContainer(parent)) {
                break;
            }
            parent = parent.getParent();
        }
        return null;
    }

    private static ViewGroup findCardContainer(View bgView) {
        ViewGroup immediateParent = null;
        ViewParent parent = bgView.getParent();
        for (int i = 0; i < 6 && parent instanceof ViewGroup; i++) {
            if (isCardBoundaryContainer(parent)) {
                break;
            }
            ViewGroup group = (ViewGroup) parent;
            if (immediateParent == null) {
                immediateParent = group;
            }
            if (group.getClass().getSimpleName().contains("MediaPlayerCardPageRootView")) {
                return group;
            }
            parent = parent.getParent();
        }
        return immediateParent;
    }

    private static boolean isCardBoundaryContainer(ViewParent parent) {
        if (parent instanceof AdapterView) {
            return true;
        }
        String name = parent.getClass().getName();
        return name.contains("RecyclerView")
                || name.contains("ViewPager2")
                || name.contains("ViewPager")
                || name.contains("ScrollLayout");
    }

    static boolean isCardVisible(View target) {
        if (target == null || !target.isAttachedToWindow() || target.getVisibility() != View.VISIBLE) {
            return false;
        }
        View pagerPage = null;
        ViewParent parent = target.getParent();
        View child = target;
        int depth = 0;
        while (parent instanceof View && depth < 16) {
            View parentView = (View) parent;
            if (parentView.getVisibility() != View.VISIBLE) {
                return false;
            }
            String parentClass = parentView.getClass().getName();
            if (parentClass.contains("ViewPager2") && pagerPage != null) {
                int pagerWidth = parentView.getWidth();
                if (pagerWidth > 0 && pagerPage.getWidth() > 0) {
                    if (pagerPage.getRight() <= 0 || pagerPage.getLeft() >= pagerWidth) {
                        return false;
                    }
                }
            }
            if (parentView instanceof ViewGroup && parentClass.contains("RecyclerView")) {
                pagerPage = child;
            }
            child = parentView;
            parent = parentView.getParent();
            depth++;
        }
        return true;
    }

    private Object readDrawableField(Object bgView) {
        Class<?> type = bgView.getClass();
        Field field = drawableFieldCache.get(type);
        if (field == null && !drawableFieldCache.containsKey(type)) {
            field = findField(type, "F", "MultiLightDrawable");
            drawableFieldCache.put(type, field);
        }
        if (field == null) {
            return null;
        }
        try {
            return field.get(bgView);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String readStringField(Object owner, String preferredName) {
        Class<?> type = owner.getClass();
        Field field = nameFieldCache.get(type);
        if (field == null && !nameFieldCache.containsKey(type)) {
            field = findField(type, preferredName, null);
            nameFieldCache.put(type, field);
        }
        if (field == null) {
            return null;
        }
        try {
            Object val = field.get(owner);
            return val instanceof String ? (String) val : null;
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
                    if (candidate.getType().getName().contains(expectedTypeHint)
                            || ImageView.class.isAssignableFrom(candidate.getType())
                            && "ImageView".equals(expectedTypeHint)) {
                        candidate.setAccessible(true);
                        return candidate;
                    }
                }
            }
            cursor = cursor.getSuperclass();
        }
        return null;
    }

    private static final class SavedTextColor {
        final ColorStateList nativeColors;
        final int nativeDefaultColor;
        final int role;

        SavedTextColor(ColorStateList nativeColors, int nativeDefaultColor, int role) {
            this.nativeColors = nativeColors;
            this.nativeDefaultColor = nativeDefaultColor;
            this.role = role;
        }
    }
}
