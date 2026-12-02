package com.naivety.zhicolor.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.highlight.Highlight
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive
import com.naivety.zhicolor.ui.theme.ADAPTIVE_THEME_TRANSITION_MS
import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import com.naivety.zhicolor.ui.theme.LocalAdaptivePalette
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import com.naivety.zhicolor.ui.theme.toArgb
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ScrollBarAdapter
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderColors
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.SwitchColors
import top.yukonga.miuix.kmp.basic.SwitchDefaults
import top.yukonga.miuix.kmp.basic.rememberScrollBarAdapter
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/**
 * Applies ordinary Gaussian backdrop blur and translucent surface tinting without liquid-glass refraction,
 * so interactive controls (switches, sliders, progress bars, scrollbars) remain calm and legible.
 */
@Composable
internal fun Modifier.controlFrostBackdrop(
    shape: Shape = CircleShape,
    blurRadius: Dp = 16.dp,
    surfaceTint: Color,
    highlightAlpha: Float = 0.18f,
): Modifier {
    val backdrop = LocalCardBackdrop.current ?: LocalGlassOverlayBackdrop.current
    return if (backdrop != null) {
        this
            .clip(shape)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = { blur(blurRadius.toPx()) },
                highlight = { Highlight.Default.copy(alpha = highlightAlpha) },
                onDrawSurface = { drawRect(surfaceTint) },
            )
    } else {
        this.clip(shape).background(surfaceTint, shape)
    }
}

