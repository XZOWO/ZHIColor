package com.naivety.zhicolor.ui.components.motion

import android.os.Build
import android.view.View
import android.view.Window
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.launch

internal data class OverlayPredictiveFrame(
    val alpha: Float = 1f,
    val scale: Float = 1f,
    val translationX: Float = 0f,
    val translationY: Float = 0f,
)

/**
 * Pure geometry curves driven by predictive back seek `progress` in `[0, 1]` for overlay
 * windows (bottom sheets, centered dialogs, and anchored menus).
 */
internal object OverlayPredictiveBackPolicy {
    fun sheetFrame(progress: Float, heightPx: Float, density: Float): OverlayPredictiveFrame {
        val p = PredictiveBackMotionPolicy.visualFraction(progress)
        val safeDensity = density.coerceAtLeast(1f)
        val safeHeight = heightPx.coerceAtLeast(0f)
        return OverlayPredictiveFrame(
            alpha = 1f,
            scale = 1f - 0.055f * p,
            translationX = 0f,
            translationY = p * minOf(safeHeight * 0.24f, 88f * safeDensity),
        )
    }

    fun dialogFrame(progress: Float, edgeLeft: Boolean, density: Float): OverlayPredictiveFrame {
        val p = PredictiveBackMotionPolicy.visualFraction(progress)
        val safeDensity = density.coerceAtLeast(1f)
        val sign = if (edgeLeft) 1f else -1f
        return OverlayPredictiveFrame(
            alpha = 1f - 0.30f * p,
            scale = 1f - 0.09f * p,
            translationX = sign * p * 18f * safeDensity,
            translationY = p * 8f * safeDensity,
        )
    }

    fun menuFrame(progress: Float, edgeLeft: Boolean, density: Float): OverlayPredictiveFrame {
        val p = PredictiveBackMotionPolicy.visualFraction(progress)
        val safeDensity = density.coerceAtLeast(1f)
        val sign = if (edgeLeft) 1f else -1f
        return OverlayPredictiveFrame(
            alpha = 1f - 0.32f * p,
            scale = 1f - 0.08f * p,
            translationX = sign * p * 10f * safeDensity,
            translationY = -p * 6f * safeDensity,
        )
    }
}

@Stable
internal class OverlayPredictiveBackState {
    val progress = Animatable(0f)
    var edgeLeft by mutableStateOf(true)
    var committedEpoch by mutableIntStateOf(0)
        private set

    fun onStarted(isLeftEdge: Boolean, initialProgress: Float) {
        edgeLeft = isLeftEdge
        snapProgress(initialProgress)
    }

    fun onProgressed(isLeftEdge: Boolean, rawProgress: Float) {
        edgeLeft = isLeftEdge
        snapProgress(rawProgress)
    }

    suspend fun animateReset() {
        if (progress.value <= 0.001f) {
            progress.snapTo(0f)
        } else {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 480f,
                    visibilityThreshold = 0.002f,
                ),
            )
        }
    }

    fun markCommitted() {
        committedEpoch++
    }

    suspend fun snapReset() {
        progress.snapTo(0f)
    }

    private fun snapProgress(rawProgress: Float) {
        val clamped = PredictiveBackMotionPolicy.fraction(rawProgress)
        // progress.snapTo inside a suspend helper isn't needed for synchronous Main-thread callbacks
        // when dispatched via coroutine, so callers launch on the node's coroutineScope.
        pendingTarget = clamped
    }

    internal var pendingTarget = 0f
}

/**
 * Registers an `OnBackAnimationCallback` at `PRIORITY_OVERLAY` inside the host Dialog/Popup window
 * on Android 14+ (API 34+), driving [state] synchronously with the system back gesture.
 */
