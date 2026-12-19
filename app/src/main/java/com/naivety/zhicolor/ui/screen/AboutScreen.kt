package com.naivety.zhicolor.ui.screen

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.BuildConfig
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.localization.AppLanguage
import com.naivety.zhicolor.ui.components.AppLinearProgressBar
import com.naivety.zhicolor.ui.components.Interactive3DGlassCard
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.coui.GlassGroup
import com.naivety.zhicolor.ui.components.coui.GroupItemPosition
import com.naivety.zhicolor.ui.components.coui.ZhiBottomSheet
import com.naivety.zhicolor.ui.components.coui.ZhiChoiceItem
import com.naivety.zhicolor.ui.components.coui.ZhiChoiceOption
import com.naivety.zhicolor.ui.components.coui.ZhiCouiScrollPage
import com.naivety.zhicolor.ui.components.coui.ZhiDialog
import com.naivety.zhicolor.ui.components.coui.ZhiDivider
import com.naivety.zhicolor.ui.components.coui.ZhiIcon
import com.naivety.zhicolor.ui.components.coui.ZhiInfoItem
import com.naivety.zhicolor.ui.components.coui.ZhiNavItem
import com.naivety.zhicolor.ui.components.coui.ZhiSwitchItem
import com.naivety.zhicolor.ui.components.coui.resolveGroupPosition
import com.naivety.zhicolor.ui.components.motion.PredictiveBackPage
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import com.naivety.zhicolor.update.UpdateCheckStatus
import com.naivety.zhicolor.update.UpdateTaskPhase
import com.naivety.zhicolor.update.UpdateViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class AboutPage { LICENSES, CREDITS, GPL, APACHE, LGPL, MPL, NOTICES }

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
    var sheetPage by rememberSaveable { mutableStateOf(AboutPage.LICENSES) }
    var sheetVisible by rememberSaveable { mutableStateOf(false) }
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

    fun showSheet(value: AboutPage) {
        sheetPage = value
        sheetVisible = true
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
                onShowSheet = ::showSheet,
                onVisitUrl = ::visit,
            )
            "logs" -> AboutLogsPage(
                bottomInnerPadding = bottomInnerPadding,
                onBack = { subPage = "root" },
            )
            else -> AboutRootPage(
                bottomInnerPadding = bottomInnerPadding,
                updates = updates,
                language = language,
                languageLabels = languageLabels,
                onSelectLanguage = { AppLanguage.set(context, it) },
                onOpenUpdates = { subPage = "update" },
                onVisitUrl = ::visit,
                onImportSettings = { importSettings.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
                onExportSettings = { exportSettings.launch("ZHIColor-settings.txt") },
                onResetSettings = { resetDialogVisible = true },
                onOpenLogs = { subPage = "logs" },
            )
        }
    }

    ZhiDialog(
        visible = resetDialogVisible,
        onDismissRequest = { resetDialogVisible = false },
        title = stringResource(R.string.scr_reset),
        message = stringResource(R.string.scr_reset_summary),
        confirmText = stringResource(R.string.scr_confirm),
        destructiveConfirm = true,
        dismissText = stringResource(R.string.scr_cancel),
        onConfirm = {
            runCatching {
                BridgeSettings.reset(context)
                resetDialogVisible = false
            }.onFailure {
                Toast.makeText(context, resources.getString(R.string.scr_reset_failed), Toast.LENGTH_SHORT).show()
            }
        },
    )

    val sheetTitle = when (sheetPage) {
        AboutPage.LICENSES -> stringResource(R.string.about_licenses)
        AboutPage.CREDITS -> stringResource(R.string.about_credits)
        AboutPage.GPL -> "GNU GPL-3.0"
        AboutPage.APACHE -> "Apache License 2.0"
        AboutPage.LGPL -> "GNU LGPL-3.0"
        AboutPage.MPL -> "Mozilla Public License 2.0"
        AboutPage.NOTICES -> stringResource(R.string.about_notices)
    }
    val backLabel = stringResource(R.string.scr_back)
    val scheme = CouiTheme.colorScheme
    val leadingSheetButton = if (
        sheetPage in setOf(AboutPage.GPL, AboutPage.APACHE, AboutPage.LGPL, AboutPage.MPL, AboutPage.NOTICES)
    ) {
        CouiSheetButton(
            onClick = { sheetPage = AboutPage.LICENSES },
            icon = {
                ZhiIcon(
                    imageVector = CouiIcons.Outlined.Back,
                    contentDescription = backLabel,
                    tint = scheme.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            },
        )
    } else {
        null
    }

    ZhiBottomSheet(
        visible = sheetVisible,
        onDismissRequest = { sheetVisible = false },
        title = sheetTitle,
        leadingButton = leadingSheetButton,
        onPredictiveBack = if (sheetPage in setOf(AboutPage.GPL, AboutPage.APACHE, AboutPage.LGPL, AboutPage.MPL, AboutPage.NOTICES)) {
            { sheetPage = AboutPage.LICENSES }
        } else {
            { sheetVisible = false }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
        ) {
            when (sheetPage) {
                AboutPage.LICENSES -> GlassGroup(insideSheet = true) {
                    ZhiNavItem(
                        title = "GNU GPL-3.0",
                        summary = "ZHIColor",
                        position = GroupItemPosition.First,
                        onClick = { sheetPage = AboutPage.GPL },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = "Apache License 2.0",
                        summary = "ColorOS Live Lyrics Bridge",
                        position = GroupItemPosition.Middle,
                        onClick = { sheetPage = AboutPage.APACHE },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = "GNU LGPL-3.0",
                        summary = "DexKit",
                        position = GroupItemPosition.Middle,
                        onClick = { sheetPage = AboutPage.LGPL },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = "Mozilla Public License 2.0",
                        summary = "COUI-Kit",
                        position = GroupItemPosition.Middle,
                        onClick = { sheetPage = AboutPage.MPL },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.about_notices),
                        position = GroupItemPosition.Last,
                        onClick = { sheetPage = AboutPage.NOTICES },
                    )
                }
                AboutPage.CREDITS -> GlassGroup(insideSheet = true) {
                    ZhiNavItem(
                        title = "ZHITool",
                        summary = stringResource(R.string.about_credit_zhitool),
                        position = GroupItemPosition.First,
                        onClick = { visit("https://github.com/XZOWO/ZHITool") },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = "ColorOS Live Lyrics Bridge",
                        summary = stringResource(R.string.about_credit_bridge),
                        position = GroupItemPosition.Middle,
                        onClick = { visit("https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge") },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = "Lyricon",
                        summary = stringResource(R.string.about_credit_lyricon),
                        position = GroupItemPosition.Middle,
                        onClick = { visit("https://github.com/tomakino/lyricon") },
                    )
                    ZhiDivider()
                    ZhiInfoItem(
                        title = "AndroidX / Jetpack Compose",
                        summary = stringResource(R.string.about_credit_androidx),
                        position = GroupItemPosition.Middle,
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = "COUI-Kit",
                        summary = stringResource(R.string.about_credit_coui),
                        position = GroupItemPosition.Middle,
                        onClick = { visit("https://github.com/ItosEO/COUI-Kit") },
                    )
                    ZhiDivider()
                    ZhiInfoItem(
                        title = "Kyant Backdrop",
                        summary = stringResource(R.string.about_credit_kyant),
                        position = GroupItemPosition.Last,
                    )
                }
                else -> LicenseDocument(
                    when (sheetPage) {
                        AboutPage.GPL -> "licenses/gpl-3.0.txt"
                        AboutPage.APACHE -> "licenses/apache-2.0.txt"
                        AboutPage.LGPL -> "licenses/lgpl-3.0.txt"
                        AboutPage.MPL -> "licenses/mpl-2.0.txt"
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
    language: AppLanguage,
    languageLabels: List<String>,
    onSelectLanguage: (AppLanguage) -> Unit,
    onOpenUpdates: () -> Unit,
    onVisitUrl: (String) -> Unit,
    onImportSettings: () -> Unit,
    onExportSettings: () -> Unit,
    onResetSettings: () -> Unit,
    onOpenLogs: () -> Unit,
) {
    val darkFraction = LocalDarkFraction.current
    val latestBadgeColor = lerp(Color(0xFFD48806), Color(0xFFFFD54F), darkFraction)
    val availableRelease = updates.state.availableRelease
    val headerFg = rememberHeaderForegroundColor()
    val scheme = CouiTheme.colorScheme
    val languageOptions = remember(languageLabels) {
        AppLanguage.entries.mapIndexed { index, entry ->
            ZhiChoiceOption(value = entry, label = languageLabels[index])
        }
    }

    ZhiCouiScrollPage(
        title = stringResource(R.string.about_navigation),
        largeTitle = true,
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        bottomInnerPadding = bottomInnerPadding,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                Interactive3DGlassCard(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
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
                            BasicText(
                                text = "ZHIColor",
                                style = TextStyle(
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface,
                                ),
                            )
                            Spacer(Modifier.height(4.dp))
                            BasicText(
                                text = stringResource(R.string.about_version_format, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                                style = TextStyle(
                                    fontSize = 14.sp,
                                    color = scheme.onSurfaceVariant,
                                ),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (availableRelease != null) {
                                BasicText(
                                    text = stringResource(R.string.about_latest_version, availableRelease.versionName),
                                    style = TextStyle(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = latestBadgeColor,
                                    ),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            ZhiIcon(
                                imageVector = CouiIcons.Outlined.Next,
                                contentDescription = null,
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                GlassGroup(title = stringResource(R.string.about_project)) {
                    ZhiNavItem(
                        title = stringResource(R.string.about_afdian),
                        summary = stringResource(R.string.about_afdian_summary),
                        position = GroupItemPosition.First,
                        onClick = { onVisitUrl(URL_AFDIAN) },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.about_qq_group),
                        summary = stringResource(R.string.about_qq_group_summary),
                        position = GroupItemPosition.Middle,
                        onClick = { onVisitUrl(URL_QQ_GROUP) },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.about_coolapk),
                        summary = stringResource(R.string.about_coolapk_summary),
                        position = GroupItemPosition.Last,
                        onClick = { onVisitUrl(URL_COOLAPK) },
                    )
                }

                GlassGroup(title = stringResource(R.string.about_preferences)) {
                    ZhiChoiceItem(
                        title = stringResource(R.string.about_language),
                        selectedValue = language,
                        options = languageOptions,
                        valueLabel = languageLabels[language.ordinal],
                        position = GroupItemPosition.Single,
                        onSelect = onSelectLanguage,
                    )
                }

                GlassGroup(title = stringResource(R.string.scr_more)) {
                    ZhiNavItem(
                        title = stringResource(R.string.scr_import),
                        position = GroupItemPosition.First,
                        onClick = onImportSettings,
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.scr_export),
                        position = GroupItemPosition.Middle,
                        onClick = onExportSettings,
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.scr_reset),
                        position = GroupItemPosition.Middle,
                        onClick = onResetSettings,
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.scr_logs),
                        position = GroupItemPosition.Last,
                        onClick = onOpenLogs,
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutUpdatePage(
    bottomInnerPadding: Dp,
    updates: UpdateViewModel,
    onBack: () -> Unit,
    onShowSheet: (AboutPage) -> Unit,
    onVisitUrl: (String) -> Unit,
) {
    LaunchedEffect(Unit) { updates.checkIfIdle() }
    val darkFraction = LocalDarkFraction.current
    val latestBadgeColor = lerp(Color(0xFFD48806), Color(0xFFFFD54F), darkFraction)
    val state = updates.state
    val availableRelease = state.availableRelease
    val task = state.task
    val taskBusy = task?.phase in setOf(
        UpdateTaskPhase.DOWNLOADING,
        UpdateTaskPhase.INSTALLING,
        UpdateTaskPhase.SCHEDULED,
    )
    val headerFg = rememberHeaderForegroundColor()
    val scheme = CouiTheme.colorScheme

    ZhiCouiScrollPage(
        title = "ZHIColor",
        largeTitle = true,
        onBack = onBack,
        backContentDescription = stringResource(R.string.scr_back),
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        bottomInnerPadding = bottomInnerPadding,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                GlassGroup {
                    ZhiInfoItem(
                        title = stringResource(R.string.update_current_version),
                        summary = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        value = availableRelease?.let { stringResource(R.string.about_latest_version, it.versionName) },
                        valueColor = latestBadgeColor,
                        position = GroupItemPosition.First,
                    )
                    ZhiDivider()
                    ZhiInfoItem(
                        title = stringResource(R.string.about_application_id),
                        value = BuildConfig.APPLICATION_ID,
                        position = GroupItemPosition.Middle,
                    )
                    val checkSummary = when {
                        state.checking -> stringResource(R.string.update_checking)
                        availableRelease == null && state.lastCheckStatus == UpdateCheckStatus.CURRENT ->
                            stringResource(R.string.update_current)
                        availableRelease == null && state.lastCheckStatus == UpdateCheckStatus.FAILED ->
                            stringResource(R.string.update_check_failed)
                        else -> null
                    }
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.update_check),
                        summary = checkSummary,
                        enabled = !state.checking && !taskBusy,
                        position = GroupItemPosition.Last,
                        onClick = updates::checkManually,
                    )
                }

                if (availableRelease != null) {
                    GlassGroup(title = availableRelease.versionName) {
                        val hasChangelog = availableRelease.changelog.isNotBlank()
                        if (hasChangelog) {
                            BasicText(
                                text = availableRelease.changelog,
                                style = TextStyle(
                                    fontSize = 14.5.sp,
                                    lineHeight = 22.sp,
                                    color = scheme.onSurface,
                                ),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            )
                            ZhiDivider()
                        }
                        task?.let { currentTask ->
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                BasicText(
                                    text = stringResource(currentTask.messageRes),
                                    style = TextStyle(
                                        fontSize = 14.sp,
                                        color = scheme.onSurface,
                                    ),
                                )
                                if (currentTask.phase == UpdateTaskPhase.DOWNLOADING) {
                                    val percent = currentTask.progressPercent
                                    AppLinearProgressBar(
                                        progress = percent?.let { it / 100f },
                                        height = 5.dp,
                                    )
                                    if (percent != null) {
                                        BasicText(
                                            text = stringResource(R.string.update_progress_percent, percent),
                                            style = TextStyle(
                                                fontSize = 12.sp,
                                                color = scheme.onSurfaceVariant,
                                            ),
                                        )
                                    }
                                }
                            }
                            ZhiDivider()
                        }
                        val firstActionPos = if (hasChangelog || task != null) {
                            GroupItemPosition.Middle
                        } else {
                            GroupItemPosition.First
                        }
                        if (task?.phase == UpdateTaskPhase.DOWNLOADING) {
                            ZhiNavItem(
                                title = stringResource(R.string.update_cancel),
                                position = firstActionPos,
                                onClick = updates::cancelDownload,
                            )
                        } else {
                            ZhiNavItem(
                                title = stringResource(R.string.update_download),
                                enabled = !taskBusy,
                                position = firstActionPos,
                                onClick = updates::downloadAndInstall,
                            )
                        }
                        ZhiDivider()
                        ZhiNavItem(
                            title = stringResource(R.string.update_github),
                            position = GroupItemPosition.Last,
                            onClick = { onVisitUrl(availableRelease.githubUrl) },
                        )
                    }
                } else if (task != null) {
                    GlassGroup {
                        BasicText(
                            text = stringResource(task.messageRes),
                            style = TextStyle(
                                fontSize = 14.5.sp,
                                color = scheme.onSurface,
                            ),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                }

                GlassGroup(title = stringResource(R.string.about_source_code)) {
                    ZhiNavItem(
                        title = stringResource(R.string.about_github),
                        summary = stringResource(R.string.about_github_summary),
                        position = GroupItemPosition.First,
                        onClick = { onVisitUrl(URL_GITHUB) },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.about_licenses),
                        position = GroupItemPosition.Middle,
                        onClick = { onShowSheet(AboutPage.LICENSES) },
                    )
                    ZhiDivider()
                    ZhiNavItem(
                        title = stringResource(R.string.about_credits),
                        position = GroupItemPosition.Last,
                        onClick = { onShowSheet(AboutPage.CREDITS) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutLogsPage(
    bottomInnerPadding: Dp,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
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

    DisposableEffect(Unit) {
        onDispose {
            generation++
            pending = false
        }
    }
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

    val headerFg = rememberHeaderForegroundColor()
    ZhiCouiScrollPage(
        title = stringResource(R.string.scr_logs),
        largeTitle = true,
        onBack = onBack,
        backContentDescription = stringResource(R.string.scr_back),
        actions = { ScopeRestartActionButton(iconTint = headerFg) },
        bottomInnerPadding = bottomInnerPadding,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth()) {
                GlassGroup {
                    val total = 1 + labels.size
                    ZhiNavItem(
                        title = stringResource(R.string.scr_status),
                        value = when {
                            pending -> stringResource(R.string.scr_loading)
                            timedOut -> stringResource(R.string.scr_request_timeout)
                            connected -> stringResource(R.string.scr_connected)
                            else -> stringResource(R.string.scr_disconnected)
                        },
                        enabled = !pending,
                        position = resolveGroupPosition(0, total),
                        onClick = { requestStatus() },
                    )
                    BridgeSettings.debugKeys().forEachIndexed { index, key ->
                        ZhiDivider()
                        ZhiSwitchItem(
                            title = labels[index],
                            checked = values[key] == true,
                            position = resolveGroupPosition(1 + index, total),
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
private fun LicenseDocument(path: String) {
    val context = LocalContext.current
    val unavailable = stringResource(R.string.about_document_unavailable)
    val text by produceState<String?>(null, path, unavailable) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() } }
                .getOrElse { unavailable }
        }
    }
    val scheme = CouiTheme.colorScheme
    BasicText(
        text = text.orEmpty(),
        style = TextStyle(
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = scheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
    )
}
