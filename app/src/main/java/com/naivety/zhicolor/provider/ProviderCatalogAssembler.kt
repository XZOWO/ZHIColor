package com.naivety.zhicolor.provider

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import com.naivety.zhicolor.bridge.BridgeSettings
import com.naivety.zhicolor.bridge.MusicAppCatalog
import java.util.Locale

internal data class InstalledPackageRecord(
    val packageName: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val isLyriconModule: Boolean,
    val xposedScopes: List<String>,
)

internal data class PluginUiModel(
    val pluginKey: String,
    val title: String,
    val moduleId: String?,
    val iconPackageName: String?,
    val targetPlayers: List<String>,
    val universal: Boolean,
    val installedPrimary: InstalledPackageRecord?,
    val installedLegacy: InstalledPackageRecord?,
    val activeProviderPackage: String?,
    val allowedInstallPackages: Set<String>,
    val remoteAsset: RemoteProviderAsset?,
    val hasUpdate: Boolean,
    val hasLegacyDuplicate: Boolean,
    @param:DrawableRes val fallbackIconRes: Int? = null,
) {
    val installed: Boolean get() = activeProviderPackage != null
    val installedVersionName: String? get() = installedPrimary?.versionName ?: installedLegacy?.versionName
    val remoteVersionName: String? get() = remoteAsset?.versionName
    val installTargetPackage: String? get() = installedPrimary?.packageName ?: allowedInstallPackages.firstOrNull()
}

internal data class DeviceMusicAppItem(
    val playerPackage: String,
    val appName: String,
    val providerInstalled: Boolean,
    val enabled: Boolean,
    val plugin: PluginUiModel?,
    val nativeReady: Boolean,
)

internal data class AssembledPluginsUi(
    val updatablePlugins: List<PluginUiModel>,
    val deviceApps: List<DeviceMusicAppItem>,
    val universalPlugins: List<PluginUiModel>,
    val morePlugins: List<PluginUiModel>,
)

internal data class ProviderCatalogInput(
    val musicEntries: List<MusicAppCatalog.Entry>,
    val installedPackages: Map<String, InstalledPackageRecord>,
    val playerEnabled: Map<String, Boolean>,
    val boundProviders: Map<String, String>,
    val remoteCatalog: ProviderReleaseCatalog?,
)

internal object ProviderCatalogAssembler {
    fun loadInput(
        context: Context,
        musicEntries: List<MusicAppCatalog.Entry>,
        remoteCatalog: ProviderReleaseCatalog?,
    ): ProviderCatalogInput {
        val pm = context.packageManager
        val installedPackages = LinkedHashMap<String, InstalledPackageRecord>()
        val knownProviderSet = MusicAppCatalog.knownProviderPackages()

        val apps = getInstalledApps(pm)
        for (appInfo in apps) {
            if (appInfo.packageName == context.packageName) continue
            val isModule = appInfo.metaData?.getBoolean("lyricon_module", false) == true
            val isKnownProvider = appInfo.packageName in knownProviderSet
            val isKnownTarget = ProviderCatalogSpec.byPlayerPackage(appInfo.packageName) != null ||
                musicEntries.any { it.packageName == appInfo.packageName }
            if (!isModule && !isKnownProvider && !isKnownTarget) continue

            val pkgInfo = getPackageInfo(pm, appInfo.packageName) ?: continue
            val scopes = if (isModule) readXposedScopes(pm, appInfo) else emptyList()
            installedPackages[appInfo.packageName] = InstalledPackageRecord(
                packageName = appInfo.packageName,
                label = pm.getApplicationLabel(appInfo).toString().ifBlank { appInfo.packageName },
                versionName = pkgInfo.versionName.orEmpty().ifBlank { pkgInfo.longVersionCode.toString() },
                versionCode = pkgInfo.longVersionCode,
                isLyriconModule = isModule,
                xposedScopes = scopes,
            )
        }

        val playerEnabled = musicEntries.associate { entry ->
            entry.packageName to BridgeSettings.playerEnabled(context, entry.packageName)
        }
        val boundProviders = LinkedHashMap<String, String>()
        for ((key, value) in BridgeSettings.controls(context).all) {
            if (key.startsWith("provider.") && value is String && value.isNotBlank()) {
                boundProviders[key.removePrefix("provider.")] = value
            }
        }
        return ProviderCatalogInput(
            musicEntries = musicEntries,
            installedPackages = installedPackages,
            playerEnabled = playerEnabled,
            boundProviders = boundProviders,
            remoteCatalog = remoteCatalog,
        )
    }

