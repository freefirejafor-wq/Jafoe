package com.cinenova.admin.data.network

import com.cinenova.admin.data.model.ServerHealthEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class ServerHealthClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun runChecks(): List<ServerHealthEntry> = withContext(Dispatchers.IO) {
        val targets = listOf(
            "GitHub Raw Config" to GitHubAdminClient.RAW_CONFIG_URL,
            "Official Download Page" to GitHubAdminClient.DOWNLOAD_PAGE_URL,
            "MovieBox Mirror 1" to "https://movieboxhd.net",
            "MovieBox Mirror 2" to "https://moviebox01.com",
            "MovieBox Mirror 3" to "https://themoviebox.xyz",
            "MovieBox API Edge" to "https://h5-api.aoneroom.com"
        )
        coroutineScope {
            targets.map { (label, url) ->
                async { probe(label, url) }
            }.awaitAll()
        }
    }

    private fun probe(label: String, url: String): ServerHealthEntry {
        val start = System.currentTimeMillis()
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "CineNova-Admin/1.0")
                .get()
                .build()
            http.newCall(req).execute().use { res ->
                val elapsed = System.currentTimeMillis() - start
                ServerHealthEntry(
                    label = label,
                    url = url,
                    ok = res.code in 200..399,
                    latencyMs = elapsed,
                    statusCode = res.code
                )
            }
        }.getOrElse { err ->
            ServerHealthEntry(
                label = label,
                url = url,
                ok = false,
                latencyMs = System.currentTimeMillis() - start,
                statusCode = 0,
                error = err.message ?: "Unreachable"
            )
        }
    }
}
