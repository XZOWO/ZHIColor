package com.naivety.zhicolor.ui.components.coui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icons.CouiIcons
import com.itos.coui.input.CouiHapticFeedback
import com.itos.coui.input.performCouiHapticFeedback
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.couiMenuAnchor
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.slider.CouiSliderColors
import com.itos.coui.slider.Slider
import com.itos.coui.switch.CouiSwitchColors
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import kotlin.math.roundToInt

@Immutable
internal data class ZhiChoiceOption<T>(
    val value: T,
    val label: String,
    val enabled: Boolean = true,
    val dividerBefore: Boolean = false,
)

@Composable
internal fun zhiSwitchColors(dark: Boolean = CouiTheme.isDark): CouiSwitchColors {
    val accent = CouiTheme.colorSchemeFor(dark).controlAccent
    return remember(accent, dark) {
        CouiSwitchColors(
            checkedTrack = accent.copy(alpha = if (dark) 0.72f else 0.78f),
            uncheckedTrack = if (dark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.16f),
            thumb = Color.White.copy(alpha = if (dark) 0.90f else 0.92f),
            disabledCheckedTrack = accent.copy(alpha = 0.30f),
            disabledUncheckedTrack = if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
            disabledThumb = Color.White.copy(alpha = if (dark) 0.30f else 0.56f),
        )
    }
}

@Composable
internal fun zhiSliderColors(
    dark: Boolean = CouiTheme.isDark,
    enabled: Boolean = true,
): CouiSliderColors {
    val accent = CouiTheme.colorSchemeFor(dark).controlAccent
    return remember(accent, dark, enabled) {
        val inactive = if (dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.12f)
        CouiSliderColors(
            activeTrack = if (enabled) accent.copy(alpha = if (dark) 0.74f else 0.80f) else inactive,
            inactiveTrack = inactive,
            thumb = if (enabled) Color.White.copy(alpha = 0.90f) else Color.White.copy(alpha = if (dark) 0.28f else 0.55f),
            activeTick = Color.White.copy(alpha = if (enabled) 0.82f else 0.25f),
            inactiveTick = if (dark) Color.White.copy(alpha = 0.26f) else Color.Black.copy(alpha = 0.22f),
            thumbShadow = Color.Black.copy(alpha = if (dark) 0.28f else 0.14f),
        )
    }
}

@Composable
internal fun ZhiSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    icon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    dark: Boolean = CouiTheme.isDark,
    position: GroupItemPosition = GroupItemPosition.Single,
) {
    val view = LocalView.current
    val scheme = CouiTheme.colorSchemeFor(dark)
    val titleColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    val summaryColor = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.30f)
    val source = remember { MutableInteractionSource() }
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    val onToggle: (Boolean) -> Unit = remember(view) {
        { next ->
            view.performCouiHapticFeedback(CouiHapticFeedback.Switch)
            currentOnCheckedChange(next)
        }
    }

    Item(
        modifier = modifier
            .defaultMinSize(minHeight = groupItemMinHeight(position))
            .couiButtonFeedback(dark = dark, interactionSource = source, enabled = enabled, list = true)
            .toggleable(
                value = checked,
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onToggle,
            ),
        icon = icon,
        summary = summary?.let { text ->
            {
                CouiText(
                    text = text,
                    kind = CouiTextKind.ItemSummary,
                    color = summaryColor,
                )
            }
        },
        trailing = {
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
                dark = dark,
                colors = zhiSwitchColors(dark),
                enabled = enabled,
                interactionSource = source,
                onDragCheckedChange = currentOnCheckedChange,
                hapticFeedbackEnabled = true,
            )
        },
        enabled = enabled,
        dark = dark,
        contentPadding = groupItemVerticalPadding(position),
    ) {
        CouiText(
            text = title,
            kind = CouiTextKind.ItemTitle,
            color = titleColor,
        )
    }
}

