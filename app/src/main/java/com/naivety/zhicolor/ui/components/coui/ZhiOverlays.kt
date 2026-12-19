package com.naivety.zhicolor.ui.components.coui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiDialogPlacement
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.menu.CouiMenuAnchor
import com.itos.coui.menu.CouiMenuDefaults
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.CouiMenuStyle
import com.itos.coui.menu.Menu
import com.itos.coui.menu.rememberCouiWindowBackdrop
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.sheet.CouiSheetDefaults
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.ui.components.motion.OverlayPredictiveBackPolicy
import com.naivety.zhicolor.ui.components.motion.OverlayPredictiveBackState
import com.naivety.zhicolor.ui.components.motion.overlayPredictiveBack

/**
 * Permanently composed centered COUI dialog with API 33+ frosted material blur
 * and neutral (non-tinted) glass over dynamic backgrounds.
 */
@Composable
internal fun ZhiDialog(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    message: String? = null,
    confirmEnabled: Boolean = true,
    destructiveConfirm: Boolean = false,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    neutralText: String? = null,
    onNeutral: (() -> Unit)? = null,
    placement: CouiDialogPlacement = CouiDialogPlacement.Center,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val dark = CouiTheme.isDark
    val backdrop = rememberCouiWindowBackdrop()
    val colors = CouiDialogDefaults.themeColors(dark)
    val material = if (CouiDialogDefaults.isMaterialSupported() && backdrop != null) {
        CouiDialogDefaults.material(dark)
    } else {
        null
    }
    val confirmColors = if (destructiveConfirm) {
        CouiDialogDefaults.primaryActionColors(colors.destructive)
    } else {
        null
    }
    val backState = remember { OverlayPredictiveBackState() }
    LaunchedEffect(visible) {
        if (visible) backState.snapReset()
    }
    val density = LocalDensity.current.density
    Dialog(
        modifier = modifier
            .overlayPredictiveBack(
                enabled = visible,
                state = backState,
                onBack = onDismissRequest,
            )
            .graphicsLayer {
                val frame = OverlayPredictiveBackPolicy.dialogFrame(
                    progress = backState.progress.value,
                    edgeLeft = backState.edgeLeft,
                    density = density,
                )
                scaleX = frame.scale
                scaleY = frame.scale
                translationX = frame.translationX
                translationY = frame.translationY
                alpha = frame.alpha
            },
        onDismissRequest = onDismissRequest,
        confirmAction = CouiDialogAction(
            text = confirmText,
            onClick = onConfirm,
            enabled = confirmEnabled,
            style = CouiDialogActionStyle.Primary,
            colors = confirmColors,
        ),
        dark = dark,
        title = title,
        message = message,
        dismissAction = dismissText?.takeIf { it.isNotBlank() }?.let { text ->
            CouiDialogAction(
                text = text,
                onClick = onDismiss ?: onDismissRequest,
                style = CouiDialogActionStyle.Secondary,
            )
        },
        neutralAction = neutralText?.takeIf { it.isNotBlank() }?.let { text ->
            CouiDialogAction(
                text = text,
                onClick = onNeutral ?: onDismissRequest,
                style = CouiDialogActionStyle.Secondary,
            )
        },
        placement = placement,
        colors = colors,
        material = material,
        backdrop = backdrop,
        visible = visible,
        themeTint = Color.Transparent,
        content = content,
    )
}

@Composable
internal fun ZhiInputDialog(
    visible: Boolean,
    state: TextFieldState,
    onDismissRequest: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    message: String? = null,
    placeholder: String? = null,
    counter: String? = null,
    counterIsError: Boolean = false,
    confirmEnabled: Boolean = true,
    destructiveConfirm: Boolean = false,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    placement: CouiDialogPlacement = CouiDialogPlacement.Center,
    autoFocus: Boolean = true,
    inputTransformation: InputTransformation? = null,
) {
    val dark = CouiTheme.isDark
    val backdrop = rememberCouiWindowBackdrop()
    val colors = CouiDialogDefaults.themeColors(dark)
    val material = if (CouiDialogDefaults.isMaterialSupported() && backdrop != null) {
        CouiDialogDefaults.material(dark)
    } else {
        null
    }
    val confirmColors = if (destructiveConfirm) {
        CouiDialogDefaults.primaryActionColors(colors.destructive)
    } else {
        null
    }
    val backState = remember { OverlayPredictiveBackState() }
    LaunchedEffect(visible) {
        if (visible) backState.snapReset()
    }
    val density = LocalDensity.current.density
    InputDialog(
        modifier = modifier
            .overlayPredictiveBack(
                enabled = visible,
                state = backState,
                onBack = onDismissRequest,
            )
            .graphicsLayer {
                val frame = OverlayPredictiveBackPolicy.dialogFrame(
                    progress = backState.progress.value,
                    edgeLeft = backState.edgeLeft,
                    density = density,
                )
                scaleX = frame.scale
                scaleY = frame.scale
                translationX = frame.translationX
                translationY = frame.translationY
                alpha = frame.alpha
            },
        state = state,
        onDismissRequest = onDismissRequest,
        confirmAction = CouiDialogAction(
            text = confirmText,
            onClick = onConfirm,
            enabled = confirmEnabled,
            style = CouiDialogActionStyle.Primary,
            colors = confirmColors,
        ),
        dark = dark,
        accent = CouiTheme.colorSchemeFor(dark).controlAccent,
        title = title,
        message = message,
        placeholder = placeholder,
        counter = counter,
        counterIsError = counterIsError,
        dismissAction = dismissText?.takeIf { it.isNotBlank() }?.let { text ->
            CouiDialogAction(
                text = text,
                onClick = onDismiss ?: onDismissRequest,
                style = CouiDialogActionStyle.Secondary,
            )
        },
        placement = placement,
        colors = colors,
        material = material,
        backdrop = backdrop,
        autoFocus = autoFocus,
        inputTransformation = inputTransformation,
        visible = visible,
        themeTint = Color.Transparent,
    )
}

