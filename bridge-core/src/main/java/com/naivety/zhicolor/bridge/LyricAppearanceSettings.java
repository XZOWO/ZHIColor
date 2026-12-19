package com.naivety.zhicolor.bridge;

import android.content.Context;
import android.content.SharedPreferences;

/** Independent choices carried by the existing controls snapshot and backup namespace. */
public final class LyricAppearanceSettings {
    public static final String BACKGROUND = "lyric_background";
    public static final String BACKGROUND_ANIMATION = "lyric_background_animation";
    public static final String FONT = "lyric_font";
    public static final String POSITION = "appearance_position";
    public static final String ROMANIZATION = "lyric_romanization";
    public static final String CARD_GLOW_SYNC = "lyric_card_glow_sync";
    public static final String ADAPTIVE_TEXT_COLOR = "lyric_adaptive_text_color";
    public static final String SYSTEM_MEDIA_WHITELIST = "system_media_whitelist";
    public static final String AOD_MEDIA_SUPPORT = "aod_media_support";
    public static final String EMPTY_TITLE_FALLBACK = "empty_title_fallback";
    public static final String LOCKSCREEN_LYRIC_ENTRANCE = "lockscreen_lyric_entrance";
    public static final String IMMERSIVE_LYRIC_CONTROLS = "immersive_lyric_controls";
    public static final boolean DEFAULT_IMMERSIVE_LYRIC_CONTROLS = true;
    public static final String IMMERSIVE_HIDE_BOTTOM_SHORTCUTS = "immersive_hide_bottom_shortcuts";
    public static final boolean DEFAULT_IMMERSIVE_HIDE_BOTTOM_SHORTCUTS = true;
    public static final String IMMERSIVE_HIDE_NOTIFICATION_CAPSULE =
            "immersive_hide_notification_capsule";
    public static final boolean DEFAULT_IMMERSIVE_HIDE_NOTIFICATION_CAPSULE = false;
    public static final String LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE =
            "lockscreen_music_notification_text_line";
    public static final boolean DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE = true;
    public static final String LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS =
            "lockscreen_music_notification_app_icons";
    public static final boolean DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS = false;
    public static final String IMMERSIVE_REVEAL_ON_TRACK_CHANGE = "immersive_reveal_on_track_change";
    public static final boolean DEFAULT_IMMERSIVE_REVEAL_ON_TRACK_CHANGE = true;
    public static final String IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE =
            "immersive_reveal_on_screen_off_track_change";
    public static final boolean DEFAULT_IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE = false;
    public static final String IMMERSIVE_IDLE_DELAY_SECONDS = "immersive_idle_delay_seconds";
    public static final int DEFAULT_IMMERSIVE_IDLE_DELAY_SECONDS = 4;
    public static final int MIN_IMMERSIVE_IDLE_DELAY_SECONDS = 2;
    public static final int MAX_IMMERSIVE_IDLE_DELAY_SECONDS = 15;
    public static final int SYSTEM = 0, APPLE = 1, SYSTEM_SHAPED = 2;
    public final int background, font, position;
    public final boolean appleBackground, systemShapedArtwork, applePosition, backgroundAnimation, romanization;
    public final boolean cardGlowSync, adaptiveTextColor, systemMediaWhitelist, aodMediaSupport, emptyTitleFallback;
    public final boolean lockscreenLyricEntrance;
    public final boolean immersiveLyricControls, immersiveHideBottomShortcuts;
    public final boolean immersiveHideNotificationCapsule;
    public final boolean lockscreenMusicNotificationTextLine, lockscreenMusicNotificationAppIcons;
    public final boolean immersiveRevealOnTrackChange, immersiveRevealOnScreenOffTrackChange;
    public final int immersiveIdleDelaySeconds;

    private LyricAppearanceSettings() {
        background = SYSTEM_SHAPED;
        font = APPLE;
        position = APPLE;
        backgroundAnimation = true;
        appleBackground = false;
        systemShapedArtwork = true;
        applePosition = true;
        romanization = true;
        cardGlowSync = true;
        adaptiveTextColor = true;
        systemMediaWhitelist = true;
        aodMediaSupport = true;
        emptyTitleFallback = true;
        lockscreenLyricEntrance = true;
        immersiveLyricControls = DEFAULT_IMMERSIVE_LYRIC_CONTROLS;
        immersiveHideBottomShortcuts = DEFAULT_IMMERSIVE_HIDE_BOTTOM_SHORTCUTS;
        immersiveHideNotificationCapsule = DEFAULT_IMMERSIVE_HIDE_NOTIFICATION_CAPSULE;
        lockscreenMusicNotificationTextLine = DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE;
        lockscreenMusicNotificationAppIcons = DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS;
        immersiveRevealOnTrackChange = DEFAULT_IMMERSIVE_REVEAL_ON_TRACK_CHANGE;
        immersiveRevealOnScreenOffTrackChange = DEFAULT_IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE;
        immersiveIdleDelaySeconds = DEFAULT_IMMERSIVE_IDLE_DELAY_SECONDS;
    }

