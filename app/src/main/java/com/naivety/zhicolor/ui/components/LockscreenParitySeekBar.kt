package com.naivety.zhicolor.ui.components

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naivety.zhicolor.home.HomePlayback
import com.naivety.zhicolor.home.HomeRepository
import com.naivety.zhicolor.home.LockscreenSeekBarPolicy
import com.naivety.zhicolor.home.LockscreenSeekBarPolicy.ConicLightMode
import com.naivety.zhicolor.ui.theme.LocalAdaptivePalette
import com.naivety.zhicolor.ui.theme.LocalDarkFraction
import com.naivety.zhicolor.ui.theme.LocalEffectiveDark
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

private const val CONIC_LIGHT_AGSL = """
uniform float2 u_resolution;
uniform float3 u_startColor;
uniform float3 u_endColor;
uniform float4 u_progressHeightParams;
uniform float4 u_basicParams;
uniform float4 u_alphaParams;
uniform float4 u_coneParams;
uniform float4 u_miscParams;

const float TO_POINT = 0.0039215686;

float3 blendPlusLighter(float3 base, float3 blend) {
    return min(float3(1.0), base + blend);
}

float4 getBloom(float2 q, float coneK, float alpha1) {
    float u_height = u_progressHeightParams.z;
    float u_heightFalloff = u_progressHeightParams.w;
    float u_alpha = u_basicParams.y;
    float w0 = u_alphaParams.z;
    float u_spotRadius = u_alphaParams.w;
    float radialFalloff = u_coneParams.w;
    float axialFalloff = u_coneParams.z;

    float xp = max(-q.x, 0.0);
    float feather = u_spotRadius;
    float w0_px = w0 * feather;

    float wCone = coneK * xp + w0_px;
    float w = mix(w0_px, wCone, step(0.0, xp));

    float abs_y = abs(q.y);
    float d = abs_y - w;
    float edgeMask = 1.0 - smoothstep(0.0, feather * 2.0, d);

    float rNorm = abs_y / (w + 1e-4);
    float radial = exp(-radialFalloff * rNorm * rNorm);

    float xpNorm = xp / feather;
    float axial = exp(-axialFalloff * xpNorm);

    float maxHeight = feather * u_height;
    float heightFactor = clamp(xp / (maxHeight + 1e-4), 0.0, 1.0);
    float heightAttenuation = 1.0 - pow(max(heightFactor, 1e-5), max(u_heightFalloff, 1e-4));
    float cond = step(maxHeight, xp);
    float overDistance = (xp - maxHeight) / feather * cond;
    heightAttenuation *= exp(-overDistance * 3.0);

    float intensity = edgeMask * radial * heightAttenuation * axial;
    intensity *= smoothstep(0.0, 0.03 * feather, xp);

    float3 glowColor = mix(u_startColor, u_endColor, heightFactor) * TO_POINT;
    return half4(glowColor * intensity, intensity * alpha1 * u_alpha);
}

float max3(float3 v) {
    return max(max(v.r, v.g), v.b);
}

float4 premulForAdditiveBlend(float4 c) {
    c.rgb = clamp(c.rgb, 0.0, 1.0);
    c.a = clamp(max(c.a, max3(c.rgb)), 0.0, 1.0);
    return c;
}

half4 main(float2 fragCoord) {
    float u_process = u_progressHeightParams.x;
    float u_rectWidth = u_progressHeightParams.y;
    float u_alpha1 = u_alphaParams.x;
    float u_alpha2 = u_alphaParams.y;
    float coneK = u_coneParams.x;
    float second_coneK = u_coneParams.y;
    float is_RTL = u_miscParams.y;

    float2 pixelPos = fragCoord - u_resolution * 0.5;
    float spotX = (u_process - 0.5) * u_rectWidth;
    float2 q = pixelPos - float2(spotX, 0.0);
    q.x *= 1.0 - 2.0 * is_RTL;

    float4 bloom_color = getBloom(q, coneK, u_alpha1);
    float4 bloom_color2 = getBloom(q, second_coneK, u_alpha2);

    float4 blend_color = float4(0.0);
    blend_color.rgb = blendPlusLighter(bloom_color.rgb, bloom_color2.rgb);
    blend_color.a = bloom_color.a * (1.0 - bloom_color2.a) + bloom_color2.a;

    float percent = abs(bloom_color2.a - bloom_color.a) / max(blend_color.a, 1e-5);
    float mix_bg = step(bloom_color2.a, bloom_color.a) * percent;
    float mix_fg = step(bloom_color.a, bloom_color2.a) * percent;
    blend_color.rgb = mix(blend_color.rgb, bloom_color.rgb, mix_bg);
    blend_color.rgb = mix(blend_color.rgb, bloom_color2.rgb, mix_fg);

    float4 final_color = mix(blend_color, float4(0.0), step(0.0, q.x));
    return premulForAdditiveBlend(final_color);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class ConicLightShaderHandle private constructor(
    private val shader: RuntimeShader,
    private val paint: Paint,
) {
    fun updateAndDraw(
        nativeCanvas: android.graphics.Canvas,
        trackWidthPx: Float,
        trackCenterYPx: Float,
        sidePaddingPx: Float,
        overlayHeightPx: Float,
        spotRadiusPx: Float,
        density: Float,
        visualProgress: Float,
        attenuatedHeight: Float,
        attenuatedHeightFalloff: Float,
        alpha1: Float,
        alpha2: Float,
        w0: Float,
        coneK: Float,
        secondConeK: Float,
        colorArgb: Int,
        isRtl: Boolean,
    ) {
        val totalW = trackWidthPx + sidePaddingPx * 2f
        val r = ((colorArgb shr 16) and 0xFF).toFloat()
        val g = ((colorArgb shr 8) and 0xFF).toFloat()
        val b = (colorArgb and 0xFF).toFloat()

        shader.setFloatUniform("u_resolution", totalW, overlayHeightPx)
        shader.setFloatUniform("u_startColor", r, g, b)
        shader.setFloatUniform("u_endColor", r, g, b)
        shader.setFloatUniform(
            "u_progressHeightParams",
            visualProgress,
            max(1f, trackWidthPx),
            attenuatedHeight.coerceIn(0f, 2f),
            attenuatedHeightFalloff.coerceIn(0f, 5f),
        )
        shader.setFloatUniform(
            "u_basicParams",
            density,
            LockscreenSeekBarPolicy.CONIC_ALPHA,
            2.0f,
            LockscreenSeekBarPolicy.CONIC_THRESHOLD,
        )
        shader.setFloatUniform(
            "u_alphaParams",
            alpha1.coerceIn(0f, 1f),
            alpha2.coerceIn(0f, 1f),
            w0.coerceIn(0f, 0.1f),
            spotRadiusPx.coerceIn(10f, 2000f),
        )
        shader.setFloatUniform(
            "u_coneParams",
            coneK.coerceIn(0f, 1f),
            secondConeK.coerceIn(0f, 1f),
            LockscreenSeekBarPolicy.CONIC_AXIAL_FALLOFF,
            LockscreenSeekBarPolicy.CONIC_RADIAL_FALLOFF,
        )
        shader.setFloatUniform(
            "u_miscParams",
            1.0f,
            if (isRtl) 1.0f else 0.0f,
            0.0f,
            0.0f,
        )

        nativeCanvas.save()
        nativeCanvas.translate(-sidePaddingPx, trackCenterYPx - overlayHeightPx * 0.5f)
        nativeCanvas.drawRect(0f, 0f, totalW, overlayHeightPx, paint)
        nativeCanvas.restore()
    }

    companion object {
        fun tryCreate(): ConicLightShaderHandle? = runCatching {
            val runtimeShader = RuntimeShader(CONIC_LIGHT_AGSL)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = runtimeShader
                blendMode = android.graphics.BlendMode.SCREEN
            }
            ConicLightShaderHandle(runtimeShader, paint)
        }.getOrNull()
    }
}

@Stable
private class ConicLightAnimState(initialMode: ConicLightMode) {
    private val initial = LockscreenSeekBarPolicy.targetsForMode(initialMode)

    var height by mutableFloatStateOf(initial.height)
    var heightFalloff by mutableFloatStateOf(initial.heightFalloff)
    var coneK by mutableFloatStateOf(initial.coneK)
    var secondConeK by mutableFloatStateOf(initial.secondConeK)
    var w0 by mutableFloatStateOf(initial.w0)
    var alpha1 by mutableFloatStateOf(initial.alpha1)
    var alpha2 by mutableFloatStateOf(initial.alpha2)
}

/**
 * Lockscreen-parity playback seekbar replicating ColorOS 17 `media_card_section`:
 * inline time labels, thumb-free frosted capsule pill (4dp -> 6dp critically damped spring
 * with quick-tap pulse), luminous leading edge gradient tip, over-drag horizontal rubber-band,
 * tap-to-seek progress spring, and unclipped AGSL conic light bloom.
 */
@Composable
internal fun LockscreenParitySeekBar(
    playback: HomePlayback,
    durationMs: Long,
    enabled: Boolean,
    cardBackdropLuminance: Float?,
    timeFontFamily: FontFamily,
    onScrubStateChanged: (Boolean, Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalEffectiveDark.current
    val darkFraction = LocalDarkFraction.current
    val palette = LocalAdaptivePalette.current
    val density = LocalDensity.current
    val densityPx = density.density
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val tiltSuppression = LocalCardTiltSuppression.current

    val targetActiveArgb = remember(palette.glowColor, dark, cardBackdropLuminance) {
        LockscreenSeekBarPolicy.resolveActiveTrackArgb(
            paletteGlowArgb = palette.glowColor.toArgb(),
            isDark = dark,
            cardBackdropLuminance = cardBackdropLuminance,
        )
    }
    val activeTrackColor by animateColorAsState(
        targetValue = Color(targetActiveArgb),
        animationSpec = tween(
            durationMillis = LockscreenSeekBarPolicy.COLOR_TRANSITION_MS,
            easing = FastOutSlowInEasing,
        ),
        label = "seekActiveTrackColor",
    )
    val conicLightColor by animateColorAsState(
        targetValue = Color(palette.glowColor.toArgb() or 0xFF000000.toInt()),
        animationSpec = tween(
            durationMillis = LockscreenSeekBarPolicy.COLOR_TRANSITION_MS,
            easing = FastOutSlowInEasing,
        ),
        label = "seekConicLightColor",
    )
    val trackBgColor = lerp(
        Color(LockscreenSeekBarPolicy.TRACK_LIGHT_CARD_BG_ARGB),
        Color(LockscreenSeekBarPolicy.TRACK_DARK_CARD_BG_ARGB),
        darkFraction,
    )
    val trackHighlightAlpha = 0.18f + (0.14f - 0.18f) * darkFraction
    val timeInkColor = lerp(
        Color(LockscreenSeekBarPolicy.TIME_LIGHT_CARD_INK_ARGB),
        Color(LockscreenSeekBarPolicy.TIME_DARK_CARD_INK_ARGB),
        darkFraction,
    )

    var pressed by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val tapSeekAnim = remember { Animatable(0f) }
    var tapSeekActive by remember { mutableStateOf(false) }
    var tapSeekDisplayFraction by remember { mutableFloatStateOf(0f) }
    var tapSeekGeneration by remember { mutableIntStateOf(0) }
    var tapSeekJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(playback.title, playback.artist, playback.playerPackage) {
        tapSeekGeneration++
        tapSeekJob?.cancel()
        tapSeekJob = null
        tapSeekActive = false
        tapSeekAnim.stop()
    }

    val overDragAnim = remember { Animatable(0f) }
    var overDragJob by remember { mutableStateOf<Job?>(null) }
    var overDragResetJob by remember { mutableStateOf<Job?>(null) }

    val enlargeAnim = remember { Animatable(0f) }
    val enlargeSpring = remember {
        spring<Float>(
            dampingRatio = 1.0f,
            stiffness = LockscreenSeekBarPolicy.springStiffnessForResponse(
                LockscreenSeekBarPolicy.ENLARGE_SPRING_RESPONSE_SEC,
            ),
        )
    }
    val activeTouch = enabled && (pressed || dragging)
    LaunchedEffect(activeTouch) {
        if (activeTouch) {
            enlargeAnim.animateTo(1f, enlargeSpring)
        } else {
            if (enlargeAnim.value > 0.01f && enlargeAnim.value < 0.92f) {
                enlargeAnim.animateTo(1f, enlargeSpring)
            }
            enlargeAnim.animateTo(0f, enlargeSpring)
        }
    }
    val currentHeightDp = (
        LockscreenSeekBarPolicy.REST_TRACK_HEIGHT_DP +
            (LockscreenSeekBarPolicy.ENLARGED_TRACK_HEIGHT_DP -
                LockscreenSeekBarPolicy.REST_TRACK_HEIGHT_DP) *
            enlargeAnim.value
        ).dp

    val tipVisible = enabled && (playback.playing || pressed || dragging)
    val tipAlpha by animateFloatAsState(
        targetValue = if (tipVisible) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 1.0f,
            stiffness = LockscreenSeekBarPolicy.springStiffnessForResponse(
                LockscreenSeekBarPolicy.TIP_ALPHA_SPRING_RESPONSE_SEC,
            ),
        ),
        label = "seekLeadingTipAlpha",
    )
    val lastNonZeroTipWidthPx = remember { floatArrayOf(0f) }

    val conicMode = LockscreenSeekBarPolicy.resolveConicLightMode(
        enabled = enabled,
        playing = playback.playing,
        pressedOrDragging = pressed || dragging,
    )
    val conicState = remember { ConicLightAnimState(conicMode) }
    var conicInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(conicMode) {
        val target = LockscreenSeekBarPolicy.targetsForMode(conicMode)
        if (!conicInitialized) {
            conicInitialized = true
            conicState.height = target.height
            conicState.heightFalloff = target.heightFalloff
            conicState.coneK = target.coneK
            conicState.secondConeK = target.secondConeK
            conicState.w0 = target.w0
            conicState.alpha1 = target.alpha1
            conicState.alpha2 = target.alpha2
            return@LaunchedEffect
        }

        val startHeight = conicState.height
        val startHeightFalloff = conicState.heightFalloff
        val startConeK = conicState.coneK
        val startSecondConeK = conicState.secondConeK
        val startW0 = conicState.w0
        val startAlpha1 = conicState.alpha1
        val startAlpha2 = conicState.alpha2

        launch {
            val geoAnim = Animatable(0f)
            geoAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 1.0f,
                    stiffness = LockscreenSeekBarPolicy.springStiffnessForResponse(
                        target.geometryResponseSec,
                    ),
                ),
            ) {
                val t = value
                conicState.height = startHeight + (target.height - startHeight) * t
                conicState.heightFalloff =
                    startHeightFalloff + (target.heightFalloff - startHeightFalloff) * t
                conicState.coneK = startConeK + (target.coneK - startConeK) * t
                conicState.secondConeK =
                    startSecondConeK + (target.secondConeK - startSecondConeK) * t
                conicState.w0 = startW0 + (target.w0 - startW0) * t
            }
        }
        launch {
            val alphaAnim = Animatable(0f)
            alphaAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 1.0f,
                    stiffness = LockscreenSeekBarPolicy.springStiffnessForResponse(
                        target.alphaResponseSec,
                    ),
                ),
            ) {
                val t = value
                conicState.alpha1 = startAlpha1 + (target.alpha1 - startAlpha1) * t
                conicState.alpha2 = startAlpha2 + (target.alpha2 - startAlpha2) * t
            }
        }
    }

    var livePosMs by remember { mutableLongStateOf(HomeRepository.currentEffectivePositionMs()) }
    LaunchedEffect(playback, durationMs) {
        val now = SystemClock.elapsedRealtime()
        livePosMs = HomeRepository.currentEffectivePositionMs(now)
        val keepPollingAtStart = playback.playing ||
            HomeRepository.isSeekScrubOrCommitActive(now) ||
            HomeRepository.isSeekPostGuardActive(now)
        if (!keepPollingAtStart) return@LaunchedEffect
        while (isActive) {
            val keepPolling = withFrameNanos {
                val tickNow = SystemClock.elapsedRealtime()
                livePosMs = HomeRepository.currentEffectivePositionMs(tickNow)
                playback.playing ||
                    HomeRepository.isSeekScrubOrCommitActive(tickNow) ||
                    HomeRepository.isSeekPostGuardActive(tickNow)
            }
            if (!keepPolling) break
        }
    }

    val latestEnabled by rememberUpdatedState(enabled)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestOnScrubStateChanged by rememberUpdatedState(onScrubStateChanged)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestIsRtl by rememberUpdatedState(isRtl)

    fun currentFraction(): Float = LockscreenSeekBarPolicy.resolveDisplayFraction(
        enabled = latestEnabled,
        dragging = dragging,
        dragFraction = dragFraction,
        tapSeekActive = tapSeekActive,
        tapSeekFraction = tapSeekDisplayFraction,
        livePositionMs = livePosMs,
        durationMs = latestDurationMs,
    )

    val displaySec by remember(durationMs, enabled) {
        derivedStateOf {
            if (!enabled) {
                0L
            } else {
                val displayPos = if (dragging) (dragFraction * durationMs).toLong() else livePosMs
                displayPos.coerceAtLeast(0L) / 1000L
            }
        }
    }
    val totalSec = durationMs.coerceAtLeast(0L) / 1000L
    val displayTimeText = remember(displaySec) {
        LockscreenSeekBarPolicy.formatMediaTimeSeconds(displaySec)
    }
    val totalTimeText = remember(totalSec) {
        LockscreenSeekBarPolicy.formatMediaTimeSeconds(totalSec)
    }

    val shaderHandle = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ConicLightShaderHandle.tryCreate()
        } else {
            null
        }
    }

    val tapSeekSpring = remember {
        spring<Float>(
            dampingRatio = 1.0f,
            stiffness = LockscreenSeekBarPolicy.springStiffnessForResponse(
                LockscreenSeekBarPolicy.TAP_SEEK_SPRING_RESPONSE_SEC,
            ),
        )
    }
    val overDragReturnSpring = remember {
        spring<Float>(dampingRatio = 0.85f, stiffness = 320f)
    }

    val timeStyle = TextStyle(
        fontFamily = timeFontFamily,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        color = timeInkColor,
        fontFeatureSettings = "tnum",
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.widthIn(min = 34.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicText(
                text = displayTimeText,
                style = timeStyle,
                maxLines = 1,
                softWrap = false,
            )
        }

        Spacer(Modifier.width(6.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .height(30.dp)
                .pointerInput(Unit) {
                    val sideHitPadPx = 2.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Main,
                        )
                        val dur = latestDurationMs
                        if (!latestEnabled || dur <= 0L) return@awaitEachGesture

                        // Claim DOWN immediately so HorizontalPager never steals horizontal seek drags.
                        down.consume()
                        val hadActiveTapSeek = tapSeekActive
                        val heldTapFraction = tapSeekDisplayFraction
                        tapSeekGeneration++
                        tapSeekJob?.cancel()
                        tapSeekJob = null
                        if (hadActiveTapSeek) {
                            tapSeekDisplayFraction = heldTapFraction
                            tapSeekActive = true
                        } else {
                            tapSeekActive = false
                        }
                        var tapStartedOnUp = false
                        overDragJob?.cancel()
                        overDragJob = null
                        overDragResetJob?.cancel()
                        overDragResetJob = null

                        tiltSuppression?.let { it.activeChildren++ }
                        pressed = true

                        val trackSpan = (size.width.toFloat() - sideHitPadPx * 2f).coerceAtLeast(1f)
                        fun mapRawFraction(xPx: Float): Float {
                            val raw = (xPx - sideHitPadPx) / trackSpan
                            return if (latestIsRtl) 1f - raw else raw
                        }

                        fun updateOverDrag(xPx: Float) {
                            val rawOver = when {
                                xPx < sideHitPadPx -> xPx - sideHitPadPx
                                xPx > sideHitPadPx + trackSpan -> xPx - (sideHitPadPx + trackSpan)
                                else -> 0f
                            }
                            val shift = LockscreenSeekBarPolicy.computeOverDragTranslationPx(
                                overDragPx = rawOver,
                                density = densityPx,
                            )
                            overDragJob?.cancel()
                            overDragJob = scope.launch { overDragAnim.snapTo(shift) }
                        }

                        try {
                            val touchSlop = viewConfiguration.touchSlop
                            var dragStarted = false
                            var currentFractionVal = mapRawFraction(down.position.x).coerceIn(0f, 1f)
                            dragFraction = currentFractionVal

                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Main)
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    if (dragStarted) {
                                        val current = HomeRepository.currentEffectivePositionMs()
                                        livePosMs = current
                                        latestOnScrubStateChanged(false, current)
                                    }
                                    break
                                }
                                if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                    change.consume()
                                    val finalF = if (dragStarted) {
                                        currentFractionVal
                                    } else {
                                        mapRawFraction(change.position.x).coerceIn(0f, 1f)
                                    }
                                    val activeDur = latestDurationMs.coerceAtLeast(0L)
                                    val target = (finalF * activeDur).toLong()
                                    if (!dragStarted) {
                                        val startF = LockscreenSeekBarPolicy.resolveTapSeekStartFraction(
                                            enabled = latestEnabled,
                                            tapSeekActive = tapSeekActive,
                                            tapSeekFraction = tapSeekDisplayFraction,
                                            livePositionMs = livePosMs,
                                            durationMs = activeDur,
                                        )
                                        val gen = ++tapSeekGeneration
                                        tapSeekDisplayFraction = startF
                                        tapSeekActive = true
                                        tapStartedOnUp = true
                                        livePosMs = target
                                        latestOnSeekTo(target)
                                        tapSeekJob = scope.launch {
                                            try {
                                                tapSeekAnim.snapTo(startF)
                                                tapSeekAnim.animateTo(finalF, tapSeekSpring) {
                                                    if (tapSeekGeneration == gen) {
                                                        tapSeekDisplayFraction = value.coerceIn(0f, 1f)
                                                    }
                                                }
                                            } finally {
                                                if (tapSeekGeneration == gen) {
                                                    tapSeekActive = false
                                                }
                                            }
                                        }
                                    } else {
                                        tapSeekActive = false
                                        livePosMs = target
                                        latestOnSeekTo(target)
                                    }
                                    break
                                }

                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                if (!dragStarted &&
                                    (abs(dx) >= touchSlop * 0.35f || hypot(dx, dy) >= touchSlop * 0.5f)
                                ) {
                                    dragStarted = true
                                    dragging = true
                                    tapSeekActive = false
                                }
                                change.consume()
                                for (other in event.changes) {
                                    if (!other.isConsumed) other.consume()
                                }
                                if (dragStarted) {
                                    currentFractionVal = mapRawFraction(change.position.x).coerceIn(0f, 1f)
                                    dragFraction = currentFractionVal
                                    updateOverDrag(change.position.x)
                                    val activeDur = latestDurationMs.coerceAtLeast(0L)
                                    latestOnScrubStateChanged(true, (currentFractionVal * activeDur).toLong())
                                }
                            }
                        } finally {
                            pressed = false
                            dragging = false
                            if (!tapStartedOnUp && tapSeekJob == null) {
                                tapSeekActive = false
                            }
                            overDragJob?.cancel()
                            overDragJob = null
                            tiltSuppression?.let {
                                it.activeChildren = (it.activeChildren - 1).coerceAtLeast(0)
                            }
                            if (abs(overDragAnim.value) > 0.25f) {
                                overDragResetJob = scope.launch {
                                    overDragAnim.animateTo(0f, overDragReturnSpring)
                                }
                            } else if (overDragAnim.value != 0f) {
                                overDragResetJob = scope.launch { overDragAnim.snapTo(0f) }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .height(30.dp)
                    .graphicsLayer { translationX = overDragAnim.value },
                contentAlignment = Alignment.Center,
            ) {
                // Layer 0-2: Clipped frosted capsule pill + active progress fill + leading white highlight tip.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(currentHeightDp)
                        .controlFrostBackdrop(
                            shape = CircleShape,
                            blurRadius = 10.dp,
                            surfaceTint = trackBgColor,
                            highlightAlpha = trackHighlightAlpha,
                        ),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val frac = currentFraction()
                        val w = size.width
                        val h = size.height
                        if (w <= 0f || h <= 0f) return@Canvas

                        val progressPx = w * frac
                        if (progressPx < 1f) {
                            lastNonZeroTipWidthPx[0] = 0f
                        }
                        if (progressPx <= 0.5f) return@Canvas

                        val corner = CornerRadius(h * 0.5f, h * 0.5f)
                        val activeLeft = if (isRtl) w - progressPx else 0f
                        drawRoundRect(
                            color = activeTrackColor,
                            topLeft = Offset(activeLeft, 0f),
                            size = Size(progressPx, h),
                            cornerRadius = corner,
                        )

                        val computedTipW = LockscreenSeekBarPolicy.computeLeadingTipWidthPx(
                            trackWidthPx = w,
                            progress = frac,
                            playing = playback.playing,
                            pressedOrDragging = pressed || dragging,
                        )
                        if (computedTipW > 0f) {
                            lastNonZeroTipWidthPx[0] = computedTipW
                        }
                        val drawTipW = if (computedTipW > 0f) {
                            computedTipW
                        } else if (tipAlpha > 0.005f) {
                            minOf(progressPx, lastNonZeroTipWidthPx[0])
                        } else {
                            0f
                        }
                        if (drawTipW > 0.5f && tipAlpha > 0.005f) {
                            val tipLeft = if (isRtl) w - progressPx else progressPx - drawTipW
                            val highlightWhite = Color.White.copy(alpha = tipAlpha.coerceIn(0f, 1f))
                            val tipColors = if (isRtl) {
                                listOf(highlightWhite, Color(0x00FFFFFF))
                            } else {
                                listOf(Color(0x00FFFFFF), highlightWhite)
                            }
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    colors = tipColors,
                                    startX = tipLeft,
                                    endX = tipLeft + drawTipW,
                                ),
                                topLeft = Offset(tipLeft, 0f),
                                size = Size(drawTipW, h),
                                cornerRadius = corner,
                            )
                        }
                    }
                }

                // Layer 3: Unclipped ColorOS 17 AGSL ConicLight bloom overlay (Screen blended into card surface).
                Canvas(Modifier.fillMaxSize()) {
                    val frac = currentFraction()
                    if (frac <= 0.001f || (conicState.alpha1 <= 0.002f && conicState.alpha2 <= 0.002f)) {
                        return@Canvas
                    }
                    val trackW = size.width
                    if (trackW <= 1f) return@Canvas

                    val cy = size.height * 0.5f
                    val edgeAtten = LockscreenSeekBarPolicy.computeLeftEdgeAttenuation(frac)
                    val attenHeight = conicState.height * edgeAtten
                    val attenHeightFalloff = conicState.heightFalloff * edgeAtten
                    val visualFrac = if (isRtl) 1f - frac else frac
                    val conicColorArgb = conicLightColor.toArgb()

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shaderHandle != null) {
                        val sidePadPx = LockscreenSeekBarPolicy.CONIC_SIDE_PADDING_DP.dp.toPx()
                        val overlayHeightPx =
                            LockscreenSeekBarPolicy.CONIC_OVERLAY_HEIGHT_DP.dp.toPx()
                        val spotRadiusPx = LockscreenSeekBarPolicy.CONIC_SPOT_RADIUS_DP.dp.toPx()
                        drawIntoCanvas { canvas ->
                            shaderHandle.updateAndDraw(
                                nativeCanvas = canvas.nativeCanvas,
                                trackWidthPx = trackW,
                                trackCenterYPx = cy,
                                sidePaddingPx = sidePadPx,
                                overlayHeightPx = overlayHeightPx,
                                spotRadiusPx = spotRadiusPx,
                                density = densityPx,
                                visualProgress = visualFrac,
                                attenuatedHeight = attenHeight,
                                attenuatedHeightFalloff = attenHeightFalloff,
                                alpha1 = conicState.alpha1,
                                alpha2 = conicState.alpha2,
                                w0 = conicState.w0,
                                coneK = conicState.coneK,
                                secondConeK = conicState.secondConeK,
                                colorArgb = conicColorArgb,
                                isRtl = isRtl,
                            )
                        }
                    } else {
                        val headX = trackW * visualFrac
                        val glowRadiusPx = LockscreenSeekBarPolicy.CONIC_SPOT_RADIUS_DP.dp.toPx() *
                            (0.38f + 0.35f * attenHeight.coerceIn(0f, 1f))
                        val centerAlpha = (conicState.alpha1 * 0.42f * edgeAtten).coerceIn(0f, 1f)
                        if (centerAlpha > 0.005f) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        conicLightColor.copy(alpha = centerAlpha),
                                        conicLightColor.copy(alpha = centerAlpha * 0.35f),
                                        Color.Transparent,
                                    ),
                                    center = Offset(headX, cy),
                                    radius = glowRadiusPx,
                                ),
                                radius = glowRadiusPx,
                                center = Offset(headX, cy),
                                blendMode = BlendMode.Screen,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        Box(
            modifier = Modifier.widthIn(min = 34.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            BasicText(
                text = totalTimeText,
                style = timeStyle,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
