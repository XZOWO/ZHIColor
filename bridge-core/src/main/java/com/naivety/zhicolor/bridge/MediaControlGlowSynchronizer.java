package com.naivety.zhicolor.bridge;

import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.PathInterpolator;
import android.widget.AdapterView;

import com.naivety.zhicolor.bridge.render.LyricColorCrossfadeController;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Synchronizes the ColorOS lockscreen notification card glow ({@code MediaBackGroundView}
 * {@code MultiLightDrawable} types 1 and 2 via {@code MultiLightShaderParams.e}) and playback
 * seekbar conic glow ({@code DirectionAwareSeekBar.setConicLightColor}) with the active Apple
 * backdrop glow color, and restores OEM native colors without disturbing geometry parameters.
 */
public final class MediaControlGlowSynchronizer {
    static final String NOTIFICATION_CARD_NAME = "MP_Notification";
    private static final long GLOW_TRANSITION_DURATION_MS = 380L;
    private static final PathInterpolator GLOW_INTERPOLATOR = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
    private static final Object MISSING = new Object();

    private final WeakHashMap<Object, CardLightRecord> lightDrawables = new WeakHashMap<>();
    private final WeakHashMap<Object, BackgroundViewRecord> backgroundViews = new WeakHashMap<>();
    private final WeakHashMap<Object, SeekBarRecord> seekBars = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Field> nameFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Field> drawableFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Field> paramsFieldCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> modelFieldsCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> shaderParamMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> invalidateMethodCache = new WeakHashMap<>();
    private final WeakHashMap<Class<?>, Object> conicMethodCache = new WeakHashMap<>();
    private final ThreadLocal<Integer> applyingDepth = ThreadLocal.withInitial(() -> 0);

    private int activeGlowColor;
    private int displayedGlowColor;
    private ValueAnimator glowColorAnimator;

    public int activeGlowColor() {
        return activeGlowColor;
    }

    private int effectiveGlowColor() {
        if (activeGlowColor == 0) {
            return 0;
        }
        return displayedGlowColor != 0 ? displayedGlowColor : activeGlowColor;
    }

    public boolean isReapplying() {
        Integer depth = applyingDepth.get();
        return depth != null && depth > 0;
    }

    /**
     * Updates the active backdrop glow color ({@code 0} clears override and restores OEM native
     * glow colors on currently active layers).
     */
    public void sync(int glowColor) {
        if (activeGlowColor == glowColor && (glowColor == 0 || displayedGlowColor == glowColor)) {
            return;
        }
        int previousTarget = activeGlowColor;
        activeGlowColor = glowColor;
        if (glowColor == 0) {
            cancelGlowAnimator();
            displayedGlowColor = 0;
            reapplyAll();
            return;
        }
        int startColor = displayedGlowColor != 0 ? displayedGlowColor : previousTarget;
        if (startColor == 0 || startColor == glowColor || !canAnimateGlow()) {
            cancelGlowAnimator();
            displayedGlowColor = glowColor;
            reapplyAll();
            return;
        }
        startGlowTransition(startColor, glowColor);
    }

