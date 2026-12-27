package com.example.data.remote

import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import com.google.android.gms.tasks.Task
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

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
    val supportUrl: String = RemoteConfigRepository.DEFAULT_TELEGRAM_URL,
    val supportLabel: String = "Join Telegram Channel",
    val sponsorEnabled: Boolean = false,
    val sponsorBadge: String = "SPONSORED",
    val sponsorTitle: String = "",
    val sponsorSubtitle: String = "",
    val sponsorActionLabel: String = "Open",
    val sponsorUrl: String = "",
    val pinnedHeroItems: List<MediaItem> = emptyList(),
    val featuredShelfTitle: String = "Featured Picks",
    val pinnedShelfItems: List<MediaItem> = emptyList(),
    val homeLayoutOrder: List<String> = DEFAULT_HOME_LAYOUT_ORDER,
    val hiddenHomeSections: Set<String> = emptySet(),
    val autoPushEnabled: Boolean = true,
    val autoPushDailyCap: Int = 5,
    val autoPushIntervalMinutes: Int = 180,
    val autoPushFirstDelayMinutes: Int = 10,
    val requireAdminUpdateApproval: Boolean = false,
    val adultTabEnabled: Boolean = true,
    val adultTabRequirePin: Boolean = false,
    val categoryTabOrder: List<String> = emptyList(),
    val hiddenCategoryTabs: Set<String> = emptySet(),
    val instantPushId: String = "",
    val instantPushTitle: String = "",
    val instantPushBody: String = "",
    val instantPushImageUrl: String = "",
    val instantPushActionLabel: String = "Watch Now",
    val instantPushActionUrl: String = "",
    // Live Hot-Patch fields (update mirrors, API headers & feature flags via config.json with ZERO APK reinstall!)
    val movieBoxHosts: List<String> = emptyList(),
    val movieBoxH5SecHeader: String = "",
    val movieBoxThiefHeader: String = "",
    val hdHub4uDomain: String = "",
    val movieLinkBdDomain: String = "",
    val myFlixBdDomain: String = "",
    val ffmpegAudioMode: String = "auto",
    val enableTrailerButton: Boolean = true,
    val enableSceneGallery: Boolean = true,
    val enableEpisodeBadges: Boolean = true,
    // Smart Delta Patch metadata (~2-6 MB differential patch instead of full 50 MB APK)
    val patchUrl: String = "",
    val patchFromVersionCode: Int = 0,
    val patchTargetSha256: String = "",
    val patchSizeBytes: Long = 0L
) {
    val hasUpdateAvailable: Boolean
        get() = latestVersionCode > BuildConfig.VERSION_CODE && updateUrl.startsWith("https://")

    val hasActiveNotice: Boolean
        get() = noticeEnabled && noticeMessage.isNotBlank()

    val hasActiveSponsor: Boolean
        get() = false

    companion object {
        val DEFAULT_HOME_LAYOUT_ORDER = listOf(
            "featured",
            "sports",
            "new2026",
            "genres",
            "trending_movies",
            "recommended",
            "top_rated",
            "trending_series",
            "spotlight",
            "anime",
            "sponsor",
            "curated",
            "upcoming",
            "popular"
        )
    }
}

data class RemoteConfigFetchResult(
    val config: RemoteAppConfig,
    val resolvedUrl: String,
    val fetchedAtMs: Long,
    val isLiveSuccess: Boolean,
    val errorMessage: String? = null
)

object RemoteHotPatchRuntime {
    @Volatile var movieBoxHosts: List<String> = emptyList()
    @Volatile var movieBoxH5SecHeader: String = ""
    @Volatile var movieBoxThiefHeader: String = ""
    @Volatile var hdHub4uDomain: String = ""
    @Volatile var movieLinkBdDomain: String = ""
    @Volatile var myFlixBdDomain: String = ""
    @Volatile var ffmpegAudioMode: String = "auto"
    @Volatile var enableTrailerButton: Boolean = true
    @Volatile var enableSceneGallery: Boolean = true
    @Volatile var enableEpisodeBadges: Boolean = true

