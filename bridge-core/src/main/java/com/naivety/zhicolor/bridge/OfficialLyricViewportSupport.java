package com.naivety.zhicolor.bridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugArea;
import com.naivety.zhicolor.bridge.diagnostics.BridgeEvents;
import com.naivety.zhicolor.bridge.diagnostics.StructuredBridgeLog;
import com.naivety.zhicolor.bridge.render.AppleLyricCascadeTracker;
import com.naivety.zhicolor.bridge.render.AppleLyricMotionPolicy;
import com.naivety.zhicolor.bridge.render.DrawFrame;
import com.naivety.zhicolor.bridge.render.LyricTrackEntryTransition;
import com.naivety.zhicolor.bridge.render.WordLine;
import com.naivety.zhicolor.bridge.render.WordLyricModel;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

/**
 * Shared Xposed-free view lookup, scale pivot, blur effect, cascade physics,
 * and {@link DrawFrame} helpers used by both the lockscreen renderer and the
 * in-app music card lyric viewport.
 */
final class OfficialLyricViewportSupport {

    static final String LYRICS_RECYCLER_VIEW_CLASS =
            "com.oplus.systemui.plugins.shared.template.component.media.view.LyricsRecyclerView";
    private static final String LOG_TAG = "LockscreenLyrics";

    private static final Object VIEW_VISUAL_EFFECT_CACHE_LOCK = new Object();
    private static final RenderEffect[] LYRIC_BLUR_EFFECT_CACHE =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? new RenderEffect[251] : null;
    private static final WeakHashMap<Class<?>, WeakReference<Method[]>>
            VIEW_BLUR_METHOD_CACHE = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> VIEW_BLUR_DISABLED = new WeakHashMap<>();
    private static final WeakHashMap<View, Integer> VIEW_LYRIC_RENDER_EFFECT_MODE =
            new WeakHashMap<>();
    private static final WeakHashMap<View, Integer> VIEW_LYRIC_EFFECT_ADAPTER_POS =
            new WeakHashMap<>();
    private static final WeakHashMap<View, WeakReference<Object>> VIEW_LYRIC_EFFECT_LINE =
            new WeakHashMap<>();
    private static final WeakHashMap<View, Float> ACTIVE_VIEW_GROUP_RENDER_EFFECTS =
            new WeakHashMap<>();
    private static final WeakHashMap<ClassLoader, Integer> PLUGIN_VIEW_STATE_TAG_IDS =
            new WeakHashMap<>();
    private static final Object VIEW_STATE_BLUR_FIELD_MISSING = new Object();
    private static final WeakHashMap<Class<?>, Object> VIEW_STATE_BLUR_FIELDS =
            new WeakHashMap<>();
    private static volatile int activeViewGroupRenderEffectCount;

    private static final Object REFLECTION_MEMBER_CACHE_LOCK = new Object();
    private static final Object REFLECTION_MEMBER_MISSING = new Object();
    private static final WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>>
            NO_ARG_METHOD_CACHE = new WeakHashMap<>();
    private static final WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>>
            TWO_INT_METHOD_CACHE = new WeakHashMap<>();
    private static final WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>>
            FIELD_MEMBER_CACHE = new WeakHashMap<>();

    private static final Object RECYCLER_POSITION_METHOD_CACHE_LOCK = new Object();
    private static final WeakHashMap<Class<?>, WeakReference<Method>>
            RECYCLER_POSITION_METHOD_CACHE = new WeakHashMap<>();
    private static final WeakHashMap<Class<?>, Boolean> RECYCLER_POSITION_METHOD_MISSING =
            new WeakHashMap<>();

    private static final WeakHashMap<Class<?>, Boolean> LYRICS_RECYCLER_VIEW_CLASS_MATCH_CACHE =
            new WeakHashMap<>();
    private static final Object LYRICS_RECYCLER_MATCH_CACHE_LOCK = new Object();
    private static final WeakHashMap<TextView, LyricsRecyclerMatch> LYRICS_RECYCLER_MATCH_CACHE =
            new WeakHashMap<>();
    private static final LyricsRecyclerMatch NO_LYRICS_RECYCLER_MATCH =
            new LyricsRecyclerMatch(null, null);
    private static final ThreadLocal<Rect> VIEW_VISIBLE_RECT =
            ThreadLocal.withInitial(Rect::new);

    private static final Map<View, AppleLyricCascadeState> APPLE_CASCADE_STATES =
            new WeakHashMap<>();
    private static final CascadeDirtyPropertyTracker<View> CASCADE_DIRTY_TRACKER =
            new CascadeDirtyPropertyTracker<>();

    interface CascadePreDrawCallback {
        boolean onCascadePreDraw(View recycler);
    }

    private OfficialLyricViewportSupport() {
    }

    static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static float sp(Context context, float value) {
        return value * context.getResources().getDisplayMetrics().scaledDensity;
    }

    static void requestViewportOrViewAnimationFrame(View view) {
        if (view instanceof LyricsViewportContainer) {
            ((LyricsViewportContainer) view).requestViewportAnimationFrame();
            return;
        }
        if (view instanceof TextView) {
            View container = findContainingLyricsRecyclerView((TextView) view);
            if (container instanceof LyricsViewportContainer) {
                ((LyricsViewportContainer) container).requestViewportAnimationFrame();
                return;
            }
        }
        if (view != null) {
            view.postInvalidateOnAnimation();
        }
    }

    static boolean isLyricsRecyclerView(View view) {
        if (view == null) {
            return false;
        }
        if (view instanceof LyricsViewportContainer) {
            return true;
        }
        Class<?> viewClass = view.getClass();
        synchronized (LYRICS_RECYCLER_VIEW_CLASS_MATCH_CACHE) {
            Boolean cached = LYRICS_RECYCLER_VIEW_CLASS_MATCH_CACHE.get(viewClass);
            if (cached != null) {
                return cached;
            }
            boolean matches = hasLyricsRecyclerViewClassName(viewClass);
            LYRICS_RECYCLER_VIEW_CLASS_MATCH_CACHE.put(viewClass, matches);
            return matches;
        }
    }

    static boolean hasLyricsRecyclerViewClassName(Class<?> viewClass) {
        Class<?> current = viewClass;
        while (current != null) {
            if (LYRICS_RECYCLER_VIEW_CLASS.equals(current.getName())) {
                return true;
            }
            current = current.getSuperclass();
        }
        return false;
    }

    static View findContainingLyricsRecyclerView(TextView textView) {
        LyricsRecyclerMatch match = findLyricsRecyclerMatch(textView);
        return match == null ? null : match.recycler();
    }

    static View findLyricsRecyclerItemView(TextView textView) {
        LyricsRecyclerMatch match = findLyricsRecyclerMatch(textView);
        if (match != null) {
            return match.itemView();
        }
        return textView;
    }

    static LyricsRecyclerMatch findLyricsRecyclerMatch(TextView textView) {
        if (textView == null) {
            return null;
        }
        LyricsRecyclerMatch cached;
        synchronized (LYRICS_RECYCLER_MATCH_CACHE_LOCK) {
            cached = LYRICS_RECYCLER_MATCH_CACHE.get(textView);
        }
        if (cached == NO_LYRICS_RECYCLER_MATCH) {
            return null;
        }
        if (cached != null && cached.isUsable(textView)) {
            return cached;
        }
        if (cached != null) {
            synchronized (LYRICS_RECYCLER_MATCH_CACHE_LOCK) {
                if (LYRICS_RECYCLER_MATCH_CACHE.get(textView) == cached) {
                    LYRICS_RECYCLER_MATCH_CACHE.remove(textView);
                }
            }
        }
        View child = textView;
        Object parent = child.getParent();
        for (int depth = 0; depth < 12 && parent instanceof View; depth++) {
            View parentView = (View) parent;
            if (isLyricsRecyclerView(parentView)) {
                LyricsRecyclerMatch match = new LyricsRecyclerMatch(parentView, child);
                synchronized (LYRICS_RECYCLER_MATCH_CACHE_LOCK) {
                    LYRICS_RECYCLER_MATCH_CACHE.put(textView, match);
                }
                return match;
            }
            child = parentView;
            parent = child.getParent();
        }
        if (textView.isAttachedToWindow()) {
            synchronized (LYRICS_RECYCLER_MATCH_CACHE_LOCK) {
                LYRICS_RECYCLER_MATCH_CACHE.put(textView, NO_LYRICS_RECYCLER_MATCH);
            }
        }
        return null;
    }

    static void forgetNegativeLyricsRecyclerMatch(TextView textView) {
        if (textView == null) {
            return;
        }
        synchronized (LYRICS_RECYCLER_MATCH_CACHE_LOCK) {
            if (LYRICS_RECYCLER_MATCH_CACHE.get(textView) == NO_LYRICS_RECYCLER_MATCH) {
                LYRICS_RECYCLER_MATCH_CACHE.remove(textView);
            }
        }
    }

    static void forgetLyricsRecyclerMatch(TextView textView) {
        if (textView == null) {
            return;
        }
        synchronized (LYRICS_RECYCLER_MATCH_CACHE_LOCK) {
            LYRICS_RECYCLER_MATCH_CACHE.remove(textView);
        }
    }

    static boolean hasUsableLyricsRecyclerMatch(TextView textView) {
        if (textView == null) {
            return false;
        }
        LyricsRecyclerMatch match;
        synchronized (LYRICS_RECYCLER_MATCH_CACHE_LOCK) {
            match = LYRICS_RECYCLER_MATCH_CACHE.get(textView);
        }
        return match != null && match != NO_LYRICS_RECYCLER_MATCH && match.isUsable(textView);
    }

    static TextView findFirstTextView(View view) {
        if (view instanceof TextView) {
            return (TextView) view;
        }
        return view == null ? null : findFirstTextView(view, new int[]{0});
    }

