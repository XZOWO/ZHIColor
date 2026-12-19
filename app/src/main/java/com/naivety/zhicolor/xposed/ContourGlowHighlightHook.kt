package com.naivety.zhicolor.xposed

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.ToolsSettings
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

import kotlin.math.atan2

/**
 * Dual-engine ColorOS 17 contour glow takeover:
 * 1) Engine A rewrites ColorOS AGSL `RuntimeShader` `blendEdge(...)` programs in-place with
 *    iOS 26.6 Key+Fill physics driven at 30Hz from 50Hz `TYPE_GAME_ROTATION_VECTOR` fusion.
 * 2) Engine B intercepts `OplusMaterialUtil` / `RenderNode.setOplusMaterialEdgeParams`, suppresses
 *    ColorOS's static HWUI 1D stroke, and attaches a per-view compensated AGSL overlay.
 */
object ContourGlowHighlightHook {
    private const val TAG = "ZHIColorContour"
    private const val SENSOR_ACTIVE_SAMPLING_PERIOD_US = ContourHighlightMath.SENSOR_ACTIVE_SAMPLING_PERIOD_US
    private const val SENSOR_STANDBY_SAMPLING_PERIOD_US = ContourHighlightMath.SENSOR_STANDBY_SAMPLING_PERIOD_US
    private const val FRAME_STEP_INTERVAL_MS = ContourHighlightMath.UPDATE_INTERVAL_MS
    private const val IDLE_ACTIVE_WINDOW_MS = 3_000L
    private const val VIEW_CHAIN_MAX_DEPTH = 24
    private const val MAX_ACTIVE_ANIMATORS = 32
    private const val DEFAULT_CUJ_TOKEN = 0x10000
    private const val DYNAMIC_ANIM_TOKEN_BASE = 0x20000000
    private const val LAUNCHER_STATE_TRANSITION_TOKEN = 0x30000001
    private val RETRY_DELAYS_MS = longArrayOf(1500L, 3000L, 6000L, 12000L, 20000L)

