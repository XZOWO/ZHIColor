package com.naivety.zhicolor.provider

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.MusicAppCatalog
import com.naivety.zhicolor.core.CommandResult
import com.naivety.zhicolor.core.RootSessionFactory
import com.naivety.zhicolor.core.SuSession
import com.naivety.zhicolor.update.DownloadProgressReporter
import com.naivety.zhicolor.update.UpdateApkPolicy
import com.naivety.zhicolor.update.UpdateDownloadProtocol
import com.naivety.zhicolor.update.UpdateDownloadStage
import com.naivety.zhicolor.update.UpdateOperationException
import com.naivety.zhicolor.update.UpdateOperationFailureCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID

internal enum class ProviderOperationFailureCode {
    INVALID_DOWNLOAD_URL,
    NETWORK,
    HTTP,
    DOWNLOAD_TOO_LARGE,
    CHECKSUM_MISMATCH,
    INVALID_APK,
    PACKAGE_MISMATCH,
    DOWNGRADE,
    SIGNATURE_MISMATCH,
    ROOT_REQUIRED,
    INSTALL_FAILED,
    UNINSTALL_FAILED,
}

internal class ProviderOperationException(
    val code: ProviderOperationFailureCode,
    cause: Throwable? = null,
) : Exception(code.name, cause)

internal enum class ProviderTaskStage {
    QUEUED,
    CONNECTING,
    DOWNLOADING,
    VERIFYING,
    VALIDATING,
    INSTALLING,
    UNINSTALLING,
}

internal data class ProviderTaskProgress(
    val stage: ProviderTaskStage,
    val progressPercent: Int? = null,
)

internal data class ProviderInstallOutcome(
    val packageName: String,
    val firstInstall: Boolean,
)

