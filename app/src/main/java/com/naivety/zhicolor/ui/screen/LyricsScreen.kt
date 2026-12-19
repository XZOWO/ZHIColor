package com.naivety.zhicolor.ui.screen

import android.os.Bundle
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.R
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.HomeCardLyricBridge
import com.naivety.zhicolor.bridge.LyricAppearanceSettings
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkSettingsRepository
import com.naivety.zhicolor.provider.ProviderManagerController
import com.naivety.zhicolor.ui.components.ScopeRestartActionButton
import com.naivety.zhicolor.ui.components.coui.GlassGroup
import com.naivety.zhicolor.ui.components.coui.GroupItemPosition
import com.naivety.zhicolor.ui.components.coui.ZhiBottomSheet
import com.naivety.zhicolor.ui.components.coui.ZhiCouiPage
import com.naivety.zhicolor.ui.components.coui.ZhiDialog
import com.naivety.zhicolor.ui.components.coui.ZhiDivider
import com.naivety.zhicolor.ui.components.coui.ZhiInfoItem
import com.naivety.zhicolor.ui.components.coui.ZhiMenu
import com.naivety.zhicolor.ui.components.coui.ZhiNavItem
import com.naivety.zhicolor.ui.components.coui.ZhiSegmentedControl
import com.naivety.zhicolor.ui.components.coui.ZhiSliderItem
import com.naivety.zhicolor.ui.components.coui.ZhiSwitchItem
import com.naivety.zhicolor.ui.components.coui.groupItemMinHeight
import com.naivety.zhicolor.ui.components.coui.groupItemVerticalPadding
import com.naivety.zhicolor.ui.components.coui.resolveGroupPosition
import com.naivety.zhicolor.ui.components.motion.PredictiveBackPage
import com.naivety.zhicolor.ui.theme.rememberHeaderForegroundColor
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

