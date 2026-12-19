package com.naivety.zhicolor.bridge;

import android.content.SharedPreferences;
import com.naivety.zhicolor.bridge.diagnostics.BridgeDebugConfig;
import org.json.JSONObject;
import org.junit.Test;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import static org.junit.Assert.*;

public final class BridgeSwitchDefaultsTest {
    @Test public void resetRestoresSwitchPresetsAndPreservesEveryNonSwitchSetting() throws Exception {
        PreferenceTestContext context=new PreferenceTestContext();
        BridgeSettings.initialize(context);
        SharedPreferences preferences=BridgeSettings.prefs(context);
        LyricUiConfig custom=LyricUiConfig.defaults().buildUpon()
                .charLiftEnabled(false).charLiftStrengthPercent(175)
                .wordEmphasisEnabled(false).chineseTailEmphasisEnabled(false)
                .lineTimedProgressEnabled(true).glowEnabled(false).glowIntensityPercent(87)
                .mainFontTenthsSp(260).primaryColor("#12ABCD").glowColor("#345678")
                .motionMode(LyricUiConfig.MOTION_REDUCED).alignment(LyricUiConfig.ALIGN_END)
                .lineSpacingTenthsDp(35).screenTimeoutSeconds(57).build();
        LyricUiConfigRepository.save(preferences,custom);
        Map<String,Object> main=context.values(LyricUiSettings.PREFERENCES_NAME);
        main.put("future_saved_text","retain");
        main.put(LyricUiSettings.KEY_DEFAULT_TRANSLATION_BUTTON,false);
        main.put(LyricUiSettings.KEY_PER_APP_ALIGNMENT_ENABLED,true);
        main.put(LyricUiSettings.alignmentKeyForPackage("com.example.player"),LyricUiConfig.ALIGN_START);
        main.put(LyricUiSettings.translationDefaultKeyForPackage("com.example.player"),true);
        main.put(LyricUiSettings.translationButtonKeyForPackage("com.example.player"),false);
        String cleanup="{\"schema\":1,\"copyright\":true,\"production\":true,\"titleArtist\":true,\"learned\":[{\"type\":\"exact\",\"value\":\"Credits\"}],\"tracks\":[{\"track\":\"track-key\",\"first\":\"first-line\"}],\"future\":\"retain\"}";
        main.put(LyricContentCleanupRepository.PREFERENCE_KEY,cleanup);
        Map<String,Object> controls=context.values(BridgeSettings.CONTROL_PREFS);
        controls.put(BridgeSettings.MASTER,false);
        controls.put(BridgeSettings.APPS,Collections.singleton("com.example.player"));
        controls.put(LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.APPLE);
        controls.put(LyricAppearanceSettings.FONT,LyricAppearanceSettings.SYSTEM);
        controls.put(LyricAppearanceSettings.BACKGROUND_ANIMATION,false);
        controls.put(LyricAppearanceSettings.CARD_GLOW_SYNC,false);
        controls.put(LyricAppearanceSettings.ADAPTIVE_TEXT_COLOR,false);
        controls.put(LyricAppearanceSettings.SYSTEM_MEDIA_WHITELIST,false);
        controls.put(LyricAppearanceSettings.AOD_MEDIA_SUPPORT,false);
        controls.put(LyricAppearanceSettings.EMPTY_TITLE_FALLBACK,false);
        controls.put(LyricAppearanceSettings.LOCKSCREEN_LYRIC_ENTRANCE,false);
        controls.put(LyricAppearanceSettings.ROMANIZATION,false);
        controls.put(LyricAppearanceSettings.IMMERSIVE_LYRIC_CONTROLS,false);
        controls.put(LyricAppearanceSettings.IMMERSIVE_HIDE_BOTTOM_SHORTCUTS,false);
        controls.put(LyricAppearanceSettings.IMMERSIVE_HIDE_NOTIFICATION_CAPSULE,true);
        controls.put(LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE,false);
        controls.put(LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS,true);
        controls.put(LyricAppearanceSettings.IMMERSIVE_REVEAL_ON_TRACK_CHANGE,false);
        controls.put(LyricAppearanceSettings.IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE,true);
        controls.put(LyricAppearanceSettings.IMMERSIVE_IDLE_DELAY_SECONDS,9);
        controls.put("provider.com.apple.android.music","custom.provider");
        controls.put("future_control_value",73);
        context.values(BridgeDebugConfig.PREFS_NAME).put(BridgeDebugConfig.KEY_MASTER,true);
        context.values(BridgeDebugConfig.PREFS_NAME).put("debug_revision",42L);
        Map<String,Object> tools=context.values(ToolsSettings.PREFERENCES);
        tools.put(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP,false);
        tools.put(ToolsSettings.HIDE_CONTROL_CENTER_MUSIC_APP,false);
        tools.put(ToolsSettings.HIDE_FLUID_CLOUD_MUSIC_APP,false);
        tools.put(ToolsSettings.ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION,false);
        tools.put(ToolsSettings.REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO,false);
        tools.put(ToolsSettings.REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO,false);
        tools.put(ToolsSettings.REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO,false);
        tools.put(ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,true);
        tools.put(ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,false);
        tools.put(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT,true);
        tools.put(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT_STYLE,ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC);
        tools.put(ToolsSettings.REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,false);
        tools.put(ToolsSettings.REVISION,123L);
        tools.put("future_tool_value","retain");

        BridgeSettings.restoreDefaults(context);

        Map<String,Object> actual=BridgeSettings.values(context);
        Map<String,Object> defaults=LyricUiConfigCodec.encode(LyricUiConfig.defaults());
        for(Map.Entry<String,Object> entry:LyricUiConfigCodec.encode(custom).entrySet()) {
            Object expected=entry.getValue() instanceof Boolean?defaults.get(entry.getKey()):entry.getValue();
            assertEquals(entry.getKey(),expected,actual.get(entry.getKey()));
        }
        assertTrue(BridgeSettings.enabled(context));
        assertTrue(BridgeSettings.playerEnabled(context,"com.apple.android.music"));
        assertFalse(BridgeSettings.playerEnabled(context,"com.example.player"));
        assertEquals(LyricAppearanceSettings.APPLE,controls.get(LyricAppearanceSettings.BACKGROUND));
        assertEquals(LyricAppearanceSettings.SYSTEM,controls.get(LyricAppearanceSettings.FONT));
        assertEquals("custom.provider",controls.get("provider.com.apple.android.music"));
        assertEquals(73,controls.get("future_control_value"));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.BACKGROUND_ANIMATION));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.CARD_GLOW_SYNC));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.ADAPTIVE_TEXT_COLOR));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.SYSTEM_MEDIA_WHITELIST));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.AOD_MEDIA_SUPPORT));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.EMPTY_TITLE_FALLBACK));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.LOCKSCREEN_LYRIC_ENTRANCE));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.ROMANIZATION));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.IMMERSIVE_LYRIC_CONTROLS));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.IMMERSIVE_HIDE_BOTTOM_SHORTCUTS));
        assertEquals(Boolean.FALSE,controls.get(LyricAppearanceSettings.IMMERSIVE_HIDE_NOTIFICATION_CAPSULE));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE));
        assertEquals(Boolean.FALSE,controls.get(LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS));
        assertEquals(Boolean.TRUE,controls.get(LyricAppearanceSettings.IMMERSIVE_REVEAL_ON_TRACK_CHANGE));
        assertEquals(Boolean.FALSE,controls.get(LyricAppearanceSettings.IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE));
        assertEquals(9,controls.get(LyricAppearanceSettings.IMMERSIVE_IDLE_DELAY_SECONDS));
        assertEquals("retain",main.get("future_saved_text"));
        // Player translation & alignment overrides are per-app choices, not switches owned by this reset.
        assertEquals(Boolean.TRUE,main.get(LyricUiSettings.translationDefaultKeyForPackage("com.example.player")));
        assertEquals(Boolean.FALSE,main.get(LyricUiSettings.translationButtonKeyForPackage("com.example.player")));
        assertEquals(LyricUiConfig.ALIGN_START,main.get(LyricUiSettings.alignmentKeyForPackage("com.example.player")));
        assertTrue(BridgeSettings.defaultTranslationButton(context));
        assertFalse(BridgeSettings.perAppAlignmentEnabled(context));
        JSONObject resetCleanup=new JSONObject((String)main.get(LyricContentCleanupRepository.PREFERENCE_KEY));
        JSONObject originalCleanup=new JSONObject(cleanup);
        assertFalse(resetCleanup.getBoolean("copyright"));
        assertFalse(resetCleanup.getBoolean("production"));
        assertFalse(resetCleanup.getBoolean("titleArtist"));
        assertEquals(originalCleanup.getJSONArray("learned").toString(),resetCleanup.getJSONArray("learned").toString());
        assertEquals(originalCleanup.getJSONArray("tracks").toString(),resetCleanup.getJSONArray("tracks").toString());
        assertEquals("retain",resetCleanup.getString("future"));
        assertFalse(BridgeSettings.debug(context).get(BridgeDebugConfig.KEY_MASTER));
        assertEquals(42L,context.values(BridgeDebugConfig.PREFS_NAME).get("debug_revision"));
        assertTrue(ToolsSettings.hideLockscreenMusicApp(context));
        assertTrue(ToolsSettings.hideControlCenterMusicApp(context));
        assertTrue(ToolsSettings.hideFluidCloudMusicApp(context));
        assertTrue(ToolsSettings.enhanceFluidCloudAudioAnimation(context));
        assertTrue(ToolsSettings.replaceLockscreenMusicAppAudio(context));
        assertTrue(ToolsSettings.replaceControlCenterMusicAppAudio(context));
        assertTrue(ToolsSettings.replaceFluidCloudMusicAppAudio(context));
        assertFalse(ToolsSettings.hideLockscreenFaceUnlockIcon(context));
        assertTrue(ToolsSettings.hideLockscreenFaceUnlockIconOnlyAfterUnlock(context));
        assertFalse(ToolsSettings.realtimeContourHighlight(context));
        assertTrue(ToolsSettings.realtimeContourDisableInPowerSave(context));
        assertEquals(ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC,
                ToolsSettings.realtimeContourHighlightStyle(context));
        assertEquals(123L,tools.get(ToolsSettings.REVISION));
        assertEquals("retain",tools.get("future_tool_value"));
    }

    @Test public void editingOtherParametersDoesNotReenableAnExplicitlyDisabledGlow() {
        PreferenceTestContext context=new PreferenceTestContext();
        SharedPreferences preferences=BridgeSettings.prefs(context);
        Map<String,Object> values=new LinkedHashMap<>(BridgeSettings.values(context));
        values.put(LyricUiConfigCodec.GLOW_ENABLED,false);
        values.put(LyricUiConfigCodec.GLOW_INTENSITY,87);
        BridgeSettings.save(preferences,values);
        LyricUiConfig stored=LyricUiConfigRepository.load(preferences);
        assertFalse(stored.glowEnabled);
        assertEquals(87,stored.glowIntensityPercent);
        values.put(LyricUiConfigCodec.MAIN_FONT_SIZE,250);
        BridgeSettings.save(preferences,values);
        assertFalse(LyricUiConfigRepository.load(preferences).glowEnabled);
        BridgeSettings.save(preferences,Collections.singletonMap(LyricUiConfigCodec.GLOW_INTENSITY,65));
        assertFalse(LyricUiConfigRepository.load(preferences).glowEnabled);
        assertEquals(65,LyricUiConfigRepository.load(preferences).glowIntensityPercent);
        BridgeSettings.save(preferences,Collections.singletonMap(LyricUiConfigCodec.GLOW_ENABLED,true));
        assertTrue(LyricUiConfigRepository.load(preferences).glowEnabled);
        assertEquals(65,LyricUiConfigRepository.load(preferences).glowIntensityPercent);
    }

    @Test public void resetIsIdempotentAndDoesNotTurnZeroIntensityIntoAnotherValue() {
        PreferenceTestContext context=new PreferenceTestContext();
        BridgeSettings.initialize(context);
        LyricUiConfigRepository.save(BridgeSettings.prefs(context),LyricUiConfig.defaults().buildUpon()
                .glowEnabled(false).glowIntensityPercent(0).build());
        BridgeSettings.restoreDefaults(context);
        String once=BridgeConfigBackupRepository.exportAll(context);
        BridgeSettings.restoreDefaults(context);
        assertEquals(once,BridgeConfigBackupRepository.exportAll(context));
        LyricUiConfig config=LyricUiConfigRepository.load(BridgeSettings.prefs(context));
        assertTrue(config.glowEnabled);
        assertEquals(0,config.glowIntensityPercent);
        assertFalse(config.lineTimedProgressEnabled);
    }
}