    fun apply(cfg: RemoteAppConfig) {
        if (cfg.movieBoxHosts.isNotEmpty()) movieBoxHosts = cfg.movieBoxHosts
        if (cfg.movieBoxH5SecHeader.isNotBlank()) movieBoxH5SecHeader = cfg.movieBoxH5SecHeader
        if (cfg.movieBoxThiefHeader.isNotBlank()) movieBoxThiefHeader = cfg.movieBoxThiefHeader
        if (cfg.hdHub4uDomain.isNotBlank()) hdHub4uDomain = cfg.hdHub4uDomain
        if (cfg.movieLinkBdDomain.isNotBlank()) movieLinkBdDomain = cfg.movieLinkBdDomain
        if (cfg.myFlixBdDomain.isNotBlank()) myFlixBdDomain = cfg.myFlixBdDomain
        ffmpegAudioMode = cfg.ffmpegAudioMode.lowercase().ifBlank { "auto" }
        enableTrailerButton = cfg.enableTrailerButton
        enableSceneGallery = cfg.enableSceneGallery
        enableEpisodeBadges = cfg.enableEpisodeBadges
    }
}

class RemoteConfigRepository {
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
        .dns(CineNovaNetworkEngine.dohDns)
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .writeTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // Both Mobile and TV APKs now ship dual-ABI (arm64-v8a + armeabi-v7a) in app/build.gradle.kts,
    // so 32-bit phones must NEVER be redirected to the TV APK (APP_PLATFORM=TV).
    private val needsDualAbiApk: Boolean = false

    private data class GitHubReleaseUpdate(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val releaseNotes: String,
        val isWebRedirectFallback: Boolean = false
    )

    suspend fun fetchConfig(
        customUrl: String,
        isTvDevice: Boolean = BuildConfig.APP_PLATFORM.equals("TV", ignoreCase = true)
    ): RemoteConfigFetchResult = withContext(Dispatchers.IO) {
        val baseUrl = sanitizeHttpsUrl(customUrl).ifBlank { DEFAULT_CONFIG_URL }
        val candidates = buildCandidateUrls(baseUrl)

        try {
        coroutineScope {
            val releaseDeferred = async { fetchLatestGitHubRelease(isTvDevice) }
            val firebaseRcDeferred = async {
                withTimeoutOrNull(3_500L) { fetchFirebaseRemoteConfig() }
            }

            var parsedConfig: RemoteAppConfig? = null
            var resolvedUrl = baseUrl
            var lastError = "Could not reach remote config"

            // Fast zero-CDN path: GitHub Contents API with ETag (304 responses don't burn rate limit and updates arrive in <1s!)
            if (baseUrl.equals(DEFAULT_CONFIG_URL, ignoreCase = true)) {
                try {
                    val reqBuilder = Request.Builder()
                        .url(DEFAULT_CONFIG_API_URL)
                        .header("Accept", "application/vnd.github.raw+json")
                        .header("Cache-Control", "no-cache, no-store, must-revalidate")
                        .header("User-Agent", "CineNova-Android/${BuildConfig.VERSION_NAME}")
                        .cacheControl(CacheControl.FORCE_NETWORK)
                        .get()
                    val prevEtag = cachedConfigEtag
                    if (prevEtag.isNotBlank() && cachedApiConfig != null) {
                        reqBuilder.header("If-None-Match", prevEtag)
                    }
                    httpClient.newCall(reqBuilder.build()).execute().use { response ->
                        when (response.code) {
                            304 -> {
                                parsedConfig = cachedApiConfig
                                resolvedUrl = DEFAULT_CONFIG_API_URL
                            }
                            in 200..299 -> {
                                val body = response.body?.string()?.trim().orEmpty()
                                if (body.isNotBlank() && body.startsWith("{")) {
                                    parsedConfig = parseConfig(body, isTvDevice)
                                    cachedApiConfig = parsedConfig
                                    cachedConfigEtag = response.header("ETag").orEmpty().trim()
                                    resolvedUrl = DEFAULT_CONFIG_API_URL
                                }
                            }
                            else -> lastError = "HTTP ${response.code}"
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "GitHub API config fetch fallback to raw CDN: ${e.message}")
                    lastError = e.localizedMessage ?: "Network unavailable"
                }
            }

            if (parsedConfig == null) {
                for (candidate in candidates) {
                    val cacheBustedUrl = appendCacheBuster(candidate)
                    try {
                        val request = Request.Builder()
                            .url(cacheBustedUrl)
                            .header("Accept", "application/json")
                            .header("Cache-Control", "no-cache, no-store, must-revalidate")
                            .header("Pragma", "no-cache")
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
                            parsedConfig = parseConfig(body, isTvDevice)
                            resolvedUrl = candidate
                        }
                        if (parsedConfig != null) break
                    } catch (e: Exception) {
                        Log.w(TAG, "Remote config fetch failed for $candidate: ${e.message}")
                        lastError = e.localizedMessage ?: "Network unavailable"
                    }
                }
            }

            val ghRelease = releaseDeferred.await()
            val firebaseRc = firebaseRcDeferred.await()
            val baseConfig = parsedConfig ?: RemoteAppConfig()
            val useDualAbiAsset = isTvDevice || needsDualAbiApk
            val allowAutoReleaseJump = !baseConfig.requireAdminUpdateApproval
            val canUseReleaseFallback = ghRelease != null && (!ghRelease.isWebRedirectFallback || parsedConfig == null)
            val mergedRelease = if (allowAutoReleaseJump && canUseReleaseFallback && ghRelease.versionCode > baseConfig.latestVersionCode) {
                baseConfig.copy(
                    latestVersionCode = ghRelease.versionCode,
                    latestVersionName = ghRelease.versionName,
                    updateTitle = "New CineNova Update (v${ghRelease.versionName})",
                    updateMessage = ghRelease.releaseNotes.ifBlank { baseConfig.updateMessage },
                    updateUrl = ghRelease.apkUrl
                )
            } else if (allowAutoReleaseJump &&
                ghRelease != null &&
                ghRelease.versionCode == baseConfig.latestVersionCode &&
                (!baseConfig.updateUrl.lowercase().endsWith(".apk") ||
                    (useDualAbiAsset && !baseConfig.updateUrl.contains("-TV", ignoreCase = true)))
            ) {
                baseConfig.copy(updateUrl = ghRelease.apkUrl)
            } else {
                baseConfig
            }
            val mergedConfig = if (firebaseRc != null) {
                runCatching { overlayFirebaseRemoteConfig(mergedRelease, firebaseRc, isTvDevice) }
                    .onFailure { Log.w(TAG, "Firebase Remote Config overlay skipped: ${it.message}") }
                    .getOrDefault(mergedRelease)
            } else {
                mergedRelease
            }

            val isLive = parsedConfig != null || ghRelease != null || firebaseRc != null
            if (isLive) {
                RemoteHotPatchRuntime.apply(mergedConfig)
            }
            RemoteConfigFetchResult(
                config = mergedConfig,
                resolvedUrl = resolvedUrl,
                fetchedAtMs = System.currentTimeMillis(),
                isLiveSuccess = isLive,
                errorMessage = if (isLive) null else lastError
            )
        }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Remote config fetch failed: ${e.message}", e)
            RemoteConfigFetchResult(
                config = RemoteAppConfig(),
                resolvedUrl = baseUrl,
                fetchedAtMs = System.currentTimeMillis(),
                isLiveSuccess = false,
                errorMessage = e.localizedMessage ?: "Remote config unavailable"
            )
        }
    }

