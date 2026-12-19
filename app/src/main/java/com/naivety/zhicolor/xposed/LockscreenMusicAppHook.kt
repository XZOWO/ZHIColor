package com.naivety.zhicolor.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.ToolsSettings
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Independent card icon tools; hides or replaces app icons with shared audio-reactive bars. */
object LockscreenMusicAppHook {
    private const val TAG = "ZHIColorMusicApp"
    private const val PLUGIN_PACKAGE = "com.oplus.systemui.plugins"
    private const val INDICATOR_ID = "img_top_right_icon"
    private const val INDICATOR_CLASS =
        "com.oplus.systemui.plugins.shared.template.component.media.view.OplusLottieAnimationView"
    private const val PLUGIN_LOADER_CLASS = "com.android.systemui.shared.plugins.OPlusPluginClassLoader"
    private const val CONTROL_CENTER_HOLDER_CLASS =
        "com.oplus.systemui.qs.media.OplusMediaViewPagerAdapter\$OplusMediaViewHolder"
    private const val CONTROL_CENTER_ICON_ID = "oplus_media_panel_container_icon"

    private val installed = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)
    private val tracking = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor {
        Thread(it, "ZHIColor-tools-read").apply { isDaemon = true }
    }
    private val records = WeakHashMap<View, Indicator>()
    private val sectionTypes = WeakHashMap<Class<*>, Boolean>()
    private val controlCenterTypes = WeakHashMap<Class<*>, Boolean>()
    private val pauseMethodCache = WeakHashMap<Class<*>, Method?>()
    private val internalVisibility = ThreadLocal.withInitial { false }
    private val settingsLock = Any()
    private val RETRY_DELAYS_MS = longArrayOf(1500L, 3000L, 6000L, 12000L, 20000L)
    private var revision = -1L
    private var revisionFromCache = true

    @Volatile private var appContext: Context? = null
    @Volatile private var enabled = false
    @Volatile private var controlCenterEnabled = false
    @Volatile private var fluidCloudEnabled = false
    @Volatile private var replaceLockscreenAudio = false
    @Volatile private var replaceControlCenterAudio = false
    @Volatile private var replaceFluidCloudAudio = false

    private val audioConsumer = object : FluidCloudAudioEngine.Consumer {
        override fun wantsAudioCapture(): Boolean = synchronized(records) {
            records.entries.any { (view, record) -> isAudioTargetActive(view, record) }
        }

        override fun hasVisibleTargets(): Boolean = wantsAudioCapture()

        override fun invalidateTargets() {
            val active = synchronized(records) {
                records.entries.mapNotNull { (view, record) ->
                    if (isAudioTargetActive(view, record)) view to record.audioDrawable else null
                }
            }
            for ((view, drawable) in active) {
                drawable?.invalidateSelf()
                view.invalidate()
            }
        }
    }

    fun install(module: XposedModule, classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        FluidCloudAudioEngine.registerConsumer(audioConsumer)
        try {
            module.hook(View::class.java.getDeclaredMethod("setVisibility", Int::class.javaPrimitiveType))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val requested = chain.getArg(0) as Int
                    val view = chain.thisObject as? View
                    val record = if (tracking.get() && internalVisibility.get() != true && view != null) {
                        synchronized(records) { records[view] }
                    } else null
                    val effective = if (view != null && record != null) {
                        val previousNative = record.nativeVisibility
                        record.nativeVisibility = requested
                        val mode = runCatching { resolveMode(record) }
                            .getOrDefault(LockscreenMusicAppPolicy.CardIconMode.NATIVE)
                        record.overridden = mode != LockscreenMusicAppPolicy.CardIconMode.NATIVE
                        if (mode == LockscreenMusicAppPolicy.CardIconMode.AUDIO_ANIMATION &&
                            (previousNative != requested || !record.audioOverlayAttached)
                        ) {
                            onMain { applyMode(view, record) }
                        }
                        LockscreenMusicAppPolicy.visibility(requested, mode)
                    } else requested
                    // Keep the original invocation outside recovery: a failing OEM method runs once.
                    if (effective == requested) chain.proceed()
                    else chain.proceed(arrayOf<Any>(effective))
                }
        } catch (t: Throwable) {
            installed.set(false)
            Log.w(TAG, "visibility hook failed", t)
            return
        }
        runCatching { installSection(module, classLoader) }
            .onFailure { Log.w(TAG, "initial indicator hook failed", it) }
        runCatching { installControlCenter(module, classLoader) }
            .onFailure { Log.w(TAG, "control center indicator hook failed", it) }
        runCatching {
            val loaderType = classLoader.loadClass(PLUGIN_LOADER_CLASS)
            module.hook(loaderType.getDeclaredMethod("loadClass", String::class.java,
                Boolean::class.javaPrimitiveType))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    if (result is Class<*> &&
                        LockscreenMusicAppPolicy.SECTION_SPECS.any { it.sectionClass == chain.getArg(0) }
                    ) {
                        runCatching { installSectionType(module, result) }
                            .onFailure { Log.w(TAG, "loaded indicator hook failed", it) }
                    }
                    result
                }
            loaderType.declaredConstructors.forEach { constructor ->
                constructor.isAccessible = true
                module.hook(constructor)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        (chain.thisObject as? ClassLoader)?.let { loader ->
                            runCatching { installSection(module, loader) }
                                .onFailure { Log.w(TAG, "plugin indicator hook failed", it) }
                        }
                        result
                    }
            }
        }.onFailure { Log.w(TAG, "plugin loader hook failed", it) }
    }

    fun initialize(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val app = context.applicationContext ?: context
        appContext = app
        FluidCloudAudioEngine.initialize(app)
        FluidCloudAudioEngine.registerConsumer(audioConsumer)
        try {
            ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == ToolsSettings.CHANGED) {
                        runCatching { updateSettings(intent.extras, persist = true, fromCache = false) }
                            .onFailure { Log.w(TAG, "tool settings update failed", it) }
                    }
                }
            }, IntentFilter(ToolsSettings.CHANGED), BridgeSettings.PERMISSION, main,
                ContextCompat.RECEIVER_EXPORTED)
            ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    loadSettings(app, 0)
                }
            }, IntentFilter(Intent.ACTION_USER_UNLOCKED), null, main, ContextCompat.RECEIVER_EXPORTED)
        } catch (t: Throwable) {
            initialized.set(false)
            Log.w(TAG, "tool settings receiver failed", t)
            return
        }
        worker.execute {
            runCatching { ToolsSettings.cachedSnapshot(app)?.let { updateSettings(it, persist = false, fromCache = true) } }
                .onFailure { Log.w(TAG, "cached tool settings unavailable", it) }
        }
        loadSettings(app, 0)
    }

    private fun loadSettings(context: Context, attempt: Int) {
        worker.execute {
            val result = runCatching {
                checkNotNull(context.contentResolver.call(
                    Uri.parse("content://${BridgeSettings.CONFIG_AUTHORITY}"),
                    ToolsSettings.SNAPSHOT_METHOD, null, null
                )).also { updateSettings(it, persist = true, fromCache = false) }
            }
            if (result.isFailure && attempt < RETRY_DELAYS_MS.size) {
                main.postDelayed({ loadSettings(context, attempt + 1) }, RETRY_DELAYS_MS[attempt])
            } else if (result.isFailure) {
                Log.w(TAG, "tool settings snapshot failed", result.exceptionOrNull())
            }
        }
    }

    private fun installSection(module: XposedModule, loader: ClassLoader) {
        LockscreenMusicAppPolicy.SECTION_SPECS.forEach { spec ->
            val type = runCatching { loader.loadClass(spec.sectionClass) }.getOrNull() ?: return@forEach
            installSectionType(module, type)
        }
    }

    private fun installSectionType(module: XposedModule, type: Class<*>) {
        val binding = LockscreenMusicAppPolicy.resolveSectionBinding(type, INDICATOR_CLASS) ?: return
        synchronized(sectionTypes) {
            if (sectionTypes.containsKey(type)) return
            sectionTypes[type] = true
            var hooked = 0
            type.declaredConstructors.forEach { constructor ->
                runCatching {
                    constructor.isAccessible = true
                    module.hook(constructor)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val result = chain.proceed()
                            runCatching {
                                val section = chain.thisObject ?: return@runCatching
                                val view = binding.indicatorField.get(section) as? View ?: return@runCatching
                                if (isIndicator(view)) track(view, section, binding)
                            }.onFailure { Log.w(TAG, "indicator registration failed", it) }
                            result
                        }
                    hooked++
                }.onFailure { Log.w(TAG, "indicator constructor hook failed", it) }
            }
            if (hooked == 0) sectionTypes.remove(type)
        }
    }

    private fun isIndicator(view: View): Boolean =
        view.javaClass.name == INDICATOR_CLASS && view.id != View.NO_ID &&
            view.resources.getResourcePackageName(view.id) == PLUGIN_PACKAGE &&
            view.resources.getResourceEntryName(view.id) == INDICATOR_ID

    private fun installControlCenter(module: XposedModule, loader: ClassLoader) {
        val type = loader.loadClass(CONTROL_CENTER_HOLDER_CLASS)
        synchronized(controlCenterTypes) {
            if (controlCenterTypes.containsKey(type)) return
            val icon = type.getDeclaredField("mAppIcon").apply { isAccessible = true }
            val bind = type.declaredMethods.single {
                it.name == "bindMediaIcon" && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0].name == "com.android.systemui.media.controls.shared.model.MediaData"
            }.apply { isAccessible = true }
            fun register(holder: Any?) {
                if (holder == null) return
                val view = icon.get(holder) as? View ?: return
                if (view.id == View.NO_ID ||
                    view.resources.getResourcePackageName(view.id) != "com.android.systemui" ||
                    view.resources.getResourceEntryName(view.id) != CONTROL_CENTER_ICON_ID) return
                track(view, null, controlCenter = true)
            }
            // Bind also covers recycled holders. The native method always runs exactly once.
            module.hook(bind)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    runCatching { register(chain.thisObject) }
                        .onFailure { Log.w(TAG, "control center indicator binding failed", it) }
                    result
                }
            controlCenterTypes[type] = true
            type.declaredConstructors.forEach { constructor ->
                runCatching {
                    constructor.isAccessible = true
                    module.hook(constructor)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val result = chain.proceed()
                            runCatching { register(chain.thisObject) }
                                .onFailure { Log.w(TAG, "control center indicator registration failed", it) }
                            result
                        }
                }.onFailure { Log.w(TAG, "control center holder hook failed", it) }
            }
        }
    }

    private fun track(view: View, section: Any, binding: LockscreenMusicAppPolicy.SectionBinding) {
        track(view, StateAccess.create(section, binding), controlCenter = false)
    }

    private fun track(view: View, state: StateAccess?, controlCenter: Boolean) {
        FluidCloudAudioEngine.updateContext(view.context)
        val record = synchronized(records) {
            records[view]?.also { it.state = state } ?: Indicator(view.visibility, state, controlCenter).also {
                records[view] = it
            }
        }
        tracking.set(true)
        onMain {
            if (!record.listening) {
                record.listening = true
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        runCatching {
                            watch(v, record)
                            applyMode(v, record)
                            FluidCloudAudioEngine.refreshState()
                        }.onFailure { Log.w(TAG, "indicator attachment failed", it) }
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        runCatching {
                            unwatch(record)
                            FluidCloudAudioEngine.refreshState()
                        }.onFailure { Log.w(TAG, "indicator detachment failed", it) }
                    }
                })
            }
            if (view.isAttachedToWindow) watch(view, record)
            applyMode(view, record)
            FluidCloudAudioEngine.refreshState()
        }
    }

    private fun watch(view: View, record: Indicator) {
        val observer = view.viewTreeObserver
        if (record.observer?.get() === observer && record.preDraw != null) return
        unwatch(record)
        val target = WeakReference(view)
        val listener = ViewTreeObserver.OnPreDrawListener {
            target.get()?.let { v ->
                applyMode(v, record)
                if (isAudioTargetActive(v, record) &&
                    FluidCloudAudioEngine.isInteractive() &&
                    !FluidCloudAudioEngine.isMonitoring()
                ) {
                    FluidCloudAudioEngine.requestRefresh()
                }
            }
            true
        }
        record.preDraw = listener
        record.observer = WeakReference(observer)
        observer.addOnPreDrawListener(listener)
    }

    private fun unwatch(record: Indicator) {
        val observer = record.observer?.get()
        val listener = record.preDraw
        if (observer?.isAlive == true && listener != null) observer.removeOnPreDrawListener(listener)
        record.observer = null
        record.preDraw = null
    }

    private fun resolveMode(record: Indicator): LockscreenMusicAppPolicy.CardIconMode {
        if (record.controlCenter) {
            return LockscreenMusicAppPolicy.iconMode(controlCenterEnabled, replaceControlCenterAudio)
        }
        val state = record.state ?: return LockscreenMusicAppPolicy.CardIconMode.NATIVE
        return when {
            state.isFluidCloudCard() -> LockscreenMusicAppPolicy.iconMode(fluidCloudEnabled, replaceFluidCloudAudio)
            state.isLockscreenCard() -> LockscreenMusicAppPolicy.iconMode(enabled, replaceLockscreenAudio)
            else -> LockscreenMusicAppPolicy.CardIconMode.NATIVE
        }
    }

    private fun applyMode(view: View, record: Indicator) {
        runCatching {
            val mode = runCatching { resolveMode(record) }
                .getOrDefault(LockscreenMusicAppPolicy.CardIconMode.NATIVE)
            if (mode == LockscreenMusicAppPolicy.CardIconMode.NATIVE && !record.overridden) return

            val showAudio = mode == LockscreenMusicAppPolicy.CardIconMode.AUDIO_ANIMATION &&
                record.nativeVisibility == View.VISIBLE
            var overlayChanged = false

            if (showAudio) {
                suppressNativeIcon(view, suppress = true)
                val drawable = record.audioDrawable
                    ?: CardAudioBarsDrawable(WeakReference(view)).also { record.audioDrawable = it }
                drawable.setBounds(0, 0, view.width, view.height)
                if (!record.audioOverlayAttached) {
                    view.overlay.add(drawable)
                    record.audioOverlayAttached = true
                    overlayChanged = true
                }
            } else {
                if (record.audioOverlayAttached) {
                    record.audioDrawable?.let { view.overlay.remove(it) }
                    record.audioOverlayAttached = false
                    overlayChanged = true
                }
                if (record.suppressed) {
                    suppressNativeIcon(view, suppress = false)
                }
            }

            val desired = LockscreenMusicAppPolicy.visibility(record.nativeVisibility, mode)
            record.overridden = mode != LockscreenMusicAppPolicy.CardIconMode.NATIVE
            if (view.visibility != desired) {
                internalVisibility.set(true)
                try { view.visibility = desired } finally { internalVisibility.set(false) }
            }
            if (overlayChanged) {
                FluidCloudAudioEngine.requestRefresh()
            }
        }.onFailure { Log.w(TAG, "indicator mode update failed", it) }
    }

    private fun suppressNativeIcon(view: View, suppress: Boolean) {
        var changed = false
        if (view is ImageView) {
            val desiredAlpha = if (suppress) 0 else 255
            if (view.imageAlpha != desiredAlpha) {
                view.imageAlpha = desiredAlpha
                changed = true
            }
        }
        if (view is ViewGroup) {
            val desiredChildAlpha = if (suppress) 0f else 1f
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child.alpha != desiredChildAlpha) {
                    child.alpha = desiredChildAlpha
                    changed = true
                }
            }
            if (suppress && view.javaClass.name == INDICATOR_CLASS) {
                resolvePauseMethod(view.javaClass)?.let { method ->
                    runCatching { method.invoke(view) }
                }
            }
        }
        viewRecordsSuppressed(view, suppress)
        if (changed) view.invalidate()
    }

    private fun viewRecordsSuppressed(view: View, suppress: Boolean) {
        synchronized(records) { records[view] }?.suppressed = suppress
    }

    private fun resolvePauseMethod(type: Class<*>): Method? {
        synchronized(pauseMethodCache) {
            if (pauseMethodCache.containsKey(type)) return pauseMethodCache[type]
        }
        val method = runCatching { type.getMethod("pauseAnimation").apply { isAccessible = true } }.getOrNull()
        synchronized(pauseMethodCache) { pauseMethodCache[type] = method }
        return method
    }

    private fun isAudioTargetActive(view: View, record: Indicator): Boolean =
        record.audioOverlayAttached &&
            record.nativeVisibility == View.VISIBLE &&
            view.visibility == View.VISIBLE &&
            FluidCloudAudioEngine.isViewEffectivelyVisible(view)

    private fun updateSettings(snapshot: Bundle?, persist: Boolean = false, fromCache: Boolean = false) {
        if (snapshot == null || !snapshot.containsKey(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP)) return
        val nextRevision = snapshot.getLong(ToolsSettings.REVISION, -1L)
        if (nextRevision < 0L) return
        synchronized(settingsLock) {
            // The provider read may finish after a newer live broadcast.
            if (!LockscreenMusicAppPolicy.acceptRevision(revision, nextRevision, revisionFromCache, fromCache)) return
            revision = nextRevision
            revisionFromCache = fromCache
            enabled = snapshot.getBoolean(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP, true)
            controlCenterEnabled = snapshot.getBoolean(ToolsSettings.HIDE_CONTROL_CENTER_MUSIC_APP, true)
            fluidCloudEnabled = snapshot.getBoolean(ToolsSettings.HIDE_FLUID_CLOUD_MUSIC_APP, true)
            replaceLockscreenAudio = snapshot.getBoolean(ToolsSettings.REPLACE_LOCKSCREEN_MUSIC_APP_AUDIO, true)
            replaceControlCenterAudio = snapshot.getBoolean(ToolsSettings.REPLACE_CONTROL_CENTER_MUSIC_APP_AUDIO, true)
            replaceFluidCloudAudio = snapshot.getBoolean(ToolsSettings.REPLACE_FLUID_CLOUD_MUSIC_APP_AUDIO, true)
        }
        if (persist) {
            appContext?.let { ctx -> worker.execute { ToolsSettings.applySnapshot(ctx, snapshot) } }
        }
        onMain {
            val current = synchronized(records) { records.entries.map { it.key to it.value } }
            current.forEach { (view, record) -> applyMode(view, record) }
            FluidCloudAudioEngine.refreshState()
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post { action() }
    }

    private class CardAudioBarsDrawable(private val viewRef: WeakReference<View>) : Drawable() {
        private var cachedTextViewRef: WeakReference<TextView>? = null
        private var cachedRawTextColor: Int = Color.TRANSPARENT
        private var cachedBarColor: Int = Color.WHITE
        private var hasCachedBarColor = false
        private var lastLookupMs = 0L

        override fun draw(canvas: Canvas) {
            val view = viewRef.get() ?: return
            val w = view.width
            val h = view.height
            if (w <= 0 || h <= 0) return
            val left = view.paddingLeft.toFloat()
            val top = view.paddingTop.toFloat()
            val availW = (w - view.paddingLeft - view.paddingRight).toFloat()
            val availH = (h - view.paddingTop - view.paddingBottom).toFloat()
            FluidCloudAudioEngine.drawBars(
                canvas = canvas,
                left = left,
                top = top,
                availW = availW,
                availH = availH,
                color = resolveCardBarColor(view),
                colorFilter = null,
            )
        }

        override fun setAlpha(alpha: Int) {}

        override fun setColorFilter(colorFilter: ColorFilter?) {}

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        private fun resolveCardBarColor(view: View): Int {
            val cachedTv = cachedTextViewRef?.get()
            if (cachedTv != null &&
                cachedTv.isAttachedToWindow &&
                cachedTv.visibility == View.VISIBLE &&
                !cachedTv.text.isNullOrBlank()
            ) {
                val rawColor = cachedTv.currentTextColor
                if (!hasCachedBarColor || rawColor != cachedRawTextColor) {
                    cachedRawTextColor = rawColor
                    cachedBarColor = LockscreenMusicAppPolicy.resolveBarColorFromLuminance(rawColor)
                    hasCachedBarColor = true
                }
                return cachedBarColor
            }
            val nowMs = SystemClock.uptimeMillis()
            if (!hasCachedBarColor || nowMs - lastLookupMs >= 250L) {
                lastLookupMs = nowMs
                var ancestor = view.parent as? ViewGroup
                for (depth in 0 until 2) {
                    val group = ancestor ?: break
                    val tv = findVisibleCardTextView(group)
                    if (tv != null) {
                        cachedTextViewRef = WeakReference(tv)
                        val rawColor = tv.currentTextColor
                        cachedRawTextColor = rawColor
                        cachedBarColor = LockscreenMusicAppPolicy.resolveBarColorFromLuminance(rawColor)
                        hasCachedBarColor = true
                        return cachedBarColor
                    }
                    ancestor = group.parent as? ViewGroup
                }
                cachedTextViewRef = null
                val imageTint = (view as? ImageView)?.imageTintList
                if (imageTint != null) {
                    val rawColor = imageTint.getColorForState(view.drawableState, Color.WHITE)
                    cachedRawTextColor = rawColor
                    cachedBarColor = LockscreenMusicAppPolicy.resolveBarColorFromLuminance(rawColor)
                    hasCachedBarColor = true
                    return cachedBarColor
                }
                cachedRawTextColor = Color.WHITE
                cachedBarColor = Color.WHITE
                hasCachedBarColor = true
            }
            return cachedBarColor
        }

        private fun findVisibleCardTextView(root: ViewGroup): TextView? {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                if (child.visibility != View.VISIBLE) continue
                if (child is TextView && !child.text.isNullOrBlank()) {
                    return child
                }
                if (child is ViewGroup) {
                    val nested = findVisibleCardTextView(child)
                    if (nested != null) return nested
                }
            }
            return null
        }
    }

    private class Indicator(nativeVisibility: Int, state: StateAccess?, val controlCenter: Boolean) {
        @Volatile var nativeVisibility = nativeVisibility
        @Volatile var state = state
        @Volatile var overridden = false
        @Volatile var suppressed = false
        @Volatile var audioOverlayAttached = false
        var audioDrawable: CardAudioBarsDrawable? = null
        var listening = false
        var observer: WeakReference<ViewTreeObserver>? = null
        var preDraw: ViewTreeObserver.OnPreDrawListener? = null
    }

    /** Field names are bound to verified ColorOS 17 sections, never guessed on unrelated views. */
    internal class StateAccess(
        private val section: WeakReference<Any>,
        private val notification: Method,
        private val configFlow: WeakReference<Any>,
        private val value: Method,
        private val keyguard: Field,
        private val aod: Field,
        private val screenOn: Field
    ) {
        fun isLockscreenCard(): Boolean {
            val owner = section.get() ?: return false
            if (notification.invoke(owner) != true) return false
            val flow = configFlow.get() ?: return false
            val config = value.invoke(flow) ?: return false
            return LockscreenMusicAppPolicy.hidden(true, true, keyguard.getBoolean(config),
                aod.getBoolean(config), screenOn.getBoolean(config))
        }

        /** Expanded Fluid Cloud cards are the non-notification media cards (ENTRY_STATUS_BAR). */
        fun isFluidCloudCard(): Boolean {
            val owner = section.get() ?: return false
            return LockscreenMusicAppPolicy.fluidCloudHidden(true, notification.invoke(owner) == true)
        }

        companion object {
            fun create(section: Any, binding: LockscreenMusicAppPolicy.SectionBinding): StateAccess {
                val vm = checkNotNull(
                    section.javaClass.getDeclaredField(binding.spec.vmField)
                        .apply { isAccessible = true }.get(section)
                )
                val flow = checkNotNull(
                    vm.javaClass.getDeclaredField(binding.spec.configFlowField)
                        .apply { isAccessible = true }.get(vm)
                )
                val value = flow.javaClass.getMethod("getValue").apply { isAccessible = true }
                val config = checkNotNull(value.invoke(flow))
                fun booleanField(name: String): Field = config.javaClass.getDeclaredField(name).apply {
                    check(type == Boolean::class.javaPrimitiveType)
                    isAccessible = true
                }
                return StateAccess(
                    WeakReference(section),
                    binding.notificationMethod,
                    WeakReference(flow),
                    value,
                    booleanField("v"),
                    booleanField("i"),
                    booleanField("j")
                )
            }
        }
    }
}

