package com.naivety.zhicolor.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.naivety.zhicolor.home.HomeAudioState
import com.naivety.zhicolor.ui.theme.ADAPTIVE_THEME_TRANSITION_MS
import com.naivety.zhicolor.xposed.FluidCloudAudioPolicy
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive

/**
 * Real-time 6-bar audio voiceprint for the Home music card header, sharing exact geometry and
 * adaptive peak-headroom dynamics with the ColorOS Fluid Cloud audio animation and smoothly
 * crossfading its color in lockstep with the Home card lyrics.
 */
@Composable
internal fun CardFluidCloudVoiceprint(
    audio: HomeAudioState?,
    playing: Boolean,
    visible: Boolean,
    lyricPrimaryArgb: Int,
    modifier: Modifier = Modifier,
) {
    val animator = remember { FluidCloudAudioPolicy.FluidCloudBarAnimator() }
    val wakeChannel = remember { Channel<Unit>(Channel.CONFLATED) }
    var drawTick by remember { mutableIntStateOf(0) }

    val targetAlpha = when {
        !visible -> 0f
        playing -> 0.90f
        else -> 0.44f
    }
    val animatedColor by animateColorAsState(
        targetValue = Color(lyricPrimaryArgb),
        animationSpec = tween(durationMillis = ADAPTIVE_THEME_TRANSITION_MS, easing = FastOutSlowInEasing),
        label = "cardVoiceprintColor",
    )
    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "cardVoiceprintAlpha",
    )

    val activeAudio = if (visible && playing && audio?.active == true) audio else null
    LaunchedEffect(activeAudio) {
        if (activeAudio == null) {
            animator.clearTarget()
            wakeChannel.trySend(Unit)
            return@LaunchedEffect
        }
        activeAudio.bandsFlow.collect { bands ->
            animator.setTarget(bands, activeAudio.loudnessFlow.value)
            wakeChannel.trySend(Unit)
        }
    }

    LaunchedEffect(animator, wakeChannel) {
        for (@Suppress("UNUSED_VARIABLE") signal in wakeChannel) {
            var lastNanos = 0L
            while (isActive) {
                val keepGoing = withFrameNanos { frameNanos ->
                    val dtSec = if (lastNanos == 0L) {
                        1f / 60f
                    } else {
                        ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    }
                    lastNanos = frameNanos
                    val moving = animator.step(dtSec)
                    drawTick++
                    moving
                }
                if (!keepGoing) break
            }
        }
    }

    val fadedOut = !visible && animatedAlpha <= 0.01f
    LaunchedEffect(fadedOut) {
        if (fadedOut) {
            animator.resetImmediate()
            drawTick++
        }
    }

    Canvas(modifier = modifier) {
        // Read drawTick only in draw phase so 60–120Hz bar motion causes zero Compose recomposition.
        @Suppress("UNUSED_EXPRESSION")
        drawTick
        val alpha = animatedAlpha
        if (alpha <= 0.01f) return@Canvas
        val availW = size.width
        val availH = size.height
        if (availW <= 0f || availH <= 0f) return@Canvas

        val box = minOf(availW, availH)
        val originX = (availW - box) * 0.5f
        val originY = (availH - box) * 0.5f
        val barW = FluidCloudAudioPolicy.BAR_WIDTH * box
        val halfW = barW * 0.5f
        val corner = CornerRadius(halfW, halfW)
        val cy = originY + FluidCloudAudioPolicy.BAR_CENTER_Y * box
        val barColor = animatedColor.copy(alpha = alpha)

        for (i in 0 until FluidCloudAudioPolicy.BAR_COUNT) {
            val cx = originX + FluidCloudAudioPolicy.BAR_CENTER_X[i] * box
            val barH = FluidCloudAudioPolicy.barHeightFraction(animator.levels[i]) * box
            drawRoundRect(
                color = barColor,
                topLeft = Offset(cx - halfW, cy - barH * 0.5f),
                size = Size(barW, barH),
                cornerRadius = corner,
            )
        }
    }
}
