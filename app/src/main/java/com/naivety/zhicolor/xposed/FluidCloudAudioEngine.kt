package com.naivety.zhicolor.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Choreographer
import androidx.core.content.ContextCompat
import com.naivety.zhicolor.advanced.AudioDynamicsClient
import com.naivety.zhicolor.advanced.AudioDynamicsProtocol
import com.naivety.zhicolor.advanced.PlaybackCaptureRequest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Shared SystemUI audio-dynamics driver for collapsed Fluid Cloud and replaced media-card icons.
 * Ensures only a single AudioDynamicsClient subscription and Choreographer loop run in SystemUI.
 */
internal object FluidCloudAudioEngine {
    interface Consumer {
        fun wantsAudioCapture(): Boolean
        fun hasVisibleTargets(): Boolean
        fun invalidateTargets()
    }

    private const val SESSION_REFRESH_MS = 1_500L

    private val initialized = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    private val consumers = CopyOnWriteArraySet<Consumer>()

    private val animator = FluidCloudAudioPolicy.FluidCloudBarAnimator()
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val barRect = RectF()

    @Volatile private var interactive = true
    @Volatile private var appContext: Context? = null
    @Volatile private var monitoring = false
    @Volatile private var capturing = false
    @Volatile private var playbackCallbackRegistered = false