@Composable
internal fun ZhiNavItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    value: String? = null,
    icon: (@Composable () -> Unit)? = null,
    showChevron: Boolean = true,
    enabled: Boolean = true,
    dark: Boolean = CouiTheme.isDark,
    position: GroupItemPosition = GroupItemPosition.Single,
) {
    val scheme = CouiTheme.colorSchemeFor(dark)
    val titleColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    val summaryColor = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.30f)
    val iconAlpha = if (enabled) 1f else 0.38f

    Item(
        modifier = modifier.defaultMinSize(minHeight = groupItemMinHeight(position)),
        icon = icon,
        summary = summary?.let { text ->
            {
                CouiText(
                    text = text,
                    kind = CouiTextKind.ItemSummary,
                    color = summaryColor,
                )
            }
        },
        trailing = {
            if (!value.isNullOrEmpty()) {
                Spacer(Modifier.width(8.dp))
                CouiText(
                    text = value,
                    kind = CouiTextKind.ItemValue,
                    color = summaryColor,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 148.dp),
                )
            }
            if (showChevron) {
                Spacer(Modifier.width(6.dp))
                ZhiIcon(
                    imageVector = CouiIcons.Outlined.Next,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant.copy(alpha = iconAlpha),
                    modifier = Modifier.size(16.dp),
                )
            }
        },
        onClick = onClick,
        enabled = enabled,
        dark = dark,
        contentPadding = groupItemVerticalPadding(position),
    ) {
        CouiText(
            text = title,
            kind = CouiTextKind.ItemTitle,
            color = titleColor,
        )
    }
}

@Composable
internal fun ZhiInfoItem(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    value: String? = null,
    valueColor: Color = Color.Unspecified,
    icon: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    dark: Boolean = CouiTheme.isDark,
    position: GroupItemPosition = GroupItemPosition.Single,
) {
    val scheme = CouiTheme.colorSchemeFor(dark)
    val titleColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    val summaryColor = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.30f)
    val resolvedValueColor = if (valueColor != Color.Unspecified) valueColor else summaryColor

    Item(
        modifier = modifier.defaultMinSize(minHeight = groupItemMinHeight(position)),
        icon = icon,
        summary = summary?.let { text ->
            {
                CouiText(
                    text = text,
                    kind = CouiTextKind.ItemSummary,
                    color = summaryColor,
                )
            }
        },
        trailing = {
            if (!value.isNullOrEmpty()) {
                Spacer(Modifier.width(8.dp))
                CouiText(
                    text = value,
                    kind = CouiTextKind.ItemValue,
                    color = resolvedValueColor,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                )
            }
            trailing?.let { slot ->
                Spacer(Modifier.width(8.dp))
                slot()
            }
        },
        onClick = onClick,
        enabled = enabled,
        dark = dark,
        contentPadding = groupItemVerticalPadding(position),
    ) {
        CouiText(
            text = title,
            kind = CouiTextKind.ItemTitle,
            color = titleColor,
        )
    }
}

