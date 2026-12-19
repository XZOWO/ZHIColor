package com.naivety.zhicolor.ui.components.contour

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.view.Surface
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.withSave
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.naivety.zhicolor.bridge.ToolsSettings
import com.naivety.zhicolor.xposed.ContourAnimationGate
import com.naivety.zhicolor.xposed.ContourHighlightMath
import com.naivety.zhicolor.xposed.ContourHighlightShaderRewriter
import com.naivety.zhicolor.xposed.SystemAnimationTimingResolver
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * In-app real-time contour glow state shared with liquid bottom glass and 3D glass surfaces.
 * Callers should read [params] inside draw scopes so 30 Hz updates do not trigger recomposition.
 */
@Stable
internal class AppContourHighlightState {
    var active by mutableStateOf(false)
    var style by mutableIntStateOf(ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE)
    var params by mutableStateOf(ContourHighlightMath.defaultGlobalLightParams())
}

internal val LocalAppContourHighlight = staticCompositionLocalOf<AppContourHighlightState?> { null }

@Composable
internal fun rememberAppContourHighlightState(): AppContourHighlightState {
    val hostContext = LocalContext.current
    val context = hostContext.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val powerManager = remember(context) { context.getSystemService(PowerManager::class.java) }
    val prefs = remember(context) { context.getSharedPreferences(ToolsSettings.PREFERENCES, 0) }
    val state = remember { AppContourHighlightState() }

    var settingEnabled by remember(context) {
        mutableStateOf(ToolsSettings.realtimeContourHighlight(context))
    }
    var contourStyle by remember(context) {
        mutableIntStateOf(ToolsSettings.realtimeContourHighlightStyle(context))
    }
    var disableInPowerSave by remember(context) {
        mutableStateOf(ToolsSettings.realtimeContourDisableInPowerSave(context))
    }
    var powerSaveMode by remember(powerManager) {
        mutableStateOf(runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false))
    }
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    state.style = contourStyle
    state.active = ContourHighlightMath.isEffectiveContourEnabled(
        settingEnabled = settingEnabled,
        disableInPowerSave = disableInPowerSave,
        powerSaveMode = powerSaveMode,
    )

    DisposableEffect(prefs, context, powerManager) {
        val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT ->
                    settingEnabled = ToolsSettings.realtimeContourHighlight(context)
                ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT_STYLE ->
                    contourStyle = ToolsSettings.realtimeContourHighlightStyle(context)
                ToolsSettings.REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE ->
                    disableInPowerSave = ToolsSettings.realtimeContourDisableInPowerSave(context)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                    powerSaveMode = runCatching {
                        powerManager?.isPowerSaveMode == true
                    }.getOrDefault(false)
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            powerReceiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
            runCatching { context.unregisterReceiver(powerReceiver) }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.active, resumed, context) {
        val restParams = ContourHighlightMath.defaultGlobalLightParams()
        state.params = restParams
        if (!state.active || !resumed || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return@LaunchedEffect
        }
        val enterDelayMs = SystemAnimationTimingResolver.resolveWindowTransitionDelayMs(
            context = hostContext,
            rootView = null,
            preferActivityTransition = true,
        )
        if (enterDelayMs > 0L) {
            delay(enterDelayMs)
        }

        val sensorManager = runCatching { context.getSystemService(SensorManager::class.java) }.getOrNull()
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sensorManager == null || sensor == null) {
            state.params = restParams
            return@LaunchedEffect
        }

        val lock = Any()
        val tempQuat = FloatArray(4)
        var hasRaw = false
        var rawQw = 1f
        var rawQx = 0f
        var rawQy = 0f
        var rawQz = 0f
        val stationaryTracker = ContourAnimationGate.StationaryQuiescenceTracker()
        val wakeChannel = Channel<Unit>(Channel.CONFLATED)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 3) return
                val qw: Float
                val qx: Float
                val qy: Float
                val qz: Float
                synchronized(lock) {
                    SensorManager.getQuaternionFromVector(tempQuat, event.values)
                    qw = tempQuat[0]
                    qx = tempQuat[1]
                    qy = tempQuat[2]
                    qz = tempQuat[3]
                    rawQw = qw
                    rawQx = qx
                    rawQy = qy
                    rawQz = qz
                    hasRaw = true
                }
                if (stationaryTracker.shouldWakeOnSensorSample(qx, qy, qz, qw)) {
                    wakeChannel.trySend(Unit)
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        val sensorThread = HandlerThread("ZHIColor-app-contour").apply {
            isDaemon = true
            start()
        }
        val sensorHandler = Handler(sensorThread.looper)
        var registered = false
        var disposed = false
        var currentPeriodUs = ContourHighlightMath.SENSOR_ACTIVE_SAMPLING_PERIOD_US
        fun updateSamplingPeriod(targetPeriodUs: Int) {
            if (currentPeriodUs == targetPeriodUs) return
            currentPeriodUs = targetPeriodUs
            sensorHandler.post {
                if (disposed || !registered) return@post
                runCatching {
                    sensorManager.unregisterListener(listener)
                    sensorManager.registerListener(listener, sensor, targetPeriodUs, sensorHandler)
                }
            }
        }
        try {
            registered = runCatching {
                sensorManager.registerListener(listener, sensor, currentPeriodUs, sensorHandler)
            }.getOrDefault(false)
            if (!registered) {
                state.params = restParams
                return@LaunchedEffect
            }

            val model = ContourHighlightMath.LssMotionLightModel()
            val blendDurationSec = if (SystemAnimationTimingResolver.animatorScale(context) <= 0.0f) {
                0.0f
            } else {
                ContourAnimationGate.RESUME_BLEND_SEC
            }
            var lastStepMs = 0L
            var blending = blendDurationSec > 0.0f
            var blendElapsedSec = 0.0f
            while (isActive) {
                if (stationaryTracker.isSleeping()) {
                    updateSamplingPeriod(ContourHighlightMath.SENSOR_STANDBY_SAMPLING_PERIOD_US)
                    val remMs = model.remainingResetDelayMs(SystemClock.uptimeMillis())
                    if (remMs >= 0L) {
                        withTimeoutOrNull(remMs) { wakeChannel.receive() }
                    } else {
                        wakeChannel.receive()
                    }
                    while (wakeChannel.tryReceive().isSuccess) {
                        // Drain coalesced wakeups.
                    }
                    if (!isActive) break
                    stationaryTracker.reset()
                    updateSamplingPeriod(ContourHighlightMath.SENSOR_ACTIVE_SAMPLING_PERIOD_US)
                    lastStepMs = 0L
                } else if (lastStepMs != 0L) {
                    val waitMs = ContourHighlightMath.UPDATE_INTERVAL_MS - (SystemClock.uptimeMillis() - lastStepMs)
                    if (waitMs > 2L) {
                        delay(waitMs - 1L)
                    }
                }
                var steppedThisFrame = false
                withFrameNanos {
                    val nowMs = SystemClock.uptimeMillis()
                    if (lastStepMs != 0L && nowMs - lastStepMs < ContourHighlightMath.UPDATE_INTERVAL_MS) {
                        return@withFrameNanos
                    }
                    val dtSec = if (lastStepMs > 0L) {
                        (nowMs - lastStepMs) / 1000.0f
                    } else {
                        ContourHighlightMath.UPDATE_INTERVAL_SEC
                    }
                    val sample: ContourHighlightMath.Quat
                    synchronized(lock) {
                        if (!hasRaw) return@withFrameNanos
                        sample = ContourHighlightMath.Quat(rawQx, rawQy, rawQz, rawQw)
                    }
                    steppedThisFrame = true
                    lastStepMs = nowMs

                    val rotation = runCatching {
                        ContextCompat.getDisplayOrDefault(context).rotation
                    }.getOrDefault(Surface.ROTATION_0)
                    val rawNext = model.step(sample, rotation, dtSec, nowMs)
                    val next = if (blending) {
                        blendElapsedSec += dtSec.coerceIn(0.0f, ContourHighlightMath.MAX_DELTA_SEC)
                        val t = (blendElapsedSec / blendDurationSec).coerceIn(0.0f, 1.0f)
                        if (t >= 1.0f) {
                            blending = false
                        }
                        ContourHighlightMath.blendLightParams(restParams, rawNext, t)
                    } else {
                        rawNext
                    }
                    val changed = !ContourHighlightMath.almostEqual(state.params, next)
                    if (changed) {
                        state.params = next
                    }
                    stationaryTracker.onLiveStep(
                        nowMs = nowMs,
                        paramsChanged = changed,
                        resumeBlending = blending,
                        resetFading = model.isResetFading(),
                        sampleQx = sample.x,
                        sampleQy = sample.y,
                        sampleQz = sample.z,
                        sampleQw = sample.w,
                    )
                }
                if (!steppedThisFrame && lastStepMs == 0L) {
                    delay(ContourHighlightMath.UPDATE_INTERVAL_MS)
                }
            }
        } finally {
            disposed = true
            wakeChannel.close()
            sensorHandler.removeCallbacksAndMessages(null)
            if (registered) {
                runCatching { sensorManager.unregisterListener(listener) }
            }
            runCatching { sensorThread.quitSafely() }
        }
    }

    return state
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class AppContourOverlayRenderer {
    private val shader = RuntimeShader(ContourHighlightShaderRewriter.OVERLAY_AGSL_SHADER)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.shader = this@AppContourOverlayRenderer.shader
    }
    private val clipInsets = FloatArray(4)

    fun drawCapsuleGlow(
        scope: DrawScope,
        params: ContourHighlightMath.GlobalLightParams,
        style: Int,
        lineAlpha: Float,
        innerGlowAlpha: Float,
        lineWidthDp: Float = 1.25f,
        overallAlpha: Float = 1f,
    ) {
        drawContourRect(
            scope = scope,
            cornerRadiusPx = 0f,
            cornerWeight = 1f,
            edgeType = 1,
            params = params,
            style = style,
            lineAlpha = lineAlpha,
            innerGlowAlpha = innerGlowAlpha,
            lineWidthDp = lineWidthDp,
            overallAlpha = overallAlpha,
        )
    }

    fun drawRoundedRectGlow(
        scope: DrawScope,
        cornerRadiusPx: Float,
        params: ContourHighlightMath.GlobalLightParams,
        style: Int,
        lineAlpha: Float,
        innerGlowAlpha: Float,
        lineWidthDp: Float = 1.4f,
        overallAlpha: Float = 1f,
    ) {
        drawContourRect(
            scope = scope,
            cornerRadiusPx = cornerRadiusPx,
            cornerWeight = 2f,
            edgeType = 0,
            params = params,
            style = style,
            lineAlpha = lineAlpha,
            innerGlowAlpha = innerGlowAlpha,
            lineWidthDp = lineWidthDp,
            overallAlpha = overallAlpha,
        )
    }

    private fun drawContourRect(
        scope: DrawScope,
        cornerRadiusPx: Float,
        cornerWeight: Float,
        edgeType: Int,
        params: ContourHighlightMath.GlobalLightParams,
        style: Int,
        lineAlpha: Float,
        innerGlowAlpha: Float,
        lineWidthDp: Float,
        overallAlpha: Float = 1f,
    ) {
        val w = scope.size.width
        val h = scope.size.height
        val clampedOverallAlpha = overallAlpha.coerceIn(0f, 1f)
        if (w <= 1f || h <= 1f || clampedOverallAlpha <= 0.001f || (lineAlpha <= 0.001f && innerGlowAlpha <= 0.001f)) return
        val styleMode = if (style == ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC) {
            ContourHighlightMath.STYLE_MODE_COLOROS_DYNAMIC
        } else {
            ContourHighlightMath.STYLE_MODE_IOS_LIQUID_GLASS
        }
        val lineWidthPx = with(scope) { lineWidthDp.dp.toPx() }
        val clampedLineAlpha = lineAlpha.coerceIn(0f, 1f)
        val clampedInnerAlpha = innerGlowAlpha.coerceIn(0f, 0.55f)
        shader.setFloatUniform("uResolution", w, h)
        shader.setFloatUniform(
            "uCornerParams",
            cornerRadiusPx,
            cornerWeight,
            edgeType.toFloat(),
            lineWidthPx,
        )
        shader.setFloatUniform(
            "uLight1",
            params.keyDirX,
            params.keyDirY,
            params.iosKeyHalfSpreadRad,
            params.opacity,
        )
        shader.setFloatUniform(
            "uLight2",
            params.fillDirX,
            params.fillDirY,
            params.iosFillHalfSpreadRad,
            clampedLineAlpha,
        )
        shader.setFloatUniform(
            "uLight3",
            styleMode,
            scope.density.coerceIn(1f, 4.5f),
            params.dynamicPerimeterDelta01,
            params.nativeAlphaGain,
        )
        shader.setFloatUniform("uLineColor", 1f, 1f, 1f, 1f)
        shader.setFloatUniform(
            "uShadowParams",
            clampedInnerAlpha,
            0.72f,
            -0.125f,
            if (clampedInnerAlpha > 0.001f) 1f else 0f,
        )
        paint.alpha = (clampedOverallAlpha * 255f).roundToInt().coerceIn(0, 255)
        val hasHollowClip = ContourHighlightShaderRewriter.computeOverlayHollowClipInsets(
            width = w,
            height = h,
            cornerRadiusPx = cornerRadiusPx,
            cornerWeight = cornerWeight,
            edgeType = edgeType,
            lineWidthPx = lineWidthPx,
            density = scope.density,
            shadowEnabled = clampedInnerAlpha > 0.001f,
            outLTRB = clipInsets,
        )
        scope.drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            if (hasHollowClip) {
                nc.withSave {
                    clipOutRect(clipInsets[0], clipInsets[1], clipInsets[2], clipInsets[3])
                    drawRect(0f, 0f, w, h, paint)
                }
            } else {
                nc.drawRect(0f, 0f, w, h, paint)
            }
        }
    }
}
