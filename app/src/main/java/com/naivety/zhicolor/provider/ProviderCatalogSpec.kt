package com.naivety.zhicolor.provider

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.naivety.zhicolor.R
import com.naivety.zhicolor.update.UpdateUrlPolicy
import org.json.JSONObject
import java.math.BigInteger
import java.net.URI
import java.util.Locale

internal data class ProviderSpec(
    val moduleId: String,
    val primaryPackage: String,
    val legacyPackage: String?,
    val targetPlayers: List<String>,
    val universal: Boolean,
    @param:StringRes val fallbackNameRes: Int,
    @param:DrawableRes val fallbackIconRes: Int,
) {
    val allPackages: List<String> = listOfNotNull(primaryPackage, legacyPackage)
}

internal data class RemoteProviderAsset(
    val moduleId: String,
    val versionName: String,
    val abi: String?,
    val fileName: String,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
)

internal data class ProviderReleaseCatalog(
    val releaseTag: String,
    val publishedAt: String?,
    val assetsByModule: Map<String, RemoteProviderAsset>,
    val fetchedAtMillis: Long,
)

internal object ProviderCatalogSpec {
    private const val PRIMARY_PREFIX = "com.naivety.lyricon."
    private const val LEGACY_PREFIX = "io.github.proify.lyricon."

    private fun entry(
        moduleId: String,
        suffix: String,
        targetPlayers: List<String>,
        @StringRes fallbackNameRes: Int,
        @DrawableRes fallbackIconRes: Int,
        universal: Boolean = false,
    ): ProviderSpec = ProviderSpec(
        moduleId = moduleId,
        primaryPackage = PRIMARY_PREFIX + suffix,
        legacyPackage = LEGACY_PREFIX + suffix,
        targetPlayers = targetPlayers,
        universal = universal,
        fallbackNameRes = fallbackNameRes,
        fallbackIconRes = fallbackIconRes,
    )

    val EXCLUDED_REMOTE_MODULES: Set<String> = setOf("car-provider", "meizu-provider")
    val EXCLUDED_PROVIDER_PACKAGES: Set<String> = setOf(
        PRIMARY_PREFIX + "carprovider",
        LEGACY_PREFIX + "carprovider",
        PRIMARY_PREFIX + "meizuprovider",
        LEGACY_PREFIX + "meizuprovider",
    )