    private val frameworkInstalled = AtomicBoolean(false)
    private val systemUiInstalled = AtomicBoolean(false)
    private val launcherInstalled = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)

    private val main = Handler(Looper.getMainLooper())
    private val mainThread: Thread = Looper.getMainLooper().thread
    private val worker = Executors.newSingleThreadExecutor {
        Thread(it, "ZHIColor-contour-cfg").apply { isDaemon = true }
    }
    private val settingsLock = Any()
    private val sensorLock = Any()
    private val trackingLock = Any()

    private var revision = -1L
    private var revisionFromCache = true

    @Volatile private var appContext: Context? = null
    @Volatile private var settingEnabled = ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT
    @Volatile private var disableInPowerSave = ToolsSettings.DEFAULT_REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE
    @Volatile private var powerSaveMode = false
    @Volatile private var enabled = ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT
    @Volatile private var contourStyle = ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE
    @Volatile private var interactive = true
    @Volatile private var currentPackageName = ""
    @Volatile private var hookedClassLoaderRef: WeakReference<ClassLoader>? = null

    private val rewriteValidationCache = ConcurrentHashMap<String, Boolean>()
    private val hookedDrawableClasses = ConcurrentHashMap<Class<*>, Boolean>()
    private val hookedDrawMethods = ConcurrentHashMap<Method, Boolean>()
    private val hookedDynamicAnimClasses = ConcurrentHashMap<Class<*>, Boolean>()
    private val hookedDynamicAnimMethods = ConcurrentHashMap<Method, Boolean>()
    private val hookedDynamicAnimClassLoaders = WeakHashMap<ClassLoader, Boolean>()
    private val internalShaderConstruct = ThreadLocal.withInitial { false }
    private val internalEffectCall = ThreadLocal.withInitial { false }
    private val internalEdgeCall = ThreadLocal.withInitial { false }
    private val internalCornerCall = ThreadLocal.withInitial { false }
    private val internalShadowCall = ThreadLocal.withInitial { false }
    private val inMaterialStateQuery = ThreadLocal.withInitial { false }

    // Accessed strictly on Looper.getMainLooper() inside View#draw interceptors.
    private var currentDrawingView: View? = null

    @Volatile private var cachedModule: XposedModule? = null
    @Volatile private var hasCachedCtorHook = false
    @Volatile private var hasTrackedShaders = false
    @Volatile private var hasTrackedMaterialTargets = false
    @Volatile private var trackedPaintCount = 0
    @Volatile private var trackedEffectCount = 0
    @Volatile private var trackedEffectNodeCount = 0
    @Volatile private var trackedEffectViewCount = 0
    @Volatile private var shaderRegistryGeneration = 0L
    private val promotePosted = AtomicBoolean(false)

    // Engine A tracking tables (all guarded by trackingLock unless noted)
    private val trackedShaders = WeakHashMap<Any, TrackedShader>()
    private val trackedPaints = WeakHashMap<Paint, WeakReference<Any>>()
    private val shaderOwnerViews = WeakHashMap<Any, WeakHashMap<View, Boolean>>()
    private val engineAActiveViews = WeakHashMap<View, Long>()
    private val autoBlurOwnerViews = WeakHashMap<View, Long>()
    private val autoBlurRimHelpers = WeakHashMap<Drawable, AutoBlurRimHelper>()
    private val trackedStrokeObservers = WeakHashMap<ContentObserver, Boolean>()
    private val trackedEffects = WeakHashMap<RenderEffect, TrackedRenderEffect>()
    private val trackedEffectNodes = WeakHashMap<RenderNode, WeakReference<RenderEffect>>()
    private val trackedEffectViews = WeakHashMap<View, WeakReference<RenderEffect>>()
    private val trackedDrawables = WeakHashMap<Any, TrackedDrawable>()
    private val candidateDrawables = WeakHashMap<Any, Long>()
    private val negativeDrawables = WeakHashMap<Any, Long>()
    private val candidateOwnerViews = WeakHashMap<Any, WeakReference<View>>()
    private val inspectDrawableClassCache = WeakHashMap<Class<*>, Boolean>()
    private val classShaderFieldsCache = WeakHashMap<Class<*>, Array<WeakReference<Field>>>()
    private val NO_SHADER_FIELDS = emptyArray<WeakReference<Field>>()
    private val delegateFieldCache = WeakHashMap<Class<*>, WeakReference<Field>?>()
    private val shaderFieldCache = WeakHashMap<Class<*>, WeakReference<Field>?>()
    private val contentDirtyFieldCache = WeakHashMap<Class<*>, WeakReference<Field>?>()
    private val positionStateFieldCache = WeakHashMap<Class<*>, WeakReference<Field>?>()
    private val offerDrawableFieldCache = WeakHashMap<Class<*>, WeakReference<Field>?>()
    private val ownerViewFieldCache = WeakHashMap<Class<*>, WeakReference<Field>?>()
    private val ownerViewMethodCache = WeakHashMap<Class<*>, WeakReference<Method>?>()
    private var offerDrawableInvokeMethod: Method? = null
    private var autoBlurProxyMethod: Method? = null
    private var blurProxyBlurEnabledField: Field? = null
    private var blurProxyConfigMethod: Method? = null
    private var blurProxyViewMethod: Method? = null
    private var blurConfigFullScreenField: Field? = null
    private var blurConfigFullScreenMethod: Method? = null
    private var blurConfigCornerMethod: Method? = null
    private var blurConfigWeightMethod: Method? = null

    // Engine B tracking tables (all guarded by trackingLock)
    private val trackedMaterialNodes = WeakHashMap<RenderNode, TrackedMaterialNode>()
    private val trackedMaterialViews = WeakHashMap<View, TrackedMaterialView>()
    private val nodeToView = WeakHashMap<RenderNode, WeakReference<View>>()

    private var viewWrapperMethod: Method? = null
    private var wrapperRenderNodeMethod: Method? = null
    private var wrapperViewExtMethod: Method? = null
    private var viewExtInvalidateParentCachesMethod: Method? = null
    private var viewExtInvalidateViewPropertyMethod: Method? = null
    private var renderNodeSetEdgeMethod: Method? = null
    private var renderNodeSetCornerMethod: Method? = null
    private var renderNodeSetShadowMethod: Method? = null
    private var edgeTypeMethod: Method? = null
    private var edgeWidthMethod: Method? = null
    private var edgeAlphaMethod: Method? = null
    private var edgeAngleMethod: Method? = null
    private var cornerRadiusMethod: Method? = null
    private var cornerWeightMethod: Method? = null
    private var baseInnerBoundsMethod: Method? = null
    private var shadowTypeMethod: Method? = null
    private var shadowFadeWidthScaleMethod: Method? = null
    private var shadowFadeInAlphaMethod: Method? = null
    private var shadowFadeOutAlphaMethod: Method? = null

    private val motionModel = ContourHighlightMath.LssMotionLightModel()
    @Volatile private var currentParams = ContourHighlightMath.defaultGlobalLightParams()
    private var lastPushedParams = currentParams
    private var hasPushedOnce = false
    @Volatile private var lastActiveTargetMs = 0L

    private var sensorRegistered = false
    @Volatile private var sensorSamplingPeriodUs = SENSOR_ACTIVE_SAMPLING_PERIOD_US
    @Volatile private var sensorWakePending = false
    private var sensorManager: SensorManager? = null
    private var rotationSensor: Sensor? = null
    private var displayManager: DisplayManager? = null
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var hasRawSample = false
    private var rawQx = 0.0f
    private var rawQy = 0.0f
    private var rawQz = 0.0f
    private var rawQw = 1.0f
    private val tempQuat = FloatArray(4)

    private var loopScheduled = false
    private var timerWakeScheduled = false
    private var scheduledTimerUptimeMs = 0L
    private var lastStepMs = 0L
    private var recenterWakeGeneration = 0
    private var scheduledRecenterWakeGen = 0
    private var recenterWakeScheduled = false
    private var sleepEnteredAtMs = 0L
    private var sleepRetainUntilMs = 0L

    // Accessed strictly on Looper.getMainLooper()
    private val animationGate = ContourAnimationGate()
    private val stationaryTracker = ContourAnimationGate.StationaryQuiescenceTracker()
    private val lastViewGeometryHashes = WeakHashMap<View, Long>()
    private val scanViewsScratch = Collections.newSetFromMap(IdentityHashMap<View, Boolean>())
    private val scanVisitedScratch = Collections.newSetFromMap(IdentityHashMap<View, Boolean>())
    private val scanCandidateBuffer = ArrayList<View>()
    private val scanUnresolvedTargets = ArrayList<Any>()
    private var scanUnresolvedSeenMs = LongArray(16)
    private val frameVisibilityCache = IdentityHashMap<View, Boolean>()
    private var frameVisibilityCacheActive = false
    private val tmpVisibleRect = Rect()
    private val tmpScreenLoc = IntArray(2)
    private var cachedScreenW = 0
    private var cachedScreenH = 0
    private var cachedScreenSizeAtMs = 0L
    private val refreshShadersScratch = ArrayList<TrackedShader>()
    private val refreshDrawablesScratch = ArrayList<TrackedDrawable>()
    private val refreshDrawableOwners = ArrayList<View?>()
    private var refreshDrawableActive = BooleanArray(16)
    private val refreshOwnerViewsScratch = ArrayList<View>()
    private val refreshOwnerViewsDedup = Collections.newSetFromMap(IdentityHashMap<View, Boolean>())
    private val refreshShaderCandidates = ArrayList<Any>()
    private val refreshShaderCandidateViews = ArrayList<View>()
    private val refreshAutoBlurViewsScratch = ArrayList<View>()
    private val refreshEffectNodes = ArrayList<RenderNode>()
    private val refreshEffectNodeEffects = ArrayList<RenderEffect>()
    private val refreshEffectNodeOwners = ArrayList<View?>()
    private val refreshEffectNodeShaders = ArrayList<Any?>()
    private val refreshEffectViews = ArrayList<View>()
    private val refreshEffectViewEffects = ArrayList<RenderEffect>()
    private val refreshEffectViewShaders = ArrayList<Any?>()
    private val refreshMaterialViewsScratch = ArrayList<TrackedMaterialView>()
    private val refreshInvalidatedViewsScratch = Collections.newSetFromMap(IdentityHashMap<View, Boolean>())
    private val refreshActiveShadersScratch = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    private var lastGateCheckMs = 0L
    private var frozenParams = ContourHighlightMath.defaultGlobalLightParams()
    private var resumeBlending = false
    private var resumeBlendElapsedSec = 0.0f
    private var lastCanvasView: View? = null
    private var lastCanvasShader: RuntimeShader? = null
    private var lastCanvasObservedMs = 0L
    private var activeTouchRootRef: WeakReference<View>? = null
    private var touchDownX = 0.0f
    private var touchDownY = 0.0f
    private var touchDragging = false
    private var lastTouchDeferMs = 0L

    private var jankConfigCujMethod: Method? = null
    private var jankConfigCujField: Field? = null
    private var jankConfigLookupDone = false

    private class ActiveAnimatorRecord(
        val animatorRef: WeakReference<Animator>,
        val expectedEndMs: Long,
    )

    private val activeAnimators = ArrayList<ActiveAnimatorRecord>()
    private val trackedDynamicAnimTokens = WeakHashMap<Any, Int>()
    private var nextDynamicAnimTokenSeq = 0
    @Volatile private var trackedDynamicAnimCount = 0
    private var vpaViewField: Field? = null
    private var vpaViewFieldLookupDone = false
    private var shellTransitionBinderField: Field? = null
    private var shellTransitionBinderLookupDone = false
    private var shellOnFinishHooked = false

    private class TrackedShader(
        val shaderRef: WeakReference<Any>,
        var lastPushedTimeMs: Long = 0L,
    )

    private class TrackedRenderEffect(
        val shaderRef: WeakReference<Any>,
        val uniformName: String,
    )

    private class TrackedDrawable(
        val targetRef: WeakReference<Any>,
        var shaderRef: WeakReference<Any>?,
        val contentDirtyField: Field? = null,
        var explicitViewRef: WeakReference<View>? = null,
        var lastSeenMs: Long = 0L,
    )

    private class TrackedMaterialNode(
        val nodeRef: WeakReference<RenderNode>,
        var edgeType: Int = 0,
        var lineWidth: Float = 0.0f,
        var lineAlpha: Float = 0.0f,
        var lineAngle: Float = 0.0f,
        var cornerRadius: Float = 0.0f,
        var cornerWeight: Float = 0.0f,
        var suppressed: Boolean = false,
        var shadowType: Int = 0,
        var shadowFadeWidthScale: Float = 0.0f,
        var shadowFadeInAlpha: Float = 0.0f,
        var shadowFadeOutAlpha: Float = 0.0f,
        var shadowSuppressed: Boolean = false,
    )

    private class TrackedMaterialView(
        val viewRef: WeakReference<View>,
        var nodeRef: WeakReference<RenderNode>? = null,
        var edgeType: Int = 0,
        var lineWidth: Float = 0.0f,
        var lineAlpha: Float = 0.0f,
        var lineAngle: Float = 0.0f,
        var cornerRadius: Float = 0.0f,
        var cornerWeight: Float = 0.0f,
        var shadowType: Int = 0,
        var shadowFadeWidthScale: Float = 0.0f,
        var shadowFadeInAlpha: Float = 0.0f,
        var shadowFadeOutAlpha: Float = 0.0f,
        var innerBounds: Rect? = null,
        var overlayDrawable: ContourHighlightOverlayDrawable? = null,
        var layoutListener: View.OnLayoutChangeListener? = null,
        var attachListener: View.OnAttachStateChangeListener? = null,
    )

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.values.size < 3) return
            val qw: Float
            val qx: Float
            val qy: Float
            val qz: Float
            synchronized(sensorLock) {
                SensorManager.getQuaternionFromVector(tempQuat, event.values)
                // SensorManager.getQuaternionFromVector writes [w, x, y, z]
                qw = tempQuat[0]
                qx = tempQuat[1]
                qy = tempQuat[2]
                qz = tempQuat[3]
                rawQw = qw
                rawQx = qx
                rawQy = qy
                rawQz = qz
                hasRawSample = true
            }
            if (stationaryTracker.shouldWakeOnSensorSample(qx, qy, qz, qw) && !sensorWakePending) {
                sensorWakePending = true
                main.post(sensorMotionWakeRunnable)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private data class TargetScanResult(
        val hasActiveTargets: Boolean,
        val newlyAppearedSurface: Boolean,
        val targetMotionDetected: Boolean,
        val hasActiveRunningAnimation: Boolean,
        val newlyAppearedView: View?,
    )

    private val gateWakeRunnable = Runnable {
        timerWakeScheduled = false
        scheduledTimerUptimeMs = 0L
        if (enabled && interactive) {
            postChoreographerFrame()
        }
    }

    private val postChoreographerRunnable = Runnable {
        timerWakeScheduled = false
        scheduledTimerUptimeMs = 0L
        if (enabled && interactive) {
            postChoreographerFrame()
        }
    }

    private val sensorMotionWakeRunnable = Runnable {
        sensorWakePending = false
        cancelRecenterWakeMain()
        stationaryTracker.reset()
        if (!enabled || !interactive) return@Runnable
        val nowMs = SystemClock.uptimeMillis()
        if (sleepRetainUntilMs == Long.MAX_VALUE) {
            sleepRetainUntilMs = nowMs + IDLE_ACTIVE_WINDOW_MS
        }
        lastStepMs = 0L
        setSensorSamplingPeriodAsync(SENSOR_ACTIVE_SAMPLING_PERIOD_US)
        scheduleImmediateEvaluation()
    }

    private val recenterWakeRunnable = Runnable {
        if (scheduledRecenterWakeGen != recenterWakeGeneration) return@Runnable
        recenterWakeScheduled = false
        if (!enabled || !interactive || !stationaryTracker.isSleeping() || animationGate.isDeferred()) {
            return@Runnable
        }
        val nowMs = SystemClock.uptimeMillis()
        if (sleepRetainUntilMs == Long.MAX_VALUE) {
            sleepRetainUntilMs = nowMs + IDLE_ACTIVE_WINDOW_MS
        }
        stationaryTracker.reset()
        lastStepMs = 0L
        lastGateCheckMs = 0L
        setSensorSamplingPeriodAsync(SENSOR_ACTIVE_SAMPLING_PERIOD_US)
        scheduleImmediateEvaluation()
    }

    private val frameCallback: Choreographer.FrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            loopScheduled = false
            val nowMs = SystemClock.uptimeMillis()
            if (!enabled || !interactive) {
                stopSensor()
                animationGate.reset(nowMs)
                lastViewGeometryHashes.clear()
                activeAnimators.clear()
                trackedDynamicAnimTokens.clear()
                trackedDynamicAnimCount = 0
                lastGateCheckMs = 0L
                lastStepMs = 0L
                return
            }
            if (lastGateCheckMs != 0L && nowMs - lastGateCheckMs < FRAME_STEP_INTERVAL_MS) {
                if (animationGate.currentState() == ContourAnimationGate.State.DEFERRING) {
                    scheduleDeferredWake(
                        nowMs,
                        animationGate.nextDeferWakeDelayMs(
                            nowMs = nowMs,
                            hasActiveRunningAnimation = activeAnimators.isNotEmpty(),
                            maxHoldMs = SystemAnimationTimingResolver.resolveMaxHoldMs(appContext),
                        ),
                    )
                } else {
                    scheduleNextLiveFrame(nowMs)
                }
                return
            }
            lastGateCheckMs = nowMs

            val ownsCache = !frameVisibilityCacheActive
            if (ownsCache) frameVisibilityCacheActive = true
            try {
                val scan = scanActiveTargetsAndGeometry(nowMs)
                val appearDeferMs = if (
                    scan.newlyAppearedSurface ||
                    animationGate.currentState() == ContourAnimationGate.State.IDLE
                ) {
                    SystemAnimationTimingResolver.resolveSurfaceAppearDelayMs(
                        appContext,
                        scan.newlyAppearedView,
                    )
                } else {
                    0L
                }
                val motionSettleMs = if (scan.targetMotionDetected) {
                    SystemAnimationTimingResolver.resolveMotionSettleDelayMs(appContext)
                } else {
                    0L
                }
                val postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext)
                val maxHoldMs = SystemAnimationTimingResolver.resolveMaxHoldMs(appContext)

                val decision = animationGate.evaluate(
                    nowMs = nowMs,
                    hasVisibleTargets = scan.hasActiveTargets,
                    newlyAppearedSurface = scan.newlyAppearedSurface,
                    targetMotionDetected = scan.targetMotionDetected,
                    hasActiveRunningAnimation = scan.hasActiveRunningAnimation,
                    appearDeferMs = appearDeferMs,
                    motionSettleMs = motionSettleMs,
                    postEndSettleMs = postEndSettleMs,
                    maxHoldMs = maxHoldMs,
                )
                when (decision.state) {
                    ContourAnimationGate.State.IDLE -> {
                        stopSensor()
                        lastStepMs = 0L
                    }

                    ContourAnimationGate.State.DEFERRING -> {
                        stationaryTracker.reset()
                        if (decision.justEnteredDeferring) {
                            frozenParams = currentParams
                            resumeBlending = false
                            resumeBlendElapsedSec = 0.0f
                        }
                        lastActiveTargetMs = nowMs
                        lastStepMs = 0L
                        scheduleDeferredWake(
                            nowMs,
                            animationGate.nextDeferWakeDelayMs(
                                nowMs = nowMs,
                                hasActiveRunningAnimation = scan.hasActiveRunningAnimation,
                                maxHoldMs = maxHoldMs,
                            ),
                        )
                    }

                    ContourAnimationGate.State.LIVE -> {
                        if (decision.justEnteredLive) {
                            stationaryTracker.reset()
                            frozenParams = currentParams
                            resumeBlending = true
                            resumeBlendElapsedSec = 0.0f
                            lastStepMs = nowMs
                            ensureSensorRunning(SENSOR_ACTIVE_SAMPLING_PERIOD_US)
                            scheduleNextLiveFrame(nowMs)
                            return
                        }
                        ensureSensorRunning(SENSOR_ACTIVE_SAMPLING_PERIOD_US)
                        val dtSec = if (lastStepMs > 0L) {
                            (nowMs - lastStepMs) / 1000.0f
                        } else {
                            ContourHighlightMath.UPDATE_INTERVAL_SEC
                        }
                        lastStepMs = nowMs
                        if (stepAndDispatch(dtSec, nowMs)) {
                            scheduleNextLiveFrame(nowMs)
                        }
                    }
                }
            } finally {
                if (ownsCache) {
                    frameVisibilityCache.clear()
                    frameVisibilityCacheActive = false
                }
            }
        }
    }

    fun install(module: XposedModule, packageName: String, classLoader: ClassLoader) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        cachedModule = module
        currentPackageName = packageName
        hookedClassLoaderRef = WeakReference(classLoader)
        if (frameworkInstalled.compareAndSet(false, true)) {
            runCatching { Api33Bridge.installEngineAFrameworkHooks(module) }
                .onFailure { Log.w(TAG, "engine A framework hooks failed in $packageName", it) }
            runCatching { installEngineBFrameworkHooks(module, classLoader) }
                .onFailure { Log.w(TAG, "engine B framework hooks failed in $packageName", it) }
            runCatching { installMaterialStateAndShadowEdgeHooks(module, classLoader) }
                .onFailure { Log.w(TAG, "material state hooks failed in $packageName", it) }
            runCatching { installTransitionAnimationHooks(module, classLoader) }
                .onFailure { Log.w(TAG, "transition animation hooks failed in $packageName", it) }
        }
        runCatching { installAppClassLoaderAnimationHooks(module, classLoader) }
            .onFailure { Log.w(TAG, "app animation hooks failed in $packageName", it) }
        when (packageName) {
            "com.android.systemui" -> if (systemUiInstalled.compareAndSet(false, true)) {
                runCatching { installSystemUiDrawableHooks(module, classLoader) }
                    .onFailure { Log.w(TAG, "systemui drawable hooks failed", it) }
            }

            "com.android.launcher" -> if (launcherInstalled.compareAndSet(false, true)) {
                runCatching { installLauncherDrawableHooks(module, classLoader) }
                    .onFailure { Log.w(TAG, "launcher drawable hooks failed", it) }
            }
        }
        Log.i(
            TAG,
            "installed in $packageName (cachedCtor=$hasCachedCtorHook, engineB=${renderNodeSetEdgeMethod != null})",
        )
    }

    fun initialize(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!initialized.compareAndSet(false, true)) return
        val app = context.applicationContext ?: context
        appContext = app
        SystemAnimationTimingResolver.warmUpAsync(app)
        val pm = runCatching { app.getSystemService(PowerManager::class.java) }.getOrNull()
        interactive = pm?.isInteractive ?: true
        synchronized(settingsLock) {
            powerSaveMode = pm?.isPowerSaveMode == true
            enabled = ContourHighlightMath.isEffectiveContourEnabled(
                settingEnabled = settingEnabled,
                disableInPowerSave = disableInPowerSave,
                powerSaveMode = powerSaveMode,
            )
        }
        sensorManager = runCatching { app.getSystemService(SensorManager::class.java) }.getOrNull()
        rotationSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        displayManager = runCatching { app.getSystemService(DisplayManager::class.java) }.getOrNull()

        try {
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (intent.action == ToolsSettings.CHANGED) {
                            runCatching { updateSettings(intent.extras, persist = true, fromCache = false) }
                                .onFailure { Log.w(TAG, "tools broadcast apply failed", it) }
                        }
                    }
                },
                IntentFilter(ToolsSettings.CHANGED),
                BridgeSettings.PERMISSION,
                main,
                ContextCompat.RECEIVER_EXPORTED,
            )
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        when (intent.action) {
                            Intent.ACTION_USER_UNLOCKED -> loadSettings(app, 0)

                            Intent.ACTION_SCREEN_ON -> {
                                interactive = true
                                motionModel.reset()
                                currentParams = ContourHighlightMath.defaultGlobalLightParams()
                                if (enabled) {
                                    onMain {
                                        val nowMs = SystemClock.uptimeMillis()
                                        lastActiveTargetMs = nowMs
                                        lastViewGeometryHashes.clear()
                                        activeAnimators.clear()
                                        trackedDynamicAnimTokens.clear()
                                        trackedDynamicAnimCount = 0
                                        stationaryTracker.reset()
                                        touchDragging = false
                                        activeTouchRootRef = null
                                        frozenParams = currentParams
                                        resumeBlending = false
                                        resumeBlendElapsedSec = 0.0f
                                        val wakeDeferMs = SystemAnimationTimingResolver.resolveWindowTransitionDelayMs(
                                            context = appContext,
                                            rootView = null,
                                            preferActivityTransition = true,
                                        )
                                        animationGate.reset(nowMs, wakeDeferMs)
                                        onDeferringStateEnteredMain(nowMs, wasLive = false)
                                    }
                                }
                            }

                            Intent.ACTION_SCREEN_OFF -> {
                                interactive = false
                                stopSensor()
                                onMain {
                                    animationGate.reset(SystemClock.uptimeMillis())
                                    lastViewGeometryHashes.clear()
                                    activeAnimators.clear()
                                    trackedDynamicAnimTokens.clear()
                                    trackedDynamicAnimCount = 0
                                    touchDragging = false
                                    activeTouchRootRef = null
                                }
                            }

                            PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                                val nextPowerSave = runCatching {
                                    app.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
                                }.getOrDefault(false)
                                val changed: Boolean
                                synchronized(settingsLock) {
                                    powerSaveMode = nextPowerSave
                                    val nextEnabled = ContourHighlightMath.isEffectiveContourEnabled(
                                        settingEnabled = settingEnabled,
                                        disableInPowerSave = disableInPowerSave,
                                        powerSaveMode = powerSaveMode,
                                    )
                                    changed = nextEnabled != enabled
                                    enabled = nextEnabled
                                }
                                if (changed) {
                                    onMain { applyEnabledStateTransition() }
                                }
                            }
                        }
                    }
                },
                IntentFilter().apply {
                    addAction(Intent.ACTION_USER_UNLOCKED)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                },
                null,
                main,
                ContextCompat.RECEIVER_EXPORTED,
            )
        } catch (t: Throwable) {
            initialized.set(false)
            Log.w(TAG, "receiver registration failed", t)
            return
        }

        worker.execute {
            runCatching {
                ToolsSettings.cachedSnapshot(app)?.let {
                    updateSettings(it, persist = false, fromCache = true)
                }
            }.onFailure { Log.w(TAG, "cached tools settings unavailable", it) }
        }
        loadSettings(app, 0)
    }

    private fun loadSettings(context: Context, attempt: Int) {
        worker.execute {
            val result = runCatching {
                checkNotNull(
                    context.contentResolver.call(
                        Uri.parse("content://${BridgeSettings.CONFIG_AUTHORITY}"),
                        ToolsSettings.SNAPSHOT_METHOD,
                        null,
                        null,
                    ),
                ).also { updateSettings(it, persist = true, fromCache = false) }
            }
            if (result.isFailure && attempt < RETRY_DELAYS_MS.size) {
                main.postDelayed({ loadSettings(context, attempt + 1) }, RETRY_DELAYS_MS[attempt])
            } else if (result.isFailure) {
                Log.w(TAG, "contour tools snapshot failed", result.exceptionOrNull())
            }
        }
    }

    private fun updateSettings(snapshot: Bundle?, persist: Boolean, fromCache: Boolean) {
        if (snapshot == null || (
                !snapshot.containsKey(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT) &&
                    !snapshot.containsKey(ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT_STYLE) &&
                    !snapshot.containsKey(ToolsSettings.REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE) &&
                    !snapshot.containsKey(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP)
            )
        ) {
            return
        }
        val nextRevision = snapshot.getLong(ToolsSettings.REVISION, -1L)
        if (nextRevision < 0L) return
        val enabledChanged: Boolean
        val styleChanged: Boolean
        synchronized(settingsLock) {
            if (!LockscreenMusicAppPolicy.acceptRevision(
                    revision,
                    nextRevision,
                    revisionFromCache,
                    fromCache,
                )
            ) {
                return
            }
            revision = nextRevision
            revisionFromCache = fromCache
            val nextSettingEnabled = snapshot.getBoolean(
                ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT,
                ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT,
            )
            val nextDisableInPowerSave = snapshot.getBoolean(
                ToolsSettings.REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,
                ToolsSettings.DEFAULT_REALTIME_CONTOUR_DISABLE_IN_POWER_SAVE,
            )
            val nextEffectiveEnabled = ContourHighlightMath.isEffectiveContourEnabled(
                settingEnabled = nextSettingEnabled,
                disableInPowerSave = nextDisableInPowerSave,
                powerSaveMode = powerSaveMode,
            )
            val nextStyle = ToolsSettings.normalizeContourHighlightStyle(
                snapshot.getInt(
                    ToolsSettings.REALTIME_CONTOUR_HIGHLIGHT_STYLE,
                    ToolsSettings.DEFAULT_REALTIME_CONTOUR_HIGHLIGHT_STYLE,
                ),
            )
            enabledChanged = nextEffectiveEnabled != enabled
            styleChanged = nextStyle != contourStyle
            settingEnabled = nextSettingEnabled
            disableInPowerSave = nextDisableInPowerSave
            enabled = nextEffectiveEnabled
            contourStyle = nextStyle
        }
        if (persist) {
            appContext?.let { ctx -> worker.execute { ToolsSettings.applySnapshot(ctx, snapshot) } }
        }
        if (enabledChanged) {
            onMain { applyEnabledStateTransition() }
        } else if (styleChanged) {
            Log.i(TAG, "style changed to $contourStyle (enabled=$enabled)")
            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                onMain { refreshAllTargets(forcePush = true) }
            }
        }
    }

    private fun applyEnabledStateTransition() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val sCount: Int
        val dCount: Int
        val cCount: Int
        val eCount: Int
        val mCount: Int
        synchronized(trackingLock) {
            sCount = trackedShaders.size
            dCount = trackedDrawables.size
            cCount = candidateDrawables.size
            eCount = trackedEffectViews.size + trackedEffectNodes.size
            mCount = trackedMaterialViews.size
        }
        Log.i(
            TAG,
            "state enabled=$enabled style=$contourStyle shaders=$sCount drawables=$dCount candidates=$cCount effects=$eCount matViews=$mCount",
        )
        notifyMaterialStateManagerStrokeChanged()
        val nowMs = SystemClock.uptimeMillis()
        if (enabled) {
            motionModel.reset()
            currentParams = ContourHighlightMath.defaultGlobalLightParams()
            frozenParams = currentParams
            resumeBlending = false
            resumeBlendElapsedSec = 0.0f
            lastActiveTargetMs = nowMs
            lastViewGeometryHashes.clear()
            activeAnimators.clear()
            trackedDynamicAnimTokens.clear()
            trackedDynamicAnimCount = 0
            stationaryTracker.reset()
            touchDragging = false
            activeTouchRootRef = null
            val enableDeferMs = SystemAnimationTimingResolver.resolveSurfaceAppearDelayMs(appContext, null)
            animationGate.reset(nowMs, enableDeferMs)
            synchronized(sensorLock) { hasRawSample = false }
            promoteCandidateDrawables()
            applyEngineBEnableState(true)
            refreshAllTargets(forcePush = true)
            if (interactive) {
                onDeferringStateEnteredMain(nowMs, wasLive = false)
            }
        } else {
            stopSensor()
            animationGate.reset(nowMs)
            lastViewGeometryHashes.clear()
            activeAnimators.clear()
            trackedDynamicAnimTokens.clear()
            trackedDynamicAnimCount = 0
            touchDragging = false
            activeTouchRootRef = null
            applyEngineBEnableState(false)
            refreshAllTargets(forcePush = true)
        }
    }

    private fun installMaterialStateAndShadowEdgeHooks(module: XposedModule, classLoader: ClassLoader) {
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.coui.appcompat.shadowedge.COUIShadowEdgeDrawable",
        )
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.oplus.posteffect.drawable.BaseDrawable",
        )
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.oplus.posteffect.drawable.a",
        )
        runCatching {
            val stateMgrClass = classLoader.loadClass("com.coui.appcompat.COUIMaterialStateManager")
            for (method in stateMgrClass.declaredMethods) {
                val params = method.parameterTypes
                if (params.size == 3 &&
                    params[0] == Context::class.java &&
                    params[1] == Int::class.javaPrimitiveType &&
                    params[2] == Boolean::class.javaPrimitiveType
                ) {
                    method.isAccessible = true
                    module.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            if (!enabled) return@intercept chain.proceed()
                            val prev = inMaterialStateQuery.get() == true
                            inMaterialStateQuery.set(true)
                            try {
                                chain.proceed()
                            } finally {
                                inMaterialStateQuery.set(prev)
                            }
                        }
                }
            }
        }.onFailure { Log.d(TAG, "COUIMaterialStateManager hook unavailable: ${it.message}") }
        runCatching {
            for (method in ContentResolver::class.java.declaredMethods) {
                if (method.name == "registerContentObserver" &&
                    method.parameterCount >= 3 &&
                    method.parameterTypes[0] == Uri::class.java &&
                    method.parameterTypes[2] == ContentObserver::class.java
                ) {
                    method.isAccessible = true
                    module.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val uri = chain.getArg(0) as? Uri
                            val observer = chain.getArg(2) as? ContentObserver
                            if (uri?.lastPathSegment == "system_material_stroke_enable" &&
                                observer != null
                            ) {
                                synchronized(trackingLock) {
                                    trackedStrokeObservers[observer] = true
                                }
                            }
                            chain.proceed()
                        }
                }
            }
        }.onFailure { Log.d(TAG, "ContentResolver stroke observer hook unavailable: ${it.message}") }
    }

    private fun notifyMaterialStateManagerStrokeChanged() {
        val strokeUri = Settings.System.getUriFor("system_material_stroke_enable")
        val observers = LinkedHashSet<ContentObserver>()
        val loader = hookedClassLoaderRef?.get()
        if (loader != null) {
            runCatching {
                val stateMgrClass = loader.loadClass("com.coui.appcompat.COUIMaterialStateManager")
                for (field in stateMgrClass.declaredFields) {
                    if (!java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                    if (!ContentObserver::class.java.isAssignableFrom(field.type)) continue
                    field.isAccessible = true
                    (field.get(null) as? ContentObserver)?.let { observers.add(it) }
                }
            }
        }
        synchronized(trackingLock) {
            observers.addAll(trackedStrokeObservers.keys)
        }
        for (observer in observers) {
            runCatching { observer.onChange(false, strokeUri) }
        }
    }

    private fun installSystemUiDrawableHooks(module: XposedModule, classLoader: ClassLoader) {
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.oplus.posteffect.drawable.BaseDrawable",
        )
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.oplus.systemui.qs.base.widget.LightStyleStrokeDrawable",
        )
        runCatching {
            val proxyClass = classLoader.loadClass(
                "com.oplus.systemui.qs.base.widget.strokeshader.StrokeShaderProxy",
            )
            proxyClass.declaredMethods.firstOrNull { it.name == "drawShader" }?.let { method ->
                method.isAccessible = true
                module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (!enabled) return@intercept chain.proceed()
                        val self = chain.thisObject
                        if (self != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            runCatching { onColorOsDrawableOrProxyDraw(self) }
                        }
                        chain.proceed()
                    }
            }
        }.onFailure { Log.w(TAG, "StrokeShaderProxy hook skipped", it) }

        runCatching {
            val strokeLayerClass = classLoader.loadClass(
                "com.oplus.systemui.notification.lockscreen.capsule.stroke.StrokeLayer",
            )
            for (method in strokeLayerClass.declaredMethods) {
                if (method.name == "draw" &&
                    method.parameterCount >= 1 &&
                    method.parameterTypes[0] == Canvas::class.java
                ) {
                    method.isAccessible = true
                    module.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            if (!enabled) return@intercept chain.proceed()
                            val self = chain.thisObject
                            if (self != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                runCatching { onColorOsDrawableOrProxyDraw(self) }
                            }
                            chain.proceed()
                        }
                }
            }
        }.onFailure { Log.d(TAG, "capsule StrokeLayer hook skipped: ${it.message}") }

        runCatching {
            val strokeViewClass = classLoader.loadClass(
                "com.oplus.systemui.notification.lockscreen.capsule.stroke.StrokeView",
            )
            strokeViewClass.declaredMethods.firstOrNull {
                it.name == "onDraw" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Canvas::class.java
            }?.let { method ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Api33Bridge.installViewDrawContextMethod(module, method)
                }
            }
        }.onFailure { Log.d(TAG, "capsule StrokeView#onDraw hook skipped: ${it.message}") }

        runCatching {
            val autoBlurClass = classLoader.loadClass(
                "com.oplusos.systemui.common.blurability.drawable.AutoBlurDrawable",
            )
            val drawMethod = autoBlurClass.getDeclaredMethod("draw", Canvas::class.java).apply {
                isAccessible = true
            }
            module.hook(drawMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val res = chain.proceed()
                    val self = chain.thisObject as? Drawable
                    val canvas = chain.getArg(0) as? Canvas
                    if (self != null &&
                        canvas != null &&
                        enabled &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        self.javaClass.name == "com.oplusos.systemui.common.blurability.drawable.AutoBlurDrawable"
                    ) {
                        runCatching { onPlainAutoBlurDrawableDraw(self, canvas) }
                    }
                    res
                }
        }.onFailure { Log.d(TAG, "AutoBlurDrawable hook skipped: ${it.message}") }

        runCatching {
            val transitionsClass = classLoader.loadClass("com.android.wm.shell.transition.Transitions")
            var finishHookCount = 0
            for (method in transitionsClass.declaredMethods) {
                when {
                    method.name == "onFinish" && method.parameterCount >= 1 -> {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                if (!enabled) return@intercept chain.proceed()
                                val token = extractShellTransitionToken(chain.getArg(0))
                                if (token != null) {
                                    onMain {
                                        val nowMs = SystemClock.uptimeMillis()
                                        animationGate.onSystemTransitionEnd(
                                            tokenId = token,
                                            nowMs = nowMs,
                                            postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                        )
                                        onTransitionEndUpdatedMain(nowMs)
                                    }
                                }
                                chain.proceed()
                            }
                        finishHookCount++
                    }

                    method.name == "onAbort" && method.parameterCount >= 1 -> {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                if (!enabled) return@intercept chain.proceed()
                                val token = extractShellTransitionToken(chain.getArg(0))
                                if (token != null) {
                                    onMain {
                                        val nowMs = SystemClock.uptimeMillis()
                                        animationGate.onSystemTransitionAborted(
                                            tokenId = token,
                                            nowMs = nowMs,
                                            postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                        )
                                        onTransitionEndUpdatedMain(nowMs)
                                    }
                                }
                                chain.proceed()
                            }
                    }

                    method.name == "onMerged" && method.parameterCount >= 2 -> {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                if (!enabled || !interactive) return@intercept chain.proceed()
                                val playingToken = extractShellTransitionToken(chain.getArg(0))
                                val mergedToken = extractShellTransitionToken(chain.getArg(1))
                                if (playingToken != null && mergedToken != null) {
                                    onMain {
                                        val nowMs = SystemClock.uptimeMillis()
                                        val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                        animationGate.onSystemTransitionMerged(
                                            playingTokenId = playingToken,
                                            mergedTokenId = mergedToken,
                                            nowMs = nowMs,
                                            postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                        )
                                        onDeferringStateEnteredMain(nowMs, wasLive)
                                    }
                                }
                                chain.proceed()
                            }
                    }
                }
            }
            shellOnFinishHooked = finishHookCount > 0

            var playHookCount = 0
            for (method in transitionsClass.declaredMethods) {
                if (method.name == "playTransition") {
                    method.isAccessible = true
                    val hasArg0 = method.parameterCount >= 1
                    module.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            if (enabled && interactive) {
                                val arg0 = if (hasArg0) chain.getArg(0) else null
                                val token = if (shellOnFinishHooked) {
                                    extractShellTransitionToken(arg0)
                                } else {
                                    null
                                }
                                onMain {
                                    val nowMs = SystemClock.uptimeMillis()
                                    val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                    if (token != null) {
                                        animationGate.onSystemTransitionBegin(
                                            tokenId = token,
                                            nowMs = nowMs,
                                            postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                        )
                                    } else {
                                        val delayMs = SystemAnimationTimingResolver.resolveWindowTransitionDelayMs(
                                            context = appContext,
                                            rootView = null,
                                            preferActivityTransition = true,
                                        )
                                        animationGate.onWindowTransition(nowMs, delayMs)
                                    }
                                    onDeferringStateEnteredMain(nowMs, wasLive)
                                }
                            }
                            chain.proceed()
                        }
                    playHookCount++
                }
            }
            if (playHookCount > 0 || finishHookCount > 0) {
                Log.i(TAG, "hooked wm shell Transitions (play=$playHookCount, finish=$finishHookCount)")
            }
        }.onFailure { Log.d(TAG, "WM Shell Transitions hook skipped: ${it.message}") }
    }

    private fun installTransitionAnimationHooks(module: XposedModule, classLoader: ClassLoader) {
        runCatching {
            val ijmClass = classLoader.loadClass("com.android.internal.jank.InteractionJankMonitor")
            for (method in ijmClass.declaredMethods) {
                val params = method.parameterTypes
                when (method.name) {
                    "begin" -> when {
                        params.size == 2 &&
                            View::class.java.isAssignableFrom(params[0]) &&
                            params[1] == Int::class.javaPrimitiveType -> {
                            method.isAccessible = true
                            module.hook(method)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept { chain ->
                                    val token = chain.getArg(1) as? Int ?: DEFAULT_CUJ_TOKEN
                                    if (enabled && interactive) {
                                        onMain {
                                            val nowMs = SystemClock.uptimeMillis()
                                            val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                            animationGate.onSystemTransitionBegin(
                                                tokenId = token,
                                                nowMs = nowMs,
                                                postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                            )
                                            onDeferringStateEnteredMain(nowMs, wasLive)
                                        }
                                    }
                                    chain.proceed()
                                }
                        }

                        params.size == 1 && params[0].name.endsWith("Configuration") -> {
                            method.isAccessible = true
                            module.hook(method)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept { chain ->
                                    val token = extractJankConfigCujType(chain.getArg(0))
                                    if (enabled && interactive) {
                                        onMain {
                                            val nowMs = SystemClock.uptimeMillis()
                                            val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                            animationGate.onSystemTransitionBegin(
                                                tokenId = token,
                                                nowMs = nowMs,
                                                postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                            )
                                            onDeferringStateEnteredMain(nowMs, wasLive)
                                        }
                                    }
                                    chain.proceed()
                                }
                        }
                    }

                    "end" -> if (params.size == 1 && params[0] == Int::class.javaPrimitiveType) {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                val token = chain.getArg(0) as? Int ?: DEFAULT_CUJ_TOKEN
                                onMain {
                                    val nowMs = SystemClock.uptimeMillis()
                                    animationGate.onSystemTransitionEnd(
                                        tokenId = token,
                                        nowMs = nowMs,
                                        postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                    )
                                    onTransitionEndUpdatedMain(nowMs)
                                }
                                chain.proceed()
                            }
                    }

                    "cancel" -> if (params.isNotEmpty() && params[0] == Int::class.javaPrimitiveType) {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                val token = chain.getArg(0) as? Int ?: DEFAULT_CUJ_TOKEN
                                onMain {
                                    val nowMs = SystemClock.uptimeMillis()
                                    animationGate.onSystemTransitionEnd(
                                        tokenId = token,
                                        nowMs = nowMs,
                                        postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                    )
                                    onTransitionEndUpdatedMain(nowMs)
                                }
                                chain.proceed()
                            }
                    }
                }
            }
        }.onFailure { Log.d(TAG, "InteractionJankMonitor hook skipped: ${it.message}") }

        runCatching {
            val dispatchFocus = View::class.java.declaredMethods.firstOrNull { m ->
                m.name == "dispatchWindowFocusChanged" &&
                    m.parameterCount == 1 &&
                    m.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }?.apply { isAccessible = true }
            if (dispatchFocus != null) {
                module.hook(dispatchFocus)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val v = chain.thisObject as? View
                        val hasFocus = chain.getArg(0) as? Boolean ?: false
                        if (hasFocus && v != null && v.parent !is View && enabled && interactive) {
                            onMain {
                                val nowMs = SystemClock.uptimeMillis()
                                val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                val delayMs = SystemAnimationTimingResolver.resolveWindowTransitionDelayMs(
                                    context = v.context,
                                    rootView = v,
                                    preferActivityTransition = true,
                                )
                                animationGate.onWindowTransition(nowMs, delayMs)
                                onDeferringStateEnteredMain(nowMs, wasLive)
                            }
                        }
                        chain.proceed()
                    }
            }
        }.onFailure { Log.d(TAG, "View#dispatchWindowFocusChanged hook skipped: ${it.message}") }

        runCatching {
            val startMethod = ObjectAnimator::class.java.declaredMethods.firstOrNull {
                it.name == "start" && it.parameterCount == 0
            }?.apply { isAccessible = true }
            if (startMethod != null) {
                module.hook(startMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val res = chain.proceed()
                        if (enabled && interactive) {
                            val oa = chain.thisObject as? ObjectAnimator
                            if (oa != null && oa.repeatCount != ValueAnimator.INFINITE) {
                                val totalDur = oa.totalDuration
                                if (totalDur > 0L &&
                                    totalDur != Animator.DURATION_INFINITE &&
                                    totalDur <= ContourAnimationGate.MAX_RESOLVED_DELAY_MS
                                ) {
                                    val animTarget = oa.target
                                    val scale = SystemAnimationTimingResolver.animatorScale(appContext)
                                    val actualMs = ContourAnimationGate.scaleDuration(totalDur, scale)
                                    if (actualMs > 0L) {
                                        onMain {
                                            if (enabled && interactive && isRelevantAnimationTarget(animTarget)) {
                                                val nowMs = SystemClock.uptimeMillis()
                                                val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                                recordActiveAnimatorMain(oa, nowMs + actualMs)
                                                onDeferringStateEnteredMain(nowMs, wasLive)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        res
                    }
            }
        }.onFailure { Log.d(TAG, "ObjectAnimator#start hook skipped: ${it.message}") }

        runCatching {
            val setStartMethod = AnimatorSet::class.java.declaredMethods.firstOrNull {
                it.name == "start" && it.parameterCount == 0
            }?.apply { isAccessible = true }
            if (setStartMethod != null) {
                module.hook(setStartMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val res = chain.proceed()
                        if (enabled && interactive) {
                            val animSet = chain.thisObject as? AnimatorSet
                            if (animSet != null) {
                                val totalDur = animSet.totalDuration
                                if (totalDur > 0L &&
                                    totalDur != Animator.DURATION_INFINITE &&
                                    totalDur <= ContourAnimationGate.MAX_RESOLVED_DELAY_MS
                                ) {
                                    val scale = SystemAnimationTimingResolver.animatorScale(appContext)
                                    val actualMs = ContourAnimationGate.scaleDuration(totalDur, scale)
                                    if (actualMs > 0L) {
                                        onMain {
                                            if (enabled && interactive && isRelevantAnimatorSet(animSet)) {
                                                val nowMs = SystemClock.uptimeMillis()
                                                val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                                recordActiveAnimatorMain(animSet, nowMs + actualMs)
                                                onDeferringStateEnteredMain(nowMs, wasLive)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        res
                    }
            }
        }.onFailure { Log.d(TAG, "AnimatorSet#start hook skipped: ${it.message}") }

        runCatching {
            val startMethod = ViewPropertyAnimator::class.java.declaredMethods.firstOrNull {
                it.name == "start" && it.parameterCount == 0
            }?.apply { isAccessible = true }
            if (startMethod != null) {
                module.hook(startMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val res = chain.proceed()
                        if (enabled && interactive) {
                            val vpa = chain.thisObject as? ViewPropertyAnimator
                            val view = vpa?.let { resolveVpaTargetView(it) }
                            if (vpa != null && view != null) {
                                onMain {
                                    if (enabled && interactive && isRelevantAnimationTarget(view)) {
                                        val rawMs = vpa.startDelay.coerceAtLeast(0L) +
                                            vpa.duration.coerceAtLeast(0L)
                                        val actualMs = ContourAnimationGate.scaleDuration(
                                            rawDurationMs = rawMs,
                                            scale = SystemAnimationTimingResolver.animatorScale(view.context),
                                        )
                                        if (actualMs > 0L) {
                                            val nowMs = SystemClock.uptimeMillis()
                                            val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                            animationGate.onTimedAnimation(nowMs, actualMs)
                                            onDeferringStateEnteredMain(nowMs, wasLive)
                                        }
                                    }
                                }
                            }
                        }
                        res
                    }
            }
        }.onFailure { Log.d(TAG, "ViewPropertyAnimator#start hook skipped: ${it.message}") }

        val rootTouchHooked = runCatching {
            val dispatchPointer = View::class.java.declaredMethods.firstOrNull {
                it.name == "dispatchPointerEvent" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == MotionEvent::class.java
            } ?: return@runCatching false
            dispatchPointer.isAccessible = true
            module.hook(dispatchPointer)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (enabled &&
                        interactive &&
                        Thread.currentThread() === mainThread &&
                        (lastViewGeometryHashes.isNotEmpty() || touchDragging)
                    ) {
                        val v = chain.thisObject as? View
                        val ev = chain.getArg(0) as? MotionEvent
                        if (v != null && ev != null && isRelevantRootTouchEvent(ev) && v.parent !is View) {
                            handleRootTouchEventMain(v, ev)
                        }
                    }
                    chain.proceed()
                }
            true
        }.getOrDefault(false)

        if (!rootTouchHooked) {
            runCatching {
                val dispatchTouch = ViewGroup::class.java.getDeclaredMethod(
                    "dispatchTouchEvent",
                    MotionEvent::class.java,
                ).apply { isAccessible = true }
                module.hook(dispatchTouch)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (enabled &&
                            interactive &&
                            Thread.currentThread() === mainThread &&
                            (lastViewGeometryHashes.isNotEmpty() || touchDragging)
                        ) {
                            val v = chain.thisObject as? View
                            val ev = chain.getArg(0) as? MotionEvent
                            if (v != null && ev != null && isRelevantRootTouchEvent(ev) && v.parent !is View) {
                                handleRootTouchEventMain(v, ev)
                            }
                        }
                        chain.proceed()
                    }
            }.onFailure { Log.d(TAG, "ViewGroup#dispatchTouchEvent hook skipped: ${it.message}") }
        }
    }

    private fun installAppClassLoaderAnimationHooks(module: XposedModule, classLoader: ClassLoader) {
        synchronized(trackingLock) {
            if (hookedDynamicAnimClassLoaders.containsKey(classLoader)) return
            hookedDynamicAnimClassLoaders[classLoader] = true
        }
        hookDynamicAnimationClass(
            module = module,
            classLoader = classLoader,
            className = "com.coui.appcompat.animation.dynamicanimation.COUIDynamicAnimation",
        )
        hookDynamicAnimationClass(
            module = module,
            classLoader = classLoader,
            className = "androidx.dynamicanimation.animation.DynamicAnimation",
        )
    }

    private fun hookDynamicAnimationClass(
        module: XposedModule,
        classLoader: ClassLoader,
        className: String,
    ) {
        val clazz = runCatching { classLoader.loadClass(className) }.getOrNull() ?: return
        if (hookedDynamicAnimClasses.putIfAbsent(clazz, true) != null) return
        val allowObfuscated = currentPackageName == "com.coloros.assistantscreen"
        val springClass = if (
            allowObfuscated &&
            className == "com.coui.appcompat.animation.dynamicanimation.COUIDynamicAnimation"
        ) {
            runCatching {
                classLoader.loadClass(
                    "com.coui.appcompat.animation.dynamicanimation.COUISpringAnimation",
                )
            }.getOrNull()
        } else {
            null
        }
        val resolved = ContourDynamicAnimationContract.resolve(
            baseClass = clazz,
            springClass = springClass,
            allowAssistantScreenObfuscated = allowObfuscated,
        ) ?: return

        var hookedAny = false
        for (startMethod in resolved.startMethods) {
            if (hookedDynamicAnimMethods.putIfAbsent(startMethod, true) != null) continue
            runCatching {
                module.hook(startMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val res = chain.proceed()
                        if (enabled && interactive) {
                            val self = chain.thisObject
                            val isRunning = resolved.runningField?.let {
                                runCatching { it.getBoolean(self) }.getOrDefault(true)
                            } ?: true
                            if (self != null && isRunning) {
                                val animTarget = runCatching {
                                    resolved.targetField.get(self)
                                }.getOrNull()
                                if (Thread.currentThread() === mainThread) {
                                    handleDynamicAnimStartMain(self, animTarget)
                                } else {
                                    main.post { handleDynamicAnimStartMain(self, animTarget) }
                                }
                            }
                        }
                        res
                    }
                hookedAny = true
            }
        }
        val endMethod = resolved.endMethod
        if (endMethod != null && hookedDynamicAnimMethods.putIfAbsent(endMethod, true) == null) {
            runCatching {
                module.hook(endMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val self = chain.thisObject
                        if (self != null && trackedDynamicAnimCount > 0) {
                            if (Thread.currentThread() === mainThread) {
                                handleDynamicAnimEndMain(self)
                            } else {
                                main.post { handleDynamicAnimEndMain(self) }
                            }
                        }
                        chain.proceed()
                    }
                hookedAny = true
            }
        }
        if (hookedAny) {
            Log.i(TAG, "hooked dynamic animation ${clazz.name} layout=${resolved.layout}")
        }
    }

    private fun handleDynamicAnimStartMain(self: Any, animTarget: Any?) {
        if (!enabled || !interactive || !isRelevantDynamicAnimTarget(animTarget)) return
        var token = trackedDynamicAnimTokens[self]
        if (token == null) {
            nextDynamicAnimTokenSeq = (nextDynamicAnimTokenSeq + 1) and 0x0FFFFFFF
            token = DYNAMIC_ANIM_TOKEN_BASE or nextDynamicAnimTokenSeq
            trackedDynamicAnimTokens[self] = token
            trackedDynamicAnimCount = trackedDynamicAnimTokens.size
        }
        val nowMs = SystemClock.uptimeMillis()
        val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
        animationGate.onSystemTransitionBegin(
            tokenId = token,
            nowMs = nowMs,
            postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
        )
        onDeferringStateEnteredMain(nowMs, wasLive)
    }

    private fun handleDynamicAnimEndMain(self: Any) {
        val token = trackedDynamicAnimTokens.remove(self) ?: return
        trackedDynamicAnimCount = trackedDynamicAnimTokens.size
        val nowMs = SystemClock.uptimeMillis()
        animationGate.onSystemTransitionEnd(
            tokenId = token,
            nowMs = nowMs,
            postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
        )
        onTransitionEndUpdatedMain(nowMs)
    }

    private fun isRelevantRootTouchEvent(ev: MotionEvent): Boolean {
        if (!ev.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return false
        return when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_MOVE,
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> true
            else -> false
        }
    }

    private fun handleRootTouchEventMain(root: View, ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeTouchRootRef = WeakReference(root)
                touchDownX = ev.rawX
                touchDownY = ev.rawY
                touchDragging = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (activeTouchRootRef?.get() !== root) {
                    activeTouchRootRef = WeakReference(root)
                    touchDownX = ev.rawX
                    touchDownY = ev.rawY
                    touchDragging = false
                    return
                }
                if (!touchDragging) {
                    val dx = ev.rawX - touchDownX
                    val dy = ev.rawY - touchDownY
                    val slopPx = currentDisplayDensity() * 10.0f
                    if (dx * dx + dy * dy <= slopPx * slopPx) return
                    touchDragging = true
                }
                val nowMs = SystemClock.uptimeMillis()
                if (nowMs - lastTouchDeferMs < 32L) return
                lastTouchDeferMs = nowMs
                val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                val settleMs = SystemAnimationTimingResolver.resolveMotionSettleDelayMs(appContext)
                animationGate.onActiveTouchDrag(nowMs, settleMs)
                onDeferringStateEnteredMain(nowMs, wasLive)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeTouchRootRef = null
                if (touchDragging) {
                    touchDragging = false
                    val nowMs = SystemClock.uptimeMillis()
                    lastTouchDeferMs = nowMs
                    val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                    val settleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext)
                        .coerceAtLeast(64L)
                    animationGate.onActiveTouchDrag(nowMs, settleMs)
                    onDeferringStateEnteredMain(nowMs, wasLive)
                }
            }
        }
    }

    private fun isRelevantAnimatorSet(set: AnimatorSet): Boolean {
        val children = set.childAnimations
        val limit = minOf(children.size, 16)
        for (i in 0 until limit) {
            val child = children[i]
            if (child is ObjectAnimator && isRelevantAnimationTarget(child.target)) {
                return true
            }
            if (child is AnimatorSet) {
                val sub = child.childAnimations
                val subLimit = minOf(sub.size, 8)
                for (j in 0 until subLimit) {
                    val subChild = sub[j]
                    if (subChild is ObjectAnimator && isRelevantAnimationTarget(subChild.target)) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun isRelevantDynamicAnimTarget(target: Any?): Boolean {
        if (target == null) return false
        if (target is View || target is Drawable) {
            return isRelevantAnimationTarget(target)
        }
        return lastViewGeometryHashes.isNotEmpty() && (
            currentPackageName == "com.android.systemui" ||
                currentPackageName == "com.android.launcher" ||
                currentPackageName == "com.coloros.smartsidebar" ||
                currentPackageName == "com.coloros.assistantscreen"
            )
    }

    private fun isRelevantAnimationTarget(target: Any?): Boolean {
        if (target is View) {
            if (target.parent !is View) return true
            if (lastViewGeometryHashes.isNotEmpty()) {
                if (lastViewGeometryHashes.containsKey(target)) return true
                for (trackedView in lastViewGeometryHashes.keys) {
                    var cur: View? = trackedView
                    var hops = 0
                    while (cur != null && hops < VIEW_CHAIN_MAX_DEPTH) {
                        if (cur === target) return true
                        cur = cur.parent as? View
                        hops++
                    }
                }
            }
            return synchronized(trackingLock) {
                trackedMaterialViews.containsKey(target) ||
                    trackedEffectViews.containsKey(target) ||
                    autoBlurOwnerViews.containsKey(target) ||
                    engineAActiveViews.containsKey(target)
            }
        }
        if (target != null) {
            return synchronized(trackingLock) {
                trackedDrawables.containsKey(target) ||
                    candidateDrawables.containsKey(target) ||
                    autoBlurRimHelpers.containsKey(target)
            }
        }
        return false
    }

    private fun recordActiveAnimatorMain(animator: Animator, expectedEndMs: Long) {
        if (activeAnimators.size >= MAX_ACTIVE_ANIMATORS) {
            val nowMs = SystemClock.uptimeMillis()
            val iter = activeAnimators.iterator()
            while (iter.hasNext()) {
                val rec = iter.next()
                val existing = rec.animatorRef.get()
                if (existing == null || !existing.isStarted || nowMs >= rec.expectedEndMs) {
                    iter.remove()
                }
            }
            if (activeAnimators.size >= MAX_ACTIVE_ANIMATORS) {
                activeAnimators.removeAt(0)
            }
        }
        activeAnimators.add(ActiveAnimatorRecord(WeakReference(animator), expectedEndMs))
    }

    private fun resolveVpaTargetView(vpa: ViewPropertyAnimator): View? {
        if (!vpaViewFieldLookupDone) {
            vpaViewField = ViewPropertyAnimator::class.java.declaredFields.firstOrNull { field ->
                View::class.java.isAssignableFrom(field.type)
            }?.apply { isAccessible = true }
            vpaViewFieldLookupDone = true
        }
        return runCatching { vpaViewField?.get(vpa) as? View }.getOrNull()
    }

    private fun extractShellTransitionToken(obj: Any?): Int? {
        if (obj == null) return null
        if (obj is IBinder) {
            return System.identityHashCode(obj) or 0x40000000
        }
        if (!shellTransitionBinderLookupDone) {
            shellTransitionBinderField = generateSequence<Class<*>>(obj.javaClass) { it.superclass }
                .takeWhile { it != Any::class.java }
                .flatMap { it.declaredFields.asSequence() }
                .firstOrNull { field -> IBinder::class.java.isAssignableFrom(field.type) }
                ?.apply { isAccessible = true }
            shellTransitionBinderLookupDone = true
        }
        val binder = runCatching { shellTransitionBinderField?.get(obj) as? IBinder }.getOrNull()
        return binder?.let { System.identityHashCode(it) or 0x40000000 }
    }

    private fun extractJankConfigCujType(config: Any?): Int {
        if (config == null) return DEFAULT_CUJ_TOKEN
        if (!jankConfigLookupDone) {
            val clazz = config.javaClass
            jankConfigCujMethod = clazz.methods.firstOrNull {
                it.name == "getCujType" && it.parameterCount == 0
            }?.apply { isAccessible = true }
            jankConfigCujField = generateSequence<Class<*>>(clazz) { it.superclass }
                .takeWhile { it != Any::class.java }
                .mapNotNull { c ->
                    runCatching { c.getDeclaredField("mCujType").apply { isAccessible = true } }.getOrNull()
                }
                .firstOrNull()
            jankConfigLookupDone = true
        }
        val fromMethod = runCatching { jankConfigCujMethod?.invoke(config) as? Int }.getOrNull()
        if (fromMethod != null) return fromMethod
        val fromField = runCatching { jankConfigCujField?.getInt(config) }.getOrNull()
        return fromField ?: DEFAULT_CUJ_TOKEN
    }

    private fun installLauncherDrawableHooks(module: XposedModule, classLoader: ClassLoader) {
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectDrawable",
        )
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.android.launcher3.uioverrides.states.blurdrawable.LayerBlurDrawable",
        )
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.android.launcher3.uioverrides.states.blurdrawable.GradientDrawableWrapper",
        )
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.oplus.posteffect.drawable.BaseDrawable",
        )
        hookDrawableDrawMethod(
            module,
            classLoader,
            "com.oplus.posteffect.drawable.a",
        )
        runCatching {
            val stateMgrClass = classLoader.loadClass("com.android.launcher3.statemanager.StateManager")
            val isInTransitionMethod = runCatching {
                stateMgrClass.getDeclaredMethod("isInTransition").apply { isAccessible = true }
            }.getOrNull()
            for (method in stateMgrClass.declaredMethods) {
                when (method.name) {
                    "onStateTransitionStart" -> {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                if (enabled && interactive) {
                                    onMain {
                                        val nowMs = SystemClock.uptimeMillis()
                                        val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                        animationGate.onSystemTransitionBegin(
                                            tokenId = LAUNCHER_STATE_TRANSITION_TOKEN,
                                            nowMs = nowMs,
                                            postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                        )
                                        onDeferringStateEnteredMain(nowMs, wasLive)
                                    }
                                }
                                chain.proceed()
                            }
                    }

                    "setCurrentUserControlledAnimation" -> if (method.parameterCount == 1) {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                val ctrl = chain.getArg(0)
                                val mgr = chain.thisObject
                                if (enabled && interactive) {
                                    onMain {
                                        val nowMs = SystemClock.uptimeMillis()
                                        if (ctrl != null) {
                                            val wasLive = animationGate.currentState() == ContourAnimationGate.State.LIVE
                                            animationGate.onSystemTransitionBegin(
                                                tokenId = LAUNCHER_STATE_TRANSITION_TOKEN,
                                                nowMs = nowMs,
                                                postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                            )
                                            onDeferringStateEnteredMain(nowMs, wasLive)
                                        } else {
                                            val stillTransitioning = runCatching {
                                                mgr != null && (isInTransitionMethod?.invoke(mgr) as? Boolean) == true
                                            }.getOrDefault(false)
                                            if (!stillTransitioning) {
                                                animationGate.onSystemTransitionEnd(
                                                    tokenId = LAUNCHER_STATE_TRANSITION_TOKEN,
                                                    nowMs = nowMs,
                                                    postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                                )
                                                onTransitionEndUpdatedMain(nowMs)
                                            }
                                        }
                                    }
                                }
                                chain.proceed()
                            }
                    }

                    "onStateTransitionEnd", "onStateTransitionCanceled", "cancelAnimation" -> {
                        method.isAccessible = true
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept { chain ->
                                onMain {
                                    val nowMs = SystemClock.uptimeMillis()
                                    animationGate.onSystemTransitionEnd(
                                        tokenId = LAUNCHER_STATE_TRANSITION_TOKEN,
                                        nowMs = nowMs,
                                        postEndSettleMs = SystemAnimationTimingResolver.resolvePostEndSettleDelayMs(appContext),
                                    )
                                    onTransitionEndUpdatedMain(nowMs)
                                }
                                chain.proceed()
                            }
                    }
                }
            }
        }.onFailure { Log.d(TAG, "Launcher StateManager hook skipped: ${it.message}") }
    }

    private fun ensureDynamicDrawHook(clazz: Class<*>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val name = clazz.name
        if (name.startsWith("android.graphics.drawable.") || name.startsWith("androidx.")) return
        if (hookedDrawableClasses.putIfAbsent(clazz, true) != null) return
        val module = cachedModule ?: return
        var cur: Class<*>? = clazz
        while (cur != null && cur != Drawable::class.java && cur != Any::class.java) {
            val targetClass = cur
            if (targetClass.name.startsWith("android.graphics.drawable.")) break
            val drawMethod = runCatching {
                targetClass.getDeclaredMethod("draw", Canvas::class.java).apply { isAccessible = true }
            }.getOrNull()
            if (drawMethod != null) {
                runCatching { installDrawIntercept(module, drawMethod) }
                break
            }
            cur = targetClass.superclass
        }
    }

    private fun hookDrawableDrawMethod(
        module: XposedModule,
        classLoader: ClassLoader,
        className: String,
    ) {
        runCatching {
            val clazz = classLoader.loadClass(className)
            if (hookedDrawableClasses.putIfAbsent(clazz, true) != null) return
            val drawMethod = clazz.getDeclaredMethod("draw", Canvas::class.java).apply {
                isAccessible = true
            }
            installDrawIntercept(module, drawMethod)
        }.onFailure { Log.d(TAG, "hook $className#draw unavailable: ${it.message}") }
    }

    private fun installDrawIntercept(module: XposedModule, drawMethod: Method) {
        if (hookedDrawMethods.putIfAbsent(drawMethod, true) != null) return
        module.hook(drawMethod)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain ->
                if (!enabled) return@intercept chain.proceed()
                val target = chain.thisObject
                if (target != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching { onColorOsDrawableOrProxyDraw(target) }
                }
                chain.proceed()
            }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun scheduleCandidatePromotionIfNeeded(shouldPromote: Boolean) {
        if (shouldPromote && promotePosted.compareAndSet(false, true)) {
            main.post {
                promotePosted.set(false)
                if (enabled && hasTrackedShaders) {
                    promoteCandidateDrawables()
                }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun promoteCandidateDrawables() {
        if (!hasTrackedShaders) return
        val gen = shaderRegistryGeneration
        val candidates = ArrayList<Any>()
        synchronized(trackingLock) {
            if (candidateDrawables.isNotEmpty()) {
                candidates.addAll(candidateDrawables.keys)
            }
            if (negativeDrawables.isNotEmpty()) {
                for ((target, negGen) in negativeDrawables.entries) {
                    if (negGen < gen) {
                        candidates.add(target)
                    }
                }
            }
        }
        for (i in 0 until candidates.size) {
            val target = candidates[i]
            val hasFields = target is RuntimeShader ||
                target is Paint ||
                target is RenderEffect ||
                getCandidateShaderFieldsCached(target.javaClass).isNotEmpty()
            if (!hasFields) {
                synchronized(trackingLock) {
                    candidateDrawables.remove(target)
                    candidateOwnerViews.remove(target)
                    negativeDrawables.remove(target)
                }
                continue
            }
            val shader = resolveShaderFromObject(target, depth = 0)
            if (shader == null) {
                synchronized(trackingLock) {
                    candidateDrawables.remove(target)
                    negativeDrawables[target] = gen
                }
                continue
            }
            if (target is Drawable) {
                ensureDynamicDrawHook(target.javaClass)
            }
            val dirtyField = resolveDirtyFieldCached(target.javaClass)
            val explicitView = resolveOwnerView(target) ?: synchronized(trackingLock) {
                candidateOwnerViews[target]?.get()
            }
            val nowMs = SystemClock.uptimeMillis()
            val entry = TrackedDrawable(
                targetRef = WeakReference(target),
                shaderRef = WeakReference(shader),
                contentDirtyField = dirtyField,
                explicitViewRef = explicitView?.let { WeakReference(it) },
                lastSeenMs = nowMs,
            )
            synchronized(trackingLock) {
                negativeDrawables.remove(target)
                candidateDrawables.remove(target)
                candidateOwnerViews.remove(target)
                trackedDrawables[target] = entry
                if (explicitView != null) {
                    recordShaderOwnerViewLocked(shader, explicitView, nowMs)
                }
            }
            if (enabled) {
                lastActiveTargetMs = nowMs
            }
            Api33Bridge.pushUniforms(shader, currentParams, enabled)
            if (enabled && !animationGate.isDeferred()) {
                dirtyField?.let { field -> runCatching { field.setBoolean(target, true) } }
                resolveProxyDrawable(target)?.let { d -> runCatching { d.invalidateSelf() } }
                explicitView?.takeIf { isTrulyVisibleCached(it) }?.invalidate()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun onColorOsDrawableOrProxyDraw(target: Any) {
        val nowMs = SystemClock.uptimeMillis()
        val drawingView = if (Thread.currentThread() === mainThread) currentDrawingView else null

        val existing = synchronized(trackingLock) { trackedDrawables[target] }
        if (existing != null) {
            val prevSeenMs = existing.lastSeenMs
            existing.lastSeenMs = nowMs
            if (enabled) {
                lastActiveTargetMs = nowMs
            }
            var shader = existing.shaderRef?.get()
            if (shader == null && enabled && hasTrackedShaders) {
                resolveShaderFromObject(target, depth = 0)?.let { resolved ->
                    existing.shaderRef = WeakReference(resolved)
                    shader = resolved
                }
            }
            if (drawingView != null) {
                if (existing.explicitViewRef?.get() == null) {
                    existing.explicitViewRef = WeakReference(drawingView)
                }
                shader?.let { activeShader ->
                    synchronized(trackingLock) {
                        recordShaderOwnerViewLocked(activeShader, drawingView, nowMs)
                    }
                }
            }
            if (enabled && interactive && !loopScheduled && !timerWakeScheduled) {
                if (!stationaryTracker.isSleeping() || (nowMs - prevSeenMs > IDLE_ACTIVE_WINDOW_MS)) {
                    wakeForNewSurfaceMain()
                }
            }
            return
        }

        val targetClass = target.javaClass
        if (target !is RuntimeShader &&
            target !is Paint &&
            target !is RenderEffect &&
            getCandidateShaderFieldsCached(targetClass).isEmpty()
        ) {
            return
        }

        if (!enabled || !hasTrackedShaders) {
            synchronized(trackingLock) {
                candidateDrawables[target] = nowMs
                if (drawingView != null) {
                    candidateOwnerViews[target] = WeakReference(drawingView)
                }
            }
            return
        }

        val gen = shaderRegistryGeneration
        val isNegativeCurrent = synchronized(trackingLock) { negativeDrawables[target] == gen }
        if (isNegativeCurrent) return

        val shader = resolveShaderFromObject(target, depth = 0)
        if (shader == null) {
            synchronized(trackingLock) {
                negativeDrawables[target] = gen
                candidateDrawables.remove(target)
                if (drawingView != null) {
                    candidateOwnerViews[target] = WeakReference(drawingView)
                }
            }
            return
        }
        val dirtyField = resolveDirtyFieldCached(targetClass)
        val explicitView = resolveOwnerView(target) ?: drawingView ?: synchronized(trackingLock) {
            candidateOwnerViews[target]?.get()
        }
        val entry = TrackedDrawable(
            targetRef = WeakReference(target),
            shaderRef = WeakReference(shader),
            contentDirtyField = dirtyField,
            explicitViewRef = explicitView?.let { WeakReference(it) },
            lastSeenMs = nowMs,
        )
        synchronized(trackingLock) {
            negativeDrawables.remove(target)
            candidateDrawables.remove(target)
            candidateOwnerViews.remove(target)
            trackedDrawables[target] = entry
            if (explicitView != null) {
                recordShaderOwnerViewLocked(shader, explicitView, nowMs)
            }
        }
        lastActiveTargetMs = nowMs
        Api33Bridge.pushUniforms(shader, currentParams, enabled)
        if (enabled && interactive) {
            wakeForNewSurfaceMain()
        }
    }

    private fun recordShaderOwnerViewLocked(shader: Any, view: View, nowMs: Long) {
        val map = shaderOwnerViews[shader]
            ?: WeakHashMap<View, Boolean>().also { shaderOwnerViews[shader] = it }
        map[view] = true
        engineAActiveViews[view] = nowMs
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun onPlainAutoBlurDrawableDraw(drawable: Drawable, canvas: Canvas) {
        if (!enabled || !canvas.isHardwareAccelerated) return
        val b = drawable.bounds
        val w = b.width()
        val h = b.height()
        if (w <= 16 || h <= 16) return
        val proxyGetter = autoBlurProxyMethod ?: runCatching {
            drawable.javaClass.getMethod("getViewBlurProxy").apply {
                isAccessible = true
                autoBlurProxyMethod = this
            }
        }.getOrNull() ?: return
        val proxy = proxyGetter.invoke(drawable) ?: return
        val enabledField = blurProxyBlurEnabledField ?: runCatching {
            proxy.javaClass.getField("blurEnabled").apply {
                isAccessible = true
                blurProxyBlurEnabledField = this
            }
        }.getOrNull()
        if (enabledField != null && !enabledField.getBoolean(proxy)) return
        val configGetter = blurProxyConfigMethod ?: runCatching {
            proxy.javaClass.getMethod("getBlurConfig").apply {
                isAccessible = true
                blurProxyConfigMethod = this
            }
        }.getOrNull() ?: return
        val config = configGetter.invoke(proxy) ?: return
        val isFullScreen = run {
            val field = blurConfigFullScreenField ?: runCatching {
                config.javaClass.getField("isFullScreen").apply {
                    isAccessible = true
                    blurConfigFullScreenField = this
                }
            }.getOrNull()
            if (field != null) {
                field.getBoolean(config)
            } else {
                val getter = blurConfigFullScreenMethod ?: runCatching {
                    config.javaClass.getMethod("isFullScreen").apply {
                        isAccessible = true
                        blurConfigFullScreenMethod = this
                    }
                }.getOrNull()
                (getter?.invoke(config) as? Boolean) == true
            }
        }
        if (isFullScreen) return
        val cornerGetter = blurConfigCornerMethod ?: runCatching {
            config.javaClass.getMethod("getCornerRadius").apply {
                isAccessible = true
                blurConfigCornerMethod = this
            }
        }.getOrNull() ?: return
        val cornerRadius = (cornerGetter.invoke(config) as? Float) ?: 0.0f
        if (cornerRadius <= 1.0f) return
        val weightGetter = blurConfigWeightMethod ?: runCatching {
            config.javaClass.getMethod("getRadiusWeight").apply {
                isAccessible = true
                blurConfigWeightMethod = this
            }
        }.getOrNull()
        val radiusWeight = (weightGetter?.invoke(config) as? Float) ?: 1.0f

        val viewGetter = blurProxyViewMethod ?: runCatching {
            proxy.javaClass.getMethod("getView").apply {
                isAccessible = true
                blurProxyViewMethod = this
            }
        }.getOrNull()
        val ownerView = (viewGetter?.invoke(proxy) as? View)
            ?: findViewFromDrawableCallback(drawable)
            ?: (if (Looper.myLooper() === Looper.getMainLooper()) currentDrawingView else null)
            ?: return
        if (!isTrulyVisibleCached(ownerView) || ownerView.alpha <= 0.05f) return
        if (ownerView.javaClass.name.contains("NotificationBackgroundView")) return

        val dm = ownerView.resources.displayMetrics
        if (w >= dm.widthPixels - 8 && h >= dm.heightPixels - 8) return

        val nowMs = SystemClock.uptimeMillis()
        synchronized(trackingLock) {
            val engineATime = engineAActiveViews[ownerView]
            if (engineATime != null && nowMs - engineATime <= 2_500L) return
            val mv = trackedMaterialViews[ownerView]
            if (mv != null && isMaterialOverlayNeeded(mv)) return
            autoBlurOwnerViews[ownerView] = nowMs
        }

        val helper = synchronized(trackingLock) {
            autoBlurRimHelpers[drawable] ?: Api33Bridge.createAutoBlurRimHelper().also {
                autoBlurRimHelpers[drawable] = it
            }
        }
        helper.draw(canvas, b, ownerView, cornerRadius, radiusWeight)
        lastActiveTargetMs = nowMs
        if (interactive && !loopScheduled && !timerWakeScheduled && !stationaryTracker.isSleeping()) {
            wakeForNewSurfaceMain()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun getCandidateShaderFieldsCached(clazz: Class<*>): Array<WeakReference<Field>> {
        synchronized(trackingLock) {
            val cached = classShaderFieldsCache[clazz]
            if (cached != null) {
                var valid = true
                for (ref in cached) {
                    if (ref.get() == null) {
                        valid = false
                        break
                    }
                }
                if (valid) return cached
            }
        }
        val fields = ArrayList<WeakReference<Field>>()
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java) {
            for (field in cur.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                val fieldType = field.type
                if (fieldType.isPrimitive ||
                    fieldType == String::class.java ||
                    field.name == "this$0" ||
                    fieldType.isArray ||
                    fieldType.isEnum ||
                    fieldType == Rect::class.java ||
                    fieldType == RectF::class.java ||
                    fieldType == Matrix::class.java ||
                    fieldType == ColorFilter::class.java ||
                    fieldType == Path::class.java ||
                    fieldType == Region::class.java
                ) {
                    continue
                }
                if (Context::class.java.isAssignableFrom(fieldType) ||
                    View::class.java.isAssignableFrom(fieldType) ||
                    Handler::class.java.isAssignableFrom(fieldType) ||
                    Drawable.Callback::class.java.isAssignableFrom(fieldType)
                ) {
                    continue
                }
                val typeName = fieldType.name
                val interesting = fieldType == RuntimeShader::class.java ||
                    fieldType == Paint::class.java ||
                    fieldType == Shader::class.java ||
                    fieldType == RenderEffect::class.java ||
                    typeName.startsWith("com.oplus.posteffect") ||
                    typeName.startsWith("com.oplus.systemui") ||
                    typeName.startsWith("com.coui.") ||
                    typeName.startsWith("com.android.launcher") ||
                    typeName.contains("Stroke", ignoreCase = true) ||
                    typeName.contains("Shader", ignoreCase = true) ||
                    typeName.contains("RenderEffect", ignoreCase = true) ||
                    typeName.contains("Blur", ignoreCase = true) ||
                    (
                        !typeName.startsWith("java.") &&
                            !typeName.startsWith("kotlin.") &&
                            !typeName.startsWith("android.") &&
                            !typeName.startsWith("androidx.") &&
                            !fieldType.isInterface &&
                            fieldType.simpleName.length <= 4
                    )
                if (!interesting) continue
                if (runCatching { field.isAccessible = true }.isFailure) continue
                fields.add(WeakReference(field))
            }
            cur = cur.superclass
        }
        val result = if (fields.isEmpty()) NO_SHADER_FIELDS else fields.toTypedArray()
        synchronized(trackingLock) {
            classShaderFieldsCache[clazz] = result
        }
        return result
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun resolveShaderFromObject(obj: Any?, depth: Int): RuntimeShader? {
        if (!hasTrackedShaders || obj == null || depth > 4) return null
        if (obj is RuntimeShader) {
            val isTracked = synchronized(trackingLock) { trackedShaders.containsKey(obj) }
            return if (isTracked) obj else null
        }
        if (obj is Paint) {
            val candidate = synchronized(trackingLock) { trackedPaints[obj]?.get() } as? RuntimeShader
            if (candidate != null) return candidate
            val pShader = obj.shader
            if (pShader is RuntimeShader) {
                val isTracked = synchronized(trackingLock) { trackedShaders.containsKey(pShader) }
                if (isTracked) return pShader
            }
            return null
        }
        if (obj is RenderEffect) {
            val candidate = synchronized(trackingLock) {
                trackedEffects[obj]?.shaderRef?.get()
            } as? RuntimeShader
            if (candidate != null) return candidate
        }

        val clazz = obj.javaClass
        // Fast cached field path for known ColorOS wrappers (`drawableShader`, `strokeShader`, `shader`, `v`, etc.)
        val cachedShaderField = resolveCachedField(shaderFieldCache, clazz)
        if (cachedShaderField != null) {
            val value = runCatching { cachedShaderField.get(obj) }.getOrNull()
            if (value is RuntimeShader) {
                val isTracked = synchronized(trackingLock) { trackedShaders.containsKey(value) }
                if (isTracked) return value
            }
        }
        val cachedDelegateField = resolveCachedField(delegateFieldCache, clazz)
        if (cachedDelegateField != null) {
            val nested = runCatching { cachedDelegateField.get(obj) }.getOrNull()
            resolveShaderFromObject(nested, depth + 1)?.let { return it }
        }

        if (depth >= 4) return null
        val candidateFields = getCandidateShaderFieldsCached(clazz)
        for (ref in candidateFields) {
            val field = ref.get() ?: continue
            val value = runCatching { field.get(obj) }.getOrNull() ?: continue
            if (value is RuntimeShader) {
                val isTracked = synchronized(trackingLock) { trackedShaders.containsKey(value) }
                if (isTracked) {
                    synchronized(trackingLock) { shaderFieldCache[clazz] = WeakReference(field) }
                    return value
                }
            } else {
                val nested = resolveShaderFromObject(value, depth + 1)
                if (nested != null) {
                    synchronized(trackingLock) { delegateFieldCache[clazz] = WeakReference(field) }
                    return nested
                }
            }
        }
        return null
    }

    private fun resolveProxyDrawable(target: Any): Drawable? {
        if (target is Drawable) return target
        val field = resolveFieldCached(offerDrawableFieldCache, target.javaClass, "offerDrawable") ?: return null
        val fn = runCatching { field.get(target) }.getOrNull() ?: return null
        val invoke = offerDrawableInvokeMethod ?: runCatching {
            fn.javaClass.getMethod("invoke").apply {
                isAccessible = true
                offerDrawableInvokeMethod = this
            }
        }.getOrNull() ?: return null
        return runCatching { invoke.invoke(fn) as? Drawable }.getOrNull()
    }

    private fun resolveOwnerView(target: Any): View? {
        if (target is View) return target
        resolveProxyDrawable(target)?.let { drawable ->
            findViewFromDrawableCallback(drawable)?.let { return it }
        }
        val clazz = target.javaClass
        val method = synchronized(trackingLock) { ownerViewMethodCache[clazz]?.get() }
            ?: runCatching {
                (clazz.methods.firstOrNull {
                    (it.name == "getWindowOwnerView" || it.name == "getView") &&
                        it.parameterTypes.isEmpty() &&
                        View::class.java.isAssignableFrom(it.returnType)
                })?.apply {
                    isAccessible = true
                    synchronized(trackingLock) { ownerViewMethodCache[clazz] = WeakReference(this) }
                }
            }.getOrNull()
        if (method != null) {
            runCatching { method.invoke(target) as? View }.getOrNull()?.let { return it }
        }
        val viewField = resolveFieldCached(ownerViewFieldCache, clazz, "view")
        if (viewField != null) {
            runCatching { viewField.get(target) as? View }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun resolveDirtyFieldCached(clazz: Class<*>): Field? {
        synchronized(trackingLock) {
            if (contentDirtyFieldCache.containsKey(clazz)) return contentDirtyFieldCache[clazz]?.get()
        }
        var found: Field? = null
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java && found == null) {
            val targetClass = cur
            found = runCatching {
                targetClass.getDeclaredField("contentDirty").apply { isAccessible = true }
            }.getOrNull()
            if (found == null && targetClass.name == "com.oplus.posteffect.drawable.a") {
                found = runCatching {
                    targetClass.getDeclaredField("v").takeIf {
                        it.type == Boolean::class.javaPrimitiveType
                    }?.apply { isAccessible = true }
                }.getOrNull()
            }
            if (found == null && targetClass.name == "com.oplus.posteffect.drawable.BaseDrawable") {
                val hasObfuscatedPostEffectLayout = runCatching {
                    targetClass.getDeclaredField("k").type == RenderNode::class.java &&
                        targetClass.getDeclaredField("W").type.name == "com.oplus.posteffect.agsl.DrawableShader"
                }.getOrDefault(false)
                if (hasObfuscatedPostEffectLayout) {
                    found = runCatching {
                        targetClass.getDeclaredField("F").takeIf {
                            it.type == Boolean::class.javaPrimitiveType
                        }?.apply { isAccessible = true }
                    }.getOrNull()
                }
            }
            // UXDesign 17.0.21 BaseDrawable (e: RenderNode, N: blur-only i8.a RuntimeShader) only uses
            // field y to gate OUT_SCREEN h(), whereas UXDesign contour glow draws via COUIShadowEdgeDrawable.
            cur = targetClass.superclass
        }
        synchronized(trackingLock) { contentDirtyFieldCache[clazz] = found?.let { WeakReference(it) } }
        return found
    }

    private fun findViewFromDrawableCallback(drawable: Drawable): View? {
        var cb: Any? = drawable.callback
        var hops = 0
        while (cb != null && hops < 5) {
            if (cb is View) return cb
            cb = (cb as? Drawable)?.callback
            hops++
        }
        return null
    }

    private fun resolveCachedField(
        cache: WeakHashMap<Class<*>, WeakReference<Field>?>,
        clazz: Class<*>,
    ): Field? = synchronized(trackingLock) { cache[clazz]?.get() }

    private fun resolveFieldCached(
        cache: WeakHashMap<Class<*>, WeakReference<Field>?>,
        clazz: Class<*>,
        fieldName: String,
    ): Field? {
        synchronized(trackingLock) {
            if (cache.containsKey(clazz)) return cache[clazz]?.get()
        }
        var found: Field? = null
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java && found == null) {
            val targetClass = cur
            found = runCatching {
                targetClass.getDeclaredField(fieldName).apply { isAccessible = true }
            }.getOrNull()
            cur = targetClass.superclass
        }
        synchronized(trackingLock) { cache[clazz] = found?.let { WeakReference(it) } }
        return found
    }

    // ==================== Engine B: OplusMaterialUtil / RenderNode ====================

    private fun installEngineBFrameworkHooks(module: XposedModule, classLoader: ClassLoader) {
        val renderNodeClass = RenderNode::class.java
        renderNodeSetEdgeMethod = runCatching {
            renderNodeClass.getDeclaredMethod(
                "setOplusMaterialEdgeParams",
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
            ).apply { isAccessible = true }
        }.getOrNull()

        renderNodeSetCornerMethod = runCatching {
            renderNodeClass.getDeclaredMethod(
                "setOplusMaterialCornerParams",
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
            ).apply { isAccessible = true }
        }.getOrNull()

        renderNodeSetShadowMethod = runCatching {
            renderNodeClass.getDeclaredMethod(
                "setOplusMaterialShadowParams",
                Int::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
            ).apply { isAccessible = true }
        }.getOrNull()

        viewWrapperMethod = runCatching {
            View::class.java.getMethod("getViewWrapper").apply { isAccessible = true }
        }.getOrNull()

        renderNodeSetEdgeMethod?.let { setEdge ->
            runCatching {
                module.hook(setEdge)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (internalEdgeCall.get() == true ||
                            !ContourHighlightMath.shouldInterceptContourRuntime(enabled, hasTrackedMaterialTargets)
                        ) {
                            return@intercept chain.proceed()
                        }
                        val node = chain.thisObject as? RenderNode ?: return@intercept chain.proceed()
                        val type = chain.getArg(0) as? Int ?: 0
                        val width = chain.getArg(1) as? Float ?: 0.0f
                        val alpha = chain.getArg(2) as? Float ?: 0.0f
                        val angle = chain.getArg(3) as? Float ?: 0.0f

                        var suppressedHere = false
                        var boundView: View? = null
                        synchronized(trackingLock) {
                            val record = trackedMaterialNodes[node]
                                ?: TrackedMaterialNode(WeakReference(node)).also {
                                    trackedMaterialNodes[node] = it
                                    hasTrackedMaterialTargets = true
                                }
                            record.edgeType = type
                            record.lineWidth = width
                            record.lineAlpha = alpha
                            record.lineAngle = angle
                            suppressedHere = enabled && type != 0 && alpha > 0.0f
                            record.suppressed = suppressedHere
                            boundView = nodeToView[node]?.get()
                        }
                        boundView?.let { v ->
                            onMain { syncMaterialViewOverlay(v) }
                        }
                        if (suppressedHere) {
                            internalEdgeCall.set(true)
                            try {
                                chain.proceed(arrayOf<Any>(0, 0.0f, 0.0f, 0.0f))
                            } finally {
                                internalEdgeCall.set(false)
                            }
                        } else {
                            chain.proceed()
                        }
                    }
            }.onFailure { Log.w(TAG, "RenderNode#setOplusMaterialEdgeParams hook failed", it) }
        }

        renderNodeSetCornerMethod?.let { setCorner ->
            runCatching {
                module.hook(setCorner)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (internalCornerCall.get() != true &&
                            ContourHighlightMath.shouldInterceptContourRuntime(enabled, hasTrackedMaterialTargets)
                        ) {
                            val node = chain.thisObject as? RenderNode
                            if (node != null) {
                                val cornerType = chain.getArg(0) as? Int ?: 0
                                val radius = if (cornerType != 0) (chain.getArg(1) as? Float ?: 0.0f) else 0.0f
                                val weight = if (cornerType != 0) (chain.getArg(2) as? Float ?: 0.0f) else 0.0f
                                var boundView: View? = null
                                synchronized(trackingLock) {
                                    val record = trackedMaterialNodes[node]
                                        ?: TrackedMaterialNode(WeakReference(node)).also {
                                            trackedMaterialNodes[node] = it
                                            hasTrackedMaterialTargets = true
                                        }
                                    record.cornerRadius = radius
                                    record.cornerWeight = weight
                                    boundView = nodeToView[node]?.get()
                                }
                                boundView?.let { v ->
                                    onMain { updateTrackedViewCorners(v, radius, weight) }
                                }
                            }
                        }
                        chain.proceed()
                    }
            }.onFailure { Log.w(TAG, "RenderNode#setOplusMaterialCornerParams hook failed", it) }
        }

        renderNodeSetShadowMethod?.let { setShadow ->
            runCatching {
                module.hook(setShadow)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (internalShadowCall.get() == true ||
                            !ContourHighlightMath.shouldInterceptContourRuntime(enabled, hasTrackedMaterialTargets)
                        ) {
                            return@intercept chain.proceed()
                        }
                        val node = chain.thisObject as? RenderNode ?: return@intercept chain.proceed()
                        val type = chain.getArg(0) as? Int ?: 0
                        val fadeWidthScale = chain.getArg(1) as? Float ?: 0.0f
                        val fadeInAlpha = chain.getArg(2) as? Float ?: 0.0f
                        val fadeOutAlpha = chain.getArg(3) as? Float ?: 0.0f

                        var suppressedHere = false
                        var boundView: View? = null
                        synchronized(trackingLock) {
                            val record = trackedMaterialNodes[node]
                                ?: TrackedMaterialNode(WeakReference(node)).also {
                                    trackedMaterialNodes[node] = it
                                    hasTrackedMaterialTargets = true
                                }
                            record.shadowType = type
                            record.shadowFadeWidthScale = fadeWidthScale
                            record.shadowFadeInAlpha = fadeInAlpha
                            record.shadowFadeOutAlpha = fadeOutAlpha
                            suppressedHere = enabled && type != 0 && fadeInAlpha > 0.0f
                            record.shadowSuppressed = suppressedHere
                            boundView = nodeToView[node]?.get()
                        }
                        boundView?.let { v ->
                            onMain { syncMaterialViewOverlay(v) }
                        }
                        if (suppressedHere) {
                            internalShadowCall.set(true)
                            try {
                                if (fadeOutAlpha > 0.0f) {
                                    chain.proceed(arrayOf<Any>(type, fadeWidthScale, 0.0f, fadeOutAlpha))
                                } else {
                                    chain.proceed(arrayOf<Any>(0, 0.0f, 0.0f, 0.0f))
                                }
                            } finally {
                                internalShadowCall.set(false)
                            }
                        } else {
                            chain.proceed()
                        }
                    }
            }.onFailure { Log.w(TAG, "RenderNode#setOplusMaterialShadowParams hook failed", it) }
        }

        runCatching {
            val utilClass = classLoader.loadClass("com.oplus.view.material.OplusMaterialUtil")
            val edgeParamsClass = classLoader.loadClass("com.oplus.view.material.OplusMaterialEdgeParams")
            val cornerParamsClass = classLoader.loadClass("com.oplus.view.material.OplusMaterialCornerParams")
            val baseParamsClass = classLoader.loadClass("com.oplus.view.material.OplusMaterialBaseParams")
            val shadowParamsClass = runCatching {
                classLoader.loadClass("com.oplus.view.material.OplusMaterialShadowParams")
            }.getOrNull()

            edgeTypeMethod = edgeParamsClass.getMethod("getType").apply { isAccessible = true }
            edgeWidthMethod = edgeParamsClass.getMethod("getLineWidth").apply { isAccessible = true }
            edgeAlphaMethod = edgeParamsClass.getMethod("getLineAlpha").apply { isAccessible = true }
            edgeAngleMethod = edgeParamsClass.getMethod("getLineAngle").apply { isAccessible = true }
            cornerRadiusMethod = cornerParamsClass.getMethod("getRadius").apply { isAccessible = true }
            cornerWeightMethod = cornerParamsClass.getMethod("getWeight").apply { isAccessible = true }
            baseInnerBoundsMethod = baseParamsClass.getMethod("getInnerBounds").apply { isAccessible = true }
            if (shadowParamsClass != null) {
                shadowTypeMethod = runCatching {
                    shadowParamsClass.getMethod("getType").apply { isAccessible = true }
                }.getOrNull()
                shadowFadeWidthScaleMethod = runCatching {
                    shadowParamsClass.getMethod("getFadeWidthScale").apply { isAccessible = true }
                }.getOrNull()
                shadowFadeInAlphaMethod = runCatching {
                    shadowParamsClass.getMethod("getFadeInAlpha").apply { isAccessible = true }
                }.getOrNull()
                shadowFadeOutAlphaMethod = runCatching {
                    shadowParamsClass.getMethod("getFadeOutAlpha").apply { isAccessible = true }
                }.getOrNull()
            }

            utilClass.getMethod("setEdgeParams", View::class.java, edgeParamsClass).let { method ->
                module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val view = chain.getArg(0) as? View
                        val paramsObj = chain.getArg(1)
                        val result = chain.proceed()
                        if (view != null &&
                            ContourHighlightMath.shouldInterceptContourRuntime(enabled, hasTrackedMaterialTargets)
                        ) {
                            runCatching { onMaterialUtilSetEdgeParams(view, paramsObj) }
                        }
                        result
                    }
            }

            utilClass.getMethod("setCornerParams", View::class.java, cornerParamsClass).let { method ->
                module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val view = chain.getArg(0) as? View
                        val cornerObj = chain.getArg(1)
                        val result = chain.proceed()
                        if (view != null &&
                            ContourHighlightMath.shouldInterceptContourRuntime(enabled, hasTrackedMaterialTargets)
                        ) {
                            val r = if (cornerObj != null) {
                                runCatching { cornerRadiusMethod?.invoke(cornerObj) as? Float }.getOrNull() ?: 0.0f
                            } else 0.0f
                            val w = if (cornerObj != null) {
                                runCatching { cornerWeightMethod?.invoke(cornerObj) as? Float }.getOrNull() ?: 0.0f
                            } else 0.0f
                            runCatching { updateTrackedViewCorners(view, r, w) }
                        }
                        result
                    }
            }

            utilClass.getMethod("setBaseParams", View::class.java, baseParamsClass).let { method ->
                module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val view = chain.getArg(0) as? View
                        val baseObj = chain.getArg(1)
                        val result = chain.proceed()
                        if (view != null &&
                            ContourHighlightMath.shouldInterceptContourRuntime(enabled, hasTrackedMaterialTargets)
                        ) {
                            val inner = if (baseObj != null) {
                                runCatching { baseInnerBoundsMethod?.invoke(baseObj) as? Rect }.getOrNull()
                            } else null
                            runCatching { updateTrackedViewInnerBounds(view, inner) }
                        }
                        result
                    }
            }

            if (shadowParamsClass != null) {
                utilClass.getMethod("setShadowParams", View::class.java, shadowParamsClass).let { method ->
                    module.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val view = chain.getArg(0) as? View
                            val shadowObj = chain.getArg(1)
                            val result = chain.proceed()
                            if (view != null &&
                                ContourHighlightMath.shouldInterceptContourRuntime(enabled, hasTrackedMaterialTargets)
                            ) {
                                runCatching { onMaterialUtilSetShadowParams(view, shadowObj) }
                            }
                            result
                        }
                }
            }
        }.onFailure { Log.w(TAG, "OplusMaterialUtil hooks unavailable: ${it.message}") }

        runCatching {
            for (method in Settings.System::class.java.declaredMethods) {
                if ((method.name == "getInt" || method.name == "getIntForUser") &&
                    method.parameterCount >= 2 &&
                    method.parameterTypes[1] == String::class.java
                ) {
                    method.isAccessible = true
                    module.hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            if (enabled &&
                                chain.getArg(1) == "system_material_stroke_enable" &&
                                (currentPackageName != "com.android.settings" || inMaterialStateQuery.get() == true)
                            ) {
                                1
                            } else {
                                chain.proceed()
                            }
                        }
                }
            }
        }.onFailure { Log.w(TAG, "Settings.System stroke override hook failed: ${it.message}") }
    }

    private fun resolveViewRenderNode(view: View): RenderNode? = runCatching {
        val wrapper = viewWrapperMethod?.invoke(view) ?: return null
        val getter = wrapperRenderNodeMethod ?: wrapper.javaClass.getMethod("getRenderNode").apply {
            isAccessible = true
            wrapperRenderNodeMethod = this
        }
        getter.invoke(wrapper) as? RenderNode
    }.getOrNull()

    private fun isMaterialEdgeActive(tracked: TrackedMaterialView): Boolean =
        tracked.edgeType != 0 && tracked.lineAlpha > 0.0f

    private fun isMaterialShadowActive(tracked: TrackedMaterialView): Boolean =
        tracked.shadowType != 0 && tracked.shadowFadeInAlpha > 0.0f

    private fun isMaterialOverlayNeeded(tracked: TrackedMaterialView): Boolean =
        isMaterialEdgeActive(tracked) || isMaterialShadowActive(tracked)

    private fun getOrCreateTrackedView(view: View): TrackedMaterialView {
        val node = resolveViewRenderNode(view)
        return synchronized(trackingLock) {
            val tracked = trackedMaterialViews[view]
                ?: TrackedMaterialView(WeakReference(view)).also {
                    trackedMaterialViews[view] = it
                    hasTrackedMaterialTargets = true
                }
            if (node != null) {
                tracked.nodeRef = WeakReference(node)
                nodeToView[node] = WeakReference(view)
                trackedMaterialNodes[node]?.let { nodeRecord ->
                    if (tracked.cornerRadius == 0.0f && tracked.cornerWeight == 0.0f) {
                        tracked.cornerRadius = nodeRecord.cornerRadius
                        tracked.cornerWeight = nodeRecord.cornerWeight
                    }
                    if (tracked.shadowType == 0 && nodeRecord.shadowType != 0) {
                        tracked.shadowType = nodeRecord.shadowType
                        tracked.shadowFadeWidthScale = nodeRecord.shadowFadeWidthScale
                        tracked.shadowFadeInAlpha = nodeRecord.shadowFadeInAlpha
                        tracked.shadowFadeOutAlpha = nodeRecord.shadowFadeOutAlpha
                    }
                }
            }
            tracked
        }
    }

    private fun onMaterialUtilSetShadowParams(view: View, shadowParams: Any?) {
        val type = if (shadowParams != null) {
            runCatching { shadowTypeMethod?.invoke(shadowParams) as? Int }.getOrNull() ?: 0
        } else 0
        val fadeWidthScale = if (shadowParams != null) {
            runCatching { shadowFadeWidthScaleMethod?.invoke(shadowParams) as? Float }.getOrNull() ?: 0.0f
        } else 0.0f
        val fadeInAlpha = if (shadowParams != null) {
            runCatching { shadowFadeInAlphaMethod?.invoke(shadowParams) as? Float }.getOrNull() ?: 0.0f
        } else 0.0f
        val fadeOutAlpha = if (shadowParams != null) {
            runCatching { shadowFadeOutAlphaMethod?.invoke(shadowParams) as? Float }.getOrNull() ?: 0.0f
        } else 0.0f

        val tracked = getOrCreateTrackedView(view)
        synchronized(trackingLock) {
            tracked.shadowType = type
            tracked.shadowFadeWidthScale = fadeWidthScale
            tracked.shadowFadeInAlpha = fadeInAlpha
            tracked.shadowFadeOutAlpha = fadeOutAlpha
        }
        syncMaterialViewOverlay(view)
    }

    private fun onMaterialUtilSetEdgeParams(view: View, edgeParams: Any?) {
        val type = if (edgeParams != null) {
            runCatching { edgeTypeMethod?.invoke(edgeParams) as? Int }.getOrNull() ?: 0
        } else 0
        val width = if (edgeParams != null) {
            runCatching { edgeWidthMethod?.invoke(edgeParams) as? Float }.getOrNull() ?: 0.0f
        } else 0.0f
        val alpha = if (edgeParams != null) {
            runCatching { edgeAlphaMethod?.invoke(edgeParams) as? Float }.getOrNull() ?: 0.0f
        } else 0.0f
        val angle = if (edgeParams != null) {
            runCatching { edgeAngleMethod?.invoke(edgeParams) as? Float }.getOrNull() ?: 0.0f
        } else 0.0f

        val tracked = getOrCreateTrackedView(view)
        synchronized(trackingLock) {
            tracked.edgeType = type
            tracked.lineWidth = width
            tracked.lineAlpha = alpha
            tracked.lineAngle = angle
        }
        syncMaterialViewOverlay(view)
    }

    private fun updateTrackedViewCorners(view: View, radius: Float, weight: Float) {
        val tracked = if (radius > 0.0f || weight > 0.0f) {
            getOrCreateTrackedView(view)
        } else {
            synchronized(trackingLock) { trackedMaterialViews[view] } ?: return
        }
        tracked.cornerRadius = radius
        tracked.cornerWeight = weight
        tracked.overlayDrawable?.invalidateSelf()
    }

    private fun updateTrackedViewInnerBounds(view: View, innerBounds: Rect?) {
        val tracked = if (innerBounds != null) {
            getOrCreateTrackedView(view)
        } else {
            synchronized(trackingLock) { trackedMaterialViews[view] } ?: return
        }
        tracked.innerBounds = innerBounds?.let { Rect(it) }
        tracked.overlayDrawable?.let { syncOverlayBounds(view, tracked, it) }
    }

    private fun syncMaterialViewOverlay(view: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val engineAOwnsView = synchronized(trackingLock) {
            val t = engineAActiveViews[view]
            t != null && (SystemClock.uptimeMillis() - t <= 2_500L)
        }
        val tracked = synchronized(trackingLock) { trackedMaterialViews[view] } ?: return
        val shouldShow = !engineAOwnsView && enabled && isMaterialOverlayNeeded(tracked)
        if (shouldShow) {
            if (tracked.attachListener == null) {
                val attachListener = object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        if (enabled && isMaterialOverlayNeeded(tracked)) {
                            syncMaterialViewOverlay(v)
                        }
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        removeMaterialViewOverlay(v, tracked, removeAttachListener = false)
                        if (Thread.currentThread() === mainThread) {
                            lastViewGeometryHashes.remove(v)
                            if (lastCanvasView === v) {
                                lastCanvasView = null
                            }
                        }
                    }
                }
                tracked.attachListener = attachListener
                view.addOnAttachStateChangeListener(attachListener)
            }
            if (!view.isAttachedToWindow) {
                return
            }
            val drawable = tracked.overlayDrawable ?: Api33Bridge.createOverlayDrawable(tracked).also {
                tracked.overlayDrawable = it
            }
            if (tracked.layoutListener == null) {
                val layoutListener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                    tracked.overlayDrawable?.let { d ->
                        syncOverlayBounds(v, tracked, d)
                    }
                }
                tracked.layoutListener = layoutListener
                view.addOnLayoutChangeListener(layoutListener)
            }
            syncOverlayBounds(view, tracked, drawable)
            runCatching {
                view.overlay.remove(drawable)
                view.overlay.add(drawable)
            }
            drawable.invalidateSelf()
            view.invalidate()
            if (interactive) {
                lastActiveTargetMs = SystemClock.uptimeMillis()
                wakeForNewSurfaceMain()
            }
        } else {
            removeMaterialViewOverlay(view, tracked, removeAttachListener = true)
        }
    }

    private fun removeMaterialViewOverlay(
        view: View,
        tracked: TrackedMaterialView,
        removeAttachListener: Boolean = true,
    ) {
        tracked.overlayDrawable?.let { drawable ->
            runCatching { view.overlay.remove(drawable) }
            tracked.overlayDrawable = null
        }
        tracked.layoutListener?.let { listener ->
            runCatching { view.removeOnLayoutChangeListener(listener) }
            tracked.layoutListener = null
        }
        if (removeAttachListener) {
            tracked.attachListener?.let { listener ->
                runCatching { view.removeOnAttachStateChangeListener(listener) }
                tracked.attachListener = null
            }
        }
    }

    private fun syncOverlayBounds(
        view: View,
        tracked: TrackedMaterialView,
        drawable: Drawable,
    ) {
        val inner = tracked.innerBounds
        if (inner != null && !inner.isEmpty) {
            drawable.bounds = inner
        } else {
            val w = view.width.coerceAtLeast(0)
            val h = view.height.coerceAtLeast(0)
            drawable.setBounds(0, 0, w, h)
        }
    }

    private fun applyEngineBEnableState(enableNow: Boolean) {
        val nodesCopy: List<TrackedMaterialNode>
        val viewsCopy: List<TrackedMaterialView>
        synchronized(trackingLock) {
            nodesCopy = trackedMaterialNodes.values.toList()
            viewsCopy = trackedMaterialViews.values.toList()
        }
        val setEdge = renderNodeSetEdgeMethod
        if (setEdge != null) {
            internalEdgeCall.set(true)
            try {
                for (record in nodesCopy) {
                    val node = record.nodeRef.get() ?: continue
                    if (record.edgeType == 0 || record.lineAlpha <= 0.0f) continue
                    if (enableNow) {
                        if (!record.suppressed) {
                            runCatching { setEdge.invoke(node, 0, 0.0f, 0.0f, 0.0f) }
                            record.suppressed = true
                        }
                    } else if (record.suppressed) {
                        runCatching {
                            setEdge.invoke(
                                node,
                                record.edgeType,
                                record.lineWidth,
                                record.lineAlpha,
                                record.lineAngle,
                            )
                        }
                        record.suppressed = false
                    }
                }
            } finally {
                internalEdgeCall.set(false)
            }
        }
        val setShadow = renderNodeSetShadowMethod
        if (setShadow != null) {
            internalShadowCall.set(true)
            try {
                for (record in nodesCopy) {
                    val node = record.nodeRef.get() ?: continue
                    if (record.shadowType == 0 || record.shadowFadeInAlpha <= 0.0f) continue
                    if (enableNow) {
                        if (!record.shadowSuppressed) {
                            runCatching {
                                if (record.shadowFadeOutAlpha > 0.0f) {
                                    setShadow.invoke(
                                        node,
                                        record.shadowType,
                                        record.shadowFadeWidthScale,
                                        0.0f,
                                        record.shadowFadeOutAlpha,
                                    )
                                } else {
                                    setShadow.invoke(node, 0, 0.0f, 0.0f, 0.0f)
                                }
                            }
                            record.shadowSuppressed = true
                        }
                    } else if (record.shadowSuppressed) {
                        runCatching {
                            setShadow.invoke(
                                node,
                                record.shadowType,
                                record.shadowFadeWidthScale,
                                record.shadowFadeInAlpha,
                                record.shadowFadeOutAlpha,
                            )
                        }
                        record.shadowSuppressed = false
                    }
                }
            } finally {
                internalShadowCall.set(false)
            }
        }
        for (trackedView in viewsCopy) {
            val view = trackedView.viewRef.get() ?: continue
            if (enableNow && isMaterialOverlayNeeded(trackedView)) {
                syncMaterialViewOverlay(view)
            } else {
                removeMaterialViewOverlay(view, trackedView)
            }
            invalidateViewPropertyCaches(view)
            view.invalidate()
        }
    }

    private fun invalidateViewPropertyCaches(view: View) {
        runCatching {
            val wrapper = viewWrapperMethod?.invoke(view) ?: return
            val extGetter = wrapperViewExtMethod ?: wrapper.javaClass.getMethod("getViewExt").apply {
                isAccessible = true
                wrapperViewExtMethod = this
            }
            val ext = extGetter.invoke(wrapper) ?: return
            val invParents = viewExtInvalidateParentCachesMethod
                ?: ext.javaClass.getMethod("invalidateParentCaches").apply {
                    isAccessible = true
                    viewExtInvalidateParentCachesMethod = this
                }
            invParents.invoke(ext)
            val invProp = viewExtInvalidateViewPropertyMethod ?: ext.javaClass.getMethod(
                "invalidateViewProperty",
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            ).apply {
                isAccessible = true
                viewExtInvalidateViewPropertyMethod = this
            }
            invProp.invoke(ext, true, true)
        }
    }

    // ==================== 50Hz -> 30Hz Sensor & Event-Driven Frame Loop ====================

    private fun isDrawableMarkedOutScreen(target: Any): Boolean {
        val clazz = target.javaClass
        val field = synchronized(trackingLock) {
            if (positionStateFieldCache.containsKey(clazz)) {
                positionStateFieldCache[clazz]?.get()
            } else {
                var found: Field? = null
                var cur: Class<*>? = clazz
                while (cur != null && cur != Any::class.java && found == null) {
                    val named = runCatching {
                        cur.getDeclaredField("curPositionState").apply { isAccessible = true }
                    }.getOrNull()
                    if (named != null) {
                        found = named
                        break
                    }
                    for (f in cur.declaredFields) {
                        val ft = f.type
                        if (!ft.isEnum) continue
                        val constants = ft.enumConstants ?: continue
                        var hasOutScreen = false
                        var hasInScreen = false
                        for (c in constants) {
                            val name = (c as? Enum<*>)?.name ?: continue
                            if (name == "OUT_SCREEN") hasOutScreen = true
                            else if (name == "IN_SCREEN") hasInScreen = true
                        }
                        if (hasOutScreen && hasInScreen) {
                            f.isAccessible = true
                            found = f
                            break
                        }
                    }
                    cur = cur.superclass
                }
                positionStateFieldCache[clazz] = found?.let { WeakReference(it) }
                found
            }
        } ?: return false
        val state = runCatching { field.get(target) as? Enum<*> }.getOrNull() ?: return false
        return state.name == "OUT_SCREEN"
    }

    private fun isTrulyVisibleOnScreen(view: View): Boolean {
        if (!view.isAttachedToWindow || view.windowVisibility != View.VISIBLE) return false
        if (view.width <= 0 || view.height <= 0) return false
        var cur: View? = view
        var hops = 0
        while (cur != null && hops < VIEW_CHAIN_MAX_DEPTH) {
            if (cur.visibility != View.VISIBLE || cur.alpha <= 0.01f) return false
            cur = cur.parent as? View
            hops++
        }
        if (Thread.currentThread() !== mainThread) {
            return true
        }
        val root = view.rootView
        if (currentPackageName == "com.android.launcher" ||
            currentPackageName == "com.android.settings" ||
            currentPackageName == "com.oplus.uxdesign"
        ) {
            val lp = root.layoutParams as? WindowManager.LayoutParams
            if (lp != null &&
                (lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0 &&
                !root.hasWindowFocus()
            ) {
                return false
            }
        }
        if (!view.getGlobalVisibleRect(tmpVisibleRect)) return false
        root.getLocationOnScreen(tmpScreenLoc)
        tmpVisibleRect.offset(tmpScreenLoc[0], tmpScreenLoc[1])
        val nowMs = SystemClock.uptimeMillis()
        if (cachedScreenW <= 0 || cachedScreenH <= 0 || nowMs - cachedScreenSizeAtMs >= 500L) {
            val dm = (appContext ?: view.context).resources.displayMetrics
            cachedScreenW = maxOf(dm.widthPixels, root.width)
            cachedScreenH = maxOf(dm.heightPixels, root.height)
            cachedScreenSizeAtMs = nowMs
        }
        val screenW = cachedScreenW
        val screenH = cachedScreenH
        if (screenW <= 0 || screenH <= 0) return true
        return tmpVisibleRect.right > 0 &&
            tmpVisibleRect.bottom > 0 &&
            tmpVisibleRect.left < screenW &&
            tmpVisibleRect.top < screenH
    }

    private fun isTrulyVisibleCached(view: View): Boolean {
        if (!frameVisibilityCacheActive) return isTrulyVisibleOnScreen(view)
        frameVisibilityCache[view]?.let { return it }
        return isTrulyVisibleOnScreen(view).also { frameVisibilityCache[view] = it }
    }

    private fun computeViewChainGeometryHash(view: View): Long {
        var acc = 17L
        var cur: View? = view
        var hops = 0
        while (cur != null && hops < VIEW_CHAIN_MAX_DEPTH) {
            acc = ContourAnimationGate.mixViewGeometryHash(
                acc = acc,
                left = cur.left,
                top = cur.top,
                width = cur.width,
                height = cur.height,
                scrollX = cur.scrollX,
                scrollY = cur.scrollY,
                translationX = cur.translationX,
                translationY = cur.translationY,
                scaleX = cur.scaleX,
                scaleY = cur.scaleY,
                rotation = cur.rotation,
                alpha = cur.alpha,
            )
            cur = cur.parent as? View
            hops++
        }
        return acc
    }

    private fun scanActiveTargetsAndGeometry(nowMs: Long): TargetScanResult {
        scanCandidateBuffer.clear()
        scanUnresolvedTargets.clear()
        scanVisitedScratch.clear()
        scanViewsScratch.clear()
        var hasOwnerlessActiveTarget: Boolean
        synchronized(trackingLock) {
            for (v in trackedMaterialViews.values) {
                if (isMaterialOverlayNeeded(v)) {
                    v.viewRef.get()?.let { scanCandidateBuffer.add(it) }
                }
            }
            for (view in trackedEffectViews.keys) {
                scanCandidateBuffer.add(view)
            }
            hasOwnerlessActiveTarget =
                trackedEffectNodes.isNotEmpty() && nowMs - lastActiveTargetMs <= IDLE_ACTIVE_WINDOW_MS
            for (ownerMap in shaderOwnerViews.values) {
                for (view in ownerMap.keys) {
                    scanCandidateBuffer.add(view)
                }
            }
            val deferring = animationGate.isDeferred()
            for ((view, seenMs) in autoBlurOwnerViews.entries) {
                if (isAutoBlurOwnerEligible(view, seenMs, nowMs, deferring, includeResumeBlend = false)) {
                    scanCandidateBuffer.add(view)
                }
            }
            for (entry in trackedDrawables.values) {
                val target = entry.targetRef.get() ?: continue
                if (isDrawableMarkedOutScreen(target)) continue
                val explicit = entry.explicitViewRef?.get()
                if (explicit != null) {
                    scanCandidateBuffer.add(explicit)
                } else {
                    val idx = scanUnresolvedTargets.size
                    if (idx >= scanUnresolvedSeenMs.size) {
                        scanUnresolvedSeenMs = scanUnresolvedSeenMs.copyOf(scanUnresolvedSeenMs.size * 2)
                    }
                    scanUnresolvedTargets.add(target)
                    scanUnresolvedSeenMs[idx] = entry.lastSeenMs
                }
            }
        }

        for (i in 0 until scanUnresolvedTargets.size) {
            val target = scanUnresolvedTargets[i]
            val seenMs = scanUnresolvedSeenMs[i]
            val owner = resolveOwnerView(target)
            if (owner != null) {
                scanCandidateBuffer.add(owner)
            } else if (nowMs - seenMs <= IDLE_ACTIVE_WINDOW_MS) {
                hasOwnerlessActiveTarget = true
            }
        }
        scanUnresolvedTargets.clear()

        var hasActiveRunningAnimation = false
        if (activeAnimators.isNotEmpty()) {
            val animIter = activeAnimators.iterator()
            while (animIter.hasNext()) {
                val rec = animIter.next()
                val anim = rec.animatorRef.get()
                if (anim == null || !anim.isStarted || nowMs >= rec.expectedEndMs) {
                    animIter.remove()
                } else {
                    hasActiveRunningAnimation = true
                }
            }
        }

        val windowScale = SystemAnimationTimingResolver.windowScale(appContext)
        var newlyAppearedSurface = false
        var targetMotionDetected = false
        var newlyAppearedView: View? = null
        for (i in 0 until scanCandidateBuffer.size) {
            val view = scanCandidateBuffer[i]
            if (!scanVisitedScratch.add(view)) continue
            if (!isTrulyVisibleCached(view)) continue
            scanViewsScratch.add(view)
            val hash = computeViewChainGeometryHash(view)
            val prev = lastViewGeometryHashes.put(view, hash)
            if (prev == null) {
                newlyAppearedSurface = true
                if (newlyAppearedView == null) {
                    newlyAppearedView = view
                }
            } else if (prev != hash) {
                targetMotionDetected = true
            }
            if (!hasActiveRunningAnimation) {
                var animCur: View? = view
                var animHops = 0
                while (animCur != null && animHops < VIEW_CHAIN_MAX_DEPTH) {
                    if (SystemAnimationTimingResolver.computeActiveViewAnimationRemainingMs(
                            animCur,
                            nowMs,
                            windowScale,
                        ) > 0L
                    ) {
                        hasActiveRunningAnimation = true
                        break
                    }
                    animCur = animCur.parent as? View
                    animHops++
                }
            }
        }
        scanCandidateBuffer.clear()
        scanVisitedScratch.clear()

        if (lastViewGeometryHashes.isNotEmpty()) {
            val iter = lastViewGeometryHashes.entries.iterator()
            while (iter.hasNext()) {
                if (!scanViewsScratch.contains(iter.next().key)) {
                    iter.remove()
                }
            }
        }
        val hasVisible = scanViewsScratch.isNotEmpty() || hasOwnerlessActiveTarget
        scanViewsScratch.clear()
        return TargetScanResult(
            hasActiveTargets = hasVisible,
            newlyAppearedSurface = newlyAppearedSurface,
            targetMotionDetected = targetMotionDetected,
            hasActiveRunningAnimation = hasActiveRunningAnimation,
            newlyAppearedView = newlyAppearedView,
        )
    }

    private fun ensureSensorHandler(): Handler? {
        synchronized(sensorLock) {
            sensorHandler?.let { return it }
            val existing = sensorThread
            val thread = if (existing != null && existing.isAlive) {
                existing
            } else {
                HandlerThread("ZHIColor-contour-sensor").apply {
                    isDaemon = true
                    start()
                }.also { sensorThread = it }
            }
            return Handler(thread.looper).also { sensorHandler = it }
        }
    }

    private fun ensureSensorRunning(targetPeriodUs: Int = SENSOR_ACTIVE_SAMPLING_PERIOD_US) {
        if (!enabled || !interactive) return
        val sm = sensorManager ?: return
        val sensor = rotationSensor ?: return
        val handler = ensureSensorHandler() ?: return
        synchronized(sensorLock) {
            if (sensorRegistered) {
                if (sensorSamplingPeriodUs != targetPeriodUs) {
                    setSensorSamplingPeriodAsyncLocked(targetPeriodUs, handler)
                }
                return
            }
            sensorRegistered = true
            sensorSamplingPeriodUs = targetPeriodUs
        }
        handler.post {
            val periodToRegister = synchronized(sensorLock) {
                if (sensorRegistered && enabled && interactive) sensorSamplingPeriodUs else -1
            }
            if (periodToRegister <= 0) return@post
            val registered = runCatching {
                sm.registerListener(sensorListener, sensor, periodToRegister, handler)
            }.getOrDefault(false)
            if (registered) {
                Log.i(TAG, "sensor started (${sensor.name})")
            } else {
                synchronized(sensorLock) { sensorRegistered = false }
            }
        }
    }

    private fun setSensorSamplingPeriodAsync(targetPeriodUs: Int) {
        synchronized(sensorLock) {
            if (!sensorRegistered || sensorSamplingPeriodUs == targetPeriodUs) return
            val h = sensorHandler ?: return
            setSensorSamplingPeriodAsyncLocked(targetPeriodUs, h)
        }
    }

    private fun setSensorSamplingPeriodAsyncLocked(targetPeriodUs: Int, handler: Handler) {
        sensorSamplingPeriodUs = targetPeriodUs
        val sm = sensorManager ?: return
        val sensor = rotationSensor ?: return
        handler.post {
            val periodToApply = synchronized(sensorLock) {
                if (sensorRegistered && enabled && interactive) sensorSamplingPeriodUs else -1
            }
            if (periodToApply > 0) {
                runCatching {
                    sm.unregisterListener(sensorListener)
                    sm.registerListener(sensorListener, sensor, periodToApply, handler)
                }
            }
        }
    }

    private fun stopSensor() {
        cancelChoreographerOnly()
        cancelTimersMain()
        stationaryTracker.reset()
        sleepEnteredAtMs = 0L
        sleepRetainUntilMs = 0L
        lastCanvasView = null
        lastCanvasShader = null
        lastCanvasObservedMs = 0L
        val wasRegistered: Boolean
        synchronized(sensorLock) {
            wasRegistered = sensorRegistered
            sensorRegistered = false
            hasRawSample = false
            sensorSamplingPeriodUs = SENSOR_ACTIVE_SAMPLING_PERIOD_US
        }
        if (wasRegistered) {
            val sm = sensorManager ?: return
            val handler = synchronized(sensorLock) { sensorHandler }
            if (handler != null) {
                handler.post {
                    val stillStopped = synchronized(sensorLock) { !sensorRegistered }
                    if (stillStopped) {
                        runCatching { sm.unregisterListener(sensorListener) }
                        Log.i(TAG, "sensor stopped")
                    }
                }
            } else {
                runCatching { sm.unregisterListener(sensorListener) }
                Log.i(TAG, "sensor stopped")
            }
        }
    }

    private fun cancelChoreographerOnly() {
        if (loopScheduled) {
            if (Looper.myLooper() === Looper.getMainLooper()) {
                runCatching { Choreographer.getInstance().removeFrameCallback(frameCallback) }
            }
            loopScheduled = false
        }
    }

    private fun cancelRecenterWakeMain() {
        recenterWakeGeneration++
        if (recenterWakeScheduled) {
            main.removeCallbacks(recenterWakeRunnable)
            recenterWakeScheduled = false
        }
    }

    private fun scheduleRecenterWakeMain(nowMs: Long, delayMs: Long) {
        cancelRecenterWakeMain()
        if (!enabled || !interactive) return
        val gen = recenterWakeGeneration
        scheduledRecenterWakeGen = gen
        recenterWakeScheduled = true
        main.postAtTime(recenterWakeRunnable, nowMs + delayMs.coerceAtLeast(16L))
    }

    private fun cancelTimersMain() {
        main.removeCallbacks(gateWakeRunnable)
        main.removeCallbacks(postChoreographerRunnable)
        main.removeCallbacks(sensorMotionWakeRunnable)
        cancelRecenterWakeMain()
        timerWakeScheduled = false
        scheduledTimerUptimeMs = 0L
        sensorWakePending = false
    }

    private fun postChoreographerFrame() {
        if (loopScheduled || !enabled || !interactive) return
        loopScheduled = true
        runCatching { Choreographer.getInstance().postFrameCallback(frameCallback) }
            .onFailure { loopScheduled = false }
    }

    private fun scheduleImmediateEvaluation() {
        if (!enabled || !interactive) return
        if (Looper.myLooper() !== Looper.getMainLooper()) {
            onMain { scheduleImmediateEvaluation() }
            return
        }
        if (loopScheduled) return
        if (timerWakeScheduled) {
            main.removeCallbacks(gateWakeRunnable)
            main.removeCallbacks(postChoreographerRunnable)
            timerWakeScheduled = false
            scheduledTimerUptimeMs = 0L
        }
        postChoreographerFrame()
    }

    private fun wakeForNewSurfaceMain() {
        cancelRecenterWakeMain()
        if (sleepRetainUntilMs == Long.MAX_VALUE) {
            sleepRetainUntilMs = SystemClock.uptimeMillis() + IDLE_ACTIVE_WINDOW_MS
        }
        stationaryTracker.reset()
        scheduleImmediateEvaluation()
    }

    private fun scheduleNextLiveFrame(nowMs: Long) {
        if (loopScheduled || !enabled || !interactive) return
        val targetMs = if (lastGateCheckMs > 0L) {
            lastGateCheckMs + FRAME_STEP_INTERVAL_MS
        } else {
            nowMs
        }
        if (nowMs >= targetMs) {
            scheduleImmediateEvaluation()
            return
        }
        if (timerWakeScheduled &&
            scheduledTimerUptimeMs >= nowMs &&
            scheduledTimerUptimeMs <= targetMs
        ) {
            return
        }
        main.removeCallbacks(gateWakeRunnable)
        main.removeCallbacks(postChoreographerRunnable)
        timerWakeScheduled = true
        scheduledTimerUptimeMs = targetMs
        main.postAtTime(postChoreographerRunnable, targetMs)
    }

    private fun scheduleDeferredWake(nowMs: Long, delayMs: Long) {
        if (!enabled || !interactive) return
        cancelChoreographerOnly()
        val wakeAt = nowMs + delayMs.coerceAtLeast(16L)
        if (timerWakeScheduled &&
            scheduledTimerUptimeMs >= nowMs &&
            scheduledTimerUptimeMs <= wakeAt + 4L
        ) {
            return
        }
        main.removeCallbacks(gateWakeRunnable)
        main.removeCallbacks(postChoreographerRunnable)
        timerWakeScheduled = true
        scheduledTimerUptimeMs = wakeAt
        main.postAtTime(gateWakeRunnable, wakeAt)
    }

    private fun onDeferringStateEnteredMain(nowMs: Long, wasLive: Boolean) {
        cancelRecenterWakeMain()
        stationaryTracker.reset()
        if (wasLive && animationGate.currentState() == ContourAnimationGate.State.DEFERRING) {
            frozenParams = currentParams
            resumeBlending = false
            resumeBlendElapsedSec = 0.0f
        }
        if (animationGate.currentState() == ContourAnimationGate.State.DEFERRING) {
            val wakeDelay = animationGate.nextDeferWakeDelayMs(
                nowMs = nowMs,
                hasActiveRunningAnimation = activeAnimators.isNotEmpty(),
                maxHoldMs = SystemAnimationTimingResolver.resolveMaxHoldMs(appContext),
            )
            scheduleDeferredWake(nowMs, wakeDelay)
        } else {
            scheduleImmediateEvaluation()
        }
    }

    private fun onTransitionEndUpdatedMain(nowMs: Long) {
        if (!enabled || !interactive) return
        if (animationGate.currentState() == ContourAnimationGate.State.DEFERRING) {
            val wakeDelay = animationGate.nextDeferWakeDelayMs(
                nowMs = nowMs,
                hasActiveRunningAnimation = activeAnimators.isNotEmpty(),
                maxHoldMs = SystemAnimationTimingResolver.resolveMaxHoldMs(appContext),
            )
            scheduleDeferredWake(nowMs, wakeDelay)
        }
    }

    private fun currentSurfaceRotation(): Int {
        val dm = displayManager
        if (dm != null) {
            val rot = runCatching { dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation }.getOrNull()
            if (rot != null) return rot
        }
        return Surface.ROTATION_0
    }

    private fun isAutoBlurOwnerEligible(
        view: View,
        seenMs: Long,
        nowMs: Long,
        deferring: Boolean,
        includeResumeBlend: Boolean,
    ): Boolean = nowMs - seenMs <= IDLE_ACTIVE_WINDOW_MS ||
        deferring ||
        (includeResumeBlend && resumeBlending) ||
        (view.isAttachedToWindow &&
            sleepRetainUntilMs >= nowMs &&
            seenMs >= sleepEnteredAtMs - IDLE_ACTIVE_WINDOW_MS)

    private fun stepAndDispatch(dtSec: Float, nowMs: Long): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        val qx: Float
        val qy: Float
        val qz: Float
        val qw: Float
        synchronized(sensorLock) {
            if (!hasRawSample) return true
            qx = rawQx
            qy = rawQy
            qz = rawQz
            qw = rawQw
        }
        val quat = ContourHighlightMath.Quat(qx, qy, qz, qw)
        val rawNext = motionModel.step(quat, currentSurfaceRotation(), dtSec, nowMs)
        val nextParams = if (resumeBlending) {
            resumeBlendElapsedSec += dtSec.coerceIn(0.0f, ContourHighlightMath.MAX_DELTA_SEC)
            val t = (resumeBlendElapsedSec / ContourAnimationGate.RESUME_BLEND_SEC).coerceIn(0.0f, 1.0f)
            if (t >= 1.0f) {
                resumeBlending = false
            }
            ContourHighlightMath.blendLightParams(frozenParams, rawNext, t)
        } else {
            rawNext
        }
        currentParams = nextParams
        val unchanged = hasPushedOnce && ContourHighlightMath.almostEqual(lastPushedParams, nextParams)
        val shouldSleep = stationaryTracker.onLiveStep(
            nowMs = nowMs,
            paramsChanged = !unchanged,
            resumeBlending = resumeBlending,
            resetFading = motionModel.isResetFading(),
            sampleQx = qx,
            sampleQy = qy,
            sampleQz = qz,
            sampleQw = qw,
        )
        if (!unchanged) {
            refreshAllTargets(forcePush = false)
        }
        if (shouldSleep) {
            sleepEnteredAtMs = nowMs
            sleepRetainUntilMs = Long.MAX_VALUE
            val remMs = motionModel.remainingResetDelayMs(nowMs)
            if (remMs >= 0L) {
                scheduleRecenterWakeMain(nowMs, remMs)
            } else {
                cancelRecenterWakeMain()
            }
            setSensorSamplingPeriodAsync(SENSOR_STANDBY_SAMPLING_PERIOD_US)
            return false
        }
        cancelRecenterWakeMain()
        setSensorSamplingPeriodAsync(SENSOR_ACTIVE_SAMPLING_PERIOD_US)
        return true
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun refreshAllTargets(forcePush: Boolean) {
        val params = currentParams
        val isEnabled = enabled
        val nowMs = SystemClock.uptimeMillis()

        refreshShadersScratch.clear()
        refreshDrawablesScratch.clear()
        refreshDrawableOwners.clear()
        refreshOwnerViewsDedup.clear()
        refreshOwnerViewsScratch.clear()
        refreshShaderCandidates.clear()
        refreshShaderCandidateViews.clear()
        refreshAutoBlurViewsScratch.clear()
        refreshEffectNodes.clear()
        refreshEffectNodeEffects.clear()
        refreshEffectNodeOwners.clear()
        refreshEffectNodeShaders.clear()
        refreshEffectViews.clear()
        refreshEffectViewEffects.clear()
        refreshEffectViewShaders.clear()
        refreshMaterialViewsScratch.clear()
        refreshInvalidatedViewsScratch.clear()
        refreshActiveShadersScratch.clear()

        val ownsCache = !frameVisibilityCacheActive
        if (ownsCache) frameVisibilityCacheActive = true
        try {
            synchronized(trackingLock) {
                for (ts in trackedShaders.values) {
                    refreshShadersScratch.add(ts)
                }
                for (td in trackedDrawables.values) {
                    refreshDrawablesScratch.add(td)
                }
                for ((shader, map) in shaderOwnerViews.entries) {
                    for (view in map.keys) {
                        refreshShaderCandidates.add(shader)
                        refreshShaderCandidateViews.add(view)
                        if (refreshOwnerViewsDedup.add(view)) {
                            refreshOwnerViewsScratch.add(view)
                        }
                    }
                }
                val deferring = animationGate.isDeferred()
                for ((view, seenMs) in autoBlurOwnerViews.entries) {
                    if (forcePush ||
                        isAutoBlurOwnerEligible(view, seenMs, nowMs, deferring, includeResumeBlend = true)
                    ) {
                        refreshAutoBlurViewsScratch.add(view)
                    }
                }
                for ((n, ref) in trackedEffectNodes.entries) {
                    val effect = ref.get() ?: continue
                    refreshEffectNodes.add(n)
                    refreshEffectNodeEffects.add(effect)
                    refreshEffectNodeOwners.add(nodeToView[n]?.get())
                    refreshEffectNodeShaders.add(trackedEffects[effect]?.shaderRef?.get())
                }
                for ((v, ref) in trackedEffectViews.entries) {
                    val effect = ref.get() ?: continue
                    refreshEffectViews.add(v)
                    refreshEffectViewEffects.add(effect)
                    refreshEffectViewShaders.add(trackedEffects[effect]?.shaderRef?.get())
                }
                for (mv in trackedMaterialViews.values) {
                    refreshMaterialViewsScratch.add(mv)
                }
            }

            if (!forcePush) {
                val drawableCount = refreshDrawablesScratch.size
                if (refreshDrawableActive.size < drawableCount) {
                    refreshDrawableActive = BooleanArray(maxOf(refreshDrawableActive.size * 2, drawableCount))
                }
                for (i in 0 until drawableCount) {
                    val td = refreshDrawablesScratch[i]
                    val target = td.targetRef.get()
                    if (target == null || isDrawableMarkedOutScreen(target)) {
                        refreshDrawableOwners.add(null)
                        refreshDrawableActive[i] = false
                        continue
                    }
                    val ownerView = td.explicitViewRef?.get() ?: resolveOwnerView(target)
                    refreshDrawableOwners.add(ownerView)
                    if (ownerView != null && !isTrulyVisibleCached(ownerView)) {
                        refreshDrawableActive[i] = false
                        continue
                    }
                    if (ownerView == null && nowMs - td.lastSeenMs > IDLE_ACTIVE_WINDOW_MS) {
                        refreshDrawableActive[i] = false
                        continue
                    }
                    refreshDrawableActive[i] = true
                    td.shaderRef?.get()?.let { refreshActiveShadersScratch.add(it) }
                }
                for (i in 0 until refreshShaderCandidates.size) {
                    if (isTrulyVisibleCached(refreshShaderCandidateViews[i])) {
                        refreshActiveShadersScratch.add(refreshShaderCandidates[i])
                    }
                }
                for (i in 0 until refreshEffectNodes.size) {
                    val node = refreshEffectNodes[i]
                    if (!node.hasDisplayList()) continue
                    val ownerView = refreshEffectNodeOwners[i]
                    if (ownerView != null && !isTrulyVisibleCached(ownerView)) continue
                    refreshEffectNodeShaders[i]?.let { refreshActiveShadersScratch.add(it) }
                }
                for (i in 0 until refreshEffectViews.size) {
                    if (!isTrulyVisibleCached(refreshEffectViews[i])) continue
                    refreshEffectViewShaders[i]?.let { refreshActiveShadersScratch.add(it) }
                }
            }

            for (i in 0 until refreshShadersScratch.size) {
                val ts = refreshShadersScratch[i]
                val shader = ts.shaderRef.get() ?: continue
                if (!forcePush && !refreshActiveShadersScratch.contains(shader)) continue
                Api33Bridge.pushUniforms(shader, params, isEnabled)
                ts.lastPushedTimeMs = nowMs
            }

            for (i in 0 until refreshDrawablesScratch.size) {
                if (!forcePush && !refreshDrawableActive[i]) continue
                val td = refreshDrawablesScratch[i]
                val target = td.targetRef.get() ?: continue
                val ownerView = if (forcePush) {
                    val resolvedOwner = td.explicitViewRef?.get() ?: resolveOwnerView(target)
                    if (resolvedOwner != null && !isTrulyVisibleCached(resolvedOwner)) {
                        continue
                    }
                    resolvedOwner
                } else {
                    refreshDrawableOwners[i]
                }
                td.contentDirtyField?.let { field ->
                    runCatching { field.setBoolean(target, true) }
                }
                resolveProxyDrawable(target)?.let { drawable ->
                    runCatching { drawable.invalidateSelf() }
                }
                if (ownerView != null && refreshInvalidatedViewsScratch.add(ownerView)) {
                    ownerView.invalidate()
                }
            }

            for (i in 0 until refreshOwnerViewsScratch.size) {
                val view = refreshOwnerViewsScratch[i]
                if (isTrulyVisibleCached(view) && refreshInvalidatedViewsScratch.add(view)) {
                    view.invalidate()
                }
            }

            for (i in 0 until refreshAutoBlurViewsScratch.size) {
                val view = refreshAutoBlurViewsScratch[i]
                if (isTrulyVisibleCached(view) && refreshInvalidatedViewsScratch.add(view)) {
                    view.invalidate()
                }
            }

            for (i in 0 until refreshEffectNodes.size) {
                val node = refreshEffectNodes[i]
                val oldEffect = refreshEffectNodeEffects[i]
                if (!forcePush) {
                    if (!node.hasDisplayList()) continue
                    val ownerView = refreshEffectNodeOwners[i]
                    if (ownerView != null && !isTrulyVisibleCached(ownerView)) continue
                }
                Api33Bridge.reapplyNodeEffect(node, oldEffect, force = forcePush)
            }
            for (i in 0 until refreshEffectViews.size) {
                val view = refreshEffectViews[i]
                val oldEffect = refreshEffectViewEffects[i]
                if (isTrulyVisibleCached(view)) {
                    Api33Bridge.reapplyViewEffect(view, oldEffect)
                    refreshInvalidatedViewsScratch.add(view)
                }
            }

            for (i in 0 until refreshMaterialViewsScratch.size) {
                val mv = refreshMaterialViewsScratch[i]
                val view = mv.viewRef.get() ?: continue
                val overlay = mv.overlayDrawable ?: continue
                val engineATime = synchronized(trackingLock) { engineAActiveViews[view] }
                if (engineATime != null && nowMs - engineATime <= 2_500L) {
                    continue
                }
                if (isTrulyVisibleCached(view)) {
                    overlay.invalidateSelf()
                    if (refreshInvalidatedViewsScratch.add(view)) {
                        view.invalidate()
                    }
                }
            }

            lastPushedParams = params
            hasPushedOnce = true
        } finally {
            if (ownsCache) {
                frameVisibilityCache.clear()
                frameVisibilityCacheActive = false
            }
            refreshShadersScratch.clear()
            refreshDrawablesScratch.clear()
            refreshDrawableOwners.clear()
            refreshOwnerViewsDedup.clear()
            refreshOwnerViewsScratch.clear()
            refreshShaderCandidates.clear()
            refreshShaderCandidateViews.clear()
            refreshAutoBlurViewsScratch.clear()
            refreshEffectNodes.clear()
            refreshEffectNodeEffects.clear()
            refreshEffectNodeOwners.clear()
            refreshEffectNodeShaders.clear()
            refreshEffectViews.clear()
            refreshEffectViewEffects.clear()
            refreshEffectViewShaders.clear()
            refreshMaterialViewsScratch.clear()
            refreshInvalidatedViewsScratch.clear()
            refreshActiveShadersScratch.clear()
        }
    }

    private fun currentDisplayDensity(): Float =
        (appContext?.resources?.displayMetrics?.density ?: 3.0f).coerceIn(1.0f, 4.5f)

    private fun currentStyleModeValue(): Float =
        if (contourStyle == ToolsSettings.CONTOUR_STYLE_COLOROS_DYNAMIC) {
            ContourHighlightMath.STYLE_MODE_COLOROS_DYNAMIC
        } else {
            ContourHighlightMath.STYLE_MODE_IOS_LIQUID_GLASS
        }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post { action() }
    }

    // ==================== API 33+ Isolated Bridge ====================

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object Api33Bridge {
        fun installEngineAFrameworkHooks(module: XposedModule) {
            val shaderCtor = RuntimeShader::class.java.getDeclaredConstructor(String::class.java).apply {
                isAccessible = true
            }
            module.hook(shaderCtor)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain -> handleRuntimeShaderInit(chain, isTwoArg = false) }

            val cachedShaderCtor = runCatching {
                RuntimeShader::class.java.getDeclaredConstructor(
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                ).apply { isAccessible = true }
            }.getOrNull()
            if (cachedShaderCtor != null) {
                module.hook(cachedShaderCtor)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain -> handleRuntimeShaderInit(chain, isTwoArg = true) }
                hasCachedCtorHook = true
            }

            if (currentPackageName == "com.coloros.assistantscreen") {
                val viewDraw = View::class.java.getDeclaredMethod(
                    "draw",
                    Canvas::class.java,
                )
                hookViewDrawWrapperMethod(module, viewDraw)
                runCatching {
                    View::class.java.declaredMethods.firstOrNull {
                        it.name == "updateDisplayListIfDirty" && it.parameterCount == 0
                    }?.let { hookViewDrawWrapperMethod(module, it) }
                }
                runCatching {
                    View::class.java.declaredMethods.firstOrNull {
                        val params = it.parameterTypes
                        it.name == "draw" &&
                            params.size == 3 &&
                            params[0] == Canvas::class.java &&
                            params[1] == ViewGroup::class.java &&
                            params[2] == java.lang.Long.TYPE
                    }?.let { hookViewDrawWrapperMethod(module, it) }
                }

                val canvasClass = runCatching { Class.forName("android.graphics.BaseRecordingCanvas") }
                    .getOrDefault(Canvas::class.java)
                hookCanvasDrawPaintMethod(module, canvasClass, "drawPath", 1, Path::class.java, Paint::class.java)
                hookCanvasDrawPaintMethod(module, canvasClass, "drawPaint", 0, Paint::class.java)
                hookCanvasDrawPaintMethod(
                    module,
                    canvasClass,
                    "drawRect",
                    4,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    Paint::class.java,
                )
                hookCanvasDrawPaintMethod(module, canvasClass, "drawRect", 1, Rect::class.java, Paint::class.java)
                hookCanvasDrawPaintMethod(module, canvasClass, "drawRect", 1, RectF::class.java, Paint::class.java)
                hookCanvasDrawPaintMethod(
                    module,
                    canvasClass,
                    "drawRoundRect",
                    3,
                    RectF::class.java,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    Paint::class.java,
                )
                hookCanvasDrawPaintMethod(
                    module,
                    canvasClass,
                    "drawRoundRect",
                    6,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    java.lang.Float.TYPE,
                    Paint::class.java,
                )
            }

            val setShader = Paint::class.java.getDeclaredMethod("setShader", Shader::class.java).apply {
                isAccessible = true
            }
            module.hook(setShader)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val paint = chain.thisObject as? Paint
                    val shader = chain.getArg(0) as? Shader
                    if (paint != null) {
                        if (shader is RuntimeShader) {
                            if (hasTrackedShaders && synchronized(trackingLock) { trackedShaders.containsKey(shader) }) {
                                val nowMs = SystemClock.uptimeMillis()
                                val drawing = if (Looper.myLooper() === Looper.getMainLooper()) {
                                    currentDrawingView
                                } else null
                                var shouldPromote = false
                                synchronized(trackingLock) {
                                    trackedPaints[paint] = WeakReference(shader)
                                    trackedPaintCount = trackedPaints.size
                                    shaderRegistryGeneration++
                                    if (drawing != null) {
                                        recordShaderOwnerViewLocked(shader, drawing, nowMs)
                                    }
                                    shouldPromote = candidateDrawables.isNotEmpty() || negativeDrawables.isNotEmpty()
                                }
                                scheduleCandidatePromotionIfNeeded(shouldPromote)
                            }
                        } else if (trackedPaintCount > 0) {
                            synchronized(trackingLock) {
                                if (trackedPaints.remove(paint) != null) {
                                    trackedPaintCount = trackedPaints.size
                                }
                            }
                        }
                    }
                    chain.proceed()
                }

            val createEffect = RenderEffect::class.java.getDeclaredMethod(
                "createRuntimeShaderEffect",
                RuntimeShader::class.java,
                String::class.java,
            ).apply { isAccessible = true }
            module.hook(createEffect)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val shader = chain.getArg(0) as? RuntimeShader
                    val inputName = chain.getArg(1) as? String
                    val effect = chain.proceed() as? RenderEffect
                    if (hasTrackedShaders && shader != null && inputName != null && effect != null) {
                        val isTracked = synchronized(trackingLock) { trackedShaders.containsKey(shader) }
                        if (isTracked) {
                            var shouldPromote = false
                            synchronized(trackingLock) {
                                trackedEffects[effect] = TrackedRenderEffect(WeakReference(shader), inputName)
                                trackedEffectCount = trackedEffects.size
                                shaderRegistryGeneration++
                                shouldPromote = candidateDrawables.isNotEmpty() || negativeDrawables.isNotEmpty()
                            }
                            scheduleCandidatePromotionIfNeeded(shouldPromote)
                        }
                    }
                    effect
                }

            val nodeSetEffect = RenderNode::class.java.getDeclaredMethod(
                "setRenderEffect",
                RenderEffect::class.java,
            ).apply { isAccessible = true }
            module.hook(nodeSetEffect)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (internalEffectCall.get() != true && (trackedEffectCount > 0 || trackedEffectNodeCount > 0)) {
                        val node = chain.thisObject as? RenderNode
                        val effect = chain.getArg(0) as? RenderEffect
                        if (node != null) {
                            if (effect != null && trackedEffectCount > 0 &&
                                synchronized(trackingLock) { trackedEffects.containsKey(effect) }
                            ) {
                                var shouldPromote = false
                                synchronized(trackingLock) {
                                    trackedEffectNodes[node] = WeakReference(effect)
                                    trackedEffectNodeCount = trackedEffectNodes.size
                                    shaderRegistryGeneration++
                                    shouldPromote = candidateDrawables.isNotEmpty() || negativeDrawables.isNotEmpty()
                                }
                                scheduleCandidatePromotionIfNeeded(shouldPromote)
                                lastActiveTargetMs = SystemClock.uptimeMillis()
                                if (enabled && interactive) {
                                    onMain { wakeForNewSurfaceMain() }
                                }
                            } else if (trackedEffectNodeCount > 0) {
                                synchronized(trackingLock) {
                                    if (trackedEffectNodes.remove(node) != null) {
                                        trackedEffectNodeCount = trackedEffectNodes.size
                                    }
                                }
                            }
                        }
                    }
                    chain.proceed()
                }

            val viewSetEffect = View::class.java.getDeclaredMethod(
                "setRenderEffect",
                RenderEffect::class.java,
            ).apply { isAccessible = true }
            module.hook(viewSetEffect)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (internalEffectCall.get() != true && (trackedEffectCount > 0 || trackedEffectViewCount > 0)) {
                        val view = chain.thisObject as? View
                        val effect = chain.getArg(0) as? RenderEffect
                        if (view != null) {
                            if (effect != null && trackedEffectCount > 0 &&
                                synchronized(trackingLock) { trackedEffects.containsKey(effect) }
                            ) {
                                var shouldPromote = false
                                synchronized(trackingLock) {
                                    trackedEffectViews[view] = WeakReference(effect)
                                    trackedEffectViewCount = trackedEffectViews.size
                                    shaderRegistryGeneration++
                                    shouldPromote = candidateDrawables.isNotEmpty() || negativeDrawables.isNotEmpty()
                                }
                                scheduleCandidatePromotionIfNeeded(shouldPromote)
                                lastActiveTargetMs = SystemClock.uptimeMillis()
                                if (enabled && interactive) {
                                    onMain { wakeForNewSurfaceMain() }
                                }
                            } else if (trackedEffectViewCount > 0) {
                                synchronized(trackingLock) {
                                    if (trackedEffectViews.remove(view) != null) {
                                        trackedEffectViewCount = trackedEffectViews.size
                                    }
                                }
                            }
                        }
                    }
                    chain.proceed()
                }

            val setCallback = Drawable::class.java.getDeclaredMethod(
                "setCallback",
                Drawable.Callback::class.java,
            ).apply { isAccessible = true }
            module.hook(setCallback)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val callbackArg = chain.getArg(0)
                    val res = chain.proceed()
                    if (!enabled || callbackArg == null) return@intercept res
                    val drawable = chain.thisObject as? Drawable
                    if (drawable != null && shouldInspectFallbackDrawable(drawable)) {
                        if (hasTrackedShaders) {
                            runCatching {
                                ensureDynamicDrawHook(drawable.javaClass)
                                onColorOsDrawableOrProxyDraw(drawable)
                            }
                        } else {
                            synchronized(trackingLock) {
                                candidateDrawables[drawable] = SystemClock.uptimeMillis()
                            }
                        }
                    }
                    res
                }
        }

        private fun handleRuntimeShaderInit(
            chain: XposedInterface.Chain,
            isTwoArg: Boolean,
        ): Any? {
            if (!ContourHighlightMath.shouldRewriteRuntimeShader(
                    enabled = enabled,
                    internalConstruct = internalShaderConstruct.get() == true,
                )
            ) {
                return chain.proceed()
            }
            val src = chain.getArg(0) as? String
            val rewrite = if (src != null) {
                ContourHighlightShaderRewriter.rewriteWithMetadata(src)
            } else null

            var useRewritten: String? = null
            if (src != null && rewrite != null) {
                val valid = rewriteValidationCache[src]
                    ?: validateRewrittenShader(src, rewrite, isTwoArg)
                if (valid) useRewritten = rewrite.source
            }

            val result = if (useRewritten != null) {
                if (isTwoArg) {
                    val useCached = chain.getArg(1) as? Boolean ?: false
                    chain.proceed(arrayOf<Any>(useRewritten, useCached))
                } else {
                    chain.proceed(arrayOf<Any>(useRewritten))
                }
            } else {
                chain.proceed()
            }

            if (useRewritten != null) {
                (chain.thisObject as? RuntimeShader)?.let { shader ->
                    synchronized(trackingLock) {
                        trackedShaders[shader] = TrackedShader(WeakReference(shader))
                        hasTrackedShaders = true
                        shaderRegistryGeneration++
                    }
                    lastActiveTargetMs = SystemClock.uptimeMillis()
                    pushUniforms(shader, currentParams, enabled)
                    onMain {
                        promoteCandidateDrawables()
                        if (enabled && interactive) {
                            wakeForNewSurfaceMain()
                        }
                    }
                }
            }
            return result
        }

        private fun shouldInspectFallbackDrawable(drawable: Drawable): Boolean {
            val clazz = drawable.javaClass
            synchronized(trackingLock) {
                inspectDrawableClassCache[clazz]?.let { return it }
            }
            val name = clazz.name
            val simple = clazz.simpleName
            val computed = if (
                name.startsWith("com.naivety.zhicolor") ||
                name.startsWith("android.graphics.drawable.") ||
                name.startsWith("androidx.") ||
                name.startsWith("android.widget.") ||
                name.startsWith("com.google.") ||
                simple.contains("FastBitmapDrawable") ||
                simple.contains("PreloadIconDrawable") ||
                simple.contains("BubbleText") ||
                simple.contains("Ripple") ||
                simple.contains("AdaptiveIcon") ||
                simple.contains("ColorDrawable") ||
                simple.contains("VectorDrawable")
            ) {
                false
            } else {
                val packageOrNameMatch = name.startsWith("com.oplus.posteffect") ||
                    name.startsWith("com.android.launcher") ||
                    name.startsWith("com.coui.appcompat.shadowedge") ||
                    name.startsWith("com.oplus.systemui") ||
                    name.startsWith("com.oplusos.systemui") ||
                    name.startsWith("com.oplus.deviceplugin") ||
                    name.startsWith("com.coloros.") ||
                    name.startsWith("com.opos.") ||
                    name.contains("ShadowEdge", ignoreCase = true) ||
                    name.contains("FluidGlass", ignoreCase = true) ||
                    name.contains("MultiLight", ignoreCase = true) ||
                    name.contains("Stroke", ignoreCase = true) ||
                    name.contains("RenderEffect", ignoreCase = true) ||
                    name.contains("Blur", ignoreCase = true) ||
                    simple.length <= 4
                packageOrNameMatch && getCandidateShaderFieldsCached(clazz).isNotEmpty()
            }
            synchronized(trackingLock) {
                inspectDrawableClassCache[clazz] = computed
            }
            return computed
        }

        fun installViewDrawContextMethod(module: XposedModule, method: Method) {
            hookViewDrawWrapperMethod(module, method)
        }

        private fun hookViewDrawWrapperMethod(module: XposedModule, method: Method) {
            method.isAccessible = true
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (!enabled || !interactive || Thread.currentThread() !== mainThread) {
                        return@intercept chain.proceed()
                    }
                    val prev = currentDrawingView
                    val view = chain.thisObject as? View
                    if (view != null) currentDrawingView = view
                    try {
                        chain.proceed()
                    } finally {
                        currentDrawingView = prev
                    }
                }
        }

        private fun hookCanvasDrawPaintMethod(
            module: XposedModule,
            canvasClass: Class<*>,
            methodName: String,
            paintArgIdx: Int,
            vararg paramTypes: Class<*>,
        ) {
            runCatching {
                val method = canvasClass.getDeclaredMethod(methodName, *paramTypes).apply {
                    isAccessible = true
                }
                module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        if (enabled && interactive && hasTrackedShaders) {
                            observeCanvasDrawPaint(chain.getArg(paintArgIdx) as? Paint)
                        }
                        chain.proceed()
                    }
            }
        }

        private fun observeCanvasDrawPaint(paint: Paint?) {
            if (!hasTrackedShaders || Thread.currentThread() !== mainThread || paint == null) return
            val drawing = currentDrawingView ?: return
            val shader = paint.shader as? RuntimeShader ?: return
            val nowMs = SystemClock.uptimeMillis()
            if (drawing === lastCanvasView &&
                shader === lastCanvasShader &&
                nowMs - lastCanvasObservedMs < 500L
            ) {
                return
            }
            val matched = synchronized(trackingLock) {
                if (!trackedShaders.containsKey(shader)) {
                    false
                } else {
                    recordShaderOwnerViewLocked(shader, drawing, nowMs)
                    true
                }
            }
            if (matched) {
                val prevObservedMs = lastCanvasObservedMs
                lastCanvasView = drawing
                lastCanvasShader = shader
                lastCanvasObservedMs = nowMs
                lastActiveTargetMs = nowMs
                if (enabled && interactive && !loopScheduled && !timerWakeScheduled) {
                    if (!stationaryTracker.isSleeping() || nowMs - prevObservedMs > IDLE_ACTIVE_WINDOW_MS) {
                        wakeForNewSurfaceMain()
                    }
                }
            }
        }

        private fun validateRewrittenShader(
            origSrc: String,
            rewrite: ContourHighlightShaderRewriter.RewriteResult,
            isTwoArg: Boolean,
        ): Boolean {
            internalShaderConstruct.set(true)
            val ok = try {
                RuntimeShader(rewrite.source)
                Log.i(
                    TAG,
                    "rewrote AGSL variant=${rewrite.variant} ySign=${rewrite.ySign} cachedCtor=$isTwoArg",
                )
                true
            } catch (t: Throwable) {
                Log.w(
                    TAG,
                    "AGSL contour rewrite rejected (variant=${rewrite.variant}, cachedCtor=$isTwoArg), keeping ColorOS shader",
                    t,
                )
                false
            } finally {
                internalShaderConstruct.set(false)
            }
            rewriteValidationCache[origSrc] = ok
            return ok
        }

        fun pushUniforms(
            shaderObj: Any,
            params: ContourHighlightMath.GlobalLightParams,
            isEnabled: Boolean,
        ) {
            val shader = shaderObj as? RuntimeShader ?: return
            runCatching {
                shader.setFloatUniform(
                    "u_zhiLight1",
                    params.keyDirX,
                    params.keyDirY,
                    params.iosKeyHalfSpreadRad,
                    params.opacity,
                )
                shader.setFloatUniform(
                    "u_zhiLight2",
                    params.fillDirX,
                    params.fillDirY,
                    params.iosFillHalfSpreadRad,
                    if (isEnabled) 1.0f else 0.0f,
                )
                shader.setFloatUniform(
                    "u_zhiLight3",
                    currentStyleModeValue(),
                    currentDisplayDensity(),
                    params.dynamicPerimeterDelta01,
                    params.nativeAlphaGain,
                )
            }
        }

        fun pushOverlayShaderUniforms(
            shader: RuntimeShader,
            view: View,
            width: Float,
            height: Float,
            cornerRadius: Float,
            cornerWeight: Float,
            edgeType: Int,
            lineWidth: Float,
            lineAlpha: Float,
            shadowFadeInAlpha: Float = 0.0f,
            shadowFadeWidthScale: Float = 0.0f,
            shadowEnabled: Boolean = false,
        ) {
            val params = currentParams
            val keyDir = ContourHighlightMath.transformLightDirectionForRotation(
                params.keyDirX,
                params.keyDirY,
                view.rotation,
            )
            val fillDir = ContourHighlightMath.transformLightDirectionForRotation(
                params.fillDirX,
                params.fillDirY,
                view.rotation,
            )
            val localAngleRad = atan2(keyDir[1], keyDir[0])
            val dynDelta = ContourHighlightMath.computeDynamicPerimeterDelta01(localAngleRad)
            val isDarkMode = (
                view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                ) == Configuration.UI_MODE_NIGHT_YES
            val styleMode = currentStyleModeValue()
            val scaledAlpha = if (lineAlpha <= 0.0f) {
                0.0f
            } else if (styleMode < 1.5f) {
                lineAlpha.coerceIn(0.0f, 1.0f)
            } else if (isDarkMode) {
                (lineAlpha * 1.9f).coerceIn(0.0f, 0.86f)
            } else {
                (lineAlpha * 2.2f).coerceIn(0.0f, 0.92f)
            }
            shader.setFloatUniform("uResolution", width, height)
            shader.setFloatUniform(
                "uCornerParams",
                cornerRadius,
                cornerWeight,
                edgeType.toFloat(),
                lineWidth,
            )
            shader.setFloatUniform(
                "uLight1",
                keyDir[0],
                keyDir[1],
                params.iosKeyHalfSpreadRad,
                params.opacity,
            )
            shader.setFloatUniform(
                "uLight2",
                fillDir[0],
                fillDir[1],
                params.iosFillHalfSpreadRad,
                scaledAlpha,
            )
            shader.setFloatUniform(
                "uLight3",
                styleMode,
                currentDisplayDensity(),
                dynDelta,
                params.nativeAlphaGain,
            )
            shader.setFloatUniform("uLineColor", 1.0f, 1.0f, 1.0f, 1.0f)
            shader.setFloatUniform(
                "uShadowParams",
                shadowFadeInAlpha,
                shadowFadeWidthScale,
                -0.125f,
                if (shadowEnabled) 1.0f else 0.0f,
            )
        }

        fun reapplyNodeEffect(node: RenderNode, oldEffect: RenderEffect, force: Boolean = false) {
            if (!force && !node.hasDisplayList()) return
            val tracked = synchronized(trackingLock) { trackedEffects[oldEffect] } ?: return
            val shader = tracked.shaderRef.get() as? RuntimeShader ?: return
            internalEffectCall.set(true)
            try {
                val next = RenderEffect.createRuntimeShaderEffect(shader, tracked.uniformName)
                synchronized(trackingLock) {
                    trackedEffects[next] = tracked
                    trackedEffectCount = trackedEffects.size
                    trackedEffectNodes[node] = WeakReference(next)
                    trackedEffectNodeCount = trackedEffectNodes.size
                }
                node.setRenderEffect(next)
            } catch (_: Throwable) {
            } finally {
                internalEffectCall.set(false)
            }
        }

        fun reapplyViewEffect(view: View, oldEffect: RenderEffect) {
            val tracked = synchronized(trackingLock) { trackedEffects[oldEffect] } ?: return
            val shader = tracked.shaderRef.get() as? RuntimeShader ?: return
            internalEffectCall.set(true)
            try {
                val next = RenderEffect.createRuntimeShaderEffect(shader, tracked.uniformName)
                synchronized(trackingLock) {
                    trackedEffects[next] = tracked
                    trackedEffectCount = trackedEffects.size
                    trackedEffectViews[view] = WeakReference(next)
                    trackedEffectViewCount = trackedEffectViews.size
                }
                view.setRenderEffect(next)
                view.invalidate()
            } catch (_: Throwable) {
            } finally {
                internalEffectCall.set(false)
            }
        }

        fun createOverlayDrawable(tracked: TrackedMaterialView): ContourHighlightOverlayDrawable {
            internalShaderConstruct.set(true)
            return try {
                ContourHighlightOverlayDrawable(tracked)
            } finally {
                internalShaderConstruct.set(false)
            }
        }

        fun createAutoBlurRimHelper(): AutoBlurRimHelper {
            internalShaderConstruct.set(true)
            return try {
                AutoBlurRimHelper()
            } finally {
                internalShaderConstruct.set(false)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class AutoBlurRimHelper {
        private val shader = RuntimeShader(ContourHighlightShaderRewriter.OVERLAY_AGSL_SHADER)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = this@AutoBlurRimHelper.shader
        }
        private val clipInsets = FloatArray(4)

        fun draw(
            canvas: Canvas,
            bounds: Rect,
            view: View,
            cornerRadius: Float,
            cornerWeight: Float,
        ) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 1.0f || h <= 1.0f) return
            val isDarkMode = (
                view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                ) == Configuration.UI_MODE_NIGHT_YES
            val baseAlpha = if (isDarkMode) 0.42f else 0.50f
            val density = currentDisplayDensity()
            val lineWidthPx = density * 1.15f
            Api33Bridge.pushOverlayShaderUniforms(
                shader = shader,
                view = view,
                width = w,
                height = h,
                cornerRadius = cornerRadius,
                cornerWeight = cornerWeight,
                edgeType = 1,
                lineWidth = lineWidthPx,
                lineAlpha = baseAlpha,
            )
            val hasHollowClip = ContourHighlightShaderRewriter.computeOverlayHollowClipInsets(
                width = w,
                height = h,
                cornerRadiusPx = cornerRadius,
                cornerWeight = cornerWeight,
                edgeType = 1,
                lineWidthPx = lineWidthPx,
                density = density,
                shadowEnabled = false,
                outLTRB = clipInsets,
            )
            val save = canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            if (hasHollowClip) {
                canvas.clipOutRect(clipInsets[0], clipInsets[1], clipInsets[2], clipInsets[3])
            }
            canvas.drawRect(0.0f, 0.0f, w, h, paint)
            canvas.restoreToCount(save)
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class ContourHighlightOverlayDrawable(
        private val tracked: TrackedMaterialView,
    ) : Drawable() {
        private val shader = RuntimeShader(ContourHighlightShaderRewriter.OVERLAY_AGSL_SHADER)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = this@ContourHighlightOverlayDrawable.shader
        }
        private val clipInsets = FloatArray(4)

        override fun draw(canvas: Canvas) {
            if (!enabled || !isMaterialOverlayNeeded(tracked)) return
            val view = tracked.viewRef.get() ?: return
            val engineAOwns = synchronized(trackingLock) {
                val t = engineAActiveViews[view]
                t != null && (SystemClock.uptimeMillis() - t <= 2_500L)
            }
            if (engineAOwns) return
            var b = bounds
            if (tracked.innerBounds == null) {
                val vw = view.width
                val vh = view.height
                if (vw > 0 && vh > 0 && (b.width() != vw || b.height() != vh)) {
                    setBounds(0, 0, vw, vh)
                    b = bounds
                }
            }
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 1.0f || h <= 1.0f) return

            val edgeActive = isMaterialEdgeActive(tracked)
            val shadowActive = isMaterialShadowActive(tracked)
            val effEdgeType = if (edgeActive) tracked.edgeType else 0
            lastActiveTargetMs = SystemClock.uptimeMillis()
            Api33Bridge.pushOverlayShaderUniforms(
                shader = shader,
                view = view,
                width = w,
                height = h,
                cornerRadius = tracked.cornerRadius,
                cornerWeight = tracked.cornerWeight,
                edgeType = effEdgeType,
                lineWidth = tracked.lineWidth,
                lineAlpha = if (edgeActive) tracked.lineAlpha else 0.0f,
                shadowFadeInAlpha = tracked.shadowFadeInAlpha,
                shadowFadeWidthScale = tracked.shadowFadeWidthScale,
                shadowEnabled = shadowActive,
            )

            val hasHollowClip = ContourHighlightShaderRewriter.computeOverlayHollowClipInsets(
                width = w,
                height = h,
                cornerRadiusPx = tracked.cornerRadius,
                cornerWeight = tracked.cornerWeight,
                edgeType = effEdgeType,
                lineWidthPx = tracked.lineWidth,
                density = currentDisplayDensity(),
                shadowEnabled = shadowActive,
                outLTRB = clipInsets,
            )
            val save = canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            if (hasHollowClip) {
                canvas.clipOutRect(clipInsets[0], clipInsets[1], clipInsets[2], clipInsets[3])
            }
            canvas.drawRect(0.0f, 0.0f, w, h, paint)
            canvas.restoreToCount(save)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
