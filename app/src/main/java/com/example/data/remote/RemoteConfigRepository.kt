package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class RemoteAppConfig(
    val appName: String = "CineNova",
    val latestVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestVersionName: String = BuildConfig.VERSION_NAME,
    val forceUpdate: Boolean = false,
    val updateTitle: String = "New Update Available",
    val updateMessage: String = "A newer version of CineNova is ready with improvements.",
    val updateUrl: String = "",
    val maintenanceMode: Boolean = false,
    val maintenanceTitle: String = "Server Maintenance",
    val maintenanceMessage: String = "CineNova is temporarily under maintenance. Please check back shortly.",
    val noticeEnabled: Boolean = false,
    val noticeTitle: String = "Announcement",
    val noticeMessage: String = "",
    val noticeActionLabel: String = "",
    val noticeActionUrl: String = "",
    val defaultSource: String = "",
    val supportUrl: String = "",
    val supportLabel: String = "Join Community"
) {
    val hasUpdateAvailable: Boolean
        get() = latestVersionCode > BuildConfig.VERSION_CODE && updateUrl.startsWith("https://")

    val hasActiveNotice: Boolean
        get() = noticeEnabled && noticeMessage.isNotBlank()
}

data class RemoteConfigFetchResult(
    val config: RemoteAppConfig,
    val resolvedUrl: String,
    val fetchedAtMs: Long,
    val isLiveSuccess: Boolean,
    val errorMessage: String? = null
)

class RemoteConfigRepository {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private data class GitHubReleaseUpdate(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val releaseNotes: String
    )

    suspend fun fetchConfig(customUrl: String): RemoteConfigFetchResult = withContext(Dispatchers.IO) {
        val baseUrl = sanitizeHttpsUrl(customUrl).ifBlank { DEFAULT_CONFIG_URL }
        val candidates = buildCandidateUrls(baseUrl)

        coroutineScope {
            val releaseDeferred = async { fetchLatestGitHubRelease() }

            var parsedConfig: RemoteAppConfig? = null
            var resolvedUrl = baseUrl
            var lastError = "Could not reach remote config"

            for (candidate in candidates) {
                val cacheBustedUrl = appendCacheBuster(candidate)
                try {
                    val request = Request.Builder()
                        .url(cacheBustedUrl)
                        .header("Accept", "application/json")
                        .header("User-Agent", "CineNova-Android/${BuildConfig.VERSION_NAME}")
                        .cacheControl(CacheControl.FORCE_NETWORK)
                        .get()
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            lastError = "HTTP ${response.code}"
                            return@use
                        }
                        val body = response.body?.string()?.trim().orEmpty()
                        if (body.isBlank() || !body.startsWith("{")) {
                            lastError = "Invalid JSON response"
                            return@use
                        }
                        parsedConfig = parseConfig(body)
                        resolvedUrl = candidate
                    }
                    if (parsedConfig != null) break
                } catch (e: Exception) {
                    Log.w(TAG, "Remote config fetch failed for $candidate: ${e.message}")
                    lastError = e.localizedMessage ?: "Network unavailable"
                }
            }

            val ghRelease = releaseDeferred.await()
            val baseConfig = parsedConfig ?: RemoteAppConfig()
            val mergedConfig = if (ghRelease != null && ghRelease.versionCode > baseConfig.latestVersionCode) {
                baseConfig.copy(
                    latestVersionCode = ghRelease.versionCode,
                    latestVersionName = ghRelease.versionName,
                    updateTitle = "New CineNova Update (v${ghRelease.versionName})",
                    updateMessage = ghRelease.releaseNotes.ifBlank { baseConfig.updateMessage },
                    updateUrl = ghRelease.apkUrl
                )
            } else if (ghRelease != null &&
                ghRelease.versionCode == baseConfig.latestVersionCode &&
                !baseConfig.updateUrl.lowercase().endsWith(".apk")
            ) {
                baseConfig.copy(updateUrl = ghRelease.apkUrl)
            } else {
                baseConfig
            }

