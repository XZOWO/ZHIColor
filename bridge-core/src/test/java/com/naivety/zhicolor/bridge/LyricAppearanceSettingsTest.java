package com.naivety.zhicolor.bridge;

import android.content.SharedPreferences;
import org.junit.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Collections;
import static org.junit.Assert.*;

public class LyricAppearanceSettingsTest {
    @Test public void freshAndLegacyModesDefaultToSystemShapedWithoutCopyingAdvancedOptions() {
        for (int legacy : new int[]{0,1}) {
            PreferenceTestContext context = new PreferenceTestContext();
            SharedPreferences controls = BridgeSettings.controls(context);
            controls.edit().putInt(BridgeSettings.STYLE,legacy)
                    .putBoolean("advanced_dynamic_background",false).putBoolean("advanced_motion",false)
                    .putInt("advanced_text_scale",160).apply();
            Map<String,Object> before = new LinkedHashMap<>(BridgeSettings.values(context));
            LyricAppearanceSettings settings = LyricAppearanceSettings.load(context);
            assertEquals(LyricAppearanceSettings.SYSTEM_SHAPED,settings.background);
            assertEquals(LyricAppearanceSettings.APPLE,settings.font);
            assertTrue(settings.systemShapedArtwork);
            assertFalse(settings.appleBackground);
            assertEquals(before,BridgeSettings.values(context));
        }
    }

    @Test public void animationDefaultsOnAndDoesNotImportAdvancedMotionFlags() {
        PreferenceTestContext context = new PreferenceTestContext();
        BridgeSettings.controls(context).edit().putBoolean("advanced_dynamic_background",false).apply();
        assertTrue(LyricAppearanceSettings.load(context).backgroundAnimation);
    }

