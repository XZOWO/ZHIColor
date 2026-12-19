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
        assertFalse(inactive.lockscreenLyricEntrance);
        assertFalse(inactive.immersiveLyricControls);
        assertFalse(inactive.immersiveRevealOnTrackChange);
        assertFalse(inactive.lockscreenMusicNotificationTextLine);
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
        assertTrue(defaults.lockscreenLyricEntrance);

        SharedPreferences controls = BridgeSettings.controls(context);
        controls.edit()
                .putBoolean(LyricAppearanceSettings.CARD_GLOW_SYNC, false)
                .putBoolean(LyricAppearanceSettings.ADAPTIVE_TEXT_COLOR, false)
                .putBoolean(LyricAppearanceSettings.SYSTEM_MEDIA_WHITELIST, false)
                .putBoolean(LyricAppearanceSettings.AOD_MEDIA_SUPPORT, false)
                .putBoolean(LyricAppearanceSettings.EMPTY_TITLE_FALLBACK, false)
                .putBoolean(LyricAppearanceSettings.LOCKSCREEN_LYRIC_ENTRANCE, false)
                .apply();
        LyricAppearanceSettings updated = LyricAppearanceSettings.load(context);
        assertFalse(updated.cardGlowSync);
        assertFalse(updated.adaptiveTextColor);
        assertFalse(updated.systemMediaWhitelist);
        assertFalse(updated.aodMediaSupport);
        assertFalse(updated.emptyTitleFallback);
        assertFalse(updated.lockscreenLyricEntrance);

        BridgeSettings.initialize(context);
        PreferenceTestContext restored = new PreferenceTestContext();
        BridgeConfigBackupRepository.restoreAll(restored, BridgeConfigBackupRepository.exportAll(context));
        LyricAppearanceSettings afterRestore = LyricAppearanceSettings.load(restored);
        assertFalse(afterRestore.cardGlowSync);
        assertFalse(afterRestore.adaptiveTextColor);
        assertFalse(afterRestore.systemMediaWhitelist);
        assertFalse(afterRestore.aodMediaSupport);
        assertFalse(afterRestore.emptyTitleFallback);
        assertFalse(afterRestore.lockscreenLyricEntrance);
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
        assertFalse(uncached.lockscreenLyricEntrance);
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
        assertTrue(cached.lockscreenLyricEntrance);
    }

    @Test
    public void perAppAlignmentResolvesIndependentlyAndAlignsHomeCardConfig() {
        PreferenceTestContext context = new PreferenceTestContext();
        BridgeSettings.initialize(context);
        SharedPreferences prefs = BridgeSettings.prefs(context);
        LyricUiConfigRepository.save(
                prefs,
                LyricUiConfig.defaults().buildUpon().alignment(LyricUiConfig.ALIGN_START).build());

        assertFalse(BridgeSettings.perAppAlignmentEnabled(context));
        assertEquals(BridgeSettings.ALIGNMENT_FOLLOW_GLOBAL,
                BridgeSettings.playerAlignmentOverride(context, "com.apple.android.music"));

        BridgeSettings.setPlayerAlignment(prefs, "com.apple.android.music", LyricUiConfig.ALIGN_DEFAULT);
        BridgeSettings.setPlayerAlignment(prefs, "com.netease.cloudmusic", LyricUiConfig.ALIGN_CENTER);

        // Disabled per-app toggle keeps global alignment for every player.
        assertEquals(LyricUiConfig.ALIGN_START, BridgeSettings.alignment(context, "com.apple.android.music"));
        assertEquals(LyricUiConfig.ALIGN_START,
                HomeCardLyricBridge.loadConfig(context, "com.apple.android.music").alignment);

        prefs.edit().putBoolean(LyricUiSettings.KEY_PER_APP_ALIGNMENT_ENABLED, true).apply();
        assertTrue(BridgeSettings.perAppAlignmentEnabled(context));
        assertEquals(LyricUiConfig.ALIGN_DEFAULT, BridgeSettings.alignment(context, "com.apple.android.music"));
        assertEquals(LyricUiConfig.ALIGN_CENTER, BridgeSettings.alignment(context, "com.netease.cloudmusic"));
        assertEquals(LyricUiConfig.ALIGN_START, BridgeSettings.alignment(context, "com.tencent.qqmusic"));
        assertEquals(LyricUiConfig.ALIGN_DEFAULT,
                HomeCardLyricBridge.loadConfig(context, "com.apple.android.music").alignment);
        assertEquals(LyricUiConfig.ALIGN_CENTER,
                HomeCardLyricBridge.loadConfig(context, "com.netease.cloudmusic").alignment);
        assertEquals(LyricUiConfig.ALIGN_START,
                HomeCardLyricBridge.loadConfig(context, "com.tencent.qqmusic").alignment);

        // Backup and restore preserves per-app alignment toggle and per-player overrides.
        PreferenceTestContext restored = new PreferenceTestContext();
        BridgeConfigBackupRepository.restoreAll(restored, BridgeConfigBackupRepository.exportAll(context));
        assertTrue(BridgeSettings.perAppAlignmentEnabled(restored));
        assertEquals(LyricUiConfig.ALIGN_DEFAULT, BridgeSettings.alignment(restored, "com.apple.android.music"));
        assertEquals(LyricUiConfig.ALIGN_CENTER, BridgeSettings.alignment(restored, "com.netease.cloudmusic"));

        // Clearing an app override returns that app to the global alignment.
        BridgeSettings.followAlignmentDefault(BridgeSettings.prefs(restored), "com.netease.cloudmusic");
        assertEquals(BridgeSettings.ALIGNMENT_FOLLOW_GLOBAL,
                BridgeSettings.playerAlignmentOverride(restored, "com.netease.cloudmusic"));
        assertEquals(LyricUiConfig.ALIGN_START, BridgeSettings.alignment(restored, "com.netease.cloudmusic"));
    }

    @Test
    public void lockscreenLyricEntranceGateTracksItsOwnSwitchIndependently() {
        Set<String> players = Collections.singleton("com.apple.android.music");
        ZhiBridgeRuntime.setStateForTesting(false, false, false, false, true, players);
        assertTrue(ZhiBridgeRuntime.lockscreenLyricEntranceEnabled());
        assertFalse(ZhiBridgeRuntime.enabled());

        ZhiBridgeRuntime.setStateForTesting(true, true, true, true, false, players);
        assertFalse(ZhiBridgeRuntime.lockscreenLyricEntranceEnabled());
        assertTrue(ZhiBridgeRuntime.enabled());
    }

    @Test
    public void immersiveControlsStayAvailableEvenWhenLyricTakeoverMasterSwitchIsOff() {
        PreferenceTestContext context = new PreferenceTestContext();
        BridgeSettings.initialize(context);
        SharedPreferences controls = BridgeSettings.controls(context);
        controls.edit()
                .putBoolean(BridgeSettings.MASTER, false)
                .putBoolean(LyricAppearanceSettings.IMMERSIVE_LYRIC_CONTROLS, true)
                .putInt(LyricAppearanceSettings.IMMERSIVE_IDLE_DELAY_SECONDS, 7)
                .apply();

        LyricAppearanceSettings settings = LyricAppearanceSettings.load(context);
        assertFalse(settings.applePosition);
        assertTrue(settings.immersiveLyricControls);
        assertTrue(settings.immersiveRevealOnTrackChange);
        assertFalse(settings.immersiveRevealOnScreenOffTrackChange);
        assertEquals(7, settings.immersiveIdleDelaySeconds);

        PreferenceTestContext restored = new PreferenceTestContext();
        BridgeConfigBackupRepository.restoreAll(restored, BridgeConfigBackupRepository.exportAll(context));
        LyricAppearanceSettings roundTripped = LyricAppearanceSettings.load(restored);
        assertTrue(roundTripped.immersiveLyricControls);
        assertEquals(7, roundTripped.immersiveIdleDelaySeconds);
    }
}
