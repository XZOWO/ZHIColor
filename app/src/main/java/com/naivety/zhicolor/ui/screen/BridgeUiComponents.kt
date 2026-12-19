package com.naivety.zhicolor.ui.screen

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Item
import com.itos.coui.slider.Slider
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.R
import com.naivety.zhicolor.artwork.DynamicArtworkFacade
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.MusicAppCatalog
import com.naivety.zhicolor.bridge.systemui.artwork.ArtworkDisplaySettings
import com.naivety.zhicolor.provider.ProviderManagerController
import com.naivety.zhicolor.ui.components.coui.GroupItemPosition
import com.naivety.zhicolor.ui.components.coui.ZhiBottomSheet
import com.naivety.zhicolor.ui.components.coui.ZhiChoiceItem
import com.naivety.zhicolor.ui.components.coui.ZhiChoiceOption
import com.naivety.zhicolor.ui.components.coui.ZhiIcon
import com.naivety.zhicolor.ui.components.coui.ZhiInputDialog
import com.naivety.zhicolor.ui.components.coui.groupItemMinHeight
import com.naivety.zhicolor.ui.components.coui.groupItemVerticalPadding
import com.naivety.zhicolor.ui.components.coui.zhiSliderColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberSettingsRevision(): Int {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        val prefs = listOf(
            "zhicolor_lyric_ui",
            "zhicolor_lyrics_debug",
            BridgeSettings.CONTROL_PREFS,
            ArtworkDisplaySettings.PREFERENCES,
            DynamicArtworkFacade.PREFERENCES,
        ).map { context.getSharedPreferences(it, 0) }
        prefs.forEach { it.registerOnSharedPreferenceChangeListener(listener) }
        onDispose { prefs.forEach { it.unregisterOnSharedPreferenceChangeListener(listener) } }
    }
    return revision
}

@Composable
internal fun rememberMusicApps(refreshKey: Int = 0): List<MusicAppCatalog.Entry> {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(context, owner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                MusicAppCatalog.invalidate()
                ProviderManagerController.recomputeUpdatesInBackground(c)
                tick++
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
                tick++
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            context.unregisterReceiver(receiver)
            owner.lifecycle.removeObserver(observer)
        }
    }
    val apps by produceState<List<MusicAppCatalog.Entry>>(emptyList(), tick, refreshKey) {
        value = withContext(Dispatchers.IO) { MusicAppCatalog.installed(context) }
    }
    return apps
}

@Composable
internal fun ChoiceRow(
    title: String,
    value: String,
    options: List<String>,
    selected: Int,
    position: GroupItemPosition = GroupItemPosition.Single,
    onSelect: (Int) -> Unit,
) {
    val choiceOptions = remember(options) {
        options.mapIndexed { index, label -> ZhiChoiceOption(value = index, label = label) }
    }
    ZhiChoiceItem(
        title = title,
        selectedValue = selected,
        options = choiceOptions,
        valueLabel = value,
        position = position,
        onSelect = onSelect,
    )
}

