package com.naivety.zhicolor.bridge.systemui.artwork;

import com.naivety.zhicolor.bridge.LyricAppearanceSettings;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArtworkBackgroundModePolicyTest {
    @Test
    public void systemModeAllowsAllSurfacesIncludingFullscreen() {
        ArtworkBackgroundModePolicy.Decision decision = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.SYSTEM, false, false, true);
        assertTrue(decision.allowFullscreenBackground());
        assertTrue(decision.allowForegroundSlot());
        assertTrue(decision.allowC16Immersive());
        assertTrue(decision.allowCard());
        assertFalse(decision.forceShapedForApple());
        assertEquals("native_full", decision.reason());
    }

    @Test
    public void systemShapedForbidsFullscreenBackgroundWhenShapedActive() {
        ArtworkBackgroundModePolicy.Decision activeDecision = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.SYSTEM_SHAPED, false, true, true);
        assertFalse(activeDecision.allowFullscreenBackground());
        assertTrue(activeDecision.allowForegroundSlot());
        assertTrue(activeDecision.allowC16Immersive());
        assertTrue(activeDecision.allowCard());
        assertFalse(activeDecision.forceShapedForApple());
        assertEquals("system_shaped_foreground_only", activeDecision.reason());

        // For non-takeover music apps where ZHIColor does not rewrite SystemUI background:
        ArtworkBackgroundModePolicy.Decision fallbackDecision = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.SYSTEM_SHAPED, false, false, true);
        assertTrue(fallbackDecision.allowFullscreenBackground());
        assertEquals("native_full", fallbackDecision.reason());
    }

    @Test
    public void appleModeForbidsFullscreenAndAlwaysRequestsShapedForegroundForActivePackage() {
        ArtworkBackgroundModePolicy.Decision activeImmersive = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.APPLE, true, false, true);
        assertFalse(activeImmersive.allowFullscreenBackground());
        assertTrue(activeImmersive.allowForegroundSlot());
        assertTrue(activeImmersive.allowC16Immersive());
        assertTrue(activeImmersive.allowCard());
        assertTrue(activeImmersive.forceShapedForApple());
        assertEquals("apple_backdrop_foreground_only", activeImmersive.reason());

        ArtworkBackgroundModePolicy.Decision coverOff = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.APPLE, true, false, false);
        assertFalse(coverOff.allowFullscreenBackground());
        assertTrue(coverOff.allowForegroundSlot());
        assertTrue(coverOff.forceShapedForApple());

        // If Apple backdrop isn't active for a non-takeover music app, dynamic cover gets full native range:
        ArtworkBackgroundModePolicy.Decision inactiveForPkg = ArtworkBackgroundModePolicy.decide(
                ArtworkBackgroundModePolicy.Mode.APPLE, false, false, true);
        assertTrue(inactiveForPkg.allowFullscreenBackground());
        assertFalse(inactiveForPkg.forceShapedForApple());
    }

    @Test
    public void mapsLyricAppearanceBackgroundChoicesAccurately() {
        assertEquals(ArtworkBackgroundModePolicy.Mode.SYSTEM,
                ArtworkBackgroundModePolicy.Mode.fromBackgroundChoice(LyricAppearanceSettings.SYSTEM));
        assertEquals(ArtworkBackgroundModePolicy.Mode.SYSTEM_SHAPED,
                ArtworkBackgroundModePolicy.Mode.fromBackgroundChoice(LyricAppearanceSettings.SYSTEM_SHAPED));
        assertEquals(ArtworkBackgroundModePolicy.Mode.APPLE,
                ArtworkBackgroundModePolicy.Mode.fromBackgroundChoice(LyricAppearanceSettings.APPLE));
    }
}