    @Test public void animationOffKeepsAppleAndPersistsAcrossSystemChoiceAndBackup() {
        PreferenceTestContext context = new PreferenceTestContext();
        SharedPreferences controls = BridgeSettings.controls(context);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.APPLE);
        controls.edit().putBoolean(LyricAppearanceSettings.BACKGROUND_ANIMATION,false).apply();
        assertTrue(LyricAppearanceSettings.load(context).appleBackground);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,0);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,1);
        assertFalse(LyricAppearanceSettings.load(context).backgroundAnimation);
        BridgeSettings.initialize(context);
        PreferenceTestContext restored = new PreferenceTestContext();
        BridgeConfigBackupRepository.restoreAll(restored,BridgeConfigBackupRepository.exportAll(context));
        assertFalse(LyricAppearanceSettings.load(restored).backgroundAnimation);
        assertTrue(LyricAppearanceSettings.load(restored).appleBackground);
        BridgeSettings.restoreDefaults(restored);
        assertTrue(LyricAppearanceSettings.load(restored).backgroundAnimation);
    }

    @Test public void backgroundAndFontChoicesAreIndependentAndPreserveStandardPreferences() {
        PreferenceTestContext context = new PreferenceTestContext();
        SharedPreferences controls = BridgeSettings.controls(context);
        Map<String,Object> before = new LinkedHashMap<>(BridgeSettings.values(context));
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,0);
        LyricAppearanceSettings settings=LyricAppearanceSettings.load(context);
        assertFalse(settings.appleBackground);
        assertEquals(1,settings.font);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.FONT,0);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,1);
        settings=LyricAppearanceSettings.load(context);
        assertTrue(settings.appleBackground);
        assertEquals(0,settings.font);
        assertEquals(before,BridgeSettings.values(context));
    }

    @Test public void romanizationPreservesExistingChoiceAndNewChoiceWinsAfterBackupImport() {
        PreferenceTestContext app=new PreferenceTestContext();
        SharedPreferences controls=BridgeSettings.controls(app);
        controls.edit().putBoolean("advanced_romanization",false).apply();
        assertFalse(LyricAppearanceSettings.load(app).romanization);
        controls.edit().putBoolean(LyricAppearanceSettings.ROMANIZATION,true)
                .putInt(LyricAppearanceSettings.BACKGROUND,0).putInt(LyricAppearanceSettings.FONT,0).apply();
        BridgeSettings.initialize(app);
        String backup=BridgeConfigBackupRepository.exportAll(app);
        PreferenceTestContext restored=new PreferenceTestContext();
        BridgeConfigBackupRepository.restoreAll(restored,backup);
        LyricAppearanceSettings next=LyricAppearanceSettings.load(restored);
        assertTrue(next.romanization);
        assertEquals(0,next.background);
        assertEquals(0,next.font);
        BridgeSettings.restoreDefaults(restored);
        next=LyricAppearanceSettings.load(restored);
        assertTrue(next.romanization);
        assertEquals(0,next.background);
        assertEquals(0,next.font);
    }

    @Test public void disabledModuleKeepsIndependentBackgroundSelectionUntilSetToSystem() {
        PreferenceTestContext context=new PreferenceTestContext();
        SharedPreferences controls=BridgeSettings.controls(context);
        BridgeSettings.controls(context).edit().putBoolean(BridgeSettings.MASTER,false).apply();
        LyricAppearanceSettings settings=LyricAppearanceSettings.load(context);
        assertFalse(settings.appleBackground);
        assertTrue(settings.systemShapedArtwork);
        assertEquals(LyricAppearanceSettings.SYSTEM_SHAPED,settings.background);
        assertEquals(1,settings.font);

        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.APPLE);
        LyricAppearanceSettings appleWhileTakeoverOff=LyricAppearanceSettings.load(context);
        assertTrue(appleWhileTakeoverOff.appleBackground);
        assertFalse(appleWhileTakeoverOff.applePosition);
        assertTrue(appleWhileTakeoverOff.anyBackgroundEnabled());

        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.SYSTEM);
        LyricAppearanceSettings systemBg=LyricAppearanceSettings.load(context);
        assertFalse(systemBg.appleBackground);
        assertFalse(systemBg.systemShapedArtwork);
        assertFalse(systemBg.anyBackgroundEnabled());
    }

    @Test public void appearanceSnapshotDoesNotClearCardTranslationChoice() {
        PreferenceTestContext context=new PreferenceTestContext();
        SharedPreferences prefs=BridgeSettings.prefs(context);
        String card=LyricUiSettings.TRANSLATION_PREFERENCE_KEY+".com.apple.android.music";
        prefs.edit().putBoolean(card,false).apply();
        LyricAppearanceSettings.saveChoice(BridgeSettings.controls(context),LyricAppearanceSettings.FONT,0);
        BridgeSettings.applyMainSnapshot(prefs,LyricUiConfigCodec.encode(LyricUiConfig.defaults()),false,Collections.emptySet());
        assertTrue(prefs.contains(card));
        assertFalse(prefs.getBoolean(card,true));
    }

    @Test public void systemShapedBackgroundKeepsFontAndAppleAnimationChoicesIndependent() {
        PreferenceTestContext context = new PreferenceTestContext();
        SharedPreferences controls = BridgeSettings.controls(context);
        Map<String,Object> before = new LinkedHashMap<>(BridgeSettings.values(context));
        controls.edit().putBoolean(LyricAppearanceSettings.BACKGROUND_ANIMATION,false).apply();
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.SYSTEM_SHAPED);
        LyricAppearanceSettings settings = LyricAppearanceSettings.load(context);
        assertEquals(LyricAppearanceSettings.SYSTEM_SHAPED,settings.background);
        assertTrue(settings.systemShapedArtwork);
        assertFalse(settings.appleBackground);
        assertFalse(settings.backgroundAnimation);
        assertEquals(LyricAppearanceSettings.APPLE,settings.font);
        assertEquals(before,BridgeSettings.values(context));
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.APPLE);
        settings = LyricAppearanceSettings.load(context);
        assertFalse(settings.systemShapedArtwork);
        assertTrue(settings.appleBackground);
        assertFalse(settings.backgroundAnimation);
    }

    @Test public void systemShapedBackgroundSurvivesBackupAndSwitchReset() {
        PreferenceTestContext context = new PreferenceTestContext();
        BridgeSettings.initialize(context);
        LyricAppearanceSettings.saveChoice(BridgeSettings.controls(context),
                LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.SYSTEM_SHAPED);
        PreferenceTestContext restored = new PreferenceTestContext();
        BridgeConfigBackupRepository.restoreAll(restored,BridgeConfigBackupRepository.exportAll(context));
        LyricAppearanceSettings settings = LyricAppearanceSettings.load(restored);
        assertEquals(LyricAppearanceSettings.SYSTEM_SHAPED,settings.background);
        assertTrue(settings.systemShapedArtwork);
        assertFalse(settings.appleBackground);
        BridgeSettings.restoreDefaults(restored);
        settings = LyricAppearanceSettings.load(restored);
        assertEquals(LyricAppearanceSettings.SYSTEM_SHAPED,settings.background);
        assertTrue(settings.systemShapedArtwork);
        assertFalse(settings.appleBackground);
    }

    @Test public void disabledModulePreservesIndependentSystemShapedSelection() {
        PreferenceTestContext context = new PreferenceTestContext();
        SharedPreferences controls = BridgeSettings.controls(context);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.SYSTEM_SHAPED);
        controls.edit().putBoolean(BridgeSettings.MASTER,false).apply();
        LyricAppearanceSettings settings = LyricAppearanceSettings.load(context);
        assertEquals(LyricAppearanceSettings.SYSTEM_SHAPED,settings.background);
        assertTrue(settings.systemShapedArtwork);
        assertFalse(settings.appleBackground);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.BACKGROUND,LyricAppearanceSettings.SYSTEM);
        assertFalse(LyricAppearanceSettings.load(context).systemShapedArtwork);
    }

    @Test(expected = IllegalArgumentException.class) public void fontCannotSelectSystemShapedArtwork() {
        PreferenceTestContext context = new PreferenceTestContext();
        LyricAppearanceSettings.saveChoice(BridgeSettings.controls(context),
                LyricAppearanceSettings.FONT,LyricAppearanceSettings.SYSTEM_SHAPED);
    }

    @Test(expected = IllegalArgumentException.class) public void unknownBackgroundChoiceIsRejected() {
        PreferenceTestContext context = new PreferenceTestContext();
        LyricAppearanceSettings.saveChoice(BridgeSettings.controls(context),LyricAppearanceSettings.BACKGROUND,3);
    }

    @Test public void unknownStoredChoicesFallBackToTheirOwnPreset() {
        PreferenceTestContext context = new PreferenceTestContext();
        SharedPreferences controls = BridgeSettings.controls(context);
        for (int invalid : new int[]{-1,3,Integer.MAX_VALUE}) {
            controls.edit().putInt(LyricAppearanceSettings.BACKGROUND,invalid)
                    .putInt(LyricAppearanceSettings.FONT,LyricAppearanceSettings.SYSTEM_SHAPED)
                    .putInt(LyricAppearanceSettings.POSITION,LyricAppearanceSettings.SYSTEM_SHAPED).apply();
            LyricAppearanceSettings settings = LyricAppearanceSettings.load(context);
            assertEquals(LyricAppearanceSettings.SYSTEM_SHAPED,settings.background);
            assertEquals(LyricAppearanceSettings.APPLE,settings.font);
            assertEquals(LyricAppearanceSettings.APPLE,settings.position);
            assertFalse(settings.appleBackground);
            assertTrue(settings.systemShapedArtwork);
            assertTrue(settings.applePosition);
        }
    }

    @Test public void positionDefaultsToAppleAndFollowsMasterSwitchIndependently() {
        PreferenceTestContext context = new PreferenceTestContext();
        LyricAppearanceSettings defaults = LyricAppearanceSettings.load(context);
        assertEquals(LyricAppearanceSettings.APPLE,defaults.position);
        assertTrue(defaults.applePosition);

        SharedPreferences controls = BridgeSettings.controls(context);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.FONT,LyricAppearanceSettings.SYSTEM);
        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.POSITION,LyricAppearanceSettings.SYSTEM);
        LyricAppearanceSettings systemPos = LyricAppearanceSettings.load(context);
        assertEquals(LyricAppearanceSettings.SYSTEM,systemPos.position);
        assertFalse(systemPos.applePosition);
        assertEquals(LyricAppearanceSettings.SYSTEM,systemPos.font);

        LyricAppearanceSettings.saveChoice(controls,LyricAppearanceSettings.POSITION,LyricAppearanceSettings.APPLE);
        controls.edit().putBoolean(BridgeSettings.MASTER,false).apply();
        LyricAppearanceSettings masterOff = LyricAppearanceSettings.load(context);
        assertEquals(LyricAppearanceSettings.APPLE,masterOff.position);
        assertFalse(masterOff.applePosition);
        controls.edit().putBoolean(BridgeSettings.MASTER,true).apply();
        assertTrue(LyricAppearanceSettings.load(context).applePosition);
    }

    @Test(expected = IllegalArgumentException.class) public void positionCannotSelectSystemShapedArtwork() {
        PreferenceTestContext context = new PreferenceTestContext();
        LyricAppearanceSettings.saveChoice(BridgeSettings.controls(context),
                LyricAppearanceSettings.POSITION,LyricAppearanceSettings.SYSTEM_SHAPED);
    }

    @Test public void immersiveControlSettingsDefaultOnFourSecondsAndClampWithinRange() {
        PreferenceTestContext context = new PreferenceTestContext();
        LyricAppearanceSettings defaults = LyricAppearanceSettings.load(context);
        assertTrue(defaults.immersiveLyricControls);
        assertTrue(defaults.immersiveHideBottomShortcuts);
        assertFalse(defaults.immersiveHideNotificationCapsule);
        assertTrue(defaults.lockscreenMusicNotificationTextLine);
        assertFalse(defaults.lockscreenMusicNotificationAppIcons);
        assertTrue(defaults.immersiveRevealOnTrackChange);
        assertFalse(defaults.immersiveRevealOnScreenOffTrackChange);
        assertFalse(LyricAppearanceSettings.inactive().immersiveLyricControls);
        assertFalse(LyricAppearanceSettings.inactive().immersiveHideBottomShortcuts);
        assertFalse(LyricAppearanceSettings.inactive().immersiveHideNotificationCapsule);
        assertFalse(LyricAppearanceSettings.inactive().lockscreenMusicNotificationTextLine);
        assertFalse(LyricAppearanceSettings.inactive().lockscreenMusicNotificationAppIcons);
        assertFalse(LyricAppearanceSettings.inactive().immersiveRevealOnTrackChange);
        assertFalse(LyricAppearanceSettings.inactive().immersiveRevealOnScreenOffTrackChange);
        assertEquals(LyricAppearanceSettings.DEFAULT_IMMERSIVE_IDLE_DELAY_SECONDS,
                defaults.immersiveIdleDelaySeconds);
        assertEquals(4, defaults.immersiveIdleDelaySeconds);

        assertEquals(4, LyricAppearanceSettings.clampImmersiveIdleDelaySeconds(0));
        assertEquals(4, LyricAppearanceSettings.clampImmersiveIdleDelaySeconds(-3));
        assertEquals(2, LyricAppearanceSettings.clampImmersiveIdleDelaySeconds(1));
        assertEquals(15, LyricAppearanceSettings.clampImmersiveIdleDelaySeconds(99));

        BridgeSettings.controls(context).edit()
                .putBoolean(LyricAppearanceSettings.IMMERSIVE_LYRIC_CONTROLS, false)
                .putBoolean(LyricAppearanceSettings.IMMERSIVE_HIDE_BOTTOM_SHORTCUTS, false)
                .putBoolean(LyricAppearanceSettings.IMMERSIVE_HIDE_NOTIFICATION_CAPSULE, true)
                .putBoolean(LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE, false)
                .putBoolean(LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS, true)
                .putBoolean(LyricAppearanceSettings.IMMERSIVE_REVEAL_ON_TRACK_CHANGE, false)
                .putBoolean(LyricAppearanceSettings.IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE, true)
                .putInt(LyricAppearanceSettings.IMMERSIVE_IDLE_DELAY_SECONDS, 12)
                .apply();

        LyricAppearanceSettings updated = LyricAppearanceSettings.load(context);
        assertFalse(updated.immersiveLyricControls);
        assertFalse(updated.immersiveHideBottomShortcuts);
        assertTrue(updated.immersiveHideNotificationCapsule);
        assertFalse(updated.lockscreenMusicNotificationTextLine);
        assertTrue(updated.lockscreenMusicNotificationAppIcons);
        assertFalse(updated.immersiveRevealOnTrackChange);
        assertTrue(updated.immersiveRevealOnScreenOffTrackChange);
        assertEquals(12, updated.immersiveIdleDelaySeconds);

        BridgeSettings.controls(context).edit()
                .putInt(LyricAppearanceSettings.IMMERSIVE_IDLE_DELAY_SECONDS, 99)
                .apply();
        assertEquals(15, LyricAppearanceSettings.load(context).immersiveIdleDelaySeconds);
    }
}