    private fun fetchLatestGitHubRelease(isTvDevice: Boolean): GitHubReleaseUpdate? {
        var apiExplicitlySkippedForPlatform = false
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

                val preferDualAbi = isTvDevice
                var apkUrl = ""
                var fallbackApkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name").trim()
                        val dl = sanitizeHttpsUrl(asset.optString("browser_download_url"))
                        if (dl.isBlank() || !name.endsWith(".apk", ignoreCase = true)) continue
                        val isTvAsset = name.contains("-TV", ignoreCase = true) || name.contains("_tv", ignoreCase = true)
                        val isMobileAsset = name.contains("-Mobile", ignoreCase = true) || name.contains("_mobile", ignoreCase = true)
                        if (preferDualAbi) {
                            if (isTvAsset) {
                                apkUrl = dl
                                break
                            }
                            if (!isMobileAsset && fallbackApkUrl.isBlank()) {
                                fallbackApkUrl = dl
                            }
                        } else {
                            if (isTvAsset) continue
                            if (isMobileAsset) {
                                apkUrl = dl
                                break
                            }
                            if (apkUrl.isBlank() && name.contains("CineNova", ignoreCase = true)) {
                                apkUrl = dl
                            }
                            if (fallbackApkUrl.isBlank()) {
                                fallbackApkUrl = dl
                            }
                        }
                    }
                }
                if (apkUrl.isBlank()) apkUrl = fallbackApkUrl
                if (apkUrl.isBlank()) return@use null

                val tvMetaCode = Regex("""tvVersionCode\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val mobileMetaCode = Regex("""mobileVersionCode\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (isTvDevice && tvMetaCode == null && mobileMetaCode != null) {
                    // Mobile-only release — do not prompt Android TV users to reinstall an older TV APK.
                    apiExplicitlySkippedForPlatform = true
                    return@use null
                }
                if (!isTvDevice && mobileMetaCode == null && tvMetaCode != null) {
                    // TV-only release — do not prompt Mobile users to reinstall an older Mobile APK.
                    apiExplicitlySkippedForPlatform = true
                    return@use null
                }
                val platformMetaCode = if (isTvDevice) tvMetaCode else mobileMetaCode
                val explicitCode = Regex("""versionCode\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
                val derivedFromTag = Regex("""v?\d+\.(\d+)""")
                    .find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { it + 10 }
                val versionCode = platformMetaCode ?: explicitCode ?: derivedFromTag ?: return@use null
                val versionName = Regex("""versionName\s*=\s*([0-9A-Za-z._-]+)""", RegexOption.IGNORE_CASE)
                    .find(body)?.groupValues?.getOrNull(1)
                    ?: tag.removePrefix("v").removePrefix("V").ifBlank { versionCode.toString() }

                val cleanNotes = body.lineSequence()
                    .map { it.trim() }
                    .filter {
                        it.isNotBlank() &&
                            !it.startsWith("versionCode=", ignoreCase = true) &&
                            !it.startsWith("versionName=", ignoreCase = true) &&
                            !it.startsWith("mobileVersionCode=", ignoreCase = true) &&
                            !it.startsWith("tvVersionCode=", ignoreCase = true)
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
        if (apiExplicitlySkippedForPlatform) return null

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
                val apkFileName = if (isTvDevice || needsDualAbiApk) {
                    "CineNova-TV-release.apk"
                } else {
                    "CineNova-release.apk"
                }
                val directApkUrl = "https://github.com/adriyanmimu-tech/CineNova-Releases/releases/download/$tag/$apkFileName"
                if (!verifyRemoteApkExists(directApkUrl)) {
                    return@use null
                }
                GitHubReleaseUpdate(
                    versionCode = derivedCode,
                    versionName = versionName,
                    apkUrl = directApkUrl,
                    releaseNotes = "New CineNova update (v$versionName) is ready with improvements and fixes.",
                    isWebRedirectFallback = true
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

    private fun verifyRemoteApkExists(apkUrl: String): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url(apkUrl)
                .header("User-Agent", "CineNova-Android/${BuildConfig.VERSION_NAME}")
                .head()
                .build()
            httpClient.newCall(req).execute().use { res ->
                res.isSuccessful
            }
        }.getOrDefault(false)
    }

    private fun parseConfig(rawJson: String, isTvDevice: Boolean): RemoteAppConfig {
        val obj = JSONObject(rawJson)
        val rawSource = obj.optString("defaultSource", "").trim().lowercase()
        val validSource = when (rawSource) {
            "all", "moviebox", "movielinkbd", "hdhub4u" -> rawSource
            else -> ""
        }
        val isTvBuild = isTvDevice
        val platformCodeKey = if (isTvBuild) "tvLatestVersionCode" else "mobileLatestVersionCode"
        val platformNameKey = if (isTvBuild) "tvLatestVersionName" else "mobileLatestVersionName"
        val platformUrlKey = if (isTvBuild) "tvUpdateUrl" else "mobileUpdateUrl"
        val platformMsgKey = if (isTvBuild) "tvUpdateMessage" else "mobileUpdateMessage"
        val resolvedVersionCode = if (obj.has(platformCodeKey)) {
            obj.optInt(platformCodeKey, BuildConfig.VERSION_CODE)
        } else if (isTvBuild) {
            BuildConfig.VERSION_CODE
        } else {
            obj.optInt("latestVersionCode", BuildConfig.VERSION_CODE)
        }
        val resolvedVersionName = if (isTvBuild) {
            obj.optString(platformNameKey, "").trim()
                .ifBlank { BuildConfig.VERSION_NAME }
        } else {
            obj.optString(platformNameKey, "").trim()
                .ifBlank { obj.optString("latestVersionName", BuildConfig.VERSION_NAME).trim() }
                .ifBlank { BuildConfig.VERSION_NAME }
        }
        val rawPlatformUrl = sanitizeHttpsUrl(obj.optString(platformUrlKey, ""))
        val genericUrl = sanitizeHttpsUrl(obj.optString("updateUrl", ""))
        val resolvedUpdateUrl = if (isTvBuild) {
            // Strict TV isolation: only accept tvUpdateUrl or an explicitly TV-tagged APK URL
            rawPlatformUrl.ifBlank {
                genericUrl.takeIf {
                    it.contains("-TV", ignoreCase = true) || it.contains("_tv", ignoreCase = true)
                }.orEmpty()
            }
        } else if (needsDualAbiApk) {
            // 32-bit armeabi-v7a phones must download a dual-ABI compatible APK
            sanitizeHttpsUrl(obj.optString("tvUpdateUrl", "")).ifBlank {
                genericUrl.takeUnless {
                    it.contains("-Mobile", ignoreCase = true) ||
                        it.contains("CineNova-release.apk", ignoreCase = true)
                }.orEmpty()
            }
        } else {
            // Strict Mobile isolation: never pick a TV-only APK
            rawPlatformUrl.ifBlank {
                genericUrl.takeUnless {
                    it.contains("-TV", ignoreCase = true) || it.contains("_tv", ignoreCase = true)
                }.orEmpty()
            }
        }
        val resolvedUpdateMessage = obj.optString(platformMsgKey, "").trim()
            .ifBlank {
                obj.optString(
                    "updateMessage",
                    "A newer version of CineNova is available."
                ).trim()
            }
        return RemoteAppConfig(
            appName = obj.optString("appName", "CineNova").trim().ifBlank { "CineNova" },
            latestVersionCode = resolvedVersionCode,
            latestVersionName = resolvedVersionName,
            forceUpdate = obj.optBoolean("forceUpdate", false),
            updateTitle = obj.optString("updateTitle", "New Update Available").trim()
                .ifBlank { "New Update Available" },
            updateMessage = resolvedUpdateMessage,
            updateUrl = resolvedUpdateUrl,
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
            supportUrl = sanitizeHttpsUrl(obj.optString("supportUrl", "")).ifBlank { DEFAULT_TELEGRAM_URL },
            supportLabel = obj.optString("supportLabel", "Join Telegram Channel").trim()
                .ifBlank { "Join Telegram Channel" },
            sponsorEnabled = obj.optBoolean("sponsorEnabled", false),
            sponsorBadge = obj.optString("sponsorBadge", "SPONSORED").trim().ifBlank { "SPONSORED" },
            sponsorTitle = obj.optString("sponsorTitle", "").trim(),
            sponsorSubtitle = obj.optString("sponsorSubtitle", "").trim(),
            sponsorActionLabel = obj.optString("sponsorActionLabel", "Open").trim().ifBlank { "Open" },
            sponsorUrl = sanitizeHttpsUrl(obj.optString("sponsorUrl", "")),
            pinnedHeroItems = parsePinnedItems(obj.optJSONArray("pinnedHero")),
            featuredShelfTitle = obj.optString("featuredShelfTitle", "Featured Picks").trim()
                .ifBlank { "Featured Picks" },
            pinnedShelfItems = parsePinnedItems(obj.optJSONArray("pinnedShelf")),
            homeLayoutOrder = parseStringList(obj.optJSONArray("homeLayoutOrder"))
                .ifEmpty { RemoteAppConfig.DEFAULT_HOME_LAYOUT_ORDER },
            hiddenHomeSections = parseStringList(obj.optJSONArray("hiddenHomeSections"))
                .map { it.lowercase() }
                .toSet(),
            autoPushEnabled = obj.optBoolean("autoPushEnabled", true),
            autoPushDailyCap = obj.optInt("autoPushDailyCap", 5).coerceIn(0, 50),
            autoPushIntervalMinutes = obj.optInt("autoPushIntervalMinutes", 180).coerceIn(15, 1440),
            autoPushFirstDelayMinutes = obj.optInt("autoPushFirstDelayMinutes", 10).coerceIn(1, 120),
            requireAdminUpdateApproval = obj.optBoolean("requireAdminUpdateApproval", false),
            adultTabEnabled = obj.optBoolean("adultTabEnabled", true),
            adultTabRequirePin = obj.optBoolean("adultTabRequirePin", false),
            categoryTabOrder = parseStringList(obj.optJSONArray("categoryTabOrder")).map { it.lowercase() },
            hiddenCategoryTabs = parseStringList(obj.optJSONArray("hiddenCategoryTabs")).map { it.lowercase() }.toSet(),
            instantPushId = obj.optJSONObject("instantPush")?.optString("id", "")?.trim().orEmpty(),
            instantPushTitle = obj.optJSONObject("instantPush")?.optString("title", "")?.trim().orEmpty(),
            instantPushBody = obj.optJSONObject("instantPush")?.optString("body", "")?.trim().orEmpty(),
            instantPushImageUrl = sanitizeHttpsUrl(obj.optJSONObject("instantPush")?.optString("imageUrl", "").orEmpty()),
            instantPushActionLabel = obj.optJSONObject("instantPush")?.optString("actionLabel", "Watch Now")?.trim().orEmpty().ifBlank { "Watch Now" },
            instantPushActionUrl = sanitizeHttpsUrl(obj.optJSONObject("instantPush")?.optString("actionUrl", "").orEmpty()),
            movieBoxHosts = parseStringList(obj.optJSONObject("hotPatch")?.optJSONArray("movieBoxHosts"))
                .map { sanitizeHttpsUrl(it).trimEnd('/') }
                .filter { it.isNotBlank() },
            movieBoxH5SecHeader = obj.optJSONObject("hotPatch")?.optString("movieBoxH5SecHeader", "").orEmpty(),
            movieBoxThiefHeader = obj.optJSONObject("hotPatch")?.optString("movieBoxThiefHeader", "").orEmpty(),
            hdHub4uDomain = sanitizeHttpsUrl(obj.optJSONObject("hotPatch")?.optString("hdHub4uDomain", "").orEmpty()).trimEnd('/'),
            movieLinkBdDomain = sanitizeHttpsUrl(obj.optJSONObject("hotPatch")?.optString("movieLinkBdDomain", "").orEmpty()).trimEnd('/'),
            myFlixBdDomain = sanitizeHttpsUrl(obj.optJSONObject("hotPatch")?.optString("myFlixBdDomain", "").orEmpty()).trimEnd('/'),
            ffmpegAudioMode = obj.optJSONObject("hotPatch")?.optString("ffmpegAudioMode", "auto")?.trim()?.lowercase().orEmpty().ifBlank { "auto" },
            enableTrailerButton = obj.optJSONObject("hotPatch")?.optBoolean("enableTrailerButton", true) ?: true,
            enableSceneGallery = obj.optJSONObject("hotPatch")?.optBoolean("enableSceneGallery", true) ?: true,
            enableEpisodeBadges = obj.optJSONObject("hotPatch")?.optBoolean("enableEpisodeBadges", true) ?: true,
            patchUrl = sanitizeHttpsUrl(
                obj.optString(if (isTvBuild || needsDualAbiApk) "tvPatchUrl" else "mobilePatchUrl", "")
            ),
            patchFromVersionCode = obj.optInt(
                if (isTvBuild || needsDualAbiApk) "tvPatchFromVersionCode" else "mobilePatchFromVersionCode",
                0
            ),
            patchTargetSha256 = obj.optString(
                if (isTvBuild || needsDualAbiApk) "tvPatchTargetSha256" else "mobilePatchTargetSha256",
                ""
            ).trim(),
            patchSizeBytes = obj.optLong(
                if (isTvBuild || needsDualAbiApk) "tvPatchSizeBytes" else "mobilePatchSizeBytes",
                0L
            )
        )
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun parsePinnedItems(arr: JSONArray?): List<MediaItem> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                if (title.isBlank()) continue
                val id = o.optString("id", "").trim()
                    .ifBlank { "pin_${title.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(24)}_$i" }
                val rawType = o.optString("mediaType", "MOVIE").trim()
                val source = o.optString("source", "moviebox").trim().ifBlank { "moviebox" }
                val genres = parseStringList(o.optJSONArray("genres"))
                add(
                    MediaItem(
                        id = id,
                        title = title,
                        posterUrl = sanitizeHttpsUrl(o.optString("posterUrl", "")),
                        backdropUrl = sanitizeHttpsUrl(o.optString("backdropUrl", "")),
                        mediaType = MediaCategoryType.fromRaw(rawType),
                        source = source,
                        year = o.optString("year", "").trim(),
                        rating = o.optString("rating", "").trim(),
                        languageBadge = o.optString("languageBadge", "").trim(),
                        qualityBadge = o.optString("qualityBadge", "").trim(),
                        genres = genres,
                        country = o.optString("country", "").trim(),
                        detailPath = o.optString("detailPath", "").trim(),
                        description = o.optString("description", "").trim()
                    )
                )
            }
        }
    }

    private suspend fun <T> awaitPlayTask(task: Task<T>): T? =
        suspendCancellableCoroutine { cont ->
            task.addOnCompleteListener { done ->
                if (cont.isActive) {
                    val value = runCatching { if (done.isSuccessful) done.result else null }.getOrNull()
                    cont.resume(value)
                }
            }
        }

    private suspend fun fetchFirebaseRemoteConfig(): FirebaseRemoteConfig? {
        return runCatching {
            val rc = FirebaseRemoteConfig.getInstance()
            val settings = FirebaseRemoteConfigSettings.Builder()
                .setMinimumFetchIntervalInSeconds(300L)
                .build()
            awaitPlayTask(rc.setConfigSettingsAsync(settings))
            awaitPlayTask(rc.fetchAndActivate())
            rc
        }.onFailure {
            Log.w(TAG, "Firebase Remote Config fetch skipped: ${it.message}")
        }.getOrNull()
    }

    private fun overlayFirebaseRemoteConfig(
        base: RemoteAppConfig,
        rc: FirebaseRemoteConfig,
        isTvDevice: Boolean
    ): RemoteAppConfig {
        fun remoteString(key: String): String? = runCatching {
            val v = rc.getValue(key)
            if (v.source == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE) {
                v.asString().trim().takeIf { it.isNotBlank() }
            } else {
                null
            }
        }.getOrNull()

        fun remoteBool(key: String): Boolean? = runCatching {
            val v = rc.getValue(key)
            if (v.source == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE) {
                when (v.asString().trim().lowercase()) {
                    "true", "1" -> true
                    "false", "0" -> false
                    else -> null
                }
            } else {
                null
            }
        }.getOrNull()

        fun remoteInt(key: String): Int? = runCatching {
            val v = rc.getValue(key)
            if (v.source == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE) {
                v.asString().trim().toLongOrNull()?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt()?.takeIf { it > 0 }
            } else {
                null
            }
        }.getOrNull()

        fun remoteNonNegativeInt(key: String): Int? = runCatching {
            val v = rc.getValue(key)
            if (v.source == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE) {
                v.asString().trim().toLongOrNull()?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt()?.takeIf { it >= 0 }
            } else {
                null
            }
        }.getOrNull()

        val remoteSource = remoteString("default_source")?.lowercase()?.takeIf {
            it in setOf("all", "moviebox", "movielinkbd", "hdhub4u")
        }
        val preferDualAbi = isTvDevice || needsDualAbiApk
        val platformCodeKey = if (preferDualAbi) "tv_latest_version_code" else "mobile_latest_version_code"
        val platformNameKey = if (preferDualAbi) "tv_latest_version_name" else "mobile_latest_version_name"
        val platformUrlKey = if (preferDualAbi) "tv_update_url" else "mobile_update_url"

        val remoteLatestCode = remoteInt(platformCodeKey)
            ?: if (preferDualAbi) base.latestVersionCode else (remoteInt("latest_version_code") ?: base.latestVersionCode)
        val remoteLatestName = remoteString(platformNameKey)
            ?: if (preferDualAbi) base.latestVersionName else (remoteString("latest_version_name") ?: base.latestVersionName)
        val remoteUpdateUrl = remoteString(platformUrlKey)?.let(::sanitizeHttpsUrl)?.ifBlank { null }
            ?: remoteString("update_url")?.let(::sanitizeHttpsUrl)?.ifBlank { null }?.takeUnless { candidate ->
                // Never allow an arm64-only Mobile update_url from Firebase RC to overwrite a dual-ABI APK URL
                preferDualAbi && (
                    candidate.contains("-Mobile", ignoreCase = true) ||
                        candidate.contains("CineNova-release.apk", ignoreCase = true) ||
                        (base.updateUrl.contains("-TV", ignoreCase = true) && !candidate.contains("-TV", ignoreCase = true))
                    )
            }

        // Prevent update loops: only allow Firebase RC to bump latestVersionCode above GitHub's live APK version
        // when Firebase RC also provides a direct .apk URL for that version!
        val canBumpFromFirebase = remoteLatestCode > base.latestVersionCode &&
            remoteUpdateUrl != null &&
            remoteUpdateUrl.lowercase().substringBefore("?").endsWith(".apk")
        val finalVersionCode = if (canBumpFromFirebase) remoteLatestCode else base.latestVersionCode
        val finalVersionName = if (canBumpFromFirebase) remoteLatestName else base.latestVersionName
        val finalUpdateUrl = if (canBumpFromFirebase) remoteUpdateUrl else (base.updateUrl.ifBlank { remoteUpdateUrl.orEmpty() })

        return base.copy(
            appName = remoteString("app_name") ?: base.appName,
            latestVersionCode = finalVersionCode,
            latestVersionName = finalVersionName,
            forceUpdate = remoteBool("force_update") ?: base.forceUpdate,
            updateTitle = remoteString("update_title") ?: base.updateTitle,
            updateMessage = remoteString("update_message") ?: base.updateMessage,
            updateUrl = finalUpdateUrl,
            maintenanceMode = remoteBool("maintenance_mode") ?: base.maintenanceMode,
            maintenanceTitle = remoteString("maintenance_title") ?: base.maintenanceTitle,
            maintenanceMessage = remoteString("maintenance_message") ?: base.maintenanceMessage,
            noticeEnabled = remoteBool("notice_enabled") ?: base.noticeEnabled,
            noticeTitle = remoteString("notice_title") ?: base.noticeTitle,
            noticeMessage = remoteString("notice_message") ?: base.noticeMessage,
            noticeActionLabel = remoteString("notice_action_label") ?: base.noticeActionLabel,
            noticeActionUrl = remoteString("notice_action_url")?.let(::sanitizeHttpsUrl)?.ifBlank { null } ?: base.noticeActionUrl,
            defaultSource = remoteSource ?: base.defaultSource,
            supportUrl = remoteString("support_url")?.let(::sanitizeHttpsUrl)?.ifBlank { null } ?: base.supportUrl,
            supportLabel = remoteString("support_label") ?: base.supportLabel,
            sponsorEnabled = remoteBool("sponsor_enabled") ?: base.sponsorEnabled,
            sponsorBadge = remoteString("sponsor_badge") ?: base.sponsorBadge,
            sponsorTitle = remoteString("sponsor_title") ?: base.sponsorTitle,
            sponsorSubtitle = remoteString("sponsor_subtitle") ?: base.sponsorSubtitle,
            sponsorActionLabel = remoteString("sponsor_action_label") ?: base.sponsorActionLabel,
            sponsorUrl = remoteString("sponsor_url")?.let(::sanitizeHttpsUrl)?.ifBlank { null } ?: base.sponsorUrl,
            pinnedHeroItems = remoteString("pinned_hero_json")
                ?.let { raw -> runCatching { parsePinnedItems(JSONArray(raw)) }.getOrNull() }
                ?: base.pinnedHeroItems,
            featuredShelfTitle = remoteString("featured_shelf_title") ?: base.featuredShelfTitle,
            pinnedShelfItems = remoteString("pinned_shelf_json")
                ?.let { raw -> runCatching { parsePinnedItems(JSONArray(raw)) }.getOrNull() }
                ?: base.pinnedShelfItems,
            homeLayoutOrder = remoteString("home_layout_order")
                ?.split(",")?.map { it.trim().lowercase() }?.filter { it.isNotBlank() }
                ?.takeIf { it.isNotEmpty() }
                ?: base.homeLayoutOrder,
            hiddenHomeSections = remoteString("hidden_home_sections")
                ?.split(",")?.map { it.trim().lowercase() }?.filter { it.isNotBlank() }
                ?.toSet()
                ?: base.hiddenHomeSections,
            autoPushEnabled = remoteBool("auto_push_enabled") ?: base.autoPushEnabled,
            autoPushDailyCap = remoteNonNegativeInt("auto_push_daily_cap")?.coerceIn(0, 50)
                ?: base.autoPushDailyCap,
            autoPushIntervalMinutes = remoteInt("auto_push_interval_minutes")?.coerceIn(15, 1440)
                ?: base.autoPushIntervalMinutes,
            autoPushFirstDelayMinutes = remoteInt("auto_push_first_delay_minutes")?.coerceIn(1, 120)
                ?: base.autoPushFirstDelayMinutes
        )
    }

    companion object {
        private const val TAG = "RemoteConfigRepo"
        @Volatile private var cachedConfigEtag: String = ""
        @Volatile private var cachedApiConfig: RemoteAppConfig? = null
        const val DEFAULT_TELEGRAM_URL = "https://t.me/cinenovaofficiall"
        const val DEFAULT_CONFIG_API_URL =
            "https://api.github.com/repos/adriyanmimu-tech/CineNova-Releases/contents/config.json"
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
