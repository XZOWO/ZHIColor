package com.naivety.zhicolor.bridge;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public final class MediaLightDrawableContractTest {

    public static final class FakeParams {
        @SuppressWarnings("unused")
        public void e(String arrayName, int index, float value) {}
    }

    public static final class FakeModel {
        public int b;
        public int c;
        public Integer d;
    }

    public static final class LegacyNoLight {
        public String b;
        public FakeParams e = new FakeParams();

        @SuppressWarnings("unused") public void n(FakeModel model) {}
        @SuppressWarnings("unused") public void o(FakeModel model) {}
        @SuppressWarnings("unused") public void p(FakeModel model) {}
        @SuppressWarnings("unused") public void q(boolean z) {}
        @SuppressWarnings("unused") public void m(Integer a, Float b, Float c) {}
        @SuppressWarnings("unused") public void l(float a, float b, Float c, Float d) {}
    }

    public static final class ShiftedMnLight {
        public String b;
        public FakeParams e = new FakeParams();

        @SuppressWarnings("unused") public void m(FakeModel model) {}
        @SuppressWarnings("unused") public void n(FakeModel model) {}
        @SuppressWarnings("unused") public void o(FakeModel model) {}
        @SuppressWarnings("unused") public void p(boolean z) {}
        @SuppressWarnings("unused") public void l(Integer a, Float b, Float c) {}
        @SuppressWarnings("unused") public void k(float a, float b, Float c, Float d) {}
    }

    public static final class UnobfuscatedLight {
        public String b;
        public FakeParams e = new FakeParams();

        @SuppressWarnings("unused") public void setInnerShadowLightParam(FakeModel model) {}
        @SuppressWarnings("unused") public void setOutlineLightParam(FakeModel model) {}
    }

    private static final class ExtraFourthSetterLight {
        String b;
        FakeParams e = new FakeParams();

        @SuppressWarnings("unused") void m(FakeModel model) {}
        @SuppressWarnings("unused") void n(FakeModel model) {}
        @SuppressWarnings("unused") void o(FakeModel model) {}
        @SuppressWarnings("unused") void r(FakeModel model) {}
        @SuppressWarnings("unused") void p(boolean z) {}
        @SuppressWarnings("unused") void l(Integer a, Float b, Float c) {}
        @SuppressWarnings("unused") void k(float a, float b, Float c, Float d) {}
    }

    private static final class AmbiguousLegacyWrongSignatureLight {
        String b;
        FakeParams e = new FakeParams();

        @SuppressWarnings("unused") void n(FakeModel model) {}
        @SuppressWarnings("unused") void o(FakeModel model) {}
        @SuppressWarnings("unused") void p(FakeModel model) {}
        @SuppressWarnings("unused") void p(boolean z) {}
        @SuppressWarnings("unused") void l(Integer a, Float b, Float c) {}
        @SuppressWarnings("unused") void l(float a, float b, Float c, Float d) {}
    }

    private static final class AmbiguousShiftedCollisionLight {
        String b;
        FakeParams e = new FakeParams();

        @SuppressWarnings("unused") void m(FakeModel model) {}
        @SuppressWarnings("unused") void n(FakeModel model) {}
        @SuppressWarnings("unused") void o(FakeModel model) {}
        @SuppressWarnings("unused") void p(boolean z) {}
        @SuppressWarnings("unused") void l(Integer a, Float b, Float c) {}
        @SuppressWarnings("unused") void m(Integer a, Float b, Float c) {}
        @SuppressWarnings("unused") void k(float a, float b, Float c, Float d) {}
    }

    private static final class WrongSubColorTypeModel {
        int b;
        int c;
        int d;
    }

    private static final class MissingParamsMethod {
        @SuppressWarnings("unused") void x(String arrayName, int index, float value) {}
    }

    private static final class MissingParamsMethodLight {
        String b;
        MissingParamsMethod e = new MissingParamsMethod();

        @SuppressWarnings("unused") void n(FakeModel model) {}
        @SuppressWarnings("unused") void o(FakeModel model) {}
        @SuppressWarnings("unused") void p(FakeModel model) {}
        @SuppressWarnings("unused") void q(boolean z) {}
        @SuppressWarnings("unused") void m(Integer a, Float b, Float c) {}
        @SuppressWarnings("unused") void l(float a, float b, Float c, Float d) {}
    }

    private static final class ChildFirstClassLoader extends ClassLoader {
        ChildFirstClassLoader(ClassLoader parent) {
            super(parent);
        }

        Class<?> reloadClass(Class<?> source) throws IOException {
            String resource = "/" + source.getName().replace('.', '/') + ".class";
            try (InputStream is = source.getResourceAsStream(resource)) {
                assertNotNull("Missing class resource " + resource, is);
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int read;
                while ((read = is.read(chunk)) != -1) {
                    buffer.write(chunk, 0, read);
                }
                byte[] bytes = buffer.toByteArray();
                return defineClass(source.getName(), bytes, 0, bytes.length);
            }
        }
    }

    @Test
    public void resolvesLegacyShiftedAndUnobfuscatedVariants() {
        MediaLightDrawableContract.ResolvedMapping legacy =
                MediaLightDrawableContract.resolveUncached(LegacyNoLight.class, FakeModel.class);
        assertNotNull(legacy);
        assertEquals(MediaLightDrawableContract.Variant.LEGACY_N_O, legacy.variant);
        assertEquals("n", legacy.shadowMethod.getName());
        assertEquals("o", legacy.outlineMethod.getName());

        MediaLightDrawableContract.ResolvedMapping shifted =
                MediaLightDrawableContract.resolveUncached(ShiftedMnLight.class, FakeModel.class);
        assertNotNull(shifted);
        assertEquals(MediaLightDrawableContract.Variant.SHIFTED_M_N, shifted.variant);
        assertEquals("m", shifted.shadowMethod.getName());
        assertEquals("n", shifted.outlineMethod.getName());

        MediaLightDrawableContract.ResolvedMapping unobfuscated =
                MediaLightDrawableContract.resolveUncached(UnobfuscatedLight.class, FakeModel.class);
        assertNotNull(unobfuscated);
        assertEquals(MediaLightDrawableContract.Variant.UNOBFUSCATED, unobfuscated.variant);
        assertEquals("setInnerShadowLightParam", unobfuscated.shadowMethod.getName());
        assertEquals("setOutlineLightParam", unobfuscated.outlineMethod.getName());
    }

    @Test
    public void rejectsUnknownAndAmbiguousLayouts() {
        assertNull(MediaLightDrawableContract.resolveUncached(
                ExtraFourthSetterLight.class, FakeModel.class));
        assertNull(MediaLightDrawableContract.resolveUncached(
                AmbiguousLegacyWrongSignatureLight.class, FakeModel.class));
        assertNull(MediaLightDrawableContract.resolveUncached(
                AmbiguousShiftedCollisionLight.class, FakeModel.class));
        assertNull(MediaLightDrawableContract.resolveUncached(
                LegacyNoLight.class, WrongSubColorTypeModel.class));
        assertNull(MediaLightDrawableContract.resolveUncached(
                MissingParamsMethodLight.class, FakeModel.class));
    }

    @Test
    public void isolatesAndCachesVariantsPerClassLoader() throws Exception {
        ChildFirstClassLoader legacyLoader =
                new ChildFirstClassLoader(MediaLightDrawableContractTest.class.getClassLoader());
        legacyLoader.reloadClass(FakeParams.class);
        Class<?> modelA = legacyLoader.reloadClass(FakeModel.class);
        Class<?> lightA = legacyLoader.reloadClass(LegacyNoLight.class);

        ChildFirstClassLoader shiftedLoader =
                new ChildFirstClassLoader(MediaLightDrawableContractTest.class.getClassLoader());
        shiftedLoader.reloadClass(FakeParams.class);
        Class<?> modelB = shiftedLoader.reloadClass(FakeModel.class);
        Class<?> lightB = shiftedLoader.reloadClass(ShiftedMnLight.class);

        MediaLightDrawableContract.ResolvedMapping firstA =
                MediaLightDrawableContract.resolve(legacyLoader, lightA, modelA);
        MediaLightDrawableContract.ResolvedMapping secondA =
                MediaLightDrawableContract.resolve(legacyLoader, lightA, modelA);
        MediaLightDrawableContract.ResolvedMapping resolvedB =
                MediaLightDrawableContract.resolve(shiftedLoader, lightB, modelB);

        assertNotNull(firstA);
        assertNotNull(secondA);
        assertNotNull(resolvedB);
        assertEquals(MediaLightDrawableContract.Variant.LEGACY_N_O, firstA.variant);
        assertEquals(MediaLightDrawableContract.Variant.LEGACY_N_O, secondA.variant);
        assertEquals(MediaLightDrawableContract.Variant.SHIFTED_M_N, resolvedB.variant);
        assertSame(legacyLoader, secondA.shadowMethod.getDeclaringClass().getClassLoader());
        assertSame(shiftedLoader, resolvedB.shadowMethod.getDeclaringClass().getClassLoader());

        ChildFirstClassLoader unsupportedLoader =
                new ChildFirstClassLoader(MediaLightDrawableContractTest.class.getClassLoader());
        unsupportedLoader.reloadClass(FakeParams.class);
        Class<?> modelC = unsupportedLoader.reloadClass(WrongSubColorTypeModel.class);
        Class<?> lightC = unsupportedLoader.reloadClass(ShiftedMnLight.class);
        assertNull(MediaLightDrawableContract.resolve(unsupportedLoader, lightC, modelC));
        assertNull(MediaLightDrawableContract.resolve(unsupportedLoader, lightC, modelC));
    }
}