    static TextView findFirstTextView(View view, int[] visited) {
        if (view == null || visited[0]++ > 24) {
            return null;
        }
        if (view instanceof TextView) {
            return (TextView) view;
        }
        if (!(view instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            TextView match = findFirstTextView(group.getChildAt(i), visited);
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    static boolean isEffectivelyVisible(View view) {
        if (view == null
                || !view.isAttachedToWindow()
                || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0.01f
                || view.getWidth() <= 0
                || view.getHeight() <= 0) {
            return false;
        }

        Object parent = view.getParent();
        for (int depth = 0; depth < 16 && parent instanceof View; depth++) {
            View parentView = (View) parent;
            if (parentView.getVisibility() != View.VISIBLE
                    || parentView.getAlpha() <= 0.01f
                    || parentView.getWidth() <= 0
                    || parentView.getHeight() <= 0) {
                return false;
            }
            parent = parentView.getParent();
        }
        Rect visibleRect = VIEW_VISIBLE_RECT.get();
        visibleRect.setEmpty();
        return view.getGlobalVisibleRect(visibleRect) && !visibleRect.isEmpty();
    }

    static int readRecyclerChildPosition(View recyclerView, View child) {
        if (recyclerView == null || child == null) {
            return -1;
        }
        if (recyclerView instanceof LyricsViewportContainer) {
            return ((LyricsViewportContainer) recyclerView).getChildAdapterPosition(child);
        }
        Method method = resolveRecyclerChildPositionMethod(recyclerView.getClass());
        if (method == null) {
            return -1;
        }
        try {
            Object result = method.invoke(recyclerView, child);
            return result instanceof Number ? ((Number) result).intValue() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    static int readRecyclerScrollState(View recycler) {
        if (recycler instanceof LyricsViewportContainer) {
            return ((LyricsViewportContainer) recycler).getScrollState();
        }
        Object state = invokeNoArgByName(recycler, "getScrollState");
        return state instanceof Number ? ((Number) state).intValue() : 0;
    }

    private static Method resolveRecyclerChildPositionMethod(Class<?> recyclerClass) {
        synchronized (RECYCLER_POSITION_METHOD_CACHE_LOCK) {
            WeakReference<Method> reference = RECYCLER_POSITION_METHOD_CACHE.get(recyclerClass);
            Method cached = reference == null ? null : reference.get();
            if (cached != null) {
                return cached;
            }
            if (RECYCLER_POSITION_METHOD_MISSING.containsKey(recyclerClass)) {
                return null;
            }
        }
        Method resolved = findRecyclerChildPositionMethod(recyclerClass);
        synchronized (RECYCLER_POSITION_METHOD_CACHE_LOCK) {
            if (resolved == null) {
                RECYCLER_POSITION_METHOD_MISSING.put(recyclerClass, Boolean.TRUE);
            } else {
                RECYCLER_POSITION_METHOD_CACHE.put(
                        recyclerClass,
                        new WeakReference<>(resolved));
            }
        }
        return resolved;
    }

    private static Method findRecyclerChildPositionMethod(Class<?> recyclerClass) {
        Method resolved = null;
        String[] methodNames = {
                "getChildBindingAdapterPosition",
                "getChildAdapterPosition",
                "getChildLayoutPosition"
        };
        for (String methodName : methodNames) {
            try {
                resolved = findMethod(recyclerClass, methodName, View.class);
                resolved.setAccessible(true);
                break;
            } catch (Throwable ignored) {
                // Some plugin RecyclerView builds expose only one of these helpers.
            }
        }
        return resolved;
    }

    static float lyricMainAnchorCenterInItem(View row) {
        TextView textView = findFirstTextView(row);
        OfficialLyricTextRenderer.MainRowGeometry geometry =
                OfficialLyricTextRenderer.mainGeometry(textView);
        if (geometry == null) {
            return row == null ? 0f : row.getHeight() * 0.5f;
        }
        float center = geometry.focusCenter();
        View current = textView;
        while (current != row && current.getParent() instanceof View) {
            View parent = (View) current.getParent();
            center += current.getTop() - parent.getScrollY();
            current = parent;
        }
        return center;
    }

    static void applyOfficialLyricScalePivot(TextView textView, int alignment) {
        if (textView == null) {
            return;
        }
        int resolvedWidth = LyricUiLayoutPolicy.resolvedViewDimension(
                textView.getWidth(),
                textView.getMeasuredWidth());
        int resolvedHeight = LyricUiLayoutPolicy.resolvedViewDimension(
                textView.getHeight(),
                textView.getMeasuredHeight());
        if (resolvedWidth <= 0) {
            // The vendor method already selected its safest available pivot. Do not replace it
            // with paddingLeft merely because this hook ran before the first layout.
            return;
        }
        float contentWidth = Math.max(
                0f,
                resolvedWidth - textView.getPaddingLeft() - textView.getPaddingRight());
        float pivotX = LyricUiLayoutPolicy.horizontalScalePivot(
                alignment,
                textView.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL,
                textView.getPaddingLeft(),
                contentWidth);
        textView.setPivotX(pivotX);
        OfficialLyricTextRenderer.MainRowGeometry mainGeometry =
                OfficialLyricTextRenderer.mainGeometry(textView);
        if (mainGeometry != null) {
            textView.setPivotY(mainGeometry.focusCenter());
            return;
        }
        if (alignment != LyricUiConfig.ALIGN_CENTER) {
            textView.setPivotY(0f);
            return;
        }
        if (resolvedHeight <= 0) {
            return;
        }
        float contentHeight = Math.max(
                0f,
                resolvedHeight - textView.getPaddingTop() - textView.getPaddingBottom());
        textView.setPivotY(textView.getPaddingTop() + contentHeight / 2f);
    }

    static void applyFocusedOfficialLyricViewEffects(
            TextView textView,
            float inactiveBlurRadius,
            boolean keepZeroBlurEffect,
            boolean effectAllowed) {
        applyFocusedOfficialLyricViewEffects(
                textView, inactiveBlurRadius, keepZeroBlurEffect, effectAllowed, false);
    }

    static void applyFocusedOfficialLyricViewEffects(
            TextView textView,
            float inactiveBlurRadius,
            boolean keepZeroBlurEffect,
            boolean effectAllowed,
            boolean animating) {
        if (textView == null) {
            return;
        }
        applyViewVisualEffects(
                textView, inactiveBlurRadius, keepZeroBlurEffect, effectAllowed, animating);
        View itemView = findLyricsRecyclerItemView(textView);
        if (itemView != null && itemView != textView) {
            applyViewVisualEffects(itemView, 0f, false, effectAllowed, animating);
        }
    }

    static void clearViewVisualEffects(View view, boolean effectAllowed) {
        applyViewVisualEffects(view, 0f, false, effectAllowed);
    }

    static void clearInAppRowVisualEffects(TextView view) {
        if (view == null) {
            return;
        }
        invalidateCachedViewVisualEffectMode(view);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            view.setRenderEffect(null);
        }
    }

    static void invalidateCachedViewVisualEffectMode(View view) {
        if (view == null) {
            return;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            VIEW_LYRIC_RENDER_EFFECT_MODE.remove(view);
            VIEW_BLUR_DISABLED.remove(view);
            VIEW_LYRIC_EFFECT_ADAPTER_POS.remove(view);
            VIEW_LYRIC_EFFECT_LINE.remove(view);
        }
    }

    static void bindViewVisualEffectIdentity(View view, int adapterPosition, Object line) {
        if (view == null) {
            return;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            if (adapterPosition >= 0) {
                VIEW_LYRIC_EFFECT_ADAPTER_POS.put(view, adapterPosition);
            } else {
                VIEW_LYRIC_EFFECT_ADAPTER_POS.remove(view);
            }
            if (line != null) {
                VIEW_LYRIC_EFFECT_LINE.put(view, new WeakReference<>(line));
            } else {
                VIEW_LYRIC_EFFECT_LINE.remove(view);
            }
        }
    }

    static boolean isViewVisualEffectBoundTo(View view, int adapterPosition, Object line) {
        if (view == null) {
            return false;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            Integer prevPos = VIEW_LYRIC_EFFECT_ADAPTER_POS.get(view);
            WeakReference<Object> prevLineRef = VIEW_LYRIC_EFFECT_LINE.get(view);
            Object prevLine = prevLineRef == null ? null : prevLineRef.get();
            if (line != null && prevLine != null) {
                return prevLine == line && (prevPos == null || prevPos == adapterPosition);
            }
            if (prevPos != null && adapterPosition >= 0) {
                return prevPos == adapterPosition && (line == null || prevLine == null);
            }
            return false;
        }
    }

    static boolean isViewVisualEffectBoundToCurrentPosition(TextView view) {
        if (view == null) {
            return false;
        }
        View recycler = findContainingLyricsRecyclerView(view);
        if (recycler == null) {
            return true;
        }
        View itemView = findLyricsRecyclerItemView(view);
        int pos = readRecyclerChildPosition(recycler, itemView != null ? itemView : view);
        if (pos < 0) {
            return true;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            Integer prevPos = VIEW_LYRIC_EFFECT_ADAPTER_POS.get(view);
            return prevPos != null && prevPos == pos;
        }
    }

    static void applyViewVisualEffects(
            View view,
            float inactiveBlurRadius,
            boolean keepZeroBlurEffect,
            boolean effectAllowed) {
        applyViewVisualEffects(
                view, inactiveBlurRadius, keepZeroBlurEffect, effectAllowed, false);
    }

    static void applyViewVisualEffects(
            View view,
            float inactiveBlurRadius,
            boolean keepZeroBlurEffect,
            boolean effectAllowed,
            boolean animating) {
        boolean inAppViewport = view instanceof TextView
                && findContainingLyricsRecyclerView((TextView) view) instanceof LyricsViewportContainer;
        if ((!effectAllowed && !inAppViewport) || view == null) {
            return;
        }
        int effectMode = OfficialLyricBlurPolicy.quantizeBlurEffectMode(
                inactiveBlurRadius, keepZeroBlurEffect, animating);
        float parentBlurRadius = !inAppViewport
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && view instanceof TextView
                ? parentRecyclerBlurRadius((TextView) view)
                : 0f;
        // Do not reset alpha/scale/layer type from onDraw. Those physical View properties belong
        // to SystemUI's RecyclerView/page transaction; overwriting them each frame caused the
        // official row animator and the custom renderer to pull the same item in opposite ways.
        boolean updateBlur;
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            Integer previousEffectMode = VIEW_LYRIC_RENDER_EFFECT_MODE.get(view);
            if (OfficialLyricBlurPolicy.shouldDeferChildBlurDuringParentBlur(
                    parentBlurRadius, previousEffectMode, effectMode)) {
                return;
            }
            updateBlur = previousEffectMode == null
                    || previousEffectMode != effectMode
                    || !VIEW_BLUR_DISABLED.containsKey(view);
            if (effectMode != 0) {
                VIEW_LYRIC_RENDER_EFFECT_MODE.put(view, effectMode);
            } else {
                VIEW_LYRIC_RENDER_EFFECT_MODE.remove(view);
            }
            if (updateBlur) {
                VIEW_BLUR_DISABLED.put(view, Boolean.TRUE);
            }
        }
        if (!updateBlur) {
            return;
        }
        applyBlurRenderEffectForMode(view, effectMode);
        if (effectMode == 0) {
            for (Method method : resolveViewBlurMethods(view.getClass())) {
                try {
                    method.invoke(view, false);
                } catch (Throwable ignored) {
                    // The standard visual properties above are sufficient when a vendor
                    // implementation rejects its optional blur setter.
                }
            }
        }
    }

    /**
     * Re-applies ZHIColor's cached blur {@code RenderEffect} after ColorOS's {@code h()} /
     * {@code applyHolderState} overwrites the child's {@code RenderEffect}, avoiding a frame with
     * stock blur on inactive rows.
     */
    static boolean reapplyCachedViewVisualEffect(View view, boolean effectAllowed) {
        if (view == null || !effectAllowed) {
            return false;
        }
        Integer effectModeObj;
        boolean blurDisabled;
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            effectModeObj = VIEW_LYRIC_RENDER_EFFECT_MODE.get(view);
            blurDisabled = VIEW_BLUR_DISABLED.containsKey(view);
        }
        if (effectModeObj == null && !blurDisabled) {
            return false;
        }
        applyBlurRenderEffectForMode(view, effectModeObj == null ? 0 : effectModeObj);
        return true;
    }

    static Field resolveViewStateBlurField(
            Class<?> tagClass, Object sampleTag, ClassLoader expectedLoader) {
        if (tagClass == null) {
            return null;
        }
        if (expectedLoader != null && tagClass.getClassLoader() != expectedLoader) {
            return null;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            Object cached = VIEW_STATE_BLUR_FIELDS.get(tagClass);
            if (cached == VIEW_STATE_BLUR_FIELD_MISSING) {
                return null;
            }
            if (cached instanceof WeakReference<?>) {
                Field field = (Field) ((WeakReference<?>) cached).get();
                if (field != null) {
                    return field;
                }
            }
        }
        Field resolved = null;
        try {
            if (sampleTag != null && sampleTag.toString().startsWith("ViewState(")) {
                Field fieldA = findNonStaticTypedField(tagClass, "a", float.class);
                Field fieldB = findNonStaticTypedField(tagClass, "b", float.class);
                Field fieldC = findNonStaticTypedField(tagClass, "c", float.class);
                Field fieldD = findNonStaticTypedField(tagClass, "d", float.class);
                Field fieldE = findNonStaticTypedField(tagClass, "e", float.class);
                Field fieldF = findNonStaticTypedField(tagClass, "f", int.class);
                if (fieldA != null
                        && fieldB != null
                        && fieldC != null
                        && fieldD != null
                        && fieldE != null
                        && fieldF != null) {
                    resolved = fieldC;
                } else {
                    resolved = findNonStaticTypedField(tagClass, "currentBlurRadius", float.class);
                }
                if (resolved != null) {
                    resolved.setAccessible(true);
                }
            }
        } catch (Throwable ignored) {
            resolved = null;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            VIEW_STATE_BLUR_FIELDS.put(
                    tagClass,
                    resolved != null ? new WeakReference<>(resolved) : VIEW_STATE_BLUR_FIELD_MISSING);
        }
        return resolved;
    }

    private static Field findNonStaticTypedField(
            Class<?> targetClass, String name, Class<?> expectedType) {
        try {
            Field field = targetClass.getDeclaredField(name);
            if (!Modifier.isStatic(field.getModifiers()) && field.getType() == expectedType) {
                return field;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    static float readParentRecyclerBlurRadius(ViewGroup group) {
        if (group == null) {
            return 0f;
        }
        ClassLoader loader = group.getClass().getClassLoader();
        int tagId = resolvePluginViewStateTagId(loader);
        if (tagId <= 0) {
            return 0f;
        }
        try {
            Object tag = group.getTag(tagId);
            if (tag == null) {
                return 0f;
            }
            Field blurField = resolveViewStateBlurField(tag.getClass(), tag, loader);
            if (blurField == null) {
                return 0f;
            }
            float value = blurField.getFloat(tag);
            return Float.isFinite(value) && value > 0f ? value : 0f;
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    private static int resolvePluginViewStateTagId(ClassLoader loader) {
        if (loader == null) {
            return -1;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            Integer cached = PLUGIN_VIEW_STATE_TAG_IDS.get(loader);
            if (cached != null) {
                return cached;
            }
        }
        int resolved = -1;
        try {
            Class<?> rIdClass = Class.forName("com.oplus.systemui.plugins.R$id", false, loader);
            Field tagField = rIdClass.getDeclaredField("tag_view_state");
            tagField.setAccessible(true);
            resolved = tagField.getInt(null);
        } catch (Throwable ignored) {
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            PLUGIN_VIEW_STATE_TAG_IDS.put(loader, resolved);
        }
        return resolved;
    }

    static boolean recordViewGroupRenderEffect(ViewGroup view, boolean active) {
        return recordViewGroupRenderEffect(view, active, active ? OfficialLyricBlurPolicy.PARENT_BLUR_DEFER_MIN_RADIUS_PX : 0f);
    }

    static boolean recordViewGroupRenderEffect(
            ViewGroup view, boolean active, float blurRadiusPx) {
        if (view == null) {
            return false;
        }
        if (!active && activeViewGroupRenderEffectCount <= 0) {
            return false;
        }
        float sanitizedRadius = active && Float.isFinite(blurRadiusPx) && blurRadiusPx > 0f
                ? blurRadiusPx
                : 0f;
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            Float prev = ACTIVE_VIEW_GROUP_RENDER_EFFECTS.get(view);
            boolean wasDeferring = prev != null
                    && OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(prev);
            if (sanitizedRadius > 0f) {
                ACTIVE_VIEW_GROUP_RENDER_EFFECTS.put(view, sanitizedRadius);
                activeViewGroupRenderEffectCount = ACTIVE_VIEW_GROUP_RENDER_EFFECTS.size();
            } else if (prev != null) {
                ACTIVE_VIEW_GROUP_RENDER_EFFECTS.remove(view);
                activeViewGroupRenderEffectCount = ACTIVE_VIEW_GROUP_RENDER_EFFECTS.size();
            }
            return wasDeferring;
        }
    }

    static boolean hasTrackedViewGroupRenderEffect(View view) {
        return trackedViewGroupBlurRadius(view) > 0f;
    }

    static float trackedViewGroupBlurRadius(View view) {
        if (activeViewGroupRenderEffectCount <= 0 || !(view instanceof ViewGroup)) {
            return 0f;
        }
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            Float radius = ACTIVE_VIEW_GROUP_RENDER_EFFECTS.get(view);
            return radius != null && Float.isFinite(radius) && radius > 0f ? radius : 0f;
        }
    }

    static boolean isParentRecyclerBlurDeferring(View recycler) {
        return recycler != null
                && !(recycler instanceof LyricsViewportContainer)
                && OfficialLyricBlurPolicy.isParentBlurRadiusDeferring(
                        trackedViewGroupBlurRadius(recycler));
    }

    static void clearTrackedViewGroupRenderEffects() {
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            ACTIVE_VIEW_GROUP_RENDER_EFFECTS.clear();
            activeViewGroupRenderEffectCount = 0;
        }
    }

    private static float parentRecyclerBlurRadius(TextView textView) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || textView == null) {
            return 0f;
        }
        View recycler = findContainingLyricsRecyclerView(textView);
        if (recycler == null || recycler instanceof LyricsViewportContainer) {
            return 0f;
        }
        return trackedViewGroupBlurRadius(recycler);
    }

    private static void applyBlurRenderEffectForMode(View view, int effectMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || view == null) {
            return;
        }
        RenderEffect effect = null;
        if (effectMode == 1) {
            effect = cachedBlurRenderEffect(0, 0f);
        } else if (effectMode > 1) {
            int cacheIndex = effectMode - 1000;
            float radius = cacheIndex / 10f;
            effect = (cacheIndex >= 1 && cacheIndex <= 250)
                    ? cachedBlurRenderEffect(cacheIndex, radius)
                    : RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
        }
        view.setRenderEffect(effect);
    }

    private static RenderEffect cachedBlurRenderEffect(int cacheIndex, float radius) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || LYRIC_BLUR_EFFECT_CACHE == null) {
            return null;
        }
        RenderEffect effect = LYRIC_BLUR_EFFECT_CACHE[cacheIndex];
        if (effect == null) {
            effect = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP);
            LYRIC_BLUR_EFFECT_CACHE[cacheIndex] = effect;
        }
        return effect;
    }

    private static Method[] resolveViewBlurMethods(Class<?> viewClass) {
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            WeakReference<Method[]> reference = VIEW_BLUR_METHOD_CACHE.get(viewClass);
            Method[] cached = reference == null ? null : reference.get();
            if (cached != null) {
                return cached;
            }
        }
        Method[] resolved = findViewBlurMethods(viewClass);
        synchronized (VIEW_VISUAL_EFFECT_CACHE_LOCK) {
            VIEW_BLUR_METHOD_CACHE.put(viewClass, new WeakReference<>(resolved));
        }
        return resolved;
    }

    private static Method[] findViewBlurMethods(Class<?> viewClass) {
        ArrayList<Method> resolved = new ArrayList<>(2);
        boolean foundViewBlur = false;
        boolean foundBlur = false;
        Class<?> current = viewClass;
        while (current != null && (!foundViewBlur || !foundBlur)) {
            for (Method method : current.getDeclaredMethods()) {
                String name = method.getName();
                if ((foundViewBlur || !"setViewBlur".equals(name))
                        && (foundBlur || !"setBlur".equals(name))) {
                    continue;
                }
                Class<?>[] parameterTypes = method.getParameterTypes();
                if (parameterTypes.length != 1
                        || (parameterTypes[0] != boolean.class
                        && parameterTypes[0] != Boolean.class)) {
                    continue;
                }
                try {
                    method.setAccessible(true);
                    resolved.add(method);
                    if ("setViewBlur".equals(name)) {
                        foundViewBlur = true;
                    } else {
                        foundBlur = true;
                    }
                } catch (Throwable ignored) {
                    // Keep looking in the superclass.
                }
            }
            current = current.getSuperclass();
        }
        return resolved.toArray(new Method[0]);
    }

    static int computeItemViewTargetHeight(
            TextView textView,
            View itemView,
            int safeHeight,
            boolean allowZero) {
        if (allowZero && safeHeight == 0) {
            return 0;
        }
        if (itemView == null || itemView == textView) {
            return safeHeight;
        }
        int runningHeight = safeHeight;
        Object parent = textView == null ? null : textView.getParent();
        for (int depth = 0; depth < 8 && parent instanceof View && parent != itemView; depth++) {
            View container = (View) parent;
            runningHeight += container.getPaddingTop() + container.getPaddingBottom();
            parent = container.getParent();
        }
        return runningHeight + itemView.getPaddingTop() + itemView.getPaddingBottom();
    }

    static boolean setOfficialLyricSlotHeight(TextView textView, int height) {
        return setOfficialLyricSlotHeight(textView, height, false);
    }

    static boolean setOfficialLyricSlotHeight(
            TextView textView,
            int height,
            boolean allowZero) {
        int safeHeight = allowZero ? Math.max(0, height) : Math.max(1, height);
        boolean changed = setViewHeight(textView, safeHeight);
        View itemView = findLyricsRecyclerItemView(textView);
        if (itemView != null && itemView != textView) {
            int runningHeight = safeHeight;
            Object parent = textView.getParent();
            for (int depth = 0; depth < 8 && parent instanceof View && parent != itemView; depth++) {
                View container = (View) parent;
                if (container.getMinimumHeight() != 0) {
                    container.setMinimumHeight(0);
                }
                runningHeight = (allowZero && safeHeight == 0)
                        ? 0
                        : runningHeight + container.getPaddingTop() + container.getPaddingBottom();
                ViewGroup.LayoutParams containerParams = container.getLayoutParams();
                if (containerParams != null && (containerParams.height >= 0 || (allowZero && safeHeight == 0))) {
                    changed |= setViewHeight(container, runningHeight);
                }
                parent = container.getParent();
            }
            if (itemView.getMinimumHeight() != 0) {
                itemView.setMinimumHeight(0);
            }
            int itemTargetHeight = (allowZero && safeHeight == 0)
                    ? 0
                    : runningHeight + itemView.getPaddingTop() + itemView.getPaddingBottom();
            changed |= setViewHeight(itemView, itemTargetHeight);
        }
        return changed;
    }

    static boolean setViewHeight(View view, int height) {
        if (view == null) {
            return false;
        }
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params == null) {
            return false;
        }
        if (params.height == height) {
            if (view.isLaidOut()
                    && height >= 0
                    && Math.abs(view.getHeight() - height) > 1
                    && !view.isLayoutRequested()) {
                view.requestLayout();
                return true;
            }
            return false;
        }
        int oldHeight = params.height;
        boolean diagnosticsEnabled =
                StructuredBridgeLog.isMasterEnabled() || Log.isLoggable(LOG_TAG, Log.DEBUG);
        String before = diagnosticsEnabled ? describeViewForLog(view) : "";
        params.height = height;
        view.setLayoutParams(params);
        if (diagnosticsEnabled) {
            StructuredBridgeLog.info(
                    BridgeDebugArea.AOD,
                    BridgeEvents.OFFICIAL_LAYOUT_HEIGHT_CHANGED,
                    "Official lyric layout height changed"
                            + ", oldLayoutHeight=" + oldHeight
                            + ", newLayoutHeight=" + height
                            + ", before=" + before
                            + ", after=" + describeViewForLog(view));
        }
        return true;
    }

    static boolean resolveWaitingDotsTargetActive(
            WordLine line,
            int lineIndex,
            int focusedIndex,
            long position,
            int targetHint,
            boolean animatedDots) {
        if (line == null || !line.isWaitingDots) {
            return false;
        }
        if (!LyricWaitingDotsPolicy.shouldExpandWaitingDotsLayout(line, position, animatedDots)) {
            return false;
        }
        if (focusedIndex > lineIndex) {
            return false;
        }
        return !(targetHint > lineIndex && position >= line.endTimeMillis - 250L);
    }

    static boolean startSystemUiAppleCascade(
            View recycler,
            int targetPos,
            float directionDeltaPx,
            int motionMode,
            boolean lowFrameRate,
            boolean scrubbingNow,
            long nowMillis,
            CascadePreDrawCallback preDrawCallback) {
        if (recycler == null || !(recycler instanceof ViewGroup)) {
            return false;
        }
        if (scrubbingNow || readRecyclerScrollState(recycler) == 1) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        if (!LyricMotionPolicy.appleMotion(motionMode)
                || !LyricMotionPolicy.animate(
                        motionMode,
                        lowFrameRate,
                        ValueAnimator.areAnimatorsEnabled())) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        ViewGroup group = (ViewGroup) recycler;
        int childCount = group.getChildCount();
        if (childCount <= 0) {
            return false;
        }
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(recycler);
            if (state != null && (state.entryArmed
                    || (state.entryActive
                            && !state.entryInAppMode
                            && nowMillis - state.entryStartMs < 350L))) {
                return false;
            }
            if (state == null) {
                state = new AppleLyricCascadeState();
                APPLE_CASCADE_STATES.put(recycler, state);
            }
        }
        prepareCascadeStartCarry(recycler, group, state, false);
        boolean started = state.tracker.start(
                targetPos,
                directionDeltaPx,
                nowMillis,
                AppleLyricMotionPolicy.SCROLL_MS,
                AppleLyricMotionPolicy.DEFAULT_DAMPING_RATIO,
                AppleLyricMotionPolicy.DEFAULT_RESPONSE_SECONDS,
                state.scratchPositions,
                state.scratchTops,
                state.scratchCarry,
                childCount);
        if (!started) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        state.lastAppliedFrameMs = Long.MIN_VALUE;
        state.lastAppliedChildCount = -1;
        state.attachPreDrawListener(recycler, preDrawCallback);
        return true;
    }

    static boolean hasActiveAppleCascade(View recycler) {
        if (!(recycler instanceof ViewGroup)) {
            return false;
        }
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(recycler);
        }
        return state != null && (state.tracker.isActive() || state.entryArmed || state.entryActive);
    }

    static boolean hasActiveOrArmedEntrySpring(View recycler) {
        if (!(recycler instanceof ViewGroup)) {
            return false;
        }
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(recycler);
        }
        return state != null && (state.entryArmed || state.entryActive);
    }

    static boolean isSystemUiEntrySpringActive(View recycler) {
        if (!(recycler instanceof ViewGroup)) {
            return false;
        }
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(recycler);
        }
        return state != null && state.entryActive && !state.entryInAppMode;
    }

    static void resetAppleLyricCascadePreserveEntry(View recycler) {
        if (hasActiveOrArmedEntrySpring(recycler)) {
            return;
        }
        resetAppleLyricCascade(recycler);
    }

    static boolean armSystemUiEntrySpring(
            View recycler,
            long nowMillis,
            CascadePreDrawCallback preDrawCallback) {
        return armSystemUiEntrySpring(
                recycler,
                nowMillis,
                -1,
                false,
                900L,
                null,
                null,
                preDrawCallback);
    }

    static boolean armSystemUiEntrySpring(
            View recycler,
            long nowMillis,
            int stationaryPos,
            boolean trackSwitchMode,
            long maxWaitMs,
            IntSupplier stationaryPosSupplier,
            Predicate<View> readyPredicate,
            CascadePreDrawCallback preDrawCallback) {
        if (!(recycler instanceof ViewGroup) || !ValueAnimator.areAnimatorsEnabled()) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(recycler);
            if (state == null) {
                state = new AppleLyricCascadeState();
                APPLE_CASCADE_STATES.put(recycler, state);
            }
        }
        state.tracker.reset();
        resetLyricsRecyclerChildTranslations(recycler);
        if (state.entryApplyRowAlpha || state.entryInAppMode) {
            resetLyricsRecyclerChildAlphas(recycler);
        }
        resetStateTouchedChildren(state, state.entryApplyRowAlpha || state.entryInAppMode);
        invalidatePendingEntryDrawAlphaChildren(state);
        state.clearEntryState();
        state.entryArmed = true;
        state.entryArmedAtMs = nowMillis;
        state.entryStationaryPos = stationaryPos;
        state.entryTrackSwitchMode = trackSwitchMode;
        state.entryMaxWaitMs = Math.max(200L, maxWaitMs);
        state.entryStationaryPosSupplier = stationaryPosSupplier;
        state.entryReadyPredicate = readyPredicate;
        state.lastAppliedFrameMs = Long.MIN_VALUE;
        state.lastAppliedChildCount = -1;
        state.attachPreDrawListener(recycler, preDrawCallback);
        recycler.invalidate();
        return true;
    }

    static float sampleEntryDrawAlpha(TextView textView, long nowMillis) {
        if (textView == null) {
            return 1f;
        }
        View recycler = findContainingLyricsRecyclerView(textView);
        if (recycler == null || recycler instanceof LyricsViewportContainer) {
            return 1f;
        }
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(recycler);
        }
        if (state == null || !state.entryActive || !state.entryApplyDrawAlpha) {
            return 1f;
        }
        View itemView = findLyricsRecyclerItemView(textView);
        if (itemView == null) {
            return 1f;
        }
        int pos = readRecyclerChildPosition(recycler, itemView);
        if (state.entryStationaryPos >= 0 && pos >= 0 && pos <= state.entryStationaryPos) {
            return 1f;
        }
        int rawStep = pos < 0 ? 0 : Math.max(0, pos - state.entryLeadPos);
        int step = Math.min(AppleLyricMotionPolicy.MAX_CASCADE_STEPS, rawStep);
        long delayMs = step * LyricTrackEntryTransition.LOCKSCREEN_STEP_DELAY_MS;
        long elapsed = Math.max(0L, nowMillis - state.entryStartMs);
        return LyricTrackEntryTransition.sampleEntryAlpha(elapsed, delayMs);
    }

    static void startInAppEntryRise(
            ViewGroup viewport,
            int leadPos,
            int stationaryPos,
            int motionMode,
            long nowMillis) {
        if (viewport == null
                || motionMode == LyricUiConfig.MOTION_OFF
                || !ValueAnimator.areAnimatorsEnabled()
                || viewport.getChildCount() <= 0
                || viewport.getHeight() <= 0) {
            resetAppleLyricCascade(viewport);
            return;
        }
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(viewport);
            if (state == null) {
                state = new AppleLyricCascadeState();
                APPLE_CASCADE_STATES.put(viewport, state);
            }
        }
        state.detachPreDrawListener(viewport);
        state.tracker.reset();
        resetLyricsRecyclerChildTranslations(viewport);
        if (state.entryApplyRowAlpha || state.entryInAppMode) {
            resetLyricsRecyclerChildAlphas(viewport);
        }
        resetStateTouchedChildren(state, state.entryApplyRowAlpha || state.entryInAppMode);
        state.clearEntryState();
        state.entryActive = true;
        state.entryStartMs = nowMillis;
        state.entryLeadPos = leadPos;
        state.entryStationaryPos = stationaryPos;
        state.entryOemContainerRising = false;
        state.entryApplyRowAlpha = true;
        state.entryInAppMode = true;
        state.lastAppliedFrameMs = Long.MIN_VALUE;
        state.lastAppliedChildCount = -1;
        updateEntryCascade(viewport, viewport, state, motionMode, nowMillis);
    }

    static void startInAppAppleCascade(
            ViewGroup viewport,
            int targetPos,
            float directionDeltaPx,
            int motionMode,
            boolean scrubbingNow) {
        if (viewport == null) {
            return;
        }
        if (scrubbingNow || readRecyclerScrollState(viewport) == 1) {
            resetAppleLyricCascade(viewport);
            return;
        }
        if (!LyricMotionPolicy.appleMotion(motionMode)
                || !LyricMotionPolicy.animate(
                        motionMode,
                        false,
                        ValueAnimator.areAnimatorsEnabled())) {
            resetAppleLyricCascade(viewport);
            return;
        }
        int childCount = viewport.getChildCount();
        if (childCount <= 0) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(viewport);
            if (state == null) {
                state = new AppleLyricCascadeState();
                APPLE_CASCADE_STATES.put(viewport, state);
            }
        }
        prepareCascadeStartCarry(viewport, viewport, state, true);
        boolean started = state.tracker.start(
                targetPos,
                directionDeltaPx,
                now,
                AppleLyricMotionPolicy.SCROLL_MS,
                AppleLyricMotionPolicy.DEFAULT_DAMPING_RATIO,
                AppleLyricMotionPolicy.DEFAULT_RESPONSE_SECONDS,
                state.scratchPositions,
                state.scratchTops,
                state.scratchCarry,
                childCount);
        if (!started) {
            resetAppleLyricCascade(viewport);
            return;
        }
        state.lastAppliedFrameMs = Long.MIN_VALUE;
        state.lastAppliedChildCount = -1;
    }

    static boolean stepInAppAppleCascade(
            ViewGroup viewport,
            int motionMode,
            boolean scrubbingNow,
            long nowMillis) {
        if (viewport == null) {
            return false;
        }
        if (scrubbingNow) {
            resetAppleLyricCascade(viewport);
            return false;
        }
        return updateAppleLyricCascade(viewport, viewport, motionMode, false, false, nowMillis);
    }

    static void resetInAppAppleCascade(View viewport) {
        resetAppleLyricCascade(viewport);
    }

    static boolean hasDirtyCascadeViews() {
        return CASCADE_DIRTY_TRACKER.hasAnyDirty();
    }

    /**
     * Immediately resets ZHIColor-applied cascade properties on a detached ViewHolder itemView so
     * it never enters RecyclerView mCachedViews or RecycledViewPool with stale offsets/alphas.
     * Untouched OEM views are ignored.
     */
    static void sanitizeDetachedCascadeChild(View itemView) {
        if (itemView == null || !CASCADE_DIRTY_TRACKER.hasAnyDirty()) {
            return;
        }
        CASCADE_DIRTY_TRACKER.clearIfDirty(
                itemView,
                OfficialLyricViewportSupport::resetChildTranslationIfNonZero,
                OfficialLyricViewportSupport::resetChildAlphaIfNonOne);
    }

    /**
     * Sanitizes a recycled/rebound itemView unless the recycler has an active transition
     * that owns this child right now (entry spring or an actively tracked cascade position).
     */
    static void sanitizeDirtyCascadeChild(View itemView, View recycler) {
        if (itemView == null || !CASCADE_DIRTY_TRACKER.hasAnyDirty()) {
            return;
        }
        AppleLyricCascadeState state = null;
        if (recycler != null) {
            synchronized (APPLE_CASCADE_STATES) {
                state = APPLE_CASCADE_STATES.get(recycler);
            }
        }
        if (state != null) {
            if (state.entryArmed || state.entryActive) {
                return;
            }
            if (state.tracker.isActive()) {
                int pos = readRecyclerChildPosition(recycler, itemView);
                if (state.tracker.isTrackingPosition(pos)) {
                    return;
                }
            }
        }
        CASCADE_DIRTY_TRACKER.clearIfDirty(
                itemView,
                OfficialLyricViewportSupport::resetChildTranslationIfNonZero,
                OfficialLyricViewportSupport::resetChildAlphaIfNonOne);
    }

    /**
     * Cleans any attached child views still holding dirty ZHIColor cascade offsets/alphas when
     * no cascade or entry transition is active on the recycler.
     */
    static void sanitizeDirtyAttachedChildren(View recycler) {
        if (!(recycler instanceof ViewGroup)
                || !CASCADE_DIRTY_TRACKER.hasAnyDirty()
                || hasActiveAppleCascade(recycler)) {
            return;
        }
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            sanitizeDetachedCascadeChild(group.getChildAt(i));
        }
    }

    private static void prepareCascadeStartCarry(
            View recycler,
            ViewGroup group,
            AppleLyricCascadeState state,
            boolean inAppViewport) {
        boolean continuingTracker = state.tracker.isActive();
        boolean continuingEntry = state.entryActive;
        boolean restoreAlpha = state.entryActive || state.entryApplyRowAlpha || state.entryInAppMode;
        if (restoreAlpha) {
            resetLyricsRecyclerChildAlphas(group);
            resetStateTouchedAlphas(state);
        }
        if (!continuingTracker && !continuingEntry) {
            resetStateTouchedTranslations(state);
        }
        state.clearEntryState();
        int childCount = group.getChildCount();
        state.ensureScratchCapacity(childCount);
        for (int i = 0; i < childCount; i++) {
            View child = group.getChildAt(i);
            int pos = (inAppViewport && recycler instanceof LyricsViewportContainer)
                    ? ((LyricsViewportContainer) recycler).getCascadeSeedChildPosition(child)
                    : readRecyclerChildPosition(recycler, child);
            state.scratchPositions[i] = pos;
            state.scratchTops[i] = child == null ? 0f : child.getTop();
            boolean allowCarry = child != null
                    && ((continuingTracker && state.tracker.isTrackingPosition(pos))
                            || (continuingEntry && state.isTouchedTranslation(child)));
            if (allowCarry) {
                state.scratchCarry[i] = child.getTranslationY();
            } else {
                state.scratchCarry[i] = 0f;
                if (child != null && CASCADE_DIRTY_TRACKER.isDirtyTranslation(child)) {
                    setCascadeChildTranslationY(child, 0f, state);
                }
            }
        }
    }

    private static void setCascadeChildTranslationY(
            View child, float ty, AppleLyricCascadeState state) {
        if (child == null) {
            return;
        }
        if (child.getTranslationY() != ty) {
            child.setTranslationY(ty);
        }
        CASCADE_DIRTY_TRACKER.recordTranslation(child, ty);
        if (state != null) {
            state.markTouchedTranslation(child, ty != 0f);
        }
    }

    private static void setCascadeChildAlpha(
            View child, float alpha, AppleLyricCascadeState state) {
        if (child == null) {
            return;
        }
        if (child.getAlpha() != alpha) {
            child.setAlpha(alpha);
        }
        CASCADE_DIRTY_TRACKER.recordAlpha(child, alpha);
        if (state != null) {
            state.markTouchedAlpha(child, alpha != 1f);
        }
    }

    private static void resetChildTranslationIfNonZero(View child) {
        if (child != null && child.getTranslationY() != 0f) {
            child.setTranslationY(0f);
        }
    }

    private static void resetChildAlphaIfNonOne(View child) {
        if (child != null && child.getAlpha() != 1f) {
            child.setAlpha(1f);
        }
    }

    private static void resetStateTouchedTranslations(AppleLyricCascadeState state) {
        if (state == null) {
            return;
        }
        for (View child : state.drainTouchedTranslations()) {
            CASCADE_DIRTY_TRACKER.unmarkTranslation(child);
            resetChildTranslationIfNonZero(child);
        }
    }

    private static void resetStateTouchedAlphas(AppleLyricCascadeState state) {
        if (state == null) {
            return;
        }
        for (View child : state.drainTouchedAlphas()) {
            CASCADE_DIRTY_TRACKER.unmarkAlpha(child);
            resetChildAlphaIfNonOne(child);
        }
    }

    private static void resetStateTouchedChildren(
            AppleLyricCascadeState state, boolean restoreAlpha) {
        if (state == null) {
            return;
        }
        resetStateTouchedTranslations(state);
        if (restoreAlpha) {
            resetStateTouchedAlphas(state);
        }
    }

    private static void invalidatePendingEntryDrawAlphaChildren(AppleLyricCascadeState state) {
        if (state == null) {
            return;
        }
        for (View child : state.drainPendingEntryDrawAlphaChildren()) {
            if (child != null && child.isAttachedToWindow()) {
                child.invalidate();
                TextView tv = findFirstTextView(child);
                if (tv != null && tv != child) {
                    tv.invalidate();
                }
            }
        }
    }

    static void clearAppleLyricCascadeStates() {
        ArrayList<Map.Entry<View, AppleLyricCascadeState>> entries;
        synchronized (APPLE_CASCADE_STATES) {
            entries = new ArrayList<>(APPLE_CASCADE_STATES.entrySet());
            APPLE_CASCADE_STATES.clear();
        }
        for (Map.Entry<View, AppleLyricCascadeState> entry : entries) {
            View recycler = entry.getKey();
            AppleLyricCascadeState state = entry.getValue();
            if (state != null) {
                boolean restoreAlpha = state.entryApplyRowAlpha || state.entryInAppMode;
                state.detachPreDrawListener(recycler);
                state.tracker.reset();
                invalidatePendingEntryDrawAlphaChildren(state);
                state.clearEntryState();
                resetStateTouchedChildren(state, restoreAlpha);
                if (recycler != null) {
                    resetLyricsRecyclerChildTranslations(recycler);
                    if (restoreAlpha) {
                        resetLyricsRecyclerChildAlphas(recycler);
                    }
                }
            } else if (recycler != null) {
                resetLyricsRecyclerChildTranslations(recycler);
            }
        }
    }

    static void resetLyricsRecyclerChildTranslations(View recycler) {
        if (!(recycler instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child != null) {
                CASCADE_DIRTY_TRACKER.unmarkTranslation(child);
                if (child.getTranslationY() != 0f) {
                    child.setTranslationY(0f);
                }
            }
        }
    }

    static void resetLyricsRecyclerChildAlphas(View recycler) {
        if (!(recycler instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) recycler;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child != null) {
                CASCADE_DIRTY_TRACKER.unmarkAlpha(child);
                if (child.getAlpha() != 1f) {
                    child.setAlpha(1f);
                }
            }
        }
    }

    static void resetAppleLyricCascade(View recycler) {
        if (recycler == null) {
            return;
        }
        AppleLyricCascadeState removed;
        synchronized (APPLE_CASCADE_STATES) {
            removed = APPLE_CASCADE_STATES.remove(recycler);
        }
        boolean restoreAlpha = removed != null && (removed.entryApplyRowAlpha || removed.entryInAppMode);
        if (removed != null) {
            removed.detachPreDrawListener(recycler);
            removed.tracker.reset();
            invalidatePendingEntryDrawAlphaChildren(removed);
            removed.clearEntryState();
            resetStateTouchedChildren(removed, restoreAlpha);
        }
        resetLyricsRecyclerChildTranslations(recycler);
        if (restoreAlpha) {
            resetLyricsRecyclerChildAlphas(recycler);
        }
    }

    static boolean updateAppleLyricCascade(
            View recycler,
            ViewGroup group,
            int motionMode,
            boolean lowFrameRate,
            boolean scrubbingNow,
            long nowMillis) {
        AppleLyricCascadeState state;
        synchronized (APPLE_CASCADE_STATES) {
            state = APPLE_CASCADE_STATES.get(recycler);
        }
        if (state == null) {
            sanitizeDirtyAttachedChildren(recycler);
            return false;
        }
        if (state.entryArmed || state.entryActive) {
            if (lowFrameRate
                    || motionMode == LyricUiConfig.MOTION_OFF
                    || !ValueAnimator.areAnimatorsEnabled()
                    || readRecyclerScrollState(recycler) == 1
                    || scrubbingNow) {
                resetAppleLyricCascade(recycler);
                return false;
            }
            return updateEntryCascade(recycler, group, state, motionMode, nowMillis);
        }
        if (!state.tracker.isActive()) {
            sanitizeDirtyAttachedChildren(recycler);
            return false;
        }
        if (lowFrameRate
                || !LyricMotionPolicy.appleMotion(motionMode)
                || !ValueAnimator.areAnimatorsEnabled()
                || readRecyclerScrollState(recycler) == 1
                || scrubbingNow) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        int childCount = group.getChildCount();
        if (childCount <= 0) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        state.ensureScratchCapacity(childCount);
        int topsChecksum = childCount;
        for (int i = 0; i < childCount; i++) {
            View child = group.getChildAt(i);
            int pos = readRecyclerChildPosition(recycler, child);
            int top = child == null ? 0 : child.getTop();
            state.scratchPositions[i] = pos;
            state.scratchTops[i] = top;
            topsChecksum = 31 * topsChecksum + pos;
            topsChecksum = 31 * topsChecksum + top;
        }
        if (state.lastAppliedFrameMs == nowMillis
                && state.lastAppliedChildCount == childCount
                && state.lastTopsChecksum == topsChecksum) {
            return state.tracker.isActive();
        }
        boolean stillActive = state.tracker.sample(
                nowMillis,
                state.scratchPositions,
                state.scratchTops,
                childCount,
                state.scratchOut);
        for (int i = 0; i < childCount; i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            setCascadeChildTranslationY(child, state.scratchOut[i], state);
        }
        state.lastAppliedFrameMs = nowMillis;
        state.lastAppliedChildCount = childCount;
        state.lastTopsChecksum = topsChecksum;
        if (!stillActive) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        return true;
    }

    private static boolean updateEntryCascade(
            View recycler,
            ViewGroup group,
            AppleLyricCascadeState state,
            int motionMode,
            long nowMillis) {
        if (group == null) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        if (state.entryArmed && !state.entryActive) {
            if (nowMillis - state.entryArmedAtMs > state.entryMaxWaitMs) {
                resetAppleLyricCascade(recycler);
                return false;
            }
            if (state.entryReadyPredicate != null && !state.entryReadyPredicate.test(recycler)) {
                return true;
            }
            int childCount = group.getChildCount();
            if (group.getWidth() <= 0 || group.getHeight() <= 0 || childCount <= 0) {
                return true;
            }
            int stationaryPos = state.entryStationaryPosSupplier != null
                    ? state.entryStationaryPosSupplier.getAsInt()
                    : state.entryStationaryPos;
            int smallestVisiblePos = Integer.MAX_VALUE;
            int smallestBoundPos = Integer.MAX_VALUE;
            int smallestVisibleAfterStationary = Integer.MAX_VALUE;
            int smallestBoundAfterStationary = Integer.MAX_VALUE;
            for (int i = 0; i < childCount; i++) {
                View child = group.getChildAt(i);
                int pos = (recycler instanceof LyricsViewportContainer)
                        ? ((LyricsViewportContainer) recycler).getCascadeSeedChildPosition(child)
                        : readRecyclerChildPosition(recycler, child);
                if (pos < 0) {
                    continue;
                }
                boolean visibleRow = child != null && child.getBottom() > 0;
                if (pos < smallestBoundPos) {
                    smallestBoundPos = pos;
                }
                if (visibleRow && pos < smallestVisiblePos) {
                    smallestVisiblePos = pos;
                }
                if (stationaryPos >= 0 && pos > stationaryPos) {
                    if (pos < smallestBoundAfterStationary) {
                        smallestBoundAfterStationary = pos;
                    }
                    if (visibleRow && pos < smallestVisibleAfterStationary) {
                        smallestVisibleAfterStationary = pos;
                    }
                }
            }
            if (smallestBoundPos == Integer.MAX_VALUE) {
                return true;
            }
            int leadPos = stationaryPos >= 0
                    ? OfficialImmersiveLyricEntryPolicy.resolveEntryLeadPosition(
                            smallestVisibleAfterStationary,
                            smallestBoundAfterStationary,
                            stationaryPos)
                    : OfficialImmersiveLyricEntryPolicy.resolveEntryLeadPosition(
                            smallestVisiblePos,
                            smallestBoundPos,
                            -1);
            boolean oemRising = !state.entryTrackSwitchMode
                    && recycler.getTranslationY() > dp(recycler.getContext(), 24f);
            boolean applyDrawAlpha = state.entryTrackSwitchMode;
            boolean applyAlpha = !applyDrawAlpha && !oemRising && recycler.getAlpha() >= 0.98f;
            state.entryArmed = false;
            state.entryActive = true;
            state.entryStartMs = nowMillis;
            state.entryLeadPos = leadPos;
            state.entryStationaryPos = stationaryPos;
            state.entryOemContainerRising = oemRising;
            state.entryApplyRowAlpha = applyAlpha;
            state.entryApplyDrawAlpha = applyDrawAlpha;
            state.entryInAppMode = false;
            state.entryReadyPredicate = null;
            state.entryStationaryPosSupplier = null;
        }

        if (!state.entryActive) {
            return false;
        }
        int childCount = group.getChildCount();
        if (childCount <= 0 || group.getHeight() <= 0) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        long durationMs = LyricTrackEntryTransition.MORPH_TO_INTRO_DOTS_MS;
        long elapsed = Math.max(0L, nowMillis - state.entryStartMs);
        float density = recycler.getResources().getDisplayMetrics().density;
        float damping = state.entryInAppMode
                ? (motionMode == LyricUiConfig.MOTION_REDUCED
                        ? 0.96f
                        : AppleLyricMotionPolicy.DEFAULT_DAMPING_RATIO)
                : (motionMode == LyricUiConfig.MOTION_REDUCED
                        ? 0.96f
                        : (state.entryOemContainerRising ? 0.72f : 0.76f));
        float response = state.entryInAppMode
                ? AppleLyricMotionPolicy.DEFAULT_RESPONSE_SECONDS
                : (state.entryOemContainerRising ? 0.68f : 0.72f);

        long maxDelay = 0L;
        boolean anyMoved = false;
        for (int i = 0; i < childCount; i++) {
            View child = group.getChildAt(i);
            if (child == null) {
                continue;
            }
            int pos = (recycler instanceof LyricsViewportContainer)
                    ? ((LyricsViewportContainer) recycler).getCascadeSeedChildPosition(child)
                    : readRecyclerChildPosition(recycler, child);
            if (state.entryStationaryPos >= 0 && pos >= 0 && pos <= state.entryStationaryPos) {
                setCascadeChildTranslationY(child, 0f, state);
                if (state.entryApplyRowAlpha) {
                    setCascadeChildAlpha(child, 1f, state);
                } else if (state.entryApplyDrawAlpha) {
                    Float prevAlpha = state.lastEntryDrawAlphas.get(child);
                    if (prevAlpha != null && prevAlpha < 0.999f) {
                        state.lastEntryDrawAlphas.put(child, 1f);
                        child.invalidate();
                        TextView tv = findFirstTextView(child);
                        if (tv != null && tv != child) {
                            tv.invalidate();
                        }
                    }
                }
                continue;
            }
            int rawStep = pos < 0 ? 0 : Math.max(0, pos - state.entryLeadPos);
            int step = Math.min(AppleLyricMotionPolicy.MAX_CASCADE_STEPS, rawStep);
            long delayMs = step * (state.entryInAppMode
                    ? LyricTrackEntryTransition.IN_APP_STEP_DELAY_MS
                    : LyricTrackEntryTransition.LOCKSCREEN_STEP_DELAY_MS);
            if (delayMs > maxDelay) {
                maxDelay = delayMs;
            }
            int carryPx = state.entryInAppMode
                    ? LyricTrackEntryTransition.computeInAppEntryCarryPx(
                            step, group.getHeight(), density)
                    : LyricTrackEntryTransition.computeLockscreenEntryCarryPx(
                            step, group.getHeight(), density, state.entryOemContainerRising);
            float ty = LyricTrackEntryTransition.sampleEntryTranslationY(
                    carryPx, elapsed, durationMs, delayMs, damping, response);
            if (elapsed >= durationMs && Math.abs(ty) < 0.05f) {
                ty = 0f;
            }
            setCascadeChildTranslationY(child, ty, state);
            if (state.entryApplyRowAlpha) {
                float alpha = LyricTrackEntryTransition.sampleEntryAlpha(elapsed, delayMs);
                setCascadeChildAlpha(child, alpha, state);
            } else if (state.entryApplyDrawAlpha) {
                float alpha = LyricTrackEntryTransition.sampleEntryAlpha(elapsed, delayMs);
                float normalizedAlpha = alpha >= 0.999f ? 1f : alpha;
                Float prevAlpha = state.lastEntryDrawAlphas.get(child);
                if (prevAlpha == null
                        || Math.abs(prevAlpha - normalizedAlpha) > 0.005f
                        || (normalizedAlpha >= 1f && prevAlpha < 1f)) {
                    state.lastEntryDrawAlphas.put(child, normalizedAlpha);
                    child.invalidate();
                    TextView tv = findFirstTextView(child);
                    if (tv != null && tv != child) {
                        tv.invalidate();
                    }
                }
                if (normalizedAlpha < 1f) {
                    anyMoved = true;
                }
            }
            if (ty != 0f) {
                anyMoved = true;
            }
        }

        if (!anyMoved && elapsed >= durationMs + maxDelay) {
            resetAppleLyricCascade(recycler);
            return false;
        }
        return true;
    }

    static WordLine firstLineBeforeDisplayStart(WordLyricModel model, long position) {
        if (model == null || position < 0L || model.lines.isEmpty()) {
            return null;
        }
        WordLine firstLine = model.firstDisplayLine();
        if (firstLine == null || firstLine.timeMillis <= position) {
            return null;
        }
        return firstLine;
    }

    static WordLine resolveFocusAnchorLine(
            WordLyricModel model, WordLine activeLine, long position) {
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, position);
        return resolveFocusAnchorLine(model, activeLine, position, activeDots);
    }

    private static WordLine resolveFocusAnchorLine(
            WordLyricModel model, WordLine activeLine, long position, WordLine activeDots) {
        if (activeDots != null) {
            return activeDots;
        }
        WordLine firstDisplayLine = firstLineBeforeDisplayStart(model, position);
        if (firstDisplayLine != null) {
            return firstDisplayLine;
        }
        if (activeLine != null || model == null) {
            return activeLine;
        }
        return model.lineAt(model.displayIndexAt(position));
    }

    static boolean isBeforeFirstLyricScaleStart(WordLyricModel model, long position) {
        return model != null && model.isBeforeFirstProgressStart(position);
    }

    static boolean isOfficialWordProgressActive(
            WordLyricModel model,
            WordLine activeLine,
            WordLine line,
            long position) {
        return isOfficialWordProgressActive(
                model,
                activeLine,
                line,
                position,
                model != null && model.hasVerifiedOverlapBefore(position),
                model != null && model.isBeforeFirstProgressStart(position));
    }

    private static boolean isOfficialWordProgressActive(
            WordLyricModel model,
            WordLine activeLine,
            WordLine line,
            long position,
            boolean hasVerifiedOverlapBefore,
            boolean beforeFirstProgressStart) {
        if (line != null && line.isWaitingDots) {
            return false;
        }
        boolean lineMatchesPlaybackActive = activeLine != null
                && line != null
                && activeLine.timeMillis == line.timeMillis
                && activeLine.normalizedText.equals(line.normalizedText);
        if (model != null && hasVerifiedOverlapBefore) {
            lineMatchesPlaybackActive = model.isSingingLine(line, position);
        }
        return LockscreenIntegrationPolicy.shouldTreatLineAsWordProgressActive(
                lineMatchesPlaybackActive,
                beforeFirstProgressStart);
    }

    static boolean isOfficialVisualFocusedLine(
            int lineIndex,
            int focusAnchorIndex,
            int scaleActiveIndex) {
        if (lineIndex < 0) {
            return false;
        }
        if (lineIndex == scaleActiveIndex) {
            return true;
        }
        return scaleActiveIndex < 0 && lineIndex == focusAnchorIndex;
    }

    static long resolveLyricGlowPosition(long position) {
        return position;
    }

    static WordLine resolveInAppActiveLine(WordLyricModel model, long position) {
        if (model == null) {
            return null;
        }
        return resolveInAppActiveLine(
                model, position, LyricWaitingDotsPolicy.activeWaitingDotsLine(model, position));
    }

    private static WordLine resolveInAppActiveLine(
            WordLyricModel model, long position, WordLine activeDots) {
        if (model == null) {
            return null;
        }
        if (activeDots != null) {
            return activeDots;
        }
        WordLine activeLine = position >= 0L
                ? model.lineAt(model.focusIndexAt(position))
                : null;
        if (activeLine == null) {
            activeLine = firstLineBeforeDisplayStart(model, position);
        } else {
            WordLine firstDisplayLine = firstLineBeforeDisplayStart(model, position);
            if (firstDisplayLine != null) {
                int activeLineIndex = model.indexOfLine(activeLine);
                int firstDisplayLineIndex = model.indexOfLine(firstDisplayLine);
                if (activeLineIndex < 0
                        || (firstDisplayLineIndex >= 0
                        && activeLineIndex < firstDisplayLineIndex)) {
                    activeLine = firstDisplayLine;
                }
            }
        }
        return activeLine;
    }

    static int resolveInAppFocusAnchorIndex(WordLyricModel model, long positionMs) {
        if (model == null) {
            return -1;
        }
        WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, positionMs);
        WordLine activeLine = resolveInAppActiveLine(model, positionMs, activeDots);
        WordLine focusAnchor = resolveFocusAnchorLine(model, activeLine, positionMs, activeDots);
        return model.indexOfLine(focusAnchor);
    }

    static DrawFrame createInAppDrawFrame(
            WordLyricModel model,
            WordLine line,
            int lineIndex,
            long positionMs,
            boolean rowScaleAnimationAllowed) {
        if (model == null || line == null || lineIndex < 0) {
            return null;
        }
        InAppFrameHeader header = THREAD_IN_APP_FRAME_HEADER.get();
        if (!header.populate(model, positionMs, rowScaleAnimationAllowed)) {
            return null;
        }
        return header.toDrawFrame(line, lineIndex);
    }

    private static final ThreadLocal<InAppFrameHeader> THREAD_IN_APP_FRAME_HEADER =
            ThreadLocal.withInitial(InAppFrameHeader::new);

    static final class InAppFrameHeader {
        WordLyricModel model;
        WordLine activeLine;
        int focusAnchorIndex = -1;
        int scaleActiveIndex = -1;
        long positionMs;
        long glowPositionMs;
        boolean beforeFirstProgressStart;
        boolean hasVerifiedOverlapBefore;
        boolean rowScaleAnimationAllowed;

        boolean populate(WordLyricModel model, long positionMs, boolean rowScaleAnimationAllowed) {
            if (model == null) {
                clear();
                return false;
            }
            WordLine activeDots = LyricWaitingDotsPolicy.activeWaitingDotsLine(model, positionMs);
            WordLine resolvedActive = resolveInAppActiveLine(model, positionMs, activeDots);
            WordLine focusAnchor = resolveFocusAnchorLine(model, resolvedActive, positionMs, activeDots);
            int focusIdx = model.indexOfLine(focusAnchor);
            boolean beforeStart = model.isBeforeFirstProgressStart(positionMs);
            int scaleIdx;
            if (activeDots != null) {
                scaleIdx = focusAnchor == activeDots ? focusIdx : model.indexOfLine(activeDots);
            } else if (beforeStart) {
                scaleIdx = -1;
            } else {
                int activeIdx = resolvedActive == focusAnchor
                        ? focusIdx
                        : model.indexOfLine(resolvedActive);
                scaleIdx = LockscreenIntegrationPolicy.chooseOfficialLyricVisualIndex(
                        activeIdx,
                        activeIdx,
                        model.displayIndexAt(positionMs));
            }
            this.model = model;
            this.activeLine = resolvedActive;
            this.focusAnchorIndex = focusIdx;
            this.scaleActiveIndex = scaleIdx;
            this.positionMs = positionMs;
            this.glowPositionMs = resolveLyricGlowPosition(positionMs);
            this.beforeFirstProgressStart = beforeStart;
            this.hasVerifiedOverlapBefore = model.hasVerifiedOverlapBefore(positionMs);
            this.rowScaleAnimationAllowed = rowScaleAnimationAllowed;
            return true;
        }

        void clear() {
            model = null;
            activeLine = null;
            focusAnchorIndex = -1;
            scaleActiveIndex = -1;
        }

        boolean matches(WordLyricModel targetModel, long targetPositionMs, boolean targetRowScaleAllowed) {
            return model == targetModel
                    && positionMs == targetPositionMs
                    && rowScaleAnimationAllowed == targetRowScaleAllowed;
        }

        DrawFrame toDrawFrame(WordLine line, int lineIndex) {
            if (model == null || line == null || lineIndex < 0) {
                return null;
            }
            boolean active = isOfficialWordProgressActive(
                    model,
                    activeLine,
                    line,
                    positionMs,
                    hasVerifiedOverlapBefore,
                    beforeFirstProgressStart);
            boolean focused = isOfficialVisualFocusedLine(
                    lineIndex, focusAnchorIndex, scaleActiveIndex);
            return new DrawFrame(
                    model,
                    line,
                    lineIndex,
                    focusAnchorIndex,
                    scaleActiveIndex,
                    positionMs,
                    glowPositionMs,
                    active,
                    focused,
                    rowScaleAnimationAllowed);
        }
    }

    private static ConcurrentHashMap<String, Object> resolveCachedMemberMap(
            WeakHashMap<Class<?>, ConcurrentHashMap<String, Object>> cache,
            Class<?> clazz) {
        synchronized (REFLECTION_MEMBER_CACHE_LOCK) {
            ConcurrentHashMap<String, Object> map = cache.get(clazz);
            if (map == null) {
                map = new ConcurrentHashMap<>();
                cache.put(clazz, map);
            }
            return map;
        }
    }

    static Method resolveCachedNoArgMethod(Class<?> clazz, String methodName) {
        if (clazz == null || methodName == null || methodName.isEmpty()) {
            return null;
        }
        ConcurrentHashMap<String, Object> map = resolveCachedMemberMap(NO_ARG_METHOD_CACHE, clazz);
        Object entry = map.get(methodName);
        if (entry == REFLECTION_MEMBER_MISSING) {
            return null;
        }
        if (entry instanceof WeakReference<?>) {
            Object target = ((WeakReference<?>) entry).get();
            if (target instanceof Method) {
                return (Method) target;
            }
        }
        Method resolved = null;
        for (Class<?> current = clazz; current != null && resolved == null; current = current.getSuperclass()) {
            for (Method candidate : current.getDeclaredMethods()) {
                if (methodName.equals(candidate.getName()) && candidate.getParameterCount() == 0) {
                    try {
                        candidate.setAccessible(true);
                    } catch (Throwable ignored) {
                        // Keep attempting invocation if accessibility relaxation is blocked.
                    }
                    resolved = candidate;
                    break;
                }
            }
        }
        map.put(methodName, resolved == null ? REFLECTION_MEMBER_MISSING : new WeakReference<>(resolved));
        return resolved;
    }

    static Method resolveCachedTwoIntMethod(Class<?> clazz, String methodName) {
        if (clazz == null || methodName == null || methodName.isEmpty()) {
            return null;
        }
        ConcurrentHashMap<String, Object> map = resolveCachedMemberMap(TWO_INT_METHOD_CACHE, clazz);
        Object entry = map.get(methodName);
        if (entry == REFLECTION_MEMBER_MISSING) {
            return null;
        }
        if (entry instanceof WeakReference<?>) {
            Object target = ((WeakReference<?>) entry).get();
            if (target instanceof Method) {
                return (Method) target;
            }
        }
        Method resolved = null;
        for (Class<?> current = clazz; current != null && resolved == null; current = current.getSuperclass()) {
            for (Method candidate : current.getDeclaredMethods()) {
                if (!methodName.equals(candidate.getName())) {
                    continue;
                }
                Class<?>[] parameterTypes = candidate.getParameterTypes();
                if (parameterTypes.length != 2
                        || !isIntParameter(parameterTypes[0])
                        || !isIntParameter(parameterTypes[1])) {
                    continue;
                }
                try {
                    candidate.setAccessible(true);
                } catch (Throwable ignored) {
                    // Keep attempting invocation if accessibility relaxation is blocked.
                }
                resolved = candidate;
                break;
            }
        }
        map.put(methodName, resolved == null ? REFLECTION_MEMBER_MISSING : new WeakReference<>(resolved));
        return resolved;
    }

    static Field resolveCachedField(Class<?> clazz, String fieldName) {
        if (clazz == null || fieldName == null || fieldName.isEmpty()) {
            return null;
        }
        ConcurrentHashMap<String, Object> map = resolveCachedMemberMap(FIELD_MEMBER_CACHE, clazz);
        Object entry = map.get(fieldName);
        if (entry == REFLECTION_MEMBER_MISSING) {
            return null;
        }
        if (entry instanceof WeakReference<?>) {
            Object target = ((WeakReference<?>) entry).get();
            if (target instanceof Field) {
                return (Field) target;
            }
        }
        Field resolved = null;
        for (Class<?> current = clazz; current != null && resolved == null; current = current.getSuperclass()) {
            for (Field candidate : current.getDeclaredFields()) {
                if (fieldName.equals(candidate.getName())) {
                    try {
                        candidate.setAccessible(true);
                    } catch (Throwable ignored) {
                        // Keep attempting access if accessibility relaxation is blocked.
                    }
                    resolved = candidate;
                    break;
                }
            }
        }
        map.put(fieldName, resolved == null ? REFLECTION_MEMBER_MISSING : new WeakReference<>(resolved));
        return resolved;
    }

    static void tryInvokeNoArgByName(Object target, String methodName) {
        if (target == null || methodName == null || methodName.isEmpty()) {
            return;
        }
        Method method = resolveCachedNoArgMethod(target.getClass(), methodName);
        if (method == null) {
            return;
        }
        try {
            method.invoke(target);
        } catch (Throwable ignored) {
            // Optional lifecycle hook absent on this OEM variant.
        }
    }

    static void tryInvokeOneArgByName(Object target, String methodName, Object arg) {
        if (target == null || TextUtils.isEmpty(methodName)) {
            return;
        }
        Class<?> current = target.getClass();
        while (current != null) {
            Method[] methods = current.getDeclaredMethods();
            for (Method method : methods) {
                if (!methodName.equals(method.getName()) || method.getParameterTypes().length != 1) {
                    continue;
                }
                try {
                    method.setAccessible(true);
                    method.invoke(target, arg);
                    return;
                } catch (Throwable ignored) {
                    // Try another overload or superclass implementation.
                }
            }
            current = current.getSuperclass();
        }
    }

    static Object invokeNoArgByName(Object target, String methodName) {
        if (target == null || methodName == null || methodName.isEmpty()) {
            return null;
        }
        Method method = resolveCachedNoArgMethod(target.getClass(), methodName);
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean invokeTwoIntByName(
            Object target,
            String methodName,
            int first,
            int second) {
        if (target == null || methodName == null || methodName.isEmpty()) {
            return false;
        }
        Method method = resolveCachedTwoIntMethod(target.getClass(), methodName);
        if (method == null) {
            return false;
        }
        try {
            method.invoke(target, first, second);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isIntParameter(Class<?> type) {
        return type == int.class || type == Integer.class;
    }

    static Method findMethod(
            Class<?> clazz, String methodName, Class<?>... parameterTypes) throws NoSuchMethodException {
        Class<?> current = clazz;
        while (current != null) {
            try {
                Method method = current.getDeclaredMethod(methodName, parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException(methodName);
    }

    static int readIntField(Object target, String fieldName, int defaultValue) {
        Object value = readFieldValue(target, fieldName);
        return value instanceof Number ? ((Number) value).intValue() : defaultValue;
    }

    static long readLongField(Object target, String fieldName, long defaultValue) {
        Object value = readFieldValue(target, fieldName);
        return value instanceof Number ? ((Number) value).longValue() : defaultValue;
    }

    static float readFloatField(Object target, String fieldName, float defaultValue) {
        Object value = readFieldValue(target, fieldName);
        return value instanceof Number ? ((Number) value).floatValue() : defaultValue;
    }

    static boolean readBooleanField(Object target, String fieldName, boolean defaultValue) {
        Object value = readFieldValue(target, fieldName);
        return value instanceof Boolean ? (Boolean) value : defaultValue;
    }

    static Object readFieldValue(Object target, String fieldName) {
        if (target == null || fieldName == null || fieldName.isEmpty()) {
            return null;
        }
        Field field = resolveCachedField(target.getClass(), fieldName);
        if (field == null) {
            return null;
        }
        try {
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String describeViewForLog(View view) {
        if (view == null) {
            return "null";
        }
        return view.getClass().getName()
                + "{attached=" + view.isAttachedToWindow()
                + ", visibility=" + view.getVisibility()
                + ", windowVisibility=" + view.getWindowVisibility()
                + ", alpha=" + view.getAlpha()
                + ", size=" + view.getWidth() + "x" + view.getHeight()
                + ", measured=" + view.getMeasuredWidth() + "x" + view.getMeasuredHeight()
                + ", pos=" + view.getX() + "," + view.getY()
                + ", top=" + view.getTop()
                + ", left=" + view.getLeft()
                + ", scroll=" + view.getScrollX() + "," + view.getScrollY()
                + ", translation=" + view.getTranslationX() + "," + view.getTranslationY()
                + ", layout=" + describeLayoutParamsForLog(view)
                + "}";
    }

    static String describeLayoutParamsForLog(View view) {
        if (view == null) {
            return "null";
        }
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params == null) {
            return "null";
        }
        String value = params.width + "x" + params.height;
        if (params instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
            value += ",margins="
                    + margins.leftMargin + ","
                    + margins.topMargin + ","
                    + margins.rightMargin + ","
                    + margins.bottomMargin;
        }
        return value;
    }

    static final class LyricsRecyclerMatch {
        final WeakReference<View> recycler;
        final WeakReference<View> itemView;

        LyricsRecyclerMatch(View recycler, View itemView) {
            this.recycler = new WeakReference<>(recycler);
            this.itemView = new WeakReference<>(itemView);
        }

        View recycler() {
            return recycler.get();
        }

        View itemView() {
            return itemView.get();
        }

        boolean isUsable(TextView owner) {
            View currentRecycler = recycler();
            View currentItemView = itemView();
            if (owner == null
                    || currentRecycler == null
                    || currentItemView == null
                    || !owner.isAttachedToWindow()
                    || !currentRecycler.isAttachedToWindow()
                    || !currentItemView.isAttachedToWindow()) {
                return false;
            }
            View child = owner;
            Object parent = child.getParent();
            for (int depth = 0; depth < 12 && parent instanceof View; depth++) {
                View parentView = (View) parent;
                if (parentView == currentRecycler) {
                    return child == currentItemView;
                }
                child = parentView;
                parent = child.getParent();
            }
            return false;
        }
    }

    static final class CascadeDirtyPropertyTracker<T> {
        private final Object lock = new Object();
        private final WeakHashMap<T, Boolean> dirtyTranslations = new WeakHashMap<>();
        private final WeakHashMap<T, Boolean> dirtyAlphas = new WeakHashMap<>();
        private volatile boolean anyDirty;

        boolean hasAnyDirty() {
            return anyDirty;
        }

        void recordTranslation(T target, float translationY) {
            if (target == null) {
                return;
            }
            synchronized (lock) {
                if (translationY != 0f) {
                    dirtyTranslations.put(target, Boolean.TRUE);
                } else {
                    dirtyTranslations.remove(target);
                }
                updateAnyDirtyLocked();
            }
        }

        void recordAlpha(T target, float alpha) {
            if (target == null) {
                return;
            }
            synchronized (lock) {
                if (alpha != 1f) {
                    dirtyAlphas.put(target, Boolean.TRUE);
                } else {
                    dirtyAlphas.remove(target);
                }
                updateAnyDirtyLocked();
            }
        }

        boolean isDirtyTranslation(T target) {
            if (target == null || !anyDirty) {
                return false;
            }
            synchronized (lock) {
                return dirtyTranslations.containsKey(target);
            }
        }

        void unmarkTranslation(T target) {
            if (target == null || !anyDirty) {
                return;
            }
            synchronized (lock) {
                dirtyTranslations.remove(target);
                updateAnyDirtyLocked();
            }
        }

        void unmarkAlpha(T target) {
            if (target == null || !anyDirty) {
                return;
            }
            synchronized (lock) {
                dirtyAlphas.remove(target);
                updateAnyDirtyLocked();
            }
        }

        boolean clearIfDirty(
                T target,
                Consumer<T> resetTranslation,
                Consumer<T> resetAlpha) {
            if (target == null || !anyDirty) {
                return false;
            }
            boolean wasDirtyTranslation;
            boolean wasDirtyAlpha;
            synchronized (lock) {
                wasDirtyTranslation = dirtyTranslations.remove(target) != null;
                wasDirtyAlpha = dirtyAlphas.remove(target) != null;
                updateAnyDirtyLocked();
            }
            if (wasDirtyTranslation && resetTranslation != null) {
                resetTranslation.accept(target);
            }
            if (wasDirtyAlpha && resetAlpha != null) {
                resetAlpha.accept(target);
            }
            return wasDirtyTranslation || wasDirtyAlpha;
        }

        private void updateAnyDirtyLocked() {
            anyDirty = !dirtyTranslations.isEmpty() || !dirtyAlphas.isEmpty();
        }
    }

    private static final class AppleLyricCascadeState {
        final AppleLyricCascadeTracker tracker = new AppleLyricCascadeTracker();
        final WeakHashMap<View, Boolean> touchedTranslationChildren = new WeakHashMap<>();
        final WeakHashMap<View, Boolean> touchedAlphaChildren = new WeakHashMap<>();
        ViewTreeObserver.OnPreDrawListener preDrawListener;
        WeakReference<ViewTreeObserver> preDrawObserver;
        int[] scratchPositions = new int[16];
        float[] scratchTops = new float[16];
        float[] scratchCarry = new float[16];
        float[] scratchOut = new float[16];
        long lastAppliedFrameMs = Long.MIN_VALUE;
        int lastAppliedChildCount = -1;
        int lastTopsChecksum;
        boolean entryArmed;
        long entryArmedAtMs;
        long entryMaxWaitMs = 900L;
        boolean entryActive;
        long entryStartMs;
        int entryLeadPos = -1;
        int entryStationaryPos = -1;
        boolean entryOemContainerRising;
        boolean entryApplyRowAlpha;
        boolean entryApplyDrawAlpha;
        boolean entryTrackSwitchMode;
        boolean entryInAppMode;
        IntSupplier entryStationaryPosSupplier;
        Predicate<View> entryReadyPredicate;
        final WeakHashMap<View, Float> lastEntryDrawAlphas = new WeakHashMap<>();

        synchronized void markTouchedTranslation(View child, boolean dirty) {
            if (child == null) {
                return;
            }
            if (dirty) {
                touchedTranslationChildren.put(child, Boolean.TRUE);
            } else {
                touchedTranslationChildren.remove(child);
            }
        }

        synchronized boolean isTouchedTranslation(View child) {
            return child != null && touchedTranslationChildren.containsKey(child);
        }

        synchronized void markTouchedAlpha(View child, boolean dirty) {
            if (child == null) {
                return;
            }
            if (dirty) {
                touchedAlphaChildren.put(child, Boolean.TRUE);
            } else {
                touchedAlphaChildren.remove(child);
            }
        }

        synchronized ArrayList<View> drainTouchedTranslations() {
            if (touchedTranslationChildren.isEmpty()) {
                return new ArrayList<>(0);
            }
            ArrayList<View> snapshot = new ArrayList<>(touchedTranslationChildren.keySet());
            touchedTranslationChildren.clear();
            return snapshot;
        }

        synchronized ArrayList<View> drainTouchedAlphas() {
            if (touchedAlphaChildren.isEmpty()) {
                return new ArrayList<>(0);
            }
            ArrayList<View> snapshot = new ArrayList<>(touchedAlphaChildren.keySet());
            touchedAlphaChildren.clear();
            return snapshot;
        }

        synchronized ArrayList<View> drainPendingEntryDrawAlphaChildren() {
            if (lastEntryDrawAlphas.isEmpty()) {
                return new ArrayList<>(0);
            }
            ArrayList<View> pending = new ArrayList<>(lastEntryDrawAlphas.size());
            for (Map.Entry<View, Float> entry : lastEntryDrawAlphas.entrySet()) {
                Float alpha = entry.getValue();
                if (entry.getKey() != null && alpha != null && alpha < 0.999f) {
                    pending.add(entry.getKey());
                }
            }
            lastEntryDrawAlphas.clear();
            return pending;
        }

        void clearEntryState() {
            entryArmed = false;
            entryArmedAtMs = 0L;
            entryMaxWaitMs = 900L;
            entryActive = false;
            entryStartMs = 0L;
            entryLeadPos = -1;
            entryStationaryPos = -1;
            entryOemContainerRising = false;
            entryApplyRowAlpha = false;
            entryApplyDrawAlpha = false;
            entryTrackSwitchMode = false;
            entryInAppMode = false;
            entryStationaryPosSupplier = null;
            entryReadyPredicate = null;
            lastEntryDrawAlphas.clear();
        }

        void ensureScratchCapacity(int count) {
            if (scratchPositions.length >= count) {
                return;
            }
            int next = Math.max(count, scratchPositions.length * 2);
            scratchPositions = new int[next];
            scratchTops = new float[next];
            scratchCarry = new float[next];
            scratchOut = new float[next];
        }

        void attachPreDrawListener(View recycler, CascadePreDrawCallback callback) {
            if (recycler == null || callback == null) {
                return;
            }
            ViewTreeObserver current = recycler.getViewTreeObserver();
            if (current == null || !current.isAlive()) {
                return;
            }
            ViewTreeObserver existing = preDrawObserver == null ? null : preDrawObserver.get();
            if (preDrawListener != null && existing == current && existing.isAlive()) {
                return;
            }
            detachPreDrawListener(recycler);
            ViewTreeObserver.OnPreDrawListener listener = () -> callback.onCascadePreDraw(recycler);
            preDrawListener = listener;
            preDrawObserver = new WeakReference<>(current);
            current.addOnPreDrawListener(listener);
        }

        void detachPreDrawListener(View recycler) {
            ViewTreeObserver.OnPreDrawListener listener = preDrawListener;
            preDrawListener = null;
            WeakReference<ViewTreeObserver> ref = preDrawObserver;
            preDrawObserver = null;
            if (listener == null) {
                return;
            }
            ViewTreeObserver observer = ref == null ? null : ref.get();
            if (observer != null && observer.isAlive()) {
                observer.removeOnPreDrawListener(listener);
                return;
            }
            if (recycler != null) {
                ViewTreeObserver current = recycler.getViewTreeObserver();
                if (current != null && current.isAlive()) {
                    current.removeOnPreDrawListener(listener);
                }
            }
        }
    }
}
