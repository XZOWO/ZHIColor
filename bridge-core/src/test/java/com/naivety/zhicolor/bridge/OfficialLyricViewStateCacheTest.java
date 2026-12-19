package com.naivety.zhicolor.bridge;

import org.junit.Test;

import java.lang.reflect.Field;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public final class OfficialLyricViewStateCacheTest {

    private static final class LegacyViewStateP {
        @SuppressWarnings("unused") float a;
        @SuppressWarnings("unused") float b;
        final float c;
        @SuppressWarnings("unused") float d;
        @SuppressWarnings("unused") float e;
        @SuppressWarnings("unused") int f;
        int toStringCalls;

        LegacyViewStateP(float blurRadius) {
            this.c = blurRadius;
        }

        @Override
        public String toString() {
            toStringCalls++;
            return "ViewState(legacy blur=" + c + ")";
        }
    }

    private static final class ShiftedViewStateR {
        @SuppressWarnings("unused") float a;
        @SuppressWarnings("unused") float b;
        final float c;
        @SuppressWarnings("unused") float d;
        @SuppressWarnings("unused") float e;
        @SuppressWarnings("unused") int f;
        int toStringCalls;

        ShiftedViewStateR(float blurRadius) {
            this.c = blurRadius;
        }

        @Override
        public String toString() {
            toStringCalls++;
            return "ViewState(shifted blur=" + c + ")";
        }
    }

    private static final class UnobfuscatedViewState {
        final float currentBlurRadius;
        int toStringCalls;

        UnobfuscatedViewState(float blurRadius) {
            this.currentBlurRadius = blurRadius;
        }

        @Override
        public String toString() {
            toStringCalls++;
            return "ViewState(plain blur=" + currentBlurRadius + ")";
        }
    }

    private static final class WrongToStringViewState {
        @SuppressWarnings("unused") float a;
        @SuppressWarnings("unused") float b;
        @SuppressWarnings("unused") float c = 9f;
        @SuppressWarnings("unused") float d;
        @SuppressWarnings("unused") float e;
        @SuppressWarnings("unused") int f;
        int toStringCalls;

        @Override
        public String toString() {
            toStringCalls++;
            return "OtherTag(blur=9)";
        }
    }

    private static final class WrongFieldTypeViewState {
        @SuppressWarnings("unused") float a;
        @SuppressWarnings("unused") float b;
        @SuppressWarnings("unused") float c = 14f;
        @SuppressWarnings("unused") float d;
        @SuppressWarnings("unused") String e = "bad";
        @SuppressWarnings("unused") int f;
        int toStringCalls;

        @Override
        public String toString() {
            toStringCalls++;
            return "ViewState(badFieldTypes)";
        }
    }

    @Test
    public void resolvesAndCachesLegacyShiftedUnobfuscatedAndNegativeViewStatesWithoutRepeatedToString()
            throws Exception {
        ClassLoader loader = OfficialLyricViewStateCacheTest.class.getClassLoader();

        LegacyViewStateP legacy = new LegacyViewStateP(12.5f);
        for (int i = 0; i < 8; i++) {
            Field field = OfficialLyricViewportSupport.resolveViewStateBlurField(
                    LegacyViewStateP.class, legacy, loader);
            assertNotNull(field);
            assertEquals("c", field.getName());
            assertEquals(12.5f, field.getFloat(legacy), 0.0001f);
        }
        assertEquals(1, legacy.toStringCalls);

        ShiftedViewStateR shifted = new ShiftedViewStateR(18.25f);
        for (int i = 0; i < 8; i++) {
            Field field = OfficialLyricViewportSupport.resolveViewStateBlurField(
                    ShiftedViewStateR.class, shifted, loader);
            assertNotNull(field);
            assertEquals("c", field.getName());
            assertEquals(18.25f, field.getFloat(shifted), 0.0001f);
        }
        assertEquals(1, shifted.toStringCalls);

        UnobfuscatedViewState plain = new UnobfuscatedViewState(6.75f);
        for (int i = 0; i < 6; i++) {
            Field field = OfficialLyricViewportSupport.resolveViewStateBlurField(
                    UnobfuscatedViewState.class, plain, loader);
            assertNotNull(field);
            assertEquals("currentBlurRadius", field.getName());
            assertEquals(6.75f, field.getFloat(plain), 0.0001f);
        }
        assertEquals(1, plain.toStringCalls);

        WrongToStringViewState wrongTag = new WrongToStringViewState();
        for (int i = 0; i < 5; i++) {
            assertNull(OfficialLyricViewportSupport.resolveViewStateBlurField(
                    WrongToStringViewState.class, wrongTag, loader));
        }
        assertEquals(1, wrongTag.toStringCalls);

        WrongFieldTypeViewState wrongTypes = new WrongFieldTypeViewState();
        for (int i = 0; i < 5; i++) {
            assertNull(OfficialLyricViewportSupport.resolveViewStateBlurField(
                    WrongFieldTypeViewState.class, wrongTypes, loader));
        }
        assertEquals(1, wrongTypes.toStringCalls);

        ClassLoader foreignLoader = new ClassLoader(loader) {};
        LegacyViewStateP foreignProbe = new LegacyViewStateP(20f);
        assertNull(OfficialLyricViewportSupport.resolveViewStateBlurField(
                LegacyViewStateP.class, foreignProbe, foreignLoader));
        assertEquals(0, foreignProbe.toStringCalls);
    }
}
