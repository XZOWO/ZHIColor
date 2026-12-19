package com.naivety.zhicolor.xposed

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.transition.Transition
import android.view.View
import android.view.WindowManager
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Reads live system animation scales, active view/window animation durations, window animation
 * style resources, and Android framework animation resources (`config_shortAnimTime`,
 * `config_mediumAnimTime`), falling back to [ContourAnimationGate] constants only when system
 * timings are unavailable.
 */
internal object SystemAnimationTimingResolver {
    private const val SCALE_CACHE_TTL_MS = 5_000L
    private const val MAX_CONTEXT_UNWRAP_HOPS = 8
    private const val MAX_VIEW_ANCESTOR_HOPS = 12

    private val scaleRefreshExecutor = Executors.newSingleThreadExecutor {
        Thread(it, "ZHIColor-anim-scale").apply { isDaemon = true }
    }
    private val refreshInFlight = AtomicBoolean(false)
    private val animResDurationCache = ConcurrentHashMap<Int, Long>()
    private val sysIntResCache = ConcurrentHashMap<Int, Long>()

    @Volatile private var lastScaleQueryMs = 0L
    @Volatile private var cachedAnimatorScale = 1.0f
    @Volatile private var cachedTransitionScale = 1.0f
    @Volatile private var cachedWindowScale = 1.0f

    fun warmUpAsync(context: Context?) {
        scheduleAsyncScaleRefreshIfNeeded(context, force = true)
    }

