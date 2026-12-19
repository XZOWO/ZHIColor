package com.naivety.zhicolor.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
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

/** Controls visibility of the ColorOS lockscreen face unlock icon in SystemUI. */
object LockscreenFaceUnlockIconHook {
    private const val TAG = "ZHIColorFaceIcon"
    private const val CONTROLLER_EX_CLASS = "com.oplus.keyguard.OplusLockIconViewControllerExImpl"
    private const val LOCK_ICON_VIEW_CLASS = "com.android.keyguard.OplusLockIconView"

    private val installed = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor {
        Thread(it, "ZHIColor-face-icon").apply { isDaemon = true }
    }
    private val RETRY_DELAYS_MS = longArrayOf(1500L, 3000L, 6000L, 12000L, 20000L)
    private val settingsLock = Any()
    private val trackedControllers = WeakHashMap<Any, TrackedController>()
    private val trackedViews = WeakHashMap<View, WeakReference<Any>>()
    private val tipsMarginMethodCache = WeakHashMap<Class<*>, Method?>()

    private var revision = -1L
    private var revisionFromCache = true

    @Volatile private var appContext: Context? = null
    @Volatile private var hideEnabled = ToolsSettings.DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON
    @Volatile private var hideOnlyAfterUnlock =
        ToolsSettings.DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK
    @Volatile private var controllerBinding: LockscreenFaceUnlockIconPolicy.ControllerBinding? = null
    @Volatile private var viewBinding: LockscreenFaceUnlockIconPolicy.LockIconViewBinding? = null

    private class TrackedController(
        var lockIconViewRef: WeakReference<View>? = null,
        @Volatile var overridden: Boolean = false,
        @Volatile var hidden: Boolean = false,
    )

    fun install(module: XposedModule, classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        val controllerClass = runCatching { classLoader.loadClass(CONTROLLER_EX_CLASS) }
            .onFailure { Log.w(TAG, "lock icon controller class unavailable", it) }
            .getOrNull() ?: return
        val binding = LockscreenFaceUnlockIconPolicy.resolveControllerBinding(controllerClass)
        if (binding == null) {
            Log.w(TAG, "lock icon controller binding unavailable")
            return
        }
        controllerBinding = binding

        try {
            module.hook(binding.checkUpdateStateAndVisibilityMethod)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    chain.thisObject?.let { controller ->
                        runCatching { syncController(controller, binding) }
                            .onFailure { Log.w(TAG, "lock icon state sync failed", it) }
                    }
                    result
                }
        } catch (t: Throwable) {
            Log.w(TAG, "checkUpdateStateAndVisibility hook failed", t)
            return
        }

        controllerClass.declaredMethods
            .firstOrNull { it.name == "init" && it.parameterTypes.size == 2 }
            ?.let { initMethod ->
                runCatching {
                    initMethod.isAccessible = true
                    module.hook(initMethod)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept { chain ->
                            val result = chain.proceed()
                            chain.thisObject?.let { controller ->
                                runCatching {
                                    trackControllerView(controller, binding)
                                    if (hideEnabled) {
                                        syncController(controller, binding)
                                    }
                                }.onFailure { Log.w(TAG, "lock icon init sync failed", it) }
                            }
                            result
                        }
                }.onFailure { Log.w(TAG, "lock icon init hook failed", it) }
            }

