package com.naivety.zhicolor.provider

import com.naivety.zhicolor.core.CommandResult
import com.naivety.zhicolor.update.UpdateDownloadProtocol
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class RootProviderProtocolTest {
    @get:Rule val folder = TemporaryFolder()

    private class FakeApiConnection(
        url: URL,
        private val status: Int,
        private val body: String = "",
        private val headers: Map<String, String> = emptyMap(),
        private val onConnectRequestHeaders: ((Map<String, String>) -> Unit)? = null,
    ) : HttpURLConnection(url) {
        private val requestHeaders = linkedMapOf<String, String>()
        override fun setRequestProperty(key: String, value: String) {
            requestHeaders[key] = value
        }
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int {
            onConnectRequestHeaders?.invoke(requestHeaders)
            return status
        }
        override fun getHeaderField(name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, true) }?.value
        override fun getContentLengthLong(): Long = body.toByteArray().size.toLong()
        override fun getInputStream() = ByteArrayInputStream(body.toByteArray())
    }

    @Test fun protocolValidatesPackagesAndBuildsQuotedAtomicShellCommands() {
        assertTrue(RootProviderProtocol.validPackageName("com.naivety.lyricon.amprovider", "com.naivety.zhicolor"))
        assertFalse(RootProviderProtocol.validPackageName("com.naivety.zhicolor", "com.naivety.zhicolor"))
        assertFalse(RootProviderProtocol.validPackageName("com.android.systemui", "com.naivety.zhicolor"))
        assertFalse(RootProviderProtocol.validPackageName("android", "com.naivety.zhicolor"))
        assertFalse(RootProviderProtocol.validPackageName("com.foo;reboot", "com.naivety.zhicolor"))

        val stagingId = "0123456789abcdef0123456789abcdef"
        val sha = "cd".repeat(32)
        val cmd = RootProviderProtocol.installCommand(stagingId, "/data/cache/a'b.apk", sha)
        assertTrue(cmd.contains("DIR='/data/local/tmp/zhicolor-provider-$stagingId'"))
        assertTrue(cmd.contains("trap 'rm -rf \"\${DIR}\"' EXIT HUP INT TERM"))
        assertTrue(cmd.contains("cp '/data/cache/a'\\''b.apk'"))
        assertTrue(cmd.contains("sha256sum"))
        assertTrue(cmd.contains(sha))
        assertTrue(cmd.contains("pm install -r \"\${APK}\""))

        val uninstall = RootProviderProtocol.uninstallCommand("com.naivety.lyricon.amprovider", "com.naivety.zhicolor")
        assertEquals("(pm uninstall --user current 'com.naivety.lyricon.amprovider' || pm uninstall 'com.naivety.lyricon.amprovider')", uninstall)

        assertTrue(RootProviderProtocol.rootAuthorized(CommandResult(0, "0")))
        assertFalse(RootProviderProtocol.rootAuthorized(CommandResult(0, "2000")))
        assertFalse(RootProviderProtocol.rootAuthorized(CommandResult(1, "denied")))
    }

    @Test fun repositoryCachesEtagRevalidatesWith304AndRespectsTtl() = runBlocking {
        val cache = File(folder.root, "provider-cache.json")
        var now = 1_000_000L
        var calls = 0
        var lastIfNoneMatch: String? = null
        val sha = "ef".repeat(32)
        val releasePayload = JSONObject()
            .put("tag_name", "zhi-20261123")
            .put("draft", false)
            .put("assets", JSONArray().put(
                JSONObject()
                    .put("name", "apple-music-1.0.31-release.apk")
                    .put("browser_download_url", "https://github.com/XZOWO/LyricProvider/releases/download/zhi-20261123/apple-music-1.0.31-release.apk")
                    .put("size", 668_667L)
                    .put("digest", "sha256:$sha"),
            ))
            .toString()

        val repo = ProviderReleaseRepository(
            cacheFile = cache,
            supportedAbis = listOf("arm64-v8a"),
            clockMillis = { now },
            openConnection = { url ->
                calls++
                if (calls == 1) {
                    FakeApiConnection(URL(url), 200, releasePayload, mapOf("ETag" to "\"tag-1\""))
                } else {
                    FakeApiConnection(URL(url), 304, headers = mapOf("ETag" to "\"tag-2\"")) { req ->
                        lastIfNoneMatch = req["If-None-Match"]
                    }
                }
            },
        )

        val first = repo.fetchLatest(force = false)
        assertEquals(1, calls)
        assertEquals("1.0.31", first.assetsByModule["apple-music"]?.versionName)

        // Within 5-minute TTL: cache hit, zero network calls.
        now += 60_000L
        val cachedHit = repo.fetchLatest(force = false)
        assertEquals(1, calls)
        assertEquals("1.0.31", cachedHit.assetsByModule["apple-music"]?.versionName)

        // Force or after TTL: sends If-None-Match and refreshes fetchedAtMillis on 304.
        now += 400_000L
        val revalidated = repo.fetchLatest(force = false)
        assertEquals(2, calls)
        assertEquals("\"tag-1\"", lastIfNoneMatch)
        assertEquals(now, revalidated.fetchedAtMillis)
        assertEquals("1.0.31", repo.loadCached()?.assetsByModule["apple-music"]?.versionName)
    }

    @Test fun repositoryRecoversFromCorruptCacheAndRejectsInvalidRedirects() = runBlocking {
        val cache = File(folder.root, "corrupt-cache.json").apply { writeText("{bad json") }
        val repo = ProviderReleaseRepository(
            cacheFile = cache,
            supportedAbis = listOf("arm64-v8a"),
            openConnection = { url ->
                FakeApiConnection(URL(url), 302, headers = mapOf("Location" to "https://evil.example/latest"))
            },
        )
        assertNull(repo.loadCached())
        val failure = runCatching { repo.fetchLatest(force = true) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException || failure is IOException)
    }

    @Test fun liveLyricProviderReleaseParsesAndDownloadsWithSha256Verification() = runBlocking {
        assumeTrue(System.getenv("ZHICOLOR_LIVE_PROVIDER_TEST") == "1")
        val cache = File(folder.root, "live-provider-cache.json")
        val repo = ProviderReleaseRepository(cacheFile = cache, supportedAbis = listOf("arm64-v8a", "armeabi-v7a"))
        val catalog = repo.fetchLatest(force = true)
        assertTrue(catalog.assetsByModule.size >= 20)
        val asset = catalog.assetsByModule["car-provider"] ?: catalog.assetsByModule.values.first()
        val apk = File(folder.root, asset.fileName)
        val dl = UpdateDownloadProtocol.download(
            startUrl = asset.downloadUrl,
            output = apk,
            expectedSha256 = asset.sha256,
            maxBytes = ProviderUrlPolicy.MAX_PROVIDER_APK_BYTES,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 20_000,
            openConnection = { URL(it).openConnection() as HttpURLConnection },
            onProgress = {},
            allowStartUrl = ProviderUrlPolicy::githubAssetDownload,
            allowRedirectUrl = ProviderUrlPolicy::githubAssetRedirect,
        )
        val digest = MessageDigest.getInstance("SHA-256").digest(apk.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals(asset.sha256, digest)
        assertEquals(asset.sizeBytes, dl.size)
        println("LIVE_PROVIDER_PASS tag=${catalog.releaseTag} modules=${catalog.assetsByModule.size} sample=${asset.fileName} bytes=${dl.size}")
    }
}
