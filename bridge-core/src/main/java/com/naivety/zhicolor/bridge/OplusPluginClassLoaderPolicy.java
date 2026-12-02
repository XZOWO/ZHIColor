package com.naivety.zhicolor.bridge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Decides when the OPlus SystemUI plugin ClassLoader can load plugin classes.
 *
 * <p>ColorOS 16 assigns {@code mBase} and {@code mPackages} inside the
 * {@code OPlusPluginClassLoader} constructor. ColorOS 17 can inline or defer initialization inside
 * {@code PluginInstance$PluginFactory.createClassLoader()} and assign {@code mPackages} afterwards,
 * so the loader must not be queried before {@code mPackages} is non-null.</p>
 */
final class OplusPluginClassLoaderPolicy {
    static final String PACKAGE_FILTER_FIELD = "mPackages";

    private OplusPluginClassLoaderPolicy() {
    }

    /** The factory entry: an instance method without parameters that returns a ClassLoader. */
    static boolean isClassLoaderFactory(Method method) {
        return method != null
                && !Modifier.isStatic(method.getModifiers())
                && method.getParameterCount() == 0
                && ClassLoader.class.isAssignableFrom(method.getReturnType());
    }

    static boolean isPluginClassLoader(Object loader, String pluginClassLoaderClassName) {
        if (loader == null || pluginClassLoaderClassName == null) {
            return false;
        }
        for (Class<?> current = loader.getClass(); current != null; current = current.getSuperclass()) {
            if (pluginClassLoaderClassName.equals(current.getName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * True once the package filter is assigned. A loader without the known field keeps the
     * historical behavior (ready after construction).
     */
    static boolean isReady(Object loader) {
        if (loader == null) {
            return false;
        }
        for (Class<?> current = loader.getClass(); current != null; current = current.getSuperclass()) {
            Field field;
            try {
                field = current.getDeclaredField(PACKAGE_FILTER_FIELD);
            } catch (NoSuchFieldException e) {
                continue;
            } catch (Throwable t) {
                return true;
            }
            try {
                field.setAccessible(true);
                return field.get(loader) != null;
            } catch (Throwable t) {
                return true;
            }
        }
        return true;
    }
}
