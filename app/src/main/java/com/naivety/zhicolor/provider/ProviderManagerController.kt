package com.naivety.zhicolor.provider

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.naivety.zhicolor.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ProviderUiToast(
    val messageRes: Int,
    val argInt: Int? = null,
)

internal object ProviderManagerController {
    private enum class QueuedKind { INSTALL, UNINSTALL }

    private data class QueuedRequest(
        val key: String,
        val kind: QueuedKind,
        val plugin: PluginUiModel?,
        val uninstallPackage: String?,
        val partOfBatch: Boolean,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var remoteCatalog by mutableStateOf<ProviderReleaseCatalog?>(null)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var updatableCount by mutableIntStateOf(0)
        private set
    var catalogRevision by mutableIntStateOf(0)
        private set
    var lastAssembled by mutableStateOf<AssembledPluginsUi?>(null)
        private set

    fun cacheAssembled(value: AssembledPluginsUi) {
        lastAssembled = value
    }

    val tasks = mutableStateMapOf<String, ProviderTaskProgress>()

    private val _events = MutableSharedFlow<ProviderUiToast>(extraBufferCapacity = 16)
    val events = _events.asSharedFlow()

    private val queue = ArrayDeque<QueuedRequest>()
    private var activeKey: String? = null
    private var activeJob: Job? = null
    private var refreshJob: Job? = null

    fun ensureLoaded(context: Context) {
        val app = context.applicationContext
        if (remoteCatalog == null) {
            scope.launch {
                val cached = withContext(Dispatchers.IO) {
                    ProviderReleaseRepository(app).loadCached()
                }
                if (cached != null && remoteCatalog == null) {
                    remoteCatalog = cached
                    recomputeUpdates(app)
                }
            }
        } else {
            recomputeUpdatesInBackground(app)
        }
        if (refreshJob?.isActive == true) return
        refreshJob = scope.launch {
            refreshing = true
            try {
                val fetched = ProviderReleaseRepository(app).fetchLatest(force = false)
                remoteCatalog = fetched
                recomputeUpdates(app)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Silent background refresh keeps cached release metadata intact.
            } finally {
                refreshing = false
            }
        }
    }

    fun refreshManually(context: Context) {
        val app = context.applicationContext
        if (refreshJob?.isActive == true) return
        refreshJob = scope.launch {
            refreshing = true
            try {
                val fetched = ProviderReleaseRepository(app).fetchLatest(force = true)
                remoteCatalog = fetched
                val count = recomputeUpdates(app)
                if (count > 0) {
                    emitEvent(R.string.plg_updates_summary, count)
                } else {
                    emitEvent(R.string.plg_up_to_date)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emitEvent(R.string.update_check_failed)
            } finally {
                refreshing = false
            }
        }
    }

    fun recomputeUpdatesInBackground(context: Context) {
        val app = context.applicationContext
        scope.launch { recomputeUpdates(app) }
    }

    fun installOrUpdate(context: Context, plugin: PluginUiModel) {
        if (plugin.remoteAsset == null) return
        enqueue(
            context.applicationContext,
            QueuedRequest(
                key = plugin.pluginKey,
                kind = QueuedKind.INSTALL,
                plugin = plugin,
                uninstallPackage = null,
                partOfBatch = false,
            ),
        )
    }

    fun updateAll(context: Context, plugins: List<PluginUiModel>) {
        val app = context.applicationContext
        for (plugin in plugins) {
            if (plugin.remoteAsset == null) continue
            enqueue(
                app,
                QueuedRequest(
                    key = plugin.pluginKey,
                    kind = QueuedKind.INSTALL,
                    plugin = plugin,
                    uninstallPackage = null,
                    partOfBatch = true,
                ),
            )
        }
    }

    fun uninstall(context: Context, key: String, packageName: String) {
        enqueue(
            context.applicationContext,
            QueuedRequest(
                key = key,
                kind = QueuedKind.UNINSTALL,
                plugin = null,
                uninstallPackage = packageName,
                partOfBatch = false,
            ),
        )
    }

    fun cancel(key: String) {
        if (activeKey == key) {
            activeJob?.cancel()
            activeJob = null
            activeKey = null
            tasks.remove(key)
            return
        }
        val removed = queue.removeAll { it.key == key }
        if (removed) {
            tasks.remove(key)
        }
    }

    private fun enqueue(app: Context, request: QueuedRequest) {
        if (activeKey == request.key || queue.any { it.key == request.key }) return
        tasks[request.key] = ProviderTaskProgress(ProviderTaskStage.QUEUED)
        queue.addLast(request)
        drainQueue(app)
    }

    private fun drainQueue(app: Context) {
        if (activeJob?.isActive == true) return
        val next = queue.removeFirstOrNull() ?: return
        activeKey = next.key
        activeJob = scope.launch {
            var batchSucceeded = 0
            try {
                val success = executeRequest(app, next)
                if (next.partOfBatch && success) batchSucceeded++
                while (true) {
                    val chained = queue.removeFirstOrNull() ?: break
                    activeKey = chained.key
                    val ok = executeRequest(app, chained)
                    if (chained.partOfBatch && ok) {
                        batchSucceeded++
                    }
                    if (!chained.partOfBatch && batchSucceeded > 0) {
                        emitEvent(R.string.plg_update_all_done)
                        batchSucceeded = 0
                    }
                }
                if (batchSucceeded > 0) {
                    emitEvent(R.string.plg_update_all_done)
                }
            } finally {
                activeKey = null
                activeJob = null
                drainQueue(app)
            }
        }
    }

    private suspend fun executeRequest(app: Context, request: QueuedRequest): Boolean {
        val installer = RootProviderInstaller(app)
        return try {
            when (request.kind) {
                QueuedKind.INSTALL -> {
                    val plugin = requireNotNull(request.plugin)
                    val asset = requireNotNull(plugin.remoteAsset)
                    val outcome = installer.downloadAndInstall(
                        allowedPackages = plugin.allowedInstallPackages,
                        targetPlayers = plugin.targetPlayers,
                        asset = asset,
                        onProgress = { progress ->
                            scope.launch(Dispatchers.Main.immediate) {
                                if (tasks.containsKey(request.key)) {
                                    tasks[request.key] = progress
                                }
                            }
                        },
                    )
                    tasks.remove(request.key)
                    recomputeUpdates(app)
                    catalogRevision++
                    if (!request.partOfBatch) {
                        emitEvent(
                            if (outcome.firstInstall) R.string.plg_installed_enable_lsposed
                            else R.string.plg_updated,
                        )
                    }
                    true
                }
                QueuedKind.UNINSTALL -> {
                    val pkg = requireNotNull(request.uninstallPackage)
                    installer.uninstall(
                        packageName = pkg,
                        onProgress = { progress ->
                            scope.launch(Dispatchers.Main.immediate) {
                                if (tasks.containsKey(request.key)) {
                                    tasks[request.key] = progress
                                }
                            }
                        },
                    )
                    tasks.remove(request.key)
                    recomputeUpdates(app)
                    catalogRevision++
                    emitEvent(R.string.plg_uninstalled)
                    true
                }
            }
        } catch (cancelled: CancellationException) {
            tasks.remove(request.key)
            throw cancelled
        } catch (failure: ProviderOperationException) {
            tasks.remove(request.key)
            emitEvent(failureMessageRes(failure.code))
            false
        } catch (_: Exception) {
            tasks.remove(request.key)
            emitEvent(
                if (request.kind == QueuedKind.UNINSTALL) R.string.plg_uninstall_failed
                else R.string.plg_err_install_failed,
            )
            false
        }
    }

    private suspend fun recomputeUpdates(app: Context): Int {
        val catalog = remoteCatalog
        val count = withContext(Dispatchers.IO) {
            ProviderCatalogAssembler.countInstalledUpdates(app, catalog)
        }
        updatableCount = count
        return count
    }

    private fun emitEvent(messageRes: Int, argInt: Int? = null) {
        _events.tryEmit(ProviderUiToast(messageRes, argInt))
    }

    private fun failureMessageRes(code: ProviderOperationFailureCode): Int = when (code) {
        ProviderOperationFailureCode.INVALID_DOWNLOAD_URL -> R.string.update_download_unavailable
        ProviderOperationFailureCode.NETWORK,
        ProviderOperationFailureCode.HTTP -> R.string.update_network_failed
        ProviderOperationFailureCode.DOWNLOAD_TOO_LARGE,
        ProviderOperationFailureCode.CHECKSUM_MISMATCH -> R.string.update_verification_failed
        ProviderOperationFailureCode.INVALID_APK,
        ProviderOperationFailureCode.PACKAGE_MISMATCH -> R.string.plg_err_invalid_apk
        ProviderOperationFailureCode.DOWNGRADE -> R.string.plg_err_downgrade
        ProviderOperationFailureCode.SIGNATURE_MISMATCH -> R.string.plg_err_signature
        ProviderOperationFailureCode.ROOT_REQUIRED -> R.string.update_root_required
        ProviderOperationFailureCode.INSTALL_FAILED -> R.string.plg_err_install_failed
        ProviderOperationFailureCode.UNINSTALL_FAILED -> R.string.plg_uninstall_failed
    }
}