@Composable
internal fun <T> ZhiChoiceItem(
    title: String,
    selectedValue: T,
    options: List<ZhiChoiceOption<T>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    valueLabel: String = options.firstOrNull { it.value == selectedValue }?.label.orEmpty(),
    icon: (@Composable () -> Unit)? = null,
    menuHeader: String? = null,
    enabled: Boolean = true,
    dark: Boolean = CouiTheme.isDark,
    position: GroupItemPosition = GroupItemPosition.Single,
) {
    val scheme = CouiTheme.colorSchemeFor(dark)
    val titleColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    val summaryColor = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.30f)
    val anchor = rememberCouiMenuAnchor()
    val source = remember { MutableInteractionSource() }
    var expanded by remember { mutableStateOf(false) }

    val menuItems = remember(options, selectedValue) {
        options.map { option ->
            CouiMenuItem(
                value = option.value,
                text = option.label,
                selected = option.value == selectedValue,
                enabled = option.enabled,
                dividerBefore = option.dividerBefore,
            )
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Item(
            modifier = Modifier
                .defaultMinSize(minHeight = groupItemMinHeight(position))
                .couiButtonFeedback(
                    dark = dark,
                    interactionSource = source,
                    enabled = enabled,
                    list = true,
                    hoverLocked = expanded,
                )
                .couiMenuAnchor(anchor)
                .clickable(
                    interactionSource = source,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = { anchor.open { expanded = true } },
                ),
            icon = icon,
            summary = summary?.let { text ->
                {
                    CouiText(
                        text = text,
                        kind = CouiTextKind.ItemSummary,
                        color = summaryColor,
                    )
                }
            },
            trailing = {
                if (valueLabel.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    CouiText(
                        text = valueLabel,
                        kind = CouiTextKind.ItemValue,
                        color = summaryColor,
                        textAlign = TextAlign.End,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 148.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                ZhiIcon(
                    imageVector = CouiIcons.Outlined.Popup,
                    contentDescription = null,
                    tint = summaryColor,
                    modifier = Modifier.size(16.dp),
                )
            },
            enabled = enabled,
            dark = dark,
            contentPadding = groupItemVerticalPadding(position),
        ) {
            CouiText(
                text = title,
                kind = CouiTextKind.ItemTitle,
                color = titleColor,
            )
        }
        ZhiMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            items = menuItems,
            onItemClick = { item ->
                expanded = false
                onSelect(item.value)
            },
            showSelectionCheckmark = true,
            dark = dark,
            anchor = anchor,
            headerText = menuHeader,
        )
    }
}

@Composable
internal fun ZhiSliderItem(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    showTickMarks: Boolean = false,
    valueText: String? = null,
    summary: String? = null,
    enabled: Boolean = true,
    dark: Boolean = CouiTheme.isDark,
    position: GroupItemPosition = GroupItemPosition.Single,
    onValueChangeFinished: () -> Unit = {},
) {
    val scheme = CouiTheme.colorSchemeFor(dark)
    val titleColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    val summaryColor = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.30f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = groupItemMinHeight(position))
            .padding(groupItemVerticalPadding(position)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CouiText(
                text = title,
                kind = CouiTextKind.ItemTitle,
                color = titleColor,
                modifier = Modifier.weight(1f),
            )
            if (!valueText.isNullOrEmpty()) {
                Spacer(Modifier.width(8.dp))
                CouiText(
                    text = valueText,
                    kind = CouiTextKind.ItemValue,
                    color = summaryColor,
                    maxLines = 1,
                )
            }
        }
        if (!summary.isNullOrEmpty()) {
            Spacer(Modifier.height(2.dp))
            CouiText(
                text = summary,
                kind = CouiTextKind.ItemSummary,
                color = summaryColor,
            )
        }
        Spacer(Modifier.height(6.dp))
        Slider(
            modifier = Modifier.fillMaxWidth(),
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            colors = zhiSliderColors(dark, enabled),
            dark = dark,
            valueRange = valueRange,
            steps = steps,
            showTickMarks = showTickMarks,
            enabled = enabled,
            onValueChangeFinished = onValueChangeFinished,
        )
    }
}