    val ALL: List<ProviderSpec> = listOf(
        entry(
            "apple-music",
            "amprovider",
            listOf("com.apple.android.music"),
            R.string.plg_name_apple_music,
            R.drawable.ic_plugin_apple_music,
        ),
        entry(
            "163-music",
            "cmprovider",
            listOf("com.netease.cloudmusic", "com.hihonor.cloudmusic"),
            R.string.plg_name_163_music,
            R.drawable.ic_plugin_163_music,
        ),
        entry(
            "qq-music",
            "qmprovider",
            listOf("com.tencent.qqmusic"),
            R.string.plg_name_qq_music,
            R.drawable.ic_plugin_qq_music,
        ),
        entry(
            "qq-music-hd",
            "qmhdprovider",
            listOf("com.tencent.qqmusicpad"),
            R.string.plg_name_qq_music_hd,
            R.drawable.ic_plugin_qq_music_hd,
        ),
        entry(
            "kugou",
            "kgprovider",
            listOf("com.kugou.android", "com.kugou.android.lite"),
            R.string.plg_name_kugou,
            R.drawable.ic_plugin_kugou,
        ),
        entry(
            "kuwo",
            "kwprovider",
            listOf("cn.kuwo.player"),
            R.string.plg_name_kuwo,
            R.drawable.ic_plugin_kuwo,
        ),
        entry(
            "qishui",
            "qishuiprovider",
            listOf("com.luna.music"),
            R.string.plg_name_qishui,
            R.drawable.ic_plugin_qishui,
        ),
        entry(
            "bodian",
            "bodianprovider",
            listOf("cn.wenyu.bodian"),
            R.string.plg_name_bodian,
            R.drawable.ic_plugin_bodian,
        ),
        entry(
            "spotify",
            "spotifyprovider",
            listOf("com.spotify.music"),
            R.string.plg_name_spotify,
            R.drawable.ic_plugin_spotify,
        ),
        entry(
            "lx",
            "lxprovider",
            listOf("cn.toside.music.mobile", "com.ikunshare.music.mobile", "com.lxnetease.music.mobile"),
            R.string.plg_name_lx,
            R.drawable.ic_plugin_lx,
        ),
        entry(
            "poweramp",
            "paprovider",
            listOf("com.maxmpz.audioplayer", "com.maxmpz.audioplayer.unlock"),
            R.string.plg_name_poweramp,
            R.drawable.ic_plugin_poweramp,
        ),
        entry(
            "music-free",
            "musicfreeprovider",
            listOf("fun.upup.musicfree"),
            R.string.plg_name_music_free,
            R.drawable.ic_plugin_music_free,
        ),
        entry(
            "splayer",
            "splayerprovider",
            listOf("top.imsyy.splayer.android"),
            R.string.plg_name_splayer,
            R.drawable.ic_plugin_splayer,
        ),
        entry(
            "gramophone",
            "gramophoneprovider",
            listOf("org.akanework.gramophone"),
            R.string.plg_name_gramophone,
            R.drawable.ic_plugin_gramophone,
        ),
        entry(
            "retro",
            "retromusicprovider",
            listOf("code.name.monkey.retromusic"),
            R.string.plg_name_retro,
            R.drawable.ic_plugin_retro,
        ),
        entry(
            "symfonium",
            "symfoniumprovider",
            listOf("app.symfonik.music.player"),
            R.string.plg_name_symfonium,
            R.drawable.ic_plugin_symfonium,
        ),
        entry(
            "feiniu",
            "feiniuprovider",
            listOf("com.trim.music"),
            R.string.plg_name_feiniu,
            R.drawable.ic_plugin_feiniu,
        ),
        entry(
            "cloud-provider",
            "cloudprovider",
            emptyList(),
            R.string.plg_name_cloud_provider,
            R.drawable.ic_plugin_cloud_provider,
            universal = true,
        ),
    )

    private val byModule: Map<String, ProviderSpec> = ALL.associateBy { it.moduleId }
    private val byPackage: Map<String, ProviderSpec> = buildMap {
        for (spec in ALL) {
            for (pkg in spec.allPackages) put(pkg, spec)
        }
    }
    private val byPlayer: Map<String, ProviderSpec> = buildMap {
        for (spec in ALL) {
            for (player in spec.targetPlayers) put(player, spec)
        }
    }

    fun byModuleId(moduleId: String): ProviderSpec? = byModule[moduleId]
    fun byProviderPackage(pkg: String): ProviderSpec? = byPackage[pkg]
    fun byPlayerPackage(playerPkg: String): ProviderSpec? = byPlayer[playerPkg]
}

internal object ProviderUrlPolicy {
    const val API_LATEST_URL = "https://api.github.com/repos/XZOWO/LyricProvider/releases/latest"
    const val RELEASES_WEB_URL = "https://github.com/XZOWO/LyricProvider/releases/latest"
    const val MAX_PROVIDER_APK_BYTES = 80L * 1024L * 1024L

    private val tagPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")
    private val assetFilePattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\.apk")
    private val objectsCdnPathPattern =
        Regex("/github-production-release-asset-[0-9a-fA-F]+/[0-9]+/[0-9a-fA-F-]+")

    fun validTag(value: String): Boolean = tagPattern.matches(value) && !value.contains("..")

    fun githubApiLatest(value: String): Boolean = UpdateUrlPolicy.https(value) && runCatching {
        val uri = URI(value)
        uri.host.equals("api.github.com", ignoreCase = true) &&
            uri.rawQuery == null &&
            uri.rawPath == "/repos/XZOWO/LyricProvider/releases/latest"
    }.getOrDefault(false)

