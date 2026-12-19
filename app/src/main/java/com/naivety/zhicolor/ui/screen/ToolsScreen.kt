package com.naivety.zhicolor.ui.screen

import android.Manifest
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.LyricAppearanceSettings
import com.naivety.zhicolor.bridge.ToolsSettings
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.coui.GlassGroup
import com.naivety.zhicolor.ui.components.coui.GroupItemPosition
import com.naivety.zhicolor.ui.components.coui.ZhiCouiScrollPage
import com.naivety.zhicolor.ui.components.coui.ZhiDivider
import com.naivety.zhicolor.ui.components.coui.ZhiSwitchItem
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor

@Composable
fun ToolsScreen(bottomInnerPadding: Dp = 0.dp) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val preferences = remember(context) { context.getSharedPreferences(ToolsSettings.PREFERENCES, 0) }
    val controlPreferences = remember(context) { BridgeSettings.controls(context) }
    var hideLockscreenIcon by remember(context) { mutableStateOf(ToolsSettings.hideLockscreenMusicApp(context)) }
    var replaceLockscreenAudio by remember(context) {
        mutableStateOf(ToolsSettings.replaceLockscreenMusicAppAudio(context))
    }
    var hideControlCenterIcon by remember(context) { mutableStateOf(ToolsSettings.hideControlCenterMusicApp(context)) }
    var replaceControlCenterAudio by remember(context) {
        mutableStateOf(ToolsSettings.replaceControlCenterMusicAppAudio(context))
    }
    var hideFluidCloudIcon by remember(context) { mutableStateOf(ToolsSettings.hideFluidCloudMusicApp(context)) }
    var replaceFluidCloudAudio by remember(context) {
        mutableStateOf(ToolsSettings.replaceFluidCloudMusicAppAudio(context))
    }
    var enhanceFluidCloudAudio by remember(context) { mutableStateOf(ToolsSettings.enhanceFluidCloudAudioAnimation(context)) }
    var hideFaceUnlockIcon by remember(context) {
        mutableStateOf(ToolsSettings.hideLockscreenFaceUnlockIcon(context))
    }
    var hideFaceUnlockIconOnlyAfterUnlock by remember(context) {
        mutableStateOf(ToolsSettings.hideLockscreenFaceUnlockIconOnlyAfterUnlock(context))
    }
    var bottomNotificationTextLine by remember(context) {
        mutableStateOf(LyricAppearanceSettings.load(context).lockscreenMusicNotificationTextLine)
    }
    var bottomNotificationAppIcons by remember(context) {
        mutableStateOf(LyricAppearanceSettings.load(context).lockscreenMusicNotificationAppIcons)
    }
    var realtimeContourHighlight by remember(context) {
        mutableStateOf(ToolsSettings.realtimeContourHighlight(context))
    }
    var realtimeContourHighlightStyle by remember(context) {
        mutableIntStateOf(ToolsSettings.realtimeContourHighlightStyle(context))
    }
    var disableContourInPowerSave by remember(context) {
        mutableStateOf(ToolsSettings.realtimeContourDisableInPowerSave(context))
    }
    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun requestAudioPermissionIfNeeded() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP ->
                    hideLockscreenIcon = ToolsSettings.hideLockscreenMusicApp(context)
                ToolsSettings.REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO ->
                    replaceLockscreenAudio = ToolsSettings.replaceLockscreenMusicAppAudio(context)
                ToolsSettings.HIDE_CONTROL_CENTER_MUSIC_APP ->
                    hideControlCenterIcon = ToolsSettings.hideControlCenterMusicApp(context)
                ToolsSettings.REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO ->
                    replaceControlCenterAudio = ToolsSettings.replaceControlCenterMusicAppAudio(context)
                ToolsSettings.HIDE_FLUID_CLOUD_MUSIC_APP ->
                    hideFluidCloudIcon = ToolsSettings.hideFluidCloudMusicApp(context)
                ToolsSettings.REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO ->
                    replaceFluidCloudAudio = ToolsSettings.replaceFluidCloudMusicAppAudio(context)
                ToolsSettings.ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION ->
                    enhanceFluidCloudAudio = ToolsSettings.enhanceFluidCloudAudioAnimation(context)
                ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON ->
                    hideFaceUnlockIcon = ToolsSettings.hideLockscreenFaceUnlockIcon(context)
                ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK ->
                    hideFaceUnlockIconOnlyAfterUnlock =
                        ToolsSettings.hideLockscreenFaceUnlockIconOnlyAfterUnlock(context)
                ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT ->
                    realtimeContourHighlight = ToolsSettings.realtimeContourHighlight(context)
                ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT_STYLE ->
                    realtimeContourHighlightStyle = ToolsSettings.realtimeContourHighlightStyle(context)
                ToolsSettings.REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE ->
                    disableContourInPowerSave = ToolsSettings.realtimeContourDisableInPowerSave(context)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    DisposableEffect(controlPreferences) {
        val controlListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                null,
                LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_TEXT_LINE ->
                    bottomNotificationTextLine =
                        LyricAppearanceSettings.load(context).lockscreenMusicNotificationTextLine
                LyricAppearanceSettings.LOCKSCREEN_MUSIC_NOTIFICATION_APP_ICONS ->
                    bottomNotificationAppIcons =
                        LyricAppearanceSettings.load(context).lockscreenMusicNotificationAppIcons
            }
            if (key == null) {
                bottomNotificationAppIcons =
                    LyricAppearanceSettings.load(context).lockscreenMusicNotificationAppIcons
            }
        }
        controlPreferences.registerOnSharedPreferenceChangeListener(controlListener)
        onDispose { controlPreferences.unregisterOnSharedPreferenceChangeListener(controlListener) }
    }

    fun updateAppearance(action: () -> Unit) {
        runCatching(action).onFailure {
            Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
        }
    }

    val headerFg = rememberHeaderForegroundColor()
    ZhiCouiScrollPage(
        title = stringResource(R.string.tab_tools),
        largeTitle = true,
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        bottomInnerPadding = bottomInnerPadding,
    ) {
        GlassGroup(title = stringResource(R.string.tool_group_media_controls)) {
            ZhiSwitchItem(
                title = stringResource(R.string.tool_hide_lockscreen_music_app),
                checked = hideLockscreenIcon,
                position = GroupItemPosition.First,
                onCheckedChange = { hidden ->
                    ToolsSettings.setHideLockscreenMusicApp(context, hidden)
                    hideLockscreenIcon = hidden
                },
            )
            ConditionalToolSwitch(visible = hideLockscreenIcon) {
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.tool_replace_lockscreen_music_app_audio),
                    checked = replaceLockscreenAudio,
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { enabled ->
                        ToolsSettings.setReplaceLockscreenMusicAppAudio(context, enabled)
                        replaceLockscreenAudio = enabled
                        if (enabled) requestAudioPermissionIfNeeded()
                    },
                )
            }
            ZhiDivider()
            ZhiSwitchItem(
                title = stringResource(R.string.tool_hide_control_center_music_app),
                checked = hideControlCenterIcon,
                position = GroupItemPosition.Middle,
                onCheckedChange = { hidden ->
                    ToolsSettings.setHideControlCenterMusicApp(context, hidden)
                    hideControlCenterIcon = hidden
                },
            )
            ConditionalToolSwitch(visible = hideControlCenterIcon) {
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.tool_replace_control_center_music_app_audio),
                    checked = replaceControlCenterAudio,
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { enabled ->
                        ToolsSettings.setReplaceControlCenterMusicAppAudio(context, enabled)
                        replaceControlCenterAudio = enabled
                        if (enabled) requestAudioPermissionIfNeeded()
                    },
                )
            }
            ZhiDivider()
            ZhiSwitchItem(
                title = stringResource(R.string.tool_hide_fluid_cloud_music_app),
                checked = hideFluidCloudIcon,
                position = GroupItemPosition.Middle,
                onCheckedChange = { hidden ->
                    ToolsSettings.setHideFluidCloudMusicApp(context, hidden)
                    hideFluidCloudIcon = hidden
                },
            )
            ConditionalToolSwitch(visible = hideFluidCloudIcon) {
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.tool_replace_fluid_cloud_music_app_audio),
                    checked = replaceFluidCloudAudio,
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { enabled ->
                        ToolsSettings.setReplaceFluidCloudMusicAppAudio(context, enabled)
                        replaceFluidCloudAudio = enabled
                        if (enabled) requestAudioPermissionIfNeeded()
                    },
                )
            }
            ZhiDivider()
            ZhiSwitchItem(
                title = stringResource(R.string.tool_enhance_fluid_cloud_audio_animation),
                checked = enhanceFluidCloudAudio,
                position = GroupItemPosition.Last,
                onCheckedChange = { enabled ->
                    ToolsSettings.setEnhanceFluidCloudAudioAnimation(context, enabled)
                    enhanceFluidCloudAudio = enabled
                    if (enabled) requestAudioPermissionIfNeeded()
                },
            )
        }

        GlassGroup(title = stringResource(R.string.tool_group_lockscreen)) {
            ZhiSwitchItem(
                title = stringResource(R.string.tool_hide_lockscreen_face_unlock_icon),
                checked = hideFaceUnlockIcon,
                position = GroupItemPosition.First,
                onCheckedChange = { hidden ->
                    ToolsSettings.setHideLockscreenFaceUnlockIcon(context, hidden)
                    hideFaceUnlockIcon = hidden
                },
            )
            ConditionalToolSwitch(visible = hideFaceUnlockIcon) {
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.tool_hide_lockscreen_face_unlock_icon_only_after_unlock),
                    checked = hideFaceUnlockIconOnlyAfterUnlock,
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { onlyAfterUnlock ->
                        ToolsSettings.setHideLockscreenFaceUnlockIconOnlyAfterUnlock(
                            context,
                            onlyAfterUnlock,
                        )
                        hideFaceUnlockIconOnlyAfterUnlock = onlyAfterUnlock
                    },
                )
            }
            ZhiDivider()
            ZhiSwitchItem(
                title = stringResource(R.string.scr_lockscreen_bottom_notification_text),
                checked = bottomNotificationTextLine,
                position = if (bottomNotificationTextLine) {
                    GroupItemPosition.Middle
                } else {
                    GroupItemPosition.Last
                },
                onCheckedChange = { enabled ->
                    updateAppearance {
                        LyricAppearanceSettings.setLockscreenMusicNotificationTextLine(context, enabled)
                        bottomNotificationTextLine = enabled
                    }
                },
            )
            ConditionalToolSwitch(visible = bottomNotificationTextLine) {
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.scr_lockscreen_bottom_notification_app_icons),
                    checked = bottomNotificationAppIcons,
                    position = GroupItemPosition.Last,
                    onCheckedChange = { enabled ->
                        updateAppearance {
                            LyricAppearanceSettings.setLockscreenMusicNotificationAppIcons(context, enabled)
                            bottomNotificationAppIcons = enabled
                        }
                    },
                )
            }
        }

        GlassGroup(title = stringResource(R.string.tool_group_contour_glow)) {
            ZhiSwitchItem(
                title = stringResource(R.string.tool_realtime_contour_highlight),
                checked = realtimeContourHighlight,
                position = if (realtimeContourHighlight) GroupItemPosition.First else GroupItemPosition.Single,
                onCheckedChange = { enabled ->
                    ToolsSettings.setRealtimeContourHighlight(context, enabled)
                    realtimeContourHighlight = enabled
                },
            )
            ConditionalToolSwitch(visible = realtimeContourHighlight) {
                ZhiDivider()
                val styleOptions = listOf(
                    stringResource(R.string.tool_contour_style_dynamic),
                    stringResource(R.string.tool_contour_style_ios),
                )
                val selectedIndex = if (
                    realtimeContourHighlightStyle == ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC
                ) {
                    0
                } else {
                    1
                }
                ChoiceRow(
                    title = stringResource(R.string.tool_realtime_contour_highlight_style),
                    value = styleOptions[selectedIndex],
                    options = styleOptions,
                    selected = selectedIndex,
                    position = GroupItemPosition.Middle,
                    onSelect = { idx ->
                        val nextStyle = if (idx == 0) {
                            ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC
                        } else {
                            ToolsSettings.CONTOUR_STYLE_IOS
                        }
                        ToolsSettings.setRealtimeContourHighlightStyle(context, nextStyle)
                        realtimeContourHighlightStyle = nextStyle
                    },
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.tool_realtime_contour_disable_in_power_save),
                    checked = disableContourInPowerSave,
                    position = GroupItemPosition.Last,
                    onCheckedChange = { disable ->
                        ToolsSettings.setRealtimeContourDisableInPowerSave(context, disable)
                        disableContourInPowerSave = disable
                    },
                )
            }
        }
    }
}

@Composable
private fun ConditionalToolSwitch(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(220)) + fadeIn(tween(160)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
    ) {
        Column {
            content()
        }
    }
}
