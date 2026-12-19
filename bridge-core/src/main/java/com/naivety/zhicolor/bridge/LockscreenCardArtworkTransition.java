package com.naivety.zhicolor.bridge;

import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * ColorOS 17 MediaSectionAnimationBuild restores img_album_art from a zero-sized layout on exit.
 * Its AutoTransition would animate those bounds while CardStateAnimator is already springing
 * the same image's scale and alpha. Exclude only the returning slot from the layout transition.
 */
final class LockscreenCardArtworkTransition {
    private static final String PLUGIN = "com.oplus.systemui.plugins.";
    private static final String TEMPLATE = PLUGIN + "shared.template.";

    final Method build;
    private final Method exclude;
    private final Field artwork;
    private final Field callbackId;
    private final Field listener;

    static LockscreenCardArtworkTransition resolve(ClassLoader loader)
            throws ReflectiveOperationException {
        return new LockscreenCardArtworkTransition(
                loader.loadClass(TEMPLATE + "component.media.animator.f"),
                loader.loadClass(TEMPLATE + "component.media.view.RotatableImageView"),
                loader.loadClass(PLUGIN + "r8.N2"),
                loader.loadClass("kotlin.jvm.functions.Function0"),
                loader.loadClass(TEMPLATE + "section.media.Q0"),
                loader.loadClass(TEMPLATE + "section.media.R0"));
    }

    LockscreenCardArtworkTransition(Class<?> animator, Class<?> cover, Class<?> transition,
            Class<?> function, Class<?> callback, Class<?> observer)
            throws ReflectiveOperationException {
        build = animator.getDeclaredMethod("d", boolean.class, function, function);
        exclude = transition.getDeclaredMethod("m", View.class);
        if (Modifier.isStatic(build.getModifiers()) || build.getReturnType() != transition
                || Modifier.isStatic(exclude.getModifiers()) || exclude.getReturnType() != void.class
                || !function.isAssignableFrom(callback) || !View.class.isAssignableFrom(cover)) {
            throw new NoSuchMethodException("Unexpected media card transition");
        }
        artwork = field(animator, "g", cover);
        callbackId = field(callback, "b", int.class);
        listener = field(callback, "c", observer);
        build.setAccessible(true);
        exclude.setAccessible(true);
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) || field.getType() != type) {
            throw new NoSuchFieldException(owner.getName() + "." + name);
        }
        field.setAccessible(true);
        return field;
    }

    View returningArtwork(Object animator, Object transition, Object entering, Object start, Object end)
            throws IllegalAccessException {
        // R0.onTransitionStart(toState = 0) supplies Q0(2) and Q0(3) for the same listener.
        // Entering uses 0/1 and the non-animated end-state snap uses 4/5.
        if (!Boolean.FALSE.equals(entering)
                || animator == null || animator.getClass() != build.getDeclaringClass()
                || transition == null || transition.getClass() != exclude.getDeclaringClass()
                || start == null || start.getClass() != callbackId.getDeclaringClass()
                || end == null || end.getClass() != callbackId.getDeclaringClass()
                || callbackId.getInt(start) != 2 || callbackId.getInt(end) != 3
                || listener.get(start) == null || listener.get(start) != listener.get(end)) {
            return null;
        }
        Object image = artwork.get(animator);
        return image != null && image.getClass() == artwork.getType() ? (View) image : null;
    }

    View enteringArtwork(Object animator, Object transition, Object entering, Object start, Object end)
            throws IllegalAccessException {
        // R0.onTransitionStart(toState = 2) supplies Q0(0) and Q0(1) with entering=true.
        if (!Boolean.TRUE.equals(entering)
                || animator == null || animator.getClass() != build.getDeclaringClass()
                || transition == null || transition.getClass() != exclude.getDeclaringClass()
                || start == null || start.getClass() != callbackId.getDeclaringClass()
                || end == null || end.getClass() != callbackId.getDeclaringClass()
                || callbackId.getInt(start) != 0 || callbackId.getInt(end) != 1
                || listener.get(start) == null || listener.get(start) != listener.get(end)) {
            return null;
        }
        Object image = artwork.get(animator);
        return image != null && image.getClass() == artwork.getType() ? (View) image : null;
    }

    void excludeFromLayout(Object transition, View cover, View translationButton)
            throws ReflectiveOperationException {
        exclude.invoke(transition, cover);
        // The button already follows the native icon. Avoid a second disappearing ghost above art.
        if (translationButton != null) exclude.invoke(transition, translationButton);
    }

    void excludeViewFromLayout(Object transition, View view) throws ReflectiveOperationException {
        if (transition != null && view != null) {
            exclude.invoke(transition, view);
        }
    }
}