    fun githubAssetDownload(value: String): Boolean = UpdateUrlPolicy.https(value) && runCatching {
        val uri = URI(value)
        if (!uri.host.equals("github.com", ignoreCase = true) || uri.rawQuery != null) return@runCatching false
        val path = uri.rawPath.orEmpty()
        val prefix = "/XZOWO/LyricProvider/releases/download/"
        if (!path.startsWith(prefix)) return@runCatching false
        val remainder = path.removePrefix(prefix)
        val slash = remainder.indexOf('/')
        if (slash <= 0 || slash == remainder.lastIndex || remainder.indexOf('/', slash + 1) >= 0) {
            return@runCatching false
        }
        val tag = remainder.substring(0, slash)
        val fileName = remainder.substring(slash + 1)
        validTag(tag) && assetFilePattern.matches(fileName) && !fileName.contains("..")
    }.getOrDefault(false)

    fun githubAssetRedirect(value: String, startUrl: String): Boolean =
        UpdateUrlPolicy.githubAssetRedirect(value) ||
            objectsAssetRedirect(value) ||
            (githubAssetDownload(value) && runCatching {
                URI(value).rawPath == URI(startUrl).rawPath
            }.getOrDefault(false))

    private fun objectsAssetRedirect(value: String): Boolean = UpdateUrlPolicy.https(value) && runCatching {
        val uri = URI(value)
        uri.host.equals("objects.githubusercontent.com", ignoreCase = true) &&
            objectsCdnPathPattern.matches(uri.rawPath.orEmpty())
    }.getOrDefault(false)
}

internal object ProviderVersionPolicy {
    private sealed interface Token {
        data class Num(val value: BigInteger) : Token
        data class Text(val value: String) : Token
    }

    private data class ParsedVersion(val core: List<Token>, val pre: List<Token>)

    fun normalizeVersionName(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.length > 1 && (trimmed[0] == 'v' || trimmed[0] == 'V') && trimmed[1].isDigit()) {
            trimmed.substring(1)
        } else {
            trimmed
        }
    }

    fun compareVersionNames(left: String, right: String): Int {
        val a = parseVersion(left)
        val b = parseVersion(right)
        val coreCmp = compareCore(a.core, b.core)
        if (coreCmp != 0) return coreCmp
        if (a.pre.isEmpty() && b.pre.isEmpty()) return 0
        if (a.pre.isEmpty()) return 1
        if (b.pre.isEmpty()) return -1
        return compareTokens(a.pre, b.pre)
    }

    fun hasUpdate(installedVersionName: String?, remoteVersionName: String?): Boolean {
        val installed = installedVersionName?.let(::normalizeVersionName)?.takeIf(String::isNotBlank) ?: return false
        val remote = remoteVersionName?.let(::normalizeVersionName)?.takeIf(String::isNotBlank) ?: return false
        return compareVersionNames(remote, installed) > 0
    }

    private fun parseVersion(raw: String): ParsedVersion {
        val normalized = normalizeVersionName(raw)
        val dash = normalized.indexOf('-')
        val coreStr = (if (dash >= 0) normalized.substring(0, dash) else normalized).substringBefore('+')
        val preStr = if (dash >= 0) normalized.substring(dash + 1).substringBefore('+') else ""
        val coreTokens = coreStr.split('.').filter { it.isNotEmpty() }.map(::toToken)
        val preTokens = preStr.split('.', '-').filter { it.isNotEmpty() }.map(::toToken)
        return ParsedVersion(trimTrailingZeros(coreTokens), preTokens)
    }

    private fun trimTrailingZeros(tokens: List<Token>): List<Token> {
        var end = tokens.size
        while (end > 1) {
            val last = tokens[end - 1]
            if (last is Token.Num && last.value == BigInteger.ZERO) end-- else break
        }
        return tokens.subList(0, end)
    }

    private fun toToken(part: String): Token =
        part.toBigIntegerOrNull()?.let { Token.Num(it) } ?: Token.Text(part.lowercase(Locale.ROOT))

    private fun compareCore(left: List<Token>, right: List<Token>): Int {
        val count = maxOf(left.size, right.size)
        for (i in 0 until count) {
            val a = left.getOrNull(i) ?: Token.Num(BigInteger.ZERO)
            val b = right.getOrNull(i) ?: Token.Num(BigInteger.ZERO)
            val cmp = compareToken(a, b)
            if (cmp != 0) return cmp
        }
        return 0
    }

    private fun compareTokens(left: List<Token>, right: List<Token>): Int {
        val count = minOf(left.size, right.size)
        for (i in 0 until count) {
            val cmp = compareToken(left[i], right[i])
            if (cmp != 0) return cmp
        }
        return left.size.compareTo(right.size)
    }

    private fun compareToken(a: Token, b: Token): Int = when {
        a is Token.Num && b is Token.Num -> a.value.compareTo(b.value)
        a is Token.Num && b is Token.Text -> -1
        a is Token.Text && b is Token.Num -> 1
        a is Token.Text && b is Token.Text -> a.value.compareTo(b.value)
        else -> 0
    }
}

