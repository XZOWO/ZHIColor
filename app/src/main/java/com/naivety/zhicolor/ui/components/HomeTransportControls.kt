package com.naivety.zhicolor.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.naivety.zhicolor.home.HomeCardPolicy
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.itos.coui.theme.CouiTheme
import kotlin.math.hypot

/**
 * Custom-drawn iOS-inspired transport buttons with organic rounded geometry, tactile press
 * compression with circular highlight bloom, dual-layer Play/Pause morph, and 3-wedge skip relay.
 */
@Composable
internal fun HomeTransportControls(
    playing: Boolean,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = CouiTheme.colorScheme.onSurface
    var previousPulse by remember { mutableIntStateOf(0) }
    var nextPulse by remember { mutableIntStateOf(0) }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TransportIconButton(
            buttonSize = 56.dp,
            contentDescriptionText = "Previous",
            onClick = {
                previousPulse++
                onPrevious()
            },
        ) {
            SkipRelayIcon(
                forward = false,
                pulseNonce = previousPulse,
                tint = tint,
                modifier = Modifier.size(34.dp),
            )
        }

        TransportIconButton(
            buttonSize = 64.dp,
            contentDescriptionText = if (playing) "Pause" else "Play",
            onClick = onPlayPause,
        ) {
            PlayPauseMorphIcon(
                playing = playing,
                tint = tint,
                modifier = Modifier.size(34.dp),
            )
        }

        TransportIconButton(
            buttonSize = 56.dp,
            contentDescriptionText = "Next",
            onClick = {
                nextPulse++
                onNext()
            },
        ) {
            SkipRelayIcon(
                forward = true,
                pulseNonce = nextPulse,
                tint = tint,
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

@Composable
private fun TransportIconButton(
    buttonSize: Dp,
    contentDescriptionText: String,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val darkFraction = LocalDarkFraction.current
    val highlightColor = CouiTheme.colorScheme.onSurface.copy(alpha = 0.11f + (0.16f - 0.11f) * darkFraction)
    val interactionSource = remember { MutableInteractionSource() }
    val tiltSuppression = LocalCardTiltSuppression.current
    var holdingTiltSuppression by remember { mutableStateOf(false) }
    val pressScale = remember { Animatable(1f) }
    val highlightAlpha = remember { Animatable(0f) }
    var pressedAtMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(tiltSuppression) {
        onDispose {
            if (holdingTiltSuppression) {
                holdingTiltSuppression = false
                tiltSuppression?.let {
                    it.activeChildren = (it.activeChildren - 1).coerceAtLeast(0)
                }
            }
        }
    }

    LaunchedEffect(interactionSource) {
        var pressJob: kotlinx.coroutines.Job? = null
        var releaseJob: kotlinx.coroutines.Job? = null
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    releaseJob?.cancel()
                    pressedAtMs = SystemClock.uptimeMillis()
                    pressJob = launch {
                        launch { pressScale.animateTo(0.84f, spring(dampingRatio = 0.72f, stiffness = 720f)) }
                        launch { highlightAlpha.animateTo(1f, tween(90)) }
                    }
                }
                is PressInteraction.Release -> {
                    val elapsed = SystemClock.uptimeMillis() - pressedAtMs
                    val holdMs = (90L - elapsed).coerceAtLeast(0L)
                    releaseJob = launch {
                        if (holdMs > 0L) delay(holdMs)
                        pressJob?.cancel()
                        launch { pressScale.animateTo(1f, spring(dampingRatio = 0.56f, stiffness = 360f)) }
                        launch { highlightAlpha.animateTo(0f, tween(260)) }
                    }
                }
                is PressInteraction.Cancel -> {
                    pressJob?.cancel()
                    releaseJob = launch {
                        launch { pressScale.animateTo(1f, spring(dampingRatio = 0.60f, stiffness = 420f)) }
                        launch { highlightAlpha.animateTo(0f, tween(180)) }
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .pointerInput(tiltSuppression) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val anyPressed = event.changes.any { it.pressed }
                        if (anyPressed && !holdingTiltSuppression) {
                            holdingTiltSuppression = true
                            tiltSuppression?.let { it.activeChildren++ }
                        } else if (!anyPressed && holdingTiltSuppression) {
                            holdingTiltSuppression = false
                            tiltSuppression?.let {
                                it.activeChildren = (it.activeChildren - 1).coerceAtLeast(0)
                            }
                        }
                    }
                }
            }
            .semantics { contentDescription = contentDescriptionText }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val a = highlightAlpha.value.coerceIn(0f, 1f)
            if (a > 0.01f) {
                drawCircle(
                    color = highlightColor.copy(alpha = highlightColor.alpha * a),
                    radius = (size.minDimension * 0.5f) * (0.86f + 0.14f * pressScale.value),
                )
            }
        }
        Box(
            modifier = Modifier.graphicsLayer {
                scaleX = pressScale.value
                scaleY = pressScale.value
            },
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

@Composable
private fun PlayPauseMorphIcon(
    playing: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    var initialized by remember { mutableStateOf(false) }
    val playScale = remember { Animatable(if (playing) 0f else 1f) }
    val playAlpha = remember { Animatable(if (playing) 0f else 1f) }
    val pauseScale = remember { Animatable(if (playing) 1f else 0f) }
    val pauseAlpha = remember { Animatable(if (playing) 1f else 0f) }

    LaunchedEffect(playing) {
        if (!initialized) {
            initialized = true
            playScale.snapTo(if (playing) 0f else 1f)
            playAlpha.snapTo(if (playing) 0f else 1f)
            pauseScale.snapTo(if (playing) 1f else 0f)
            pauseAlpha.snapTo(if (playing) 1f else 0f)
            return@LaunchedEffect
        }
        val enterScaleSpec = spring<Float>(dampingRatio = 0.74f, stiffness = 380f)
        val enterAlphaSpec = tween<Float>(durationMillis = 140)
        val exitSpec = tween<Float>(durationMillis = 110)
        if (playing) {
            launch {
                playScale.animateTo(0.08f, exitSpec)
                playScale.snapTo(0f)
            }
            launch { playAlpha.animateTo(0f, exitSpec) }
            launch {
                if (pauseScale.value < 0.12f) pauseScale.snapTo(0.22f)
                pauseScale.animateTo(1f, enterScaleSpec)
            }
            launch { pauseAlpha.animateTo(1f, enterAlphaSpec) }
        } else {
            launch {
                pauseScale.animateTo(0.08f, exitSpec)
                pauseScale.snapTo(0f)
            }
            launch { pauseAlpha.animateTo(0f, exitSpec) }
            launch {
                if (playScale.value < 0.12f) playScale.snapTo(0.22f)
                playScale.animateTo(1f, enterScaleSpec)
            }
            launch { playAlpha.animateTo(1f, enterAlphaSpec) }
        }
    }

    val playPath = remember { Path() }
    Canvas(modifier) {
        if (playAlpha.value > 0.01f && playScale.value > 0.01f) {
            drawCustomPlayGlyph(
                path = playPath,
                color = tint,
                scaleFactor = playScale.value,
                alpha = playAlpha.value,
            )
        }
        if (pauseAlpha.value > 0.01f && pauseScale.value > 0.01f) {
            drawCustomPauseGlyph(
                color = tint,
                scaleFactor = pauseScale.value,
                alpha = pauseAlpha.value,
            )
        }
    }
}

@Composable
private fun SkipRelayIcon(
    forward: Boolean,
    pulseNonce: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(pulseNonce) {
        if (pulseNonce <= 0) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.64f, stiffness = 310f),
        )
        progress.snapTo(0f)
    }

    val wedgePath = remember { Path() }
    Canvas(modifier) {
        val relay = HomeCardPolicy.computeSkipRelayState(progress.value)
        val boxW = size.width
        val boxH = size.height
        val wedgeH = boxH * 0.56f
        val wedgeW = wedgeH * 0.80f

        scale(scaleX = if (forward) 1f else -1f, scaleY = 1f) {
            if (relay.emergingAlpha > 0.01f && relay.emergingScale > 0.01f) {
                drawCustomSkipWedge(
                    path = wedgePath,
                    center = Offset(boxW * 0.5f + relay.emergingOffsetNorm * boxW, boxH * 0.5f),
                    wedgeW = wedgeW,
                    wedgeH = wedgeH,
                    color = tint,
                    scaleFactor = relay.emergingScale,
                    alpha = relay.emergingAlpha,
                )
            }
            drawCustomSkipWedge(
                path = wedgePath,
                center = Offset(boxW * 0.5f + relay.advancingOffsetNorm * boxW, boxH * 0.5f),
                wedgeW = wedgeW,
                wedgeH = wedgeH,
                color = tint,
                scaleFactor = 1f,
                alpha = 1f,
            )
            if (relay.exitingAlpha > 0.01f && relay.exitingScale > 0.01f) {
                drawCustomSkipWedge(
                    path = wedgePath,
                    center = Offset(boxW * 0.5f + relay.exitingOffsetNorm * boxW, boxH * 0.5f),
                    wedgeW = wedgeW,
                    wedgeH = wedgeH,
                    color = tint,
                    scaleFactor = relay.exitingScale,
                    alpha = relay.exitingAlpha,
                )
            }
        }
    }
}

private fun DrawScope.drawCustomPlayGlyph(
    path: Path,
    color: Color,
    scaleFactor: Float,
    alpha: Float,
) {
    val glyphH = size.minDimension * 0.78f
    val glyphW = glyphH * 0.86f
    val opticalShiftX = glyphW * 0.07f
    val cx = size.width * 0.5f + opticalShiftX
    val cy = size.height * 0.5f
    buildFilletedRightTriangle(
        path = path,
        leftX = -glyphW * 0.5f,
        rightX = glyphW * 0.5f,
        halfH = glyphH * 0.5f,
        filletRadius = glyphH * 0.165f,
    )
    translate(cx, cy) {
        scale(scaleFactor, pivot = Offset.Zero) {
            drawPath(
                path = path,
                color = color.copy(alpha = color.alpha * alpha.coerceIn(0f, 1f)),
            )
        }
    }
}

private fun DrawScope.drawCustomPauseGlyph(
    color: Color,
    scaleFactor: Float,
    alpha: Float,
) {
    val barH = size.minDimension * 0.68f
    val barW = barH * 0.27f
    val gap = barH * 0.20f
    val totalHalf = barW + gap * 0.5f
    val cx = size.width * 0.5f
    val cy = size.height * 0.5f
    val corner = barW * 0.44f
    val tint = color.copy(alpha = color.alpha * alpha.coerceIn(0f, 1f))
    translate(cx, cy) {
        scale(scaleFactor, pivot = Offset.Zero) {
            drawRoundRect(
                color = tint,
                topLeft = Offset(-totalHalf, -barH * 0.5f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(corner, corner),
            )
            drawRoundRect(
                color = tint,
                topLeft = Offset(gap * 0.5f, -barH * 0.5f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(corner, corner),
            )
        }
    }
}

private fun DrawScope.drawCustomSkipWedge(
    path: Path,
    center: Offset,
    wedgeW: Float,
    wedgeH: Float,
    color: Color,
    scaleFactor: Float,
    alpha: Float,
) {
    buildFilletedRightTriangle(
        path = path,
        leftX = -wedgeW * 0.5f,
        rightX = wedgeW * 0.5f,
        halfH = wedgeH * 0.5f,
        filletRadius = wedgeH * 0.155f,
    )
    translate(center.x, center.y) {
        scale(scaleFactor, pivot = Offset.Zero) {
            drawPath(
                path = path,
                color = color.copy(alpha = color.alpha * alpha.coerceIn(0f, 1f)),
            )
        }
    }
}

private fun buildFilletedRightTriangle(
    path: Path,
    leftX: Float,
    rightX: Float,
    halfH: Float,
    filletRadius: Float,
) {
    val p0 = Offset(leftX, -halfH)
    val p1 = Offset(rightX, 0f)
    val p2 = Offset(leftX, halfH)
    val points = arrayOf(p0, p1, p2)

    path.reset()
    for (i in 0 until 3) {
        val prev = points[(i + 2) % 3]
        val curr = points[i]
        val next = points[(i + 1) % 3]

        val vPrevX = prev.x - curr.x
        val vPrevY = prev.y - curr.y
        val lenPrev = hypot(vPrevX.toDouble(), vPrevY.toDouble()).toFloat().coerceAtLeast(1e-3f)
        val uPrevX = vPrevX / lenPrev
        val uPrevY = vPrevY / lenPrev

        val vNextX = next.x - curr.x
        val vNextY = next.y - curr.y
        val lenNext = hypot(vNextX.toDouble(), vNextY.toDouble()).toFloat().coerceAtLeast(1e-3f)
        val uNextX = vNextX / lenNext
        val uNextY = vNextY / lenNext

        val d = filletRadius.coerceAtMost(minOf(lenPrev, lenNext) * 0.42f)
        val startX = curr.x + uPrevX * d
        val startY = curr.y + uPrevY * d
        val endX = curr.x + uNextX * d
        val endY = curr.y + uNextY * d

        if (i == 0) {
            path.moveTo(startX, startY)
        } else {
            path.lineTo(startX, startY)
        }
        path.quadraticTo(curr.x, curr.y, endX, endY)
    }
    path.close()
}