    private LyricAppearanceSettings(boolean inactive) {
        background = SYSTEM;
        font = SYSTEM;
        position = SYSTEM;
        backgroundAnimation = false;
        appleBackground = false;
        systemShapedArtwork = false;
        applePosition = false;
        romanization = false;
        cardGlowSync = false;
        adaptiveTextColor = false;
        systemMediaWhitelist = false;
        aodMediaSupport = false;
        emptyTitleFallback = false;
        lockscreenLyricEntrance = false;
        immersiveLyricControls = false;
        immersiveHideBottomShortcuts = false;
        immersiveHideNotificationCapsule = false;
        lockscreenMusicNotificationTextLine = false;
        lockscreenMusicNotificationAppIcons = false;
        immersiveRevealOnTrackChange = false;
        immersiveRevealOnScreenOffTrackChange = false;
        immersiveIdleDelaySeconds = DEFAULT_IMMERSIVE_IDLE_DELAY_SECONDS;
    }

    static LyricAppearanceSettings defaults() {
        return new LyricAppearanceSettings();
    }

    static LyricAppearanceSettings inactive() {
        return new LyricAppearanceSettings(true);
    }

    LyricAppearanceSettings(SharedPreferences preferences) {
        background = backgroundChoice(preferences.getInt(BACKGROUND, SYSTEM_SHAPED));
        font = twoChoice(preferences.getInt(FONT, APPLE));
        position = twoChoice(preferences.getInt(POSITION, APPLE));
        backgroundAnimation = preferences.getBoolean(BACKGROUND_ANIMATION, true);
        boolean enabled = preferences.getBoolean(BridgeSettings.MASTER, true);
        appleBackground = background == APPLE;
        systemShapedArtwork = background == SYSTEM_SHAPED;
        applePosition = enabled && position == APPLE;
        romanization = preferences.getBoolean(ROMANIZATION,
                preferences.getBoolean("advanced_romanization", true));
        cardGlowSync = preferences.getBoolean(CARD_GLOW_SYNC, true);
        adaptiveTextColor = preferences.getBoolean(ADAPTIVE_TEXT_COLOR, true);
        systemMediaWhitelist = preferences.getBoolean(SYSTEM_MEDIA_WHITELIST, true);
        aodMediaSupport = preferences.getBoolean(AOD_MEDIA_SUPPORT, true);
        emptyTitleFallback = preferences.getBoolean(EMPTY_TITLE_FALLBACK, true);
        lockscreenLyricEntrance = preferences.getBoolean(LOCKSCREEN_LYRIC_ENTRANCE, true);
        immersiveLyricControls = preferences.getBoolean(
                IMMERSIVE_LYRIC_CONTROLS, DEFAULT_IMMERSIVE_LYRIC_CONTROLS);
        immersiveHideBottomShortcuts = preferences.getBoolean(
                IMMERSIVE_HIDE_BOTTOM_SHORTCUTS, DEFAULT_IMMERSIVE_HIDE_BOTTOM_SHORTCUTS);
        immersiveHideNotificationCapsule = preferences.getBoolean(
                IMMERSIVE_HIDE_NOTIFICATION_CAPSULE, DEFAULT_IMMERSIVE_HIDE_NOTIFICATION_CAPSULE);
        lockscreenMusicNotificationTextLine = preferences.getBoolean(
                LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE,
                DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE);
        lockscreenMusicNotificationAppIcons = preferences.getBoolean(
                LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS,
                DEFAULT_LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS);
        immersiveRevealOnTrackChange = preferences.getBoolean(
                IMMERSIVE_REVEAL_ON_TRACK_CHANGE, DEFAULT_IMMERSIVE_REVEAL_ON_TRACK_CHANGE);
        immersiveRevealOnScreenOffTrackChange = preferences.getBoolean(
                IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE,
                DEFAULT_IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE);
        immersiveIdleDelaySeconds = clampImmersiveIdleDelaySeconds(
                preferences.getInt(IMMERSIVE_IDLE_DELAY_SECONDS, DEFAULT_IMMERSIVE_IDLE_DELAY_SECONDS));
    }

    public static int clampImmersiveIdleDelaySeconds(int seconds) {
        if (seconds <= 0) {
            return DEFAULT_IMMERSIVE_IDLE_DELAY_SECONDS;
        }
        return Math.max(MIN_IMMERSIVE_IDLE_DELAY_SECONDS,
                Math.min(MAX_IMMERSIVE_IDLE_DELAY_SECONDS, seconds));
    }

