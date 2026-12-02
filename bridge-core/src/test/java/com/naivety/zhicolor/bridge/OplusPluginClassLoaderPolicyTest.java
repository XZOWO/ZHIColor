package com.naivety.zhicolor.bridge;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class OplusPluginClassLoaderPolicyTest {
    private static class SampleFactory {
        ClassLoader createClassLoader() { return getClass().getClassLoader(); }
        static ClassLoader staticFactory() { return null; }
        ClassLoader createWithArg(String pkg) { return null; }
        String nonLoader() { return ""; }
    }

    private static class BasePluginLoader extends ClassLoader {
        @SuppressWarnings("unused")
        private List<String> mPackages;

        BasePluginLoader(List<String> packages) {
            this.mPackages = packages;
        }
    }

    private static final class ChildPluginLoader extends BasePluginLoader {
        ChildPluginLoader(List<String> packages) {
            super(packages);
        }
    }

    private static final class PlainLoader extends ClassLoader {}

    @Test
    public void isClassLoaderFactoryMatchesInstanceZeroArgLoaderMethodsOnly() throws Exception {
        Method valid = SampleFactory.class.getDeclaredMethod("createClassLoader");
        Method staticMethod = SampleFactory.class.getDeclaredMethod("staticFactory");
        Method withArg = SampleFactory.class.getDeclaredMethod("createWithArg", String.class);
        Method nonLoader = SampleFactory.class.getDeclaredMethod("nonLoader");

        assertTrue(OplusPluginClassLoaderPolicy.isClassLoaderFactory(valid));
        assertFalse(OplusPluginClassLoaderPolicy.isClassLoaderFactory(staticMethod));
        assertFalse(OplusPluginClassLoaderPolicy.isClassLoaderFactory(withArg));
        assertFalse(OplusPluginClassLoaderPolicy.isClassLoaderFactory(nonLoader));
        assertFalse(OplusPluginClassLoaderPolicy.isClassLoaderFactory(null));
    }

    @Test
    public void isPluginClassLoaderWalksSuperclassHierarchy() {
        ClassLoader child = new ChildPluginLoader(List.of("com.oplus.systemui.plugins"));
        assertTrue(OplusPluginClassLoaderPolicy.isPluginClassLoader(child, ChildPluginLoader.class.getName()));
        assertTrue(OplusPluginClassLoaderPolicy.isPluginClassLoader(child, BasePluginLoader.class.getName()));
        assertFalse(OplusPluginClassLoaderPolicy.isPluginClassLoader(child, "com.example.OtherLoader"));
        assertFalse(OplusPluginClassLoaderPolicy.isPluginClassLoader(null, BasePluginLoader.class.getName()));
        assertFalse(OplusPluginClassLoaderPolicy.isPluginClassLoader(child, null));
    }

    @Test
    public void isReadyChecksPackageFilterAcrossHierarchyAndFallsBackTrueWhenAbsent() {
        assertFalse(OplusPluginClassLoaderPolicy.isReady(null));
        assertFalse(OplusPluginClassLoaderPolicy.isReady(new BasePluginLoader(null)));
        assertFalse(OplusPluginClassLoaderPolicy.isReady(new ChildPluginLoader(null)));
        assertTrue(OplusPluginClassLoaderPolicy.isReady(new BasePluginLoader(List.of("pkg"))));
        assertTrue(OplusPluginClassLoaderPolicy.isReady(new ChildPluginLoader(List.of("pkg"))));
        assertTrue(OplusPluginClassLoaderPolicy.isReady(new PlainLoader()));
    }
}