    private var audioClient: AudioDynamicsClient? = null
    private var resolvedModuleUid: Int? = null
    private var currentPlayback: PlaybackCaptureRequest? = null
    private var choreographerRunning = false
    private var lastFrameNanos = 0L

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            if (!monitoring || !interactive) return
            refreshPlaybackSessionNow()
        }
    }

    private val sessionRefreshRunnable = object : Runnable {
        override fun run() {
            if (!monitoring || !interactive) return
            refreshPlaybackSessionNow()
            main.postDelayed(this, SESSION_REFRESH_MS)
        }
    }

    private val frameCallback: Choreographer.FrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            choreographerRunning = false
            val activeConsumerWants = interactive && consumers.any { it.wantsAudioCapture() }
            if (!activeConsumerWants) {
                stopMonitoring(immediateReset = !interactive)
                if (!interactive) {
                    consumers.forEach { it.invalidateTargets() }
                }
                return
            }

            val dt = if (lastFrameNanos > 0L && frameTimeNanos > lastFrameNanos) {
                (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
            } else {
                1f / 60f
            }
            lastFrameNanos = frameTimeNanos

            val keepAnimating = animator.step(dt)
            for (consumer in consumers) {
                if (consumer.hasVisibleTargets()) {
                    consumer.invalidateTargets()
                }
            }
            if (keepAnimating || capturing) {
                scheduleNextFrame()
            } else {
                lastFrameNanos = 0L
            }
        }
    }

    fun initialize(context: Context) {
        val app = context.applicationContext ?: context
        if (appContext == null) appContext = app
        if (!initialized.compareAndSet(false, true)) return
        interactive = runCatching { app.getSystemService(PowerManager::class.java)?.isInteractive != false }
            .getOrDefault(true)
        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        when (intent.action) {
                            Intent.ACTION_SCREEN_OFF -> {
                                interactive = false
                                onMain { refreshState() }
                            }
                            Intent.ACTION_SCREEN_ON -> {
                                interactive = true
                                onMain { refreshState() }
                            }
                        }
                    }
                },
                screenFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.onFailure {
            initialized.set(false)
        }
    }

    fun updateContext(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext ?: context
        }
    }

    fun isInteractive(): Boolean = interactive

    fun isMonitoring(): Boolean = monitoring

    fun registerConsumer(consumer: Consumer) {
        consumers.add(consumer)
        onMain { refreshState() }
    }

    fun requestRefresh() {
        onMain { refreshState() }
    }

    fun refreshState() {
        val anyCaptureWanted = consumers.any { it.wantsAudioCapture() }
        val shouldMonitor = interactive && anyCaptureWanted
        if (shouldMonitor) {
            startMonitoring()
        } else {
            stopMonitoring(immediateReset = !interactive || !anyCaptureWanted)
            if (consumers.any { it.hasVisibleTargets() }) {
                consumers.forEach { it.invalidateTargets() }
            }
        }
    }

    fun drawBars(
        canvas: Canvas,
        left: Float,
        top: Float,
        availW: Float,
        availH: Float,
        color: Int,
        colorFilter: ColorFilter?,
    ) {
        if (availW <= 0f || availH <= 0f) return
        val size = minOf(availW, availH)
        val originX = left + (availW - size) * 0.5f
        val originY = top + (availH - size) * 0.5f
        val barW = FluidCloudAudioPolicy.BAR_WIDTH * size
        val halfW = barW * 0.5f
        val cy = originY + FluidCloudAudioPolicy.BAR_CENTER_Y * size
        barPaint.color = color
        barPaint.colorFilter = colorFilter
        for (i in 0 until FluidCloudAudioPolicy.BAR_COUNT) {
            val cx = originX + FluidCloudAudioPolicy.BAR_CENTER_X[i] * size
            val halfH = FluidCloudAudioPolicy.barHeightFraction(animator.levels[i]) * size * 0.5f
            barRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
            canvas.drawRoundRect(barRect, halfW, halfW, barPaint)
        }
    }

    private fun startMonitoring() {
        val ctx = appContext ?: return
        if (ensureAudioClient(ctx) == null) return
        if (!monitoring) {
            monitoring = true
            registerPlaybackCallback(ctx)
            main.removeCallbacks(sessionRefreshRunnable)
            main.post(sessionRefreshRunnable)
            scheduleNextFrame()
        }
    }

    private fun stopMonitoring(immediateReset: Boolean) {
        if (monitoring) {
            monitoring = false
            main.removeCallbacks(sessionRefreshRunnable)
            unregisterPlaybackCallback()
        }
        if (capturing || currentPlayback != null) {
            capturing = false
            currentPlayback = null
            audioClient?.update(null)
        }
        if (immediateReset) {
            animator.resetImmediate()
            if (choreographerRunning) {
                Choreographer.getInstance().removeFrameCallback(frameCallback)
                choreographerRunning = false
            }
            lastFrameNanos = 0L
        } else {
            animator.clearTarget()
            if (interactive && consumers.any { it.hasVisibleTargets() }) {
                scheduleNextFrame()
            }
        }
    }

    private fun refreshPlaybackSessionNow() {
        val ctx = appContext ?: return
        SystemUIMediaBridge.resolveActivePlayback(ctx) { resolved ->
            main.post {
                if (!monitoring || !interactive) return@post
                if (resolved != null) {
                    capturing = true
                    if (resolved != currentPlayback) {
                        currentPlayback = resolved
                        audioClient?.update(resolved)
                    }
                    scheduleNextFrame()
                } else {
                    if (capturing || currentPlayback != null) {
                        capturing = false
                        currentPlayback = null
                        audioClient?.update(null)
                        animator.clearTarget()
                        if (consumers.any { it.hasVisibleTargets() }) {
                            scheduleNextFrame()
                        }
                    }
                }
            }
        }
    }

    private fun registerPlaybackCallback(context: Context) {
        if (playbackCallbackRegistered) return
        val audioManager = context.getSystemService(AudioManager::class.java) ?: return
        runCatching {
            audioManager.registerAudioPlaybackCallback(playbackCallback, main)
            playbackCallbackRegistered = true
        }
    }

    private fun unregisterPlaybackCallback() {
        if (!playbackCallbackRegistered) return
        playbackCallbackRegistered = false
        val audioManager = appContext?.getSystemService(AudioManager::class.java) ?: return
        runCatching { audioManager.unregisterAudioPlaybackCallback(playbackCallback) }
    }

    private fun ensureAudioClient(context: Context): AudioDynamicsClient? {
        audioClient?.let { return it }
        val uid = resolvedModuleUid ?: runCatching {
            context.packageManager.getApplicationInfo(AudioDynamicsProtocol.PACKAGE, 0).uid
        }.getOrNull()?.also { resolvedModuleUid = it } ?: return null
        return AudioDynamicsClient(context, uid, wantRawBackground = false) { bands, loudness, _ ->
            if (!monitoring || !interactive || !capturing) return@AudioDynamicsClient
            animator.setTarget(bands, loudness)
            scheduleNextFrame()
        }.also { audioClient = it }
    }

    private fun scheduleNextFrame() {
        if (choreographerRunning) return
        choreographerRunning = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post { action() }
    }
}
