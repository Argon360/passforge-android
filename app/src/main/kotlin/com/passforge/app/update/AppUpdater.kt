package com.passforge.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.passforge.core.crypto.PassForgeJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

data class AppUpdateRelease(
    val tagName: String,
    val title: String,
    val publishedAt: String,
    val releaseNotes: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val sha256Url: String?,
    val htmlUrl: String
) {
    fun normalizedVersion(): String = tagName.trim().removePrefix("v").removePrefix("V")

    fun isNewerThan(currentVersionName: String): Boolean =
        AppUpdater.compareSemver(normalizedVersion(), currentVersionName.trim().removePrefix("v").removePrefix("V")) > 0
}

data class VerifiedApk(
    val file: File,
    val sha256Hex: String,
    val checksumVerified: Boolean
)

/**
 * Checks the latest Tesseract APK built from Git via GitHub Actions / Releases,
 * optionally triggers a fresh GitHub Actions build dispatch, verifies SHA-256
 * checksum integrity, and hands the APK off to Android's native package installer.
 */
object AppUpdater {
    const val REPO_OWNER = "Argon360"
    const val REPO_NAME = "tesseract"
    const val WORKFLOW_FILE = "build-release.yml"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    const val ACTIONS_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/actions"

    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val DISPATCH_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/actions/workflows/$WORKFLOW_FILE/dispatches"
    private const val USER_AGENT = "Tesseract-Android"
    private const val MAX_APK_BYTES = 150L * 1024L * 1024L

    suspend fun checkLatestRelease(): Result<AppUpdateRelease> = withContext(Dispatchers.IO) {
        runCatching {
            val json = httpGetText(LATEST_RELEASE_API, accept = "application/vnd.github+json")
            parseReleaseJson(json)
        }
    }

    suspend fun triggerGitHubBuild(githubToken: String, branch: String = "main"): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = githubToken.trim()
                require(trimmed.isNotEmpty()) { "Enter a GitHub token with actions:write permission" }
                val conn = (URI(DISPATCH_API).toURL().openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("Authorization", "Bearer $trimmed")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                try {
                    val safeBranch = branch.trim().ifEmpty { "main" }.replace("\"", "")
                    conn.outputStream.use { it.write("""{"ref":"$safeBranch"}""".encodeToByteArray()) }
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        val errBody = (conn.errorStream ?: conn.inputStream)
                            ?.bufferedReader()?.readText().orEmpty().take(200)
                        error("GitHub Actions dispatch failed (HTTP $code): $errBody")
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }

    suspend fun downloadAndVerifyApk(
        context: Context,
        release: AppUpdateRelease,
        onProgress: (Float) -> Unit = {}
    ): Result<VerifiedApk> = withContext(Dispatchers.IO) {
        runCatching {
            require(release.apkUrl.startsWith("https://", ignoreCase = true)) {
                "Refusing non-HTTPS APK download URL"
            }

            val updatesDir = File(context.cacheDir, "updates").apply {
                mkdirs()
                listFiles()?.forEach { it.delete() }
            }
            val safeName = release.apkName
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "tesseract-update.apk" }
                .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
            val destFile = File(updatesDir, safeName)

            val expectedSha = release.sha256Url?.let { shaUrl ->
                runCatching { parseSha256Text(httpGetText(shaUrl, accept = "text/plain")) }.getOrNull()
            }

            val computedSha = downloadFileWithSha256(release.apkUrl, destFile, release.apkSizeBytes, onProgress)

            if (expectedSha != null) {
                val matches = MessageDigest.isEqual(
                    expectedSha.lowercase().encodeToByteArray(),
                    computedSha.lowercase().encodeToByteArray()
                )
                if (!matches) {
                    destFile.delete()
                    throw SecurityException("APK SHA-256 checksum mismatch — download deleted for safety")
                }
            }

            VerifiedApk(
                file = destFile,
                sha256Hex = computedSha,
                checksumVerified = expectedSha != null
            )
        }
    }

    fun canInstallUpdates(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    internal fun parseReleaseJson(jsonText: String): AppUpdateRelease {
        val root = PassForgeJson.parseToJsonElement(jsonText) as? JsonObject
            ?: error("Invalid GitHub release response")
        val tagName = root.stringField("tag_name") ?: error("Release missing tag_name")
        val title = root.stringField("name").orEmpty().ifBlank { "Tesseract $tagName" }
        val publishedAt = root.stringField("published_at").orEmpty()
        val releaseNotes = root.stringField("body").orEmpty().trim()
        val htmlUrl = root.stringField("html_url").orEmpty().ifBlank { RELEASES_PAGE_URL }

        val assets = (root["assets"] as? JsonArray)
            ?.mapNotNull { it as? JsonObject }
            .orEmpty()

        val apkAsset = assets.firstOrNull { asset ->
            asset.stringField("name")?.endsWith(".apk", ignoreCase = true) == true
        } ?: error("Latest release ($tagName) has no APK asset yet — build may still be running")

        val apkName = apkAsset.stringField("name").orEmpty()
        val apkUrl = apkAsset.stringField("browser_download_url")
            ?: error("APK asset missing download URL")
        val apkSize = (apkAsset["size"] as? JsonPrimitive)?.longOrNull ?: 0L

        val shaAsset = assets.firstOrNull { asset ->
            val n = asset.stringField("name").orEmpty()
            n.equals("$apkName.sha256", ignoreCase = true) || n.endsWith(".sha256", ignoreCase = true)
        }
        val shaUrl = shaAsset?.stringField("browser_download_url")

        return AppUpdateRelease(
            tagName = tagName,
            title = title,
            publishedAt = publishedAt,
            releaseNotes = releaseNotes,
            apkName = apkName,
            apkUrl = apkUrl,
            apkSizeBytes = apkSize,
            sha256Url = shaUrl,
            htmlUrl = htmlUrl
        )
    }

    internal fun parseSha256Text(raw: String): String? {
        val token = raw.trim().split(Regex("\\s+")).firstOrNull()?.lowercase().orEmpty()
        return token.takeIf { it.length == 64 && it.all { ch -> ch in '0'..'9' || ch in 'a'..'f' } }
    }

    internal fun compareSemver(a: String, b: String): Int {
        val pa = a.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        val pb = b.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
        val count = maxOf(pa.size, pb.size)
        for (i in 0 until count) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun JsonObject.stringField(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun httpGetText(urlString: String, accept: String): String {
        val conn = (URI(urlString).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = stream?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) {
                error("HTTP $code from GitHub: ${body.take(180)}")
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFileWithSha256(
        urlString: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (Float) -> Unit
    ): String {
        val conn = (URI(urlString).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("APK download failed (HTTP $code)")
            }
            val totalBytes = if (conn.contentLengthLong > 0) conn.contentLengthLong else expectedSize
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            val buffer = ByteArray(16 * 1024)
            conn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        downloaded += read
                        require(downloaded <= MAX_APK_BYTES) { "APK exceeds maximum allowed size" }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        if (totalBytes > 0) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            onProgress(1f)
            return digest.digest().joinToString("") { "%02x".format(it) }
        } catch (t: Throwable) {
            destFile.delete()
            throw t
        } finally {
            conn.disconnect()
        }
    }
}
