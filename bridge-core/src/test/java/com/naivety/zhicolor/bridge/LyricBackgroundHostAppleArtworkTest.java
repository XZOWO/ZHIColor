package com.naivety.zhicolor.bridge;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkBackgroundModePolicy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class LyricBackgroundHostAppleArtworkTest {
    private static LyricAppearanceSettings appearanceForChoice(int backgroundChoice) {
        PreferenceTestContext context = new PreferenceTestContext();
        SharedPreferences controls = BridgeSettings.controls(context);
        LyricAppearanceSettings.saveChoice(controls, LyricAppearanceSettings.BACKGROUND, backgroundChoice);
        return LyricAppearanceSettings.load(context);
    }

    @Test
    public void appleModeAlwaysForcesShapedForegroundRegardlessOfDynamicCoverForEligiblePlayer() {
        final boolean[] coverNeeded = { false };
        LyricBackgroundHost host = new LyricBackgroundHost(new LyricBackgroundHost.Runtime() {
            @Override public boolean active() { return true; }
            @Override public boolean mediaPlaying() { return true; }
            @Override public MediaController controller() { return null; }
            @Override public boolean bridgeEnabled() { return true; }
            @Override public boolean packageActive(String packageName) {
                return "com.apple.android.music".equals(packageName);
            }
            @Override public boolean appleForegroundCoverNeeded(String packageName) {
                return coverNeeded[0];
            }
        });

        host.setAppearanceForTesting(appearanceForChoice(LyricAppearanceSettings.APPLE));

        assertEquals(LyricAppearanceSettings.APPLE, host.backgroundChoice());
        assertTrue(host.isAppleBackdropActiveFor("com.apple.android.music"));
        assertFalse(host.isSystemShapedActiveFor("com.apple.android.music"));
        // Dynamic cover OFF -> Apple STILL uses shaped FlowLight cover mode over Apple backdrop
        assertTrue(host.forcesShapedForPackage("com.apple.android.music"));
        // Inactive package keeps native mode and backdrop
        assertFalse(host.forcesShapedForPackage("com.ximalaya.ting.android"));

        ArtworkBackgroundModePolicy.Decision coverOffDecision = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.fromBackgroundChoice(host.backgroundChoice()),
                host.isAppleBackdropActiveFor("com.apple.android.music"),
                host.isSystemShapedActiveFor("com.apple.android.music"),
                false);
        assertFalse(coverOffDecision.allowFullscreenBackground());
        assertTrue(coverOffDecision.allowForegroundSlot());
        assertTrue(coverOffDecision.forceShapedForApple());

        // Dynamic cover ON -> Apple keeps shaped FlowLight and foreground dual slot cleanly
        coverNeeded[0] = true;
        assertTrue(host.forcesShapedForPackage("com.apple.android.music"));
        assertFalse(host.forcesShapedForPackage("com.ximalaya.ting.android"));

        ArtworkBackgroundModePolicy.Decision decision = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.fromBackgroundChoice(host.backgroundChoice()),
                host.isAppleBackdropActiveFor("com.apple.android.music"),
                host.isSystemShapedActiveFor("com.apple.android.music"),
                true);
        assertFalse(decision.allowFullscreenBackground());
        assertTrue(decision.allowForegroundSlot());
        assertTrue(decision.forceShapedForApple());
    }

    @Test
    public void systemAndSystemShapedModesKeepExpectedSurfacePolicies() {
        LyricBackgroundHost host = new LyricBackgroundHost(new LyricBackgroundHost.Runtime() {
            @Override public boolean active() { return true; }
            @Override public boolean mediaPlaying() { return false; }
            @Override public MediaController controller() { return null; }
            @Override public boolean bridgeEnabled() { return true; }
            @Override public boolean packageActive(String packageName) { return true; }
            @Override public boolean appleForegroundCoverNeeded(String packageName) { return true; }
        });

        host.setAppearanceForTesting(appearanceForChoice(LyricAppearanceSettings.SYSTEM));
        assertFalse(host.forcesShapedForPackage("com.netease.cloudmusic"));
        ArtworkBackgroundModePolicy.Decision systemDecision = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.fromBackgroundChoice(host.backgroundChoice()),
                host.isAppleBackdropActiveFor("com.netease.cloudmusic"),
                host.isSystemShapedActiveFor("com.netease.cloudmusic"),
                true);
        assertTrue(systemDecision.allowFullscreenBackground());
        assertTrue(systemDecision.allowForegroundSlot());

        host.setAppearanceForTesting(appearanceForChoice(LyricAppearanceSettings.SYSTEM_SHAPED));
        assertTrue(host.forcesShapedForPackage("com.netease.cloudmusic"));
        ArtworkBackgroundModePolicy.Decision shapedDecision = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.fromBackgroundChoice(host.backgroundChoice()),
                host.isAppleBackdropActiveFor("com.netease.cloudmusic"),
                host.isSystemShapedActiveFor("com.netease.cloudmusic"),
                true);
        assertFalse(shapedDecision.allowFullscreenBackground());
        assertTrue(shapedDecision.allowForegroundSlot());
        assertFalse(shapedDecision.forceShapedForApple());
    }

    @Test
    public void foregroundWrapperDrawsOverlayAboveWrappedAndUnwrapsCleanly() {
        List<String> draws = new ArrayList<>();
        boolean[] opaque = { false };
        TraceDrawable nativeFg = new TraceDrawable("wrapped", draws);
        TraceDrawable overlay = new TraceDrawable("overlay", draws);

        InspectableForegroundWrapper wrapper = new InspectableForegroundWrapper(
                nativeFg, overlay, () -> opaque[0]);
        assertSame(nativeFg, wrapper.wrapped());

        // Crossfade phase: wrapped native drawable renders first, overlay renders above it
        wrapper.draw(null);
        assertEquals(List.of("wrapped", "overlay"), draws);

        // Opaque phase: native foreground draw is skipped while overlay renders alone
        draws.clear();
        opaque[0] = true;
        wrapper.draw(null);
        assertEquals(List.of("overlay"), draws);

        // Wrapped invalidations are suppressed once overlay is opaque, while overlay invalidations forward
        wrapper.invalidateDrawable(nativeFg);
        assertEquals(0, wrapper.invalidations);
        wrapper.invalidateDrawable(overlay);
        assertEquals(1, wrapper.invalidations);

        opaque[0] = false;
        wrapper.invalidateDrawable(nativeFg);
        assertEquals(2, wrapper.invalidations);

        // Wrapping an already wrapped foreground unwraps instead of nesting
        LyricBackgroundHost.BackdropForegroundDrawable rewrapped =
                new LyricBackgroundHost.BackdropForegroundDrawable(wrapper, overlay, () -> false);
        assertSame(nativeFg, rewrapped.wrapped());
        assertNull(wrapper.wrapped());

        // Detached wrapper drops wrapped reference and ignores subsequent invalidations
        assertSame(nativeFg, rewrapped.detachWrapped());
        assertNull(rewrapped.wrapped());
        wrapper.invalidateDrawable(overlay);
        assertEquals(2, wrapper.invalidations);
    }

    @Test
    public void opaqueOverlayDetectsAnimatingFlowDrawableAndTogglesNativeRenderer() {
        List<String> draws = new ArrayList<>();
        boolean[] opaque = { true };
        int[] rePauseRequests = { 0 };
        FakeFlowDrawable flowDrawable = new FakeFlowDrawable("wrapped", draws);
        TraceDrawable overlay = new TraceDrawable("overlay", draws);

        LyricBackgroundHost.BackdropForegroundDrawable wrapper =
                new LyricBackgroundHost.BackdropForegroundDrawable(
                        flowDrawable,
                        overlay,
                        () -> opaque[0],
                        () -> rePauseRequests[0]++);

        assertTrue(LyricBackgroundHost.isWrappedDrawableAnimating(flowDrawable));
        wrapper.draw(null);
        assertEquals(1, rePauseRequests[0]);
        assertEquals(List.of("overlay"), draws);

        FakeNativeRenderer renderer = new FakeNativeRenderer(flowDrawable);
        assertTrue(LyricBackgroundHost.setRendererAnimation(renderer, false));
        assertEquals(Boolean.FALSE, renderer.lastStart);
        assertFalse(LyricBackgroundHost.isWrappedDrawableAnimating(flowDrawable));

        wrapper.draw(null);
        assertEquals(1, rePauseRequests[0]);

        assertTrue(LyricBackgroundHost.setRendererAnimation(renderer, true));
        assertEquals(Boolean.TRUE, renderer.lastStart);
        assertTrue(LyricBackgroundHost.isWrappedDrawableAnimating(flowDrawable));
    }

    private static final class FakeFlowDrawable extends TraceDrawable {
        @SuppressWarnings("unused")
        private java.lang.ref.WeakReference<Object> h = new java.lang.ref.WeakReference<>(new Object());

        FakeFlowDrawable(String tag, List<String> log) {
            super(tag, log);
        }
    }

    private static final class FakeNativeRenderer {
        private final FakeFlowDrawable drawable;
        Boolean lastStart;

        FakeNativeRenderer(FakeFlowDrawable drawable) {
            this.drawable = drawable;
        }

        @SuppressWarnings("unused")
        public void f(boolean start) {
            lastStart = start;
            drawable.h = start ? new java.lang.ref.WeakReference<>(new Object()) : null;
        }
    }

    private static class TraceDrawable extends Drawable {
        private final String tag;
        private final List<String> log;

        TraceDrawable(String tag, List<String> log) {
            this.tag = tag;
            this.log = log;
        }

        @Override public void draw(Canvas canvas) { log.add(tag); }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class InspectableForegroundWrapper extends LyricBackgroundHost.BackdropForegroundDrawable {
        int invalidations;

        InspectableForegroundWrapper(
                Drawable wrapped,
                Drawable overlay,
                java.util.function.BooleanSupplier overlayOpaque) {
            super(wrapped, overlay, overlayOpaque);
        }

        @Override public void invalidateSelf() {
            invalidations++;
            super.invalidateSelf();
        }
    }

    @Test
    public void shouldRetryMetadataRetriesWhenPlaceholderArtMarkedMissing() {
        LyricBackgroundHost.MediaFrame placeholder = new LyricBackgroundHost.MediaFrame();
        placeholder.art = null;
        placeholder.artMissing = true;

        org.junit.Assert.assertTrue(LyricBackgroundHost.shouldRetryMetadata(null, 0, 0L, 100L));
        org.junit.Assert.assertFalse(LyricBackgroundHost.shouldRetryMetadata(true, true, 0, 1000L, 2000L));
        org.junit.Assert.assertTrue(LyricBackgroundHost.shouldRetryMetadata(false, true, 0, 1000L, 2600L));
        org.junit.Assert.assertFalse(LyricBackgroundHost.shouldRetryMetadata(false, true, 5, 1000L, 5000L));
        org.junit.Assert.assertFalse(LyricBackgroundHost.shouldRetryMetadata(false, false, 0, 1000L, 5000L));
    }

    @Test
    public void activeAppleGlowColorGatesOnEnabledAndSurface() {
        int glow = 0xFFFF8844;
        org.junit.Assert.assertEquals(glow, LyricBackgroundHost.activeAppleGlowColor(true, true, glow));
        org.junit.Assert.assertEquals(0, LyricBackgroundHost.activeAppleGlowColor(false, true, glow));
        org.junit.Assert.assertEquals(0, LyricBackgroundHost.activeAppleGlowColor(true, false, glow));
    }

    @Test
    public void staticAodReadyOverlaySkipsNativeForegroundOnFirstDraw() {
        List<String> draws = new ArrayList<>();
        TraceDrawable nativeFg = new TraceDrawable("wrapped", draws);
        TraceDrawable overlay = new TraceDrawable("overlay", draws);
        InspectableForegroundWrapper wrapper = new InspectableForegroundWrapper(
                nativeFg, overlay, () -> true);
        wrapper.draw(null);
        assertEquals(List.of("overlay"), draws);
        wrapper.invalidateDrawable(nativeFg);
        assertEquals(0, wrapper.invalidations);
        wrapper.invalidateDrawable(overlay);
        assertEquals(1, wrapper.invalidations);
    }
}
