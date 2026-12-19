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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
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
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.switch.Switch
import com.itos.coui.theme.CouiTheme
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
import com.naivety.zhicolor.ui.components.AppLinearProgressBar
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.coui.GlassGroup
import com.naivety.zhicolor.ui.components.coui.GroupItemPosition
import com.naivety.zhicolor.ui.components.coui.ZhiBottomSheet
import com.naivety.zhicolor.ui.components.coui.ZhiCouiPage
import com.naivety.zhicolor.ui.components.coui.ZhiDialog
import com.naivety.zhicolor.ui.components.coui.ZhiDivider
import com.naivety.zhicolor.ui.components.coui.ZhiIcon
import com.naivety.zhicolor.ui.components.coui.ZhiInfoItem
import com.naivety.zhicolor.ui.components.coui.ZhiLoadingSpinner
import com.naivety.zhicolor.ui.components.coui.ZhiTopBarIconButton
import com.naivety.zhicolor.ui.components.coui.zhiSwitchColors
import com.naivety.zhicolor.ui.components.coui.groupItemMinHeight
import com.naivety.zhicolor.ui.components.coui.groupItemVerticalPadding
import com.naivety.zhicolor.ui.components.coui.resolveGroupPosition
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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

    val listState = rememberLazyListState()
    val headerFg = rememberHeaderForegroundColor()
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)

    ZhiCouiPage(
        title = stringResource(R.string.scr_music_apps),
        largeTitle = true,
        onBack = onBack,
        backContentDescription = stringResource(R.string.scr_back),
        actions = {
            val refreshing = ProviderManagerController.refreshing
            ZhiTopBarIconButton(
                onClick = { ProviderManagerController.refreshManually(context) },
                enabled = !refreshing,
                contentDescription = stringResource(R.string.update_check),
            ) {
                if (refreshing) {
                    ZhiLoadingSpinner(
                        modifier = Modifier.size(18.dp),
                        color = headerFg,
                        strokeWidth = 2.dp,
                    )
                } else {
                    ZhiIcon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.update_check),
                        tint = headerFg,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            ScopeRestartActionButton(iconTint = headerFg)
        },
        listState = listState,
        bottomInnerPadding = bottomInnerPadding,
    ) {
        if (assembled.updatablePlugins.isNotEmpty()) {
            item(key = "updates_card") {
                GlassGroup(title = stringResource(R.string.plg_section_updates)) {
                    val hasUpdateAll = assembled.updatablePlugins.size >= 2
                    if (hasUpdateAll) {
                        val allBusy = assembled.updatablePlugins.all {
                            ProviderManagerController.tasks.containsKey(it.pluginKey)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = groupItemMinHeight(GroupItemPosition.First))
                                .padding(groupItemVerticalPadding(GroupItemPosition.First)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                text = stringResource(R.string.plg_updates_summary, assembled.updatablePlugins.size),
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = scheme.onSurfaceVariant,
                                ),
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
                        ZhiDivider()
                    }
                    PluginCatalogItems(
                        plugins = assembled.updatablePlugins,
                        keyPrefix = "upd",
                        hasPrecedingRow = hasUpdateAll,
                        onRowClick = openDetail,
                        onActionClick = startAction,
                        onCancelClick = cancelAction,
                    )
                }
            }
        }

        if (assembled.deviceApps.isEmpty()) {
            item(key = "device_apps_empty") {
                GlassGroup(title = stringResource(R.string.plg_section_device_apps)) {
                    ZhiInfoItem(
                        title = stringResource(R.string.scr_no_music_apps),
                        position = GroupItemPosition.Single,
                    )
                }
            }
        } else {
            item(key = "device_apps_card") {
                GlassGroup(title = stringResource(R.string.plg_section_device_apps)) {
                    assembled.deviceApps.forEachIndexed { idx, item ->
                        if (idx > 0) ZhiDivider(startIndent = 68.dp)
                        val pos = resolveGroupPosition(idx, assembled.deviceApps.size)
                        androidx.compose.runtime.key("dev:${item.playerPackage}") {
                            DeviceMusicAppRow(
                                item = item,
                                task = item.plugin?.let { ProviderManagerController.tasks[it.pluginKey] },
                                position = pos,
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
                                onOpenDetail = { item.plugin?.let(openDetail) },
                                onInstall = { item.plugin?.let(startAction) },
                                onCancel = { item.plugin?.let(cancelAction) },
                            )
                        }
                    }
                }
            }
        }

        if (assembled.universalPlugins.isNotEmpty()) {
            item(key = "universal_card") {
                GlassGroup(title = stringResource(R.string.plg_section_universal)) {
                    PluginCatalogItems(
                        plugins = assembled.universalPlugins,
                        keyPrefix = "uni",
                        hasPrecedingRow = false,
                        onRowClick = openDetail,
                        onActionClick = startAction,
                        onCancelClick = cancelAction,
                    )
                }
            }
        }

        if (assembled.morePlugins.isNotEmpty()) {
            item(key = "more_card") {
                GlassGroup(title = stringResource(R.string.plg_section_more)) {
                    PluginCatalogItems(
                        plugins = assembled.morePlugins,
                        keyPrefix = "more",
                        hasPrecedingRow = false,
                        onRowClick = openDetail,
                        onActionClick = startAction,
                        onCancelClick = cancelAction,
                    )
                }
            }
        }
    }

    val dialogModel = liveSelectedModel ?: retainedModel
    val activeTask = dialogModel?.let { ProviderManagerController.tasks[it.pluginKey] }
    PluginDetailSheet(
        show = liveSelectedModel != null,
        model = dialogModel,
        task = activeTask,
        onRequestUninstall = { pkg ->
            confirmUninstallTitle = dialogModel?.title
            confirmUninstallPkg = pkg
        },
        onInstallOrUpdate = startAction,
        onCancelTask = { key -> ProviderManagerController.cancel(key) },
        onDismiss = {
            confirmUninstallPkg = null
            confirmUninstallTitle = null
            selectedPluginKey = null
        },
    )

    val uninstallTarget = confirmUninstallPkg
    val uninstallTitle = confirmUninstallTitle ?: retainedConfirmTitle ?: dialogModel?.title.orEmpty()
    ZhiDialog(
        visible = uninstallTarget != null,
        onDismissRequest = { confirmUninstallPkg = null },
        title = stringResource(R.string.plg_action_uninstall),
        message = stringResource(R.string.plg_uninstall_confirm, uninstallTitle),
        confirmText = stringResource(R.string.plg_action_uninstall),
        destructiveConfirm = true,
        dismissText = stringResource(R.string.scr_cancel),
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
    )
}

