package com.naivety.zhicolor.provider

import com.naivety.zhicolor.bridge.MusicAppCatalog
import org.junit.Assert.*
import org.junit.Test

class ProviderCatalogAssemblerTest {
    private val sha = "ab".repeat(32)

    private fun remoteCatalog(vararg pairs: Pair<String, String>): ProviderReleaseCatalog {
        val assets = pairs.associate { (moduleId, ver) ->
            moduleId to RemoteProviderAsset(
                moduleId = moduleId,
                versionName = ver,
                abi = null,
                fileName = "$moduleId-$ver-release.apk",
                downloadUrl = "https://github.com/XZOWO/LyricProvider/releases/download/zhi-20261123/$moduleId-$ver-release.apk",
                sha256 = sha,
                sizeBytes = 600_000L,
            )
        }
        return ProviderReleaseCatalog("zhi-20261123", "2026-11-23T10:21:16Z", assets, 1_000L)
    }

    @Test fun assemblesUpdatesDeviceAppsUniversalsAndMoreWithoutDuplicates() {
        val apple = MusicAppCatalog.Entry("com.apple.android.music", "Apple Music", true)
        val netease = MusicAppCatalog.Entry("com.netease.cloudmusic", "网易云音乐", true)
        val kuwo = MusicAppCatalog.Entry("cn.kuwo.player", "酷我音乐", false)
        val nativePlayer = MusicAppCatalog.Entry("com.example.nativeplayer", "Native Player", true)
        val plainPlayer = MusicAppCatalog.Entry("com.example.plainplayer", "Plain Player", false)

        val installed = linkedMapOf(
            "com.apple.android.music" to InstalledPackageRecord("com.apple.android.music", "Apple Music", "4.9", 490, false, emptyList()),
            "com.naivety.lyricon.amprovider" to InstalledPackageRecord("com.naivety.lyricon.amprovider", "AM Provider", "1.0.30", 6, true, listOf("com.apple.android.music")),
            "com.netease.cloudmusic" to InstalledPackageRecord("com.netease.cloudmusic", "网易云音乐", "9.1", 910, false, emptyList()),
            "io.github.proify.lyricon.cmprovider" to InstalledPackageRecord("io.github.proify.lyricon.cmprovider", "NetEase Legacy", "1.19", 9, true, listOf("com.netease.cloudmusic")),
            "com.naivety.lyricon.cloudprovider" to InstalledPackageRecord("com.naivety.lyricon.cloudprovider", "云歌词支持", "1.0.0", 1, true, emptyList()),
            "com.naivety.lyricon.carprovider" to InstalledPackageRecord("com.naivety.lyricon.carprovider", "Car Lyrics", "1.0.0", 1, true, emptyList()),
            "io.github.proify.lyricon.meizuprovider" to InstalledPackageRecord("io.github.proify.lyricon.meizuprovider", "Meizu Lyrics", "1.0.0", 1, true, emptyList()),
            "com.example.orphan" to InstalledPackageRecord("com.example.orphan", "Custom Orphan", "2.0", 2, true, listOf("com.missing.player")),
        )

        val input = ProviderCatalogInput(
            musicEntries = listOf(plainPlayer, kuwo, apple, netease, nativePlayer),
            installedPackages = installed,
            playerEnabled = mapOf(
                "com.apple.android.music" to true,
                "com.netease.cloudmusic" to true,
                "com.example.nativeplayer" to false,
            ),
            boundProviders = mapOf("com.example.nativeplayer" to "com.example.nativeplayer"),
            remoteCatalog = remoteCatalog(
                "apple-music" to "1.0.31",
                "163-music" to "1.20",
                "kuwo" to "1.0.0",
                "cloud-provider" to "1.0.1",
                "car-provider" to "1.0.1",
                "meizu-provider" to "1.0.1",
                "spotify" to "1.0.1",
                "future-app" to "1.1.0",
            ),
        )

        val ui = ProviderCatalogAssembler.assemble(input) { resId ->
            when (resId) {
                com.naivety.zhicolor.R.string.plg_name_cloud_provider -> "云歌词"
                else -> "Spec($resId)"
            }
        }

        // Sorted alphabetically by title: "Apple Music" < "Spec(...)" / "云歌词" (\u4E91) < "网易云音乐" (\u7F51).
        assertEquals(listOf("apple-music", "cloud-provider", "163-music"), ui.updatablePlugins.map { it.pluginKey })
        assertTrue(ui.updatablePlugins.first { it.pluginKey == "163-music" }.activeProviderPackage == "io.github.proify.lyricon.cmprovider")

        assertEquals(
            listOf("com.apple.android.music", "com.netease.cloudmusic", "com.example.nativeplayer", "cn.kuwo.player", "com.example.plainplayer"),
            ui.deviceApps.map { it.playerPackage },
        )
        val kuwoRow = ui.deviceApps.first { it.playerPackage == "cn.kuwo.player" }
        assertFalse(kuwoRow.providerInstalled)
        assertEquals("kuwo", kuwoRow.plugin?.moduleId)
        assertNotNull(kuwoRow.plugin?.remoteAsset)
        assertNotNull(kuwoRow.plugin?.fallbackIconRes)
        assertTrue(kuwoRow.plugin!!.fallbackIconRes!! != 0)

        val nativeRow = ui.deviceApps.first { it.playerPackage == "com.example.nativeplayer" }
        assertTrue(nativeRow.nativeReady)
        assertNull(nativeRow.plugin)

        val plainRow = ui.deviceApps.first { it.playerPackage == "com.example.plainplayer" }
        assertFalse(plainRow.providerInstalled)
        assertFalse(plainRow.nativeReady)
        assertNull(plainRow.plugin)

        assertEquals(listOf("cloud-provider"), ui.universalPlugins.map { it.pluginKey })
        assertTrue(ui.universalPlugins.single().hasUpdate)
        assertNotNull(ui.universalPlugins.single().fallbackIconRes)
        assertTrue(ui.universalPlugins.single().fallbackIconRes!! != 0)

        val excludedIds = setOf(
            "car-provider",
            "meizu-provider",
            "remote:car-provider",
            "remote:meizu-provider",
            "local:com.naivety.lyricon.carprovider",
            "local:io.github.proify.lyricon.meizuprovider",
        )
        val allVisibleKeys = (ui.updatablePlugins + ui.universalPlugins + ui.morePlugins).map { it.pluginKey }.toSet()
        assertTrue(allVisibleKeys.intersect(excludedIds).isEmpty())

        assertFalse(ui.morePlugins.any { it.pluginKey in setOf("apple-music", "163-music", "kuwo") })
        val orphanRow = ui.morePlugins.first()
        assertEquals("local:com.example.orphan", orphanRow.pluginKey)
        assertNull(orphanRow.fallbackIconRes)
        val spotifyRow = ui.morePlugins.first { it.pluginKey == "spotify" }
        assertNotNull(spotifyRow.fallbackIconRes)
        assertTrue(spotifyRow.fallbackIconRes!! != 0)
        val futureRow = ui.morePlugins.first { it.pluginKey == "remote:future-app" }
        assertNull(futureRow.fallbackIconRes)
    }

