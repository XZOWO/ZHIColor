package com.naivety.zhicolor.ui.screen

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naivety.zhicolor.BuildConfig
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.localization.AppLanguage
import com.naivety.zhicolor.ui.components.ActionPreference
import com.naivety.zhicolor.ui.components.AppDialog
import com.naivety.zhicolor.ui.components.AppLinearProgressBar
import com.naivety.zhicolor.ui.components.AppSwitchPreference
import com.naivety.zhicolor.ui.components.AppVerticalScrollbar
import com.naivety.zhicolor.ui.components.DialogAction
import com.naivety.zhicolor.ui.components.DialogActions
import com.naivety.zhicolor.ui.components.DialogBody
import com.naivety.zhicolor.ui.components.GlassCard
import com.naivety.zhicolor.ui.components.GlassMenuItem
import com.naivety.zhicolor.ui.components.GlassSectionTitle
import com.naivety.zhicolor.ui.components.Interactive3DGlassCard
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.motion.PredictiveBackPage
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.headerBlur
import com.naivety.zhicolor.ui.theme.headerBlurSource
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurState
import com.naivety.zhicolor.ui.theme.rememberHeaderBlurStyle
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import com.naivety.zhicolor.update.UpdateCheckStatus
import com.naivety.zhicolor.update.UpdateTaskPhase
import com.naivety.zhicolor.update.UpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class AboutPage { LANGUAGE, LICENSES, CREDITS, GPL, APACHE, LGPL, NOTICES }

private const val URL_GITHUB = "https://github.com/XZOWO/ZHIColor"
private const val URL_AFDIAN = "https://www.ifdian.net/a/XZOWO"
private const val URL_QQ_GROUP = "https://qun.qq.com/universal-share/share?ac=1&authKey=XF%2BPdk7snLnIgNXJcJ%2Fk%2BgnnnhqkaZMGQj7zTMsbs0t%2BaIxusC7x9%2BzROdVGelJW&busi_data=eyJncm91cENvZGUiOiIyMjg1Njc3NDIiLCJ0b2tlbiI6IkdKK0xGZHRXbnhkc1VrNFJNdERLQWttWG5qbFNONmhicSsrRXNRNTM1d1VOTXZYL29Hejd1WHh3ZUdVbGx2cSsiLCJ1aW4iOiIyNjgxODA5ODA1In0%3D&data=ivy2g_RE6L62kuuQqxNI6oE1DuBEAFES2wj_7aR59T55mKrCSDw7nYPPmgOtS1AUOz9rSkqzBW7hAdv2WyTsaQ&svctype=4&tempid=h5_group_info"
private const val URL_COOLAPK = "https://www.coolapk.com/u/12965336"

