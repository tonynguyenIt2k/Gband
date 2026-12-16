package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val apkDownloadUrl: String?,
    val apkFileName: String? = null,
    val apkSizeBytes: Long = 0L,
    val releasePageUrl: String
)

sealed interface UpdateCheckResult {
    data object Idle : UpdateCheckResult
    data object Checking : UpdateCheckResult
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

object GitHubUpdateChecker {

    private val repoSlugRegex = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    fun normalizeRepoSlug(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .removeSuffix(".git")
            .trim('/')
        return trimmed
    }

    fun isValidRepoSlug(slug: String): Boolean {
        return repoSlugRegex.matches(normalizeRepoSlug(slug))
    }

    suspend fun checkLatestRelease(
        repoInput: String,
        currentVersionName: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val slug = normalizeRepoSlug(repoInput)
        if (!repoSlugRegex.matches(slug)) {
            return@withContext UpdateCheckResult.Error("Nhập đúng định dạng GitHub: ten-tai-khoan/ten-repo")
        }

        val apiUrl = "https://api.github.com/repos/$slug/releases/latest"
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "BandNav11-Android/$currentVersionName")
            }

            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckResult.Error(
                    "Chưa tìm thấy bản phát hành (Release) nào trên $slug. Hãy đẩy code lên GitHub để Actions tự build APK."
                )
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error("Không thể kiểm tra GitHub (HTTP $code)")
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "").trim()
            val cleanRemoteVersion = tagName.removePrefix("v").removePrefix("V")
            val releaseTitle = json.optString("name", tagName).ifBlank { tagName }
            val rawNotes = json.optString("body", "").trim()
            val releaseNotes = rawNotes
                .replace("**", "")
                .replace("## ", "")
                .replace("# ", "")
                .trim()
            val htmlUrl = json.optString("html_url", "https://github.com/$slug/releases/latest")

            var apkUrl: String? = null
            var apkFileName: String? = null
            var apkSizeBytes = 0L
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url").takeIf { it.isNotBlank() }
                        apkFileName = name
                        apkSizeBytes = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            if (cleanRemoteVersion.isBlank()) {
                return@withContext UpdateCheckResult.Error("Phản hồi từ GitHub không có mã phiên bản")
            }

            if (isRemoteVersionNewer(cleanRemoteVersion, currentVersionName)) {
                UpdateCheckResult.UpdateAvailable(
                    GitHubReleaseInfo(
                        tagName = tagName,
                        versionName = cleanRemoteVersion,
                        releaseTitle = releaseTitle,
                        releaseNotes = releaseNotes,
                        apkDownloadUrl = apkUrl,
                        apkFileName = apkFileName,
                        apkSizeBytes = apkSizeBytes,
                        releasePageUrl = htmlUrl
                    )
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersionName)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("Lỗi kết nối mạng: ${e.localizedMessage ?: "Không thể tải dữ liệu"}")
        } finally {
            connection?.disconnect()
        }
    }

    fun isRemoteVersionNewer(remoteVersion: String, localVersion: String): Boolean {
        val remoteParts = parseNumericParts(remoteVersion)
        val localParts = parseNumericParts(localVersion)
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseNumericParts(version: String): List<Int> {
        return version
            .removePrefix("v")
            .removePrefix("V")
            .split('.', '-', '_')
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
    }

    fun openDownloadInBrowser(context: Context, release: GitHubReleaseInfo): Boolean {
        val targetUrl = release.apkDownloadUrl ?: release.releasePageUrl
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openSystemDownloadsFolder(context: Context): Boolean {
        val intent = Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
