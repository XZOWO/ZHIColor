package com.naivety.zhicolor.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.naivety.zhicolor.ui.theme.LocalAdaptivePalette
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AppLinearProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
) {
    val dark = LocalEffectiveDark.current
    val barModifier = modifier
        .fillMaxWidth()
        .height(height)
        .controlFrostBackdrop(
            shape = CircleShape,
            blurRadius = 14.dp,
            surfaceTint = MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.12f else 0.10f),
            highlightAlpha = if (dark) 0.14f else 0.20f,
        )
    val color = LocalAdaptivePalette.current.accentHighlight.copy(alpha = if (dark) 0.66f else 0.72f)
    val trackColor = Color.Transparent
    if (progress != null) {
        val clamped = progress.coerceIn(0f, 1f)
        LinearProgressIndicator(
            progress = { clamped },
            modifier = barModifier,
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    } else {
        LinearProgressIndicator(
            modifier = barModifier,
            color = color,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            gapSize = 0.dp,
        )
    }
}