@Composable
internal fun ZhiColorItem(
    title: String,
    colorArgb: Int,
    onColorChange: (Int) -> Unit,
    confirmText: String,
    cancelText: String,
    hexLabel: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    alphaEnabled: Boolean = true,
    enabled: Boolean = true,
    dark: Boolean = CouiTheme.isDark,
    position: GroupItemPosition = GroupItemPosition.Single,
) {
    val scheme = CouiTheme.colorSchemeFor(dark)
    val titleColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    val summaryColor = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.30f)
    var showSheet by remember { mutableStateOf(false) }

    val colorObj = Color(colorArgb)
    val borderColor = if (dark) Color(0x44FFFFFF) else Color(0x33000000)
    val hexDisplay = remember(colorArgb, alphaEnabled) {
        if (alphaEnabled) {
            String.format("#%08X", colorArgb)
        } else {
            String.format("#%06X", colorArgb and 0xFFFFFF)
        }
    }

    Item(
        modifier = modifier.defaultMinSize(minHeight = groupItemMinHeight(position)),
        summary = summary?.let { text ->
            {
                CouiText(
                    text = text,
                    kind = CouiTextKind.ItemSummary,
                    color = summaryColor,
                )
            }
        },
        trailing = {
            Spacer(Modifier.width(8.dp))
            CouiText(
                text = hexDisplay,
                kind = CouiTextKind.ItemValue,
                color = summaryColor,
                maxLines = 1,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(colorObj)
                    .border(1.dp, borderColor, CircleShape),
            )
        },
        onClick = { showSheet = true },
        enabled = enabled,
        dark = dark,
        contentPadding = groupItemVerticalPadding(position),
    ) {
        CouiText(
            text = title,
            kind = CouiTextKind.ItemTitle,
            color = titleColor,
        )
    }

    var r by remember { mutableIntStateOf(android.graphics.Color.red(colorArgb)) }
    var g by remember { mutableIntStateOf(android.graphics.Color.green(colorArgb)) }
    var b by remember { mutableIntStateOf(android.graphics.Color.blue(colorArgb)) }
    var a by remember { mutableIntStateOf(if (alphaEnabled) android.graphics.Color.alpha(colorArgb) else 255) }
    var hexText by remember { mutableStateOf("") }

    LaunchedEffect(showSheet, colorArgb) {
        if (showSheet) {
            r = android.graphics.Color.red(colorArgb)
            g = android.graphics.Color.green(colorArgb)
            b = android.graphics.Color.blue(colorArgb)
            a = if (alphaEnabled) android.graphics.Color.alpha(colorArgb) else 255
            hexText = if (alphaEnabled) {
                String.format("#%08X", colorArgb)
            } else {
                String.format("#%06X", colorArgb and 0xFFFFFF)
            }
        }
    }

    ZhiBottomSheet(
        visible = showSheet,
        onDismissRequest = { showSheet = false },
        title = title,
    ) {
        val draftArgb = android.graphics.Color.argb(if (alphaEnabled) a else 255, r, g, b)
        val syncHex: () -> Unit = {
            val next = android.graphics.Color.argb(if (alphaEnabled) a else 255, r, g, b)
            hexText = if (alphaEnabled) {
                String.format("#%08X", next)
            } else {
                String.format("#%06X", next and 0xFFFFFF)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .clip(CouiCapsuleShape)
                    .background(Color(draftArgb))
                    .border(1.dp, borderColor, CouiCapsuleShape),
            )
            UnderlinedTextField(
                value = hexText,
                onValueChange = { next ->
                    hexText = next
                    runCatching {
                        val cleaned = next.trim()
                        if (cleaned.startsWith("#") && (cleaned.length == 7 || cleaned.length == 9)) {
                            val parsed = android.graphics.Color.parseColor(cleaned)
                            if (alphaEnabled) a = android.graphics.Color.alpha(parsed)
                            r = android.graphics.Color.red(parsed)
                            g = android.graphics.Color.green(parsed)
                            b = android.graphics.Color.blue(parsed)
                        }
                    }
                },
                title = hexLabel,
                dark = dark,
            )
            ColorChannelSlider("R", r, { r = it; syncHex() }, dark)
            ColorChannelSlider("G", g, { g = it; syncHex() }, dark)
            ColorChannelSlider("B", b, { b = it; syncHex() }, dark)
            if (alphaEnabled) {
                ColorChannelSlider("A", a, { a = it; syncHex() }, dark)
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    text = cancelText,
                    onClick = { showSheet = false },
                    style = CouiButtonStyle.Secondary,
                    dark = dark,
                )
                Button(
                    modifier = Modifier.weight(1f),
                    text = confirmText,
                    onClick = {
                        onColorChange(draftArgb)
                        showSheet = false
                    },
                    style = CouiButtonStyle.Primary,
                    dark = dark,
                )
            }
        }
    }
}

