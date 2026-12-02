package com.naivety.zhicolor.bridge.systemui.artwork;

import com.naivety.zhicolor.artwork.contract.ArtworkContract;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArtworkDisplaySettingsTest {
    private static final String COMPONENT = "com.naivety.zhicolor/com.naivety.zhicolor.artwork.DynamicArtworkService";
    private static final String SIGNER = "a".repeat(64);

    @Test
    public void defaultsAreOffWithBothSurfacesAndNoKeepAwake() {
        ArtworkDisplaySettings settings = ArtworkDisplaySettings.defaults();
        assertFalse(settings.enabled());
        assertFalse(settings.selected());
        assertFalse(settings.active());
        assertTrue(settings.cardEnabled());
        assertTrue(settings.immersiveEnabled());
        assertFalse(settings.keepAwake());
        assertTrue(settings.excludedPackages().isEmpty());
        assertTrue(settings.allowedDefaultPackages().isEmpty());
        assertSame(ArtworkPlaybackConfig.DISABLED, settings.playback());
    }

    @Test
    public void activeNeedsSwitchProviderAndAtLeastOneSurface() {
        ArtworkDisplaySettings selected = ArtworkDisplaySettings.defaults().withSelection(COMPONENT, SIGNER);
        assertTrue(selected.selected());
        assertFalse(selected.active());
        assertTrue(selected.withEnabled(true).active());
        assertTrue(selected.withEnabled(true).withCard(false).active());
        assertFalse(selected.withEnabled(true).withCard(false).withImmersive(false).active());
        assertFalse(ArtworkDisplaySettings.defaults().withEnabled(true).active());
        ArtworkPlaybackConfig playback = selected.withEnabled(true).withCard(false).withKeepAwake(true).withRevision(7).playback();
        assertTrue(playback.enabled());
        assertFalse(playback.localFixture());
        assertFalse(playback.cardEnabled());
        assertTrue(playback.immersiveEnabled());
        assertTrue(playback.keepAwake());
        assertEquals(7, playback.revision());
        assertEquals(SIGNER, playback.signer());
    }

    @Test
    public void storedValuesAndPackageExclusionsRoundTrip() {
        ArtworkDisplaySettings settings = ArtworkDisplaySettings.defaults()
                .withSelection(COMPONENT, SIGNER + ":" + "b".repeat(64))
                .withEnabled(true)
                .withImmersive(false)
                .withKeepAwake(true)
                .withRevision(42)
                .withPackageExcluded("com.custom.audio", true)
                .withPackageExcluded("com.ximalaya.ting.android", false);
        assertTrue(settings.isPackageExcluded("com.custom.audio"));
        assertFalse(settings.isPackageExcluded("com.ximalaya.ting.android"));
        ArtworkDisplaySettings decoded = ArtworkDisplaySettings.fromMap(settings.toMap());
        assertEquals(settings, decoded);
        assertEquals(Set.of("com.custom.audio"), decoded.excludedPackages());
        assertEquals(Set.of("com.ximalaya.ting.android"), decoded.allowedDefaultPackages());
    }

    @Test
    public void damagedStorageCanOnlyTurnTheDisplayOffNeverRedirectIt() {
        Map<String, Object> values = new HashMap<>(ArtworkDisplaySettings.defaults()
                .withSelection(COMPONENT, SIGNER)
                .withEnabled(true)
                .toMap());
        values.put(ArtworkDisplaySettings.KEY_SIGNER, "not-a-signer");
        ArtworkDisplaySettings broken = ArtworkDisplaySettings.fromMap(values);
        assertEquals("", broken.component());
        assertFalse(broken.active());

        values.put(ArtworkDisplaySettings.KEY_SIGNER, SIGNER);
        values.put(ArtworkDisplaySettings.KEY_COMPONENT, "../evil");
        assertFalse(ArtworkDisplaySettings.fromMap(values).selected());

        values.put(ArtworkDisplaySettings.KEY_COMPONENT, COMPONENT);
        values.put(ArtworkDisplaySettings.KEY_ENABLED, "true");
        values.put(ArtworkDisplaySettings.KEY_REVISION, 5);
        values.put(ArtworkDisplaySettings.KEY_EXCLUDED_PACKAGES, "{not-valid-json");
        ArtworkDisplaySettings mistyped = ArtworkDisplaySettings.fromMap(values);
        assertFalse(mistyped.enabled());
        assertEquals(0, mistyped.revision());
        assertTrue(mistyped.excludedPackages().isEmpty());

        values.put(ArtworkDisplaySettings.KEY_ENABLED, true);
        values.put(ArtworkDisplaySettings.KEY_PROTOCOL, ArtworkContract.MAJOR + 1);
        assertFalse(ArtworkDisplaySettings.fromMap(values).active());
        assertEquals(ArtworkDisplaySettings.defaults(), ArtworkDisplaySettings.fromMap(null));
    }

    @Test
    public void choosingAProviderRecordsTheCurrentProtocol() {
        Map<String, Object> values = new HashMap<>(ArtworkDisplaySettings.defaults().toMap());
        values.put(ArtworkDisplaySettings.KEY_PROTOCOL, ArtworkContract.MAJOR + 1);
        ArtworkDisplaySettings old = ArtworkDisplaySettings.fromMap(values);
        assertEquals(ArtworkContract.MAJOR, old.withSelection(COMPONENT, SIGNER).protocolMajor());
    }

    @Test
    public void providerRejectionsKeepTheirNamesForSettings() {
        assertEquals("provider_mode_mismatch", ArtworkProviderClient.failureReason(new SecurityException("provider_mode_mismatch")));
        assertEquals("artwork_caller_denied", ArtworkProviderClient.failureReason(new SecurityException("artwork_caller_denied")));
        assertEquals("provider_or_asset_failed", ArtworkProviderClient.failureReason(new SecurityException("anything else")));
        assertEquals("provider_or_asset_failed", ArtworkProviderClient.failureReason(new java.io.IOException("provider_mode_mismatch")));
    }

    @Test
    public void presentationAndExclusionChangesKeepTheDecoderSession() {
        ArtworkPlaybackConfig base = new ArtworkPlaybackConfig(
                true, null, SIGNER, 1, false, false, true, true, 30, Set.of(), Set.of());
        ArtworkPlaybackConfig modified = base.withExclusions(Set.of("com.example.radio"), Set.of());
        assertTrue(base.sameSession(modified));
        assertTrue(modified.isPackageExcluded("com.example.radio"));
        assertFalse(base.sameSession(new ArtworkPlaybackConfig(true, null, "b".repeat(64), 2, false, false, true, true)));
        assertFalse(base.sameSession(ArtworkPlaybackConfig.DISABLED));
        assertFalse(ArtworkPlaybackConfig.DISABLED.sameSession(base));
    }

    @Test
    public void frameRateDefaultsToOriginalAndIsClampedAndCarried() {
        ArtworkDisplaySettings defaults = ArtworkDisplaySettings.defaults();
        assertEquals(ArtworkDisplaySettings.FRAME_RATE_UNLIMITED, defaults.frameRateLimit());
        assertEquals(10, defaults.withFrameRateLimit(3).frameRateLimit());
        assertEquals(30, defaults.withFrameRateLimit(60).frameRateLimit());
        ArtworkDisplaySettings capped = defaults.withSelection(COMPONENT, SIGNER).withEnabled(true).withFrameRateLimit(15);
        assertEquals(capped, ArtworkDisplaySettings.fromMap(capped.toMap()));
        assertEquals(15, capped.playback().frameRateLimit());
        assertTrue(capped.playback().frameRateLimited());
        assertFalse(capped.withFrameRateLimit(30).playback().frameRateLimited());
    }
}
