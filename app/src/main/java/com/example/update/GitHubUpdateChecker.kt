package com.example.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class GitHubReleaseInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val publishedDate: String?,
    val isUpdateAvailable: Boolean
)

sealed class UpdateCheckResult {
    data object Idle : UpdateCheckResult()
    data object Loading : UpdateCheckResult()
    data class Success(val release: GitHubReleaseInfo) : UpdateCheckResult()
    data class NoReleases(val repoUrl: String) : UpdateCheckResult()
    data class Error(val message: String, val repoUrl: String) : UpdateCheckResult()
}

object GitHubUpdateChecker {
    private const val REPO_OWNER = "jaber5840"
    private const val REPO_NAME = "aruuu"
    const val REPO_RELEASES_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val TAGS_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/tags?per_page=1"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Zoya-Assistant-Android")
                .header("Cache-Control", "no-cache")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        val obj = json.parseToJsonElement(body).jsonObject
                        val tag = obj["tag_name"]?.jsonPrimitive?.content.orEmpty().ifBlank { "1.0" }
                        val title = obj["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { tag }
                        val rawNotes = obj["body"]?.jsonPrimitive?.content.orEmpty()
                        val notes = sanitizeReleaseNotes(rawNotes, tag)
                        val htmlUrl = obj["html_url"]?.jsonPrimitive?.content.orEmpty().ifBlank { REPO_RELEASES_URL }
                        val publishedAt = obj["published_at"]?.jsonPrimitive?.content?.take(10)

                        val apkAssetUrl = obj["assets"]?.jsonArray
                            ?.mapNotNull { it.jsonObject }
                            ?.firstOrNull { asset ->
                                asset["name"]?.jsonPrimitive?.content?.endsWith(".apk", ignoreCase = true) == true
                            }
                            ?.get("browser_download_url")
                            ?.jsonPrimitive
                            ?.content

                        val updateAvailable = isNewerVersion(remote = tag, current = currentVersion)
                        UpdateCheckResult.Success(
                            GitHubReleaseInfo(
                                tagName = tag,
                                title = title,
                                releaseNotes = notes,
                                htmlUrl = htmlUrl,
                                apkDownloadUrl = apkAssetUrl,
                                publishedDate = publishedAt,
                                isUpdateAvailable = updateAvailable
                            )
                        )
                    }

                    response.code == 404 -> checkTagsFallback(currentVersion)

                    else -> UpdateCheckResult.Error(
                        message = "Update check fail ho gaya (HTTP ${response.code}).",
                        repoUrl = REPO_RELEASES_URL
                    )
                }
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(
                message = "Update server se connect nahi ho paya: ${e.message ?: "Network error"}",
                repoUrl = REPO_RELEASES_URL
            )
        }
    }

    private fun checkTagsFallback(currentVersion: String): UpdateCheckResult {
        val tagsReq = Request.Builder()
            .url(TAGS_API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Zoya-Assistant-Android")
            .build()

        client.newCall(tagsReq).execute().use { response ->
            if (!response.isSuccessful) {
                return if (response.code == 404) {
                    UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
                } else {
                    UpdateCheckResult.Error(
                        message = "Update check fail ho gaya (HTTP ${response.code}).",
                        repoUrl = REPO_RELEASES_URL
                    )
                }
            }
            val body = response.body?.string().orEmpty()
            val tags = json.parseToJsonElement(body).jsonArray
            if (tags.isEmpty()) {
                return UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
            }
            val firstTag = tags.first().jsonObject["name"]?.jsonPrimitive?.content.orEmpty()
            if (firstTag.isBlank()) {
                return UpdateCheckResult.NoReleases(REPO_RELEASES_URL)
            }
            val updateAvailable = isNewerVersion(remote = firstTag, current = currentVersion)
            return UpdateCheckResult.Success(
                GitHubReleaseInfo(
                    tagName = firstTag,
                    title = "Update $firstTag",
                    releaseNotes = defaultDescription(firstTag),
                    htmlUrl = "$REPO_RELEASES_URL/tag/$firstTag",
                    apkDownloadUrl = null,
                    publishedDate = null,
                    isUpdateAvailable = updateAvailable
                )
            )
        }
    }

    private fun sanitizeReleaseNotes(rawBody: String, versionTag: String): String {
        val urlRegex = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
        val cleanedLines = rawBody
            .lines()
            .map { it.trim() }
            .filterNot { line ->
                line.isBlank() ||
                    line.contains("github.com", ignoreCase = true) ||
                    line.contains("jaber5840", ignoreCase = true) ||
                    line.contains("aruuu", ignoreCase = true) ||
                    line.contains("full changelog", ignoreCase = true) ||
                    line.contains("what's changed", ignoreCase = true)
            }
            .map { line ->
                line.replace(urlRegex, "")
                    .replace("**", "")
                    .replace("__", "")
                    .replace("## ", "")
                    .replace("### ", "")
                    .trim()
            }
            .filter { it.isNotBlank() }

        return if (cleanedLines.isEmpty()) {
            defaultDescription(versionTag)
        } else {
            cleanedLines.joinToString("\n")
        }
    }

    private fun defaultDescription(versionTag: String): String {
        return "Zoya $versionTag aa gaya hai! Faster voice reply, smooth 120 FPS orb, aur behtar experience ke saath update karo."
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val remoteParts = normalizeVersion(remote)
        val currentParts = normalizeVersion(current)
        if (remoteParts.isEmpty()) return false

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun normalizeVersion(version: String): List<Int> {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        val numericPrefix = cleaned.substringBefore("-").substringBefore("+")
        return numericPrefix.split(".")
            .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
    }
}
