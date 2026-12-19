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
    public static final String HIDE_LOCKSCREEN_FACE_UNLOCK_ICON = "hide_lockscreen_face_unlock_icon";
    public static final String HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK =
            "hide_lockscreen_face_unlock_icon_only_after_unlock";
    public static final String REALTIME_CONTOUR_HIGHLIGHT = "realtime_contour_highlight";
    public static final String REALTIME_CONTOUR_HIGHLIGHT_STYLE = "realtime_contour_highlight_style";
    public static final String REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE =
            "realtime_contour_disable_in_power_save";
    public static final int CONTOUR_STYLE_COLOROS_DYNAMIC = 0;
    public static final int CONTOUR_STYLE_IOS = 1;
    public static final boolean DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON = false;
    public static final boolean DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK = true;
    public static final boolean DEFAULT_REALTIME_CONTOUR_HIGHLIGHT = false;
    public static final int DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE = CONTOUR_STYLE_IOS;
    public static final boolean DEFAULT_REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE = true;
    public static final String[] TOOL_BROADCAST_PACKAGES = {
            "com.android.systemui",
            "com.android.launcher",
            "com.android.settings",
            "com.oplus.uxdesign",
            "com.coloros.assistantscreen",
            "com.coloros.smartsidebar",
    };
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

    public static boolean hideLockscreenFaceUnlockIcon(Context context) {
        return preferences(context).getBoolean(
                HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,
                DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON);
    }

    public static void setHideLockscreenFaceUnlockIcon(Context context, boolean hidden) {
        setFlag(context, HIDE_LOCKSCREEN_FACE_UNLOCK_ICON, hidden);
    }

    public static boolean hideLockscreenFaceUnlockIconOnlyAfterUnlock(Context context) {
        return preferences(context).getBoolean(
                HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,
                DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK);
    }

    public static void setHideLockscreenFaceUnlockIconOnlyAfterUnlock(
            Context context,
            boolean onlyAfterUnlock) {
        setFlag(context, HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK, onlyAfterUnlock);
    }

    public static boolean realtimeContourHighlight(Context context) {
        return preferences(context).getBoolean(
                REALTIME_CONTOUR_HIGHLIGHT,
                DEFAULT_REALTIME_CONTOUR_HIGHLIGHT);
    }

    public static void setRealtimeContourHighlight(Context context, boolean enabled) {
        setFlag(context, REALTIME_CONTOUR_HIGHLIGHT, enabled);
    }

    public static int normalizeContourHighlightStyle(int style) {
        return style == CONTOUR_STYLE_COLOROS_DYNAMIC
                ? CONTOUR_STYLE_COLOROS_DYNAMIC
                : CONTOUR_STYLE_IOS;
    }

    public static int realtimeContourHighlightStyle(Context context) {
        return normalizeContourHighlightStyle(preferences(context).getInt(
                REALTIME_CONTOUR_HIGHLIGHT_STYLE,
                DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE));
    }

    public static void setRealtimeContourHighlightStyle(Context context, int style) {
        SharedPreferences preferences = preferences(context);
        SharedPreferences.Editor editor = preferences.edit()
                .putInt(REALTIME_CONTOUR_HIGHLIGHT_STYLE, normalizeContourHighlightStyle(style));
        commitRevisionAndBroadcast(context, preferences, editor);
    }

    public static boolean realtimeContourDisableInPowerSave(Context context) {
        return preferences(context).getBoolean(
                REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,
                DEFAULT_REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE);
    }

    public static void setRealtimeContourDisableInPowerSave(Context context, boolean disable) {
        setFlag(context, REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE, disable);
    }

    public static void sync(Context context) {
        if (context != null) {
            broadcastSnapshot(context, snapshot(context));
        }
    }

    static void broadcastSnapshot(Context context, Bundle snapshot) {
        for (String pkg : TOOL_BROADCAST_PACKAGES) {
            context.sendBroadcast(new Intent(CHANGED).setPackage(pkg).putExtras(snapshot));
        }
    }

    private static void setFlag(Context context, String key, boolean value) {
        SharedPreferences preferences = preferences(context);
        commitRevisionAndBroadcast(context, preferences, preferences.edit().putBoolean(key, value));
    }

    private static void commitRevisionAndBroadcast(
            Context context,
            SharedPreferences preferences,
            SharedPreferences.Editor editor) {
        long revision = Math.max(System.currentTimeMillis(), preferences.getLong(REVISION, 0L) + 1L);
        editor.putLong(REVISION, revision).apply();
        broadcastSnapshot(context, snapshot(context));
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
        snapshot.putBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,
                preferences.getBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,
                        DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON));
        snapshot.putBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,
                preferences.getBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,
                        DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK));
        snapshot.putBoolean(REALTIME_CONTOUR_HIGHLIGHT,
                preferences.getBoolean(REALTIME_CONTOUR_HIGHLIGHT,
                        DEFAULT_REALTIME_CONTOUR_HIGHLIGHT));
        snapshot.putInt(REALTIME_CONTOUR_HIGHLIGHT_STYLE,
                normalizeContourHighlightStyle(preferences.getInt(
                        REALTIME_CONTOUR_HIGHLIGHT_STYLE,
                        DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE)));
        snapshot.putBoolean(REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,
                preferences.getBoolean(REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,
                        DEFAULT_REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE));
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
                .putBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,
                        snapshot.getBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,
                                DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON))
                .putBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,
                        snapshot.getBoolean(HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,
                                DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK))
                .putBoolean(REALTIME_CONTOUR_HIGHLIGHT,
                        snapshot.getBoolean(REALTIME_CONTOUR_HIGHLIGHT,
                                DEFAULT_REALTIME_CONTOUR_HIGHLIGHT))
                .putInt(REALTIME_CONTOUR_HIGHLIGHT_STYLE,
                        normalizeContourHighlightStyle(snapshot.getInt(
                                REALTIME_CONTOUR_HIGHLIGHT_STYLE,
                                DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE)))
                .putBoolean(REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,
                        snapshot.getBoolean(REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,
                                DEFAULT_REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE))
                .putLong(REVISION, snapshot.getLong(REVISION, 0L))
                .putBoolean(CACHED, true)
                .apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
