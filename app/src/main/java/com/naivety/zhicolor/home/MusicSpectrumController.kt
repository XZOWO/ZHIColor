package com.naivety.zhicolor.home

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Owns a playback-session visualizer only while its home-screen consumer is visible. */
internal class MusicSpectrumController(context: Context) {
    private val app = context.applicationContext
    private val state = MutableStateFlow(WaveformSpectrum.ZERO_BANDS)
    val bands = state.asStateFlow()
    private val loudnessState = MutableStateFlow(0f)
    /** Shared 0..1 musical dynamics; consumers must not normalize it again. */
    val loudness: StateFlow<Float> = loudnessState.asStateFlow()
    private val backgroundState = MutableStateFlow(BackgroundAudioFrame.SILENT)
    val backgroundAudio: StateFlow<BackgroundAudioFrame> = backgroundState.asStateFlow()
    data class CaptureFrame(val bands: List<Float>, val loudness: Float, val backgroundAudio: BackgroundAudioFrame)
    private val captureState = MutableStateFlow(CaptureFrame(state.value, 0f, BackgroundAudioFrame.SILENT))
    val captureFrames = captureState.asStateFlow()

    private fun publish(values: List<Float>, level: Float, background: BackgroundAudioFrame) {
        state.value = values
        loudnessState.value = level
        backgroundState.value = background
        captureState.value = CaptureFrame(values, level, background)
    }

