package com.naivety.zhicolor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.drawCouiBackdrop
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.ui.components.coui.LocalBackgroundCouiBackdrop
import com.naivety.zhicolor.ui.theme.LocalAdaptivePalette
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark

@Composable
internal fun AppLinearProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
) {
    val dark = LocalEffectiveDark.current
    val bgBackdrop = LocalBackgroundCouiBackdrop.current
    val trackTint = CouiTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.12f else 0.10f)
    val rimColor = Color.White.copy(alpha = if (dark) 0.14f else 0.20f)
    val indicatorColor = LocalAdaptivePalette.current.accentHighlight.copy(alpha = if (dark) 0.66f else 0.72f)

    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(progress == null) {
        if (progress != null) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastNs != 0L) {
                    val dt = (now - lastNs) / 1_000_000_000f
                    phase = (phase + dt * 0.85f) % 1f
                }
                lastNs = now
            }
        }
    }

    val trackModifier = if (bgBackdrop != null) {
        Modifier
            .fillMaxWidth()
            .height(height)
            .drawCouiBackdrop(
                backdrop = bgBackdrop,
                shape = { CircleShape },
                effects = { blur(14.dp.toPx()) },
                onDrawSurface = {
                    drawRect(trackTint)
                    drawRoundRect(
                        color = rimColor,
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                        style = Stroke(width = 0.75.dp.toPx()),
                    )
                },
            )
    } else {
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackTint)
    }

    Box(modifier = modifier.then(trackModifier)) {
        Canvas(Modifier.matchParentSize()) {
            val radius = CornerRadius(size.height / 2f, size.height / 2f)
            if (progress != null) {
                val clamped = progress.coerceIn(0f, 1f)
                if (clamped > 0f) {
                    drawRoundRect(
                        color = indicatorColor,
                        topLeft = Offset.Zero,
                        size = Size(size.width * clamped, size.height),
                        cornerRadius = radius,
                    )
                }
            } else {
                val sweepWidth = size.width * 0.36f
                val startX = -sweepWidth + (size.width + sweepWidth) * phase
                val visibleStart = startX.coerceIn(0f, size.width)
                val visibleEnd = (startX + sweepWidth).coerceIn(0f, size.width)
                if (visibleEnd > visibleStart) {
                    drawRoundRect(
                        color = indicatorColor,
                        topLeft = Offset(visibleStart, 0f),
                        size = Size(visibleEnd - visibleStart, size.height),
                        cornerRadius = radius,
                    )
                }
            }
        }
    }
}