/** Pure decisions shared by the live hook and its local JVM checks. */
internal object LockscreenMusicAppPolicy {
    internal enum class CardIconMode {
        NATIVE,
        HIDDEN,
        AUDIO_ANIMATION,
    }

    internal data class SectionSpec(
        val sectionClass: String,
        val indicatorField: String,
        val notificationMethod: String,
        val vmField: String,
        val configFlowField: String
    )

    internal class SectionBinding(
        val spec: SectionSpec,
        val indicatorField: Field,
        val notificationMethod: Method
    )

    internal val SECTION_SPECS = listOf(
        SectionSpec(
            sectionClass = "com.oplus.systemui.plugins.shared.template.section.media.s1",
            indicatorField = "u",
            notificationMethod = "o",
            vmField = "k",
            configFlowField = "b"
        ),
        SectionSpec(
            sectionClass = "com.oplus.systemui.plugins.shared.template.section.media.x1",
            indicatorField = "w",
            notificationMethod = "o",
            vmField = "l",
            configFlowField = "c"
        )
    )

    internal fun resolveSectionBinding(
        type: Class<*>,
        indicatorClassName: String =
            "com.oplus.systemui.plugins.shared.template.component.media.view.OplusLottieAnimationView",
        specs: List<SectionSpec> = SECTION_SPECS
    ): SectionBinding? {
        val spec = specs.firstOrNull { it.sectionClass == type.name } ?: return null
        return runCatching {
            val indicatorField = type.getDeclaredField(spec.indicatorField).apply { isAccessible = true }
            if (indicatorField.type.name != indicatorClassName) return null
            val notificationMethod = type.getDeclaredMethod(spec.notificationMethod).apply { isAccessible = true }
            if (notificationMethod.returnType != Boolean::class.javaPrimitiveType) return null
            val vmField = type.getDeclaredField(spec.vmField)
            vmField.type.getDeclaredField(spec.configFlowField)
            SectionBinding(spec, indicatorField, notificationMethod)
        }.getOrNull()
    }