    private fun silence() {
        session?.clearBackgroundHistory()
        publish(WaveformSpectrum.ZERO_BANDS, 0f, BackgroundAudioFrame.SILENT)
    }
    private var session: CaptureSession? = null
    private var requestedSession: Int? = null
    private var requestedRoute = ""
    private var requestedMediaKey = ""
    private var requestedPlayerPackage = ""
    @Volatile private var closed = false
    @Volatile private var spectrumBandsNeeded = true
    private var pendingRetry: Runnable? = null
    // One queue serializes every native creation/release, including rapid route and tab changes.
    private val captureThread = HandlerThread("ZHIColor-Spectrum", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    private val captureHandler = Handler(captureThread.looper)
    private val audioManager = app.getSystemService(AudioManager::class.java)
    private val routeHandler = Handler(Looper.getMainLooper())
    private var observingDevices = false
    private var outputDevices = emptySet<Int>()
    private data class VolumeSnapshot(val index: Int?, val db: Float?, val readAtMs: Long)
    @Volatile private var volumeSnapshot: VolumeSnapshot? = null
    private val volumeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ZHIColor-AudioMeta").apply { isDaemon = true }
    }
    private val volumeRefreshRunning = AtomicBoolean(false)
    private val volumeRefreshDirty = AtomicBoolean(false)
    private var observingVolume = false
    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            scheduleVolumeRefresh()
        }
    }
    private val routeChanged = Runnable {
        synchronized(this) { requestedSession?.let { replaceCapture(it, requestedRoute) } }
    }
    private val devicesCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refreshDevices()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refreshDevices()
    }

    fun setSpectrumBandsNeeded(needed: Boolean) {
        spectrumBandsNeeded = needed
    }

    private fun readStreamVolumeDb(volumeIndex: Int?): Float? {
        val manager = audioManager ?: return null
        val index = volumeIndex ?: return null
        val activeMediaDeviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                manager.getAudioDevicesForAttributes(MEDIA_ATTRIBUTES)
                    .firstOrNull { it.type != AudioDeviceInfo.TYPE_REMOTE_SUBMIX }
                    ?.type
            }.getOrNull()
        } else {
            null
        }
        val deviceType = activeMediaDeviceType ?: run {
            val devices = runCatching { manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
            val preferredTypes = buildList {
                add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(AudioDeviceInfo.TYPE_BLE_BROADCAST)
                }
                add(AudioDeviceInfo.TYPE_USB_HEADSET)
                add(AudioDeviceInfo.TYPE_USB_DEVICE)
                add(AudioDeviceInfo.TYPE_WIRED_HEADSET)
                add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
            }
            preferredTypes.firstOrNull { targetType ->
                devices.any { it.type == targetType }
            } ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        }
        return runCatching {
            manager.getStreamVolumeDb(AudioManager.STREAM_MUSIC, index, deviceType)
        }.getOrNull()
    }

    private fun readVolumeSnapshotNow(): VolumeSnapshot {
        val fresh = runCatching { audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull()
        val freshDb = readStreamVolumeDb(fresh)
        return VolumeSnapshot(fresh, freshDb, SystemClock.elapsedRealtime()).also { volumeSnapshot = it }
    }

    private fun scheduleVolumeRefresh() {
        if (closed) return
        volumeRefreshDirty.set(true)
        if (!volumeRefreshRunning.compareAndSet(false, true)) return
        runCatching {
            volumeExecutor.execute {
                try {
                    while (!closed && volumeRefreshDirty.getAndSet(false)) {
                        readVolumeSnapshotNow()
                    }
                } finally {
                    volumeRefreshRunning.set(false)
                    if (!closed && volumeRefreshDirty.get()) {
                        scheduleVolumeRefresh()
                    }
                }
            }
        }.onFailure {
            volumeRefreshRunning.set(false)
        }
    }

    private fun currentVolumeSnapshot(nowMillis: Long): VolumeSnapshot? {
        val cached = volumeSnapshot
        if (cached == null || nowMillis - cached.readAtMs >= VOLUME_CACHE_TTL_MS) {
            scheduleVolumeRefresh()
        }
        return cached
    }

    @Synchronized fun start(audioSessionId: Int, routeKey: String = "", mediaKey: String = "", playerPackage: String = "") {
        if (closed) return
        if (audioSessionId <= 0) { stop(); return }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        val target = audioSessionId
        requestedSession = target
        requestedRoute = routeKey
        requestedMediaKey = mediaKey
        requestedPlayerPackage = playerPackage
        if (!observingDevices) {
            outputDevices = currentOutputDevices()
            runCatching { audioManager?.registerAudioDeviceCallback(devicesCallback, routeHandler) }
                .onSuccess { observingDevices = true }
                .onFailure { Log.w(TAG, "Device observation unavailable", it) }
        }
        if (!observingVolume) {
            scheduleVolumeRefresh()
            runCatching {
                ContextCompat.registerReceiver(
                    app,
                    volumeReceiver,
                    IntentFilter(VOLUME_CHANGED_ACTION),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }.onSuccess { observingVolume = true }
        }
        val current = session
        if (current == null || current.audioSessionId != target || current.routeKey != routeKey || current.playerPackage != playerPackage) {
            replaceCapture(target, routeKey)
        } else if (current.mediaKey != mediaKey) {
            if (current.isLoopbackActive()) {
                replaceCapture(target, routeKey)
            } else {
                current.updateMediaKey(mediaKey)
            }
        }
    }

    @Synchronized fun stop() {
        requestedSession = null
        pendingRetry?.let(routeHandler::removeCallbacks)
        pendingRetry = null
        routeHandler.removeCallbacks(routeChanged)
        if (observingDevices) runCatching { audioManager?.unregisterAudioDeviceCallback(devicesCallback) }
        observingDevices = false
        if (observingVolume) runCatching { app.unregisterReceiver(volumeReceiver) }
        observingVolume = false
        volumeSnapshot = volumeSnapshot?.copy(readAtMs = 0L)
        val previous = session
        session = null
        silence()
        previous?.stop()
    }

    @Synchronized fun close() {
        if (closed) return
        closed = true
        stop()
        volumeExecutor.shutdown()
        captureHandler.post { captureThread.quitSafely() }
    }

    private fun currentOutputDevices() = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        // Our UID loopback adds/removes a virtual port. It is not a physical route change;
        // rebinding on that notification creates a capture -> reconnect -> release feedback loop.
        ?.filterNot { it.type == AudioDeviceInfo.TYPE_REMOTE_SUBMIX }
        ?.map { it.id }?.toSet().orEmpty()

    @Synchronized private fun refreshDevices() {
        val current = currentOutputDevices()
        if (current == outputDevices || requestedSession == null) return
        outputDevices = current
        scheduleVolumeRefresh()
        routeHandler.removeCallbacks(routeChanged)
        routeHandler.postDelayed(routeChanged, 400L)
    }

    private fun replaceCapture(audioSessionId: Int, routeKey: String, retryAttempt: Int = 0) {
        pendingRetry?.let(routeHandler::removeCallbacks)
        pendingRetry = null
        val previous = session
        silence()
        previous?.stop()
        val next = CaptureSession(audioSessionId, routeKey, requestedMediaKey, requestedPlayerPackage, retryAttempt)
        session = next
        next.start()
    }

    private inner class CaptureSession(val audioSessionId: Int, val routeKey: String, @Volatile var mediaKey: String, val playerPackage: String, val retryAttempt: Int) {
        private val handler = captureHandler
        @Volatile private var stopped = false
        private var effect: Visualizer? = null
        private var frames = 0
        private var signalFrames = 0
        private var lastFrameAt = 0L
        private var staleQuietSent = false
        private var waveformRms = 0f
        private val dynamics = MusicDynamics()
        private var dynamicsActive = false
        private val backgroundCalibrator = BackgroundLoudnessCalibrator()
        private val backgroundHistory = ArrayDeque<BackgroundAudioFrame>()
        fun clearBackgroundHistory() = backgroundHistory.clear()
        private val spectrum = WaveformSpectrum()
        private val silencePolicy = SilentCapturePolicy()
        private var loopback: RootPlaybackCapture? = null
        @Volatile private var loopbackActive = false
        fun isLoopbackActive(): Boolean = loopbackActive
        fun updateMediaKey(nextMediaKey: String) {
            mediaKey = nextMediaKey
            handler.post {
                if (stopped) return@post
                dynamics.reset()
                dynamicsActive = false
                backgroundCalibrator.reset()
                synchronized(this@MusicSpectrumController) {
                    if (session === this@CaptureSession) {
                        backgroundHistory.clear()
                    }
                }
            }
        }
        private val loopbackTimeout = Runnable {
            if (!loopbackActive) { loopback?.close(); loopback = null }
        }
        private var measurementEnabled = false
        private val measurement = Visualizer.MeasurementPeakRms()
        private val staleCheck = object : Runnable {
            override fun run() {
                if (stopped) return
                if (!staleQuietSent && SystemClock.elapsedRealtime() - lastFrameAt > 500L) {
                    val nowNanos = SystemClock.elapsedRealtimeNanos()
                    synchronized(this@MusicSpectrumController) {
                        if (session === this@CaptureSession) {
                            staleQuietSent = true
                            val quietFrame = BackgroundAudioFrame.SILENT.copy(timestampNanos = nowNanos)
                            if (backgroundHistory.lastOrNull()?.timestampNanos?.let { it >= nowNanos } == true) {
                                backgroundHistory.clear()
                            }
                            backgroundHistory.addLast(quietFrame)
                            while (backgroundHistory.size > 4) backgroundHistory.removeFirst()
                            publish(WaveformSpectrum.ZERO_BANDS, 0f, quietFrame.copy(history = backgroundHistory.toList()))
                            waveformRms = 0f
                        }
                    }
                }
                handler.postDelayed(this, 250L)
            }
        }

        fun start() {
            handler.post {
                if (stopped) return@post
                if (volumeSnapshot == null) readVolumeSnapshotNow()
                try {
                    val visualizer = Visualizer(audioSessionId)
                    effect = visualizer
                    val range = Visualizer.getCaptureSizeRange()
                    visualizer.captureSize = 1024.coerceIn(range[0], range[1])
                    check(visualizer.setScalingMode(Visualizer.SCALING_MODE_NORMALIZED) == Visualizer.SUCCESS)
                    measurementEnabled = runCatching {
                        visualizer.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS) == Visualizer.SUCCESS
                    }.getOrDefault(false)
                    val listener = object : Visualizer.OnDataCaptureListener {
                        override fun onFftDataCapture(visualizer: Visualizer, fft: ByteArray, samplingRate: Int) = Unit
                        override fun onWaveFormDataCapture(visualizer: Visualizer, waveform: ByteArray, samplingRate: Int) {
                            if (stopped || loopbackActive) return
                            val capturedAtNanos = SystemClock.elapsedRealtimeNanos()
                            val computeBands = spectrumBandsNeeded
                            val capture = spectrum.analyze(waveform, samplingRate, computeBands = computeBands)
                            waveformRms = capture.rms
                            val meter = readRawMeter(visualizer)
                            val background = capture.backgroundAudio.copy(timestampNanos = capturedAtNanos)
                            acceptFrame(capture.bands, capture.rms, meter?.first, meter?.second, "visualizer", background, waveform.size, computeBands)
                        }
                    }
                    check(visualizer.setDataCaptureListener(listener, minOf(60_000, Visualizer.getMaxCaptureRate()), true, false) == Visualizer.SUCCESS)
                    check(visualizer.setEnabled(true) == Visualizer.SUCCESS)
                    lastFrameAt = SystemClock.elapsedRealtime()
                    handler.postDelayed(staleCheck, 250L)
                    Log.i(TAG, "started session=$audioSessionId route=$routeKey captureSize=${visualizer.captureSize} meter=${if (measurementEnabled) "measurement" else "waveform"}")
                } catch (error: Exception) {
                    Log.w(TAG, "Visualization unavailable session=$audioSessionId", error)
                    release()
                    stopped = true
                    synchronized(this@MusicSpectrumController) {
                        if (session === this@CaptureSession) {
                            session = null
                            silence()
                            if (!closed && requestedSession == audioSessionId && requestedRoute == routeKey && retryAttempt < 3) {
                                val retry = Runnable {
                                    synchronized(this@MusicSpectrumController) {
                                        pendingRetry = null
                                        if (!closed && session == null && requestedSession == audioSessionId && requestedRoute == routeKey) {
                                            replaceCapture(audioSessionId, routeKey, retryAttempt + 1)
                                        }
                                    }
                                }
                                pendingRetry = retry
                                routeHandler.postDelayed(retry, 500L shl retryAttempt)
                            }
                        }
                    }
                }
            }
        }

        fun stop() {
            stopped = true
            handler.post { release() }
        }

        private fun acceptFrame(
            values: List<Float>,
            rms: Float,
            rawRms: Float?,
            rawPeak: Float?,
            source: String,
            background: BackgroundAudioFrame,
            captureSize: Int = 2048,
            computeBands: Boolean = true,
        ) {
            if (stopped) return
            val now = SystemClock.elapsedRealtime()
            val dt = if (lastFrameAt > 0L) (now - lastFrameAt).coerceAtLeast(0L) / 1_000f else 0.05f
            val volSnap = currentVolumeSnapshot(now)
            val volume = volSnap?.index
            val streamDb = volSnap?.db
            val outBands: List<Float>
            val outLoudness: Float
            val outOnset: Float
            val outReference: Float
            if (computeBands) {
                dynamicsActive = true
                val frame = dynamics.process(values, rms, rawRms, rawPeak, dt, volume)
                outBands = frame.bands
                outLoudness = frame.loudness
                outOnset = frame.onset
                outReference = frame.reference
            } else {
                if (dynamicsActive) {
                    dynamics.reset()
                    dynamicsActive = false
                }
                outBands = WaveformSpectrum.ZERO_BANDS
                outLoudness = 0f
                outOnset = 0f
                outReference = 0f
            }
            val resolvedBackground = if (source == "visualizer") {
                backgroundCalibrator.calibrate(
                    rawFrame = background,
                    capturedRms = rms,
                    rawRms = rawRms,
                    rawPeak = rawPeak,
                    elapsedSeconds = dt,
                    outputVolume = volume,
                    streamVolumeDb = streamDb,
                    capturedAtNanos = background.timestampNanos,
                    captureSize = captureSize,
                )
            } else {
                background
            }
            lastFrameAt = now
            staleQuietSent = false
            synchronized(this@MusicSpectrumController) {
                if (session !== this@CaptureSession || stopped) return
                val raw = if (volume == 0) BackgroundAudioFrame.SILENT.copy(
                    timestampNanos = resolvedBackground.timestampNanos) else resolvedBackground.copy(history = emptyList())
                if (backgroundHistory.lastOrNull()?.timestampNanos?.let { it >= raw.timestampNanos } == true) backgroundHistory.clear()
                backgroundHistory.addLast(raw)
                while (backgroundHistory.size > 4) backgroundHistory.removeFirst()
                publish(outBands, outLoudness, raw.copy(history = backgroundHistory.toList()))
            }
            frames++
            val peak = if (computeBands) (outBands.maxOrNull() ?: 0f) else 0f
            if (peak > 0f || (!computeBands && (rms > 0.000001f || resolvedBackground.level > 0f))) signalFrames++
            if (frames % 30 == 0) Log.d(TAG, "session=$audioSessionId frames=$frames signalFrames=$signalFrames peak=$peak rawRms=$rawRms normalizedRms=$rms bgLevel=${resolvedBackground.level} loudness=$outLoudness onset=$outOnset reference=$outReference volume=$volume streamDb=$streamDb dt=$dt bands=$computeBands source=$source")
            if (source == "visualizer" && silencePolicy.observe(rms, rawRms, dt, volume)) startLoopback()
        }

        private fun startLoopback() {
            if (stopped || loopback != null || playerPackage.isBlank()) return
            val uid = runCatching { app.packageManager.getApplicationInfo(playerPackage, 0).uid }.getOrNull() ?: return
            if (uid < 10000) return
            Log.i(TAG, "silent session=$audioSessionId; testing playback loopback uid=$uid")
            loopback = RootPlaybackCapture(app, uid, onFrame = { values, rms, peak, background ->
                handler.post {
                    if (!stopped && loopback != null && (rms > 0.000001f || loopbackActive)) {
                        if (!loopbackActive) {
                            loopbackActive = true
                            handler.removeCallbacks(loopbackTimeout)
                            // Detach Visualizer immediately so effect and DuplicatingThread never coexist.
                            releaseVisualizer()
                            dynamics.reset()
                            dynamicsActive = false
                            backgroundCalibrator.reset()
                            silence()
                            lastFrameAt = 0L
                            Log.i(TAG, "playback loopback active session=$audioSessionId uid=$uid")
                        }
                        val computeBands = spectrumBandsNeeded
                        acceptFrame(
                            if (computeBands) values else WaveformSpectrum.ZERO_BANDS,
                            rms,
                            rms,
                            peak,
                            "uid-loopback",
                            background,
                            computeBands = computeBands,
                        )
                    }
                }
            }, onEnded = {
                handler.post {
                    if (!stopped && loopbackActive) {
                        loopbackActive = false
                        dynamics.reset()
                        dynamicsActive = false
                        backgroundCalibrator.reset()
                        silence()
                        lastFrameAt = 0L
                        Log.i(TAG, "playback loopback released session=$audioSessionId")
                    }
                }
            }).also { it.start() }
            handler.postDelayed(loopbackTimeout, 5_000L)
        }

        private fun readRawMeter(visualizer: Visualizer): Pair<Float, Float>? {
            if (measurementEnabled) {
                val status = runCatching { visualizer.getMeasurementPeakRms(measurement) }
                    .getOrDefault(Visualizer.ERROR)
                if (status == Visualizer.SUCCESS) return LoudnessLevel.fromMillibels(measurement.mRms) to LoudnessLevel.fromMillibels(measurement.mPeak)
                measurementEnabled = false
                Log.i(TAG, "RMS measurement unavailable session=$audioSessionId status=$status; using waveform RMS")
            }
            return null
        }

        private fun releaseVisualizer() {
            effect?.let { visualizer ->
                runCatching { visualizer.setEnabled(false) }
                runCatching { visualizer.setDataCaptureListener(null, 0, false, false) }
                runCatching { visualizer.release() }
            }
            effect = null
        }

        private fun release() {
            handler.removeCallbacks(staleCheck)
            handler.removeCallbacks(loopbackTimeout)
            loopback?.close()
            loopback = null
            loopbackActive = false
            releaseVisualizer()
            waveformRms = 0f
            Log.i(TAG, "released session=$audioSessionId frames=$frames signalFrames=$signalFrames")
        }
    }

    private companion object {
        const val TAG = "ZHIColorSpectrum"
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        const val VOLUME_CACHE_TTL_MS = 3_000L
        val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}