            val isLive = parsedConfig != null || ghRelease != null
            RemoteConfigFetchResult(
                config = mergedConfig,
                resolvedUrl = resolvedUrl,
                fetchedAtMs = System.currentTimeMillis(),
                isLiveSuccess = isLive,
                errorMessage = if (isLive) null else lastError
            )
        }
    }

    private fun fetchLatestGitHubRelease(): GitHubReleaseUpdate? {
        val fromApi = runCatching {
            val request = Request.Builder()
                .url(DEFAULT_GITHUB_RELEASES_API)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "CineNova-Android/${BuildConfig.VERSION_NAME}")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank() || !raw.startsWith("{")) return@use null
                val obj = JSONObject(raw)
                val tag = obj.optString("tag_name").trim()
                val body = obj.optString("body").trim()
                val assets = obj.optJSONArray("assets")

                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name").trim()
                        val dl = sanitizeHttpsUrl(asset.optString("browser_download_url"))
                        if (dl.isNotBlank() && name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = dl
                            if (name.contains("CineNova", ignoreCase = true)) break
                        }
                    }
                }
                if (apkUrl.isBlank()) return@use null

                val explicitCode = Regex("""versionCode\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val derivedFromTag = Regex("""v?\d+\.(\d+)""")
                    .find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { it + 10 }
                val versionCode = explicitCode ?: derivedFromTag ?: return@use null
                val versionName = Regex("""versionName\s*=\s*([0-9A-Za-z._-]+)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)
                    ?: tag.removePrefix("v").removePrefix("V").ifBlank { versionCode.toString() }

                val cleanNotes = body.lineSequence()
                    .map { it.trim() }
                    .filter {
                        it.isNotBlank() &&
                            !it.startsWith("versionCode=", ignoreCase = true) &&
                            !it.startsWith("versionName=", ignoreCase = true)
                    }
                    .take(3)
                    .joinToString("\n")

                GitHubReleaseUpdate(
                    versionCode = versionCode,
                    versionName = versionName,
                    apkUrl = apkUrl,
                    releaseNotes = cleanNotes
                )
            }
        }.onFailure {
            Log.w(TAG, "GitHub API latest release check failed: ${it.message}")
        }.getOrNull()

        if (fromApi != null) return fromApi

        // Rate-limit-free fallback: HEAD redirect from /releases/latest -> /releases/tag/v1.XX
        return runCatching {
            val request = Request.Builder()
                .url(DEFAULT_GITHUB_RELEASES_WEB)
                .header("User-Agent", "CineNova-Android/${BuildConfig.VERSION_NAME}")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .head()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val finalUrl = response.request.url.toString()
                val tag = Regex("""/releases/tag/([^/?#]+)""")
                    .find(finalUrl)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (tag.isBlank()) return@use null
                val derivedCode = Regex("""v?\d+\.(\d+)""")
                    .find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { it + 10 }
                    ?: return@use null
                val versionName = tag.removePrefix("v").removePrefix("V").ifBlank { derivedCode.toString() }
                val directApkUrl = "https://github.com/adriyanmimu-tech/CineNova-Releases/releases/download/$tag/CineNova-release.apk"
                GitHubReleaseUpdate(
                    versionCode = derivedCode,
                    versionName = versionName,
                    apkUrl = directApkUrl,
                    releaseNotes = "New CineNova update (v$versionName) is ready with improvements and fixes."
                )
            }
        }.onFailure {
            Log.w(TAG, "GitHub web redirect release check failed: ${it.message}")
        }.getOrNull()
    }

    private fun buildCandidateUrls(primaryUrl: String): List<String> {
        val urls = mutableListOf(primaryUrl)
        if (primaryUrl.contains("/main/")) {
            urls.add(primaryUrl.replace("/main/", "/master/"))
        } else if (primaryUrl.contains("/master/")) {
            urls.add(primaryUrl.replace("/master/", "/main/"))
        }
        return urls.distinct()
    }

    private fun appendCacheBuster(url: String): String {
        val separator = if (url.contains("?")) "&" else "?"
        return "${url}${separator}ts=${System.currentTimeMillis() / 1000L}"
    }

    private fun parseConfig(rawJson: String): RemoteAppConfig {
        val obj = JSONObject(rawJson)
        val rawSource = obj.optString("defaultSource", "").trim().lowercase()
        val validSource = when (rawSource) {
            "all", "moviebox", "movielinkbd" -> rawSource
            else -> ""
        }
        return RemoteAppConfig(
            appName = obj.optString("appName", "CineNova").trim().ifBlank { "CineNova" },
            latestVersionCode = obj.optInt("latestVersionCode", BuildConfig.VERSION_CODE),
            latestVersionName = obj.optString("latestVersionName", BuildConfig.VERSION_NAME).trim()
                .ifBlank { BuildConfig.VERSION_NAME },
            forceUpdate = obj.optBoolean("forceUpdate", false),
            updateTitle = obj.optString("updateTitle", "New Update Available").trim()
                .ifBlank { "New Update Available" },
            updateMessage = obj.optString(
                "updateMessage",
                "A newer version of CineNova is available."
            ).trim(),
            updateUrl = sanitizeHttpsUrl(obj.optString("updateUrl", "")),
            maintenanceMode = obj.optBoolean("maintenanceMode", false),
            maintenanceTitle = obj.optString("maintenanceTitle", "Server Maintenance").trim()
                .ifBlank { "Server Maintenance" },
            maintenanceMessage = obj.optString(
                "maintenanceMessage",
                "CineNova is temporarily under maintenance. Please check back shortly."
            ).trim(),
            noticeEnabled = obj.optBoolean("noticeEnabled", false),
            noticeTitle = obj.optString("noticeTitle", "Announcement").trim()
                .ifBlank { "Announcement" },
            noticeMessage = obj.optString("noticeMessage", "").trim(),
            noticeActionLabel = obj.optString("noticeActionLabel", "").trim(),
            noticeActionUrl = sanitizeHttpsUrl(obj.optString("noticeActionUrl", "")),
            defaultSource = validSource,
            supportUrl = sanitizeHttpsUrl(obj.optString("supportUrl", "")),
            supportLabel = obj.optString("supportLabel", "Join Community").trim()
                .ifBlank { "Join Community" }
        )
    }

    companion object {
        private const val TAG = "RemoteConfigRepo"
        const val DEFAULT_CONFIG_URL =
            "https://raw.githubusercontent.com/adriyanmimu-tech/CineNova-Releases/main/config.json"
        const val DEFAULT_GITHUB_RELEASES_API =
            "https://api.github.com/repos/adriyanmimu-tech/CineNova-Releases/releases/latest"
        const val DEFAULT_GITHUB_RELEASES_WEB =
            "https://github.com/adriyanmimu-tech/CineNova-Releases/releases/latest"

        fun sanitizeHttpsUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isBlank()) return ""
            return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed else ""
        }
    }
}