@Composable
private fun ColorChannelSlider(
    label: String,
    value: Int,
    onChange: (Int) -> Unit,
    dark: Boolean,
) {
    val scheme = CouiTheme.colorSchemeFor(dark)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CouiText(
            text = label,
            kind = CouiTextKind.ItemValue,
            color = scheme.onSurface,
            modifier = Modifier.width(20.dp),
        )
        Slider(
            modifier = Modifier.weight(1f),
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(0, 255)) },
            colors = zhiSliderColors(dark),
            valueRange = 0f..255f,
            steps = 254,
            dark = dark,
        )
        CouiText(
            text = value.toString(),
            kind = CouiTextKind.ItemValue,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.width(34.dp),
        )
    }
}

@Composable
internal fun ZhiTextInputItem(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    confirmText: String,
    cancelText: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    placeholder: String = "",
    dialogMessage: String? = null,
    enabled: Boolean = true,
    dark: Boolean = CouiTheme.isDark,
    position: GroupItemPosition = GroupItemPosition.Single,
) {
    val scheme = CouiTheme.colorSchemeFor(dark)
    val titleColor = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f)
    val summaryColor = if (enabled) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.30f)
    var showDialog by remember { mutableStateOf(false) }
    val textFieldState = rememberTextFieldState(value)

    LaunchedEffect(showDialog, value) {
        if (showDialog && textFieldState.text.toString() != value) {
            textFieldState.setTextAndPlaceCursorAtEnd(value)
        }
    }

    Item(
        modifier = modifier.defaultMinSize(minHeight = groupItemMinHeight(position)),
        summary = summary?.let { text ->
            {
                CouiText(
                    text = text,
                    kind = CouiTextKind.ItemSummary,
                    color = summaryColor,
                )
            }
        },
        trailing = {
            val preview = value.ifBlank { placeholder }
            if (preview.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                CouiText(
                    text = preview,
                    kind = CouiTextKind.ItemValue,
                    color = summaryColor,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 152.dp),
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
        onClick = { showDialog = true },
        enabled = enabled,
        dark = dark,
        contentPadding = groupItemVerticalPadding(position),
    ) {
        CouiText(
            text = title,
            kind = CouiTextKind.ItemTitle,
            color = titleColor,
        )
    }

    ZhiInputDialog(
        visible = showDialog,
        state = textFieldState,
        onDismissRequest = { showDialog = false },
        title = title,
        message = dialogMessage,
        placeholder = placeholder.ifEmpty { null },
        confirmText = confirmText,
        onConfirm = {
            onValueChange(textFieldState.text.toString())
            showDialog = false
        },
        dismissText = cancelText,
    )
}

@Composable
internal fun ZhiSegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    small: Boolean = false,
    backdrop: CouiBackdrop? = null,
) {
    if (labels.isEmpty() || selectedIndex !in labels.indices) return
    val dark = CouiTheme.isDark
    if (Build.VERSION.SDK_INT >= 34) {
        SegmentedControl(
            modifier = modifier,
            labels = labels,
            selectedIndex = selectedIndex,
            onSelected = onSelected,
            backdrop = backdrop,
            dark = dark,
            enabled = enabled,
            small = small,
            themeTint = Color.Transparent,
        )
    } else {
        val scheme = CouiTheme.colorSchemeFor(dark)
        val containerFill = if (dark) Color(0x26FFFFFF) else Color(0x14000000)
        val selectedFill = if (dark) Color(0x3DFFFFFF) else Color.White
        val height = if (small) 34.dp else 40.dp
        Row(
            modifier = modifier
                .height(height)
                .clip(CouiCapsuleShape)
                .background(containerFill)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                val selected = index == selectedIndex
                val bg by animateColorAsState(
                    targetValue = if (selected) selectedFill else Color.Transparent,
                    label = "segPill",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(height - 6.dp)
                        .clip(CouiCapsuleShape)
                        .background(bg)
                        .clickable(enabled = enabled, role = Role.Tab) { onSelected(index) }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CouiText(
                        text = label,
                        kind = CouiTextKind.ItemValue,
                        color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
