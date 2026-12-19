package com.naivety.zhicolor.advanced

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.ui.graphics.ImageBitmap
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.graphics.asImageBitmap
import com.naivety.zhicolor.bridge.AppleBackdropGlowColorPolicy
import com.naivety.zhicolor.bridge.LockscreenAppleContrastPolicy
import com.naivety.zhicolor.bridge.advanced.AdvancedBackdrop
import com.naivety.zhicolor.home.BackgroundAudioFrame
import com.naivety.zhicolor.ui.components.background.ArtworkGlRenderer
import java.util.concurrent.atomic.AtomicReference
import java.util.function.IntConsumer
import kotlin.math.abs

/**
 * Native content surface for an existing SystemUI view. It can be attached normally or be
 * manually measured, laid out and drawn from the native view's draw(Canvas) transaction.
 * The caller owns visibility, native alpha/matrices/clips and invalidation of that host.
 */
class AdvancedMusicBackdrop(hostContext: Context, private val moduleContext: Context) :
    View(hostContext), AdvancedBackdrop {
    private val main = Handler(Looper.getMainLooper())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val destination = Rect()
    private var sourceArtwork: Bitmap? = null
    private var sourceTrack = ""
    private var offeredArtwork: Bitmap? = null
    private var offeredGeneration = 0
    private var offeredTrack = ""
    private var offeredRevision = 0L
    private var preparedRevision = -1L
    private var queuedRevision = -1L
    private var artworkWorker: ArtworkPreparationWorker? = null
    @Volatile private var image: ImageBitmap? = null
    private var displayed: Bitmap? = null
    private var retiring: Bitmap? = null
    @Volatile private var ready = false
    private var playing = false
    private var playback = PlaybackCaptureRequest(0, "", "", "")
    private var dynamicBackground = true
    private var audioReactive = true
    private var reducedMotion = false
    @Volatile private var active = false
    @Volatile private var staticVisible = false
    @Volatile private var released = false
    private val canPrepareOrDeliver: Boolean get() = active || staticVisible
    @Volatile private var rendererGeneration = 0L
    private var renderer: ArtworkGlRenderer? = null
    private var rendererWidth = 0
    private var rendererHeight = 0
    private var failedArtwork: ImageBitmap? = null
    private var bands = List(AudioFramePolicy.BAND_COUNT) { 0f }
    private var backgroundAudio = BackgroundAudioFrame.SILENT
    private var invalidateCallback: Runnable? = null
    private var glowColorCallback: IntConsumer? = null
    private var luminanceCallback: AdvancedBackdrop.BackdropLuminanceCallback? = null
    private var prepareRetryCount = 0
    private var lastGlowColor = 0
    private var lastGlowSampledAtMs = 0L
    private var glowArtworkChangedAtMs = 0L
    private var glowSampleSource: Bitmap? = null
    private var lastLyricsLuminance = -1f
    private var lastCardLuminance = -1f
    private var lastLuminanceSampledAtMs = 0L
    private var luminanceSampleSource: Bitmap? = null
    private val glowSamples = IntArray(AppleBackdropGlowColorPolicy.SAMPLE_COUNT)
    private val retryPrepare = Runnable {
        if (!released && canPrepareOrDeliver) {
            prepareArtwork()
        }
    }
    private data class Prepared(val bitmap: Bitmap, val artwork: ImageBitmap, val generation: Long)
    private val pending = AtomicReference<Prepared?>(null)
    private val audio = AudioDynamicsClient(hostContext, moduleContext.applicationInfo.uid) { values, _, background ->
        bands = values
        backgroundAudio = background
        updateRenderer()
    }

    private val deliver = Runnable {
        val prepared = pending.getAndSet(null)
        if (prepared != null) {
            if (!released && canPrepareOrDeliver && prepared.generation == rendererGeneration && prepared.artwork === image) {
                val previousDisplayed = displayed
                val previousRetiring = retiring
                displayed = prepared.bitmap
                retiring = if (previousDisplayed !== prepared.bitmap) previousDisplayed else null
                if (previousRetiring != null && previousRetiring !== displayed && previousRetiring !== retiring) {
                    renderer?.recycleFrame(previousRetiring)
                }
                ready = true
                invalidateContent()
                sampleAndDispatchBackdropMetrics(prepared.bitmap)
            } else {
                renderer?.recycleFrame(prepared.bitmap)
            }
        }
    }

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun setPlayback(artwork: Bitmap?, playing: Boolean, audioSessionId: Int,
                             route: String?, packageName: String?, trackKey: String?) = onMain {
        if (released) return@onMain
        this.playing = playing
        reducedMotion = !ValueAnimator.areAnimatorsEnabled()
        playback = PlaybackCaptureRequest(audioSessionId, route.orEmpty(), trackKey.orEmpty(), packageName.orEmpty())
        val valid = artwork?.takeUnless { it.isRecycled }
        val identity = packageName.orEmpty() + '\u0000' + trackKey.orEmpty()
        val generation = valid?.generationId ?: 0
        if (offeredArtwork !== valid || offeredGeneration != generation || offeredTrack != identity) {
            offeredArtwork = valid
            offeredGeneration = generation
            offeredTrack = identity
            offeredRevision++
            prepareRetryCount = 0
            main.removeCallbacks(retryPrepare)
            if (valid == null) {
                stopArtworkPreparation()
                sourceArtwork = null
                image = null
                stopRenderer()
                displayed = null
                retiring = null
                clearBackdropMetrics()
                invalidateContent()
            }
        }
        synchronize()
    }

    override fun setActive(active: Boolean) = onMain {
        if (released || this.active == active) return@onMain
        this.active = active
        if (active) reducedMotion = !ValueAnimator.areAnimatorsEnabled()
        synchronize()
        renderer?.setActive(active)
        if (!canPrepareOrDeliver) {
            stopArtworkPreparation()
            failedArtwork = null
        }
    }

    override fun setStaticVisible(visible: Boolean) = onMain {
        if (released || this.staticVisible == visible) return@onMain
        this.staticVisible = visible
        if (visible) reducedMotion = !ValueAnimator.areAnimatorsEnabled()
        synchronize()
        if (!canPrepareOrDeliver) {
            stopArtworkPreparation()
            failedArtwork = null
        }
    }

    override fun setOptions(dynamicBackground: Boolean, audioReactive: Boolean) = onMain {
        if (released) return@onMain
        this.dynamicBackground = dynamicBackground
        this.audioReactive = audioReactive
        reducedMotion = !ValueAnimator.areAnimatorsEnabled()
        synchronize()
    }

    override fun setInvalidateCallback(callback: Runnable?) = onMain { invalidateCallback = callback }

    override fun setGlowColorCallback(callback: IntConsumer?) = onMain {
        glowColorCallback = callback
        if (callback != null && canPrepareOrDeliver && !released) {
            val current = displayed
            if (current != null && !current.isRecycled) {
                lastGlowSampledAtMs = 0L
                glowSampleSource = null
                sampleAndDispatchBackdropMetrics(current)
            }
        }
    }

    override fun setBackdropLuminanceCallback(
        callback: AdvancedBackdrop.BackdropLuminanceCallback?
    ) = onMain {
        luminanceCallback = callback
        if (callback != null && canPrepareOrDeliver && !released) {
            val current = displayed
            if (current != null && !current.isRecycled) {
                lastLuminanceSampledAtMs = 0L
                luminanceSampleSource = null
                lastLyricsLuminance = -1f
                lastCardLuminance = -1f
                sampleAndDispatchBackdropMetrics(current)
            }
        }
    }

    override fun isReady(): Boolean = !released && displayed?.isRecycled == false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        destination.set(0, 0, w, h)
        if (canPrepareOrDeliver && renderer != null) {
            renderer?.resize(w, h)
            rendererWidth = w; rendererHeight = h
        }
        synchronize()
    }

    private fun synchronize() {
        if (renderer?.isReleased() == true) {
            failedArtwork = image
            stopRenderer()
            invalidateContent()
        }
        audio.update(if (active && playing && dynamicBackground && audioReactive && !reducedMotion &&
                image != null && image !== failedArtwork && playback.sessionId > 0) playback else null)
        prepareArtwork()
        if (canPrepareOrDeliver && renderer == null && image != null && image !== failedArtwork &&
            preparedRevision == offeredRevision && width > 0 && height > 0) {
            val generation = ++rendererGeneration
            rendererWidth = width; rendererHeight = height
            // Keep module assets, not SystemUI assets. createPackageContext may have no
            // applicationContext; this renderer intentionally uses the supplied context.
            // Use the same rendered-frame transition as ArtworkMusicBackground, not the
            // former advanced-mode pre-blur artwork blend.
            var created: ArtworkGlRenderer? = null
            created = ArtworkGlRenderer(
                moduleContext,
                width,
                height,
                resources.displayMetrics.density,
                initialRunning = active,
            ) { bitmap, artwork, _ ->
                if (released || !canPrepareOrDeliver || generation != rendererGeneration || artwork !== image) {
                    created?.recycleFrame(bitmap)
                } else {
                    pending.getAndSet(Prepared(bitmap, artwork, generation))?.bitmap?.let { created?.recycleFrame(it) }
                    main.removeCallbacks(deliver)
                    main.post(deliver)
                }
            }
            renderer = created
        }
        updateRenderer()
    }

    private fun prepareArtwork() {
        val offered = offeredArtwork ?: return
        if (!canPrepareOrDeliver || released || preparedRevision == offeredRevision || queuedRevision == offeredRevision) return
        val worker = artworkWorker ?: ArtworkPreparationWorker(sourceArtwork, sourceTrack) { revision, bitmap, track ->
            if (!released && revision == offeredRevision) {
                if (queuedRevision == revision) {
                    queuedRevision = -1L
                }
                if (canPrepareOrDeliver) {
                    if (bitmap != null) {
                        prepareRetryCount = 0
                        preparedRevision = revision
                        if (sourceArtwork !== bitmap) {
                            sourceArtwork = bitmap
                            image = bitmap.asImageBitmap()
                            glowArtworkChangedAtMs = if (lastGlowColor != 0) SystemClock.uptimeMillis() else 0L
                            pending.getAndSet(null)?.bitmap?.let { renderer?.recycleFrame(it) }
                        }
                        sourceTrack = track
                        synchronize()
                        if (!active) stopArtworkPreparation()
                    } else if (prepareRetryCount < 3 && offeredArtwork != null) {
                        prepareRetryCount++
                        main.removeCallbacks(retryPrepare)
                        main.postDelayed(retryPrepare, 200L)
                    }
                }
            } else if (queuedRevision == revision) {
                queuedRevision = -1L
            }
        }.also { artworkWorker = it }
        queuedRevision = offeredRevision
        worker.prepare(offeredRevision, offered, offeredGeneration, offeredTrack)
    }

    private fun stopArtworkPreparation() {
        main.removeCallbacks(retryPrepare)
        prepareRetryCount = 0
        artworkWorker?.close()
        artworkWorker = null
        queuedRevision = -1L
    }

    private fun sampleAndDispatchBackdropMetrics(bitmap: Bitmap) {
        val glowCb = glowColorCallback
        val lumCb = luminanceCallback
        if (glowCb == null && lumCb == null) return
        if (released || !canPrepareOrDeliver || bitmap.isRecycled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) return
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return

        val now = SystemClock.uptimeMillis()
        val glowArtworkChanged = glowSampleSource !== sourceArtwork
        if (glowArtworkChanged && lastGlowColor != 0) {
            glowSampleSource = sourceArtwork
            glowArtworkChangedAtMs = now
        }
        val lumArtworkChanged = luminanceSampleSource !== sourceArtwork
        val inTrackWave = glowArtworkChangedAtMs > 0L && now - glowArtworkChangedAtMs <= 1650L
        val glowIntervalMs = if (inTrackWave) 160L else 450L
        val needGlow = glowCb != null && (
            lastGlowColor == 0
                || (inTrackWave && now - glowArtworkChangedAtMs >= 180L && now - lastGlowSampledAtMs >= glowIntervalMs)
                || (!inTrackWave && now - lastGlowSampledAtMs >= glowIntervalMs)
        )
        val needLum = lumCb != null && (lumArtworkChanged || lastLyricsLuminance < 0f || now - lastLuminanceSampledAtMs >= 240L)
        if (!needGlow && !needLum) return

        val cols = AppleBackdropGlowColorPolicy.GRID_COLS
        val rows = AppleBackdropGlowColorPolicy.GRID_ROWS
        var idx = 0
        for (row in 0 until rows) {
            val py = (((row + 0.5f) * height) / rows).toInt().coerceIn(0, height - 1)
            for (col in 0 until cols) {
                val px = (((col + 0.5f) * width) / cols).toInt().coerceIn(0, width - 1)
                glowSamples[idx++] = bitmap.getPixel(px, py)
            }
        }

        if (needGlow) {
            val cb = glowCb
            val immediate = lastGlowColor == 0
            glowSampleSource = sourceArtwork
            lastGlowSampledAtMs = now
            val extracted = AppleBackdropGlowColorPolicy.extractGlowColor(glowSamples, cols, rows)
            if (extracted != 0) {
                if (immediate || AppleBackdropGlowColorPolicy.isSignificantColorChange(lastGlowColor, extracted)) {
                    val blended = if (immediate) {
                        extracted
                    } else {
                        val candidate = AppleBackdropGlowColorPolicy.blendGlowColor(lastGlowColor, extracted, 0.38f)
                        if (candidate == lastGlowColor) extracted else candidate
                    }
                    lastGlowColor = blended
                    cb.accept(blended)
                }
            }
        }

        if (needLum) {
            val cb = lumCb!!
            luminanceSampleSource = sourceArtwork
            lastLuminanceSampledAtMs = now
            val zones = LockscreenAppleContrastPolicy.sampleBackdropZoneLuminance(glowSamples, cols, rows)
            val immediate = lumArtworkChanged || lastLyricsLuminance < 0f || lastCardLuminance < 0f
            if (immediate
                || abs(zones.lyricsLuminance - lastLyricsLuminance) >= 0.02f
                || abs(zones.cardLuminance - lastCardLuminance) >= 0.02f
            ) {
                lastLyricsLuminance = zones.lyricsLuminance
                lastCardLuminance = zones.cardLuminance
                cb.onLuminance(zones.lyricsLuminance, zones.cardLuminance)
            }
        }
    }

    private fun clearBackdropMetrics() {
        glowSampleSource = null
        lastGlowSampledAtMs = 0L
        glowArtworkChangedAtMs = 0L
        if (lastGlowColor != 0) {
            lastGlowColor = 0
            glowColorCallback?.accept(0)
        }
        luminanceSampleSource = null
        lastLuminanceSampledAtMs = 0L
        if (lastLyricsLuminance >= 0f || lastCardLuminance >= 0f) {
            lastLyricsLuminance = -1f
            lastCardLuminance = -1f
            luminanceCallback?.onLuminance(-1f, -1f)
        }
    }

    private fun updateRenderer() {
        if (!canPrepareOrDeliver) return
        val artwork = image ?: return
        if (renderer != null && (rendererWidth != width || rendererHeight != height)) {
            renderer?.resize(width, height)
            rendererWidth = width; rendererHeight = height
        }
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val animate = active && playing && dynamicBackground
        val useAudio = active && audioReactive
        renderer?.update(artwork, if (useAudio) bands else emptyList(),
            animate, dark, reducedMotion || !dynamicBackground, sourceTrack,
            if (useAudio) backgroundAudio else BackgroundAudioFrame.SILENT)
    }

    private fun stopRenderer() {
        ready = false
        rendererGeneration++
        renderer?.release()
        renderer = null
        main.removeCallbacks(deliver)
        pending.getAndSet(null)
        retiring = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val frame = displayed
        if (frame != null && !frame.isRecycled) canvas.drawBitmap(frame, null, destination, paint)
    }

    private fun invalidateContent() {
        invalidate()
        invalidateCallback?.run()
    }

    override fun release() = onMain {
        if (released) return@onMain
        released = true
        active = false
        staticVisible = false
        main.removeCallbacks(retryPrepare)
        clearBackdropMetrics()
        glowColorCallback = null
        luminanceCallback = null
        audio.release()
        stopRenderer()
        stopArtworkPreparation()
        displayed = null
        retiring = null
        image = null
        sourceArtwork = null
        offeredArtwork = null
        invalidateCallback = null
    }

    private inline fun onMain(crossinline action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post { action() }
    }
}