@Composable
internal fun TextInputRow(
    title: String,
    value: String,
    numeric: Boolean = false,
    displayValue: String = value,
    position: GroupItemPosition = GroupItemPosition.Single,
    onSave: (String) -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    val textState = rememberTextFieldState(value)
    val context = LocalContext.current
    val resources = LocalResources.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)

    LaunchedEffect(show, value) {
        if (show && textState.text.toString() != value) {
            textState.setTextAndPlaceCursorAtEnd(value)
        }
    }

    Item(
        modifier = Modifier.defaultMinSize(minHeight = groupItemMinHeight(position)),
        trailing = {
            if (displayValue.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                CouiText(
                    text = displayValue,
                    kind = CouiTextKind.ItemValue,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            ZhiIcon(
                imageVector = CouiIcons.Outlined.Next,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        },
        onClick = {
            textState.setTextAndPlaceCursorAtEnd(value)
            show = true
        },
        dark = dark,
        contentPadding = groupItemVerticalPadding(position),
    ) {
        CouiText(text = title, kind = CouiTextKind.ItemTitle, color = scheme.onSurface)
    }

    ZhiInputDialog(
        visible = show,
        state = textState,
        onDismissRequest = { show = false },
        title = title,
        confirmText = stringResource(R.string.ov_confirm),
        onConfirm = {
            val draft = textState.text.toString()
            runCatching {
                onSave(draft)
                show = false
            }.onFailure {
                Toast.makeText(
                    context,
                    resources.getString(R.string.ov_invalid_input),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        dismissText = stringResource(R.string.scr_cancel),
        inputTransformation = if (numeric) {
            InputTransformation {
                if (!asCharSequence().all(Char::isDigit)) {
                    revertAllChanges()
                }
            }
        } else {
            null
        },
    )
}

@Composable
internal fun ColorRow(
    title: String,
    value: String,
    palette: List<String>,
    position: GroupItemPosition = GroupItemPosition.Single,
    onSave: (String) -> Unit,
) {
    var show by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value) }
    fun hsvFor(hex: String) = FloatArray(3).also {
        android.graphics.Color.colorToHSV(
            runCatching { android.graphics.Color.parseColor(hex) }.getOrDefault(android.graphics.Color.WHITE),
            it,
        )
    }
    var hsv by remember(value) { mutableStateOf(hsvFor(value)) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val dark = CouiTheme.isDark
    val scheme = CouiTheme.colorSchemeFor(dark)
    val previewColor = remember(value) {
        Color(runCatching { android.graphics.Color.parseColor(value) }.getOrDefault(android.graphics.Color.WHITE))
    }
    val swatchBorder = if (dark) Color(0x44FFFFFF) else Color(0x33000000)

    Item(
        modifier = Modifier.defaultMinSize(minHeight = groupItemMinHeight(position)),
        trailing = {
            Spacer(Modifier.width(8.dp))
            CouiText(
                text = value,
                kind = CouiTextKind.ItemValue,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(previewColor)
                    .border(1.dp, swatchBorder, CircleShape),
            )
        },
        onClick = {
            draft = value
            hsv = hsvFor(value)
            show = true
        },
        dark = dark,
        contentPadding = groupItemVerticalPadding(position),
    ) {
        CouiText(text = title, kind = CouiTextKind.ItemTitle, color = scheme.onSurface)
    }

    ZhiBottomSheet(
        visible = show,
        onDismissRequest = { show = false },
        title = title,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                palette.forEach { hex ->
                    val swatch = Color(android.graphics.Color.parseColor(hex))
                    val selected = draft.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(
                                width = if (selected) 2.5.dp else 1.dp,
                                color = if (selected) scheme.controlAccent else swatchBorder,
                                shape = CircleShape,
                            )
                            .clickable(role = Role.Button) {
                                draft = hex
                                hsv = hsvFor(hex)
                            },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            UnderlinedTextField(
                value = draft,
                onValueChange = {
                    draft = it
                    if (Regex("#[0-9a-fA-F]{6}").matches(it)) hsv = hsvFor(it)
                },
                modifier = Modifier.fillMaxWidth(),
                title = "#RRGGBB",
                dark = dark,
            )
            listOf(
                stringResource(R.string.ov_hue),
                stringResource(R.string.ov_saturation),
                stringResource(R.string.ov_brightness),
            ).forEachIndexed { index, label ->
                CouiText(
                    text = label,
                    kind = CouiTextKind.ItemSummary,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                )
                Slider(
                    value = hsv[index],
                    onValueChange = { v ->
                        val next = hsv.copyOf()
                        next[index] = v
                        hsv = next
                        draft = String.format("#%06X", android.graphics.Color.HSVToColor(next) and 0xFFFFFF)
                    },
                    colors = zhiSliderColors(dark),
                    valueRange = if (index == 0) 0f..360f else 0f..1f,
                    dark = dark,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.scr_cancel),
                    onClick = { show = false },
                    style = CouiButtonStyle.Secondary,
                    dark = dark,
                )
                Button(
                    modifier = Modifier.weight(1f),
                    text = stringResource(R.string.ov_confirm),
                    onClick = {
                        if (Regex("#[0-9a-fA-F]{6}").matches(draft)) {
                            onSave(draft.uppercase())
                            show = false
                        } else {
                            Toast.makeText(
                                context,
                                resources.getString(R.string.ov_invalid_color),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    style = CouiButtonStyle.Primary,
                    dark = dark,
                )
            }
        }
    }
}

internal data class LyricField(
    val key: String,
    val title: String,
    val kind: String = "slider",
    val min: Int = 0,
    val max: Int = 100,
    val step: Int = 1,
    val factor: Float = 1f,
    val unit: String = "%",
    val options: List<String> = emptyList(),
    val optionValues: List<Int> = emptyList(),
    val dependsOn: String? = null,
)

internal data class LyricGroup(val title: String, val fields: List<LyricField>)

@Composable
internal fun lyricGroups(): List<LyricGroup> = listOf(
    LyricGroup(
        stringResource(R.string.ov_group_typography),
        listOf(
            LyricField("main_font_tenths_sp", stringResource(R.string.ov_font_size), min = 180, max = 280, step = 10, factor = 10f, unit = "sp"),
            LyricField("secondary_font_ratio_percent", stringResource(R.string.ov_secondary_font_size), min = 55, max = 75),
            LyricField("font_weight", stringResource(R.string.ov_font_weight), "choice", options = listOf(stringResource(R.string.ov_system), stringResource(R.string.ov_regular), stringResource(R.string.ov_medium), stringResource(R.string.ov_bold))),
            LyricField("alignment", stringResource(R.string.ov_alignment), "choice", options = listOf(stringResource(R.string.ov_default), stringResource(R.string.ov_left), stringResource(R.string.ov_center), stringResource(R.string.ov_right)), optionValues = listOf(3, 0, 1, 2)),
            LyricField("line_spacing_tenths_dp", stringResource(R.string.ov_line_spacing), min = -50, max = 200, step = 5, factor = 10f, unit = "dp"),
            LyricField("wrapped_line_spacing_tenths_dp", stringResource(R.string.ov_wrapped_spacing), min = -10, max = 80, step = 5, factor = 10f, unit = "dp"),
        ),
    ),
    LyricGroup(
        stringResource(R.string.ov_group_color),
        listOf(
            LyricField("primary_color", stringResource(R.string.ov_lyric_color), "color"),
            LyricField("glow_enabled", stringResource(R.string.ov_glow), "switch"),
            LyricField("glow_color", stringResource(R.string.ov_glow_color), "color", dependsOn = "glow_enabled"),
            LyricField("glow_intensity_percent", stringResource(R.string.ov_glow_intensity), dependsOn = "glow_enabled"),
            LyricField("glow_radius_percent", stringResource(R.string.ov_glow_radius), min = 10, max = 24, dependsOn = "glow_enabled"),
        ),
    ),
    LyricGroup(
        stringResource(R.string.ov_group_hierarchy),
        listOf(
            LyricField("active_opacity_percent", stringResource(R.string.ov_active_lyric), min = 50, max = 100),
            LyricField("current_unrevealed_opacity_percent", stringResource(R.string.ov_unrevealed_lyric), min = 20, max = 100),
            LyricField("inactive_opacity_percent", stringResource(R.string.ov_inactive_lyrics), min = 30, max = 100),
            LyricField("vertical_fade_enabled", stringResource(R.string.ov_edge_fade), "switch"),
            LyricField("vertical_fade_length_tenths_dp", stringResource(R.string.ov_fade_length), min = 0, max = 1200, step = 10, factor = 10f, unit = "dp", dependsOn = "vertical_fade_enabled"),
            LyricField("inactive_row_fade_enabled", stringResource(R.string.ov_distance_fade), "switch"),
            LyricField("inactive_row_fade_percent", stringResource(R.string.ov_fade_strength), min = 50, max = 100, dependsOn = "inactive_row_fade_enabled"),
        ),
    ),
    LyricGroup(
        stringResource(R.string.ov_group_motion),
        listOf(
            LyricField("motion_mode", stringResource(R.string.ov_motion), "choice", options = listOf(stringResource(R.string.ov_standard), stringResource(R.string.ov_gentle), stringResource(R.string.ov_off), stringResource(R.string.scr_apple_style))),
            LyricField("secondary_motion_mode", stringResource(R.string.ov_secondary_animation), "choice", options = listOf(stringResource(R.string.scr_apple_style), stringResource(R.string.ov_normal_style)), optionValues = listOf(1, 0)),
            LyricField("lyric_enter_spring_enabled", stringResource(R.string.ov_lyric_enter_spring), "switch"),
            LyricField("lyric_ui_inactive_blur_enabled", stringResource(R.string.ov_inactive_blur), "switch"),
            LyricField("blur_radius_tenths_px", stringResource(R.string.ov_blur_radius), min = 0, max = 80, step = 5, factor = 10f, unit = "px", dependsOn = "lyric_ui_inactive_blur_enabled"),
            LyricField("lyric_ui_scroll_scale_enabled", stringResource(R.string.ov_inactive_scale), "switch"),
            LyricField("inactive_scale_percent", stringResource(R.string.ov_scale_ratio), min = 75, max = 100, dependsOn = "lyric_ui_scroll_scale_enabled"),
            LyricField("char_lift_enabled", stringResource(R.string.ov_char_lift), "switch"),
            LyricField("char_lift_strength_percent", stringResource(R.string.ov_lift_strength), min = 0, max = 200, dependsOn = "char_lift_enabled"),
            LyricField("word_emphasis_enabled", stringResource(R.string.ov_word_emphasis), "switch"),
            LyricField("chinese_tail_emphasis_enabled", stringResource(R.string.ov_chinese_tail_emphasis), "switch", dependsOn = "word_emphasis_enabled"),
            LyricField("wrapped_window_motion_enabled", stringResource(R.string.ov_wrapped_window_motion), "switch"),
        ),
    ),
    LyricGroup(
        stringResource(R.string.ov_group_playback),
        listOf(
            LyricField("waiting_dots_enabled", stringResource(R.string.ov_waiting_dots), "switch"),
            LyricField("lyric_ui_line_timed_progress_enabled", stringResource(R.string.ov_line_progress), "switch"),
            LyricField("secondary_progress_enabled", stringResource(R.string.ov_secondary_progress), "switch"),
            LyricField("scrub_sync_enabled", stringResource(R.string.ov_scrub_sync), "switch"),
            LyricField("max_refresh_rate_hz", stringResource(R.string.ov_refresh_rate), "choice", options = listOf(stringResource(R.string.ov_follow_system), "60 Hz", "90 Hz", "120 Hz"), optionValues = listOf(0, 60, 90, 120)),
            LyricField("screen_timeout_enabled", stringResource(R.string.ov_keep_screen_on), "switch"),
            LyricField("screen_timeout_seconds", stringResource(R.string.ov_screen_timeout), "number", unit = stringResource(R.string.ov_seconds), dependsOn = "screen_timeout_enabled"),
        ),
    ),
)

@Composable
internal fun translationFields(): List<LyricField> = listOf(
    LyricField("default_translation_enabled", stringResource(R.string.ov_default_translation), "switch"),
    LyricField("translation_display_mode", stringResource(R.string.ov_translation_display), "choice", options = listOf(stringResource(R.string.ov_current_line), stringResource(R.string.ov_all_lines)), optionValues = listOf(0, 1)),
    LyricField("translation_font_ratio_percent", stringResource(R.string.ov_translation_font_size), min = 55, max = 75),
    LyricField("lyric_ui_translation_progress_enabled", stringResource(R.string.ov_translation_progress), "switch"),
    LyricField("translation_marquee_enabled", stringResource(R.string.ov_translation_marquee), "switch"),
    LyricField("translation_marquee_return_enabled", stringResource(R.string.ov_translation_marquee_return), "switch", dependsOn = "translation_marquee_enabled"),
    LyricField("active_translation_progress_opacity_percent", stringResource(R.string.ov_active_translation_sung), min = 20, max = 100),
    LyricField("active_translation_opacity_percent", stringResource(R.string.ov_active_translation_upcoming), min = 20, max = 100),
    LyricField("inactive_translation_follows_main", stringResource(R.string.ov_translation_follow), "switch"),
    LyricField("inactive_translation_opacity_percent", stringResource(R.string.ov_inactive_translation), min = 20, max = 100, dependsOn = "!inactive_translation_follows_main"),
)