    fun hidden(enabled: Boolean, notificationCard: Boolean, keyguardShowing: Boolean,
        alwaysOnDisplay: Boolean, screenOn: Boolean): Boolean =
        // OEM state flags publish separately; an unlit card stays hidden between lockscreen and AOD.
        enabled && notificationCard && (keyguardShowing || alwaysOnDisplay || !screenOn)

    fun fluidCloudHidden(enabled: Boolean, notificationCard: Boolean): Boolean =
        enabled && !notificationCard

    fun iconMode(hide: Boolean, replaceWithAudio: Boolean): CardIconMode = when {
        !hide -> CardIconMode.NATIVE
        replaceWithAudio -> CardIconMode.AUDIO_ANIMATION
        else -> CardIconMode.HIDDEN
    }

    fun visibility(nativeVisibility: Int, hidden: Boolean): Int =
        visibility(nativeVisibility, iconMode(hidden, replaceWithAudio = false))

    fun visibility(nativeVisibility: Int, mode: CardIconMode): Int =
        if (mode == CardIconMode.HIDDEN && nativeVisibility == 0) 4 /* View.INVISIBLE */ else nativeVisibility

    fun resolveBarColorFromLuminance(textArgb: Int): Int {
        val r = ((textArgb ushr 16) and 0xFF) / 255f
        val g = ((textArgb ushr 8) and 0xFF) / 255f
        val b = (textArgb and 0xFF) / 255f
        val luminance = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val t = ((luminance - 0.15f) / 0.70f).coerceIn(0f, 1f)
        if (t <= 0f) return 0xE61C1C1E.toInt()
        if (t >= 1f) return Color.WHITE
        val a = Math.round(0xE6 + (0xFF - 0xE6) * t).coerceIn(0, 255)
        val outR = Math.round(0x1C + (0xFF - 0x1C) * t).coerceIn(0, 255)
        val outG = Math.round(0x1C + (0xFF - 0x1C) * t).coerceIn(0, 255)
        val outB = Math.round(0x1E + (0xFF - 0x1E) * t).coerceIn(0, 255)
        return (a shl 24) or (outR shl 16) or (outG shl 8) or outB
    }

    fun acceptRevision(current: Long, incoming: Long): Boolean = incoming >= 0L && incoming > current

    fun acceptRevision(
        current: Long,
        incoming: Long,
        currentFromCache: Boolean,
        incomingFromCache: Boolean,
    ): Boolean {
        if (incoming < 0L) return false
        if (incomingFromCache) return currentFromCache && incoming > current
        return incoming > current || (currentFromCache && incoming == current)
    }
}
