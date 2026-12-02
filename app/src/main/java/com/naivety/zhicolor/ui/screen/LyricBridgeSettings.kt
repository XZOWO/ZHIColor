package com.naivety.zhicolor.ui.screen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.MusicAppCatalog
import com.naivety.zhicolor.provider.AssembledPluginsUi
import com.naivety.zhicolor.provider.DeviceMusicAppItem
import com.naivety.zhicolor.provider.PluginUiModel
import com.naivety.zhicolor.provider.ProviderCatalogAssembler
import com.naivety.zhicolor.provider.ProviderManagerController
import com.naivety.zhicolor.provider.ProviderTaskProgress
import com.naivety.zhicolor.provider.ProviderTaskStage
import com.naivety.zhicolor.provider.ProviderVersionPolicy
import com.naivety.zhicolor.ui.components.AppDialog
import com.naivety.zhicolor.ui.components.AppLinearProgressBar
import com.naivety.zhicolor.ui.components.AppSwitch
import com.naivety.zhicolor.ui.components.AppVerticalScrollbar
import com.naivety.zhicolor.ui.components.DialogAction
import com.naivety.zhicolor.ui.components.DialogActions
import com.naivety.zhicolor.ui.components.DialogBody
import com.naivety.zhicolor.ui.components.GlassCard
import com.naivety.zhicolor.ui.components.GlassSectionTitle
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import com.naivety.zhicolor.ui.theme.headerBlur
import com.naivety.zhicolor.ui.theme.headerBlurSource
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurState
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurStyle
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/** Standalone Music Plugins page hosted directly by PredictiveBackPage for seamless edge-back motion. */
@Composable
internal fun MusicPluginsScreen(
    bottomInnerPadding: Dp,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val owner = LocalLifecycleOwner.current
    val revision = rememberSettingsRevision()
    val pkgRevision = ProviderManagerController.catalogRevision
    val remoteCatalog = ProviderManagerController.remoteCatalog
    var pkgTick by remember { mutableIntStateOf(0) }

    DisposableEffect(context, owner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                MusicAppCatalog.invalidate()
                ProviderManagerController.recomputeUpdatesInBackground(c)
                pkgTick++
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                MusicAppCatalog.invalidate()
                ProviderManagerController.recomputeUpdatesInBackground(context)
                pkgTick++
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            context.unregisterReceiver(receiver)
            owner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        ProviderManagerController.ensureLoaded(context)
    }

    LaunchedEffect(Unit) {
        ProviderManagerController.events.collect { toast ->
            val message = if (toast.argInt != null) {
                resources.getString(toast.messageRes, toast.argInt)
            } else {
                resources.getString(toast.messageRes)
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    val assembled by produceState(
        initialValue = ProviderManagerController.lastAssembled
            ?: AssembledPluginsUi(emptyList(), emptyList(), emptyList(), emptyList()),
        remoteCatalog,
        revision,
        pkgRevision,
        pkgTick,
    ) {
        val result = withContext(Dispatchers.IO) {
            val apps = MusicAppCatalog.installed(context)
            val input = ProviderCatalogAssembler.loadInput(context, apps, remoteCatalog)
            ProviderCatalogAssembler.assemble(input) { resId -> resources.getString(resId) }
        }
        value = result
        ProviderManagerController.cacheAssembled(result)
    }

    var selectedPluginKey by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmUninstallPkg by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmUninstallTitle by rememberSaveable { mutableStateOf<String?>(null) }

    val liveSelectedModel = remember(selectedPluginKey, assembled) {
        val key = selectedPluginKey ?: return@remember null
        findPluginByKey(assembled, key)
    }

    var retainedModel by remember { mutableStateOf<PluginUiModel?>(null) }
    var retainedConfirmTitle by remember { mutableStateOf<String?>(null) }
    SideEffect {
        if (liveSelectedModel != null) retainedModel = liveSelectedModel
        if (confirmUninstallPkg != null && confirmUninstallTitle != null) {
            retainedConfirmTitle = confirmUninstallTitle
        }
    }

    val openDetail: (PluginUiModel) -> Unit = { plugin ->
        confirmUninstallPkg = null
        confirmUninstallTitle = null
        selectedPluginKey = plugin.pluginKey
    }
    val startAction: (PluginUiModel) -> Unit = { plugin ->
        ProviderManagerController.installOrUpdate(context, plugin)
    }
    val cancelAction: (PluginUiModel) -> Unit = { plugin ->
        ProviderManagerController.cancel(plugin.pluginKey)
    }

    val scroll = MiuixScrollBehavior()
    val haze = rememberHeaderBlurState()
    val hazeStyle = rememberHeaderBlurStyle()

    Scaffold(
        containerColor = if (LocalArtworkBackgroundActive.current) Color.Transparent else MiuixTheme.colorScheme.background,
        topBar = {
            val headerFg = rememberHeaderForegroundColor()
            TopAppBar(
                title = stringResource(R.string.scr_music_apps),
                scrollBehavior = scroll,
                color = Color.Transparent,
                titleColor = headerFg,
                largeTitleColor = headerFg,
                subtitleColor = headerFg.copy(alpha = 0.72f),
                modifier = Modifier.headerBlur(haze, hazeStyle),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        minHeight = 48.dp,
                        minWidth = 48.dp,
                    ) {
                        Icon(
                            Icons.Rounded.ChevronLeft,
                            contentDescription = stringResource(R.string.scr_back),
                            tint = headerFg,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                },
                actions = {
                    val refreshing = ProviderManagerController.refreshing
                    IconButton(
                        onClick = { ProviderManagerController.refreshManually(context) },
                        enabled = !refreshing,
                        minHeight = 48.dp,
                        minWidth = 48.dp,
                    ) {
                        if (refreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = headerFg,
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.update_check),
                                tint = headerFg,
                            )
                        }
                    }
                    ScopeRestartActionButton(iconTint = headerFg)
                },
            )
        },
    ) { padding ->
        val listState = rememberLazyListState()
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .nestedScroll(scroll.nestedScrollConnection)
                    .headerBlurSource(haze),
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 12.dp,
                    bottom = padding.calculateBottomPadding() + bottomInnerPadding + 12.dp,
                ),
                overscrollEffect = null,
            ) {
            if (assembled.updatablePlugins.isNotEmpty()) {
                item(key = "updates_header") {
                    GlassSectionTitle(stringResource(R.string.plg_section_updates))
                }
                item(key = "updates_card") {
                    GlassCard(Modifier.padding(horizontal = 12.dp)) {
                        if (assembled.updatablePlugins.size >= 2) {
                            val allBusy = assembled.updatablePlugins.all {
                                ProviderManagerController.tasks.containsKey(it.pluginKey)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.plg_updates_summary, assembled.updatablePlugins.size),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(12.dp))
                                PluginActionPill(
                                    text = stringResource(R.string.plg_update_all),
                                    emphasized = true,
                                    enabled = !allBusy,
                                    onClick = {
                                        ProviderManagerController.updateAll(context, assembled.updatablePlugins)
                                    },
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .height(0.5.dp)
                                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                            )
                        }
                        PluginCatalogItems(
                            plugins = assembled.updatablePlugins,
                            keyPrefix = "upd",
                            onRowClick = openDetail,
                            onActionClick = startAction,
                            onCancelClick = cancelAction,
                        )
                    }
                }
            }

            item(key = "device_apps_header") {
                GlassSectionTitle(stringResource(R.string.plg_section_device_apps))
            }
            if (assembled.deviceApps.isEmpty()) {
                item(key = "device_apps_empty") {
                    GlassCard(Modifier.padding(horizontal = 12.dp)) {
                        BasicComponent(title = stringResource(R.string.scr_no_music_apps))
                    }
                }
            } else {
                item(key = "device_apps_card") {
                    GlassCard(Modifier.padding(horizontal = 12.dp)) {
                        assembled.deviceApps.forEach { item ->
                            androidx.compose.runtime.key("dev:${item.playerPackage}") {
                                DeviceMusicAppRow(
                                    item = item,
                                    task = item.plugin?.let { ProviderManagerController.tasks[it.pluginKey] },
                                    onToggleEnabled = { enabled ->
                                        runCatching {
                                            BridgeSettings.setPlayerEnabled(context, item.playerPackage, enabled)
                                        }.onFailure {
                                            Toast.makeText(
                                                context,
                                                resources.getString(R.string.scr_save_failed),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    onOpenDetail = {
                                        item.plugin?.let(openDetail)
                                    },
                                    onInstall = {
                                        item.plugin?.let(startAction)
                                    },
                                    onCancel = {
                                        item.plugin?.let(cancelAction)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (assembled.universalPlugins.isNotEmpty()) {
                item(key = "universal_header") {
                    GlassSectionTitle(stringResource(R.string.plg_section_universal))
                }
                item(key = "universal_card") {
                    GlassCard(Modifier.padding(horizontal = 12.dp)) {
                        PluginCatalogItems(
                            plugins = assembled.universalPlugins,
                            keyPrefix = "uni",
                            onRowClick = openDetail,
                            onActionClick = startAction,
                            onCancelClick = cancelAction,
                        )
                    }
                }
            }

            if (assembled.morePlugins.isNotEmpty()) {
                item(key = "more_header") {
                    GlassSectionTitle(stringResource(R.string.plg_section_more))
                }
                item(key = "more_card") {
                    GlassCard(Modifier.padding(horizontal = 12.dp)) {
                        PluginCatalogItems(
                            plugins = assembled.morePlugins,
                            keyPrefix = "more",
                            onRowClick = openDetail,
                            onActionClick = startAction,
                            onCancelClick = cancelAction,
                        )
                    }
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

    val dialogModel = liveSelectedModel ?: retainedModel
    val activeTask = dialogModel?.let { ProviderManagerController.tasks[it.pluginKey] }
    PluginDetailDialog(
        show = liveSelectedModel != null,
        model = dialogModel,
        task = activeTask,
        onRequestUninstall = { pkg ->
            confirmUninstallTitle = dialogModel?.title
            confirmUninstallPkg = pkg
        },
        onInstallOrUpdate = startAction,
        onCancelTask = { key ->
            ProviderManagerController.cancel(key)
        },
        onDismiss = {
            confirmUninstallPkg = null
            confirmUninstallTitle = null
            selectedPluginKey = null
        },
        onDismissFinished = {
            if (selectedPluginKey == null) {
                retainedModel = null
            }
        },
    )

    val uninstallTarget = confirmUninstallPkg
    val uninstallTitle = confirmUninstallTitle ?: retainedConfirmTitle ?: dialogModel?.title.orEmpty()
    PluginUninstallConfirmDialog(
        show = uninstallTarget != null,
        pluginTitle = uninstallTitle,
        onCancel = {
            confirmUninstallPkg = null
        },
        onConfirm = {
            val pkg = confirmUninstallPkg
            val key = selectedPluginKey ?: dialogModel?.pluginKey
            confirmUninstallPkg = null
            confirmUninstallTitle = null
            selectedPluginKey = null
            if (key != null && pkg != null) {
                ProviderManagerController.uninstall(context, key, pkg)
            }
        },
        onDismissFinished = {
            if (confirmUninstallPkg == null) {
                confirmUninstallTitle = null
                retainedConfirmTitle = null
            }
        },
    )
}

@Composable
private fun PluginCatalogItems(
    plugins: List<PluginUiModel>,
    keyPrefix: String,
    onRowClick: (PluginUiModel) -> Unit,
    onActionClick: (PluginUiModel) -> Unit,
    onCancelClick: (PluginUiModel) -> Unit,
) {
    plugins.forEach { plugin ->
        androidx.compose.runtime.key("$keyPrefix:${plugin.pluginKey}") {
            PluginCatalogRow(
                model = plugin,
                task = ProviderManagerController.tasks[plugin.pluginKey],
                preferUpdateBadge = true,
                onRowClick = { onRowClick(plugin) },
                onActionClick = { onActionClick(plugin) },
                onCancelClick = { onCancelClick(plugin) },
            )
        }
    }
}

@Composable
private fun DeviceMusicAppRow(
    item: DeviceMusicAppItem,
    task: ProviderTaskProgress?,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenDetail: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    val plugin = item.plugin
    val rowModifier = if (plugin != null) {
        Modifier.fillMaxWidth().clickable(onClick = onOpenDetail)
    } else {
        Modifier.fillMaxWidth()
    }
    Row(
        modifier = rowModifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PluginIcon(
            packageName = item.playerPackage,
            fallbackIconRes = plugin?.fallbackIconRes,
            universal = false,
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = item.appName,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (task != null) {
                PluginInlineProgress(task)
            } else if (plugin != null) {
                PluginStatusSubtitle(model = plugin)
            } else if (item.nativeReady) {
                Text(
                    text = stringResource(R.string.plg_state_ready),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                Text(
                    text = stringResource(R.string.plg_state_unsupported),
                    fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        if (task != null) {
            PluginTaskTrailing(task = task, onCancel = onCancel)
        } else if (item.providerInstalled) {
            AppSwitch(
                checked = item.enabled,
                onCheckedChange = onToggleEnabled,
            )
        } else if (plugin?.remoteAsset != null) {
            PluginActionPill(
                text = stringResource(R.string.plg_action_install),
                emphasized = true,
                onClick = onInstall,
            )
        }
    }
}

@Composable
private fun PluginCatalogRow(
    model: PluginUiModel,
    task: ProviderTaskProgress?,
    preferUpdateBadge: Boolean,
    onRowClick: () -> Unit,
    onActionClick: () -> Unit,
    onCancelClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PluginIcon(
            packageName = model.iconPackageName,
            fallbackIconRes = model.fallbackIconRes,
            universal = model.universal,
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = model.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (task != null) {
                PluginInlineProgress(task)
            } else {
                PluginStatusSubtitle(model = model, preferUpdateBadge = preferUpdateBadge)
            }
        }
        Spacer(Modifier.width(12.dp))
        if (task != null) {
            PluginTaskTrailing(task = task, onCancel = onCancelClick)
        } else if (model.hasUpdate && model.remoteAsset != null) {
            PluginActionPill(
                text = stringResource(R.string.plg_action_update),
                emphasized = true,
                onClick = onActionClick,
            )
        } else if (!model.installed && model.remoteAsset != null) {
            PluginActionPill(
                text = stringResource(R.string.plg_action_install),
                emphasized = true,
                onClick = onActionClick,
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PluginStatusSubtitle(
    model: PluginUiModel,
    preferUpdateBadge: Boolean = true,
) {
    val installedVer = model.installedVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
    val remoteVer = model.remoteVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
    if (model.hasUpdate && installedVer != null && remoteVer != null && preferUpdateBadge) {
        VersionPill(text = "$installedVer → $remoteVer", highlighted = true)
    } else if (model.installed && installedVer != null) {
        VersionPill(text = installedVer, highlighted = false)
    } else if (!model.installed && remoteVer != null) {
        VersionPill(text = remoteVer, highlighted = false)
    } else {
        Text(
            text = stringResource(if (model.installed) R.string.plg_state_installed else R.string.plg_state_not_installed),
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun VersionPill(
    text: String,
    highlighted: Boolean,
) {
    val dark = LocalEffectiveDark.current
    val primary = MiuixTheme.colorScheme.primary
    val bgColor = if (highlighted) {
        primary.copy(alpha = if (dark) 0.22f else 0.12f)
    } else {
        MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.10f else 0.06f)
    }
    val textColor = if (highlighted) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PluginActionPill(
    text: String,
    emphasized: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val dark = LocalEffectiveDark.current
    val primary = MiuixTheme.colorScheme.primary
    val bgColor = if (emphasized) {
        primary.copy(alpha = if (dark) 0.22f else 0.13f)
    } else {
        MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.12f else 0.07f)
    }.let { if (enabled) it else it.copy(alpha = it.alpha * 0.45f) }
    val fgColor = (if (emphasized) primary else MiuixTheme.colorScheme.onSurfaceVariantSummary)
        .let { if (enabled) it else it.copy(alpha = 0.45f) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = fgColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun PluginTaskTrailing(
    task: ProviderTaskProgress,
    onCancel: () -> Unit,
) {
    val cancellable = task.stage == ProviderTaskStage.QUEUED ||
        task.stage == ProviderTaskStage.CONNECTING ||
        task.stage == ProviderTaskStage.DOWNLOADING
    if (cancellable) {
        PluginActionPill(
            text = stringResource(R.string.scr_cancel),
            emphasized = false,
            onClick = onCancel,
        )
    }
}

@Composable
private fun PluginInlineProgress(task: ProviderTaskProgress) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = taskStageLabel(task),
            fontSize = 12.sp,
            color = MiuixTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val progress = if (task.stage == ProviderTaskStage.DOWNLOADING) {
            task.progressPercent?.let { it / 100f }
        } else {
            null
        }
        AppLinearProgressBar(progress = progress, height = 3.dp)
    }
}

@Composable
private fun taskStageLabel(task: ProviderTaskProgress): String = when (task.stage) {
    ProviderTaskStage.QUEUED -> stringResource(R.string.plg_state_queued)
    ProviderTaskStage.CONNECTING -> stringResource(R.string.update_connecting)
    ProviderTaskStage.DOWNLOADING -> {
        val percent = task.progressPercent
        if (percent != null) stringResource(R.string.plg_download_progress, percent)
        else stringResource(R.string.update_downloading)
    }
    ProviderTaskStage.VERIFYING -> stringResource(R.string.update_verifying)
    ProviderTaskStage.VALIDATING -> stringResource(R.string.update_validating)
    ProviderTaskStage.INSTALLING -> stringResource(R.string.plg_state_installing)
    ProviderTaskStage.UNINSTALLING -> stringResource(R.string.plg_state_uninstalling)
}

@Composable
private fun PluginIcon(
    packageName: String?,
    @DrawableRes fallbackIconRes: Int?,
    universal: Boolean,
) {
    val context = LocalContext.current
    val dark = LocalEffectiveDark.current
    val iconBitmap by produceState<ImageBitmap?>(null, packageName, fallbackIconRes, dark) {
        value = withContext(Dispatchers.IO) {
            packageName?.let { loadAppIconBitmap(context.packageManager, it, 120) }
                ?: fallbackIconRes?.let { loadDrawableIconBitmap(context, it, 120) }
        }
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.08f else 0.05f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = iconBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = if (universal) Icons.Rounded.Extension else Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PluginDetailDialog(
    show: Boolean,
    model: PluginUiModel?,
    task: ProviderTaskProgress?,
    onRequestUninstall: (String) -> Unit,
    onInstallOrUpdate: (PluginUiModel) -> Unit,
    onCancelTask: (String) -> Unit,
    onDismiss: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    AppDialog(
        show = show && model != null,
        title = model?.title,
        summary = model?.activeProviderPackage ?: model?.installTargetPackage,
        onDismissRequest = onDismiss,
        onDismissFinished = onDismissFinished,
    ) {
        if (model == null) return@AppDialog

        DialogBody(verticalSpacing = 10.dp) {
            val installedVer = model.installedVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
            val remoteVer = model.remoteVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
            DetailInfoRow(
                label = stringResource(R.string.plg_detail_installed_version),
                value = installedVer ?: stringResource(R.string.plg_state_not_installed),
            )
            if (remoteVer != null) {
                DetailInfoRow(
                    label = stringResource(R.string.plg_detail_latest_version),
                    value = remoteVer,
                    highlighted = model.hasUpdate,
                )
            }
            model.activeProviderPackage?.let { pkg ->
                DetailInfoRow(
                    label = stringResource(R.string.plg_detail_package),
                    value = pkg,
                )
            }
            if (model.hasLegacyDuplicate && model.installedLegacy != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.plg_detail_legacy_notice),
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Text(
                            text = model.installedLegacy.packageName,
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DialogAction(
                        text = stringResource(R.string.plg_action_uninstall_legacy),
                        destructive = true,
                        enabled = task == null,
                        onClick = { onRequestUninstall(model.installedLegacy.packageName) },
                    )
                }
            }
            if (task != null) {
                Spacer(Modifier.height(4.dp))
                PluginInlineProgress(task)
            }
        }

        val startAction: (@Composable RowScope.() -> Unit)? = when {
            task != null && (task.stage == ProviderTaskStage.QUEUED ||
                task.stage == ProviderTaskStage.CONNECTING ||
                task.stage == ProviderTaskStage.DOWNLOADING) -> ({
                DialogAction(
                    text = stringResource(R.string.scr_cancel),
                    onClick = { onCancelTask(model.pluginKey) },
                )
            })
            task == null && model.activeProviderPackage != null -> ({
                DialogAction(
                    text = stringResource(R.string.plg_action_uninstall),
                    destructive = true,
                    onClick = { onRequestUninstall(model.activeProviderPackage) },
                )
            })
            else -> null
        }

        DialogActions(startActions = startAction) {
            if (model.hasUpdate && model.remoteAsset != null) {
                DialogAction(
                    text = stringResource(R.string.plg_action_update),
                    enabled = task == null,
                    onClick = { onInstallOrUpdate(model) },
                )
            } else if (!model.installed && model.remoteAsset != null) {
                DialogAction(
                    text = stringResource(R.string.plg_action_install),
                    enabled = task == null,
                    onClick = { onInstallOrUpdate(model) },
                )
            } else {
                DialogAction(
                    text = stringResource(R.string.plg_action_close),
                    onClick = onDismiss,
                )
            }
        }
    }
}

/** Separate AppDialog prevents predictive-back dismissal from wedging PluginDetailDialog's commitGate. */
@Composable
private fun PluginUninstallConfirmDialog(
    show: Boolean,
    pluginTitle: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    onDismissFinished: () -> Unit,
) {
    AppDialog(
        show = show,
        title = stringResource(R.string.plg_action_uninstall),
        onDismissRequest = onCancel,
        onDismissFinished = onDismissFinished,
    ) {
        Text(
            text = stringResource(R.string.plg_uninstall_confirm, pluginTitle),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 15.sp,
        )
        DialogActions {
            DialogAction(text = stringResource(R.string.scr_cancel), onClick = onCancel)
            DialogAction(
                text = stringResource(R.string.plg_action_uninstall),
                destructive = true,
                onClick = onConfirm,
            )
        }
    }
}

@Composable
private fun DetailInfoRow(
    label: String,
    value: String,
    highlighted: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 14.sp,
            fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
            color = if (highlighted) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun findPluginByKey(assembled: AssembledPluginsUi, key: String): PluginUiModel? =
    assembled.updatablePlugins.firstOrNull { it.pluginKey == key }
        ?: assembled.deviceApps.firstOrNull { it.plugin?.pluginKey == key }?.plugin
        ?: assembled.universalPlugins.firstOrNull { it.pluginKey == key }
        ?: assembled.morePlugins.firstOrNull { it.pluginKey == key }

private fun loadAppIconBitmap(pm: PackageManager, packageName: String, sizePx: Int): ImageBitmap? = runCatching {
    renderDrawableToBitmap(pm.getApplicationIcon(packageName), sizePx)
}.getOrNull()

private fun loadDrawableIconBitmap(
    context: Context,
    @DrawableRes resId: Int,
    sizePx: Int,
): ImageBitmap? = runCatching {
    val drawable = ContextCompat.getDrawable(context, resId) ?: return@runCatching null
    renderDrawableToBitmap(drawable, sizePx)
}.getOrNull()

/** Rasterizes adaptive icons full-bleed using their 72/108dp safe zone to avoid OS-mask corner gaps. */
private fun renderDrawableToBitmap(drawable: Drawable, sizePx: Int): ImageBitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        val src = drawable.bitmap
        val scaled = if (src.width == sizePx && src.height == sizePx) src
        else Bitmap.createScaledBitmap(src, sizePx, sizePx, true)
        return scaled.asImageBitmap()
    }
    val bitmap = createBitmap(sizePx, sizePx)
    val canvas = Canvas(bitmap)
    if (drawable is AdaptiveIconDrawable &&
        (drawable.background != null || drawable.foreground != null)
    ) {
        val inset = sizePx / 4
        val left = -inset
        val top = -inset
        val right = sizePx + inset
        val bottom = sizePx + inset
        drawable.background?.let { bg ->
            bg.setBounds(left, top, right, bottom)
            bg.draw(canvas)
        }
        drawable.foreground?.let { fg ->
            fg.setBounds(left, top, right, bottom)
            fg.draw(canvas)
        }
        return bitmap.asImageBitmap()
    }
    drawable.setBounds(0, 0, sizePx, sizePx)
    drawable.draw(canvas)
    return bitmap.asImageBitmap()
}
