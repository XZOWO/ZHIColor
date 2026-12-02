package com.naivety.zhicolor.provider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProviderCatalogAndVersionTest {
    private val digest = "ab".repeat(32)

    @Test fun versionComparisonsHandleMultiDigitAndPrereleaseCorrectly() {
        assertTrue(ProviderVersionPolicy.compareVersionNames("1.20", "1.19") > 0)
        assertTrue(ProviderVersionPolicy.compareVersionNames("1.20", "1.9") > 0)
        assertTrue(ProviderVersionPolicy.compareVersionNames("1.0.31", "1.0.30") > 0)
        assertEquals(0, ProviderVersionPolicy.compareVersionNames("1.0", "1.0.0"))
        assertEquals(0, ProviderVersionPolicy.compareVersionNames("v1.0.31", "1.0.31"))
        assertTrue(ProviderVersionPolicy.compareVersionNames("1.0.0", "1.0.0-beta.1") > 0)
        assertTrue(ProviderVersionPolicy.compareVersionNames("1.0.0-beta.2", "1.0.0-beta.1") > 0)
    }

    @Test fun hasUpdateRequiresStrictlyHigherRemoteVersion() {
        assertTrue(ProviderVersionPolicy.hasUpdate("1.0.30", "1.0.31"))
        assertTrue(ProviderVersionPolicy.hasUpdate("1.9", "1.20"))
        assertFalse(ProviderVersionPolicy.hasUpdate("1.0.31", "1.0.31"))
        assertFalse(ProviderVersionPolicy.hasUpdate("1.0.32", "1.0.31"))
        assertFalse(ProviderVersionPolicy.hasUpdate("1.0", "1.0.0"))
        assertFalse(ProviderVersionPolicy.hasUpdate(null, "1.0.31"))
        assertFalse(ProviderVersionPolicy.hasUpdate("1.0.31", null))
    }

    @Test fun urlPolicyRestrictsEndpointsToOfficialLyricProviderRepo() {
        assertTrue(ProviderUrlPolicy.githubApiLatest("https://api.github.com/repos/XZOWO/LyricProvider/releases/latest"))
        assertFalse(ProviderUrlPolicy.githubApiLatest("http://api.github.com/repos/XZOWO/LyricProvider/releases/latest"))
        assertFalse(ProviderUrlPolicy.githubApiLatest("https://api.github.com/repos/tomakino/LyricProvider/releases/latest"))
        assertFalse(ProviderUrlPolicy.githubApiLatest("https://api.github.com/repos/XZOWO/LyricProvider/releases/latest?per_page=1"))

        val validApk = "https://github.com/XZOWO/LyricProvider/releases/download/zhi-20261123/apple-music-1.0.31-release.apk"
        assertTrue(ProviderUrlPolicy.githubAssetDownload(validApk))
        assertFalse(ProviderUrlPolicy.githubAssetDownload(validApk.replace(".apk", ".zip")))
        assertFalse(ProviderUrlPolicy.githubAssetDownload(validApk.replace("XZOWO", "other")))
        assertFalse(ProviderUrlPolicy.githubAssetDownload("$validApk?token=1"))
        assertFalse(ProviderUrlPolicy.githubAssetDownload("https://github.com/XZOWO/LyricProvider/releases/download/../x/a.apk"))

        val cdn1 = "https://release-assets.githubusercontent.com/github-production-release-asset/1390272869/9bc9983d-f1cc-43da-b0a7-0181df595cd9?sp=r"
        val cdn2 = "https://objects.githubusercontent.com/github-production-release-asset-2e65be/1390272869/9bc9983d-f1cc-43da-b0a7-0181df595cd9"
        assertTrue(ProviderUrlPolicy.githubAssetRedirect(cdn1, validApk))
        assertTrue(ProviderUrlPolicy.githubAssetRedirect(cdn2, validApk))
        assertFalse(ProviderUrlPolicy.githubAssetRedirect("https://evil.example/app.apk", validApk))
        assertFalse(ProviderUrlPolicy.githubAssetRedirect(validApk.replace("1.0.31", "1.0.30"), validApk))
    }

    @Test fun specsCoverAllEighteenSupportedModulesWithoutCollisions() {
        assertEquals(18, ProviderCatalogSpec.ALL.size)
        assertEquals(18, ProviderCatalogSpec.ALL.map { it.moduleId }.toSet().size)
        assertEquals(18, ProviderCatalogSpec.ALL.map { it.primaryPackage }.toSet().size)
        assertTrue(ProviderCatalogSpec.ALL.all { it.fallbackIconRes != 0 })
        assertEquals(listOf("cloud-provider"), ProviderCatalogSpec.ALL.filter { it.universal }.map { it.moduleId })
        assertNull(ProviderCatalogSpec.byModuleId("car-provider"))
        assertNull(ProviderCatalogSpec.byModuleId("meizu-provider"))
        assertTrue(ProviderCatalogSpec.EXCLUDED_REMOTE_MODULES.containsAll(listOf("car-provider", "meizu-provider")))
        assertTrue(
            ProviderCatalogSpec.EXCLUDED_PROVIDER_PACKAGES.containsAll(
                listOf(
                    "com.naivety.lyricon.carprovider",
                    "io.github.proify.lyricon.carprovider",
                    "com.naivety.lyricon.meizuprovider",
                    "io.github.proify.lyricon.meizuprovider",
                ),
            ),
        )
        assertNotNull(ProviderCatalogSpec.byPlayerPackage("com.apple.android.music"))
        assertNotNull(ProviderCatalogSpec.byPlayerPackage("com.hihonor.cloudmusic"))
        assertNotNull(ProviderCatalogSpec.byPlayerPackage("com.trim.music"))
        assertEquals("163-music", ProviderCatalogSpec.byProviderPackage("io.github.proify.lyricon.cmprovider")?.moduleId)
        assertEquals("163-music", ProviderCatalogSpec.byProviderPackage("com.naivety.lyricon.cmprovider")?.moduleId)
    }

    @Test fun releaseParserSelectsAbisIgnoresZipAndPreservesUnknownModules() {
        val base = "https://github.com/XZOWO/LyricProvider/releases/download/zhi-20261123"
        val assets = JSONArray()
            .put(assetJson("apple-music-1.0.31-release.apk", "$base/apple-music-1.0.31-release.apk", digest.uppercase(), 668_667L))
            .put(assetJson("163-music-1.20-release.apk", "$base/163-music-1.20-release.apk", digest, 2_682_248L))
            .put(assetJson("163-music-1.20-release-arm64-v8a.apk", "$base/163-music-1.20-release-arm64-v8a.apk", digest, 1_500_000L))
            .put(assetJson("LyricProvider-all-release.zip", "$base/LyricProvider-all-release.zip", digest, 15_450_004L))
            .put(assetJson("missing-digest-1.0.0-release.apk", "$base/missing-digest-1.0.0-release.apk", null, 500_000L))
            .put(assetJson("future-app-1.2.3-release.apk", "$base/future-app-1.2.3-release.apk", digest, 900_000L))

        val payload = JSONObject()
            .put("tag_name", "zhi-20261123")
            .put("draft", false)
            .put("published_at", "2026-11-23T10:21:16Z")
            .put("assets", assets)
            .toString()

        val parsed = ProviderReleaseParser.parse(payload, listOf("arm64-v8a", "armeabi-v7a"), 123_456L)
        assertEquals("zhi-20261123", parsed.releaseTag)
        assertEquals(123_456L, parsed.fetchedAtMillis)
        assertEquals(3, parsed.assetsByModule.size)
        assertEquals("1.0.31", parsed.assetsByModule["apple-music"]?.versionName)
        assertEquals(digest, parsed.assetsByModule["apple-music"]?.sha256)
        assertEquals("arm64-v8a", parsed.assetsByModule["163-music"]?.abi)
        assertEquals("1.2.3", parsed.assetsByModule["future-app"]?.versionName)
        assertNull(parsed.assetsByModule["missing-digest"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun draftReleaseIsRejected() {
        val payload = JSONObject()
            .put("tag_name", "zhi-20261123")
            .put("draft", true)
            .put("assets", JSONArray())
            .toString()
        ProviderReleaseParser.parse(payload, listOf("arm64-v8a"), 1L)
    }

    private fun assetJson(name: String, url: String, sha256: String?, size: Long): JSONObject =
        JSONObject()
            .put("name", name)
            .put("browser_download_url", url)
            .put("size", size)
            .apply {
                if (sha256 != null) put("digest", "sha256:$sha256")
            }
}
