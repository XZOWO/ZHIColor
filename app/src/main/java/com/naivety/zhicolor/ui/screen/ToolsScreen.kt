package com.naivety.zhicolor.ui.screen

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.ToolsSettings
import com.naivety.zhicolor.ui.components.AppSwitchPreference
import com.naivety.zhicolor.ui.components.AppVerticalScrollbar
import com.naivety.zhicolor.ui.components.GlassCard
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.theme.headerBlur
import com.naivety.zhicolor.ui.theme.headerBlurSource
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurState
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurStyle
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ToolsScreen(bottomInnerPadding: Dp = 0.dp) {
    val scrollBehavior = MiuixScrollBehavior()
    val hazeState = rememberHeaderBlurState()
    val hazeStyle = rememberHeaderBlurStyle()
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences(ToolsSettings.PREFERENCES, 0) }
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
    val audioPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun requestAudioPermissionIfNeeded() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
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
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    Scaffold(
        containerColor = if (LocalArtworkBackgroundActive.current) Color.Transparent else MiuixTheme.colorScheme.background,
        topBar = {
            val headerFg = rememberHeaderForegroundColor()
            TopAppBar(
                title = stringResource(R.string.tab_tools),
                actions = { ScopeRestartActionButton(iconTint = headerFg) },
                scrollBehavior = scrollBehavior,
                color = Color.Transparent,
                titleColor = headerFg,
                largeTitleColor = headerFg,
                subtitleColor = headerFg.copy(alpha = 0.72f),
                modifier = Modifier.headerBlur(hazeState, hazeStyle),
            )
        },
        contentWindowInsets = WindowInsets.systemBars,
    ) { padding ->
        val listState = rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .headerBlurSource(hazeState),
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + bottomInnerPadding + 12.dp,
                ),
                overscrollEffect = null,
            ) {
            item {
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    AppSwitchPreference(
                        title = stringResource(R.string.tool_hide_lockscreen_music_app),
                        checked = hideLockscreenIcon,
                        onCheckedChange = { hidden ->
                            ToolsSettings.setHideLockscreenMusicApp(context, hidden)
                            hideLockscreenIcon = hidden
                        },
                    )
                    ConditionalToolSwitch(visible = hideLockscreenIcon) {
                        AppSwitchPreference(
                            title = stringResource(R.string.tool_replace_lockscreen_music_app_audio),
                            checked = replaceLockscreenAudio,
                            onCheckedChange = { enabled ->
                                ToolsSettings.setReplaceLockscreenMusicAppAudio(context, enabled)
                                replaceLockscreenAudio = enabled
                                if (enabled) requestAudioPermissionIfNeeded()
                            },
                        )
                    }
                    AppSwitchPreference(
                        title = stringResource(R.string.tool_hide_control_center_music_app),
                        checked = hideControlCenterIcon,
                        onCheckedChange = { hidden ->
                            ToolsSettings.setHideControlCenterMusicApp(context, hidden)
                            hideControlCenterIcon = hidden
                        },
                    )
                    ConditionalToolSwitch(visible = hideControlCenterIcon) {
                        AppSwitchPreference(
                            title = stringResource(R.string.tool_replace_control_center_music_app_audio),
                            checked = replaceControlCenterAudio,
                            onCheckedChange = { enabled ->
                                ToolsSettings.setReplaceControlCenterMusicAppAudio(context, enabled)
                                replaceControlCenterAudio = enabled
                                if (enabled) requestAudioPermissionIfNeeded()
                            },
                        )
                    }
                    AppSwitchPreference(
                        title = stringResource(R.string.tool_hide_fluid_cloud_music_app),
                        checked = hideFluidCloudIcon,
                        onCheckedChange = { hidden ->
                            ToolsSettings.setHideFluidCloudMusicApp(context, hidden)
                            hideFluidCloudIcon = hidden
                        },
                    )
                    ConditionalToolSwitch(visible = hideFluidCloudIcon) {
                        AppSwitchPreference(
                            title = stringResource(R.string.tool_replace_fluid_cloud_music_app_audio),
                            checked = replaceFluidCloudAudio,
                            onCheckedChange = { enabled ->
                                ToolsSettings.setReplaceFluidCloudMusicAppAudio(context, enabled)
                                replaceFluidCloudAudio = enabled
                                if (enabled) requestAudioPermissionIfNeeded()
                            },
                        )
                    }
                    AppSwitchPreference(
                        title = stringResource(R.string.tool_enhance_fluid_cloud_audio_animation),
                        checked = enhanceFluidCloudAudio,
                        onCheckedChange = { enabled ->
                            ToolsSettings.setEnhanceFluidCloudAudioAnimation(context, enabled)
                            enhanceFluidCloudAudio = enabled
                            if (enabled) requestAudioPermissionIfNeeded()
                        },
                    )
                }
            }
        }
            AppVerticalScrollbar(
                state = listState,
                topPadding = padding.calculateTopPadding() + 8.dp,
                bottomPadding = padding.calculateBottomPadding() + bottomInnerPadding + 8.dp,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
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
        content()
    }
}