    public boolean anyBackgroundEnabled() {
        return appleBackground || systemShapedArtwork;
    }

    private static int twoChoice(int value) { return value == SYSTEM ? SYSTEM : APPLE; }
    private static boolean isTwoChoiceKey(String key) {
        return FONT.equals(key) || POSITION.equals(key);
    }
    private static int backgroundChoice(int value) {
        return value == SYSTEM || value == APPLE ? value : SYSTEM_SHAPED;
    }

    public static LyricAppearanceSettings load(Context context) {
        return new LyricAppearanceSettings(BridgeSettings.controls(context));
    }

    static LyricAppearanceSettings loadRuntime(Context context) {
        if (!BridgeSettings.hasCachedSnapshot(context)) {
            return inactive();
        }
        return load(context);
    }

    public static void setChoice(Context context, String key, int value) {
        saveChoice(BridgeSettings.controls(context), key, value);
        BridgeSettings.sync(context);
    }

    static void saveChoice(SharedPreferences preferences, String key, int value) {
        if ((!BACKGROUND.equals(key) && !isTwoChoiceKey(key))
                || (value != SYSTEM && value != APPLE && !(BACKGROUND.equals(key) && value == SYSTEM_SHAPED)))
            throw new IllegalArgumentException("Unknown appearance choice");
        preferences.edit().putInt(key, value).apply();
    }

    public static void setBackgroundAnimation(Context context, boolean enabled) {
        BridgeSettings.controls(context).edit().putBoolean(BACKGROUND_ANIMATION, enabled).apply();
        BridgeSettings.sync(context);
    }

    public static void setRomanization(Context context, boolean enabled) {
        BridgeSettings.controls(context).edit().putBoolean(ROMANIZATION, enabled).apply();
        BridgeSettings.sync(context);
    }

    public static void setCardGlowSync(Context context, boolean enabled) {
        setFlag(context, CARD_GLOW_SYNC, enabled);
    }

    public static void setAdaptiveTextColor(Context context, boolean enabled) {
        setFlag(context, ADAPTIVE_TEXT_COLOR, enabled);
    }

    public static void setSystemMediaWhitelist(Context context, boolean enabled) {
        setFlag(context, SYSTEM_MEDIA_WHITELIST, enabled);
    }

    public static void setAodMediaSupport(Context context, boolean enabled) {
        setFlag(context, AOD_MEDIA_SUPPORT, enabled);
    }

    public static void setEmptyTitleFallback(Context context, boolean enabled) {
        setFlag(context, EMPTY_TITLE_FALLBACK, enabled);
    }

    public static void setLockscreenLyricEntrance(Context context, boolean enabled) {
        setFlag(context, LOCKSCREEN_LYRIC_ENTRANCE, enabled);
    }

    public static void setImmersiveLyricControls(Context context, boolean enabled) {
        setFlag(context, IMMERSIVE_LYRIC_CONTROLS, enabled);
    }

    public static void setImmersiveHideBottomShortcuts(Context context, boolean enabled) {
        setFlag(context, IMMERSIVE_HIDE_BOTTOM_SHORTCUTS, enabled);
    }

    public static void setImmersiveHideNotificationCapsule(Context context, boolean enabled) {
        setFlag(context, IMMERSIVE_HIDE_NOTIFICATION_CAPSULE, enabled);
    }

    public static void setLockscreenMusicNotificationTextLine(Context context, boolean enabled) {
        setFlag(context, LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE, enabled);
    }

    public static void setLockscreenMusicNotificationAppIcons(Context context, boolean enabled) {
        setFlag(context, LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS, enabled);
    }

    public static void setImmersiveRevealOnTrackChange(Context context, boolean enabled) {
        setFlag(context, IMMERSIVE_REVEAL_ON_TRACK_CHANGE, enabled);
    }

    public static void setImmersiveRevealOnScreenOffTrackChange(Context context, boolean enabled) {
        setFlag(context, IMMERSIVE_REVEAL_ON_SCREEN_OFF_TRACK_CHANGE, enabled);
    }

    public static void setImmersiveIdleDelaySeconds(Context context, int seconds) {
        BridgeSettings.controls(context).edit()
                .putInt(IMMERSIVE_IDLE_DELAY_SECONDS, clampImmersiveIdleDelaySeconds(seconds))
                .apply();
        BridgeSettings.sync(context);
    }

    private static void setFlag(Context context, String key, boolean enabled) {
        BridgeSettings.controls(context).edit().putBoolean(key, enabled).apply();
        BridgeSettings.sync(context);
    }
}
