package com.naivety.zhicolor.bridge;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class MediaControlGlowSynchronizerTest {
    private static final class FakeMultiLightModel {
        final int b;
        final int c;
        final Integer d;

        FakeMultiLightModel(int type, int color, Integer subColor) {
            this.b = type;
            this.c = color;
            this.d = subColor;
        }
    }

    private static final class FakeShaderParams {
        final float[] i = new float[16];
        final float[] n = new float[20];

        FakeShaderParams() {
            i[0] = 0.24f;
            i[5] = 94.0f;
            n[6] = -2.6f;
            n[18] = 0.0f;
        }

        @SuppressWarnings("unused")
        void e(String arrayName, int index, float value) {
            if ("u_shadowArray".equals(arrayName)) {
                i[index] = value;
            } else if ("u_edgeArray".equals(arrayName)) {
                n[index] = value;
            }
        }
    }

    private static final class FakeMultiLightDrawable {
        String b;
        final FakeShaderParams e = new FakeShaderParams();
        int rippleColor;
        int invalidations;

        void n(FakeMultiLightModel model) {
            if (model == null) {
                return;
            }
            setRgb("u_shadowArray", 11, model.c);
            setRgb("u_shadowArray", 2, model.d != null ? model.d.intValue() : -1);
            e.i[0] = 0.20f;
            e.i[5] = 80.0f;
        }

        void o(FakeMultiLightModel model) {
            if (model == null) {
                return;
            }
            setRgb("u_edgeArray", 0, model.c);
            setRgb("u_edgeArray", 3, model.d != null ? model.d.intValue() : -1);
            e.n[6] = 2.0f;
        }

        void p(FakeMultiLightModel model) {
            if (model != null) {
                rippleColor = model.c;
            }
        }

        @SuppressWarnings("unused")
        void invalidateSelf() {
            invalidations++;
        }

        private void setRgb(String arrayName, int startIndex, int argb) {
            e.e(arrayName, startIndex, ((argb >>> 16) & 0xFF) / 255.0f);
            e.e(arrayName, startIndex + 1, ((argb >>> 8) & 0xFF) / 255.0f);
            e.e(arrayName, startIndex + 2, (argb & 0xFF) / 255.0f);
        }
    }

    private static final class FakeMediaBackGroundView {
        final FakeMultiLightDrawable F = new FakeMultiLightDrawable();

        void setName(String name) {
            F.b = name;
        }
    }

    private static final class FakeSeekBar {
        int lastColor;

        void setConicLightColor(int color) {
            lastColor = color;
        }
    }

    private static void assertRgbEquals(float[] array, int startIndex, int expectedArgb) {
        assertEquals(((expectedArgb >>> 16) & 0xFF) / 255.0f, array[startIndex], 0.001f);
        assertEquals(((expectedArgb >>> 8) & 0xFF) / 255.0f, array[startIndex + 1], 0.001f);
        assertEquals((expectedArgb & 0xFF) / 255.0f, array[startIndex + 2], 0.001f);
    }

    @Test
    public void overridesAndRestoresShaderColorsWhilePreservingGeometryPauseAndOtherCards() {
        MediaControlGlowSynchronizer sync = new MediaControlGlowSynchronizer();

        FakeMediaBackGroundView notificationBg = new FakeMediaBackGroundView();
        FakeSeekBar notificationSeekBar = new FakeSeekBar();
        sync.bindSeekBarForTesting(notificationSeekBar, notificationBg);
        notificationBg.setName("MP_Notification");
        sync.onBackgroundViewName(notificationBg, "MP_Notification");

        FakeMediaBackGroundView statusBarBg = new FakeMediaBackGroundView();
        FakeSeekBar statusBarSeekBar = new FakeSeekBar();
        sync.bindSeekBarForTesting(statusBarSeekBar, statusBarBg);
        statusBarBg.setName("MP_StatusBar");
        sync.onBackgroundViewName(statusBarBg, "MP_StatusBar");

        int nativeOutline = 0xFF112233;
        int nativeOutlineSub = 0xFF223344;
        int nativeShadow = 0xFF445566;
        int statusNativeShadow = 0xFF778899;

        FakeMultiLightModel notifOutline = new FakeMultiLightModel(1, nativeOutline, nativeOutlineSub);
        FakeMultiLightModel notifShadow = new FakeMultiLightModel(2, nativeShadow, null);
        FakeMultiLightModel notifRipple = new FakeMultiLightModel(3, -1, null);
        FakeMultiLightModel statusShadow = new FakeMultiLightModel(2, statusNativeShadow, null);

        // Initial OEM calls set shader arrays and custom card geometry.
        notificationBg.F.o(notifOutline);
        sync.onLightModelApplied(notificationBg.F, notifOutline, 1);
        notificationBg.F.n(notifShadow);
        sync.onLightModelApplied(notificationBg.F, notifShadow, 2);
        notificationBg.F.p(notifRipple);
        sync.onLightModelApplied(notificationBg.F, notifRipple, 3);

        statusBarBg.F.n(statusShadow);
        sync.onLightModelApplied(statusBarBg.F, statusShadow, 2);

        int notifSeekInitial = sync.onSeekBarConicLightUpdating(notificationSeekBar, 0xFF123456);
        notificationSeekBar.setConicLightColor(notifSeekInitial);
        int statusSeekInitial = sync.onSeekBarConicLightUpdating(statusBarSeekBar, 0xFF654321);
        statusBarSeekBar.setConicLightColor(statusSeekInitial);

        assertRgbEquals(notificationBg.F.e.n, 0, nativeOutline);
        assertRgbEquals(notificationBg.F.e.n, 3, nativeOutlineSub);
        assertRgbEquals(notificationBg.F.e.i, 11, nativeShadow);
        assertRgbEquals(notificationBg.F.e.i, 2, -1);
        assertEquals(0.20f, notificationBg.F.e.i[0], 0.0001f);
        assertEquals(80.0f, notificationBg.F.e.i[5], 0.0001f);
        assertEquals(2.0f, notificationBg.F.e.n[6], 0.0001f);

        // Activate Apple backdrop glow color -> updates shader color slots without altering geometry.
        int appleGlow = 0xFFFF66AA;
        sync.sync(appleGlow);

        assertRgbEquals(notificationBg.F.e.n, 0, appleGlow);
        assertRgbEquals(notificationBg.F.e.n, 3, appleGlow);
        assertRgbEquals(notificationBg.F.e.i, 11, appleGlow);
        assertRgbEquals(notificationBg.F.e.i, 2, -1);
        assertEquals(0.20f, notificationBg.F.e.i[0], 0.0001f);
        assertEquals(80.0f, notificationBg.F.e.i[5], 0.0001f);
        assertEquals(2.0f, notificationBg.F.e.n[6], 0.0001f);
        assertEquals(-1, notificationBg.F.rippleColor);
        assertEquals(appleGlow, notificationSeekBar.lastColor);

        // StatusBar card and seekbar remain untouched.
        assertRgbEquals(statusBarBg.F.e.i, 11, statusNativeShadow);
        assertEquals(0xFF654321, statusBarSeekBar.lastColor);

        // Paused state passes null models -> deactivates layer so future sync doesn't touch paused layers.
        notificationBg.F.o(null);
        sync.onLightModelApplied(notificationBg.F, null, 1);
        notificationBg.F.n(null);
        sync.onLightModelApplied(notificationBg.F, null, 2);

        int prevInvalidations = notificationBg.F.invalidations;
        int nextGlow = 0xFF33DD99;
        sync.sync(nextGlow);
        assertEquals(prevInvalidations, notificationBg.F.invalidations);
        assertRgbEquals(notificationBg.F.e.i, 11, appleGlow);
        assertEquals(nextGlow, notificationSeekBar.lastColor);

        // Resume active playback on notification card, verify native restore via sync(0).
        int newNativeOutline = 0xFF0A141E;
        int newNativeShadow = 0xFF283C50;
        notificationBg.F.o(new FakeMultiLightModel(1, newNativeOutline, Integer.valueOf(nativeOutlineSub)));
        sync.onLightModelApplied(
                notificationBg.F,
                new FakeMultiLightModel(1, newNativeOutline, Integer.valueOf(nativeOutlineSub)),
                1);
        notificationBg.F.n(new FakeMultiLightModel(2, newNativeShadow, Integer.valueOf(newNativeShadow)));
        sync.onLightModelApplied(
                notificationBg.F,
                new FakeMultiLightModel(2, newNativeShadow, Integer.valueOf(newNativeShadow)),
                2);
        assertRgbEquals(notificationBg.F.e.n, 0, nextGlow);
        assertRgbEquals(notificationBg.F.e.i, 11, nextGlow);
        assertRgbEquals(notificationBg.F.e.i, 2, nextGlow);

        int intercepted = sync.onSeekBarConicLightUpdating(notificationSeekBar, 0xFFABCDEF);
        notificationSeekBar.setConicLightColor(intercepted);
        assertEquals(nextGlow, notificationSeekBar.lastColor);

        sync.sync(0);
        assertRgbEquals(notificationBg.F.e.n, 0, newNativeOutline);
        assertRgbEquals(notificationBg.F.e.n, 3, nativeOutlineSub);
        assertRgbEquals(notificationBg.F.e.i, 11, newNativeShadow);
        assertRgbEquals(notificationBg.F.e.i, 2, newNativeShadow);
        assertEquals(0xFFABCDEF, notificationSeekBar.lastColor);

        sync.reset();
        assertEquals(0, sync.activeGlowColor());
    }

    private static final class InvalidModelWithPrimitiveSubColor {
        final int b = 1;
        final int c = 0xFF112233;
        final int d = 0xFF445566;
    }

    private static final class ShiftedMultiLightDrawable {
        String b;
        final FakeShaderParams e = new FakeShaderParams();
        int rippleColor;

        void m(FakeMultiLightModel model) {
            if (model == null) {
                return;
            }
            setRgb("u_shadowArray", 11, model.c);
            setRgb("u_shadowArray", 2, model.d != null ? model.d.intValue() : -1);
            e.i[0] = 0.20f;
            e.i[5] = 80.0f;
        }

        void n(FakeMultiLightModel model) {
            if (model == null) {
                return;
            }
            setRgb("u_edgeArray", 0, model.c);
            setRgb("u_edgeArray", 3, model.d != null ? model.d.intValue() : -1);
            e.n[6] = 2.0f;
        }

        void o(FakeMultiLightModel model) {
            if (model != null) {
                rippleColor = model.c;
            }
        }

        private void setRgb(String arrayName, int startIndex, int argb) {
            e.e(arrayName, startIndex, ((argb >>> 16) & 0xFF) / 255.0f);
            e.e(arrayName, startIndex + 1, ((argb >>> 8) & 0xFF) / 255.0f);
            e.e(arrayName, startIndex + 2, (argb & 0xFF) / 255.0f);
        }
    }

    private static final class ShiftedMediaBackGroundView {
        final ShiftedMultiLightDrawable F = new ShiftedMultiLightDrawable();
    }

    @Test
    public void shiftedPluginTrackSwitchKeepsOutlineActiveAndRejectsInvalidOrMismatchedModels() {
        MediaControlGlowSynchronizer sync = new MediaControlGlowSynchronizer();
        ShiftedMediaBackGroundView bg = new ShiftedMediaBackGroundView();
        bg.F.b = "MP_Notification";
        sync.onBackgroundViewName(bg, "MP_Notification");

        int nativeOutline = 0xFF102030;
        int nativeOutlineSub = 0xFF203040;
        int nativeShadow = 0xFF506070;

        FakeMultiLightModel outlineModel = new FakeMultiLightModel(1, nativeOutline, nativeOutlineSub);
        FakeMultiLightModel shadowModel = new FakeMultiLightModel(2, nativeShadow, null);
        FakeMultiLightModel spreadModel = new FakeMultiLightModel(3, 0xFF010203, null);

        // Simulate shifted c790ed31c412 plugin: m(shadow), n(outline), and unhooked o(null)/o(spread).
        bg.F.m(shadowModel);
        sync.onLightModelApplied(bg.F, shadowModel, 2);
        bg.F.n(outlineModel);
        sync.onLightModelApplied(bg.F, outlineModel, 1);
        bg.F.o(null);
        bg.F.o(spreadModel);

        // Mismatched fallbackType (type=3 with fallbackType=1) and invalid field layout (int d) are ignored.
        sync.onLightModelApplied(bg.F, spreadModel, 1);
        sync.onLightModelApplied(bg.F, new InvalidModelWithPrimitiveSubColor(), 1);

        int glowOne = 0xFFFF4488;
        sync.sync(glowOne);
        assertRgbEquals(bg.F.e.n, 0, glowOne);
        assertRgbEquals(bg.F.e.n, 3, glowOne);
        assertRgbEquals(bg.F.e.i, 11, glowOne);

        int glowTwo = 0xFF22CCAA;
        sync.sync(glowTwo);
        assertRgbEquals(bg.F.e.n, 0, glowTwo);
        assertRgbEquals(bg.F.e.n, 3, glowTwo);
        assertRgbEquals(bg.F.e.i, 11, glowTwo);

        // Explicit n(null) and m(null) deactivate both layers cleanly.
        bg.F.n(null);
        sync.onLightModelApplied(bg.F, null, 1);
        bg.F.m(null);
        sync.onLightModelApplied(bg.F, null, 2);

        int glowThree = 0xFF99AA11;
        sync.sync(glowThree);
        assertRgbEquals(bg.F.e.n, 0, glowTwo);
        assertRgbEquals(bg.F.e.i, 11, glowTwo);

        // Next track re-applies models and sync(0) restores native colors.
        int nextOutline = 0xFF334455;
        int nextShadow = 0xFF667788;
        FakeMultiLightModel nextOutlineModel = new FakeMultiLightModel(1, nextOutline, nativeOutlineSub);
        FakeMultiLightModel nextShadowModel = new FakeMultiLightModel(2, nextShadow, nextShadow);
        bg.F.n(nextOutlineModel);
        sync.onLightModelApplied(bg.F, nextOutlineModel, 1);
        bg.F.m(nextShadowModel);
        sync.onLightModelApplied(bg.F, nextShadowModel, 2);
        assertRgbEquals(bg.F.e.n, 0, glowThree);
        assertRgbEquals(bg.F.e.i, 11, glowThree);

        sync.sync(0);
        assertRgbEquals(bg.F.e.n, 0, nextOutline);
        assertRgbEquals(bg.F.e.n, 3, nativeOutlineSub);
        assertRgbEquals(bg.F.e.i, 11, nextShadow);
        assertRgbEquals(bg.F.e.i, 2, nextShadow);
    }
}
