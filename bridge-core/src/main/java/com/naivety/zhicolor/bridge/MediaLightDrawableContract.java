package com.naivety.zhicolor.bridge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Resolves the ColorOS plugin {@code MultiLightDrawable} setter mapping across unobfuscated,
 * legacy ({@code 43fc34f7d4aa}), and shifted ({@code c790ed31c412}) plugin releases.
 */
final class MediaLightDrawableContract {
    enum Variant {
        UNOBFUSCATED,
        LEGACY_N_O,
        SHIFTED_M_N,
        UNSUPPORTED
    }

    static final class ResolvedMapping {
        final Variant variant;
        final Method shadowMethod;
        final Method outlineMethod;

        ResolvedMapping(Variant variant, Method shadowMethod, Method outlineMethod) {
            this.variant = variant;
            this.shadowMethod = shadowMethod;
            this.outlineMethod = outlineMethod;
        }
    }

    private static final Set<String> SHIFTED_MODEL_SETTER_NAMES =
            Collections.unmodifiableSet(new HashSet<>(Arrays.asList("m", "n", "o")));
    private static final Set<String> LEGACY_MODEL_SETTER_NAMES =
            Collections.unmodifiableSet(new HashSet<>(Arrays.asList("n", "o", "p")));
    private static final Map<ClassLoader, Variant> VARIANT_CACHE = new WeakHashMap<>();

    private MediaLightDrawableContract() {}

    static ResolvedMapping resolve(ClassLoader loader, Class<?> lightClass, Class<?> modelClass) {
        if (lightClass == null || modelClass == null) {
            return null;
        }
        boolean canCache =
                loader != null
                        && loader == lightClass.getClassLoader()
                        && loader == modelClass.getClassLoader();
        if (canCache) {
            Variant cached;
            synchronized (VARIANT_CACHE) {
                cached = VARIANT_CACHE.get(loader);
            }
            if (cached == Variant.UNSUPPORTED) {
                return null;
            }
            if (cached != null) {
                return buildMappingForVariant(cached, lightClass, modelClass);
            }
        }
        ResolvedMapping resolved = resolveUncached(lightClass, modelClass);
        if (canCache) {
            synchronized (VARIANT_CACHE) {
                VARIANT_CACHE.put(loader, resolved != null ? resolved.variant : Variant.UNSUPPORTED);
            }
        }
        return resolved;
    }

    static ResolvedMapping resolveUncached(Class<?> lightClass, Class<?> modelClass) {
        if (lightClass == null || modelClass == null) {
            return null;
        }
        if (!hasValidModelFields(modelClass) || !hasValidLightFields(lightClass)) {
            return null;
        }
        Map<String, Method> modelSetters = collectInstanceModelSetters(lightClass, modelClass);
        if (modelSetters.containsKey("setInnerShadowLightParam")
                && modelSetters.containsKey("setOutlineLightParam")) {
            return new ResolvedMapping(
                    Variant.UNOBFUSCATED,
                    modelSetters.get("setInnerShadowLightParam"),
                    modelSetters.get("setOutlineLightParam"));
        }
        if (modelSetters.keySet().equals(SHIFTED_MODEL_SETTER_NAMES)
                && hasInstanceVoidMethod(lightClass, "p", boolean.class)
                && hasInstanceVoidMethod(lightClass, "l", Integer.class, Float.class, Float.class)
                && !hasInstanceVoidMethod(lightClass, "m", Integer.class, Float.class, Float.class)
                && hasInstanceVoidMethod(
                        lightClass, "k", float.class, float.class, Float.class, Float.class)) {
            return new ResolvedMapping(
                    Variant.SHIFTED_M_N,
                    modelSetters.get("m"),
                    modelSetters.get("n"));
        }
        if (modelSetters.keySet().equals(LEGACY_MODEL_SETTER_NAMES)
                && hasInstanceVoidMethod(lightClass, "q", boolean.class)
                && !hasInstanceVoidMethod(lightClass, "p", boolean.class)
                && hasInstanceVoidMethod(lightClass, "m", Integer.class, Float.class, Float.class)
                && hasInstanceVoidMethod(
                        lightClass, "l", float.class, float.class, Float.class, Float.class)) {
            return new ResolvedMapping(
                    Variant.LEGACY_N_O,
                    modelSetters.get("n"),
                    modelSetters.get("o"));
        }
        return null;
    }

