package com.naivety.zhicolor.home

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.naivety.zhicolor.advanced.AudioCaptureHub
import com.naivety.zhicolor.advanced.AudioFramePolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Stable
internal class HomeAudioState(
    private val bandsState: State<List<Float>>,
    private val loudnessState: State<Float>,
    val visible: Boolean,
    val active: Boolean,
    private val backgroundAudioState: State<BackgroundAudioFrame> = mutableStateOf(BackgroundAudioFrame.SILENT),
    val bandsFlow: StateFlow<List<Float>> = IDLE_BANDS_FLOW,
    val loudnessFlow: StateFlow<Float> = IDLE_LOUDNESS_FLOW,
) {
    constructor(
        bands: List<Float>,
        loudness: Float,
        visible: Boolean,
        active: Boolean,
        backgroundAudio: BackgroundAudioFrame = BackgroundAudioFrame.SILENT,
    ) : this(
        mutableStateOf(bands),
        mutableFloatStateOf(loudness),
        visible,
        active,
        mutableStateOf(backgroundAudio),
        MutableStateFlow(bands),
        MutableStateFlow(loudness),
    )

    val bands: List<Float> get() = bandsState.value
    val loudness: Float get() = loudnessState.value
    val backgroundAudio: BackgroundAudioFrame get() = backgroundAudioState.value
}

private val IDLE_ZERO_BANDS = List(AudioFramePolicy.BAND_COUNT) { 0f }
private val IDLE_BANDS_FLOW: StateFlow<List<Float>> = MutableStateFlow(IDLE_ZERO_BANDS)
private val IDLE_LOUDNESS_FLOW: StateFlow<Float> = MutableStateFlow(0f)

/** One player-session capture feeds both the card voiceprint visualization and the page artwork. */
@Composable
internal fun rememberHomeAudio(
    playing: Boolean,
    audioSessionId: Int,
    audioRouteKey: String,
    mediaKey: String = "",
    playerPackage: String = "",
    needsBands: Boolean = false,
    captureEnabled: Boolean = true,
): HomeAudioState {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember(context.applicationContext) {
        AudioCaptureHub.acquire(context.applicationContext ?: context)
    }
    // Never collect 48-band spectrum into Compose state at the root shell; downstream visualizers
    // subscribe to bandsFlow/loudnessFlow inside draw-phase effects with zero shell recomposition.
    val bandsState = remember { mutableStateOf(IDLE_ZERO_BANDS) }
    val loudnessState = remember { mutableFloatStateOf(0f) }
    val backgroundAudioState = controller.backgroundAudio.collectAsState()
    var foreground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    var permissionGranted by remember(context) { mutableStateOf(hasPermission()) }
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionGranted = it
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, _ ->
            foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            permissionGranted = hasPermission()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val visible = foreground
    val requested = captureEnabled && visible && playing && audioSessionId > 0
    LaunchedEffect(controller, requested, permissionGranted, audioSessionId, audioRouteKey, mediaKey, playerPackage, needsBands) {
        if (requested && permissionGranted) {
            controller.start(audioSessionId, audioRouteKey, mediaKey, playerPackage, needsBands = needsBands)
        } else {
            controller.stop()
            if (requested && !permissionGranted && !permissionRequested) {
                permissionRequested = true
                launcher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
    DisposableEffect(controller) { onDispose { controller.close() } }
    return remember(controller, visible, requested, permissionGranted, needsBands) {
        HomeAudioState(
            bandsState = bandsState,
            loudnessState = loudnessState,
            visible = visible,
            active = requested && permissionGranted,
            backgroundAudioState = backgroundAudioState,
            bandsFlow = controller.bands,
            loudnessFlow = controller.loudness,
        )
    }
}
