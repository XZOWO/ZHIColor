package com.naivety.zhicolor.bridge;

import android.content.SharedPreferences;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Regression tests for new media/background/waiting-dots switches and cold-start isolation. */
public final class BridgeGateRegressionTest {
    @After
    public void tearDownRuntime() {
        ZhiBridgeRuntime.setStateForTesting(false, false, false, false, Collections.emptySet());
    }

    @Test
    public void inactiveAppearanceLeavesEveryRuntimeFeatureOff() {
        LyricAppearanceSettings inactive = LyricAppearanceSettings.inactive();
        assertEquals(LyricAppearanceSettings.SYSTEM, inactive.background);
        assertFalse(inactive.appleBackground);
        assertFalse(inactive.systemShapedArtwork);
        assertFalse(inactive.backgroundAnimation);
        assertFalse(inactive.cardGlowSync);
        assertFalse(inactive.adaptiveTextColor);
        assertFalse(inactive.systemMediaWhitelist);
        assertFalse(inactive.aodMediaSupport);
        assertFalse(inactive.emptyTitleFallback);
        assertFalse(inactive.anyBackgroundEnabled());
    }

    @Test
    public void newMediaAndBackgroundSubSwitchesDefaultOnAndSurviveBackup() {
        PreferenceTestContext context = new PreferenceTestContext();
        LyricAppearanceSettings defaults = LyricAppearanceSettings.load(context);
        assertTrue(defaults.cardGlowSync);
        assertTrue(defaults.adaptiveTextColor);
        assertTrue(defaults.systemMediaWhitelist);
        assertTrue(defaults.aodMediaSupport);
        assertTrue(defaults.emptyTitleFallback);

        SharedPreferences controls = BridgeSettings.controls(context);
        controls.edit()
                .putBoolean(LyricAppearanceSettings.CARD_GLOW_SYNC, false)
                .putBoolean(LyricAppearanceSettings.ADAPTIVE_TEXT_COLOR, false)
                .putBoolean(LyricAppearanceSettings.SYSTEM_MEDIA_WHITELIST, false)
                .putBoolean(LyricAppearanceSettings.AOD_MEDIA_SUPPORT, false)
                .putBoolean(LyricAppearanceSettings.EMPTY_TITLE_FALLBACK, false)
                .apply();
        LyricAppearanceSettings updated = LyricAppearanceSettings.load(context);
        assertFalse(updated.cardGlowSync);
        assertFalse(updated.adaptiveTextColor);
        assertFalse(updated.systemMediaWhitelist);
        assertFalse(updated.aodMediaSupport);
        assertFalse(updated.emptyTitleFallback);

        BridgeSettings.initialize(context);
        PreferenceTestContext restored = new PreferenceTestContext();
        BridgeConfigBackupRepository.restoreAll(restored, BridgeConfigBackupRepository.exportAll(context));
        LyricAppearanceSettings afterRestore = LyricAppearanceSettings.load(restored);
        assertFalse(afterRestore.cardGlowSync);
        assertFalse(afterRestore.adaptiveTextColor);
        assertFalse(afterRestore.systemMediaWhitelist);
        assertFalse(afterRestore.aodMediaSupport);
        assertFalse(afterRestore.emptyTitleFallback);
    }

    @Test
    public void whitelistBypassListTracksSystemMediaWhitelistSwitchDynamically() {
        Set<String> players = new LinkedHashSet<>(Arrays.asList(
                "com.apple.android.music",
                "com.netease.cloudmusic"));
        ZhiBridgeRuntime.setStateForTesting(false, false, false, false, players);

        LockscreenLyricsModule.OplusMediaWhitelistBypassList list =
                new LockscreenLyricsModule.OplusMediaWhitelistBypassList(
                        Collections.singletonList("com.oppo.music"));

        assertEquals(Collections.singletonList("com.oppo.music"), list);
        assertFalse(list.contains("com.apple.android.music"));

        // Enabling system media whitelist injects selected players even if lyric takeover is off.
        ZhiBridgeRuntime.setStateForTesting(false, true, false, false, players);
        assertTrue(list.contains("com.oppo.music"));
        assertTrue(list.contains("com.apple.android.music"));
        assertTrue(list.contains("com.netease.cloudmusic"));
        assertEquals(3, list.size());

        // Disabling system media whitelist immediately drops injected entries without stale retention.
        ZhiBridgeRuntime.setStateForTesting(true, false, true, true, players);
        assertEquals(Collections.singletonList("com.oppo.music"), list);
        assertFalse(list.contains("com.apple.android.music"));
    }

    @Test
    public void extractPackageFromNotificationKeyParsesKeysAndRejectsInvalidValues() {
        assertEquals(
                "com.netease.cloudmusic",
                LockscreenLyricsModule.extractPackageFromNotificationKey(
                        "0|com.netease.cloudmusic|1|null|10123"));
        assertEquals(
                "com.apple.android.music",
                LockscreenLyricsModule.extractPackageFromNotificationKey(
                        "com.apple.android.music"));
        assertEquals("", LockscreenLyricsModule.extractPackageFromNotificationKey(null));
        assertEquals("", LockscreenLyricsModule.extractPackageFromNotificationKey("not_a_package"));
    }

    @Test
    public void loadRuntimeReturnsInactiveBeforeCachedSnapshotWithoutWritingControls() {
        PreferenceTestContext context = new PreferenceTestContext();
        assertFalse(BridgeSettings.hasCachedSnapshot(context));

        LyricAppearanceSettings uncached = LyricAppearanceSettings.loadRuntime(context);
        assertEquals(LyricAppearanceSettings.SYSTEM, uncached.background);
        assertFalse(uncached.appleBackground);
        assertFalse(uncached.systemShapedArtwork);
        assertFalse(uncached.anyBackgroundEnabled());
        assertFalse(uncached.systemMediaWhitelist);
        assertFalse(uncached.aodMediaSupport);
        assertFalse(uncached.emptyTitleFallback);
        assertTrue(context.values(BridgeSettings.CONTROL_PREFS).isEmpty());

        context.values(BridgeSettings.CONTROL_PREFS).put("runtime_snapshot_cached", false);
        assertFalse(BridgeSettings.hasCachedSnapshot(context));
        assertFalse(LyricAppearanceSettings.loadRuntime(context).anyBackgroundEnabled());

        context.values(BridgeSettings.CONTROL_PREFS).put("runtime_snapshot_cached", true);
        context.values(BridgeSettings.CONTROL_PREFS)
                .put(LyricAppearanceSettings.BACKGROUND, LyricAppearanceSettings.APPLE);
        assertTrue(BridgeSettings.hasCachedSnapshot(context));
        LyricAppearanceSettings cached = LyricAppearanceSettings.loadRuntime(context);
        assertTrue(cached.appleBackground);
        assertTrue(cached.anyBackgroundEnabled());
        assertTrue(cached.systemMediaWhitelist);
    }
}
