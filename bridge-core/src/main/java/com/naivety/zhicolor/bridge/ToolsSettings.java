package com.naivety.zhicolor.bridge;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

/** Independent tool preferences; lyric presets and their resets do not own this namespace. */
public final class ToolsSettings {
    public static final String PREFERENCES = "zhicolor_tools";
    public static final String HIDE_LOCKSCREEN_MUSIC_APP = "hide_lockscreen_music_app";
    public static final String HIDE_CONTROL_CENTER_MUSIC_APP = "hide_control_center_music_app";
    public static final String HIDE_FLUID_CLOUD_MUSIC_APP = "hide_fluid_cloud_music_app";
    public static final String ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION = "enhance_fluid_cloud_audio_animation";
    public static final String REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO = "replace_lockscreen_music_app_audio";
    public static final String REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO = "replace_control_center_music_app_audio";
    public static final String REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO = "replace_fluid_cloud_music_app_audio";
    public static final String CHANGED = "com.naivety.zhicolor.action.TOOLS_SETTINGS_CHANGED";
    public static final String SNAPSHOT_METHOD = "tools_snapshot";
    public static final String REVISION = "revision";
    public static final String CACHED = "tools_snapshot_cached";

    private ToolsSettings() { }

    public static boolean hideLockscreenMusicApp(Context context) {
        return preferences(context).getBoolean(HIDE_LOCKSCREEN_MUSIC_APP, true);
    }

    public static void setHideLockscreenMusicApp(Context context, boolean hidden) {
        setFlag(context, HIDE_LOCKSCREEN_MUSIC_APP, hidden);
    }

    public static boolean hideControlCenterMusicApp(Context context) {
        return preferences(context).getBoolean(HIDE_CONTROL_CENTER_MUSIC_APP, true);
    }

    public static void setHideControlCenterMusicApp(Context context, boolean hidden) {
        setFlag(context, HIDE_CONTROL_CENTER_MUSIC_APP, hidden);
    }

    public static boolean hideFluidCloudMusicApp(Context context) {
        return preferences(context).getBoolean(HIDE_FLUID_CLOUD_MUSIC_APP, true);
    }

    public static void setHideFluidCloudMusicApp(Context context, boolean hidden) {
        setFlag(context, HIDE_FLUID_CLOUD_MUSIC_APP, hidden);
    }

    public static boolean enhanceFluidCloudAudioAnimation(Context context) {
        return preferences(context).getBoolean(ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION, true);
    }

    public static void setEnhanceFluidCloudAudioAnimation(Context context, boolean enabled) {
        setFlag(context, ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION, enabled);
    }

    public static boolean replaceLockscreenMusicAppAudio(Context context) {
        return preferences(context).getBoolean(REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO, true);
    }

    public static void setReplaceLockscreenMusicAppAudio(Context context, boolean enabled) {
        setFlag(context, REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO, enabled);
    }

    public static boolean replaceControlCenterMusicAppAudio(Context context) {
        return preferences(context).getBoolean(REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO, true);
    }

    public static void setReplaceControlCenterMusicAppAudio(Context context, boolean enabled) {
        setFlag(context, REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO, enabled);
    }

    public static boolean replaceFluidCloudMusicAppAudio(Context context) {
        return preferences(context).getBoolean(REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO, true);
    }

    public static void setReplaceFluidCloudMusicAppAudio(Context context, boolean enabled) {
        setFlag(context, REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO, enabled);
    }

    private static void setFlag(Context context, String key, boolean value) {
        SharedPreferences preferences = preferences(context);
        long revision = Math.max(System.currentTimeMillis(), preferences.getLong(REVISION, 0L) + 1L);
        preferences.edit().putBoolean(key, value)
                .putLong(REVISION, revision).apply();
        context.sendBroadcast(new Intent(CHANGED).setPackage("com.android.systemui")
                .putExtras(snapshot(context)));
    }

    public static Bundle snapshot(Context context) {
        SharedPreferences preferences = preferences(context);
        Bundle snapshot = new Bundle();
        snapshot.putBoolean(HIDE_LOCKSCREEN_MUSIC_APP,
                preferences.getBoolean(HIDE_LOCKSCREEN_MUSIC_APP, true));
        snapshot.putBoolean(HIDE_CONTROL_CENTER_MUSIC_APP,
                preferences.getBoolean(HIDE_CONTROL_CENTER_MUSIC_APP, true));
        snapshot.putBoolean(HIDE_FLUID_CLOUD_MUSIC_APP,
                preferences.getBoolean(HIDE_FLUID_CLOUD_MUSIC_APP, true));
        snapshot.putBoolean(ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION,
                preferences.getBoolean(ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION, true));
        snapshot.putBoolean(REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO,
                preferences.getBoolean(REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO, true));
        snapshot.putBoolean(REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO,
                preferences.getBoolean(REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO, true));
        snapshot.putBoolean(REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO,
                preferences.getBoolean(REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO, true));
        snapshot.putLong(REVISION, preferences.getLong(REVISION, 0L));
        return snapshot;
    }

    public static Bundle cachedSnapshot(Context context) {
        if (context == null || !preferences(context).getBoolean(CACHED, false)) {
            return null;
        }
        return snapshot(context);
    }

    public static void applySnapshot(Context context, Bundle snapshot) {
        if (context == null || snapshot == null || !snapshot.containsKey(HIDE_LOCKSCREEN_MUSIC_APP)) {
            return;
        }
        preferences(context).edit()
                .putBoolean(HIDE_LOCKSCREEN_MUSIC_APP,
                        snapshot.getBoolean(HIDE_LOCKSCREEN_MUSIC_APP, true))
                .putBoolean(HIDE_CONTROL_CENTER_MUSIC_APP,
                        snapshot.getBoolean(HIDE_CONTROL_CENTER_MUSIC_APP, true))
                .putBoolean(HIDE_FLUID_CLOUD_MUSIC_APP,
                        snapshot.getBoolean(HIDE_FLUID_CLOUD_MUSIC_APP, true))
                .putBoolean(ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION,
                        snapshot.getBoolean(ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION, true))
                .putBoolean(REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO,
                        snapshot.getBoolean(REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO, true))
                .putBoolean(REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO,
                        snapshot.getBoolean(REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO, true))
                .putBoolean(REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO,
                        snapshot.getBoolean(REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO, true))
                .putLong(REVISION, snapshot.getLong(REVISION, 0L))
                .putBoolean(CACHED, true)
                .apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