    fun animatorScale(context: Context?): Float {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val scale = runCatching { ValueAnimator.getDurationScale() }.getOrNull()
            if (scale != null && scale.isFinite() && scale >= 0.0f) {
                cachedAnimatorScale = scale
                scheduleAsyncScaleRefreshIfNeeded(context, force = false)
                return scale
            }
        }
        scheduleAsyncScaleRefreshIfNeeded(context, force = false)
        return cachedAnimatorScale
    }

    fun transitionScale(context: Context?): Float {
        scheduleAsyncScaleRefreshIfNeeded(context, force = false)
        return cachedTransitionScale
    }

    fun windowScale(context: Context?): Float {
        scheduleAsyncScaleRefreshIfNeeded(context, force = false)
        return cachedWindowScale
    }

    fun resolveSystemShortAnimTimeMs(context: Context?): Long? =
        readSystemIntResMs(context, android.R.integer.config_shortAnimTime)

    fun resolveSystemMediumAnimTimeMs(context: Context?): Long? =
        readSystemIntResMs(context, android.R.integer.config_mediumAnimTime)

    fun resolveWindowTransitionDelayMs(
        context: Context?,
        rootView: View?,
        preferActivityTransition: Boolean,
    ): Long {
        val effCtx = rootView?.context ?: context
        val scale = if (preferActivityTransition) {
            transitionScale(effCtx)
        } else {
            windowScale(effCtx)
        }
        val activeMs = rootView?.let {
            computeActiveViewAnimationRemainingMs(it, SystemClock.uptimeMillis(), windowScale(effCtx))
        }?.takeIf { it > 0L }
        val windowAnimMs = resolveWindowAnimationStyleDurationMs(
            context = effCtx,
            rootView = rootView,
            preferActivityTransition = preferActivityTransition,
        )
        val sysResMs = resolveSystemMediumAnimTimeMs(effCtx)
        return ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = activeMs,
            windowAnimationMs = windowAnimMs,
            systemResourceMs = sysResMs,
            fallbackMs = ContourAnimationGate.FALLBACK_WINDOW_TRANSITION_MS,
            scale = scale,
        ).delayMs
    }

    fun resolveSurfaceAppearDelayMs(context: Context?, view: View?): Long {
        val effCtx = view?.context ?: context
        val scale = windowScale(effCtx)
        val nowMs = SystemClock.uptimeMillis()
        var activeMs: Long? = null
        var cur: View? = view
        var hops = 0
        while (cur != null && hops < MAX_VIEW_ANCESTOR_HOPS) {
            val rem = computeActiveViewAnimationRemainingMs(cur, nowMs, scale)
            if (rem > 0L) {
                activeMs = maxOf(activeMs ?: 0L, rem)
            }
            cur = cur.parent as? View
            hops++
        }
        val rootView = view?.rootView
        val windowAnimMs = resolveWindowAnimationStyleDurationMs(
            context = effCtx,
            rootView = rootView,
            preferActivityTransition = false,
        )
        val sysResMs = resolveSystemMediumAnimTimeMs(effCtx)
        return ContourAnimationGate.resolveDelayMs(
            activeAnimationMs = activeMs,
            windowAnimationMs = windowAnimMs,
            systemResourceMs = sysResMs,
            fallbackMs = ContourAnimationGate.FALLBACK_APPEAR_SETTLE_MS,
            scale = scale,
        ).delayMs
    }

    fun resolveMotionSettleDelayMs(context: Context?): Long =
        ContourAnimationGate.resolveMotionSettleMs(
            shortAnimTimeMs = resolveSystemShortAnimTimeMs(context),
            scale = animatorScale(context),
        )

    fun resolvePostEndSettleDelayMs(context: Context?): Long =
        ContourAnimationGate.scaleDuration(
            rawDurationMs = ContourAnimationGate.FALLBACK_POST_END_SETTLE_MS,
            scale = animatorScale(context),
            maxMs = 120L,
        )

    fun resolveMaxHoldMs(context: Context?): Long {
        val maxScale = maxOf(
            animatorScale(context),
            transitionScale(context),
            windowScale(context),
        )
        return ContourAnimationGate.computeMaxHoldMs(maxScale)
    }

    fun computeActiveViewAnimationRemainingMs(
        view: View,
        nowMs: Long,
        windowScale: Float,
    ): Long {
        val anim = view.animation ?: return 0L
        if (anim.hasEnded() || anim.repeatCount == Animation.INFINITE) return 0L
        val rawHint = anim.computeDurationHint()
        val hint = if (rawHint > 0L) rawHint else anim.startOffset.coerceAtLeast(0L) + anim.duration.coerceAtLeast(0L)
        if (hint <= 0L || hint > ContourAnimationGate.MAX_RESOLVED_DELAY_MS) return 0L
        val startTime = anim.startTime
        if (startTime == Animation.START_ON_FIRST_FRAME.toLong()) {
            return ContourAnimationGate.scaleDuration(hint, windowScale)
        }
        return ((startTime + hint) - nowMs).coerceIn(0L, ContourAnimationGate.MAX_RESOLVED_DELAY_MS)
    }

    private fun resolveWindowAnimationStyleDurationMs(
        context: Context?,
        rootView: View?,
        preferActivityTransition: Boolean,
    ): Long? {
        val activity = unwrapActivity(context) ?: unwrapActivity(rootView?.context)
        if (activity != null && preferActivityTransition) {
            val win = runCatching { activity.window }.getOrNull()
            readTransitionTotalMs(runCatching { win?.enterTransition }.getOrNull())?.let { return it }
            readTransitionTotalMs(runCatching { win?.reenterTransition }.getOrNull())?.let { return it }
        }

        val themeCtx = rootView?.context ?: activity ?: context ?: return null
        var styleResId = runCatching { activity?.window?.attributes?.windowAnimations }.getOrNull() ?: 0
        if (styleResId == 0) {
            styleResId = (rootView?.layoutParams as? WindowManager.LayoutParams)?.windowAnimations ?: 0
        }
        if (styleResId == 0) {
            val theme = runCatching { themeCtx.theme }.getOrNull()
            if (theme != null) {
                val ta = runCatching {
                    theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowAnimationStyle))
                }.getOrNull()
                if (ta != null) {
                    styleResId = try {
                        ta.getResourceId(0, 0)
                    } finally {
                        ta.recycle()
                    }
                }
            }
        }
        if (styleResId == 0) return null

        val attrs = if (preferActivityTransition) {
            intArrayOf(
                android.R.attr.activityOpenEnterAnimation,
                android.R.attr.taskOpenEnterAnimation,
                android.R.attr.windowEnterAnimation,
            )
        } else {
            intArrayOf(
                android.R.attr.windowEnterAnimation,
                android.R.attr.activityOpenEnterAnimation,
                android.R.attr.taskOpenEnterAnimation,
            )
        }
        val styleTa = runCatching {
            themeCtx.theme.obtainStyledAttributes(styleResId, attrs)
        }.getOrNull() ?: return null
        val animResId = try {
            var found = 0
            for (i in attrs.indices) {
                val candidate = styleTa.getResourceId(i, 0)
                if (candidate != 0) {
                    found = candidate
                    break
                }
            }
            found
        } finally {
            styleTa.recycle()
        }
        if (animResId == 0) return null

        animResDurationCache[animResId]?.let { cached ->
            return if (cached > 0L) cached else null
        }
        val loaded = runCatching {
            AnimationUtils.loadAnimation(themeCtx, animResId)?.computeDurationHint()
        }.getOrNull() ?: -1L
        val normalized = if (loaded > 0L) loaded else -1L
        animResDurationCache.putIfAbsent(animResId, normalized)
        return if (normalized > 0L) normalized else null
    }

    private fun readTransitionTotalMs(transition: Transition?): Long? {
        if (transition == null) return null
        val duration = transition.duration
        if (duration <= 0L) return null
        val delay = transition.startDelay.coerceAtLeast(0L)
        return delay + duration
    }

    private fun unwrapActivity(context: Context?): Activity? {
        var cur = context
        var hops = 0
        while (cur is ContextWrapper && hops < MAX_CONTEXT_UNWRAP_HOPS) {
            if (cur is Activity) return cur
            cur = cur.baseContext
            hops++
        }
        return cur as? Activity
    }

    private fun readSystemIntResMs(context: Context?, resId: Int): Long? {
        sysIntResCache[resId]?.let { cached ->
            return if (cached > 0L) cached else null
        }
        val value = runCatching {
            val res = context?.resources ?: Resources.getSystem()
            res.getInteger(resId).toLong()
        }.getOrNull() ?: -1L
        val normalized = if (value > 0L) value else -1L
        sysIntResCache.putIfAbsent(resId, normalized)
        return if (normalized > 0L) normalized else null
    }

    private fun scheduleAsyncScaleRefreshIfNeeded(context: Context?, force: Boolean) {
        val appCtx = runCatching { context?.applicationContext ?: context }.getOrNull() ?: return
        val nowMs = SystemClock.uptimeMillis()
        if (!force && lastScaleQueryMs != 0L && nowMs - lastScaleQueryMs < SCALE_CACHE_TTL_MS) {
            return
        }
        if (!refreshInFlight.compareAndSet(false, true)) {
            return
        }
        lastScaleQueryMs = nowMs
        scaleRefreshExecutor.execute {
            try {
                val liveAnimScale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching { ValueAnimator.getDurationScale() }
                        .getOrNull()
                        ?.takeIf { it.isFinite() && it >= 0.0f }
                } else {
                    null
                }
                val cr = runCatching { appCtx.contentResolver }.getOrNull()
                val anim = liveAnimScale ?: runCatching {
                    cr?.let {
                        Settings.Global.getFloat(it, Settings.Global.ANIMATOR_DURATION_SCALE, 1.0f)
                    }
                }.getOrNull()?.takeIf { it.isFinite() && it >= 0.0f } ?: 1.0f
                val trans = runCatching {
                    cr?.let {
                        Settings.Global.getFloat(it, Settings.Global.TRANSITION_ANIMATION_SCALE, anim)
                    }
                }.getOrNull()?.takeIf { it.isFinite() && it >= 0.0f } ?: anim
                val win = runCatching {
                    cr?.let {
                        Settings.Global.getFloat(it, Settings.Global.WINDOW_ANIMATION_SCALE, anim)
                    }
                }.getOrNull()?.takeIf { it.isFinite() && it >= 0.0f } ?: anim

                cachedAnimatorScale = anim
                cachedTransitionScale = trans
                cachedWindowScale = win
                lastScaleQueryMs = SystemClock.uptimeMillis()
            } finally {
                refreshInFlight.set(false)
            }
        }
    }
}