    static boolean hasValidModelFields(Class<?> modelClass) {
        if (modelClass == null) {
            return false;
        }
        Field typeField = findInstanceField(modelClass, "b");
        Field colorField = findInstanceField(modelClass, "c");
        Field subColorField = findInstanceField(modelClass, "d");
        return typeField != null
                && typeField.getType() == int.class
                && colorField != null
                && colorField.getType() == int.class
                && subColorField != null
                && subColorField.getType() == Integer.class;
    }

    private static boolean hasValidLightFields(Class<?> lightClass) {
        Field nameField = findInstanceField(lightClass, "b");
        if (nameField == null || nameField.getType() != String.class) {
            return false;
        }
        Field paramsField = findInstanceField(lightClass, "e");
        if (paramsField == null) {
            return false;
        }
        return hasInstanceVoidMethod(paramsField.getType(), "e", String.class, int.class, float.class);
    }

    private static ResolvedMapping buildMappingForVariant(
            Variant variant, Class<?> lightClass, Class<?> modelClass) {
        Map<String, Method> modelSetters = collectInstanceModelSetters(lightClass, modelClass);
        switch (variant) {
            case UNOBFUSCATED: {
                Method shadow = modelSetters.get("setInnerShadowLightParam");
                Method outline = modelSetters.get("setOutlineLightParam");
                return shadow != null && outline != null
                        ? new ResolvedMapping(variant, shadow, outline)
                        : null;
            }
            case SHIFTED_M_N: {
                Method shadow = modelSetters.get("m");
                Method outline = modelSetters.get("n");
                return shadow != null && outline != null
                        ? new ResolvedMapping(variant, shadow, outline)
                        : null;
            }
            case LEGACY_N_O: {
                Method shadow = modelSetters.get("n");
                Method outline = modelSetters.get("o");
                return shadow != null && outline != null
                        ? new ResolvedMapping(variant, shadow, outline)
                        : null;
            }
            default:
                return null;
        }
    }

    private static Map<String, Method> collectInstanceModelSetters(
            Class<?> lightClass, Class<?> modelClass) {
        Map<String, Method> result = new HashMap<>();
        Class<?> cursor = lightClass;
        while (cursor != null && cursor != Object.class) {
            for (Method method : cursor.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers()) || method.isSynthetic()) {
                    continue;
                }
                if (method.getReturnType() != void.class || method.getParameterCount() != 1) {
                    continue;
                }
                if (method.getParameterTypes()[0] == modelClass) {
                    result.putIfAbsent(method.getName(), method);
                }
            }
            cursor = cursor.getSuperclass();
        }
        return result;
    }

    static Field findInstanceField(Class<?> ownerClass, String fieldName) {
        Class<?> cursor = ownerClass;
        while (cursor != null && cursor != Object.class) {
            try {
                Field field = cursor.getDeclaredField(fieldName);
                if (!Modifier.isStatic(field.getModifiers())) {
                    return field;
                }
                return null;
            } catch (NoSuchFieldException ignored) {
            }
            cursor = cursor.getSuperclass();
        }
        return null;
    }

    private static boolean hasInstanceVoidMethod(
            Class<?> targetClass, String methodName, Class<?>... expectedParams) {
        Class<?> cursor = targetClass;
        while (cursor != null && cursor != Object.class) {
            for (Method method : cursor.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers()) || method.isSynthetic()) {
                    continue;
                }
                if (!methodName.equals(method.getName())
                        || method.getReturnType() != void.class
                        || method.getParameterCount() != expectedParams.length) {
                    continue;
                }
                if (Arrays.equals(method.getParameterTypes(), expectedParams)) {
                    return true;
                }
            }
            cursor = cursor.getSuperclass();
        }
        return false;
    }
}
