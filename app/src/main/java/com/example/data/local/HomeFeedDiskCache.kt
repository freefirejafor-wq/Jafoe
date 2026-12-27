package com.example.data.local

import android.content.Context
import com.example.data.model.ContentSource
import com.example.data.model.HomeFeed
import com.example.data.model.HomeSection
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lightweight on-disk HomeFeed snapshot cache (~80 KB JSON in cacheDir) so Android TV & Mobile
 * paint full movie/series shelves in <0.1s on cold launch while fresh network data loads silently.
 */
object HomeFeedDiskCache {
    private const val MAX_AGE_MS = 6L * 60L * 60L * 1000L // 6 hours
    private val LANG_SANITIZE_REGEX = Regex("[^a-z0-9_-]")

    private fun cacheFile(context: Context, source: ContentSource, lang: String = "en"): File {
        val safeLang = lang.trim().lowercase().replace(LANG_SANITIZE_REGEX, "").ifBlank { "en" }
        return File(context.cacheDir, "cinenova_home_v1_${source.apiValue}_${safeLang}.json")
    }

    fun load(context: Context, source: ContentSource, lang: String = "en"): HomeFeed? = runCatching {
        val file = cacheFile(context, source, lang)
        if (!file.exists() || file.length() < 64L) return null
        val root = JSONObject(file.readText(Charsets.UTF_8))
        val savedAt = root.optLong("savedAt", 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > MAX_AGE_MS) return null
        val banners = parseItems(root.optJSONArray("banners"))
        val trending = parseItems(root.optJSONArray("trending"))
        val upcoming = parseItems(root.optJSONArray("upcoming"))
        val sections = parseSections(root.optJSONArray("sections"))
        if (banners.isEmpty() && sections.isEmpty() && trending.isEmpty()) return null
        HomeFeed(
            banners = banners,
            sections = sections,
            upcomingItems = upcoming,
            trendingItems = trending
        )
    }.getOrNull()

    fun save(context: Context, source: ContentSource, feed: HomeFeed, lang: String = "en") {
        if (feed.banners.isEmpty() && feed.sections.isEmpty() && feed.trendingItems.isEmpty()) return
        runCatching {
            val root = JSONObject().apply {
                put("savedAt", System.currentTimeMillis())
                put("banners", encodeItems(feed.banners.take(10)))
                put("trending", encodeItems(feed.trendingItems.take(24)))
                put("upcoming", encodeItems(feed.upcomingItems.take(12)))
                put("sections", encodeSections(feed.sections.take(14)))
            }
            val file = cacheFile(context, source, lang)
            val tmp = File(context.cacheDir, "${file.name}.${System.nanoTime()}.tmp")
            val jsonStr = root.toString()
            tmp.writeText(jsonStr, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(jsonStr, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun encodeItems(items: List<MediaItem>): JSONArray = JSONArray().apply {
        for (it in items) {
            put(
                JSONObject().apply {
                    put("id", it.id)
                    put("t", it.title)
                    put("p", it.posterUrl)
                    put("b", it.backdropUrl)
                    put("mt", it.mediaType.wireValue)
                    put("s", it.source)
                    put("y", it.year)
                    put("r", it.rating)
                    put("lb", it.languageBadge)
                    put("qb", it.qualityBadge)
                    put("g", it.genres.joinToString(","))
                    put("c", it.country)
                    put("rd", it.releaseDate)
                    put("dp", it.detailPath)
                    put("hr", it.hasResource)
                }
            )
        }
    }

    private fun parseItems(arr: JSONArray?): List<MediaItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<MediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val title = o.optString("t").trim()
            if (id.isBlank() || title.isBlank()) continue
            out.add(
                MediaItem(
                    id = id,
                    title = title,
                    posterUrl = o.optString("p"),
                    backdropUrl = o.optString("b"),
                    mediaType = MediaCategoryType.fromRaw(o.optString("mt")),
                    source = o.optString("s", "moviebox"),
                    year = o.optString("y"),
                    rating = o.optString("r"),
                    languageBadge = o.optString("lb"),
                    qualityBadge = o.optString("qb"),
                    genres = o.optString("g").split(",").map { it.trim() }.filter { it.isNotBlank() },
                    country = o.optString("c"),
                    releaseDate = o.optString("rd"),
                    detailPath = o.optString("dp"),
                    hasResource = o.optBoolean("hr", true)
                )
            )
        }
        return out
    }

    private fun encodeSections(sections: List<HomeSection>): JSONArray = JSONArray().apply {
        for (sec in sections) {
            if (sec.items.isEmpty()) continue
            put(
                JSONObject().apply {
                    put("id", sec.id)
                    put("t", sec.title)
                    put("cp", sec.categoryPath)
                    put("rk", sec.isRanked)
                    put("up", sec.isUpcoming)
                    put("items", encodeItems(sec.items.take(18)))
                }
            )
        }
    }

    private fun parseSections(arr: JSONArray?): List<HomeSection> {
        if (arr == null) return emptyList()
        val out = ArrayList<HomeSection>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val items = parseItems(o.optJSONArray("items"))
            if (items.isEmpty()) continue
            out.add(
                HomeSection(
                    id = o.optString("id"),
                    title = o.optString("t"),
                    items = items,
                    categoryPath = o.optString("cp"),
                    isRanked = o.optBoolean("rk", false),
                    isUpcoming = o.optBoolean("up", false)
                )
            )
        }
        return out
    }
}