@Composable
internal fun adaptiveSwitchColors(): SwitchColors {
    val palette = LocalAdaptivePalette.current
    val dark = LocalEffectiveDark.current
    val artworkActive = LocalArtworkBackgroundActive.current
    val uncheckedTrackRgb = Color(
        AdaptiveAccentPolicy.harmonizedInactiveTrackArgb(
            isDark = dark,
            artworkActive = artworkActive,
            palette = palette.toArgb(),
        ) or 0xFF000000.toInt(),
    )
    val uncheckedTrack by animateColorAsState(
        targetValue = uncheckedTrackRgb.copy(alpha = if (dark) 0.28f else 0.32f),
        animationSpec = tween(ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "miuixSwitchUncheckedTrack",
    )
    val checkedTrack by animateColorAsState(
        targetValue = palette.accent.copy(alpha = if (dark) 0.56f else 0.62f),
        animationSpec = tween(ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "miuixSwitchCheckedTrack",
    )
    val uncheckedThumb by animateColorAsState(
        targetValue = (if (dark) Color(0xFFF2F4F8) else Color.White).copy(alpha = 0.90f),
        animationSpec = tween(ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "miuixSwitchUncheckedThumb",
    )
    return SwitchDefaults.switchColors(
        checkedThumbColor = palette.onAccent.copy(alpha = 0.94f),
        uncheckedThumbColor = uncheckedThumb,
        disabledCheckedThumbColor = palette.onAccent.copy(alpha = 0.50f),
        disabledUncheckedThumbColor = uncheckedThumb.copy(alpha = 0.48f),
        checkedTrackColor = checkedTrack,
        uncheckedTrackColor = uncheckedTrack,
        disabledCheckedTrackColor = palette.accent.copy(alpha = 0.28f),
        disabledUncheckedTrackColor = uncheckedTrackRgb.copy(alpha = 0.16f),
    )
}

@Composable
internal fun adaptiveSliderColors(): SliderColors {
    val palette = LocalAdaptivePalette.current
    val dark = LocalEffectiveDark.current
    val darkFraction = LocalDarkFraction.current
    val foreground by animateColorAsState(
        targetValue = palette.accent.copy(alpha = if (dark) 0.58f else 0.64f),
        animationSpec = tween(ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "miuixSliderForeground",
    )
    val keyPointAlpha = 0.24f + (0.32f - 0.24f) * darkFraction
    return SliderDefaults.sliderColors(
        foregroundColor = foreground,
        disabledForegroundColor = palette.accent.copy(alpha = 0.28f),
        backgroundColor = Color.Transparent,
        disabledBackgroundColor = Color.Transparent,
        thumbColor = palette.onAccent.copy(alpha = 0.94f),
        disabledThumbColor = palette.onAccent.copy(alpha = 0.50f),
        keyPointColor = MiuixTheme.colorScheme.onSurface.copy(alpha = keyPointAlpha),
        keyPointForegroundColor = palette.onAccent.copy(alpha = 0.65f),
    )
}

/** Native MIUIX Switch with ordinary frosted backdrop blur and cover-reactive translucent fill. */
@Composable
internal fun AppSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val darkFraction = LocalDarkFraction.current
    val surfaceAlpha = 0.06f + (0.08f - 0.06f) * darkFraction
    val highlightAlpha = 0.24f + (0.18f - 0.24f) * darkFraction
    Box(
        modifier = modifier.wrapContentSize(Alignment.Center),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .matchParentSize()
                .controlFrostBackdrop(
                    shape = CircleShape,
                    blurRadius = 16.dp,
                    surfaceTint = MiuixTheme.colorScheme.onSurface.copy(alpha = surfaceAlpha),
                    highlightAlpha = highlightAlpha,
                ),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = adaptiveSwitchColors(),
            enabled = enabled,
        )
    }
}

/** Native MIUIX preference row embedding frosted [AppSwitch] with cover-reactive adaptive colors. */
@Composable
internal fun AppSwitchPreference(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
    BasicComponent(
        title = title,
        summary = summary,
        modifier = modifier.semantics { role = Role.Switch },
        enabled = enabled,
        onClick = {
            if (enabled) currentOnCheckedChange(!checked)
        },
        endActions = {
            AppSwitch(
                checked = checked,
                onCheckedChange = currentOnCheckedChange,
                enabled = enabled,
            )
        },
    )
}

/** Native MIUIX Slider with ordinary frosted backdrop blur and cover-reactive translucent track. */
@Composable
internal fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val palette = LocalAdaptivePalette.current
    val dark = LocalEffectiveDark.current
    val darkFraction = LocalDarkFraction.current
    val artworkActive = LocalArtworkBackgroundActive.current
    val rawTrackRgb = Color(
        AdaptiveAccentPolicy.harmonizedInactiveTrackArgb(
            isDark = dark,
            artworkActive = artworkActive,
            palette = palette.toArgb(),
        ) or 0xFF000000.toInt(),
    )
    val frostedTrackTint by animateColorAsState(
        targetValue = rawTrackRgb.copy(alpha = if (dark) 0.26f else 0.30f),
        animationSpec = tween(ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "miuixSliderFrostTint",
    )
    val sliderHighlightAlpha = 0.22f + (0.16f - 0.22f) * darkFraction
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(SliderDefaults.MinHeight)
                .controlFrostBackdrop(
                    shape = CircleShape,
                    blurRadius = 16.dp,
                    surfaceTint = frostedTrackTint,
                    highlightAlpha = sliderHighlightAlpha,
                ),
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            colors = adaptiveSliderColors(),
        )
    }
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
internal fun AppVerticalScrollbar(
    state: LazyListState,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 0.dp,
) {
    AppVerticalScrollbarImpl(
        adapter = rememberScrollBarAdapter(state),
        topPadding = topPadding,
        bottomPadding = bottomPadding,
        modifier = modifier,
    )
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
internal fun AppVerticalScrollbar(
    state: ScrollState,
    modifier: Modifier = Modifier,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 0.dp,
) {
    AppVerticalScrollbarImpl(
        adapter = rememberScrollBarAdapter(state),
        topPadding = topPadding,
        bottomPadding = bottomPadding,
        modifier = modifier,
    )
}

@OptIn(ExperimentalScrollBarApi::class)
@Composable
private fun AppVerticalScrollbarImpl(
    adapter: ScrollBarAdapter,
    topPadding: Dp,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val darkFraction = LocalDarkFraction.current
    val palette = LocalAdaptivePalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var containerHeightPx by remember { mutableIntStateOf(0) }
    var isDragging by remember { mutableStateOf(false) }
    var revealNonce by remember { mutableIntStateOf(0) }
    val alphaAnim = remember { Animatable(0f) }

    val maxScroll = (adapter.contentSize - adapter.viewportSize).coerceAtLeast(0.0)
    LaunchedEffect(adapter) {
        snapshotFlow { adapter.scrollOffset }
            .drop(1)
            .collect {
                if (adapter.contentSize - adapter.viewportSize > 4.0) {
                    revealNonce++
                }
            }
    }

    LaunchedEffect(revealNonce, isDragging) {
        if (isDragging) {
            alphaAnim.snapTo(1f)
            return@LaunchedEffect
        }
        if (revealNonce == 0) return@LaunchedEffect
        alphaAnim.snapTo(1f)
        delay(900L)
        alphaAnim.animateTo(0f, tween(280))
    }

    val topPadPx = with(density) { topPadding.toPx() }
    val bottomPadPx = with(density) { bottomPadding.toPx() }
    val edgePadPx = with(density) { 6.dp.toPx() }
    val trackHeightPx = (containerHeightPx.toFloat() - topPadPx - bottomPadPx - edgePadPx * 2f).coerceAtLeast(1f)
    val minThumbPx = with(density) { 36.dp.toPx() }.coerceAtMost(trackHeightPx)
    val maxThumbPx = (trackHeightPx * 0.65f).coerceAtLeast(minThumbPx)
    val visibleRatio = if (adapter.contentSize > 0.0 && adapter.viewportSize > 0.0) {
        (adapter.viewportSize / adapter.contentSize).toFloat().coerceIn(0f, 1f)
    } else {
        1f
    }
    val thumbLengthPx = (trackHeightPx * visibleRatio).coerceIn(minThumbPx, maxThumbPx)
    val scrollableTrackPx = (trackHeightPx - thumbLengthPx).coerceAtLeast(0f)
    val fraction = if (maxScroll > 0.0) (adapter.scrollOffset / maxScroll).toFloat().coerceIn(0f, 1f) else 0f
    val thumbOffsetPx = topPadPx + edgePadPx + fraction * scrollableTrackPx

    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 6.dp else 4.dp,
        animationSpec = tween(150),
        label = "scrollbarThumbWidth",
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(24.dp)
            .onSizeChanged { containerHeightPx = it.height }
            .pointerInput(adapter, trackHeightPx, thumbOffsetPx, thumbLengthPx, maxScroll, alphaAnim.value > 0.05f) {
                if (maxScroll <= 4.0 || alphaAnim.value <= 0.05f) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val hitMargin = 10.dp.toPx()
                    if (down.position.y < thumbOffsetPx - hitMargin ||
                        down.position.y > thumbOffsetPx + thumbLengthPx + hitMargin
                    ) {
                        return@awaitEachGesture
                    }
                    isDragging = true
                    down.consume()
                    val availableDragPx = (trackHeightPx - thumbLengthPx).coerceAtLeast(1f)
                    drag(down.id) { change ->
                        val dy = change.positionChange().y
                        if (dy != 0f) {
                            change.consume()
                            val scrollDelta = (dy / availableDragPx) * maxScroll
                            scope.launch {
                                adapter.scrollTo((adapter.scrollOffset + scrollDelta).coerceIn(0.0, maxScroll))
                            }
                        }
                    }
                    isDragging = false
                    revealNonce++
                }
            },
    ) {
        val visibleAlpha = if (maxScroll > 4.0) alphaAnim.value else 0f
        if (visibleAlpha > 0.01f || isDragging) {
            val activeAlpha = if (isDragging) 1f else visibleAlpha
            val thumbHeightDp = with(density) { thumbLengthPx.toDp() }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 3.dp)
                    .offset { IntOffset(0, thumbOffsetPx.roundToInt()) }
                    .width(thumbWidth)
                    .height(thumbHeightDp)
                    .graphicsLayer { alpha = activeAlpha }
                    .controlFrostBackdrop(
                        shape = CircleShape,
                        blurRadius = 12.dp,
                        surfaceTint = palette.accent.copy(alpha = 0.52f + (0.46f - 0.52f) * darkFraction),
                        highlightAlpha = 0.26f + (0.20f - 0.26f) * darkFraction,
                    ),
            )
        }
    }
}