@Composable
private fun PluginCatalogItems(
    plugins: List<PluginUiModel>,
    keyPrefix: String,
    hasPrecedingRow: Boolean,
    onRowClick: (PluginUiModel) -> Unit,
    onActionClick: (PluginUiModel) -> Unit,
    onCancelClick: (PluginUiModel) -> Unit,
) {
    val total = plugins.size + if (hasPrecedingRow) 1 else 0
    plugins.forEachIndexed { idx, plugin ->
        if (idx > 0) ZhiDivider(startIndent = 68.dp)
        val pos = resolveGroupPosition(idx + if (hasPrecedingRow) 1 else 0, total)
        androidx.compose.runtime.key("$keyPrefix:${plugin.pluginKey}") {
            PluginCatalogRow(
                model = plugin,
                task = ProviderManagerController.tasks[plugin.pluginKey],
                preferUpdateBadge = true,
                position = pos,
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
    position: GroupItemPosition,
    onToggleEnabled: (Boolean) -> Unit,
    onOpenDetail: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
) {
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val plugin = item.plugin
    val source = remember { MutableInteractionSource() }
    val rowModifier = if (plugin != null) {
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = groupItemMinHeight(position))
            .couiButtonFeedback(dark = dark, interactionSource = source, list = true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onOpenDetail,
            )
    } else {
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = groupItemMinHeight(position))
    }
    Row(
        modifier = rowModifier.padding(groupItemVerticalPadding(position)),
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
            BasicText(
                text = item.appName,
                style = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (task != null) {
                PluginInlineProgress(task)
            } else if (plugin != null) {
                PluginStatusSubtitle(model = plugin)
            } else if (item.nativeReady) {
                BasicText(
                    text = stringResource(R.string.plg_state_ready),
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    ),
                )
            } else {
                BasicText(
                    text = stringResource(R.string.plg_state_unsupported),
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                    ),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        if (task != null) {
            PluginTaskTrailing(task = task, onCancel = onCancel)
        } else if (item.providerInstalled) {
            Switch(
                checked = item.enabled,
                onCheckedChange = onToggleEnabled,
                dark = dark,
                colors = zhiSwitchColors(dark),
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
    position: GroupItemPosition,
    onRowClick: () -> Unit,
    onActionClick: () -> Unit,
    onCancelClick: () -> Unit,
) {
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = groupItemMinHeight(position))
            .couiButtonFeedback(dark = dark, interactionSource = source, list = true)
            .clickable(
                interactionSource = source,
                indication = null,
                role = Role.Button,
                onClick = onRowClick,
            )
            .padding(groupItemVerticalPadding(position)),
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
            BasicText(
                text = model.title,
                style = TextStyle(
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                ),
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
            ZhiIcon(
                imageVector = CouiIcons.Outlined.Next,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun PluginStatusSubtitle(
    model: PluginUiModel,
    preferUpdateBadge: Boolean = true,
) {
    val scheme = CouiTheme.colorScheme
    val installedVer = model.installedVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
    val remoteVer = model.remoteVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
    if (model.hasUpdate && installedVer != null && remoteVer != null && preferUpdateBadge) {
        VersionPill(text = "$installedVer → $remoteVer", highlighted = true)
    } else if (model.installed && installedVer != null) {
        VersionPill(text = installedVer, highlighted = false)
    } else if (!model.installed && remoteVer != null) {
        VersionPill(text = remoteVer, highlighted = false)
    } else {
        BasicText(
            text = stringResource(if (model.installed) R.string.plg_state_installed else R.string.plg_state_not_installed),
            style = TextStyle(
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
            ),
        )
    }
}

@Composable
private fun VersionPill(
    text: String,
    highlighted: Boolean,
) {
    val dark = LocalEffectiveDark.current
    val scheme = CouiTheme.colorSchemeFor(dark)
    val bgColor = if (highlighted) {
        scheme.controlAccent.copy(alpha = if (dark) 0.22f else 0.12f)
    } else {
        scheme.onSurface.copy(alpha = if (dark) 0.10f else 0.06f)
    }
    val textColor = if (highlighted) scheme.accentOnSurface else scheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 11.sp,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Medium,
                color = textColor,
            ),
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
    val scheme = CouiTheme.colorSchemeFor(dark)
    val source = remember { MutableInteractionSource() }
    val bgColor = if (emphasized) {
        scheme.controlAccent.copy(alpha = if (dark) 0.24f else 0.14f)
    } else {
        scheme.onSurface.copy(alpha = if (dark) 0.12f else 0.07f)
    }.let { if (enabled) it else it.copy(alpha = it.alpha * 0.45f) }
    val fgColor = (if (emphasized) scheme.accentOnSurface else scheme.onSurfaceVariant)
        .let { if (enabled) it else it.copy(alpha = 0.45f) }
    Box(
        modifier = Modifier
            .clip(CouiCapsuleShape)
            .background(bgColor)
            .couiButtonFeedback(dark = dark, interactionSource = source, enabled = enabled)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 13.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text = text,
            style = TextStyle(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = fgColor,
            ),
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
    val scheme = CouiTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        BasicText(
            text = taskStageLabel(task),
            style = TextStyle(
                fontSize = 12.sp,
                color = scheme.accentOnSurface,
            ),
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
    val scheme = CouiTheme.colorSchemeFor(dark)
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
            .background(scheme.onSurface.copy(alpha = if (dark) 0.08f else 0.05f)),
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
            ZhiIcon(
                imageVector = if (universal) Icons.Rounded.Extension else Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PluginDetailSheet(
    show: Boolean,
    model: PluginUiModel?,
    task: ProviderTaskProgress?,
    onRequestUninstall: (String) -> Unit,
    onInstallOrUpdate: (PluginUiModel) -> Unit,
    onCancelTask: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val destructive = CouiDialogDefaults.colors(dark).destructive

    ZhiBottomSheet(
        visible = show && model != null,
        onDismissRequest = onDismiss,
        title = model?.title,
    ) {
        if (model != null) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            ) {
                val installedVer = model.installedVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
                val remoteVer = model.remoteVersionName?.let(ProviderVersionPolicy::normalizeVersionName)
                val detailRows = buildList {
                    add(
                        Triple(
                            stringResource(R.string.plg_detail_installed_version),
                            installedVer ?: stringResource(R.string.plg_state_not_installed),
                            false,
                        ),
                    )
                    if (remoteVer != null) {
                        add(
                            Triple(
                                stringResource(R.string.plg_detail_latest_version),
                                remoteVer,
                                model.hasUpdate,
                            ),
                        )
                    }
                    model.activeProviderPackage?.let { pkg ->
                        add(Triple(stringResource(R.string.plg_detail_package), pkg, false))
                    }
                }
                GlassGroup(insideSheet = true) {
                    detailRows.forEachIndexed { idx, (label, value, highlighted) ->
                        if (idx > 0) ZhiDivider()
                        ZhiInfoItem(
                            title = label,
                            value = value,
                            valueColor = if (highlighted) scheme.accentOnSurface else scheme.onSurfaceVariant,
                            position = resolveGroupPosition(idx, detailRows.size),
                        )
                    }
                }
                if (model.hasLegacyDuplicate && model.installedLegacy != null) {
                    GlassGroup(insideSheet = true) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    text = stringResource(R.string.plg_detail_legacy_notice),
                                    style = TextStyle(fontSize = 14.sp, color = scheme.onSurface),
                                )
                                BasicText(
                                    text = model.installedLegacy.packageName,
                                    style = TextStyle(fontSize = 12.sp, color = scheme.onSurfaceVariant),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            PluginActionPill(
                                text = stringResource(R.string.plg_action_uninstall_legacy),
                                emphasized = true,
                                enabled = task == null,
                                onClick = { onRequestUninstall(model.installedLegacy.packageName) },
                            )
                        }
                    }
                }
                if (task != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = CouiPageDefaults.horizontalMargin, vertical = 12.dp),
                    ) {
                        PluginInlineProgress(task)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CouiPageDefaults.horizontalMargin, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when {
                        task != null && (task.stage == ProviderTaskStage.QUEUED ||
                            task.stage == ProviderTaskStage.CONNECTING ||
                            task.stage == ProviderTaskStage.DOWNLOADING) -> {
                            Button(
                                modifier = Modifier.weight(1f),
                                text = stringResource(R.string.scr_cancel),
                                onClick = { onCancelTask(model.pluginKey) },
                                style = CouiButtonStyle.Secondary,
                                dark = dark,
                            )
                        }
                        task == null && model.activeProviderPackage != null -> {
                            Button(
                                modifier = Modifier.weight(1f),
                                text = stringResource(R.string.plg_action_uninstall),
                                onClick = { onRequestUninstall(model.activeProviderPackage) },
                                style = CouiButtonStyle.Primary,
                                colors = CouiButtonDefaults.primaryColors(destructive),
                                dark = dark,
                            )
                        }
                    }
                    when {
                        model.hasUpdate && model.remoteAsset != null -> {
                            Button(
                                modifier = Modifier.weight(1f),
                                text = stringResource(R.string.plg_action_update),
                                enabled = task == null,
                                onClick = { onInstallOrUpdate(model) },
                                style = CouiButtonStyle.Primary,
                                dark = dark,
                            )
                        }
                        !model.installed && model.remoteAsset != null -> {
                            Button(
                                modifier = Modifier.weight(1f),
                                text = stringResource(R.string.plg_action_install),
                                enabled = task == null,
                                onClick = { onInstallOrUpdate(model) },
                                style = CouiButtonStyle.Primary,
                                dark = dark,
                            )
                        }
                        else -> {
                            Button(
                                modifier = Modifier.weight(1f),
                                text = stringResource(R.string.plg_action_close),
                                onClick = onDismiss,
                                style = CouiButtonStyle.Secondary,
                                dark = dark,
                            )
                        }
                    }
                }
            }
        }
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
