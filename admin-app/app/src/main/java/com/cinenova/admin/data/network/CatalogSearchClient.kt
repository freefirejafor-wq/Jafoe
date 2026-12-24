package com.cinenova.admin.data.network

import com.cinenova.admin.data.model.PinnedMediaItem
import com.cinenova.admin.data.model.PosterFeedCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Multi-domain MovieBox live catalog & search client so the Admin App displays
 * CineNova's real posters and lets admins tap any poster to push or pin it.
 */
class CatalogSearchClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun loadCategoryPosters(category: PosterFeedCategory): List<PinnedMediaItem> =
        search(category.searchSeed, category.subjectType)

    suspend fun search(query: String, subjectType: Int = 0): List<PinnedMediaItem> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isBlank()) return@withContext emptyList()
            val payload = JSONObject().apply {
                put("keyword", clean)
                put("page", 1)
                put("perPage", 24)
                put("subjectType", subjectType)
            }.toString()

            for (host in SEARCH_HOSTS) {
                val results = runCatching {
                    val req = Request.Builder()
                        .url("$host/wefeed-h5-bff/web/subject/search")
                        .header("Accept", "application/json")
                        .header("Content-Type", "application/json")
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0")
                        .header("Referer", "$host/")
                        .post(payload.toRequestBody(JSON_MEDIA))
                        .build()
                    http.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) return@use emptyList()
                        val raw = res.body?.string().orEmpty()
                        if (!raw.startsWith("{")) return@use emptyList()
                        parseSearchItems(JSONObject(raw))
                    }
                }.getOrDefault(emptyList())
                if (results.isNotEmpty()) return@withContext results
            }
            emptyList()
        }

    private fun parseSearchItems(root: JSONObject): List<PinnedMediaItem> {
        val data = root.optJSONObject("data") ?: return emptyList()
        val items = data.optJSONArray("items") ?: return emptyList()
        return buildList {
            for (i in 0 until items.length()) {
                val o = items.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                if (title.isBlank()) continue
                val subjectId = o.optString("subjectId", "").trim()
                    .ifBlank { o.optString("id", "").trim() }
                    .ifBlank { "mb_${i}_${title.hashCode()}" }
                val coverObj = o.optJSONObject("cover")
                val poster = coverObj?.optString("url", "").orEmpty().trim()
                    .ifBlank { o.optString("poster", "").trim() }
                val typeNum = o.optInt("subjectType", 1)
                val genreStr = o.optString("genre", "")
                val genres = genreStr.split(",").map { it.trim() }.filter { it.isNotBlank() }
                val mediaType = when {
                    genres.any { it.contains("anime", true) } -> "ANIME"
                    typeNum == 2 -> "SERIES"
                    else -> "MOVIE"
                }
                val releaseDate = o.optString("releaseDate", "").trim()
                val year = Regex("""\d{4}""").find(releaseDate)?.value.orEmpty()
                val ratingRaw = o.optString("imdbRatingValue", "").trim()
                    .ifBlank { o.optString("rating", "").trim() }
                add(
                    PinnedMediaItem(
                        id = subjectId,
                        title = title,
                        posterUrl = poster,
                        backdropUrl = coverObj?.optString("url", "").orEmpty().trim(),
                        mediaType = mediaType,
                        source = "moviebox",
                        year = year,
                        rating = ratingRaw.take(4),
                        country = o.optString("countryName", "").trim(),
                        detailPath = o.optString("detailPath", "").trim(),
                        description = o.optString("description", "").trim().take(260),
                        genres = genres.take(4)
                    )
                )
            }
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        val SEARCH_HOSTS = listOf(
            "https://movieboxhd.net",
            "https://moviebox01.com",
            "https://themoviebox.xyz",
            "https://h5-api.aoneroom.com"
        )
    }
}
