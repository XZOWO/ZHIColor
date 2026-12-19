package com.naivety.zhicolor.ui.components

import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.LinearGradient
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.naivety.zhicolor.home.HomeCardPolicy
import com.naivety.zhicolor.ui.components.contour.AppContourOverlayRenderer
import com.naivety.zhicolor.ui.components.contour.LocalAppContourHighlight
import com.naivety.zhicolor.ui.components.navigation.blockHorizontalPagerSwipe
import com.naivety.zhicolor.ui.theme.LocalAdaptivePalette
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import com.naivety.zhicolor.xposed.ContourHighlightMath
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Records only the page background, so cards never recursively sample themselves. */
val LocalCardBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Tracks active child controls inside [Interactive3DGlassCard] so button presses don't tilt the card. */
@Stable
internal class CardTiltSuppression {
    var activeChildren = 0
}

internal val LocalCardTiltSuppression = staticCompositionLocalOf<CardTiltSuppression?> { null }

/**
 * Applies ordinary Gaussian backdrop blur and translucent surface tinting without liquid-glass refraction,
 * keeping inline playback and seek controls calm and legible.
 */
@Composable
internal fun Modifier.controlFrostBackdrop(
    shape: Shape = CircleShape,
    blurRadius: Dp = 16.dp,
    surfaceTint: Color,
    highlightAlpha: Float = 0.18f,
): Modifier {
    val backdrop = LocalCardBackdrop.current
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

private class SpringChannel(initialValue: Float) {
    var value by mutableFloatStateOf(initialValue)
    var velocity = 0f
    var target = initialValue

    fun stepUnderdamped(stiffness: Float, dampingRatio: Float, dtSec: Float): Boolean {
        val disp = (value - target).toDouble()
        if (abs(disp) <= 0.0005 && abs(velocity) <= 0.002) {
            value = target
            velocity = 0f
            return false
        }
        val k = stiffness.toDouble()
        val omegaN = sqrt(k)
        val alpha = dampingRatio.toDouble() * omegaN
        val omegaD = omegaN * sqrt(1.0 - dampingRatio.toDouble() * dampingRatio.toDouble())
        val v0 = velocity.toDouble()
        val b = (v0 + alpha * disp) / omegaD
        val decay = exp(-alpha * dtSec)
        val angle = omegaD * dtSec
        val cs = cos(angle)
        val sn = sin(angle)
        val nextDisp = decay * (disp * cs + b * sn)
        val nextVel = decay * (v0 * cs - ((alpha * v0 + k * disp) / omegaD) * sn)
        value = (target + nextDisp).toFloat()
        velocity = nextVel.toFloat()
        if (abs(nextDisp) <= 0.0005 && abs(nextVel) <= 0.002) {
            value = target
            velocity = 0f
            return false
        }
        return true
    }
}

private class CardTiltMotionState {
    val tiltX = SpringChannel(0f)
    val tiltY = SpringChannel(0f)
    val shiftX = SpringChannel(0f)
    val shiftY = SpringChannel(0f)
    val pressScale = SpringChannel(1f)
    val pressGlow = SpringChannel(0f)

    var pressed = false
    var pressOrigin = Offset.Zero
    var pressNormX = 0f
    var pressNormY = 0f
    private var lastPointerPos = Offset.Unspecified
    val wakeChannel = Channel<Unit>(Channel.CONFLATED)

    fun updatePress(
        localOffset: Offset,
        cardW: Float,
        cardH: Float,
        density: Float,
        maxTiltDeg: Float,
    ) {
        if (pressed && lastPointerPos.isSpecified) {
            val dx = localOffset.x - lastPointerPos.x
            val dy = localOffset.y - lastPointerPos.y
            if (dx * dx + dy * dy < 0.25f) {
                return
            }
        }
        lastPointerPos = localOffset
        val impulse = HomeCardPolicy.computeCardTiltImpulse(
            localX = localOffset.x,
            localY = localOffset.y,
            widthPx = cardW,
            heightPx = cardH,
            density = density,
            maxTiltDeg = maxTiltDeg,
        )
        pressed = true
        pressOrigin = localOffset
        pressNormX = impulse.normX
        pressNormY = impulse.normY
        tiltX.target = impulse.rotationXDeg
        tiltY.target = impulse.rotationYDeg
        shiftX.target = impulse.translationXPx
        shiftY.target = impulse.translationYPx
        pressScale.target = impulse.pressScale
        pressGlow.target = 1f
        wakeChannel.trySend(Unit)
    }

    fun release() {
        if (!pressed) return
        pressed = false
        lastPointerPos = Offset.Unspecified
        tiltX.target = 0f
        tiltY.target = 0f
        shiftX.target = 0f
        shiftY.target = 0f
        pressScale.target = 1f
        pressGlow.target = 0f
        wakeChannel.trySend(Unit)
    }

    fun step(dtSec: Float): Boolean {
        val stiffness = if (pressed) 560f else 340f
        val dampingRatio = if (pressed) 0.62f else 0.52f
        var moving = false
        moving = tiltX.stepUnderdamped(stiffness, dampingRatio, dtSec) || moving
        moving = tiltY.stepUnderdamped(stiffness, dampingRatio, dtSec) || moving
        moving = shiftX.stepUnderdamped(stiffness, dampingRatio, dtSec) || moving
        moving = shiftY.stepUnderdamped(stiffness, dampingRatio, dtSec) || moving
        moving = pressScale.stepUnderdamped(stiffness, dampingRatio, dtSec) || moving
        if (pressed) {
            moving = pressGlow.stepUnderdamped(560f, 0.62f, dtSec) || moving
        } else {
            val nextGlow = pressGlow.value * exp(-dtSec / 0.11f)
            if (nextGlow > 0.002f) {
                pressGlow.value = nextGlow
                pressGlow.velocity = 0f
                moving = true
            } else {
                pressGlow.value = 0f
                pressGlow.velocity = 0f
            }
        }
        return moving
    }

    fun snapIdle() {
        tiltX.value = 0f
        tiltX.velocity = 0f
        tiltY.value = 0f
        tiltY.velocity = 0f
        shiftX.value = 0f
        shiftX.velocity = 0f
        shiftY.value = 0f
        shiftY.velocity = 0f
        pressScale.value = 1f
        pressScale.velocity = 0f
        pressGlow.value = 0f
        pressGlow.velocity = 0f
    }
}

private class PressGlowPaintCache {
    val radialPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    val matrix = Matrix()
    private val addXfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private var cachedGlowArgb = 0
    private var cachedDark: Boolean? = null
    private var radialShader: RadialGradient? = null
    private var edgeShader: LinearGradient? = null

    fun ensureShaders(glowArgb: Int, dark: Boolean) {
        if (radialShader != null && cachedGlowArgb == glowArgb && cachedDark == dark) {
            return
        }
        cachedGlowArgb = glowArgb
        cachedDark = dark
        if (dark) {
            radialShader = RadialGradient(
                0f,
                0f,
                1f,
                intArrayOf(
                    Color(glowArgb).copy(alpha = 0.16f).toArgb(),
                    Color.White.copy(alpha = 0.12f).toArgb(),
                    Color.White.copy(alpha = 0.03f).toArgb(),
                    0x00000000,
                ),
                floatArrayOf(0.0f, 0.28f, 0.64f, 1.0f),
                Shader.TileMode.CLAMP,
            )
            radialPaint.xfermode = addXfermode
            edgeShader = LinearGradient(
                0f,
                0f,
                1f,
                0f,
                intArrayOf(Color.White.copy(alpha = 0.08f).toArgb(), 0x00000000, 0x00000000),
                floatArrayOf(0.0f, 0.45f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        } else {
            radialShader = RadialGradient(
                0f,
                0f,
                1f,
                intArrayOf(
                    Color.White.copy(alpha = 0.24f).toArgb(),
                    Color.White.copy(alpha = 0.09f).toArgb(),
                    Color.White.copy(alpha = 0.015f).toArgb(),
                    0x00000000,
                ),
                floatArrayOf(0.0f, 0.35f, 0.72f, 1.0f),
                Shader.TileMode.CLAMP,
            )
            radialPaint.xfermode = null
            edgeShader = LinearGradient(
                0f,
                0f,
                1f,
                0f,
                intArrayOf(Color.White.copy(alpha = 0.12f).toArgb(), 0x00000000, 0x00000000),
                floatArrayOf(0.0f, 0.45f, 1.0f),
                Shader.TileMode.CLAMP,
            )
        }
        radialPaint.shader = radialShader
        edgePaint.shader = edgeShader
    }

    fun prepareRadial(cx: Float, cy: Float, radius: Float, alphaByte: Int): Paint {
        matrix.reset()
        matrix.setScale(radius, radius)
        matrix.postTranslate(cx, cy)
        radialShader?.setLocalMatrix(matrix)
        radialPaint.alpha = alphaByte
        return radialPaint
    }

    fun prepareEdge(sx: Float, sy: Float, ex: Float, ey: Float, alphaByte: Int): Paint? {
        val dx = ex - sx
        val dy = ey - sy
        val dist = hypot(dx, dy)
        if (dist <= 1f) return null
        val deg = (atan2(dy, dx) * (180.0 / PI)).toFloat()
        matrix.reset()
        matrix.setScale(dist, dist)
        matrix.postRotate(deg)
        matrix.postTranslate(sx, sy)
        edgeShader?.setLocalMatrix(matrix)
        edgePaint.alpha = alphaByte
        return edgePaint
    }
}

/**
 * Tactile 3D-tilting liquid-glass card with optical press glow and optional home-only pager lock.
 */
@Composable
internal fun Interactive3DGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 26.dp,
    maxTiltDeg: Float = 10.5f,
    blockHorizontalPagerSwipe: Boolean = false,
    allowVerticalParentScroll: Boolean = true,
    backdrop: Backdrop? = LocalCardBackdrop.current,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = LocalEffectiveDark.current
    val darkFraction = LocalDarkFraction.current
    val palette = LocalAdaptivePalette.current
    val density = LocalDensity.current
    val shape = RoundedCornerShape(cornerRadius)
    val motionState = remember { CardTiltMotionState() }
    val childSuppression = remember { CardTiltSuppression() }
    val glowCache = remember { PressGlowPaintCache() }
    val latestMaxTiltDeg by rememberUpdatedState(maxTiltDeg)

    LaunchedEffect(motionState) {
        for (@Suppress("UNUSED_VARIABLE") signal in motionState.wakeChannel) {
            var lastNanos = 0L
            while (isActive) {
                val keepGoing = withFrameNanos { frameNanos ->
                    val dtSec = if (lastNanos == 0L) {
                        1f / 60f
                    } else {
                        ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.032f)
                    }
                    lastNanos = frameNanos
                    motionState.step(dtSec)
                }
                if (!keepGoing) {
                    if (!motionState.pressed) motionState.snapIdle()
                    break
                }
            }
        }
    }

    val tintAlpha = 0.36f + (0.28f - 0.36f) * darkFraction
    val highlightAlpha = 0.58f + (0.36f - 0.58f) * darkFraction
    val shadowAlpha = 0.16f + (0.34f - 0.16f) * darkFraction
    val innerShadowAlpha = 0.12f + (0.16f - 0.12f) * darkFraction
    val sheenAlpha = 0.06f + (0.025f - 0.06f) * darkFraction
    val tint = CouiTheme.colorScheme.surface.copy(alpha = tintAlpha)
    val contourState = LocalAppContourHighlight.current
    val contourRenderer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember { AppContourOverlayRenderer() }
    } else {
        null
    }
    val contourActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        contourState?.active == true &&
        contourRenderer != null
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = motionState.pressScale.value
                scaleY = motionState.pressScale.value
                rotationX = motionState.tiltX.value
                rotationY = motionState.tiltY.value
                translationX = motionState.shiftX.value
                translationY = motionState.shiftY.value
                cameraDistance = 16f * density.density
            }
            .clip(shape)
            .then(
                if (backdrop != null) {
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { shape },
                        effects = {
                            vibrancy()
                            blur(24.dp.toPx())
                            lens(26.dp.toPx(), 28.dp.toPx())
                        },
                        highlight = {
                            Highlight.Default.copy(alpha = if (contourActive) 0f else highlightAlpha)
                        },
                        shadow = {
                            Shadow.Default.copy(
                                color = Color.Black.copy(alpha = shadowAlpha),
                                alpha = 0.78f,
                            )
                        },
                        innerShadow = { InnerShadow(radius = 8.dp, alpha = innerShadowAlpha) },
                        onDrawSurface = {
                            drawRect(tint)
                            drawRect(Color.White.copy(alpha = sheenAlpha))
                        },
                    )
                } else {
                    Modifier.background(tint, shape)
                },
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            )
            .then(
                if (blockHorizontalPagerSwipe) {
                    Modifier.blockHorizontalPagerSwipe(allowVerticalParentScroll = allowVerticalParentScroll)
                } else {
                    Modifier
                },
            )
            // Observe Main pass AFTER .clickable and .blockHorizontalPagerSwipe so child seekbars/buttons suppress tilt.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var active = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val downChange = event.changes.firstOrNull { it.pressed }
                        if (downChange != null && !downChange.isConsumed && childSuppression.activeChildren == 0) {
                            active = true
                            motionState.updatePress(
                                localOffset = downChange.position,
                                cardW = size.width.toFloat(),
                                cardH = size.height.toFloat(),
                                density = density.density,
                                maxTiltDeg = latestMaxTiltDeg,
                            )
                        } else if (active) {
                            active = false
                            motionState.release()
                        }
                    }
                }
            },
    ) {
        CompositionLocalProvider(LocalCardTiltSuppression provides childSuppression) {
            content()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            contourState?.active == true &&
            contourRenderer != null
        ) {
            Canvas(Modifier.matchParentSize()) {
                val coupled = ContourHighlightMath.applyCardTiltToLight(
                    base = contourState.params,
                    rotationXDeg = motionState.tiltX.value,
                    rotationYDeg = motionState.tiltY.value,
                )
                contourRenderer.drawRoundedRectGlow(
                    scope = this,
                    cornerRadiusPx = cornerRadius.toPx(),
                    params = coupled,
                    style = contourState.style,
                    lineAlpha = if (dark) 0.58f else 0.88f,
                    innerGlowAlpha = if (dark) 0.28f else 0.42f,
                    lineWidthDp = if (dark) 1.35f else 1.55f,
                )
            }
        }

        val glowArgb = palette.glowColor.toArgb()
        Canvas(Modifier.matchParentSize()) {
            val glowAlpha = motionState.pressGlow.value
            if (glowAlpha <= 0.01f) return@Canvas
            val alphaByte = (glowAlpha * 255f).roundToInt().coerceIn(0, 255)
            glowCache.ensureShaders(glowArgb, dark)
            val r = (size.maxDimension * 0.72f).coerceAtLeast(1f)
            val origin = motionState.pressOrigin
            val nx = motionState.pressNormX
            val ny = motionState.pressNormY
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.drawCircle(
                    origin.x,
                    origin.y,
                    r,
                    glowCache.prepareRadial(origin.x, origin.y, r, alphaByte),
                )
                if (!contourActive) {
                    glowCache.prepareEdge(
                        sx = size.width * (0.5f + nx * 0.5f),
                        sy = size.height * (0.5f + ny * 0.5f),
                        ex = size.width * (0.5f - nx * 0.4f),
                        ey = size.height * (0.5f - ny * 0.4f),
                        alphaByte = alphaByte,
                    )?.let { edgePaint ->
                        native.drawRect(0f, 0f, size.width, size.height, edgePaint)
                    }
                }
            }
        }
    }
}