        installViewHooks(module, classLoader)
    }

    private fun installViewHooks(module: XposedModule, classLoader: ClassLoader) {
        val viewClass = runCatching { classLoader.loadClass(LOCK_ICON_VIEW_CLASS) }
            .onFailure { Log.w(TAG, "lock icon view class unavailable", it) }
            .getOrNull() ?: return
        val resolvedViewBinding = LockscreenFaceUnlockIconPolicy.resolveLockIconViewBinding(viewClass)
        if (resolvedViewBinding == null) {
            Log.w(TAG, "lock icon view binding unavailable")
            return
        }
        viewBinding = resolvedViewBinding

        resolvedViewBinding.updateColorAndBackgroundVisibilityMethod?.let { updateBgMethod ->
            runCatching {
                module.hook(updateBgMethod)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain ->
                        val result = chain.proceed()
                        (chain.thisObject as? View)?.let(::enforceHiddenIfNeeded)
                        result
                    }
            }.onFailure { Log.w(TAG, "lock icon background visibility hook failed", it) }
        }

        runCatching {
            val setDrawable = viewClass.getDeclaredMethod("setImageDrawable", Drawable::class.java)
                .apply { isAccessible = true }
            module.hook(setDrawable)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? View)?.let(::enforceHiddenIfNeeded)
                    result
                }
        }.onFailure { Log.w(TAG, "lock icon drawable hook failed", it) }
    }

    fun initialize(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val app = context.applicationContext ?: context
        appContext = app
        try {
            ContextCompat.registerReceiver(
                app,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (intent.action == ToolsSettings.CHANGED) {
                            runCatching { updateSettings(intent.extras, persist = true, fromCache = false) }
                                .onFailure { Log.w(TAG, "face icon settings update failed", it) }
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
            Log.w(TAG, "face icon receiver registration failed", t)
            return
        }
        worker.execute {
            runCatching {
                ToolsSettings.cachedSnapshot(app)?.let {
                    updateSettings(it, persist = false, fromCache = true)
                }
            }.onFailure { Log.w(TAG, "cached face icon settings unavailable", it) }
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
                Log.w(TAG, "face icon settings snapshot failed", result.exceptionOrNull())
            }
        }
    }

    private fun updateSettings(snapshot: Bundle?, persist: Boolean = false, fromCache: Boolean = false) {
        if (snapshot == null || (
                !snapshot.containsKey(ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON) &&
                    !snapshot.containsKey(ToolsSettings.HIDE_LOCKSCREEN_MUSIC_APP)
            )
        ) {
            return
        }
        val nextRevision = snapshot.getLong(ToolsSettings.REVISION, -1L)
        if (nextRevision < 0L) return
        synchronized(settingsLock) {
            if (!LockscreenFaceUnlockIconPolicy.acceptRevision(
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
            hideEnabled = snapshot.getBoolean(
                ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,
                ToolsSettings.DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON,
            )
            hideOnlyAfterUnlock = snapshot.getBoolean(
                ToolsSettings.HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,
                ToolsSettings.DEFAULT_HIDE_LOCKSCREEN_FACE_UNLOCK_ICON_ONLY_AFTER_UNLOCK,
            )
        }
        if (persist) {
            appContext?.let { ctx -> worker.execute { ToolsSettings.applySnapshot(ctx, snapshot) } }
        }
        onMain { refreshTrackedControllers() }
    }

    private fun trackControllerView(
        controller: Any,
        binding: LockscreenFaceUnlockIconPolicy.ControllerBinding,
    ): Pair<TrackedController, View>? {
        val lockIconView = binding.lockIconViewField.get(controller) as? View ?: return null
        val tracked = synchronized(trackedControllers) {
            val entry = trackedControllers[controller]
                ?: TrackedController().also { trackedControllers[controller] = it }
            entry.lockIconViewRef = WeakReference(lockIconView)
            trackedViews[lockIconView] = WeakReference(controller)
            entry
        }
        return tracked to lockIconView
    }

    private fun syncController(
        controller: Any,
        binding: LockscreenFaceUnlockIconPolicy.ControllerBinding,
    ) {
        val (tracked, lockIconView) = trackControllerView(controller, binding) ?: return
        // Read cached lastState instead of calling getState(), which mutates userFaceAuthFailed.
        val lockState = binding.lastStateField.getInt(controller)
        val shouldHide = LockscreenFaceUnlockIconPolicy.shouldHide(
            enabled = hideEnabled,
            onlyAfterUnlock = hideOnlyAfterUnlock,
            lockState = lockState,
        )
        tracked.hidden = shouldHide
        if (shouldHide) {
            hideIconViews(lockIconView)
            clearTipsStartMargin(controller, binding)
            tracked.overridden = true
        } else if (tracked.overridden) {
            tracked.overridden = false
            runCatching {
                viewBinding?.updateColorAndBackgroundVisibilityMethod?.invoke(lockIconView)
            }.onFailure { Log.w(TAG, "lock icon background restore failed", it) }
        }
    }

    private fun enforceHiddenIfNeeded(lockIconView: View) {
        val isHidden = synchronized(trackedControllers) {
            val controller = trackedViews[lockIconView]?.get() ?: return@synchronized false
            trackedControllers[controller]?.hidden == true
        }
        if (isHidden) {
            runCatching { hideIconViews(lockIconView) }
                .onFailure { Log.w(TAG, "lock icon re-hide failed", it) }
        }
    }

    private fun hideIconViews(lockIconView: View) {
        val resolvedViewBinding = viewBinding ?: return
        val innerIcon = resolvedViewBinding.resolveLockIcon(lockIconView)
        if (innerIcon != null && innerIcon.visibility != View.GONE) {
            innerIcon.visibility = View.GONE
        }
        val bgView = resolvedViewBinding.bgViewField?.get(lockIconView) as? View
        if (bgView != null && bgView.visibility != View.GONE) {
            bgView.visibility = View.GONE
        }
    }

    private fun clearTipsStartMargin(
        controller: Any,
        binding: LockscreenFaceUnlockIconPolicy.ControllerBinding,
    ) {
        val lazyField = binding.lockIconTipsControllerField ?: return
        runCatching {
            val lazy = lazyField.get(controller) ?: return
            val getMethod = lazy.javaClass.getMethod("get")
            val tipsController = getMethod.invoke(lazy) ?: return
            val setMargins = resolveTipsMarginMethod(tipsController.javaClass) ?: return
            setMargins.invoke(tipsController, 0, 0)
        }.onFailure { Log.w(TAG, "lock icon tips margin update failed", it) }
    }

    private fun resolveTipsMarginMethod(type: Class<*>): Method? {
        synchronized(tipsMarginMethodCache) {
            if (tipsMarginMethodCache.containsKey(type)) return tipsMarginMethodCache[type]
        }
        val method = runCatching {
            type.getMethod(
                "setTipsMarginStart",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
            ).apply { isAccessible = true }
        }.getOrNull()
        synchronized(tipsMarginMethodCache) { tipsMarginMethodCache[type] = method }
        return method
    }

    private fun refreshTrackedControllers() {
        val binding = controllerBinding ?: return
        val controllers = synchronized(trackedControllers) { trackedControllers.keys.toList() }
        for (controller in controllers) {
            runCatching { binding.checkUpdateStateAndVisibilityMethod.invoke(controller, false) }
                .onFailure { Log.w(TAG, "lock icon live refresh failed", it) }
        }
    }

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else main.post { action() }
    }
}

/** Pure visibility decisions and reflection bindings shared with JVM unit tests. */
internal object LockscreenFaceUnlockIconPolicy {
    const val STATE_LOCKED = 0
    const val STATE_UNLOCKED = 1
    const val STATE_FACE_SCANNING = 2
    const val STATE_FACE_FAILED = 4

    internal class ControllerBinding(
        val lockIconViewField: Field,
        val lastStateField: Field,
        val lockIconTipsControllerField: Field?,
        val checkUpdateStateAndVisibilityMethod: Method,
    )

    internal class LockIconViewBinding(
        val getLockIconMethod: Method?,
        val lockIconField: Field?,
        val bgViewField: Field?,
        val updateColorAndBackgroundVisibilityMethod: Method?,
    ) {
        fun resolveLockIcon(lockIconView: View): View? {
            getLockIconMethod?.let { method ->
                runCatching { method.invoke(lockIconView) as? View }.getOrNull()?.let { return it }
            }
            return lockIconField?.let { field ->
                runCatching { field.get(lockIconView) as? View }.getOrNull()
            }
        }
    }

    fun shouldHide(enabled: Boolean, onlyAfterUnlock: Boolean, lockState: Int): Boolean {
        if (!enabled) return false
        if (!onlyAfterUnlock) return true
        return lockState == STATE_UNLOCKED
    }

    fun acceptRevision(
        current: Long,
        incoming: Long,
        currentFromCache: Boolean,
        incomingFromCache: Boolean,
    ): Boolean = LockscreenMusicAppPolicy.acceptRevision(
        current,
        incoming,
        currentFromCache,
        incomingFromCache,
    )

    internal fun resolveControllerBinding(type: Class<*>): ControllerBinding? = runCatching {
        val lockIconViewField = type.getDeclaredField("lockIconView").apply { isAccessible = true }
        val lastStateField = type.getDeclaredField("lastState").apply { isAccessible = true }
        if (lastStateField.type != Int::class.javaPrimitiveType) return null
        val tipsControllerField = runCatching {
            type.getDeclaredField("lockIconTipsController").apply { isAccessible = true }
        }.getOrNull()
        val checkUpdateMethod = type.getDeclaredMethod(
            "checkUpdateStateAndVisibility",
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        ControllerBinding(
            lockIconViewField = lockIconViewField,
            lastStateField = lastStateField,
            lockIconTipsControllerField = tipsControllerField,
            checkUpdateStateAndVisibilityMethod = checkUpdateMethod,
        )
    }.getOrNull()

    internal fun resolveLockIconViewBinding(type: Class<*>): LockIconViewBinding? = runCatching {
        val getLockIconMethod = runCatching {
            type.getDeclaredMethod("getLockIcon").apply { isAccessible = true }
        }.getOrNull()
        val lockIconField = runCatching {
            type.getDeclaredField("mLockIcon").apply { isAccessible = true }
        }.getOrNull()
        if (getLockIconMethod == null && lockIconField == null) return null
        val bgViewField = runCatching {
            type.getDeclaredField("mBgView").apply { isAccessible = true }
        }.getOrNull()
        val updateBgMethod = runCatching {
            type.getDeclaredMethod("updateColorAndBackgroundVisibility").apply { isAccessible = true }
        }.getOrNull()
        LockIconViewBinding(
            getLockIconMethod = getLockIconMethod,
            lockIconField = lockIconField,
            bgViewField = bgViewField,
            updateColorAndBackgroundVisibilityMethod = updateBgMethod,
        )
    }.getOrNull()
}