    fun assemble(
        input: ProviderCatalogInput,
        resolveFallbackName: (Int) -> String,
    ): AssembledPluginsUi {
        val consumedProviderPackages = LinkedHashSet<String>()
        val specModels = LinkedHashMap<String, PluginUiModel>()
        val remoteAssets = input.remoteCatalog?.assetsByModule.orEmpty()

        for (spec in ProviderCatalogSpec.ALL) {
            val primary = input.installedPackages[spec.primaryPackage]
            val legacy = spec.legacyPackage?.let { input.installedPackages[it] }
            primary?.let { consumedProviderPackages.add(it.packageName) }
            legacy?.let { consumedProviderPackages.add(it.packageName) }
            val active = primary ?: legacy
            val remote = remoteAssets[spec.moduleId]

            val installedTarget = spec.targetPlayers.firstNotNullOfOrNull { targetPkg ->
                input.installedPackages[targetPkg]
            }
            val title = installedTarget?.label
                ?: resolveFallbackName(spec.fallbackNameRes).ifBlank { active?.label ?: spec.moduleId }
            val iconPkg = installedTarget?.packageName ?: active?.packageName
            val hasUpdate = remote != null && active != null &&
                ProviderVersionPolicy.hasUpdate(active.versionName, remote.versionName)

            specModels[spec.moduleId] = PluginUiModel(
                pluginKey = spec.moduleId,
                title = title,
                moduleId = spec.moduleId,
                iconPackageName = iconPkg,
                targetPlayers = spec.targetPlayers,
                universal = spec.universal,
                installedPrimary = primary,
                installedLegacy = legacy,
                activeProviderPackage = active?.packageName,
                allowedInstallPackages = spec.allPackages.toSet(),
                remoteAsset = remote,
                hasUpdate = hasUpdate,
                hasLegacyDuplicate = primary != null && legacy != null,
                fallbackIconRes = spec.fallbackIconRes,
            )
        }

        // Dynamic remote modules not yet listed in ProviderCatalogSpec.ALL.
        val dynamicRemoteModels = ArrayList<PluginUiModel>()
        for ((moduleId, asset) in remoteAssets) {
            if (specModels.containsKey(moduleId)) continue
            if (moduleId in ProviderCatalogSpec.EXCLUDED_REMOTE_MODULES) continue
            dynamicRemoteModels += PluginUiModel(
                pluginKey = "remote:$moduleId",
                title = formatModuleTitle(moduleId),
                moduleId = moduleId,
                iconPackageName = null,
                targetPlayers = emptyList(),
                universal = moduleId.endsWith("-provider"),
                installedPrimary = null,
                installedLegacy = null,
                activeProviderPackage = null,
                allowedInstallPackages = emptySet(),
                remoteAsset = asset,
                hasUpdate = false,
                hasLegacyDuplicate = false,
            )
        }

        // Custom / third-party installed Lyricon providers.
        val customByPlayer = LinkedHashMap<String, InstalledPackageRecord>()
        val orphanCustomModules = ArrayList<PluginUiModel>()
        val knownPlayerSet = input.musicEntries.map { it.packageName }.toSet()

        for (record in input.installedPackages.values) {
            if (!record.isLyriconModule && record.packageName !in MusicAppCatalog.knownProviderPackages()) continue
            if (record.packageName in consumedProviderPackages) continue
            if (record.packageName in ProviderCatalogSpec.EXCLUDED_PROVIDER_PACKAGES) continue
            val matchedPlayers = record.xposedScopes.filter { it in knownPlayerSet }
            if (matchedPlayers.isNotEmpty()) {
                matchedPlayers.forEach { player -> customByPlayer.putIfAbsent(player, record) }
            } else {
                orphanCustomModules += PluginUiModel(
                    pluginKey = "local:${record.packageName}",
                    title = record.label,
                    moduleId = null,
                    iconPackageName = record.packageName,
                    targetPlayers = record.xposedScopes,
                    universal = false,
                    installedPrimary = record,
                    installedLegacy = null,
                    activeProviderPackage = record.packageName,
                    allowedInstallPackages = emptySet(),
                    remoteAsset = null,
                    hasUpdate = false,
                    hasLegacyDuplicate = false,
                )
            }
        }

        // Link installed device music apps to their plugins.
        val linkedSpecKeys = LinkedHashSet<String>()
        val deviceApps = input.musicEntries.map { entry ->
            val spec = ProviderCatalogSpec.byPlayerPackage(entry.packageName)
            val modelFromSpec = spec?.let { specModels[it.moduleId] }?.also { linkedSpecKeys.add(it.pluginKey) }
            val model = modelFromSpec ?: run {
                val boundPkg = input.boundProviders[entry.packageName]
                val customRecord = customByPlayer[entry.packageName]
                    ?: boundPkg?.takeIf { it != entry.packageName }?.let { pkg ->
                        input.installedPackages[pkg]?.takeIf {
                            pkg !in ProviderCatalogSpec.EXCLUDED_PROVIDER_PACKAGES &&
                                (it.isLyriconModule || pkg in MusicAppCatalog.knownProviderPackages())
                        }
                    }
                customRecord?.let { record ->
                    PluginUiModel(
                        pluginKey = "local:${record.packageName}",
                        title = entry.name,
                        moduleId = null,
                        iconPackageName = entry.packageName,
                        targetPlayers = listOf(entry.packageName),
                        universal = false,
                        installedPrimary = record,
                        installedLegacy = null,
                        activeProviderPackage = record.packageName,
                        allowedInstallPackages = emptySet(),
                        remoteAsset = null,
                        hasUpdate = false,
                        hasLegacyDuplicate = false,
                    )
                }
            }
            val effectiveProviderInstalled = entry.providerInstalled || (model?.installed == true)
            DeviceMusicAppItem(
                playerPackage = entry.packageName,
                appName = entry.name,
                providerInstalled = effectiveProviderInstalled,
                enabled = input.playerEnabled[entry.packageName] == true,
                plugin = model,
                nativeReady = effectiveProviderInstalled && model == null,
            )
        }.sortedWith(
            compareByDescending<DeviceMusicAppItem> { it.providerInstalled }
                .thenByDescending { it.plugin?.remoteAsset != null }
                .thenBy { it.appName.lowercase(Locale.ROOT) }
                .thenBy { it.playerPackage },
        )

        val universalPlugins = buildList {
            for (model in specModels.values) {
                if (model.universal) add(model)
            }
            for (model in dynamicRemoteModels) {
                if (model.universal) add(model)
            }
        }

        val morePlugins = buildList {
            for (model in specModels.values) {
                if (!model.universal && model.pluginKey !in linkedSpecKeys) {
                    val hasAnyInstalledTarget = model.targetPlayers.any { it in input.installedPackages }
                    if (!hasAnyInstalledTarget) add(model)
                }
            }
            addAll(orphanCustomModules)
            for (model in dynamicRemoteModels) {
                if (!model.universal) add(model)
            }
        }.sortedWith(
            compareByDescending<PluginUiModel> { it.installed }
                .thenBy { it.title.lowercase(Locale.ROOT) }
                .thenBy { it.pluginKey },
        )

        val updatablePlugins = specModels.values
            .filter { it.hasUpdate }
            .sortedWith(compareBy<PluginUiModel> { it.title.lowercase(Locale.ROOT) }.thenBy { it.pluginKey })

        return AssembledPluginsUi(
            updatablePlugins = updatablePlugins,
            deviceApps = deviceApps,
            universalPlugins = universalPlugins,
            morePlugins = morePlugins,
        )
    }

