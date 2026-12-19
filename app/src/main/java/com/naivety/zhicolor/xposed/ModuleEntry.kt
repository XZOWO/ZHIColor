package com.naivety.zhicolor.xposed

import android.app.Application
import android.media.MediaMetadata
import android.media.session.MediaController
import android.os.Handler
import android.util.Log
import com.naivety.zhicolor.bridge.SystemUiMetadataPublisher
import com.naivety.zhicolor.bridge.ZhiBridgeRuntime
import com.naivety.zhicolor.lyrics.LyriconBridgeRuntime
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/** SystemUI ingress and native metadata delivery; the separate core entry owns rendering hooks. */
class ModuleEntry : XposedModule() {
    private var processName = ""
    override fun onModuleLoaded(param: ModuleLoadedParam) { processName = param.processName }

    override fun onPackageReady(param: PackageReadyParam) {
        val isSystemUi = param.packageName == "com.android.systemui" && processName == "com.android.systemui"
        val isContourTarget = isContourTargetProcess(param.packageName, processName)
        if (!isSystemUi && !isContourTarget) return

        android.util.Log.i(
            "ZHIColorEntry",
            "ModuleEntry ready: version=${com.naivety.zhicolor.BuildConfig.VERSION_NAME}" +
                "(${com.naivety.zhicolor.BuildConfig.VERSION_CODE}) pkg=${param.packageName}" +
                " proc=$processName pid=${android.os.Process.myPid()}" +
                " uptimeMs=${android.os.SystemClock.uptimeMillis()}",
        )

        if (isContourTarget) {
            runCatching { ContourGlowHighlightHook.install(this, param.packageName, param.classLoader) }
                .onFailure { Log.w(TAG, "contour highlight hook failed", it) }
        }
        if (isSystemUi) {
            runCatching { LockscreenMusicAppHook.install(this, param.classLoader) }
                .onFailure { Log.w(TAG, "lockscreen music app hook failed", it) }
            runCatching { FluidCloudAudioAnimationHook.install(this, param.classLoader) }
                .onFailure { Log.w(TAG, "fluid cloud audio hook failed", it) }
            runCatching { LockscreenFaceUnlockIconHook.install(this, param.classLoader) }
                .onFailure { Log.w(TAG, "face unlock icon hook failed", it) }
            // Each hook installs independently: an OEM method change must not prevent source startup.
            runCatching {
                hook(MediaController::class.java.getDeclaredMethod("getMetadata"))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                        val result = chain.proceed()
                        val controller = chain.thisObject as? MediaController
                        if (controller != null) {
                            runCatching {
                                SystemUiMetadataPublisher.observe(controller, false)
                                if (result is MediaMetadata) ZhiBridgeRuntime.decorate(result, controller.packageName)
                            }.onFailure { Log.w(TAG, "metadata read overlay failed", it) }
                        }
                        result
                    }
            }.onFailure { Log.w(TAG, "metadata read hook failed", it) }
            runCatching {
                hook(MediaController::class.java.getDeclaredMethod(
                    "registerCallback", MediaController.Callback::class.java, Handler::class.java))
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                        val result = chain.proceed()
                        (chain.thisObject as? MediaController)?.let { SystemUiMetadataPublisher.observe(it, true) }
                        result
                    }
            }.onFailure { Log.w(TAG, "metadata listener hook failed", it) }
            runCatching {
                hook(SystemUiMetadataPublisher.dispatchMethod())
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                        val controller = chain.thisObject as? MediaController
                        if (controller == null || !SystemUiMetadataPublisher.isMetadataMessage(chain.getArg(0))) {
                            chain.proceed()
                        } else {
                            val metadata = chain.getArg(1) as? MediaMetadata
                            val payload = runCatching {
                                if (metadata == null) null else ZhiBridgeRuntime.decorate(metadata, controller.packageName)
                            }.onFailure { Log.w(TAG, "metadata event overlay failed", it) }.getOrNull()
                            val result = chain.proceed()
                            SystemUiMetadataPublisher.delivered(controller, payload)
                            result
                        }
                    }
                Log.i(TAG, "native metadata callback hook ready")
            }.onFailure { Log.w(TAG, "metadata dispatch hook failed", it) }
        }

        runCatching {
            var type: Class<*>? = param.classLoader.loadClass(
                param.applicationInfo.className ?: Application::class.java.name)
            var onCreate: java.lang.reflect.Method? = null
            while (onCreate == null) {
                val currentType = type ?: break
                onCreate = runCatching { currentType.getDeclaredMethod("onCreate") }.getOrNull()
                type = currentType.superclass
            }
            hook(checkNotNull(onCreate)).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? Application)?.let { startRuntime(it, isSystemUi) }
                    result
                }
            // Covers a framework hot attach after Application.onCreate has already completed.
            val current = Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentApplication").apply { isAccessible = true }.invoke(null)
            (current as? Application)?.takeIf { it.packageName == param.packageName }?.let {
                startRuntime(it, isSystemUi)
            }
        }.onFailure { Log.w(TAG, "application startup hook failed", it) }
    }

    private fun startRuntime(app: Application, isSystemUi: Boolean) {
        runCatching { ContourGlowHighlightHook.initialize(app) }
            .onFailure { Log.w(TAG, "contour highlight initialization failed", it) }
        if (!isSystemUi) return
        runCatching { FluidCloudAudioEngine.initialize(app) }
            .onFailure { Log.w(TAG, "fluid cloud audio engine initialization failed", it) }
        runCatching { LockscreenMusicAppHook.initialize(app) }
            .onFailure { Log.w(TAG, "tool settings initialization failed", it) }
        runCatching { FluidCloudAudioAnimationHook.initialize(app) }
            .onFailure { Log.w(TAG, "fluid cloud audio initialization failed", it) }
        runCatching { LockscreenFaceUnlockIconHook.initialize(app) }
            .onFailure { Log.w(TAG, "face unlock icon initialization failed", it) }
        runCatching { SystemUIMediaBridge.initialize(app) }
            .onFailure { Log.w(TAG, "home media bridge initialization failed", it) }
        runCatching { LyriconBridgeRuntime.start(app) }
            .onFailure { Log.w(TAG, "lyric bridge initialization failed", it) }
    }

    private companion object {
        const val TAG = "ZHIColorDelivery"
    }
}

private val CONTOUR_PACKAGES = setOf(
    "com.android.systemui",
    "com.android.launcher",
    "com.android.settings",
    "com.oplus.uxdesign",
    "com.coloros.assistantscreen",
    "com.coloros.smartsidebar",
)

private val SMARTSIDEBAR_UI_PROCESSES = setOf(
    "com.coloros.smartsidebar",
    "com.coloros.smartsidebar:ui",
    "com.coloros.smartsidebar:edgepanel",
    "com.coloros.smartsidebar:setting",
)

internal fun isContourTargetProcess(packageName: String, processName: String): Boolean =
    when (packageName) {
        "com.coloros.smartsidebar" -> processName in SMARTSIDEBAR_UI_PROCESSES
        else -> packageName in CONTOUR_PACKAGES && processName == packageName
    }
