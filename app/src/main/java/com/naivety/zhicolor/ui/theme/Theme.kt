package com.naivety.zhicolor.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.itos.coui.effect.LocalCouiContourGlowEnabled
import com.itos.coui.theme.CouiColorScheme
import com.itos.coui.theme.CouiPresets
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiDarkTheme
import com.naivety.zhicolor.ui.components.background.LocalArtworkBackgroundActive

internal const val ADAPTIVE_THEME_TRANSITION_MS = 480

/** Cross-cutting composition locals preserved for adaptive glass & canvas components. */
internal val LocalEffectiveDark = staticCompositionLocalOf { false }

internal val LocalDarkFraction = compositionLocalOf { 0f }

internal val LocalHeaderContentDark = staticCompositionLocalOf { false }

private val TransitionFloatSpec = tween<Float>(
    durationMillis = ADAPTIVE_THEME_TRANSITION_MS,
    easing = FastOutSlowInEasing,
)

private val TransitionColorSpec = tween<Color>(
    durationMillis = ADAPTIVE_THEME_TRANSITION_MS,
    easing = FastOutSlowInEasing,
)

internal fun lerpCouiColorScheme(
    start: CouiColorScheme,
    stop: CouiColorScheme,
    fraction: Float,
): CouiColorScheme {
    val t = fraction.coerceIn(0f, 1f)
    return CouiColorScheme(
        accent = lerp(start.accent, stop.accent, t),
        onAccent = lerp(start.onAccent, stop.onAccent, t),
        surface = lerp(start.surface, stop.surface, t),
        container = lerp(start.container, stop.container, t),
        onSurface = lerp(start.onSurface, stop.onSurface, t),
        onSurfaceVariant = lerp(start.onSurfaceVariant, stop.onSurfaceVariant, t),
        outlineVariant = lerp(start.outlineVariant, stop.outlineVariant, t),
        accentOnSurface = lerp(start.accentOnSurface, stop.accentOnSurface, t),
        menuSurface = lerp(start.menuSurface, stop.menuSurface, t),
        checkboxAccent = lerp(start.checkboxAccent, stop.checkboxAccent, t),
        menuCheckboxAccent = lerp(start.menuCheckboxAccent, stop.menuCheckboxAccent, t),
        background = lerp(start.background, stop.background, t),
        card = lerp(start.card, stop.card, t),
    )
}

@Composable
internal fun rememberHeaderForegroundColor(): Color {
    val target = if (LocalArtworkBackgroundActive.current) {
        if (LocalHeaderContentDark.current) Color(0xFFF5F7FA) else Color(0xFF14161A)
    } else {
        CouiTheme.colorScheme.onSurface
    }
    val animated by animateColorAsState(
        targetValue = target,
        animationSpec = TransitionColorSpec,
        label = "headerForeground",
    )
    return animated
}

@Composable
internal fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    headerDarkTheme: Boolean = darkTheme,
    accentPalette: AdaptiveControlsPalette? = null,
    content: @Composable () -> Unit,
) {
    val palette = accentPalette ?: remember(darkTheme) {
        AdaptiveAccentPolicy.neutral(darkTheme).toComposePalette()
    }
    val darkFraction by animateFloatAsState(
        targetValue = if (darkTheme) 1f else 0f,
        animationSpec = TransitionFloatSpec,
        label = "themeDarkFraction",
    )
    val animatedAccent by animateColorAsState(
        targetValue = if (palette.isChromatic) {
            palette.accent
        } else {
            if (darkTheme) CouiPresets.Dark.accent else CouiPresets.Light.accent
        },
        animationSpec = TransitionColorSpec,
        label = "themeAccent",
    )
    val animatedOnAccent by animateColorAsState(
        targetValue = if (palette.isChromatic) {
            palette.onAccent
        } else {
            Color.White
        },
        animationSpec = TransitionColorSpec,
        label = "themeOnAccent",
    )
    val animatedAccentText by animateColorAsState(
        targetValue = if (palette.isChromatic) {
            palette.accentText
        } else {
            if (darkTheme) CouiPresets.Dark.accentOnSurface else CouiPresets.Light.accentOnSurface
        },
        animationSpec = TransitionColorSpec,
        label = "themeAccentText",
    )

    val lightScheme = CouiPresets.Light.copy(
        accent = animatedAccent,
        onAccent = animatedOnAccent,
        accentOnSurface = animatedAccentText,
        checkboxAccent = animatedAccent,
        menuCheckboxAccent = animatedAccentText,
        background = Color(0xFFF3F4F6),
        surface = Color(0xFFF7F8FA),
        container = Color.White,
        menuSurface = Color(0xFFF7F8FA),
        card = Color(0xD9FFFFFF),
        outlineVariant = Color(0x16000000),
    )
    val darkScheme = CouiPresets.Dark.copy(
        accent = animatedAccent,
        onAccent = animatedOnAccent,
        accentOnSurface = animatedAccentText,
        checkboxAccent = animatedAccent,
        menuCheckboxAccent = animatedAccentText,
        background = Color(0xFF0A0B0E),
        surface = Color(0xFF1C1E24),
        container = Color(0xFF282B33),
        menuSurface = Color(0xFF282B33),
        card = Color(0xB8181A20),
        outlineVariant = Color(0x1EFFFFFF),
    )
    val colorScheme = remember(lightScheme, darkScheme, darkFraction) {
        lerpCouiColorScheme(lightScheme, darkScheme, darkFraction)
    }

    CouiTheme(
        darkTheme = darkTheme,
        colorScheme = colorScheme,
        materialTint = Color.Transparent,
    ) {
        CompositionLocalProvider(
            LocalCouiDarkTheme provides darkTheme,
            LocalCouiContourGlowEnabled provides true,
            LocalEffectiveDark provides darkTheme,
            LocalDarkFraction provides darkFraction,
            LocalHeaderContentDark provides headerDarkTheme,
            LocalAdaptivePalette provides palette,
            content = content,
        )
    }
}