    fun countInstalledUpdates(
        context: Context,
        remoteCatalog: ProviderReleaseCatalog?,
    ): Int {
        if (remoteCatalog == null || remoteCatalog.assetsByModule.isEmpty()) return 0
        val pm = context.packageManager
        var count = 0
        for (spec in ProviderCatalogSpec.ALL) {
            val remote = remoteCatalog.assetsByModule[spec.moduleId] ?: continue
            val activeVersion = getPackageInfo(pm, spec.primaryPackage)?.versionName
                ?: spec.legacyPackage?.let { getPackageInfo(pm, it)?.versionName }
                ?: continue
            if (ProviderVersionPolicy.hasUpdate(activeVersion, remote.versionName)) {
                count++
            }
        }
        return count
    }

    private fun formatModuleTitle(moduleId: String): String =
        moduleId.split('-')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString() }
            }

    private fun getInstalledApps(pm: PackageManager): List<ApplicationInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }

    private fun getPackageInfo(pm: PackageManager, pkg: String): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
    }.getOrNull()

    private fun readXposedScopes(pm: PackageManager, info: ApplicationInfo): List<String> {
        val scopeResId = info.metaData?.getInt("xposedscope", 0) ?: 0
        if (scopeResId == 0) return emptyList()
        return runCatching {
            pm.getResourcesForApplication(info).getStringArray(scopeResId)
                .filter { it.isNotBlank() && it != "com.android.systemui" }
        }.getOrDefault(emptyList())
    }
}