@Composable
internal fun ZhiBottomSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    sheetHeight: Dp? = null,
    draggable: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    showDragHandle: Boolean = true,
    nestedScrollEnabled: Boolean = true,
    fullPageOverscroll: Boolean = false,
    scrollableContent: Boolean = true,
    leadingButton: CouiSheetButton? = null,
    trailingButton: CouiSheetButton? = null,
    onPredictiveBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val visibleState = remember { mutableStateOf(visible) }
    SideEffect { visibleState.value = visible }
    ZhiBottomSheet(
        visible = visibleState,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        title = title,
        sheetHeight = sheetHeight,
        draggable = draggable,
        dismissOnClickOutside = dismissOnClickOutside,
        showDragHandle = showDragHandle,
        nestedScrollEnabled = nestedScrollEnabled,
        fullPageOverscroll = fullPageOverscroll,
        scrollableContent = scrollableContent,
        leadingButton = leadingButton,
        trailingButton = trailingButton,
        onPredictiveBack = onPredictiveBack,
        content = content,
    )
}

@Composable
internal fun ZhiBottomSheet(
    visible: MutableState<Boolean>,
    onDismissRequest: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    title: String? = null,
    sheetHeight: Dp? = null,
    draggable: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    showDragHandle: Boolean = true,
    nestedScrollEnabled: Boolean = true,
    fullPageOverscroll: Boolean = false,
    scrollableContent: Boolean = true,
    leadingButton: CouiSheetButton? = null,
    trailingButton: CouiSheetButton? = null,
    onPredictiveBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = CouiTheme.isDark
    val backdrop = rememberCouiWindowBackdrop()
    val material = if (CouiDialogDefaults.isMaterialSupported() && backdrop != null) {
        CouiSheetDefaults.material(dark)
    } else {
        null
    }
    val backState = remember { OverlayPredictiveBackState() }
    val isVisible = visible.value
    LaunchedEffect(isVisible) {
        if (isVisible) backState.snapReset()
    }
    LaunchedEffect(isVisible, backState.committedEpoch) {
        if (isVisible && backState.committedEpoch > 0) {
            backState.animateReset()
        }
    }
    val density = LocalDensity.current.density
    val backAction: () -> Unit = onPredictiveBack ?: onDismissRequest ?: { visible.value = false }
    BottomSheet(
        modifier = modifier
            .overlayPredictiveBack(
                enabled = isVisible,
                state = backState,
                onBack = backAction,
            )
            .graphicsLayer {
                val frame = OverlayPredictiveBackPolicy.sheetFrame(
                    progress = backState.progress.value,
                    heightPx = size.height,
                    density = density,
                )
                transformOrigin = TransformOrigin(0.5f, 1f)
                scaleX = frame.scale
                scaleY = frame.scale
                translationY = frame.translationY
            },
        visible = visible,
        onDismissRequest = onDismissRequest,
        dark = dark,
        sheetHeight = sheetHeight,
        draggable = draggable,
        dismissOnClickOutside = dismissOnClickOutside,
        backdrop = backdrop,
        material = material,
        showDragHandle = showDragHandle,
        nestedScrollEnabled = nestedScrollEnabled,
        fullPageOverscroll = fullPageOverscroll,
        scrollableContent = scrollableContent,
        leadingButton = leadingButton,
        titleContent = title?.let { sheetTitle ->
            {
                CouiText(
                    text = sheetTitle,
                    kind = CouiTextKind.SheetTitle,
                    color = CouiTheme.colorSchemeFor(dark).onSurface,
                )
            }
        },
        trailingButton = trailingButton,
        themeTint = Color.Transparent,
        content = content,
    )
}

@Composable
internal fun <T> ZhiMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    items: List<CouiMenuItem<T>>,
    onItemClick: (CouiMenuItem<T>) -> Unit,
    modifier: Modifier = Modifier,
    anchor: CouiMenuAnchor? = null,
    headerText: String? = null,
    offset: DpOffset = DpOffset.Zero,
    showSelectionCheckmark: Boolean = false,
    dark: Boolean = CouiTheme.isDark,
    style: CouiMenuStyle = CouiMenuDefaults.style(dark = dark, themeTint = Color.Transparent),
    properties: PopupProperties = PopupProperties(focusable = true),
) {
    val backState = remember { OverlayPredictiveBackState() }
    LaunchedEffect(expanded) {
        if (expanded) backState.snapReset()
    }
    val density = LocalDensity.current.density
    Menu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        items = items,
        onItemClick = onItemClick,
        modifier = modifier
            .overlayPredictiveBack(
                enabled = expanded,
                state = backState,
                onBack = onDismissRequest,
            )
            .graphicsLayer {
                val frame = OverlayPredictiveBackPolicy.menuFrame(
                    progress = backState.progress.value,
                    edgeLeft = backState.edgeLeft,
                    density = density,
                )
                scaleX = frame.scale
                scaleY = frame.scale
                translationX = frame.translationX
                translationY = frame.translationY
                alpha = frame.alpha
            },
        showSelectionCheckmark = showSelectionCheckmark,
        style = style,
        offset = offset,
        properties = properties,
        anchor = anchor,
        headerText = headerText,
        themeTint = Color.Transparent,
    )
}