    @Test fun flagsLegacyDuplicateWhenBothPackagesExist() {
        val installed = linkedMapOf(
            "com.netease.cloudmusic" to InstalledPackageRecord("com.netease.cloudmusic", "网易云", "9.1", 910, false, emptyList()),
            "com.naivety.lyricon.cmprovider" to InstalledPackageRecord("com.naivety.lyricon.cmprovider", "网易云歌词支持", "1.20", 10, true, emptyList()),
            "io.github.proify.lyricon.cmprovider" to InstalledPackageRecord("io.github.proify.lyricon.cmprovider", "网易云歌词支持(旧)", "1.19", 9, true, emptyList()),
        )
        val input = ProviderCatalogInput(
            musicEntries = listOf(MusicAppCatalog.Entry("com.netease.cloudmusic", "网易云", true)),
            installedPackages = installed,
            playerEnabled = mapOf("com.netease.cloudmusic" to true),
            boundProviders = emptyMap(),
            remoteCatalog = remoteCatalog("163-music" to "1.20"),
        )
        val ui = ProviderCatalogAssembler.assemble(input) { "Spec" }
        val plugin = ui.deviceApps.single().plugin!!
        assertTrue(plugin.hasLegacyDuplicate)
        assertFalse(plugin.hasUpdate)
        assertEquals("com.naivety.lyricon.cmprovider", plugin.activeProviderPackage)
        assertEquals("io.github.proify.lyricon.cmprovider", plugin.installedLegacy?.packageName)
    }
}
