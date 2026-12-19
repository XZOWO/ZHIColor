package com.naivety.zhicolor.bridge;

import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugConfig;

import org.junit.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** JVM contracts for the two independent tool-card visibility preferences. */
public final class ToolsSettingsTest {
    @Test
    public void defaultsAndIndependentStoredFlagsKeepTheTwoCardsSeparate() {
        PreferenceTestContext context = new PreferenceTestContext();

        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));
        assertTrue(ToolsSettings.hideControlCenterMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP, false);
        assertFalse(ToolsSettings.hideLockscreenMusicApp(context));
        assertTrue(ToolsSettings.hideControlCenterMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.HIDE_CONTROL_CENTER_MUSIC_APP, false);
        assertFalse(ToolsSettings.hideLockscreenMusicApp(context));
        assertFalse(ToolsSettings.hideControlCenterMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP, true);
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));
        assertFalse(ToolsSettings.hideControlCenterMusicApp(context));
    }

    @Test
    public void fluidCloudFlagIsIndependentAndIncludedInSnapshot() {
        PreferenceTestContext context = new PreferenceTestContext();
        assertTrue(ToolsSettings.hideFluidCloudMusicApp(context));

        context.values(ToolsSettings.PREFERENCES).put(ToolsSettings.HIDE_FLUID_CLOUD_MUSIC_APP, false);
        assertFalse(ToolsSettings.hideFluidCloudMusicApp(context));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));
        assertTrue(ToolsSettings.hideControlCenterMusicApp(context));
        assertTrue(ToolsSettings.enhanceFluidCloudAudioAnimation(context));
    }

    @Test
    public void fluidCloudAudioEnhancementDefaultsOnAndRemainsIndependent() {
        PreferenceTestContext context = new PreferenceTestContext();
        assertTrue(ToolsSettings.enhanceFluidCloudAudioAnimation(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION, false);
        assertFalse(ToolsSettings.enhanceFluidCloudAudioAnimation(context));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));
        assertTrue(ToolsSettings.hideControlCenterMusicApp(context));
        assertTrue(ToolsSettings.hideFluidCloudMusicApp(context));
    }

    @Test
    public void cardAudioReplacementFlagsDefaultOnAndRemainIndependent() {
        PreferenceTestContext context = new PreferenceTestContext();
        assertTrue(ToolsSettings.replaceLockscreenMusicAppAudio(context));
        assertTrue(ToolsSettings.replaceControlCenterMusicAppAudio(context));
        assertTrue(ToolsSettings.replaceFluidCloudMusicAppAudio(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO, false);
        assertFalse(ToolsSettings.replaceLockscreenMusicAppAudio(context));
        assertTrue(ToolsSettings.replaceControlCenterMusicAppAudio(context));
        assertTrue(ToolsSettings.replaceFluidCloudMusicAppAudio(context));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO, false);
        assertFalse(ToolsSettings.replaceControlCenterMusicAppAudio(context));
        assertTrue(ToolsSettings.replaceFluidCloudMusicAppAudio(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO, false);
        assertFalse(ToolsSettings.replaceFluidCloudMusicAppAudio(context));
        assertTrue(ToolsSettings.enhanceFluidCloudAudioAnimation(context));
    }

    @Test
    public void faceUnlockIconFlagsUseRequestedDefaultsAndRemainIndependent() {
        PreferenceTestContext context = new PreferenceTestContext();

        assertFalse(ToolsSettings.hideLockscreenFaceUnlockIcon(context));
        assertTrue(ToolsSettings.hideLockscreenFaceUnlockIconOnlyAfterUnlock(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON, true);
        assertTrue(ToolsSettings.hideLockscreenFaceUnlockIcon(context));
        assertTrue(ToolsSettings.hideLockscreenFaceUnlockIconOnlyAfterUnlock(context));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK, false);
        assertTrue(ToolsSettings.hideLockscreenFaceUnlockIcon(context));
        assertFalse(ToolsSettings.hideLockscreenFaceUnlockIconOnlyAfterUnlock(context));
        assertTrue(ToolsSettings.hideControlCenterMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON, false);
        assertFalse(ToolsSettings.hideLockscreenFaceUnlockIcon(context));
        assertFalse(ToolsSettings.hideLockscreenFaceUnlockIconOnlyAfterUnlock(context));
        assertTrue(ToolsSettings.enhanceFluidCloudAudioAnimation(context));
    }

    @Test
    public void realtimeContourHighlightFlagDefaultsOffAndRemainsIndependent() {
        PreferenceTestContext context = new PreferenceTestContext();

        assertFalse(ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT);
        assertFalse(ToolsSettings.realtimeContourHighlight(context));
        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT, true);
        assertTrue(ToolsSettings.realtimeContourHighlight(context));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));
        assertTrue(ToolsSettings.hideControlCenterMusicApp(context));
        assertTrue(ToolsSettings.hideFluidCloudMusicApp(context));
        assertFalse(ToolsSettings.hideLockscreenFaceUnlockIcon(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT, false);
        assertFalse(ToolsSettings.realtimeContourHighlight(context));
        assertTrue(ToolsSettings.enhanceFluidCloudAudioAnimation(context));
    }

    @Test
    public void realtimeContourHighlightStyleDefaultsToIosNormalizesAndRemainsIndependent() {
        PreferenceTestContext context = new PreferenceTestContext();

        assertEquals(ToolsSettings.CONTOUR_STYLE_IOS, ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE);
        assertEquals(ToolsSettings.CONTOUR_STYLE_IOS, ToolsSettings.realtimeContourHighlightStyle(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT_STYLE, ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC);
        assertEquals(ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC,
                ToolsSettings.realtimeContourHighlightStyle(context));
        assertFalse(ToolsSettings.realtimeContourHighlight(context));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT_STYLE, ToolsSettings.CONTOUR_STYLE_IOS);
        assertEquals(ToolsSettings.CONTOUR_STYLE_IOS, ToolsSettings.realtimeContourHighlightStyle(context));

        assertEquals(ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC,
                ToolsSettings.normalizeContourHighlightStyle(ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC));
        assertEquals(ToolsSettings.CONTOUR_STYLE_IOS,
                ToolsSettings.normalizeContourHighlightStyle(ToolsSettings.CONTOUR_STYLE_IOS));
        assertEquals(ToolsSettings.CONTOUR_STYLE_IOS,
                ToolsSettings.normalizeContourHighlightStyle(99));
    }

    @Test
    public void realtimeContourPowerSaveFlagDefaultsOnAndRemainsIndependent() {
        PreferenceTestContext context = new PreferenceTestContext();

        assertTrue(ToolsSettings.DEFAULT_REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE);
        assertTrue(ToolsSettings.realtimeContourDisableInPowerSave(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE, false);
        assertFalse(ToolsSettings.realtimeContourDisableInPowerSave(context));
        assertFalse(ToolsSettings.realtimeContourHighlight(context));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));

        context.values(ToolsSettings.PREFERENCES)
                .put(ToolsSettings.REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE, true);
        assertTrue(ToolsSettings.realtimeContourDisableInPowerSave(context));
        org.junit.Assert.assertNotNull(ToolsSettings.snapshot(context));
    }

    @Test
    public void cachedSnapshotRequiresCachedMarkerFlag() {
        PreferenceTestContext context = new PreferenceTestContext();
        org.junit.Assert.assertNull(ToolsSettings.cachedSnapshot(context));
        ToolsSettings.applySnapshot(context, null);
        org.junit.Assert.assertNull(ToolsSettings.cachedSnapshot(context));

        context.values(ToolsSettings.PREFERENCES).put(ToolsSettings.CACHED, true);
        org.junit.Assert.assertNotNull(ToolsSettings.cachedSnapshot(context));
    }

    @Test
    public void legacyLyricOnlyBackupRestoreLeavesBothToolFlagsAndRevisionUntouched() {
        PreferenceTestContext context = new PreferenceTestContext();
        Map<String, Object> tools = context.values(ToolsSettings.PREFERENCES);
        tools.put(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP, true);
        tools.put(ToolsSettings.HIDE_CONTROL_CENTER_MUSIC_APP, false);
        tools.put(ToolsSettings.REVISION, 42L);
        Map<String, Object> before = new LinkedHashMap<>(tools);

        Map<String, Map<String, ?>> lyricOnlyBackup = new LinkedHashMap<>();
        lyricOnlyBackup.put(LyricUiSettings.PREFERENCES_NAME,
                Collections.singletonMap("lyric_restore_probe", true));
        lyricOnlyBackup.put(BridgeDebugConfig.PREFS_NAME, Collections.emptyMap());

        BridgeConfigBackupRepository.restoreAll(context,
                BridgeConfigBackupCodec.encode(lyricOnlyBackup));

        assertEquals(before, context.values(ToolsSettings.PREFERENCES));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));
        assertFalse(ToolsSettings.hideControlCenterMusicApp(context));
        assertEquals(Long.valueOf(42L), context.values(ToolsSettings.PREFERENCES)
                .get(ToolsSettings.REVISION));
    }
}
