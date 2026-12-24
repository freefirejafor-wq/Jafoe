package com.cinenova.admin.data.network

import android.content.Context
import android.util.Base64
import com.cinenova.admin.data.model.AdminConfig
import com.cinenova.admin.data.model.GitHubCommitInfo
import com.cinenova.admin.data.model.GitHubReleaseAsset
import com.cinenova.admin.data.model.GitHubReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class ConfigFetchPayload(
    val config: AdminConfig,
    val rawBaseJson: JSONObject,
    val sha: String
)

class GitHubAdminClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val downloadHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun verifyWriteAccess(token: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = apiRequest(token, "/repos/$RELEASE_REPO").get().build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val msg = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
                    throw IllegalStateException(msg.ifBlank { "GitHub HTTP ${res.code}" })
                }
                val json = JSONObject(body)
                val canPush = json.optJSONObject("permissions")?.optBoolean("push", false) ?: false
                if (!canPush) {
                    throw IllegalStateException("This token does not have write (push) permission on $RELEASE_REPO.")
                }
                json.optString("full_name", RELEASE_REPO)
            }
        }
    }

    suspend fun fetchConfig(token: String): Result<ConfigFetchPayload> = withContext(Dispatchers.IO) {
        runCatching {
            val req = apiRequest(token, "/repos/$RELEASE_REPO/contents/config.json").get().build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw IllegalStateException("Failed to fetch config.json (HTTP ${res.code})")
                }
                val meta = JSONObject(body)
                val sha = meta.optString("sha", "")
                val b64 = meta.optString("content", "").replace("\n", "").replace("\r", "").trim()
                val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                val rawObj = JSONObject(decoded)
                ConfigFetchPayload(
                    config = AdminConfig.fromJson(rawObj),
                    rawBaseJson = rawObj,
                    sha = sha
                )
            }
        }
    }

    suspend fun publishConfig(
        token: String,
        updated: AdminConfig,
        commitMessage: String = "CineNova Admin App update"
    ): Result<ConfigFetchPayload> = withContext(Dispatchers.IO) {
        runCatching {
            // Re-fetch latest SHA & base JSON so we never clobber CI release metadata
            val latest = fetchConfig(token).getOrThrow()
            val merged = updated.toMergedJsonObject(latest.rawBaseJson)
            val pretty = merged.toString(2) + "\n"
            val encoded = Base64.encodeToString(pretty.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

            val payload = JSONObject().apply {
                put("message", commitMessage)
                put("content", encoded)
                put("sha", latest.sha)
                put("branch", "main")
            }

            val req = apiRequest(token, "/repos/$RELEASE_REPO/contents/config.json")
                .put(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val msg = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
                    throw IllegalStateException(msg.ifBlank { "Publish failed (HTTP ${res.code})" })
                }
                val newSha = runCatching {
                    JSONObject(body).optJSONObject("content")?.optString("sha").orEmpty()
                }.getOrDefault(latest.sha)
                ConfigFetchPayload(
                    config = AdminConfig.fromJson(merged),
                    rawBaseJson = merged,
                    sha = newSha
                )
            }
        }
    }

    suspend fun fetchReleases(token: String): Result<List<GitHubReleaseInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = apiRequest(token, "/repos/$RELEASE_REPO/releases?per_page=15").get().build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    throw IllegalStateException("Releases HTTP ${res.code}")
                }
                val arr = JSONArray(body)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val assetsArr = o.optJSONArray("assets") ?: JSONArray()
                        val assets = buildList {
                            for (j in 0 until assetsArr.length()) {
                                val a = assetsArr.optJSONObject(j) ?: continue
                                add(
                                    GitHubReleaseAsset(
                                        name = a.optString("name", ""),
                                        downloadUrl = a.optString("browser_download_url", ""),
                                        sizeBytes = a.optLong("size", 0L),
                                        downloadCount = a.optInt("download_count", 0)
                                    )
                                )
                            }
                        }
                        add(
                            GitHubReleaseInfo(
                                tagName = o.optString("tag_name", ""),
                                name = o.optString("name", ""),
                                body = o.optString("body", ""),
                                isPrerelease = o.optBoolean("prerelease", false),
                                publishedAt = o.optString("published_at", ""),
                                assets = assets
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun fetchRecentCommits(token: String): Result<List<GitHubCommitInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = apiRequest(token, "/repos/$RELEASE_REPO/commits?path=config.json&per_page=10").get().build()
            http.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@use emptyList()
                val arr = JSONArray(body)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val commit = o.optJSONObject("commit")
                        val msg = commit?.optString("message", "Config update").orEmpty().lineSequence().firstOrNull().orEmpty()
                        val date = commit?.optJSONObject("author")?.optString("date", "").orEmpty()
                        add(
                            GitHubCommitInfo(
                                sha = o.optString("sha", "").take(7),
                                message = msg,
                                date = date
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun downloadApkForTesting(
        context: Context,
        url: String,
        fileName: String,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "staged_apks").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "test_update.apk" }
            val target = File(dir, safeName)
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "CineNova-Admin/1.0")
                .get()
                .build()
            downloadHttp.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw IllegalStateException("APK download failed (HTTP ${res.code})")
                val body = res.body ?: throw IllegalStateException("Empty APK response")
                val total = body.contentLength()
                var readTotal = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(target).use { out ->
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                            readTotal += r
                            if (total > 0L) {
                                onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
            onProgress(1f)
            target
        }
    }

    private fun apiRequest(token: String, path: String): Request.Builder =
        Request.Builder()
            .url("https://api.github.com$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "CineNova-Admin/1.0")

    companion object {
        const val RELEASE_REPO = "adriyanmimu-tech/CineNova-Releases"
        const val DOWNLOAD_PAGE_URL = "https://adriyanmimu-tech.github.io/CineNova-Releases/"
        const val RAW_CONFIG_URL = "https://raw.githubusercontent.com/$RELEASE_REPO/main/config.json"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