internal object ProviderReleaseParser {
    private val apkAssetPattern =
        Regex("^([a-z0-9][a-z0-9-]*?)-([0-9]+(?:\\.[0-9A-Za-z]+)+(?:-[0-9A-Za-z.]+)?)-release(?:-(arm64-v8a|armeabi-v7a|x86_64))?\\.apk$")
    private val sha256DigestPattern = Regex("sha256:([a-fA-F0-9]{64})")

    fun parse(
        releaseJson: String,
        supportedAbis: List<String>,
        fetchedAtMillis: Long,
    ): ProviderReleaseCatalog {
        val root = JSONObject(releaseJson)
        require(!root.optBoolean("draft", false)) { "Draft release is not eligible" }
        val tagName = root.optString("tag_name", "").trim()
        require(ProviderUrlPolicy.validTag(tagName)) { "Invalid release tag_name" }
        val publishedAt = root.optString("published_at", "").trim().ifEmpty { null }
        val assetsArray = root.optJSONArray("assets") ?: throw IllegalArgumentException("Missing assets")

        val grouped = LinkedHashMap<String, MutableList<RemoteProviderAsset>>()
        for (i in 0 until assetsArray.length()) {
            val obj = assetsArray.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim()
            val match = apkAssetPattern.matchEntire(name) ?: continue
            val moduleId = match.groupValues[1]
            val versionName = match.groupValues[2]
            val abi = match.groupValues[3].ifEmpty { null }
            val downloadUrl = obj.optString("browser_download_url", "").trim()
            if (!ProviderUrlPolicy.githubAssetDownload(downloadUrl)) continue
            val size = obj.optLong("size", -1L)
            if (size !in 1..ProviderUrlPolicy.MAX_PROVIDER_APK_BYTES) continue
            val rawDigest = obj.optString("digest", "").trim()
            val digestMatch = sha256DigestPattern.matchEntire(rawDigest) ?: continue
            val sha256 = digestMatch.groupValues[1].lowercase(Locale.ROOT)
            grouped.getOrPut(moduleId) { ArrayList(2) } += RemoteProviderAsset(
                moduleId = moduleId,
                versionName = versionName,
                abi = abi,
                fileName = name,
                downloadUrl = downloadUrl,
                sha256 = sha256,
                sizeBytes = size,
            )
        }

        val selected = LinkedHashMap<String, RemoteProviderAsset>()
        for ((moduleId, candidates) in grouped) {
            pickAssetForAbi(candidates, supportedAbis)?.let { selected[moduleId] = it }
        }
        return ProviderReleaseCatalog(
            releaseTag = tagName,
            publishedAt = publishedAt,
            assetsByModule = selected,
            fetchedAtMillis = fetchedAtMillis,
        )
    }

    private fun pickAssetForAbi(
        candidates: List<RemoteProviderAsset>,
        supportedAbis: List<String>,
    ): RemoteProviderAsset? {
        for (abi in supportedAbis) {
            val matching = candidates.filter { it.abi == abi }
            if (matching.isNotEmpty()) {
                return matching.maxWithOrNull { a, b ->
                    ProviderVersionPolicy.compareVersionNames(a.versionName, b.versionName)
                }
            }
        }
        val universal = candidates.filter { it.abi == null }
        if (universal.isEmpty()) return null
        return universal.maxWithOrNull { a, b ->
            ProviderVersionPolicy.compareVersionNames(a.versionName, b.versionName)
        }
    }
}