@Composable
fun LyricsScreen(bottomInnerPadding: Dp = 0.dp, onChildPageActiveChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val revision = rememberSettingsRevision()
    val appearance = remember(revision) { LyricAppearanceSettings.load(context) }
    val takeover = remember(revision) { BridgeSettings.enabled(context) }
    val perAppAlignment = remember(revision) { BridgeSettings.perAppAlignmentEnabled(context) }
    val musicApps = rememberMusicApps(revision)
    val groups = lyricGroups()
    val draft = remember { mutableStateMapOf<String, Any>().apply { putAll(BridgeSettings.values(context)) } }
    LaunchedEffect(revision) {
        draft.clear()
        draft.putAll(BridgeSettings.values(context))
    }
    LaunchedEffect(Unit) { ProviderManagerController.ensureLoaded(context) }
    var page by rememberSaveable { mutableStateOf("root") }
    fun save() {
        runCatching { BridgeSettings.save(context, draft.toMap()) }.onFailure {
            draft.clear()
            draft.putAll(BridgeSettings.values(context))
            Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
        }
    }
    fun updateAppearance(block: () -> Unit) {
        runCatching(block).onFailure {
            Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
        }
    }
    val titles = mapOf(
        "root" to stringResource(R.string.scr_lyrics),
        "media" to stringResource(R.string.scr_media),
        "immersive" to stringResource(R.string.scr_immersive_lyrics),
        "translation" to stringResource(R.string.scr_translation),
        "cleanup" to stringResource(R.string.scr_cleanup),
    )

    PredictiveBackPage(
        targetState = page,
        backTarget = "root",
        onBack = { page = "root" },
        label = "lyric-settings-page",
        onChildActiveChanged = onChildPageActiveChanged,
    ) { destination ->
        when (destination) {
            "artwork" -> DynamicArtworkScreen(bottomInnerPadding = bottomInnerPadding, onBack = { page = "root" })
            "bridge" -> MusicPluginsScreen(bottomInnerPadding = bottomInnerPadding, onBack = { page = "root" })
            else -> {
                val listState = rememberLazyListState()
                val headerFg = rememberHeaderForegroundColor()
                ZhiCouiPage(
                    title = titles[destination] ?: stringResource(R.string.scr_lyrics),
                    largeTitle = true,
                    onBack = if (destination != "root") { { page = "root" } } else null,
                    backContentDescription = stringResource(R.string.scr_back),
                    actions = { ScopeRestartActionButton(iconTint = headerFg) },
                    listState = listState,
                    bottomInnerPadding = bottomInnerPadding,
                ) {
                    if (destination == "root") {
                        item(key = "lyric_takeover") {
                            GlassGroup {
                                val updatablePluginsCount = ProviderManagerController.updatableCount
                                ZhiSwitchItem(
                                    title = stringResource(R.string.scr_lyric_bridge),
                                    checked = takeover,
                                    position = GroupItemPosition.First,
                                    onCheckedChange = { enabled ->
                                        runCatching { BridgeSettings.setEnabled(context, enabled) }.onFailure {
                                            Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                                ZhiDivider()
                                ZhiNavItem(
                                    title = stringResource(R.string.scr_music_apps),
                                    summary = if (updatablePluginsCount > 0) {
                                        stringResource(R.string.plg_updates_summary, updatablePluginsCount)
                                    } else {
                                        null
                                    },
                                    position = GroupItemPosition.Middle,
                                    onClick = { page = "bridge" },
                                )
                                ZhiDivider()
                                ZhiNavItem(
                                    title = stringResource(R.string.scr_media),
                                    position = GroupItemPosition.Middle,
                                    onClick = { page = "media" },
                                )
                                ZhiDivider()
                                ZhiNavItem(
                                    title = stringResource(R.string.scr_immersive_lyrics),
                                    value = stringResource(
                                        if (appearance.immersiveLyricControls) R.string.art_status_on else R.string.art_status_off,
                                    ),
                                    position = GroupItemPosition.Last,
                                    onClick = { page = "immersive" },
                                )
                            }
                        }
                        item(key = "background_card") {
                            GlassGroup(title = stringResource(R.string.scr_background)) {
                                AppearanceChoice(
                                    title = R.string.scr_background_style,
                                    selected = appearance.background,
                                    includeSystemShapedArtwork = true,
                                    position = GroupItemPosition.First,
                                ) {
                                    LyricAppearanceSettings.setChoice(context, LyricAppearanceSettings.BACKGROUND, it)
                                }
                                AnimatedVisibility(
                                    visible = appearance.background == LyricAppearanceSettings.APPLE,
                                    enter = expandVertically(tween(220)) + fadeIn(tween(160)),
                                    exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
                                ) {
                                    Column {
                                        ZhiDivider()
                                        ZhiSwitchItem(
                                            title = stringResource(R.string.scr_background_animation),
                                            summary = stringResource(R.string.scr_background_animation_summary),
                                            checked = appearance.backgroundAnimation,
                                            position = GroupItemPosition.Middle,
                                            onCheckedChange = { enabled ->
                                                updateAppearance { LyricAppearanceSettings.setBackgroundAnimation(context, enabled) }
                                            },
                                        )
                                        ZhiDivider()
                                        ZhiSwitchItem(
                                            title = stringResource(R.string.scr_card_glow_sync),
                                            checked = appearance.cardGlowSync,
                                            position = GroupItemPosition.Middle,
                                            onCheckedChange = { enabled ->
                                                updateAppearance { LyricAppearanceSettings.setCardGlowSync(context, enabled) }
                                            },
                                        )
                                        ZhiDivider()
                                        ZhiSwitchItem(
                                            title = stringResource(R.string.scr_adaptive_text_color),
                                            checked = appearance.adaptiveTextColor,
                                            position = GroupItemPosition.Middle,
                                            onCheckedChange = { enabled ->
                                                updateAppearance { LyricAppearanceSettings.setAdaptiveTextColor(context, enabled) }
                                            },
                                        )
                                    }
                                }
                                val artworkEnabled = remember(revision) { ArtworkSettingsRepository.load(context).enabled() }
                                ZhiDivider()
                                ZhiNavItem(
                                    title = stringResource(R.string.art_title),
                                    value = stringResource(if (artworkEnabled) R.string.art_status_on else R.string.art_status_off),
                                    position = GroupItemPosition.Last,
                                    onClick = { page = "artwork" },
                                )
                            }
                        }
                        groups.forEach { group ->
                            item(key = "group_" + group.title) {
                                val hasTypographyPrefix = group.fields.any { it.key == "main_font_tenths_sp" }
                                val visibleFields = group.fields.filter {
                                    LyricFieldValuePolicy.isVisible(it.dependsOn, draft)
                                }
                                val alignOptions = listOf(
                                    stringResource(R.string.scr_follow_global),
                                    stringResource(R.string.ov_default),
                                    stringResource(R.string.ov_left),
                                    stringResource(R.string.ov_center),
                                    stringResource(R.string.ov_right),
                                )
                                val alignValues = listOf(
                                    BridgeSettings.ALIGNMENT_FOLLOW_GLOBAL,
                                    HomeCardLyricBridge.ALIGN_DEFAULT,
                                    HomeCardLyricBridge.ALIGN_START,
                                    HomeCardLyricBridge.ALIGN_CENTER,
                                    HomeCardLyricBridge.ALIGN_END,
                                )
                                val hasPerAppBlock = group.fields.any { it.key == "alignment" }
                                GlassGroup(title = group.title) {
                                    var rowIndex = 0
                                    val extraRows = (if (hasTypographyPrefix) 2 else 0) +
                                        (if (hasPerAppBlock) 1 + if (perAppAlignment) musicApps.size.coerceAtLeast(1) else 0 else 0)
                                    val totalRows = visibleFields.size + extraRows

                                    if (hasTypographyPrefix) {
                                        AppearanceChoice(
                                            title = R.string.scr_font,
                                            selected = appearance.font,
                                            position = resolveGroupPosition(rowIndex++, totalRows),
                                        ) {
                                            LyricAppearanceSettings.setChoice(context, LyricAppearanceSettings.FONT, it)
                                        }
                                        ZhiDivider()
                                        AppearanceChoice(
                                            title = R.string.scr_lyric_position,
                                            selected = appearance.position,
                                            position = resolveGroupPosition(rowIndex++, totalRows),
                                        ) {
                                            LyricAppearanceSettings.setChoice(context, LyricAppearanceSettings.POSITION, it)
                                        }
                                        if (visibleFields.isNotEmpty()) ZhiDivider()
                                    }

                                    visibleFields.forEachIndexed { fIdx, field ->
                                        if (fIdx > 0) ZhiDivider()
                                        val maximum = LyricFieldValuePolicy.maximum(field.key, draft, field.max).coerceAtLeast(field.min)
                                        val rowPos = resolveGroupPosition(rowIndex++, totalRows)
                                        LyricFieldRow(
                                            field = field.copy(max = maximum),
                                            value = draft[field.key],
                                            position = rowPos,
                                            onChange = { LyricFieldValuePolicy.update(draft, field.key, it) },
                                            onCommit = { save() },
                                        )
                                        if (field.key == "alignment") {
                                            ZhiDivider()
                                            ZhiSwitchItem(
                                                title = stringResource(R.string.scr_per_app_alignment),
                                                checked = perAppAlignment,
                                                position = resolveGroupPosition(rowIndex++, totalRows),
                                                onCheckedChange = { enabled ->
                                                    updateAppearance { BridgeSettings.setPerAppAlignmentEnabled(context, enabled) }
                                                },
                                            )
                                            AnimatedVisibility(
                                                visible = perAppAlignment,
                                                enter = expandVertically(tween(220)) + fadeIn(tween(160)),
                                                exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
                                            ) {
                                                Column {
                                                    if (musicApps.isEmpty()) {
                                                        ZhiDivider()
                                                        ZhiInfoItem(
                                                            title = stringResource(R.string.scr_no_music_apps),
                                                            position = resolveGroupPosition(rowIndex, totalRows),
                                                        )
                                                    } else {
                                                        musicApps.forEachIndexed { aIdx, app ->
                                                            key("align_" + app.packageName) {
                                                                ZhiDivider()
                                                                val override = remember(revision, app.packageName) {
                                                                    BridgeSettings.playerAlignmentOverride(context, app.packageName)
                                                                }
                                                                val selectedIndex = alignValues.indexOf(override).coerceAtLeast(0)
                                                                val appPos = resolveGroupPosition(rowIndex + aIdx, totalRows)
                                                                ChoiceRow(
                                                                    title = app.name,
                                                                    value = alignOptions[selectedIndex],
                                                                    options = alignOptions,
                                                                    selected = selectedIndex,
                                                                    position = appPos,
                                                                ) { chosen ->
                                                                    val target = alignValues[chosen]
                                                                    updateAppearance {
                                                                        if (target == BridgeSettings.ALIGNMENT_FOLLOW_GLOBAL) {
                                                                            BridgeSettings.followAlignmentDefault(context, app.packageName)
                                                                        } else {
                                                                            BridgeSettings.setPlayerAlignment(context, app.packageName, target)
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item(key = "more_card") {
                            GlassGroup(title = stringResource(R.string.scr_more)) {
                                ZhiNavItem(
                                    title = stringResource(R.string.scr_translation),
                                    position = GroupItemPosition.First,
                                    onClick = { page = "translation" },
                                )
                                ZhiDivider()
                                ZhiNavItem(
                                    title = stringResource(R.string.scr_cleanup),
                                    position = GroupItemPosition.Last,
                                    onClick = { page = "cleanup" },
                                )
                            }
                        }
                    } else if (destination == "media") {
                        item { MediaSettings(appearance, ::updateAppearance) }
                    } else if (destination == "immersive") {
                        item { ImmersiveLyricsSettings(appearance, ::updateAppearance) }
                    } else if (destination == "translation") {
                        item { TranslationSettings() }
                    } else if (destination == "cleanup") {
                        item { CleanupSettings() }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceChoice(
    title: Int,
    selected: Int,
    includeSystemShapedArtwork: Boolean = false,
    position: GroupItemPosition = GroupItemPosition.Single,
    save: (Int) -> Unit,
) {
    val context = LocalContext.current
    val options = listOf(stringResource(R.string.scr_follow_system), stringResource(R.string.scr_apple_style)) +
        if (includeSystemShapedArtwork) listOf(stringResource(R.string.scr_system_shaped_artwork)) else emptyList()
    val failure = stringResource(R.string.scr_save_failed)
    val safeSelected = selected.coerceIn(0, options.lastIndex)
    ChoiceRow(
        title = stringResource(title),
        value = options[safeSelected],
        options = options,
        selected = safeSelected,
        position = position,
    ) { value ->
        runCatching { save(value) }.onFailure { Toast.makeText(context, failure, Toast.LENGTH_SHORT).show() }
    }
}

@Composable
private fun LyricFieldRow(
    field: LyricField,
    value: Any?,
    position: GroupItemPosition = GroupItemPosition.Single,
    onChange: (Any) -> Unit,
    onCommit: () -> Unit,
) {
    val number = (value as? Number)?.toInt() ?: 0
    when (field.kind) {
        "switch" -> ZhiSwitchItem(
            title = field.title,
            checked = value == true,
            position = position,
            onCheckedChange = {
                onChange(it)
                onCommit()
            },
        )
        "choice" -> {
            val index = if (field.optionValues.isEmpty()) {
                number.coerceIn(0, field.options.lastIndex)
            } else {
                field.optionValues.indexOf(number).coerceAtLeast(0)
            }
            ChoiceRow(
                title = field.title,
                value = field.options[index],
                options = field.options,
                selected = index,
                position = position,
            ) {
                onChange(if (field.optionValues.isEmpty()) it else field.optionValues[it])
                onCommit()
            }
        }
        "color" -> ColorRow(
            title = field.title,
            value = value?.toString() ?: "#FFFFFF",
            palette = BridgeSettings.colorPalette(field.key).toList(),
            position = position,
        ) {
            onChange(it)
            onCommit()
        }
        "number" -> TextInputRow(
            title = field.title,
            value = number.toString(),
            numeric = true,
            displayValue = if (number == 0) {
                stringResource(R.string.scr_unlimited)
            } else {
                stringResource(R.string.scr_seconds, number)
            },
            position = position,
        ) {
            onChange(BridgeSettings.parseTimeout(it))
            onCommit()
        }
        else -> {
            val amount = number / field.factor
            val valueText = (if (amount % 1f == 0f) amount.toInt().toString() else "%.1f".format(amount)) + field.unit
            ZhiSliderItem(
                title = field.title,
                value = number.toFloat().coerceIn(field.min.toFloat(), field.max.toFloat()),
                valueRange = field.min.toFloat()..field.max.toFloat(),
                steps = ((field.max - field.min) / field.step - 1).coerceAtLeast(0),
                valueText = valueText,
                position = position,
                onValueChange = { onChange(((it / field.step).roundToInt() * field.step).coerceIn(field.min, field.max)) },
                onValueChangeFinished = onCommit,
            )
        }
    }
}

@Composable
private fun TranslationSettings() {
    val resources = LocalResources.current
    val context = LocalContext.current
    val revision = rememberSettingsRevision()
    val apps = rememberMusicApps(revision).filter { it.providerInstalled }
    val draft = remember { mutableStateMapOf<String, Any>().apply { putAll(BridgeSettings.values(context)) } }
    LaunchedEffect(revision) {
        draft.clear()
        draft.putAll(BridgeSettings.values(context))
    }
    val fields = translationFields()
    val appearance = remember(revision) { LyricAppearanceSettings.load(context) }
    val options = listOf(
        stringResource(R.string.scr_follow_global),
        stringResource(R.string.scr_enabled),
        stringResource(R.string.ov_off),
    )
    fun save() {
        runCatching { BridgeSettings.save(context, draft.toMap()) }.onFailure {
            draft.clear()
            draft.putAll(BridgeSettings.values(context))
            Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
        }
    }
    fun update(action: () -> Unit) {
        runCatching(action).onFailure {
            Toast.makeText(context, resources.getString(R.string.scr_save_failed), Toast.LENGTH_SHORT).show()
        }
    }

    Column {
        GlassGroup {
            val visibleFields = fields.filter { LyricFieldValuePolicy.isVisible(it.dependsOn, draft) }
            val hasButtonAfterDefault = visibleFields.any { it.key == "default_translation_enabled" }
            val totalRows = 1 + visibleFields.size + if (hasButtonAfterDefault) 1 else 0
            var rowIdx = 0

            ZhiSwitchItem(
                title = stringResource(R.string.scr_romanization),
                checked = appearance.romanization,
                position = resolveGroupPosition(rowIdx++, totalRows),
                onCheckedChange = { update { LyricAppearanceSettings.setRomanization(context, it) } },
            )
            visibleFields.forEach { field ->
                key(field.key) {
                    ZhiDivider()
                    val maximum = LyricFieldValuePolicy.maximum(field.key, draft, field.max).coerceAtLeast(field.min)
                    LyricFieldRow(
                        field = field.copy(max = maximum),
                        value = draft[field.key],
                        position = resolveGroupPosition(rowIdx++, totalRows),
                        onChange = { LyricFieldValuePolicy.update(draft, field.key, it) },
                        onCommit = { save() },
                    )
                    if (field.key == "default_translation_enabled") {
                        ZhiDivider()
                        ZhiSwitchItem(
                            title = stringResource(R.string.scr_default_translation_button),
                            checked = BridgeSettings.defaultTranslationButton(context),
                            position = resolveGroupPosition(rowIdx++, totalRows),
                            onCheckedChange = { update { BridgeSettings.setDefaultTranslationButton(context, it) } },
                        )
                    }
                }
            }
        }
        apps.forEach { app ->
            key(app.packageName) {
                val translationMode = if (!BridgeSettings.hasTranslationOverride(context, app.packageName)) {
                    0
                } else if (BridgeSettings.translation(context, app.packageName)) {
                    1
                } else {
                    2
                }
                val buttonMode = if (!BridgeSettings.hasTranslationButtonOverride(context, app.packageName)) {
                    0
                } else if (BridgeSettings.translationButton(context, app.packageName)) {
                    1
                } else {
                    2
                }
                GlassGroup(title = app.name) {
                    ChoiceRow(
                        title = stringResource(R.string.scr_translation),
                        value = options[translationMode],
                        options = options,
                        selected = translationMode,
                        position = GroupItemPosition.First,
                    ) { selected ->
                        update {
                            if (selected == 0) {
                                BridgeSettings.followTranslationDefault(context, app.packageName)
                            } else {
                                BridgeSettings.setTranslationEnabled(context, app.packageName, selected == 1)
                            }
                        }
                    }
                    ZhiDivider()
                    ChoiceRow(
                        title = stringResource(R.string.scr_translation_button),
                        value = options[buttonMode],
                        options = options,
                        selected = buttonMode,
                        position = GroupItemPosition.Last,
                    ) { selected ->
                        update {
                            if (selected == 0) {
                                BridgeSettings.followTranslationButtonDefault(context, app.packageName)
                            } else {
                                BridgeSettings.setTranslationButton(context, app.packageName, selected == 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanupSettings() {
    val resources = LocalResources.current
    val context = LocalContext.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val revision = rememberSettingsRevision()
    val config = remember(revision) { JSONObject(BridgeSettings.cleanup(context)) }
    var snapshot by remember { mutableStateOf(Bundle.EMPTY) }
    var request by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var readMessage by remember { mutableStateOf<String?>(null) }
    var add by remember { mutableStateOf(false) }
    var editingRule by remember { mutableIntStateOf(-1) }
    var newRule by remember { mutableStateOf("") }
    var ruleType by remember { mutableIntStateOf(0) }
    var clearAll by remember { mutableStateOf(false) }
    val track = snapshot.getString("track_key").orEmpty()
    val raw = snapshot.getString("raw_lyric").orEmpty()
    val noTrack = stringResource(R.string.scr_no_track)
    val lines = remember(raw, track, revision) { BridgeSettings.cleanupLines(context, raw, track) }
    fun feedback(message: Int) {
        Toast.makeText(context, resources.getString(message), Toast.LENGTH_SHORT).show()
    }
    fun persist(next: JSONObject): Boolean =
        runCatching { BridgeSettings.saveCleanup(context, next.toString()) }
            .onFailure { feedback(R.string.scr_save_failed) }
            .isSuccess
    fun readSnapshot(expectedTrack: String? = null, action: ((String, Bundle) -> Unit)? = null) {
        if (request) return
        val current = ++generation
        request = true
        readMessage = null
        runCatching {
            BridgeSettings.requestSnapshot(context) { result ->
                if (current != generation || !request) return@requestSnapshot
                request = false
                snapshot = Bundle(result)
                val verifiedTrack = result.getString("track_key").orEmpty()
                if (expectedTrack != null && (expectedTrack.isBlank() || verifiedTrack != expectedTrack)) {
                    readMessage = resources.getString(R.string.scr_track_changed)
                    feedback(R.string.scr_track_changed)
                } else if (action != null) {
                    runCatching { action(verifiedTrack, result) }
                        .onFailure { feedback(R.string.scr_save_failed) }
                }
            }
        }.onFailure {
            if (current == generation) {
                request = false
                readMessage = resources.getString(R.string.scr_read_failed)
                feedback(R.string.scr_read_failed)
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            generation++
            request = false
        }
    }
    LaunchedEffect(generation, request) {
        if (request) {
            val current = generation
            delay(5000)
            if (current == generation && request) {
                generation++
                request = false
                readMessage = resources.getString(R.string.scr_request_timeout)
                feedback(R.string.scr_request_timeout)
            }
        }
    }

    Column {
        GlassGroup {
            val toggles = listOf(
                "copyright" to stringResource(R.string.scr_copyright),
                "production" to stringResource(R.string.scr_production),
                "titleArtist" to stringResource(R.string.scr_title_artist),
            )
            toggles.forEachIndexed { idx, (key, label) ->
                if (idx > 0) ZhiDivider()
                ZhiSwitchItem(
                    title = label,
                    checked = config.optBoolean(key),
                    position = resolveGroupPosition(idx, toggles.size),
                    onCheckedChange = { persist(JSONObject(config.toString()).put(key, it)) },
                )
            }
        }
        GlassGroup(title = stringResource(R.string.scr_current_song)) {
            val lineRowsCount = if (lines.isEmpty()) 1 else lines.size
            val totalSongRows = 4 + lineRowsCount
            var rowIdx = 0

            ZhiInfoItem(
                title = snapshot.getString("title").orEmpty().ifBlank { noTrack },
                summary = snapshot.getString("artist").orEmpty().ifBlank { null },
                position = resolveGroupPosition(rowIdx++, totalSongRows),
            )
            ZhiDivider()
            ZhiNavItem(
                title = if (request) stringResource(R.string.scr_loading) else stringResource(R.string.scr_read_lyrics),
                summary = readMessage,
                enabled = !request,
                position = resolveGroupPosition(rowIdx++, totalSongRows),
                onClick = { readSnapshot() },
            )
            if (lines.isEmpty()) {
                ZhiDivider()
                ZhiInfoItem(
                    title = stringResource(R.string.scr_no_lyrics),
                    position = resolveGroupPosition(rowIdx++, totalSongRows),
                )
            } else {
                lines.forEach { line ->
                    key(line.fingerprint + "_" + line.text) {
                        ZhiDivider()
                        val pos = resolveGroupPosition(rowIdx++, totalSongRows)
                        val lineEnabled = !request && track.isNotBlank()
                        val lineAnchor = rememberCouiMenuAnchor()
                        val lineSource = remember { MutableInteractionSource() }
                        var lineExpanded by remember { mutableStateOf(false) }
                        val firstLineLabel = stringResource(R.string.scr_first_line)
                        val learnRuleLabel = stringResource(R.string.scr_learn_rule)
                        val menuItems = remember(firstLineLabel, learnRuleLabel) {
                            listOf(
                                CouiMenuItem(value = 0, text = firstLineLabel),
                                CouiMenuItem(value = 1, text = learnRuleLabel),
                            )
                        }
                        Box(Modifier.fillMaxWidth()) {
                            Item(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = groupItemMinHeight(pos))
                                    .couiButtonFeedback(
                                        dark = dark,
                                        interactionSource = lineSource,
                                        enabled = lineEnabled,
                                        list = true,
                                        hoverLocked = lineExpanded,
                                    )
                                    .couiMenuAnchor(lineAnchor)
                                    .clickable(
                                        interactionSource = lineSource,
                                        indication = null,
                                        enabled = lineEnabled,
                                        role = Role.Button,
                                        onClick = { lineAnchor.open { lineExpanded = true } },
                                    ),
                                summary = if (line.hidden) {
                                    {
                                        CouiText(
                                            text = stringResource(R.string.scr_hidden),
                                            kind = CouiTextKind.ItemSummary,
                                            color = scheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    null
                                },
                                enabled = lineEnabled,
                                dark = dark,
                                contentPadding = groupItemVerticalPadding(pos),
                            ) {
                                CouiText(
                                    text = line.text,
                                    kind = CouiTextKind.ItemTitle,
                                    color = if (lineEnabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f),
                                )
                            }
                            ZhiMenu(
                                expanded = lineExpanded,
                                onDismissRequest = { lineExpanded = false },
                                items = menuItems,
                                onItemClick = { clicked ->
                                    lineExpanded = false
                                    val expected = track
                                    if (clicked.value == 0) {
                                        readSnapshot(expected) { verified, result ->
                                            val present = BridgeSettings.cleanupLines(
                                                context,
                                                result.getString("raw_lyric").orEmpty(),
                                                verified,
                                            ).any { it.fingerprint == line.fingerprint }
                                            if (present) {
                                                BridgeSettings.setFirstLine(context, verified, line.fingerprint)
                                            } else {
                                                readMessage = resources.getString(R.string.scr_lyrics_changed)
                                                feedback(R.string.scr_lyrics_changed)
                                            }
                                        }
                                    } else {
                                        readSnapshot(expected) { verified, result ->
                                            val present = BridgeSettings.cleanupLines(
                                                context,
                                                result.getString("raw_lyric").orEmpty(),
                                                verified,
                                            ).any { it.fingerprint == line.fingerprint }
                                            if (present) {
                                                runCatching { BridgeSettings.addLearned(context, line.text) }
                                                    .onFailure { feedback(R.string.scr_rule_not_found) }
                                            } else {
                                                readMessage = resources.getString(R.string.scr_lyrics_changed)
                                                feedback(R.string.scr_lyrics_changed)
                                            }
                                        }
                                    }
                                },
                                dark = dark,
                                anchor = lineAnchor,
                                headerText = line.text,
                            )
                        }
                    }
                }
            }
            ZhiDivider()
            ZhiNavItem(
                title = stringResource(R.string.scr_clear_current),
                enabled = !request && track.isNotBlank(),
                position = resolveGroupPosition(rowIdx++, totalSongRows),
                onClick = { readSnapshot(track) { verified, _ -> BridgeSettings.setFirstLine(context, verified, null) } },
            )
            ZhiDivider()
            ZhiNavItem(
                title = stringResource(R.string.scr_clear_all),
                enabled = !request && (config.optJSONArray("tracks")?.length() ?: 0) > 0,
                position = resolveGroupPosition(rowIdx, totalSongRows),
                onClick = { clearAll = true },
            )
        }
        GlassGroup(title = stringResource(R.string.scr_cleanup_rules)) {
            val rules = config.optJSONArray("learned") ?: JSONArray()
            val totalRulesRows = rules.length() + 1
            for (i in 0 until rules.length()) {
                if (i > 0) ZhiDivider()
                val rule = rules.getJSONObject(i)
                ZhiNavItem(
                    title = rule.optString("value"),
                    value = if (rule.optString("type") == "prefix") {
                        stringResource(R.string.scr_prefix_match)
                    } else {
                        stringResource(R.string.scr_exact_match)
                    },
                    position = resolveGroupPosition(i, totalRulesRows),
                    onClick = {
                        editingRule = i
                        newRule = rule.optString("value")
                        ruleType = if (rule.optString("type") == "prefix") 0 else 1
                        add = true
                    },
                )
            }
            if (rules.length() > 0) ZhiDivider()
            ZhiNavItem(
                title = stringResource(R.string.scr_add_rule),
                position = resolveGroupPosition(rules.length(), totalRulesRows),
                onClick = {
                    editingRule = -1
                    newRule = ""
                    ruleType = 0
                    add = true
                },
            )
        }
    }

    ZhiBottomSheet(
        visible = add,
        onDismissRequest = { add = false },
        title = if (editingRule < 0) stringResource(R.string.scr_add_rule) else stringResource(R.string.scr_edit_rule),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ZhiSegmentedControl(
                modifier = Modifier.fillMaxWidth(),
                labels = listOf(stringResource(R.string.scr_prefix_match), stringResource(R.string.scr_exact_match)),
                selectedIndex = ruleType,
                onSelected = { ruleType = it },
            )
            UnderlinedTextField(
                value = newRule,
                onValueChange = { newRule = it },
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(R.string.scr_match_type),
                dark = dark,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (editingRule >= 0) {
                    Button(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.scr_delete),
                        onClick = {
                            val current = config.optJSONArray("learned") ?: JSONArray()
                            val remaining = JSONArray()
                            for (i in 0 until current.length()) {
                                if (i != editingRule) remaining.put(current.get(i))
                            }
                            if (persist(JSONObject(config.toString()).put("learned", remaining))) {
                                add = false
                            }
                        },
                        style = CouiButtonStyle.Primary,
                        colors = CouiButtonDefaults.primaryColors(CouiDialogDefaults.colors(dark).destructive),
                        dark = dark,
                    )
                }
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.scr_cancel),
                    onClick = { add = false },
                    style = CouiButtonStyle.Secondary,
                    dark = dark,
                )
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.scr_confirm),
                    onClick = {
                        val type = if (ruleType == 0) "prefix" else "exact"
                        val validated = runCatching { BridgeSettings.validateCleanupRule(type, newRule) }
                        if (validated.isFailure) {
                            feedback(if (ruleType == 0) R.string.scr_invalid_prefix_rule else R.string.scr_invalid_exact_rule)
                        } else {
                            val next = JSONObject(config.toString())
                            val array = next.optJSONArray("learned") ?: JSONArray()
                            val rule = JSONObject().put("type", type).put("value", validated.getOrThrow())
                            if (editingRule < 0) array.put(rule) else array.put(editingRule, rule)
                            if (persist(next.put("learned", array))) add = false
                        }
                    },
                    style = CouiButtonStyle.Primary,
                    dark = dark,
                )
            }
        }
    }

    ZhiDialog(
        visible = clearAll,
        onDismissRequest = { clearAll = false },
        title = stringResource(R.string.scr_clear_all),
        message = stringResource(R.string.scr_clear_all_summary),
        confirmText = stringResource(R.string.scr_confirm),
        confirmEnabled = !request,
        destructiveConfirm = true,
        dismissText = stringResource(R.string.scr_cancel),
        onConfirm = {
            if (!request && persist(JSONObject(BridgeSettings.cleanup(context)).put("tracks", JSONArray()))) {
                clearAll = false
            }
        },
    )
}

@Composable
private fun MediaSettings(
    appearance: LyricAppearanceSettings,
    updateAppearance: (() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    GlassGroup {
        ZhiSwitchItem(
            title = stringResource(R.string.scr_system_media_whitelist),
            checked = appearance.systemMediaWhitelist,
            position = GroupItemPosition.First,
            onCheckedChange = { enabled ->
                updateAppearance { LyricAppearanceSettings.setSystemMediaWhitelist(context, enabled) }
            },
        )
        ZhiDivider()
        ZhiSwitchItem(
            title = stringResource(R.string.scr_aod_media_support),
            checked = appearance.aodMediaSupport,
            position = GroupItemPosition.Middle,
            onCheckedChange = { enabled ->
                updateAppearance { LyricAppearanceSettings.setAodMediaSupport(context, enabled) }
            },
        )
        ZhiDivider()
        ZhiSwitchItem(
            title = stringResource(R.string.scr_empty_title_fallback),
            checked = appearance.emptyTitleFallback,
            position = GroupItemPosition.Middle,
            onCheckedChange = { enabled ->
                updateAppearance { LyricAppearanceSettings.setEmptyTitleFallback(context, enabled) }
            },
        )
        ZhiDivider()
        ZhiSwitchItem(
            title = stringResource(R.string.scr_lockscreen_lyric_entrance),
            checked = appearance.lockscreenLyricEntrance,
            position = GroupItemPosition.Last,
            onCheckedChange = { enabled ->
                updateAppearance { LyricAppearanceSettings.setLockscreenLyricEntrance(context, enabled) }
            },
        )
    }
}

@Composable
private fun ImmersiveLyricsSettings(
    appearance: LyricAppearanceSettings,
    updateAppearance: (() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val minDelay = LyricAppearanceSettings.MIN_IMMERSIVE_IDLE_DELAY_SECONDS
    val maxDelay = LyricAppearanceSettings.MAX_IMMERSIVE_IDLE_DELAY_SECONDS
    var idleDelay by remember { mutableIntStateOf(appearance.immersiveIdleDelaySeconds) }
    LaunchedEffect(appearance.immersiveIdleDelaySeconds) {
        idleDelay = appearance.immersiveIdleDelaySeconds
    }

    GlassGroup {
        ZhiSwitchItem(
            title = stringResource(R.string.scr_immersive_lyrics),
            checked = appearance.immersiveLyricControls,
            position = if (appearance.immersiveLyricControls) GroupItemPosition.First else GroupItemPosition.Single,
            onCheckedChange = { enabled ->
                updateAppearance { LyricAppearanceSettings.setImmersiveLyricControls(context, enabled) }
            },
        )
        AnimatedVisibility(
            visible = appearance.immersiveLyricControls,
            enter = expandVertically(tween(220)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
        ) {
            Column(Modifier.fillMaxWidth()) {
                ZhiDivider()
                ZhiSliderItem(
                    title = stringResource(R.string.scr_immersive_idle_delay),
                    value = idleDelay.toFloat().coerceIn(minDelay.toFloat(), maxDelay.toFloat()),
                    onValueChange = { value ->
                        idleDelay = value.roundToInt().coerceIn(minDelay, maxDelay)
                    },
                    onValueChangeFinished = {
                        updateAppearance {
                            LyricAppearanceSettings.setImmersiveIdleDelaySeconds(context, idleDelay)
                        }
                    },
                    valueRange = minDelay.toFloat()..maxDelay.toFloat(),
                    steps = (maxDelay - minDelay - 1).coerceAtLeast(0),
                    valueText = stringResource(R.string.scr_seconds, idleDelay),
                    position = GroupItemPosition.Middle,
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.scr_immersive_hide_bottom_shortcuts),
                    checked = appearance.immersiveHideBottomShortcuts,
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { enabled ->
                        updateAppearance {
                            LyricAppearanceSettings.setImmersiveHideBottomShortcuts(context, enabled)
                        }
                    },
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.scr_immersive_hide_notification_capsule),
                    checked = appearance.immersiveHideNotificationCapsule,
                    position = GroupItemPosition.Middle,
                    onCheckedChange = { enabled ->
                        updateAppearance {
                            LyricAppearanceSettings.setImmersiveHideNotificationCapsule(context, enabled)
                        }
                    },
                )
                ZhiDivider()
                ZhiSwitchItem(
                    title = stringResource(R.string.scr_immersive_reveal_track),
                    checked = appearance.immersiveRevealOnTrackChange,
                    position = if (appearance.immersiveRevealOnTrackChange) GroupItemPosition.Middle else GroupItemPosition.Last,
                    onCheckedChange = { enabled ->
                        updateAppearance {
                            LyricAppearanceSettings.setImmersiveRevealOnTrackChange(context, enabled)
                        }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.immersiveRevealOnTrackChange,
                    enter = expandVertically(tween(220)) + fadeIn(tween(160)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(120)),
                ) {
                    Column {
                        ZhiDivider()
                        ZhiSwitchItem(
                            title = stringResource(R.string.scr_immersive_reveal_screen_off_track),
                            checked = appearance.immersiveRevealOnScreenOffTrackChange,
                            position = GroupItemPosition.Last,
                            onCheckedChange = { enabled ->
                                updateAppearance {
                                    LyricAppearanceSettings.setImmersiveRevealOnScreenOffTrackChange(context, enabled)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