    private static boolean canAnimateGlow() {
        try {
            Looper mainLooper = Looper.getMainLooper();
            return mainLooper != null
                    && Looper.myLooper() == mainLooper
                    && ValueAnimator.areAnimatorsEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void cancelGlowAnimator() {
        ValueAnimator animator = glowColorAnimator;
        glowColorAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }

    private void startGlowTransition(int startColor, int targetColor) {
        cancelGlowAnimator();
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(GLOW_TRANSITION_DURATION_MS);
        animator.setInterpolator(GLOW_INTERPOLATOR);
        animator.addUpdateListener(anim -> {
            if (glowColorAnimator != anim || activeGlowColor != targetColor) {
                return;
            }
            float fraction = (Float) anim.getAnimatedValue();
            int nextColor = fraction >= 0.999f
                    ? targetColor
                    : LyricColorCrossfadeController.lerpArgb(startColor, targetColor, fraction);
            if (displayedGlowColor != nextColor) {
                displayedGlowColor = nextColor;
                reapplyAll();
            }
            if (fraction >= 0.999f) {
                glowColorAnimator = null;
            }
        });
        glowColorAnimator = animator;
        animator.start();
    }

    /**
     * Observes a newly attached View inside SystemUI media card hierarchies.
     */
    public void observeAttachedView(View view) {
        if (view == null) {
            return;
        }
        String simpleName = view.getClass().getSimpleName();
        if (simpleName.contains("MediaBackGroundView")) {
            Object drawable = readDrawableField(view);
            String name = drawable != null ? readStringField(drawable, "b") : null;
            onBackgroundViewName(view, name);
        } else if (simpleName.contains("DirectionAwareSeekBar") || seekBars.containsKey(view)) {
            SeekBarRecord record = seekBars.get(view);
            if (record != null && record.hasNative && isEligibleSeekBar(view)) {
                int glow = effectiveGlowColor();
                int targetColor = (glow != 0 && isCardVisible(view))
                        ? glow
                        : record.nativeColor;
                invokeConicLightColor(view, targetColor);
            }
        }
    }

    /**
     * Records the name assigned via {@code MediaBackGroundView.setName(String)}. Only
     * {@code MP_Notification} participates in glow synchronization.
     */
    public void onBackgroundViewName(Object bgView, String name) {
        if (bgView == null) {
            return;
        }
        Object drawable = readDrawableField(bgView);
        BackgroundViewRecord bgRecord = backgroundViews.get(bgView);
        if (bgRecord == null) {
            bgRecord = new BackgroundViewRecord(bgView);
            backgroundViews.put(bgView, bgRecord);
        }
        bgRecord.name = name;
        bgRecord.drawableRef = drawable != null ? new WeakReference<>(drawable) : null;

        if (drawable != null) {
            CardLightRecord light = getOrCreateLightRecord(drawable);
            light.ownerViewRef = new WeakReference<>(bgView);
            if (name != null) {
                light.name = name;
            }
            if (NOTIFICATION_CARD_NAME.equals(light.effectiveName())) {
                int glow = effectiveGlowColor();
                if (glow != 0 && isCardVisible(bgView)) {
                    applyColorToLight(drawable, light, glow);
                } else if (activeGlowColor == 0) {
                    restoreNativeLight(drawable, light);
                }
            }
        }
    }

    /**
     * Observes completion of OEM {@code MultiLightDrawable.n(F)} ({@code fallbackType=2} shadow)
     * or {@code o(F)} ({@code fallbackType=1} outline), saving native color primitives without
     * retaining or mutating {@code MultiLightModel}. Passing {@code null} model clears the
     * layer's active state so paused cards stay dark.
     */
    public void onLightModelApplied(Object drawable, Object model, int fallbackType) {
        if (drawable == null || isReapplying()) {
            return;
        }
        CardLightRecord record = getOrCreateLightRecord(drawable);
        String name = record.effectiveName();
        if (name != null && !NOTIFICATION_CARD_NAME.equals(name)) {
            return;
        }

        if (model == null) {
            if (fallbackType == 1) {
                record.type1.active = false;
            } else if (fallbackType == 2) {
                record.type2.active = false;
            }
            return;
        }

        ModelFields fields = resolveModelFields(model.getClass());
        if (fields == null) {
            return;
        }
        int type = fallbackType;
        try {
            type = fields.typeField.getInt(model);
        } catch (Throwable ignored) {
        }
        if (type != 1 && type != 2) {
            return;
        }
        if ((fallbackType == 1 || fallbackType == 2) && type != fallbackType) {
            return;
        }

        try {
            int nativeColor = fields.colorField.getInt(model);
            Integer nativeSubColor = fields.subColorField != null
                    ? (Integer) fields.subColorField.get(model)
                    : null;
            ModelSnapshot snapshot = type == 1 ? record.type1 : record.type2;
            snapshot.nativeColor = nativeColor;
            snapshot.nativeSubColor = nativeSubColor;
            snapshot.hasNative = true;
            snapshot.active = true;

            if (!NOTIFICATION_CARD_NAME.equals(name)) {
                return;
            }
            Object ownerView = record.ownerViewRef != null ? record.ownerViewRef.get() : null;
            int glow = effectiveGlowColor();
            if (glow != 0 && (ownerView == null || isCardVisible(ownerView))) {
                boolean applied = applyLayerShaderColors(
                        drawable,
                        type == 1,
                        snapshot,
                        glow,
                        snapshot.nativeSubColor != null ? Integer.valueOf(glow) : null);
                if (applied) {
                    invalidateDrawable(drawable);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Intercepts {@code DirectionAwareSeekBar.setConicLightColor(int)} arguments.
     *
     * @return the color OEM's {@code setConicLightColor} should receive
     */
    public int onSeekBarConicLightUpdating(Object seekBar, int nativeColor) {
        if (seekBar == null || isReapplying()) {
            return nativeColor;
        }
        SeekBarRecord record = seekBars.get(seekBar);
        if (record == null) {
            record = new SeekBarRecord();
            seekBars.put(seekBar, record);
        }
        record.nativeColor = nativeColor;
        record.hasNative = true;

        int glow = effectiveGlowColor();
        if (glow != 0 && isEligibleSeekBar(seekBar) && isCardVisible(seekBar)) {
            return glow;
        }
        return nativeColor;
    }

    /**
     * Registers a logical card container for unit tests or synthetic hierarchies that do not use
     * Android {@link ViewGroup} parents.
     */
    public void bindSeekBarForTesting(Object seekBar, Object bgView) {
        if (seekBar == null) {
            return;
        }
        SeekBarRecord record = seekBars.get(seekBar);
        if (record == null) {
            record = new SeekBarRecord();
            seekBars.put(seekBar, record);
        }
        record.boundBgViewRef = bgView != null ? new WeakReference<>(bgView) : null;
    }

    public void reset() {
        cancelGlowAnimator();
        activeGlowColor = 0;
        displayedGlowColor = 0;
        lightDrawables.clear();
        backgroundViews.clear();
        seekBars.clear();
        nameFieldCache.clear();
        drawableFieldCache.clear();
        paramsFieldCache.clear();
        modelFieldsCache.clear();
        shaderParamMethodCache.clear();
        invalidateMethodCache.clear();
        conicMethodCache.clear();
    }

    private void reapplyAll() {
        Iterator<Map.Entry<Object, CardLightRecord>> lightIt = lightDrawables.entrySet().iterator();
        while (lightIt.hasNext()) {
            Map.Entry<Object, CardLightRecord> entry = lightIt.next();
            Object drawable = entry.getKey();
            CardLightRecord record = entry.getValue();
            if (drawable == null || record == null) {
                lightIt.remove();
                continue;
            }
            if (!NOTIFICATION_CARD_NAME.equals(record.effectiveName())) {
                continue;
            }
            Object ownerView = record.ownerViewRef != null ? record.ownerViewRef.get() : null;
            int glow = effectiveGlowColor();
            if (glow != 0) {
                if (ownerView == null || isCardVisible(ownerView)) {
                    applyColorToLight(drawable, record, glow);
                }
            } else {
                restoreNativeLight(drawable, record);
            }
        }

        Iterator<Map.Entry<Object, SeekBarRecord>> seekIt = seekBars.entrySet().iterator();
        int glow = effectiveGlowColor();
        while (seekIt.hasNext()) {
            Map.Entry<Object, SeekBarRecord> entry = seekIt.next();
            Object seekBar = entry.getKey();
            SeekBarRecord record = entry.getValue();
            if (seekBar == null || record == null || !record.hasNative) {
                continue;
            }
            if (!isEligibleSeekBar(seekBar)) {
                continue;
            }
            int targetColor = (glow != 0 && isCardVisible(seekBar))
                    ? glow
                    : record.nativeColor;
            invokeConicLightColor(seekBar, targetColor);
        }
    }

    private void applyColorToLight(Object drawable, CardLightRecord record, int glowColor) {
        boolean updated = false;
        if (record.type1.active && record.type1.hasNative) {
            updated |= applyLayerShaderColors(
                    drawable,
                    true,
                    record.type1,
                    glowColor,
                    record.type1.nativeSubColor != null ? Integer.valueOf(glowColor) : null);
        }
        if (record.type2.active && record.type2.hasNative) {
            updated |= applyLayerShaderColors(
                    drawable,
                    false,
                    record.type2,
                    glowColor,
                    record.type2.nativeSubColor != null ? Integer.valueOf(glowColor) : null);
        }
        if (updated) {
            invalidateDrawable(drawable);
        }
    }

    private void restoreNativeLight(Object drawable, CardLightRecord record) {
        boolean updated = false;
        if (record.type1.active && record.type1.hasNative) {
            updated |= applyLayerShaderColors(
                    drawable,
                    true,
                    record.type1,
                    record.type1.nativeColor,
                    record.type1.nativeSubColor);
        }
        if (record.type2.active && record.type2.hasNative) {
            updated |= applyLayerShaderColors(
                    drawable,
                    false,
                    record.type2,
                    record.type2.nativeColor,
                    record.type2.nativeSubColor);
        }
        if (updated) {
            invalidateDrawable(drawable);
        }
    }

    private boolean applyLayerShaderColors(
            Object drawable,
            boolean outline,
            ModelSnapshot snapshot,
            int primaryColor,
            Integer subColor) {
        if (!snapshot.active || !snapshot.hasNative) {
            return false;
        }
        Object shaderParams = readShaderParamsField(drawable);
        if (shaderParams == null) {
            return false;
        }
        Method paramSetter = resolveShaderParamSetter(shaderParams.getClass());
        if (paramSetter == null) {
            return false;
        }
        int secondaryColor = subColor != null ? subColor.intValue() : -1;
        enterReapply();
        try {
            if (outline) {
                writeRgbUniform(paramSetter, shaderParams, "u_edgeArray", 0, primaryColor);
                writeRgbUniform(paramSetter, shaderParams, "u_edgeArray", 3, secondaryColor);
            } else {
                writeRgbUniform(paramSetter, shaderParams, "u_shadowArray", 11, primaryColor);
                writeRgbUniform(paramSetter, shaderParams, "u_shadowArray", 2, secondaryColor);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            exitReapply();
        }
    }

    private static void writeRgbUniform(
            Method setter,
            Object shaderParams,
            String arrayName,
            int startIndex,
            int argb) throws Exception {
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float g = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;
        setter.invoke(shaderParams, arrayName, Integer.valueOf(startIndex), Float.valueOf(r));
        setter.invoke(shaderParams, arrayName, Integer.valueOf(startIndex + 1), Float.valueOf(g));
        setter.invoke(shaderParams, arrayName, Integer.valueOf(startIndex + 2), Float.valueOf(b));
    }

    private void invalidateDrawable(Object drawable) {
        if (drawable instanceof Drawable) {
            ((Drawable) drawable).invalidateSelf();
            return;
        }
        Method method = resolveInvalidateMethod(drawable.getClass());
        if (method != null) {
            try {
                method.invoke(drawable);
            } catch (Throwable ignored) {
            }
        }
    }

    private void invokeConicLightColor(Object seekBar, int color) {
        Method method = resolveConicLightMethod(seekBar.getClass());
        if (method == null) {
            return;
        }
        enterReapply();
        try {
            method.invoke(seekBar, Integer.valueOf(color));
        } catch (Throwable ignored) {
        } finally {
            exitReapply();
        }
    }

    private boolean isEligibleSeekBar(Object seekBar) {
        SeekBarRecord seekRecord = seekBars.get(seekBar);
        if (seekRecord != null && seekRecord.boundBgViewRef != null) {
            Object boundBg = seekRecord.boundBgViewRef.get();
            if (boundBg != null) {
                BackgroundViewRecord bgRecord = backgroundViews.get(boundBg);
                return bgRecord != null && NOTIFICATION_CARD_NAME.equals(bgRecord.name);
            }
        }
        if (!(seekBar instanceof View)) {
            return false;
        }
        View seekView = (View) seekBar;
        for (Map.Entry<Object, BackgroundViewRecord> entry : backgroundViews.entrySet()) {
            Object bgObj = entry.getKey();
            BackgroundViewRecord bgRecord = entry.getValue();
            if (!(bgObj instanceof View) || bgRecord == null || !NOTIFICATION_CARD_NAME.equals(bgRecord.name)) {
                continue;
            }
            if (shareCardContainer(seekView, (View) bgObj)) {
                return true;
            }
        }
        return false;
    }

    private static boolean shareCardContainer(View a, View b) {
        ViewParent pa = a.getParent();
        for (int i = 0; i < 8 && pa instanceof View; i++) {
            if (isCardBoundaryContainer(pa)) {
                break;
            }
            ViewParent pb = b.getParent();
            for (int j = 0; j < 8 && pb instanceof View; j++) {
                if (isCardBoundaryContainer(pb)) {
                    break;
                }
                if (pa == pb) {
                    return true;
                }
                pb = pb.getParent();
            }
            pa = pa.getParent();
        }
        return false;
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

    private static boolean isCardVisible(Object target) {
        if (!(target instanceof View)) {
            return true;
        }
        View current = (View) target;
        if (!current.isAttachedToWindow() || current.getVisibility() != View.VISIBLE) {
            return false;
        }
        View pagerPage = null;
        ViewParent parent = current.getParent();
        View child = current;
        int depth = 0;
        while (parent instanceof View && depth < 16) {
            View parentView = (View) parent;
            if (parentView.getVisibility() != View.VISIBLE) {
                return false;
            }
            String parentClass = parentView.getClass().getName();
            if (parentClass.contains("ViewPager2")) {
                if (pagerPage != null && !isPagerPageVisible(parentView, pagerPage)) {
                    return false;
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

    private static boolean isPagerPageVisible(View pager, View page) {
        int pagerWidth = pager.getWidth();
        if (pagerWidth <= 0 || page.getWidth() <= 0) {
            return true;
        }
        int left = page.getLeft();
        int right = page.getRight();
        return right > 0 && left < pagerWidth;
    }

    private CardLightRecord getOrCreateLightRecord(Object drawable) {
        CardLightRecord record = lightDrawables.get(drawable);
        if (record == null) {
            record = new CardLightRecord(drawable);
            lightDrawables.put(drawable, record);
        }
        return record;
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

    private Object readShaderParamsField(Object drawable) {
        Class<?> type = drawable.getClass();
        Field field = paramsFieldCache.get(type);
        if (field == null && !paramsFieldCache.containsKey(type)) {
            field = findField(type, "e", null);
            paramsFieldCache.put(type, field);
        }
        if (field == null) {
            return null;
        }
        try {
            return field.get(drawable);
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

    private ModelFields resolveModelFields(Class<?> modelClass) {
        Object cached = modelFieldsCache.get(modelClass);
        if (cached == MISSING) {
            return null;
        }
        if (cached instanceof ModelFields) {
            return (ModelFields) cached;
        }
        Field typeField = MediaLightDrawableContract.findInstanceField(modelClass, "b");
        Field colorField = MediaLightDrawableContract.findInstanceField(modelClass, "c");
        Field subColorField = MediaLightDrawableContract.findInstanceField(modelClass, "d");
        if (typeField == null || typeField.getType() != int.class
                || colorField == null || colorField.getType() != int.class
                || subColorField == null || subColorField.getType() != Integer.class) {
            modelFieldsCache.put(modelClass, MISSING);
            return null;
        }
        typeField.setAccessible(true);
        colorField.setAccessible(true);
        subColorField.setAccessible(true);
        ModelFields resolved = new ModelFields(typeField, colorField, subColorField);
        modelFieldsCache.put(modelClass, resolved);
        return resolved;
    }

    private Method resolveShaderParamSetter(Class<?> paramsClass) {
        Object cached = shaderParamMethodCache.get(paramsClass);
        if (cached == MISSING) {
            return null;
        }
        if (cached instanceof Method) {
            return (Method) cached;
        }
        Class<?> cursor = paramsClass;
        while (cursor != null && cursor != Object.class) {
            try {
                Method m = cursor.getDeclaredMethod("e", String.class, int.class, float.class);
                m.setAccessible(true);
                shaderParamMethodCache.put(paramsClass, m);
                return m;
            } catch (NoSuchMethodException ignored) {
            }
            cursor = cursor.getSuperclass();
        }
        shaderParamMethodCache.put(paramsClass, MISSING);
        return null;
    }

    private Method resolveInvalidateMethod(Class<?> drawableClass) {
        Object cached = invalidateMethodCache.get(drawableClass);
        if (cached == MISSING) {
            return null;
        }
        if (cached instanceof Method) {
            return (Method) cached;
        }
        Class<?> cursor = drawableClass;
        while (cursor != null && cursor != Object.class) {
            try {
                Method m = cursor.getDeclaredMethod("invalidateSelf");
                m.setAccessible(true);
                invalidateMethodCache.put(drawableClass, m);
                return m;
            } catch (NoSuchMethodException ignored) {
            }
            cursor = cursor.getSuperclass();
        }
        invalidateMethodCache.put(drawableClass, MISSING);
        return null;
    }

    private Method resolveConicLightMethod(Class<?> seekBarClass) {
        Object cached = conicMethodCache.get(seekBarClass);
        if (cached == MISSING) {
            return null;
        }
        if (cached instanceof Method) {
            return (Method) cached;
        }
        Class<?> cursor = seekBarClass;
        while (cursor != null && cursor != Object.class) {
            try {
                Method m = cursor.getDeclaredMethod("setConicLightColor", int.class);
                m.setAccessible(true);
                conicMethodCache.put(seekBarClass, m);
                return m;
            } catch (NoSuchMethodException ignored) {
            }
            cursor = cursor.getSuperclass();
        }
        conicMethodCache.put(seekBarClass, MISSING);
        return null;
    }

    private void enterReapply() {
        Integer depth = applyingDepth.get();
        applyingDepth.set(depth == null ? 1 : depth + 1);
    }

    private void exitReapply() {
        Integer depth = applyingDepth.get();
        applyingDepth.set(depth == null || depth <= 1 ? 0 : depth - 1);
    }

    private final class CardLightRecord {
        final WeakReference<Object> drawableRef;
        WeakReference<Object> ownerViewRef;
        String name;
        final ModelSnapshot type1 = new ModelSnapshot();
        final ModelSnapshot type2 = new ModelSnapshot();

        CardLightRecord(Object drawable) {
            this.drawableRef = new WeakReference<>(drawable);
        }

        String effectiveName() {
            if (name != null) {
                return name;
            }
            Object drawable = drawableRef.get();
            if (drawable != null) {
                String read = readStringField(drawable, "b");
                if (read != null) {
                    name = read;
                }
            }
            return name;
        }
    }

    boolean hasTrackedViews() {
        return !backgroundViews.isEmpty() || !seekBars.isEmpty();
    }

    boolean tracksView(Object view) {
        return view != null && (backgroundViews.containsKey(view) || seekBars.containsKey(view));
    }

    private static final class BackgroundViewRecord {
        final WeakReference<Object> bgViewRef;
        WeakReference<Object> drawableRef;
        String name;

        BackgroundViewRecord(Object bgView) {
            this.bgViewRef = new WeakReference<>(bgView);
        }
    }

    private static final class ModelSnapshot {
        int nativeColor;
        Integer nativeSubColor;
        boolean hasNative;
        boolean active;
    }

    private static final class SeekBarRecord {
        WeakReference<Object> boundBgViewRef;
        int nativeColor;
        boolean hasNative;
    }

    private static final class ModelFields {
        final Field typeField;
        final Field colorField;
        final Field subColorField;

        ModelFields(Field typeField, Field colorField, Field subColorField) {
            this.typeField = typeField;
            this.colorField = colorField;
            this.subColorField = subColorField;
        }
    }
}