internal fun Modifier.overlayPredictiveBack(
    enabled: Boolean,
    state: OverlayPredictiveBackState,
    onBack: () -> Unit,
): Modifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
    this then OverlayPredictiveBackElement(enabled = enabled, state = state, onBack = onBack)
} else {
    this
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private data class OverlayPredictiveBackElement(
    val enabled: Boolean,
    val state: OverlayPredictiveBackState,
    val onBack: () -> Unit,
) : ModifierNodeElement<OverlayPredictiveBackNode>() {
    override fun create(): OverlayPredictiveBackNode = OverlayPredictiveBackNode(enabled, state, onBack)

    override fun update(node: OverlayPredictiveBackNode) {
        node.updateParams(enabled, state, onBack)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "overlayPredictiveBack"
        properties["enabled"] = enabled
    }
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private class OverlayPredictiveBackNode(
    private var enabled: Boolean,
    private var state: OverlayPredictiveBackState,
    private var onBack: () -> Unit,
) : Modifier.Node(), CompositionLocalConsumerModifierNode {

    private var boundView: View? = null
    private var attachListener: View.OnAttachStateChangeListener? = null
    private var activeDispatcher: OnBackInvokedDispatcher? = null
    private var activeCallback: OnBackAnimationCallback? = null

    override fun onAttach() {
        syncRegistration()
    }

    override fun onDetach() {
        unregisterAll()
    }

    fun updateParams(nextEnabled: Boolean, nextState: OverlayPredictiveBackState, nextOnBack: () -> Unit) {
        val enabledChanged = enabled != nextEnabled
        enabled = nextEnabled
        state = nextState
        onBack = nextOnBack
        if (enabledChanged) {
            syncRegistration()
        }
    }

    private fun syncRegistration() {
        if (!isAttached || !enabled) {
            unregisterCallback()
            detachViewListener()
            return
        }
        val view = currentValueOf(LocalView)
        if (boundView !== view || attachListener == null) {
            detachViewListener()
            boundView = view
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    if (isAttached && enabled) registerCallback(v)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    unregisterCallback()
                }
            }
            attachListener = listener
            view.addOnAttachStateChangeListener(listener)
        }
        if (view.isAttachedToWindow) {
            registerCallback(view)
        }
    }

    private fun findDialogWindow(view: View): Window? {
        var current = view.parent
        while (current != null) {
            if (current is DialogWindowProvider) return current.window
            current = current.parent
        }
        return null
    }

    private fun registerCallback(view: View) {
        PredictiveBackWindowCompat.onWindowAttached(findDialogWindow(view))
        val dispatcher = runCatching { view.findOnBackInvokedDispatcher() }.getOrNull() ?: return
        if (activeDispatcher === dispatcher && activeCallback != null) return
        unregisterCallback()
        val callback = object : OnBackAnimationCallback {
            override fun onBackStarted(backEvent: BackEvent) {
                val left = backEvent.swipeEdge == BackEvent.EDGE_LEFT
                state.onStarted(left, backEvent.progress)
                coroutineScope.launch { state.progress.snapTo(state.pendingTarget) }
            }

            override fun onBackProgressed(backEvent: BackEvent) {
                val left = backEvent.swipeEdge == BackEvent.EDGE_LEFT
                state.onProgressed(left, backEvent.progress)
                coroutineScope.launch { state.progress.snapTo(state.pendingTarget) }
            }

            override fun onBackInvoked() {
                state.markCommitted()
                onBack()
            }

            override fun onBackCancelled() {
                coroutineScope.launch { state.animateReset() }
            }
        }
        runCatching {
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
            activeDispatcher = dispatcher
            activeCallback = callback
        }
    }

    private fun unregisterCallback() {
        val d = activeDispatcher
        val cb = activeCallback
        activeDispatcher = null
        activeCallback = null
        if (d != null && cb != null) {
            runCatching { d.unregisterOnBackInvokedCallback(cb) }
        }
    }

    private fun detachViewListener() {
        val v = boundView
        val l = attachListener
        boundView = null
        attachListener = null
        if (v != null && l != null) {
            v.removeOnAttachStateChangeListener(l)
        }
    }

    private fun unregisterAll() {
        unregisterCallback()
        detachViewListener()
    }
}
