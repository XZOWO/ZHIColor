package com.naivety.zhicolor.ui.components.background

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.naivety.zhicolor.home.BackgroundAudioFrame
import com.naivety.zhicolor.ui.theme.AdaptiveAccentPolicy
import com.itos.coui.theme.CouiTheme
import com.naivety.zhicolor.ui.theme.BackdropLuminanceSnapshot
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/** The GPU's final blurred frame is drawn by Compose, shared by cards, tabs and portals. */
@Composable
internal fun ArtworkMusicBackground(
    artwork: ImageBitmap?,
    bands: List<Float> = emptyList(),
    playing: Boolean,
    active: Boolean,
    modifier: Modifier = Modifier,
    onArtworkReady: (ImageBitmap) -> Unit = {},
    backgroundAudio: BackgroundAudioFrame = BackgroundAudioFrame.SILENT,
    trackKey: String? = null,
    backgroundAudioProvider: (() -> BackgroundAudioFrame)? = null,
    onBackdropLuminance: ((BackdropLuminanceSnapshot) -> Unit)? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val dark = isSystemInDarkTheme()
    val reducedMotion = !ValueAnimator.areAnimatorsEnabled()
    var dimensions by remember { mutableStateOf(IntSize.Zero) }
    val latestFrameRef = remember { AtomicReference<ImageBitmap?>(null) }
    var hasFrame by remember { mutableStateOf(false) }
    val frameTick = remember { mutableIntStateOf(0) }
    var renderer by remember { mutableStateOf<ArtworkGlRenderer?>(null) }
    val latestReady by rememberUpdatedState(onArtworkReady)
    val latestArtwork by rememberUpdatedState(artwork)
    val latestBands by rememberUpdatedState(bands)
    val latestBackgroundAudio by rememberUpdatedState(backgroundAudio)
    val latestTrackKey by rememberUpdatedState(trackKey)
    val latestPlaying by rememberUpdatedState(playing)
    val latestDark by rememberUpdatedState(dark)
    val latestReduced by rememberUpdatedState(reducedMotion)
    val latestActive by rememberUpdatedState(active)
    val latestDimensions by rememberUpdatedState(dimensions)
    val latestLuminance by rememberUpdatedState(onBackdropLuminance)
    val hasBounds = dimensions.width > 0 && dimensions.height > 0
    DisposableEffect(artwork != null, hasBounds, density) {
        val main = Handler(Looper.getMainLooper())
        var disposed = false
        var notified: ImageBitmap? = null
        var lastLuminanceSampleMs = 0L
        var lastDeliveredW = 0
        var lastDeliveredH = 0
        var displayedBitmap: Bitmap? = null
        var retiringBitmap: Bitmap? = null
        val imageCache = IdentityHashMap<Bitmap, ImageBitmap>(6)
        val pending = AtomicReference<Pair<Bitmap, ImageBitmap>?>(null)
        var instance: ArtworkGlRenderer? = null
        val deliver = Runnable {
            val prepared = pending.getAndSet(null)
            if (!disposed && prepared != null) {
                val bitmap = prepared.first
                if (bitmap.width != lastDeliveredW || bitmap.height != lastDeliveredH) {
                    lastDeliveredW = bitmap.width
                    lastDeliveredH = bitmap.height
                    imageCache.clear()
                }
                val previousDisplayed = displayedBitmap
                val previousRetiring = retiringBitmap
                displayedBitmap = bitmap
                retiringBitmap = if (previousDisplayed !== bitmap) previousDisplayed else null
                if (previousRetiring != null && previousRetiring !== displayedBitmap && previousRetiring !== retiringBitmap) {
                    instance?.recycleFrame(previousRetiring)
                }
                val luminanceCallback = latestLuminance
                val nowUptime = SystemClock.uptimeMillis()
                val isNewArtwork = latestArtwork === prepared.second && notified !== prepared.second
                if (luminanceCallback != null && (isNewArtwork || lastLuminanceSampleMs == 0L || nowUptime - lastLuminanceSampleMs >= 180L)) {
                    lastLuminanceSampleMs = nowUptime
                    AdaptiveAccentPolicy.sampleBitmapLuminance(bitmap)?.let(luminanceCallback)
                }
                latestFrameRef.set(imageCache.getOrPut(bitmap) { bitmap.asImageBitmap() })
                if (!hasFrame) {
                    hasFrame = true
                }
                frameTick.intValue++
                if (isNewArtwork) {
                    notified = prepared.second
                    latestReady(prepared.second)
                }
            }
        }
        val initialSize = latestDimensions
        instance = if (artwork != null && initialSize.width > 0 && initialSize.height > 0) {
            ArtworkGlRenderer(
                context.applicationContext,
                initialSize.width,
                initialSize.height,
                density,
                initialRunning = latestActive,
            ) { bitmap, preparedArtwork, _ ->
                if (disposed) {
                    instance?.recycleFrame(bitmap)
                } else {
                    // A busy UI consumes the latest complete frame, never a queue of obsolete frames.
                    pending.getAndSet(bitmap to preparedArtwork)?.let { stale ->
                        instance?.recycleFrame(stale.first)
                    }
                    main.removeCallbacks(deliver)
                    main.post(deliver)
                }
            }.also {
                val initialAudio = Snapshot.withoutReadObservation {
                    backgroundAudioProvider?.invoke() ?: latestBackgroundAudio
                }
                it.update(
                    checkNotNull(latestArtwork),
                    latestBands,
                    latestPlaying,
                    latestDark,
                    latestReduced,
                    trackKey = latestTrackKey,
                    backgroundAudio = initialAudio,
                )
            }
        } else null
        renderer = instance
        if (artwork == null) {
            latestFrameRef.set(null)
            hasFrame = false
            frameTick.intValue++
        }
        onDispose {
            disposed = true
            main.removeCallbacks(deliver)
            pending.getAndSet(null)
            displayedBitmap = null
            retiringBitmap = null
            imageCache.clear()
            instance?.release()
            renderer = null
        }
    }
    LaunchedEffect(renderer, active) {
        renderer?.setActive(active)
    }
    LaunchedEffect(renderer, dimensions) {
        if (dimensions.width > 0 && dimensions.height > 0) {
            renderer?.resize(dimensions.width, dimensions.height)
        }
    }
    AudioSyncEffect(
        renderer = renderer,
        artwork = artwork,
        playing = playing,
        dark = dark,
        reducedMotion = reducedMotion,
        trackKey = trackKey,
        backgroundAudio = backgroundAudio,
        backgroundAudioProvider = backgroundAudioProvider,
    )
    val frameAlphaState = animateFloatAsState(
        targetValue = if (hasFrame) 1f else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "artworkBackdropReveal",
    )
    Box(modifier.background(CouiTheme.colorScheme.background).onSizeChanged { dimensions = it }) {
        if (artwork != null) Canvas(Modifier.matchParentSize()) {
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick.intValue
            val alpha = frameAlphaState.value
            latestFrameRef.get()?.let { image ->
                if (alpha > 0.005f) {
                    drawImage(
                        image,
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        alpha = alpha,
                        filterQuality = FilterQuality.Low,
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioSyncEffect(
    renderer: ArtworkGlRenderer?,
    artwork: ImageBitmap?,
    playing: Boolean,
    dark: Boolean,
    reducedMotion: Boolean,
    trackKey: String?,
    backgroundAudio: BackgroundAudioFrame,
    backgroundAudioProvider: (() -> BackgroundAudioFrame)?,
) {
    val latestDark by rememberUpdatedState(dark)
    val latestTrackKey by rememberUpdatedState(trackKey)
    val latestBackgroundAudio by rememberUpdatedState(backgroundAudio)
    SideEffect {
        artwork?.let {
            val initialAudio = Snapshot.withoutReadObservation {
                backgroundAudioProvider?.invoke() ?: backgroundAudio
            }
            renderer?.update(
                it,
                emptyList(),
                playing,
                dark,
                reducedMotion,
                trackKey = trackKey,
                backgroundAudio = initialAudio,
            )
        }
    }
    LaunchedEffect(renderer, artwork, playing, reducedMotion, backgroundAudioProvider) {
        if (renderer == null || artwork == null || !playing || reducedMotion || backgroundAudioProvider == null) {
            return@LaunchedEffect
        }
        snapshotFlow { backgroundAudioProvider() }.collect { frame ->
            renderer.update(
                artwork,
                emptyList(),
                true,
                latestDark,
                false,
                trackKey = latestTrackKey,
                backgroundAudio = frame,
            )
        }
    }
}
