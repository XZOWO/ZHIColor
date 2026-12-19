package com.naivety.zhicolor.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.ImageView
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

/** Replaces ColorOS Fluid Cloud fake voiceprint Lottie with real audio-reactive bars in SystemUI. */
object FluidCloudAudioAnimationHook {
    private const val TAG = "ZHIColorFluidAudio"
    private const val PLUGIN_LOADER_CLASS = "com.android.systemui.shared.plugins.OPlusPluginClassLoader"
    private const val LOADER_CLASS =
        "com.oplus.systemui.plugins.shared.template.component.module.animator.e"
    private const val VIEW_CLASS =
        "com.oplus.systemui.plugins.shared.template.component.view.CustomLottieView"
    private const val LOTTIE_BASE_CLASS = "com.airbnb.lottie.a"

    private val installed = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)
    private val tracking = AtomicBoolean(false)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor {
        Thread(it, "ZHIColor-fluid-tools").apply { isDaemon = true }
    }

    private val hookedLoaderTypes = WeakHashMap<Class<*>, Boolean>()
    private val hookedViewTypes = WeakHashMap<Class<*>, Boolean>()
    private val loaderReflection = WeakHashMap<Class<*>, LoaderFields>()
    private val lottiePauseCache = WeakHashMap<Class<*>, LottiePauseAccess>()

    private val viewEntries = WeakHashMap<View, VoiceprintEntry>()
    private val loaderEntries = WeakHashMap<Any, VoiceprintEntry>()
    private val restoringNative = ThreadLocal.withInitial { false }

    private val settingsLock = Any()
    private val RETRY_DELAYS_MS = longArrayOf(1500L, 3000L, 6000L, 12000L, 20000L)
    private var revision = -1L
    private var revisionFromCache = true
    @Volatile private var appContext: Context? = null
    @Volatile private var enabled = false

    private val audioConsumer = object : FluidCloudAudioEngine.Consumer {
        override fun wantsAudioCapture(): Boolean = synchronized(viewEntries) {
            enabled && viewEntries.entries.any { (view, entry) ->
                entry.isVoiceprint &&
                    entry.nativePlaying &&
                    FluidCloudAudioEngine.isViewEffectivelyVisible(view)
            }
        }

        override fun hasVisibleTargets(): Boolean = enabled && synchronized(viewEntries) {
            viewEntries.entries.any { (view, entry) ->
                entry.isVoiceprint && FluidCloudAudioEngine.isViewEffectivelyVisible(view)
            }
        }

        override fun invalidateTargets() {
            if (!enabled) return
            for (view in snapshotActiveVoiceprintViews()) {
                view.invalidate()
            }
        }
    }

    private class LoaderFields(
        val viewField: Field,
        val stateField: Field,
        val blockedField: Field,
        val visibleField: Field,
        val shouldPlayCountField: Field,
        val reloadMethod: Method?,
    )

    private class LottiePauseAccess(
        val autoPlayField: Field?,
        val drawableField: Field,
        val pauseMethod: Method,
    )

    private class VoiceprintEntry(view: View) {
        val viewRef = WeakReference(view)
        var loaderRef: WeakReference<Any>? = null
        var isVoiceprint = false
        var shouldPlayCount = 0
        var nativePlaying = false
        var attachListenerAdded = false
        var suppressed = false
    }

    fun install(module: XposedModule, classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        FluidCloudAudioEngine.registerConsumer(audioConsumer)
        runCatching { installPluginClasses(module, classLoader) }
            .onFailure { Log.w(TAG, "initial plugin hook failed", it) }

        runCatching {
            val loaderType = classLoader.loadClass(PLUGIN_LOADER_CLASS)
            module.hook(loaderType.getDeclaredMethod("loadClass", String::class.java, Boolean::class.javaPrimitiveType))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    if (result is Class<*>) {
                        when (chain.getArg(0) as? String) {
                            LOADER_CLASS -> runCatching { hookLoaderClass(module, result) }
                                .onFailure { Log.w(TAG, "loaded animator hook failed", it) }
                            VIEW_CLASS -> runCatching { hookViewClass(module, result) }
                                .onFailure { Log.w(TAG, "loaded view hook failed", it) }
                        }
                    }
                    result
                }

            loaderType.declaredConstructors.forEach { constructor ->
                constructor.isAccessible = true
                module.hook(constructor)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        (chain.thisObject as? ClassLoader)?.let { pluginLoader ->
                            runCatching { installPluginClasses(module, pluginLoader) }
                                .onFailure { Log.w(TAG, "plugin classloader hook failed", it) }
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
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (intent.action == ToolsSettings.CHANGED) {
                            runCatching { updateSettings(intent.extras, persist = true, fromCache = false) }
                                .onFailure { Log.w(TAG, "tool settings update failed", it) }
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
                        loadSettings(app, 0)
                    }
                },
                IntentFilter(Intent.ACTION_USER_UNLOCKED),
                null,
                main,
                ContextCompat.RECEIVER_EXPORTED,
            )
        } catch (t: Throwable) {
            initialized.set(false)
            Log.w(TAG, "fluid cloud receiver registration failed", t)
            return
        }
        worker.execute {
            runCatching { ToolsSettings.cachedSnapshot(app)?.let { updateSettings(it, persist = false, fromCache = true) } }
                .onFailure { Log.w(TAG, "cached fluid audio settings unavailable", it) }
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
                Log.w(TAG, "tool settings snapshot failed", result.exceptionOrNull())
            }
        }
    }

    private fun updateSettings(snapshot: Bundle?, persist: Boolean = false, fromCache: Boolean = false) {
        if (snapshot == null || !snapshot.containsKey(ToolsSettings.ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION)) return
        val nextRevision = snapshot.getLong(ToolsSettings.REVISION, -1L)
        if (nextRevision < 0L) return
        val nextEnabled: Boolean
        synchronized(settingsLock) {
            if (!LockscreenMusicAppPolicy.acceptRevision(revision, nextRevision, revisionFromCache, fromCache)) return
            revision = nextRevision
            revisionFromCache = fromCache
            nextEnabled = snapshot.getBoolean(ToolsSettings.ENHANCE_FLUID_CLOUD_AUDIO_ANIMATION, true)
            enabled = nextEnabled
        }
        if (persist) {
            appContext?.let { ctx -> worker.execute { ToolsSettings.applySnapshot(ctx, snapshot) } }
        }
        onMain { applyToggleState(nextEnabled) }
    }

    private fun applyToggleState(nowEnabled: Boolean) {
        val entries = synchronized(viewEntries) { viewEntries.values.toList() }
        if (!nowEnabled) {
            for (entry in entries) {
                val view = entry.viewRef.get() ?: continue
                if (entry.isVoiceprint) {
                    restoreNativeLottie(entry, view)
                } else if (entry.suppressed) {
                    setViewSuppressed(view, entry, suppress = false)
                }
            }
        } else {
            for (entry in entries) {
                val view = entry.viewRef.get() ?: continue
                if (entry.isVoiceprint) {
                    syncLoaderEntryState(entry)
                    setViewSuppressed(view, entry, suppress = true)
                    pauseNativeLottie(view)
                }
            }
        }
        FluidCloudAudioEngine.refreshState()
    }

    private fun installPluginClasses(module: XposedModule, loader: ClassLoader) {
        runCatching { loader.loadClass(VIEW_CLASS) }.getOrNull()?.let { viewClass ->
            hookViewClass(module, viewClass)
        }
        runCatching { loader.loadClass(LOADER_CLASS) }.getOrNull()?.let { loaderClass ->
            hookLoaderClass(module, loaderClass)
        }
    }

    private fun hookViewClass(module: XposedModule, type: Class<*>) {
        synchronized(hookedViewTypes) {
            if (hookedViewTypes.containsKey(type)) return
            hookedViewTypes[type] = true
        }
        try {
            val dispatchDraw = type.getDeclaredMethod("dispatchDraw", Canvas::class.java)
                .apply { isAccessible = true }
            module.hook(dispatchDraw)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    if (!tracking.get() || !enabled) return@intercept result
                    val view = chain.thisObject as? View ?: return@intercept result
                    val entry = synchronized(viewEntries) { viewEntries[view] } ?: return@intercept result
                    if (entry.isVoiceprint) {
                        val canvas = chain.getArg(0) as? Canvas
                        if (canvas != null) {
                            drawBars(view, canvas)
                        }
                    }
                    result
                }

            val setImageDrawable = type.getDeclaredMethod("setImageDrawable", Drawable::class.java)
                .apply { isAccessible = true }
            module.hook(setImageDrawable)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    if (!tracking.get() || !enabled) return@intercept result
                    val view = chain.thisObject as? View ?: return@intercept result
                    val entry = synchronized(viewEntries) { viewEntries[view] }
                    if (entry != null && entry.isVoiceprint) {
                        setViewSuppressed(view, entry, suppress = true)
                        pauseNativeLottie(view)
                    }
                    result
                }
        } catch (t: Throwable) {
            synchronized(hookedViewTypes) { hookedViewTypes.remove(type) }
            throw t
        }
    }

    private fun hookLoaderClass(module: XposedModule, type: Class<*>) {
        synchronized(hookedLoaderTypes) {
            if (hookedLoaderTypes.containsKey(type)) return
            hookedLoaderTypes[type] = true
        }
        try {
            val fields = resolveLoaderFields(type)

            val loadMethod = type.getDeclaredMethod("d", Int::class.javaPrimitiveType, String::class.java)
                .apply { isAccessible = true }
            module.hook(loadMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val loader = chain.thisObject ?: return@intercept chain.proceed()
                    val shouldPlayCount = chain.getArg(0) as Int
                    val json = chain.getArg(1) as? String
                    val isVoiceprint = FluidCloudAudioPolicy.isVoiceprintLottie(json)
                    val view = fields.viewField.get(loader) as? View
                    val existing = if (view != null) synchronized(viewEntries) { viewEntries[view] } else null
                    val entry = if (view != null && (isVoiceprint || existing != null)) {
                        ensureEntry(view, loader).also {
                            it.isVoiceprint = isVoiceprint
                            it.shouldPlayCount = shouldPlayCount
                            it.nativePlaying = isVoiceprint && FluidCloudAudioPolicy.isNativePlaying(
                                shouldPlayCount,
                                fields.blockedField.getBoolean(loader),
                                fields.visibleField.getBoolean(loader),
                            )
                        }
                    } else null

                    if (view != null && entry != null && isVoiceprint && enabled
                        && Looper.myLooper() == Looper.getMainLooper()) {
                        FluidCloudAudioEngine.updateContext(view.context)
                        setViewSuppressed(view, entry, suppress = true)
                    }

                    val result = chain.proceed()

                    if (view != null && entry != null) {
                        onMain {
                            FluidCloudAudioEngine.updateContext(view.context)
                            if (entry.isVoiceprint && enabled) {
                                syncLoaderEntryState(entry)
                                setViewSuppressed(view, entry, suppress = true)
                                pauseNativeLottie(view)
                                FluidCloudAudioEngine.refreshState()
                            } else if (entry.suppressed) {
                                setViewSuppressed(view, entry, suppress = false)
                                FluidCloudAudioEngine.refreshState()
                            }
                        }
                    }
                    result
                }

            val updateStateMethod = type.getDeclaredMethod("f").apply { isAccessible = true }
            module.hook(updateStateMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val loader = chain.thisObject ?: return@intercept chain.proceed()
                    if (restoringNative.get() == true) return@intercept chain.proceed()
                    val entry = synchronized(loaderEntries) { loaderEntries[loader] }
                    if (entry != null && entry.isVoiceprint && enabled) {
                        val view = entry.viewRef.get()
                        if (view != null) {
                            syncLoaderEntryState(entry)
                            setViewSuppressed(view, entry, suppress = true)
                            pauseNativeLottie(view)
                            FluidCloudAudioEngine.requestRefresh()
                        }
                        return@intercept null
                    }
                    chain.proceed()
                }

            val clearMethod = type.getDeclaredMethod("a").apply { isAccessible = true }
            module.hook(clearMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    chain.thisObject?.let(::onNonVoiceprintContent)
                    result
                }

            val drawableMethod = type.getDeclaredMethod("e", Drawable::class.java)
                .apply { isAccessible = true }
            module.hook(drawableMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    chain.thisObject?.let(::onNonVoiceprintContent)
                    result
                }
        } catch (t: Throwable) {
            synchronized(hookedLoaderTypes) { hookedLoaderTypes.remove(type) }
            throw t
        }
    }

    private fun onNonVoiceprintContent(loader: Any) {
        val entry = synchronized(loaderEntries) { loaderEntries[loader] } ?: return
        entry.isVoiceprint = false
        entry.nativePlaying = false
        val view = entry.viewRef.get() ?: return
        onMain {
            setViewSuppressed(view, entry, suppress = false)
            FluidCloudAudioEngine.refreshState()
        }
    }

    private fun ensureEntry(view: View, loader: Any): VoiceprintEntry {
        val entry = synchronized(viewEntries) {
            val existing = viewEntries[view] ?: VoiceprintEntry(view).also { viewEntries[view] = it }
            existing.loaderRef = WeakReference(loader)
            synchronized(loaderEntries) { loaderEntries[loader] = existing }
            existing
        }
        tracking.set(true)
        if (!entry.attachListenerAdded) {
            entry.attachListenerAdded = true
            onMain {
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        if (entry.isVoiceprint && enabled) {
                            syncLoaderEntryState(entry)
                            setViewSuppressed(v, entry, suppress = true)
                            pauseNativeLottie(v)
                        }
                        FluidCloudAudioEngine.refreshState()
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        FluidCloudAudioEngine.refreshState()
                    }
                })
            }
        }
        return entry
    }

    private fun syncLoaderEntryState(entry: VoiceprintEntry) {
        val loader = entry.loaderRef?.get() ?: return
        val fields = synchronized(loaderReflection) {
            loaderReflection[loader.javaClass]
        } ?: return
        runCatching {
            val stateObj = fields.stateField.get(loader)
            val shouldPlay = if (stateObj != null) fields.shouldPlayCountField.getInt(stateObj) else entry.shouldPlayCount
            val blocked = fields.blockedField.getBoolean(loader)
            val visible = fields.visibleField.getBoolean(loader)
            entry.shouldPlayCount = shouldPlay
            entry.nativePlaying = entry.isVoiceprint && FluidCloudAudioPolicy.isNativePlaying(shouldPlay, blocked, visible)
        }
    }

    private fun resolveLoaderFields(type: Class<*>): LoaderFields {
        synchronized(loaderReflection) { loaderReflection[type] }?.let { return it }
        val viewField = type.getDeclaredField("a").apply { isAccessible = true }
        val stateField = type.getDeclaredField("c").apply { isAccessible = true }
        val blockedField = type.getDeclaredField("d").apply { isAccessible = true }
        val visibleField = type.getDeclaredField("e").apply { isAccessible = true }
        val shouldPlayCountField = stateField.type.getDeclaredField("e").apply { isAccessible = true }
        val reloadMethod = runCatching { type.getDeclaredMethod("f").apply { isAccessible = true } }.getOrNull()
        return LoaderFields(viewField, stateField, blockedField, visibleField, shouldPlayCountField, reloadMethod)
            .also { synchronized(loaderReflection) { loaderReflection[type] = it } }
    }

    private fun setViewSuppressed(view: View, entry: VoiceprintEntry, suppress: Boolean) {
        val imageView = view as? ImageView ?: return
        val desiredAlpha = if (suppress) 0 else 255
        if (imageView.imageAlpha != desiredAlpha) {
            imageView.imageAlpha = desiredAlpha
        }
        entry.suppressed = suppress
        view.invalidate()
    }

    private fun pauseNativeLottie(view: View) {
        val access = resolveLottiePauseAccess(view.javaClass) ?: return
        runCatching {
            access.autoPlayField?.setBoolean(view, false)
            val drawable = access.drawableField.get(view) ?: return@runCatching
            access.pauseMethod.invoke(drawable)
        }
    }

    private fun restoreNativeLottie(entry: VoiceprintEntry, view: View) {
        (view as? ImageView)?.let { imageView ->
            imageView.imageAlpha = 255
            imageView.drawable?.alpha = 255
        }
        entry.suppressed = false
        val loader = entry.loaderRef?.get()
        val reload = loader?.let {
            synchronized(loaderReflection) { loaderReflection[it.javaClass]?.reloadMethod }
        }
        if (loader != null && reload != null) {
            restoringNative.set(true)
            try {
                runCatching { reload.invoke(loader) }
            } finally {
                restoringNative.set(false)
            }
        }
        view.invalidate()
    }

    private fun resolveLottiePauseAccess(viewClass: Class<*>): LottiePauseAccess? {
        synchronized(lottiePauseCache) { lottiePauseCache[viewClass] }?.let { return it }
        return runCatching {
            var type: Class<*>? = viewClass
            while (type != null && type.name != LOTTIE_BASE_CLASS) {
                type = type.superclass
            }
            val lottieClass = type ?: return@runCatching null
            val drawableField = lottieClass.getDeclaredField("i").apply { isAccessible = true }
            val autoPlayField = runCatching { lottieClass.getDeclaredField("m").apply { isAccessible = true } }.getOrNull()
            val drawableType = drawableField.type
            val pauseMethod = listOf("j", "pauseAnimation", "cancelAnimation")
                .firstNotNullOfOrNull { name ->
                    runCatching { drawableType.getDeclaredMethod(name).apply { isAccessible = true } }.getOrNull()
                } ?: return@runCatching null
            LottiePauseAccess(autoPlayField, drawableField, pauseMethod).also {
                synchronized(lottiePauseCache) { lottiePauseCache[viewClass] = it }
            }
        }.getOrNull()
    }

    private fun drawBars(view: View, canvas: Canvas) {
        val left = view.paddingLeft.toFloat()
        val top = view.paddingTop.toFloat()
        val availW = (view.width - view.paddingLeft - view.paddingRight).toFloat()
        val availH = (view.height - view.paddingTop - view.paddingBottom).toFloat()
        val imageView = view as? ImageView
        FluidCloudAudioEngine.drawBars(
            canvas = canvas,
            left = left,
            top = top,
            availW = availW,
            availH = availH,
            color = resolveBarColor(imageView),
            colorFilter = imageView?.colorFilter,
        )
    }

    private fun resolveBarColor(view: ImageView?): Int {
        val tint = view?.imageTintList ?: return Color.WHITE
        return tint.getColorForState(view.drawableState, Color.WHITE)
    }

    private fun snapshotActiveVoiceprintViews(): List<View> = synchronized(viewEntries) {
        viewEntries.entries.mapNotNull { (view, entry) ->
            view.takeIf {
                entry.isVoiceprint && FluidCloudAudioEngine.isViewEffectivelyVisible(it)
            }
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post { action() }
    }
}
