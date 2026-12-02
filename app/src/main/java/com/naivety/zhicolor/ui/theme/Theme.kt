package com.naivety.zhicolor.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor as Material3LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.LocalContentColor as MiuixLocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

internal const val ADAPTIVE_THEME_TRANSITION_MS = 480

/** Effective polarity taking dynamic artwork backdrop luminance into account when active. */
internal val LocalEffectiveDark = staticCompositionLocalOf { false }

/** Smoothly animated polarity progress (0f = light, 1f = dark) synced with MiuixTheme colors. */
internal val LocalDarkFraction = compositionLocalOf { 0f }

/** Header/status-bar zone polarity calibrated from the top backdrop region. */
internal val LocalHeaderContentDark = staticCompositionLocalOf { false }

/** Use the device appearance and adaptive palette consistently for app colors and system-bar icons. */
@Composable
internal fun AppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    headerDarkTheme: Boolean = darkTheme,
    accentPalette: AdaptiveControlsPalette? = null,
    content: @Composable () -> Unit,
) {
    val dark = darkTheme
    val darkFraction by animateFloatAsState(
        targetValue = if (dark) 1f else 0f,
        animationSpec = tween(durationMillis = ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "appThemeDarkFraction",
    )
    val effectivePalette = accentPalette ?: AdaptiveAccentPolicy.neutral(dark).toComposePalette()
    val paletteArgb = effectivePalette.toArgb()
    val disabledAccent = effectivePalette.accent.copy(alpha = 0.36f)
    val disabledOnAccent = effectivePalette.onAccent.copy(alpha = 0.55f)
    val darkSliderTrack = Color(
        AdaptiveAccentPolicy.harmonizedInactiveTrackArgb(
            isDark = true,
            artworkActive = false,
            palette = paletteArgb,
        ),
    )
    val lightSliderTrack = Color(
        AdaptiveAccentPolicy.harmonizedInactiveTrackArgb(
            isDark = false,
            artworkActive = false,
            palette = paletteArgb,
        ),
    )
    val darkColors = darkColorScheme(
        primary = effectivePalette.accentText,
        onPrimary = effectivePalette.onAccent,
        primaryVariant = effectivePalette.accent,
        onPrimaryVariant = effectivePalette.onAccent,
        disabledPrimary = disabledAccent,
        disabledOnPrimary = disabledOnAccent,
        disabledPrimaryButton = effectivePalette.accent.copy(alpha = 0.34f),
        disabledOnPrimaryButton = disabledOnAccent,
        disabledPrimarySlider = disabledAccent,
        primaryContainer = effectivePalette.accentContainer,
        onPrimaryContainer = effectivePalette.accentText,
        sliderKeyPointForeground = effectivePalette.onAccent.copy(alpha = 0.65f),
        sliderBackground = darkSliderTrack,
    )
    val lightColors = lightColorScheme(
        primary = effectivePalette.accentText,
        onPrimary = effectivePalette.onAccent,
        primaryVariant = effectivePalette.accent,
        onPrimaryVariant = effectivePalette.onAccent,
        disabledPrimary = disabledAccent,
        disabledOnPrimary = disabledOnAccent,
        disabledPrimaryButton = effectivePalette.accent.copy(alpha = 0.34f),
        disabledOnPrimaryButton = disabledOnAccent,
        disabledPrimarySlider = disabledAccent,
        primaryContainer = effectivePalette.accentContainer,
        onPrimaryContainer = effectivePalette.accentText,
        sliderKeyPointForeground = effectivePalette.onAccent.copy(alpha = 0.65f),
        sliderBackground = lightSliderTrack,
    )
    val colors = when {
        darkFraction <= 0.001f -> lightColors
        darkFraction >= 0.999f -> darkColors
        else -> lerpMiuixColors(lightColors, darkColors, darkFraction)
    }
    val activity = LocalContext.current.hostActivity()
    SideEffect {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !headerDarkTheme
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(
        LocalEffectiveDark provides dark,
        LocalDarkFraction provides darkFraction,
        LocalHeaderContentDark provides headerDarkTheme,
        LocalAdaptivePalette provides effectivePalette,
    ) {
        MiuixTheme(colors = colors) {
            CompositionLocalProvider(
                MiuixLocalContentColor provides colors.onSurface,
                Material3LocalContentColor provides colors.onSurface,
            ) {
                content()
            }
        }
    }
}

private fun lerpMiuixColors(light: Colors, dark: Colors, t: Float): Colors = light.copy(
    primary = lerp(light.primary, dark.primary, t),
    onPrimary = lerp(light.onPrimary, dark.onPrimary, t),
    primaryVariant = lerp(light.primaryVariant, dark.primaryVariant, t),
    onPrimaryVariant = lerp(light.onPrimaryVariant, dark.onPrimaryVariant, t),
    error = lerp(light.error, dark.error, t),
    onError = lerp(light.onError, dark.onError, t),
    errorContainer = lerp(light.errorContainer, dark.errorContainer, t),
    onErrorContainer = lerp(light.onErrorContainer, dark.onErrorContainer, t),
    disabledPrimary = lerp(light.disabledPrimary, dark.disabledPrimary, t),
    disabledOnPrimary = lerp(light.disabledOnPrimary, dark.disabledOnPrimary, t),
    disabledPrimaryButton = lerp(light.disabledPrimaryButton, dark.disabledPrimaryButton, t),
    disabledOnPrimaryButton = lerp(light.disabledOnPrimaryButton, dark.disabledOnPrimaryButton, t),
    disabledPrimarySlider = lerp(light.disabledPrimarySlider, dark.disabledPrimarySlider, t),
    primaryContainer = lerp(light.primaryContainer, dark.primaryContainer, t),
    onPrimaryContainer = lerp(light.onPrimaryContainer, dark.onPrimaryContainer, t),
    secondary = lerp(light.secondary, dark.secondary, t),
    onSecondary = lerp(light.onSecondary, dark.onSecondary, t),
    secondaryVariant = lerp(light.secondaryVariant, dark.secondaryVariant, t),
    onSecondaryVariant = lerp(light.onSecondaryVariant, dark.onSecondaryVariant, t),
    disabledSecondary = lerp(light.disabledSecondary, dark.disabledSecondary, t),
    disabledOnSecondary = lerp(light.disabledOnSecondary, dark.disabledOnSecondary, t),
    disabledSecondaryVariant = lerp(light.disabledSecondaryVariant, dark.disabledSecondaryVariant, t),
    disabledOnSecondaryVariant = lerp(light.disabledOnSecondaryVariant, dark.disabledOnSecondaryVariant, t),
    secondaryContainer = lerp(light.secondaryContainer, dark.secondaryContainer, t),
    onSecondaryContainer = lerp(light.onSecondaryContainer, dark.onSecondaryContainer, t),
    secondaryContainerVariant = lerp(light.secondaryContainerVariant, dark.secondaryContainerVariant, t),
    onSecondaryContainerVariant = lerp(light.onSecondaryContainerVariant, dark.onSecondaryContainerVariant, t),
    tertiaryContainer = lerp(light.tertiaryContainer, dark.tertiaryContainer, t),
    onTertiaryContainer = lerp(light.onTertiaryContainer, dark.onTertiaryContainer, t),
    tertiaryContainerVariant = lerp(light.tertiaryContainerVariant, dark.tertiaryContainerVariant, t),
    background = lerp(light.background, dark.background, t),
    onBackground = lerp(light.onBackground, dark.onBackground, t),
    onBackgroundVariant = lerp(light.onBackgroundVariant, dark.onBackgroundVariant, t),
    surface = lerp(light.surface, dark.surface, t),
    onSurface = lerp(light.onSurface, dark.onSurface, t),
    surfaceVariant = lerp(light.surfaceVariant, dark.surfaceVariant, t),
    onSurfaceSecondary = lerp(light.onSurfaceSecondary, dark.onSurfaceSecondary, t),
    onSurfaceVariantSummary = lerp(light.onSurfaceVariantSummary, dark.onSurfaceVariantSummary, t),
    onSurfaceVariantActions = lerp(light.onSurfaceVariantActions, dark.onSurfaceVariantActions, t),
    disabledOnSurface = lerp(light.disabledOnSurface, dark.disabledOnSurface, t),
    surfaceContainer = lerp(light.surfaceContainer, dark.surfaceContainer, t),
    onSurfaceContainer = lerp(light.onSurfaceContainer, dark.onSurfaceContainer, t),
    onSurfaceContainerVariant = lerp(light.onSurfaceContainerVariant, dark.onSurfaceContainerVariant, t),
    surfaceContainerHigh = lerp(light.surfaceContainerHigh, dark.surfaceContainerHigh, t),
    onSurfaceContainerHigh = lerp(light.onSurfaceContainerHigh, dark.onSurfaceContainerHigh, t),
    surfaceContainerHighest = lerp(light.surfaceContainerHighest, dark.surfaceContainerHighest, t),
    onSurfaceContainerHighest = lerp(light.onSurfaceContainerHighest, dark.onSurfaceContainerHighest, t),
    outline = lerp(light.outline, dark.outline, t),
    dividerLine = lerp(light.dividerLine, dark.dividerLine, t),
    windowDimming = lerp(light.windowDimming, dark.windowDimming, t),
    sliderKeyPoint = lerp(light.sliderKeyPoint, dark.sliderKeyPoint, t),
    sliderKeyPointForeground = lerp(light.sliderKeyPointForeground, dark.sliderKeyPointForeground, t),
    sliderBackground = lerp(light.sliderBackground, dark.sliderBackground, t),
)

private tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> if (baseContext === this) null else baseContext.hostActivity()
    else -> null
}