internal class RootProviderInstaller(
    private val context: Context,
    private val sessions: RootSessionFactory = RootSessionFactory { SuSession() },
    private val openConnection: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
) {
    suspend fun downloadAndInstall(
        allowedPackages: Set<String>,
        targetPlayers: List<String>,
        asset: RemoteProviderAsset,
        onProgress: (ProviderTaskProgress) -> Unit = {},
    ): ProviderInstallOutcome = withTimeout(OPERATION_TIMEOUT_MS) {
        if (!ProviderUrlPolicy.githubAssetDownload(asset.downloadUrl)) {
            throw ProviderOperationException(ProviderOperationFailureCode.INVALID_DOWNLOAD_URL)
        }
        val tempApk = File.createTempFile("zhicolor-provider-", ".apk", context.cacheDir)
        try {
            val reporter = DownloadProgressReporter { dl ->
                val stage = when (dl.stage) {
                    UpdateDownloadStage.CONNECTING -> ProviderTaskStage.CONNECTING
                    UpdateDownloadStage.DOWNLOADING -> ProviderTaskStage.DOWNLOADING
                    UpdateDownloadStage.VERIFYING -> ProviderTaskStage.VERIFYING
                    UpdateDownloadStage.VALIDATING -> ProviderTaskStage.VALIDATING
                }
                onProgress(ProviderTaskProgress(stage, dl.percent))
            }
            try {
                runInterruptible(Dispatchers.IO) {
                    UpdateDownloadProtocol.download(
                        startUrl = asset.downloadUrl,
                        output = tempApk,
                        expectedSha256 = asset.sha256.lowercase(Locale.ROOT),
                        maxBytes = ProviderUrlPolicy.MAX_PROVIDER_APK_BYTES,
                        connectTimeoutMs = CONNECT_TIMEOUT_MS,
                        readTimeoutMs = READ_TIMEOUT_MS,
                        openConnection = openConnection,
                        onProgress = { reporter.report(it) },
                        allowStartUrl = ProviderUrlPolicy::githubAssetDownload,
                        allowRedirectUrl = ProviderUrlPolicy::githubAssetRedirect,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: UpdateOperationException) {
                throw ProviderOperationException(mapDownloadFailure(failure.code), failure)
            }

            onProgress(ProviderTaskProgress(ProviderTaskStage.VALIDATING))
            val validation = runInterruptible(Dispatchers.IO) {
                validateArchive(tempApk, allowedPackages)
            }

            onProgress(ProviderTaskProgress(ProviderTaskStage.INSTALLING))
            runInterruptible(Dispatchers.IO) {
                installWithRoot(tempApk, asset.sha256)
            }

            val installed = waitForInstalled(validation.packageName, validation.versionCode)
            if (!installed) {
                throw ProviderOperationException(ProviderOperationFailureCode.INSTALL_FAILED)
            }

            runInterruptible(Dispatchers.IO) {
                bindAndEnableAfterInstall(
                    providerPackage = validation.packageName,
                    targetPlayers = targetPlayers,
                    firstInstall = !validation.wasAlreadyInstalled,
                )
            }
            ProviderInstallOutcome(
                packageName = validation.packageName,
                firstInstall = !validation.wasAlreadyInstalled,
            )
        } finally {
            tempApk.delete()
        }
    }

    suspend fun uninstall(packageName: String, onProgress: (ProviderTaskProgress) -> Unit = {}) =
        withTimeout(UNINSTALL_TIMEOUT_MS) {
            if (!RootProviderProtocol.validPackageName(packageName, context.packageName) ||
                !MusicAppCatalog.isLyriconProvider(context, packageName)
            ) {
                throw ProviderOperationException(ProviderOperationFailureCode.PACKAGE_MISMATCH)
            }
            onProgress(ProviderTaskProgress(ProviderTaskStage.UNINSTALLING))
            val result = runInterruptible(Dispatchers.IO) {
                uninstallWithRoot(packageName)
            }
            val gone = waitForUninstalled(packageName)
            if (!gone && result.exitCode != 0) {
                throw ProviderOperationException(ProviderOperationFailureCode.UNINSTALL_FAILED)
            }
            if (!gone) {
                throw ProviderOperationException(ProviderOperationFailureCode.UNINSTALL_FAILED)
            }
            runInterruptible(Dispatchers.IO) {
                BridgeSettings.clearProviderBinding(context, packageName)
            }
        }

    private data class ArchiveValidation(
        val packageName: String,
        val versionCode: Long,
        val wasAlreadyInstalled: Boolean,
    )

    private fun validateArchive(apk: File, allowedPackages: Set<String>): ArchiveValidation {
        val archive = getArchiveInfo(apk)
            ?: throw ProviderOperationException(ProviderOperationFailureCode.INVALID_APK)
        val packageName = archive.packageName.orEmpty()
        if (!RootProviderProtocol.validPackageName(packageName, context.packageName) ||
            (allowedPackages.isNotEmpty() && packageName !in allowedPackages)
        ) {
            throw ProviderOperationException(ProviderOperationFailureCode.PACKAGE_MISMATCH)
        }
        val declaredModule = archive.applicationInfo?.metaData?.getBoolean("lyricon_module", false) == true ||
            packageName in MusicAppCatalog.knownProviderPackages()
        if (!declaredModule) {
            throw ProviderOperationException(ProviderOperationFailureCode.INVALID_APK)
        }
        val archiveVersionCode = archive.longVersionCode
        val existing = getInstalledPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (existing != null) {
            if (archiveVersionCode < existing.longVersionCode) {
                throw ProviderOperationException(ProviderOperationFailureCode.DOWNGRADE)
            }
            val oldSigning = existing.signingInfo
            val newSigning = archive.signingInfo
            if (oldSigning == null || newSigning == null || !UpdateApkPolicy.signersCompatible(
                    installedSigners = oldSigning.apkContentsSigners.orEmpty().map(Signature::toByteArray),
                    updateSigners = newSigning.apkContentsSigners.orEmpty().map(Signature::toByteArray),
                    updateSignerHistory = newSigning.signingCertificateHistory.orEmpty().map(Signature::toByteArray),
                    installedMultipleSigners = oldSigning.hasMultipleSigners(),
                    updateMultipleSigners = newSigning.hasMultipleSigners(),
                )
            ) {
                throw ProviderOperationException(ProviderOperationFailureCode.SIGNATURE_MISMATCH)
            }
        }
        return ArchiveValidation(
            packageName = packageName,
            versionCode = archiveVersionCode,
            wasAlreadyInstalled = existing != null,
        )
    }

    private fun installWithRoot(apk: File, sha256: String) {
        val stagingId = UUID.randomUUID().toString().replace("-", "")
        val command = RootProviderProtocol.installCommand(stagingId, apk.canonicalPath, sha256)
        val session = try {
            sessions.open()
        } catch (failure: Exception) {
            throw ProviderOperationException(ProviderOperationFailureCode.ROOT_REQUIRED, failure)
        }
        session.use { root ->
            val auth = runCatching { root.run("id -u") }.getOrDefault(CommandResult(-1, ""))
            if (!RootProviderProtocol.rootAuthorized(auth)) {
                throw ProviderOperationException(ProviderOperationFailureCode.ROOT_REQUIRED)
            }
            val result = runCatching { root.run(command) }.getOrDefault(CommandResult(-1, ""))
            if (result.exitCode != 0) {
                if (Thread.currentThread().isInterrupted || result.exitCode < 0) {
                    runCatching { sessions.open().use { it.run(RootProviderProtocol.cleanupCommand(stagingId)) } }
                }
                val output = result.output.uppercase(Locale.ROOT)
                when {
                    "INSTALL_FAILED_VERSION_DOWNGRADE" in output ->
                        throw ProviderOperationException(ProviderOperationFailureCode.DOWNGRADE)
                    "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in output ->
                        throw ProviderOperationException(ProviderOperationFailureCode.SIGNATURE_MISMATCH)
                    else ->
                        throw ProviderOperationException(ProviderOperationFailureCode.INSTALL_FAILED)
                }
            }
        }
    }

    private fun uninstallWithRoot(packageName: String): CommandResult {
        val command = RootProviderProtocol.uninstallCommand(packageName, context.packageName)
        val session = try {
            sessions.open()
        } catch (failure: Exception) {
            throw ProviderOperationException(ProviderOperationFailureCode.ROOT_REQUIRED, failure)
        }
        return session.use { root ->
            val auth = runCatching { root.run("id -u") }.getOrDefault(CommandResult(-1, ""))
            if (!RootProviderProtocol.rootAuthorized(auth)) {
                throw ProviderOperationException(ProviderOperationFailureCode.ROOT_REQUIRED)
            }
            runCatching { root.run(command) }.getOrDefault(CommandResult(-1, ""))
        }
    }

    private suspend fun waitForInstalled(packageName: String, expectedVersionCode: Long): Boolean {
        repeat(18) { attempt ->
            val installed = getInstalledPackageInfo(packageName, 0)
            if (installed != null && installed.longVersionCode >= expectedVersionCode) {
                return true
            }
            if (attempt < 17) delay(150L)
        }
        return false
    }

    private suspend fun waitForUninstalled(packageName: String): Boolean {
        repeat(15) { attempt ->
            if (!isPackageInstalled(packageName)) return true
            if (attempt < 14) delay(150L)
        }
        return !isPackageInstalled(packageName)
    }

    private fun bindAndEnableAfterInstall(
        providerPackage: String,
        targetPlayers: List<String>,
        firstInstall: Boolean,
    ) {
        MusicAppCatalog.invalidate()
        val scopePlayers = LinkedHashSet<String>(targetPlayers)
        runCatching {
            val info = getInstalledApplicationInfo(providerPackage, PackageManager.GET_META_DATA)
            val scopeResId = info?.metaData?.getInt("xposedscope", 0) ?: 0
            if (scopeResId != 0) {
                val res = context.packageManager.getResourcesForApplication(providerPackage)
                res.getStringArray(scopeResId).forEach { scopePlayers.add(it) }
            }
        }
        val installedPlayers = scopePlayers.filter { player ->
            player != context.packageName &&
                player != "com.android.systemui" &&
                isPackageInstalled(player)
        }
        for (player in installedPlayers) {
            BridgeSettings.recordProvider(context, player, providerPackage)
            if (firstInstall) {
                BridgeSettings.setPlayerEnabled(context, player, true)
            }
        }
        if (installedPlayers.isEmpty()) {
            BridgeSettings.sync(context)
        }
    }

    private fun getArchiveInfo(apk: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.PackageInfoFlags.of(
                    (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_META_DATA).toLong(),
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_META_DATA,
            )
        }

    private fun getInstalledPackageInfo(packageName: String, flags: Int): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(flags.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(packageName, flags)
        }
    }.getOrNull()

    private fun getInstalledApplicationInfo(packageName: String, flags: Int): ApplicationInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(flags.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getApplicationInfo(packageName, flags)
        }
    }.getOrNull()

    private fun isPackageInstalled(packageName: String): Boolean {
        val info = getInstalledApplicationInfo(packageName, 0) ?: return false
        return (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0
    }

    private fun mapDownloadFailure(code: UpdateOperationFailureCode): ProviderOperationFailureCode = when (code) {
        UpdateOperationFailureCode.MISSING_DOWNLOAD_URL,
        UpdateOperationFailureCode.MISSING_SHA256,
        UpdateOperationFailureCode.INVALID_DOWNLOAD_URL -> ProviderOperationFailureCode.INVALID_DOWNLOAD_URL
        UpdateOperationFailureCode.NETWORK -> ProviderOperationFailureCode.NETWORK
        UpdateOperationFailureCode.HTTP -> ProviderOperationFailureCode.HTTP
        UpdateOperationFailureCode.DOWNLOAD_TOO_LARGE -> ProviderOperationFailureCode.DOWNLOAD_TOO_LARGE
        UpdateOperationFailureCode.CHECKSUM_MISMATCH -> ProviderOperationFailureCode.CHECKSUM_MISMATCH
        else -> ProviderOperationFailureCode.INVALID_APK
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 15_000
        const val OPERATION_TIMEOUT_MS = 180_000L
        const val UNINSTALL_TIMEOUT_MS = 30_000L
    }
}
