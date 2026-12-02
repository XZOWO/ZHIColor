package com.naivety.zhicolor.provider

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

internal class ProviderReleaseRepository(
    private val cacheFile: File,
    private val endpoint: String = ProviderUrlPolicy.API_LATEST_URL,
    private val supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList(),
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val openConnection: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
) {
    constructor(context: Context) : this(
        cacheFile = File(context.filesDir, CACHE_FILE_NAME),
    )

    private data class CacheEntry(
        val etag: String?,
        val fetchedAtMillis: Long,
        val rawJson: String,
    )

    private val lock = Any()

    fun loadCached(): ProviderReleaseCatalog? {
        val entry = synchronized(lock) { readCacheEntryLocked() } ?: return null
        return runCatching {
            ProviderReleaseParser.parse(entry.rawJson, supportedAbis, entry.fetchedAtMillis)
        }.getOrNull()
    }

    suspend fun fetchLatest(force: Boolean): ProviderReleaseCatalog = withTimeout(REQUEST_TIMEOUT_MS) {
        require(ProviderUrlPolicy.githubApiLatest(endpoint)) { "Invalid provider API endpoint" }
        val cachedEntry = synchronized(lock) { readCacheEntryLocked() }
        val cachedCatalog = cachedEntry?.let { entry ->
            runCatching {
                ProviderReleaseParser.parse(entry.rawJson, supportedAbis, entry.fetchedAtMillis)
            }.getOrNull()
        }
        val now = clockMillis()
        if (!force && cachedEntry != null && cachedCatalog != null) {
            val age = now - cachedEntry.fetchedAtMillis
            if (age in 0L until CACHE_TTL_MS) {
                return@withTimeout cachedCatalog
            }
        }

        runInterruptible(Dispatchers.IO) {
            fetchFromNetwork(
                etag = if (cachedCatalog != null) cachedEntry.etag else null,
                cachedEntry = cachedEntry,
                cachedCatalog = cachedCatalog,
            )
        }
    }

    private fun fetchFromNetwork(
        etag: String?,
        cachedEntry: CacheEntry?,
        cachedCatalog: ProviderReleaseCatalog?,
    ): ProviderReleaseCatalog {
        var currentUrl = endpoint
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            require(validApiRedirect(currentUrl)) { "Invalid provider API redirect" }
            val connection = openConnection(currentUrl)
            try {
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                connection.setRequestProperty("User-Agent", "ZHIColor-Provider-Updater")
                if (!etag.isNullOrBlank()) {
                    connection.setRequestProperty("If-None-Match", etag)
                }

                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    if (redirectCount >= MAX_REDIRECTS) throw IOException("Too many redirects")
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("Missing redirect location")
                    currentUrl = URI(currentUrl).resolve(location).toString()
                    return@repeat
                }

                if (status == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    if (cachedEntry == null || cachedCatalog == null) {
                        throw IOException("HTTP 304 without local cache")
                    }
                    val refreshedAt = clockMillis()
                    val responseEtag = connection.getHeaderField("ETag")?.trim()?.ifEmpty { null } ?: cachedEntry.etag
                    synchronized(lock) {
                        writeCacheEntryLocked(CacheEntry(responseEtag, refreshedAt, cachedEntry.rawJson))
                    }
                    return cachedCatalog.copy(fetchedAtMillis = refreshedAt)
                }

                if (status != HttpURLConnection.HTTP_OK) {
                    throw IOException("GitHub API HTTP $status")
                }

                val contentLength = connection.contentLengthLong
                if (contentLength > MAX_RESPONSE_BYTES) {
                    throw IOException("Provider release payload too large")
                }

                val body = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8_192)
                    while (true) {
                        if (Thread.interrupted()) throw InterruptedException("Interrupted reading provider release")
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > MAX_RESPONSE_BYTES) {
                            throw IOException("Provider release payload exceeded limit")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.toString(Charsets.UTF_8.name())
                }

                val fetchedAt = clockMillis()
                val parsed = ProviderReleaseParser.parse(body, supportedAbis, fetchedAt)
                val responseEtag = connection.getHeaderField("ETag")?.trim()?.ifEmpty { null }
                synchronized(lock) {
                    writeCacheEntryLocked(CacheEntry(responseEtag, fetchedAt, body))
                }
                return parsed
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun validApiRedirect(value: String): Boolean {
        if (ProviderUrlPolicy.githubApiLatest(value)) return true
        return runCatching {
            val uri = URI(value)
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals("api.github.com", ignoreCase = true) &&
                uri.rawUserInfo == null &&
                (uri.port == -1 || uri.port == 443) &&
                uri.rawFragment == null &&
                uri.rawQuery == null &&
                uri.rawPath.orEmpty().startsWith("/repos/XZOWO/LyricProvider/")
        }.getOrDefault(false)
    }

    private fun readCacheEntryLocked(): CacheEntry? {
        if (!cacheFile.isFile || cacheFile.length() !in 1L..MAX_CACHE_BYTES) return null
        return runCatching {
            val json = JSONObject(cacheFile.readText(Charsets.UTF_8))
            val fetchedAt = json.getLong("fetchedAtMillis")
            val rawJson = json.getString("rawJson")
            val etag = if (json.has("etag") && !json.isNull("etag")) {
                json.getString("etag").trim().ifEmpty { null }
            } else {
                null
            }
            CacheEntry(etag = etag, fetchedAtMillis = fetchedAt, rawJson = rawJson)
        }.getOrNull()
    }

    private fun writeCacheEntryLocked(entry: CacheEntry) {
        val parent = cacheFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val payload = JSONObject()
            .put("fetchedAtMillis", entry.fetchedAtMillis)
            .put("rawJson", entry.rawJson)
            .apply { if (entry.etag != null) put("etag", entry.etag) }
            .toString()
        val temp = File(cacheFile.path + ".tmp")
        runCatching {
            temp.writeText(payload, Charsets.UTF_8)
            if (cacheFile.exists() && !temp.renameTo(cacheFile)) {
                cacheFile.writeText(payload, Charsets.UTF_8)
                temp.delete()
            } else if (!cacheFile.exists()) {
                if (!temp.renameTo(cacheFile)) {
                    cacheFile.writeText(payload, Charsets.UTF_8)
                    temp.delete()
                }
            }
        }.onFailure { temp.delete() }
    }

    private companion object {
        const val CACHE_FILE_NAME = "provider-releases-cache.json"
        const val CACHE_TTL_MS = 5 * 60 * 1000L
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 12_000
        const val REQUEST_TIMEOUT_MS = 22_000L
        const val MAX_REDIRECTS = 2
        const val MAX_RESPONSE_BYTES = 512 * 1024
        const val MAX_CACHE_BYTES = 768L * 1024L
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
