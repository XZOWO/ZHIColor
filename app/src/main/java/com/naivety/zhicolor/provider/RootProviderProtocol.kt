package com.naivety.zhicolor.provider

import com.naivety.zhicolor.core.CommandResult
import java.util.Locale

internal object RootProviderProtocol {
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    private val stagingIdPattern = Regex("[a-f0-9]{32}")
    private val sha256Pattern = Regex("[a-fA-F0-9]{64}")
    private val protectedPackages = setOf("com.android.systemui", "android", "system", "system_server")

    fun validPackageName(packageName: String, ownPackage: String): Boolean =
        packageName != ownPackage &&
            packageName !in protectedPackages &&
            packagePattern.matches(packageName)

    fun validStagingId(id: String): Boolean = stagingIdPattern.matches(id)

    fun installCommand(id: String, sourceApkPath: String, expectedSha256: String): String {
        require(validStagingId(id)) { "Invalid staging id" }
        require(sha256Pattern.matches(expectedSha256)) { "Invalid sha256" }
        val directory = stagingDirectory(id)
        val lowerSha = expectedSha256.lowercase(Locale.ROOT)
        return buildString {
            append("(DIR=").append(shellQuote(directory))
            append("; APK=\"\${DIR}/provider.apk\"")
            append("; trap 'rm -rf \"\${DIR}\"' EXIT HUP INT TERM")
            append("; umask 077")
            append("; mkdir -m 755 \"\${DIR}\" || exit 41")
            append("; cp ").append(shellQuote(sourceApkPath)).append(" \"\${APK}\" || exit 42")
            append("; chmod 644 \"\${APK}\" || exit 43")
            append("; test \"\$(sha256sum \"\${APK}\" | cut -d ' ' -f 1)\" = ").append(shellQuote(lowerSha)).append(" || exit 44")
            append("; pm install -r \"\${APK}\")")
        }
    }

    fun cleanupCommand(id: String): String {
        require(validStagingId(id)) { "Invalid staging id" }
        return "rm -rf " + shellQuote(stagingDirectory(id))
    }

    fun uninstallCommand(packageName: String, ownPackage: String): String {
        require(validPackageName(packageName, ownPackage)) { "Invalid provider package name" }
        val quoted = shellQuote(packageName)
        return "(pm uninstall --user current $quoted || pm uninstall $quoted)"
    }

    fun rootAuthorized(result: CommandResult): Boolean =
        result.exitCode == 0 && result.output.lineSequence().filter(String::isNotBlank).lastOrNull()?.trim() == "0"

    private fun stagingDirectory(id: String): String = "/data/local/tmp/zhicolor-provider-$id"

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