@Composable
fun AboutScreen(
    bottomInnerPadding: Dp = 0.dp,
    updates: UpdateViewModel,
    onChildPageActiveChanged: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val uriHandler = LocalUriHandler.current
    val coroutine = rememberCoroutineScope()
    var subPage by rememberSaveable { mutableStateOf("root") }
    var dialogPage by rememberSaveable { mutableStateOf(AboutPage.LANGUAGE) }
    var dialogVisible by rememberSaveable { mutableStateOf(false) }
    var resetDialogVisible by remember { mutableStateOf(false) }
    val language = AppLanguage.current(context)
    val languageLabels = listOf(stringResource(R.string.about_language_system), "简体中文", "English")

    val exportSettings = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            coroutine.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(BridgeSettings.exportSettings(context).toByteArray())
                        } ?: error("stream")
                    }
                }
                Toast.makeText(
                    context,
                    if (result.isSuccess) resources.getString(R.string.scr_exported) else resources.getString(R.string.scr_export_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    val importSettings = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            coroutine.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { readAboutBackupBytes(it) }
                            ?: error("stream")
                        require(bytes.size <= 4 * 1024 * 1024)
                        BridgeSettings.importSettings(context, bytes.toString(Charsets.UTF_8))
                    }
                }
                Toast.makeText(
                    context,
                    if (result.isSuccess) resources.getString(R.string.scr_imported) else resources.getString(R.string.scr_import_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    fun showDialog(value: AboutPage) {
        dialogPage = value
        dialogVisible = true
    }

    fun visit(url: String) {
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, R.string.about_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    PredictiveBackPage(
        targetState = subPage,
        backTarget = "root",
        onBack = { subPage = "root" },
        label = "about-page",
        onChildActiveChanged = onChildPageActiveChanged,
    ) { destination ->
        when (destination) {
            "update" -> AboutUpdatePage(
                bottomInnerPadding = bottomInnerPadding,
                updates = updates,
                onBack = { subPage = "root" },
                onShowDialog = ::showDialog,
                onVisitUrl = ::visit,
            )
            "logs" -> AboutLogsPage(
                bottomInnerPadding = bottomInnerPadding,
                onBack = { subPage = "root" },
            )
            else -> AboutRootPage(
                bottomInnerPadding = bottomInnerPadding,
                updates = updates,
                languageLabel = languageLabels[language.ordinal],
                onOpenUpdates = { subPage = "update" },
                onShowDialog = ::showDialog,
                onVisitUrl = ::visit,
                onImportSettings = { importSettings.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
                onExportSettings = { exportSettings.launch("ZHIColor-settings.txt") },
                onResetSettings = { resetDialogVisible = true },
                onOpenLogs = { subPage = "logs" },
            )
        }
    }

    AppDialog(
        show = resetDialogVisible,
        title = stringResource(R.string.scr_reset),
        onDismissRequest = { resetDialogVisible = false },
    ) {
        Text(stringResource(R.string.scr_reset_summary), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        DialogActions {
            DialogAction(text = stringResource(R.string.scr_cancel), onClick = { resetDialogVisible = false })
            DialogAction(
                text = stringResource(R.string.scr_confirm),
                destructive = true,
                onClick = {
                    runCatching {
                        BridgeSettings.reset(context)
                        resetDialogVisible = false
                    }.onFailure {
                        Toast.makeText(context, resources.getString(R.string.scr_reset_failed), Toast.LENGTH_SHORT).show()
                    }
                },
            )
        }
    }

    val title = when (dialogPage) {
        AboutPage.LANGUAGE -> stringResource(R.string.about_language)
        AboutPage.LICENSES -> stringResource(R.string.about_licenses)
        AboutPage.CREDITS -> stringResource(R.string.about_credits)
        AboutPage.GPL -> "GNU GPL-3.0"
        AboutPage.APACHE -> "Apache License 2.0"
        AboutPage.LGPL -> "GNU LGPL-3.0"
        AboutPage.NOTICES -> stringResource(R.string.about_notices)
    }
    AppDialog(show = dialogVisible, title = title, onDismissRequest = { dialogVisible = false }) {
        key(dialogPage) {
            when (dialogPage) {
                AboutPage.LANGUAGE -> DialogBody(modifier = Modifier.selectableGroup(), verticalSpacing = 0.dp) {
                    AppLanguage.entries.forEachIndexed { index, value ->
                        GlassMenuItem(title = languageLabels[index], selected = language == value, onClick = {
                            dialogVisible = false
                            AppLanguage.set(context, value)
                        })
                    }
                }
                AboutPage.LICENSES -> DialogBody(verticalSpacing = 0.dp) {
                    ActionPreference("GNU GPL-3.0", summary = "ZHIColor", onClick = { dialogPage = AboutPage.GPL })
                    ActionPreference("Apache License 2.0", summary = "ColorOS Live Lyrics Bridge", onClick = { dialogPage = AboutPage.APACHE })
                    ActionPreference("GNU LGPL-3.0", summary = "DexKit", onClick = { dialogPage = AboutPage.LGPL })
                    ActionPreference(stringResource(R.string.about_notices), onClick = { dialogPage = AboutPage.NOTICES })
                }
                AboutPage.CREDITS -> DialogBody(verticalSpacing = 0.dp) {
                    ActionPreference(
                        "ZHITool",
                        summary = stringResource(R.string.about_credit_zhitool),
                        onClick = { visit("https://github.com/XZOWO/ZHITool") },
                    )
                    ActionPreference(
                        "ColorOS Live Lyrics Bridge",
                        summary = stringResource(R.string.about_credit_bridge),
                        onClick = { visit("https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge") },
                    )
                    ActionPreference(
                        "Lyricon",
                        summary = stringResource(R.string.about_credit_lyricon),
                        onClick = { visit("https://github.com/tomakino/lyricon") },
                    )
                    BasicComponent(title = "AndroidX / Jetpack Compose", summary = stringResource(R.string.about_credit_androidx))
                    BasicComponent(title = "Miuix", summary = stringResource(R.string.about_credit_miuix))
                    BasicComponent(title = "Kyant Backdrop", summary = stringResource(R.string.about_credit_kyant))
                }
                else -> LicenseDocument(
                    when (dialogPage) {
                        AboutPage.GPL -> "licenses/gpl-3.0.txt"
                        AboutPage.APACHE -> "licenses/apache-2.0.txt"
                        AboutPage.LGPL -> "licenses/lgpl-3.0.txt"
                        else -> "licenses/THIRD_PARTY_NOTICES.txt"
                    },
                )
            }
        }
    }
}

@Composable
private fun AboutRootPage(
    bottomInnerPadding: Dp,
    updates: UpdateViewModel,
    languageLabel: String,
    onOpenUpdates: () -> Unit,
    onShowDialog: (AboutPage) -> Unit,
    onVisitUrl: (String) -> Unit,
    onImportSettings: () -> Unit,
    onExportSettings: () -> Unit,
    onResetSettings: () -> Unit,
    onOpenLogs: () -> Unit,
) {
    val density = LocalDensity.current
    val darkFraction = LocalDarkFraction.current
    val latestBadgeColor = lerp(Color(0xFFD48806), Color(0xFFFFD54F), darkFraction)
    val blur = rememberHeaderBlurState()
    val blurStyle = rememberHeaderBlurStyle()
    val headerScroll = MiuixScrollBehavior()
    var headerHeight by remember { mutableStateOf(0.dp) }
    val availableRelease = updates.state.availableRelease

    val scrollState = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().headerBlurSource(blur)
                .nestedScroll(headerScroll.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(top = headerHeight + 8.dp, bottom = bottomInnerPadding + 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 680.dp).fillMaxWidth(),
            ) {
                Interactive3DGlassCard(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth(),
                    cornerRadius = 24.dp,
                    maxTiltDeg = 9.5f,
                    blockHorizontalPagerSwipe = true,
                    onClick = onOpenUpdates,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_brand_generated),
                            contentDescription = null,
                            modifier = Modifier
                                .size(64.dp)
                                .shadow(
                                    elevation = 6.dp,
                                    shape = RoundedCornerShape(16.dp),
                                    ambientColor = Color.Black.copy(alpha = 0.24f),
                                    spotColor = Color.Black.copy(alpha = 0.28f),
                                )
                                .clip(RoundedCornerShape(16.dp)),
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                "ZHIColor",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                stringResource(R.string.about_version_format, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                                fontSize = 14.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (availableRelease != null) {
                                Text(
                                    text = stringResource(R.string.about_latest_version, availableRelease.versionName),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = latestBadgeColor,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                GlassSectionTitle(stringResource(R.string.about_project))
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    ActionPreference(
                        title = stringResource(R.string.about_afdian),
                        summary = stringResource(R.string.about_afdian_summary),
                        onClick = { onVisitUrl(URL_AFDIAN) },
                    )
                    ActionPreference(
                        title = stringResource(R.string.about_qq_group),
                        summary = stringResource(R.string.about_qq_group_summary),
                        onClick = { onVisitUrl(URL_QQ_GROUP) },
                    )
                    ActionPreference(
                        title = stringResource(R.string.about_coolapk),
                        summary = stringResource(R.string.about_coolapk_summary),
                        onClick = { onVisitUrl(URL_COOLAPK) },
                    )
                }

                GlassSectionTitle(stringResource(R.string.about_preferences))
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    ActionPreference(
                        title = stringResource(R.string.about_language),
                        summary = languageLabel,
                        onClick = { onShowDialog(AboutPage.LANGUAGE) },
                    )
                }

                GlassSectionTitle(stringResource(R.string.scr_more))
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    ActionPreference(
                        title = stringResource(R.string.scr_import),
                        onClick = onImportSettings,
                    )
                    ActionPreference(
                        title = stringResource(R.string.scr_export),
                        onClick = onExportSettings,
                    )
                    ActionPreference(
                        title = stringResource(R.string.scr_reset),
                        onClick = onResetSettings,
                    )
                    ActionPreference(
                        title = stringResource(R.string.scr_logs),
                        onClick = onOpenLogs,
                    )
                }
            }
        }
        AppVerticalScrollbar(
            state = scrollState,
            topPadding = headerHeight + 8.dp,
            bottomPadding = bottomInnerPadding + 12.dp,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        val headerFg = rememberHeaderForegroundColor()
        TopAppBar(
            title = stringResource(R.string.about_navigation),
            actions = { ScopeRestartActionButton(iconTint = headerFg) },
            scrollBehavior = headerScroll,
            color = Color.Transparent,
            titleColor = headerFg,
            largeTitleColor = headerFg,
            subtitleColor = headerFg.copy(alpha = 0.72f),
            modifier = Modifier.align(Alignment.TopCenter).headerBlur(blur, blurStyle).onSizeChanged {
                headerHeight = with(density) { it.height.toDp() }
            },
        )
    }
}

@Composable
private fun AboutUpdatePage(
    bottomInnerPadding: Dp,
    updates: UpdateViewModel,
    onBack: () -> Unit,
    onShowDialog: (AboutPage) -> Unit,
    onVisitUrl: (String) -> Unit,
) {
    LaunchedEffect(Unit) { updates.checkIfIdle() }
    val density = LocalDensity.current
    val darkFraction = LocalDarkFraction.current
    val latestBadgeColor = lerp(Color(0xFFD48806), Color(0xFFFFD54F), darkFraction)
    val blur = rememberHeaderBlurState()
    val blurStyle = rememberHeaderBlurStyle()
    val headerScroll = MiuixScrollBehavior()
    var headerHeight by remember { mutableStateOf(0.dp) }
    val scrollState = rememberScrollState()
    val state = updates.state
    val availableRelease = state.availableRelease
    val task = state.task
    val taskBusy = task?.phase in setOf(
        UpdateTaskPhase.DOWNLOADING,
        UpdateTaskPhase.INSTALLING,
        UpdateTaskPhase.SCHEDULED,
    )

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().headerBlurSource(blur)
                .nestedScroll(headerScroll.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(top = headerHeight + 8.dp, bottom = bottomInnerPadding + 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                GlassCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    BasicComponent(
                        title = stringResource(R.string.update_current_version),
                        summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        endActions = {
                            if (availableRelease != null) {
                                Text(
                                    text = stringResource(R.string.about_latest_version, availableRelease.versionName),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = latestBadgeColor,
                                )
                            }
                        },
                    )
                    InfoRow(
                        title = stringResource(R.string.about_application_id),
                        summary = BuildConfig.APPLICATION_ID,
                    )
                    val checkSummary = when {
                        state.checking -> stringResource(R.string.update_checking)
                        availableRelease == null && state.lastCheckStatus == UpdateCheckStatus.CURRENT ->
                            stringResource(R.string.update_current)
                        availableRelease == null && state.lastCheckStatus == UpdateCheckStatus.FAILED ->
                            stringResource(R.string.update_check_failed)
                        else -> null
                    }
                    ActionPreference(
                        title = stringResource(R.string.update_check),
                        summary = checkSummary,
                        enabled = !state.checking && !taskBusy,
                        onClick = updates::checkManually,
                    )
                }

                if (availableRelease != null) {
                    GlassSectionTitle(availableRelease.versionName)
                    GlassCard(Modifier.padding(horizontal = 12.dp)) {
                        if (availableRelease.changelog.isNotBlank()) {
                            Text(
                                text = availableRelease.changelog,
                                fontSize = 14.5.sp,
                                lineHeight = 22.sp,
                                color = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                        }
                        task?.let { currentTask ->
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(currentTask.messageRes),
                                    fontSize = 14.sp,
                                    color = MiuixTheme.colorScheme.onSurface,
                                )
                                if (currentTask.phase == UpdateTaskPhase.DOWNLOADING) {
                                    val percent = currentTask.progressPercent
                                    AppLinearProgressBar(
                                        progress = percent?.let { it / 100f },
                                        height = 5.dp,
                                    )
                                    if (percent != null) {
                                        Text(
                                            text = stringResource(R.string.update_progress_percent, percent),
                                            fontSize = 12.sp,
                                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                            }
                        }
                        if (task?.phase == UpdateTaskPhase.DOWNLOADING) {
                            ActionPreference(
                                title = stringResource(R.string.update_cancel),
                                onClick = updates::cancelDownload,
                            )
                        } else {
                            ActionPreference(
                                title = stringResource(R.string.update_download),
                                enabled = !taskBusy,
                                onClick = updates::downloadAndInstall,
                            )
                        }
                        ActionPreference(
                            title = stringResource(R.string.update_github),
                            onClick = { onVisitUrl(availableRelease.githubUrl) },
                        )
                    }
                } else if (task != null) {
                    GlassCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(
                            text = stringResource(task.messageRes),
                            fontSize = 14.5.sp,
                            color = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                }

                GlassSectionTitle(stringResource(R.string.about_source_code))
                GlassCard(Modifier.padding(horizontal = 12.dp)) {
                    ActionPreference(
                        title = stringResource(R.string.about_github),
                        summary = stringResource(R.string.about_github_summary),
                        onClick = { onVisitUrl(URL_GITHUB) },
                    )
                    ActionPreference(
                        title = stringResource(R.string.about_licenses),
                        onClick = { onShowDialog(AboutPage.LICENSES) },
                    )
                    ActionPreference(
                        title = stringResource(R.string.about_credits),
                        onClick = { onShowDialog(AboutPage.CREDITS) },
                    )
                }
            }
        }
        AppVerticalScrollbar(
            state = scrollState,
            topPadding = headerHeight + 8.dp,
            bottomPadding = bottomInnerPadding + 12.dp,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        val headerFg = rememberHeaderForegroundColor()
        TopAppBar(
            title = "ZHIColor",
            actions = { ScopeRestartActionButton(iconTint = headerFg) },
            scrollBehavior = headerScroll,
            color = Color.Transparent,
            titleColor = headerFg,
            largeTitleColor = headerFg,
            subtitleColor = headerFg.copy(alpha = 0.72f),
            navigationIcon = {
                IconButton(onClick = onBack, minHeight = 48.dp, minWidth = 48.dp) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.scr_back),
                        tint = headerFg,
                        modifier = Modifier.size(28.dp),
                    )
                }
            },
            modifier = Modifier.align(Alignment.TopCenter).headerBlur(blur, blurStyle).onSizeChanged {
                headerHeight = with(density) { it.height.toDp() }
            },
        )
    }
}

@Composable
private fun AboutLogsPage(
    bottomInnerPadding: Dp,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val density = LocalDensity.current
    val blur = rememberHeaderBlurState()
    val blurStyle = rememberHeaderBlurStyle()
    val headerScroll = MiuixScrollBehavior()
    var headerHeight by remember { mutableStateOf(0.dp) }
    val scrollState = rememberScrollState()
    val revision = rememberSettingsRevision()
    val values = remember(revision) { BridgeSettings.debug(context) }
    val labels = listOf(
        stringResource(R.string.scr_logs),
        stringResource(R.string.scr_initialization),
        stringResource(R.string.scr_media),
        stringResource(R.string.scr_lyrics),
        stringResource(R.string.scr_renderer),
        stringResource(R.string.scr_aod),
        stringResource(R.string.scr_player_support),
        stringResource(R.string.scr_performance),
    )
    var connected by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var timedOut by remember { mutableStateOf(false) }

    fun requestStatus() {
        if (pending) return
        val current = ++generation
        pending = true
        connected = false
        timedOut = false
        runCatching {
            BridgeSettings.requestStatus(context) { result ->
                if (current == generation && pending) {
                    connected = result.getInt("module_version_code", 0) > 0
                    pending = false
                }
            }
        }.onFailure {
            if (current == generation) {
                pending = false
                connected = false
                timedOut = true
            }
        }
    }

    DisposableEffect(Unit) { onDispose { generation++; pending = false } }
    LaunchedEffect(revision) { requestStatus() }
    LaunchedEffect(generation, pending) {
        if (pending) {
            val current = generation
            delay(5000)
            if (current == generation && pending) {
                generation++
                pending = false
                connected = false
                timedOut = true
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().headerBlurSource(blur)
                .nestedScroll(headerScroll.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(top = headerHeight + 8.dp, bottom = bottomInnerPadding + 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                GlassCard(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    ActionPreference(
                        title = stringResource(R.string.scr_status),
                        summary = when {
                            pending -> stringResource(R.string.scr_loading)
                            timedOut -> stringResource(R.string.scr_request_timeout)
                            connected -> stringResource(R.string.scr_connected)
                            else -> stringResource(R.string.scr_disconnected)
                        },
                        enabled = !pending,
                        onClick = { requestStatus() },
                    )
                    BridgeSettings.debugKeys().forEachIndexed { index, key ->
                        AppSwitchPreference(
                            title = labels[index],
                            checked = values[key] == true,
                            onCheckedChange = { enabled ->
                                runCatching { BridgeSettings.setDebug(context, key, enabled) }.onFailure {
                                    Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
            }
        }
        AppVerticalScrollbar(
            state = scrollState,
            topPadding = headerHeight + 8.dp,
            bottomPadding = bottomInnerPadding + 12.dp,
            modifier = Modifier.align(Alignment.CenterEnd),
        )
        val headerFg = rememberHeaderForegroundColor()
        TopAppBar(
            title = stringResource(R.string.scr_logs),
            actions = { ScopeRestartActionButton(iconTint = headerFg) },
            scrollBehavior = headerScroll,
            color = Color.Transparent,
            titleColor = headerFg,
            largeTitleColor = headerFg,
            subtitleColor = headerFg.copy(alpha = 0.72f),
            navigationIcon = {
                IconButton(onClick = onBack, minHeight = 48.dp, minWidth = 48.dp) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.scr_back),
                        tint = headerFg,
                        modifier = Modifier.size(28.dp),
                    )
                }
            },
            modifier = Modifier.align(Alignment.TopCenter).headerBlur(blur, blurStyle).onSizeChanged {
                headerHeight = with(density) { it.height.toDp() }
            },
        )
    }
}

private fun readAboutBackupBytes(input: java.io.InputStream): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        require(out.size() + n <= 4 * 1024 * 1024)
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

@Composable
private fun InfoRow(title: String, summary: String) {
    BasicComponent(
        title = title,
        summary = summary,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun LicenseDocument(path: String) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.about_document_unavailable)
    val text by produceState<String?>(null, path, unavailable) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() } }
                .getOrElse { unavailable }
        }
    }
    DialogBody(verticalSpacing = 0.dp) {
        Text(text.orEmpty(), fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.fillMaxWidth())
    }
}
