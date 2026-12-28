package com.example.data.remote

import com.example.data.local.formatBytesDisplay
import com.example.data.model.StreamOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class StreamSizeInfo(
    val bytes: Long = -1L,
    val label: String = "",
    val isEstimate: Boolean = false,
    val isEncrypted: Boolean = false,
    val isUnavailable: Boolean = false
)

data class HlsMediaPlan(
    val mediaPlaylistUrl: String,
    val initMapUrl: String? = null,
    val segmentUrls: List<String> = emptyList(),
    val totalDurationSec: Double = 0.0,
    val bandwidthBps: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val isFmp4: Boolean = false,
    val isEncrypted: Boolean = false,
    val audioPlaylistUrl: String? = null,
    val sampledBytes: Long = -1L
) {
    val estimatedBytes: Long
        get() = when {
            sampledBytes > 0L -> sampledBytes
            totalDurationSec > 0.0 && bandwidthBps > 0L -> ((totalDurationSec * bandwidthBps) / 8.0).toLong()
            else -> -1L
        }
}

/**
 * Probes REAL file sizes from upstream CDN servers (HTTP HEAD / Range bytes=0-0 Content-Range)
 * and parses real HLS master/media playlists for both honest size estimates and offline downloading.
 * Zero fake/hardcoded file sizes are ever fabricated.
 */
object StreamSizeProbe {

    private const val CACHE_TTL_MS = 10L * 60L * 1000L
    private const val MAX_CACHE_ENTRIES = 250
    private val cache = ConcurrentHashMap<String, Pair<StreamSizeInfo, Long>>()
    private val contentRangeTotalRegex = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE)
    private val extInfRegex = Regex("""#EXTINF:\s*([0-9.]+)""")
    private val averageBandwidthRegex = Regex("""AVERAGE-BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
    private val bandwidthRegex = Regex("""(?:^|,)BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
    private val resolutionRegex = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
    private val mapUriRegex = Regex("""URI="([^"]+)"""")
    private val audioGroupRegex = Regex("""AUDIO="([^"]+)"""", RegexOption.IGNORE_CASE)
    private val groupIdRegex = Regex("""GROUP-ID="([^"]+)"""", RegexOption.IGNORE_CASE)

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
            .dns(CineNovaNetworkEngine.dohDns)
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    // Chrome TLS 1.2 + HTTP/1.1 client for Hakuna/Aoneroom CDNs so HEAD/Range probes never hit HTTP 426
    private val hakunaProbeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
            .dns(MovieBoxDirectClient.TENGINE_CDN_DNS)
            .connectionSpecs(
                listOf(
                    com.example.ui.components.chromeTls12Spec,
                    okhttp3.ConnectionSpec.MODERN_TLS,
                    okhttp3.ConnectionSpec.CLEARTEXT
                )
            )
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private fun clientForUrl(url: String): OkHttpClient {
        val isHakuna = url.contains(".hakunaymatata.com", ignoreCase = true) ||
            url.contains(".aoneroom.com", ignoreCase = true)
        return if (isHakuna) hakunaProbeClient else probeClient
    }

    fun isHlsStream(stream: StreamOption): Boolean {
        val url = stream.url.trim().lowercase()
        val fmt = stream.format.trim().lowercase()
        return fmt == "hls" ||
            url.contains(".m3u8") ||
            url.contains("/master.m3u8") ||
            url.contains("playlist.m3u8")
    }

    fun isDashStream(stream: StreamOption): Boolean {
        val url = stream.url.trim().lowercase()
        val fmt = stream.format.trim().lowercase()
        return fmt == "dash" || url.contains(".mpd")
    }

    fun parseSizeTextToBytes(raw: String): Long {
        if (raw.isBlank()) return -1L
        val m = Regex("""(\d+(?:\.\d+)?)\s*(GB|MB|KB)""", RegexOption.IGNORE_CASE).find(raw) ?: return -1L
        val num = m.groupValues[1].toDoubleOrNull() ?: return -1L
        return when (m.groupValues[2].uppercase()) {
            "GB" -> (num * 1024.0 * 1024.0 * 1024.0).toLong()
            "MB" -> (num * 1024.0 * 1024.0).toLong()
            "KB" -> (num * 1024.0).toLong()
            else -> -1L
        }
    }

    fun buildRequest(url: String, headers: Map<String, String>, method: String = "GET", rangeHeader: String? = null): Request {
        val isHakunaCdn = url.contains(".hakunaymatata.com", ignoreCase = true) ||
            url.contains(".aoneroom.com", ignoreCase = true)
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", headers["User-Agent"] ?: MovieBoxDirectClient.CHROME_USER_AGENT)
            .header("Accept", "*/*")

        if (isHakunaCdn) {
            MovieBoxDirectClient.CHROME_VIDEO_HEADERS.forEach { (k, v) ->
                builder.header(k, v)
            }
            val ref = headers["Referer"].orEmpty().takeIf {
                it.isNotBlank() && !it.contains("aoneroom.com", ignoreCase = true)
            } ?: MovieBoxDirectClient.DEFAULT_REFERER
            builder.header("Referer", ref)
        } else {
            headers["Referer"]?.takeIf { it.isNotBlank() }?.let { ref ->
                builder.header("Referer", ref)
            }
        }

        headers.forEach { (k, v) ->
            if (!k.equals("User-Agent", ignoreCase = true) &&
                !k.equals("Referer", ignoreCase = true) &&
                !k.equals("Origin", ignoreCase = true) &&
                v.isNotBlank()
            ) {
                builder.header(k, v)
            }
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        return when (method.uppercase()) {
            "HEAD" -> builder.head().build()
            else -> builder.get().build()
        }
    }

    suspend fun probeStreamSize(stream: StreamOption): StreamSizeInfo = withContext(Dispatchers.IO) {
        val cleanUrl = stream.url.trim()
        if (!cleanUrl.startsWith("http", ignoreCase = true)) {
            return@withContext StreamSizeInfo(isUnavailable = true, label = "Unavailable")
        }
        val cacheKey = "${stream.format}|$cleanUrl"
        val now = System.currentTimeMillis()
        cache[cacheKey]?.takeIf { now < it.second }?.let { return@withContext it.first }

        val info = if (isHlsStream(stream)) {
            probeHlsSize(stream)
        } else if (isDashStream(stream)) {
            StreamSizeInfo(isUnavailable = true, label = "DASH stream")
        } else {
            probeDirectFileSize(stream)
        }

        if (!info.isUnavailable || stream.sizeText.isBlank()) {
            putCache(cacheKey, info, now + CACHE_TTL_MS)
        }
        info
    }

    private fun putCache(key: String, info: StreamSizeInfo, expiresAtMs: Long) {
        if (cache.size >= MAX_CACHE_ENTRIES) {
            val now = System.currentTimeMillis()
            cache.entries.removeIf { it.value.second <= now }
            if (cache.size >= MAX_CACHE_ENTRIES) {
                val dropKeys = cache.entries
                    .sortedBy { it.value.second }
                    .take((cache.size - MAX_CACHE_ENTRIES) + 32)
                    .map { it.key }
                dropKeys.forEach { cache.remove(it) }
            }
        }
        cache[key] = info to expiresAtMs
    }

    private fun probeDirectFileSize(stream: StreamOption): StreamSizeInfo {
        val http = clientForUrl(stream.url)
        // 1) Try HTTP HEAD
        val headBytes = runCatching {
            val req = buildRequest(stream.url, stream.headers, method = "HEAD")
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use -1L
                val cType = res.header("Content-Type").orEmpty().lowercase()
                if (cType.contains("mpegurl") || cType.contains("text/html")) return@use -1L
                res.header("Content-Length")?.toLongOrNull()?.takeIf { it > 10_240L } ?: -1L
            }
        }.getOrDefault(-1L)

        if (headBytes > 10_240L) {
            return StreamSizeInfo(bytes = headBytes, label = formatBytesDisplay(headBytes), isEstimate = false)
        }

        // 2) Fallback: GET Range bytes=0-0 and inspect Content-Range total length
        val rangeBytes = runCatching {
            val req = buildRequest(stream.url, stream.headers, method = "GET", rangeHeader = "bytes=0-0")
            http.newCall(req).execute().use { res ->
                val cType = res.header("Content-Type").orEmpty().lowercase()
                if (cType.contains("mpegurl") || cType.contains("text/html")) return@use -1L
                val cr = res.header("Content-Range").orEmpty()
                val totalFromRange = contentRangeTotalRegex.find(cr)?.groupValues?.getOrNull(1)?.toLongOrNull()
                if (totalFromRange != null && totalFromRange > 10_240L) {
                    return@use totalFromRange
                }
                if (res.code == 200) {
                    res.header("Content-Length")?.toLongOrNull()?.takeIf { it > 10_240L } ?: -1L
                } else {
                    -1L
                }
            }
        }.getOrDefault(-1L)

        if (rangeBytes > 10_240L) {
            return StreamSizeInfo(bytes = rangeBytes, label = formatBytesDisplay(rangeBytes), isEstimate = false)
        }

        // 3) Fall back ONLY to upstream-provided real sizeText if server blocked HEAD/Range
        val upstreamBytes = parseSizeTextToBytes(stream.sizeText)
        return if (upstreamBytes > 0L) {
            StreamSizeInfo(bytes = upstreamBytes, label = stream.sizeText.trim(), isEstimate = false)
        } else {
            StreamSizeInfo(isUnavailable = true, label = "Size unavailable")
        }
    }

    private fun probeHlsSize(stream: StreamOption): StreamSizeInfo {
        val targetHeight = Regex("(\\d{3,4})").find(stream.quality)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1080
        val http = clientForUrl(stream.url)
        val plan = runCatching {
            resolveHlsMediaPlan(
                masterOrMediaUrl = stream.url,
                headers = stream.headers,
                preferredHeight = targetHeight,
                client = http
            )
        }.getOrNull() ?: return StreamSizeInfo(isUnavailable = true, label = "HLS stream")

        if (plan.isEncrypted) {
            return StreamSizeInfo(isEncrypted = true, label = "Protected stream")
        }
        // Sample real segment bytes via HTTP HEAD so displayed MB matches the true file size
        // instead of peak-BANDWIDTH overestimates.
        val sampledVideoBytes = sampleHlsSegmentsBytes(plan.segmentUrls, stream.headers, http)
        val sampledAudioBytes = if (!plan.audioPlaylistUrl.isNullOrBlank() && sampledVideoBytes > 0L) {
            runCatching {
                val aPlan = resolveHlsMediaPlan(plan.audioPlaylistUrl, stream.headers, preferredHeight = 0, client = http)
                if (aPlan != null && aPlan.segmentUrls.isNotEmpty()) {
                    sampleHlsSegmentsBytes(aPlan.segmentUrls, stream.headers, http)
                } else -1L
            }.getOrDefault(-1L)
        } else {
            -1L
        }
        if (sampledVideoBytes > 10_240L) {
            val totalSampled = sampledVideoBytes + sampledAudioBytes.coerceAtLeast(0L)
            return StreamSizeInfo(bytes = totalSampled, label = "~${formatBytesDisplay(totalSampled)}", isEstimate = true)
        }
        val est = plan.estimatedBytes
        if (est > 1024L) {
            return StreamSizeInfo(bytes = est, label = "~${formatBytesDisplay(est)}", isEstimate = true)
        }
        return StreamSizeInfo(isUnavailable = true, label = "Size unavailable")
    }

    private fun sampleHlsSegmentsBytes(
        segmentUrls: List<String>,
        headers: Map<String, String>,
        client: OkHttpClient
    ): Long {
        if (segmentUrls.isEmpty()) return -1L
        val count = segmentUrls.size
        val sampleIndices = when {
            count <= 3 -> (0 until count).toList()
            else -> listOf(count / 4, count / 2, (count * 3) / 4).distinct()
        }
        var sumBytes = 0L
        var hits = 0
        for (idx in sampleIndices) {
            val segUrl = segmentUrls[idx]
            val len = runCatching {
                val req = buildRequest(segUrl, headers, method = "HEAD")
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use -1L
                    res.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
                }
            }.getOrDefault(-1L)
            if (len > 0L) {
                sumBytes += len
                hits++
            }
        }
        if (hits == 0) return -1L
        val avg = sumBytes.toDouble() / hits.toDouble()
        return (avg * count.toDouble()).toLong()
    }

    /**
     * Resolves an HLS master playlist (or direct media playlist) into an ordered segment download plan.
     * Supports both MPEG-TS (.ts) and fragmented MP4 (EXT-X-MAP). Rejects encrypted playlists honestly.
     */
    fun resolveHlsMediaPlan(
        masterOrMediaUrl: String,
        headers: Map<String, String>,
        preferredHeight: Int = 1080,
        client: OkHttpClient = probeClient
    ): HlsMediaPlan? {
        val firstBody = fetchText(masterOrMediaUrl, headers, client) ?: return null
        if (!firstBody.contains("#EXTM3U")) return null

        if (firstBody.contains("#EXT-X-STREAM-INF")) {
            data class Variant(val url: String, val bandwidth: Long, val width: Int, val height: Int, val audioGroup: String? = null)
            data class AudioTrack(val groupId: String, val url: String, val isDefault: Boolean)
            val variants = mutableListOf<Variant>()
            val audioTracks = mutableListOf<AudioTrack>()
            val lines = firstBody.lines()
            var i = 0
            while (i < lines.size) {
                val line = lines[i].trim()
                if (line.startsWith("#EXT-X-MEDIA", ignoreCase = true) &&
                    line.contains("TYPE=AUDIO", ignoreCase = true)
                ) {
                    val uri = mapUriRegex.find(line)?.groupValues?.getOrNull(1)
                    if (!uri.isNullOrBlank()) {
                        val resolvedAudio = resolveUrl(masterOrMediaUrl, uri)
                        if (resolvedAudio.startsWith("http", ignoreCase = true)) {
                            val groupId = groupIdRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
                            val isDef = line.contains("DEFAULT=YES", ignoreCase = true) ||
                                line.contains("AUTOSELECT=YES", ignoreCase = true)
                            audioTracks.add(AudioTrack(groupId, resolvedAudio, isDef))
                        }
                    }
                    i++
                    continue
                }
                if (line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true)) {
                    val avgBw = averageBandwidthRegex.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val peakBw = bandwidthRegex.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                    val bw = if (avgBw > 0L) avgBw else peakBw
                    val res = resolutionRegex.find(line)
                    val w = res?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val h = res?.groupValues?.getOrNull(2)?.toIntOrNull() ?: 0
                    val audioGroup = audioGroupRegex.find(line)?.groupValues?.getOrNull(1)
                    var j = i + 1
                    while (j < lines.size && (lines[j].isBlank() || lines[j].trim().startsWith("#"))) {
                        j++
                    }
                    if (j < lines.size) {
                        val resolved = resolveUrl(masterOrMediaUrl, lines[j].trim())
                        if (resolved.startsWith("http", ignoreCase = true)) {
                            variants.add(Variant(resolved, bw, w, h, audioGroup))
                        }
                    }
                    i = j
                }
                i++
            }
            if (variants.isEmpty()) return null

            // Prefer closest variant at or below preferredHeight (for 1080p picks true 1080p, never 240p)
            val chosen = variants.filter { it.height in 1..preferredHeight }
                .maxWithOrNull(compareBy<Variant> { it.height }.thenBy { it.bandwidth })
                ?: variants.maxWithOrNull(compareBy<Variant> { it.height }.thenBy { it.bandwidth })
                ?: variants.first()

            val chosenAudioUrl = audioTracks.firstOrNull {
                !chosen.audioGroup.isNullOrBlank() && it.groupId == chosen.audioGroup && it.isDefault
            }?.url
                ?: audioTracks.firstOrNull {
                    !chosen.audioGroup.isNullOrBlank() && it.groupId == chosen.audioGroup
                }?.url
                ?: audioTracks.firstOrNull { it.isDefault }?.url
                ?: audioTracks.firstOrNull()?.url

            val mediaBody = fetchText(chosen.url, headers, client) ?: return null
            return parseMediaPlaylist(
                mediaPlaylistUrl = chosen.url,
                body = mediaBody,
                bandwidthBps = chosen.bandwidth,
                width = chosen.width,
                height = chosen.height,
                audioPlaylistUrl = chosenAudioUrl
            )
        }

        return parseMediaPlaylist(
            mediaPlaylistUrl = masterOrMediaUrl,
            body = firstBody,
            bandwidthBps = 0L,
            width = 0,
            height = preferredHeight,
            audioPlaylistUrl = null
        )
    }

    private fun parseMediaPlaylist(
        mediaPlaylistUrl: String,
        body: String,
        bandwidthBps: Long,
        width: Int,
        height: Int,
        audioPlaylistUrl: String? = null
    ): HlsMediaPlan? {
        if (!body.contains("#EXTM3U")) return null
        val isEncrypted = body.lineSequence().any { line ->
            val t = line.trim()
            t.startsWith("#EXT-X-KEY", ignoreCase = true) && !t.contains("METHOD=NONE", ignoreCase = true)
        }
        var initMapUrl: String? = null
        val segments = mutableListOf<String>()
        var totalDuration = 0.0
        var lastInf = 0.0

        for (rawLine in body.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-MAP", ignoreCase = true)) {
                val uri = mapUriRegex.find(line)?.groupValues?.getOrNull(1)
                if (!uri.isNullOrBlank()) {
                    initMapUrl = resolveUrl(mediaPlaylistUrl, uri)
                }
                continue
            }
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                lastInf = extInfRegex.find(line)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
                continue
            }
            if (line.startsWith("#")) continue
            val segUrl = resolveUrl(mediaPlaylistUrl, line)
            if (segUrl.startsWith("http", ignoreCase = true)) {
                segments.add(segUrl)
                totalDuration += lastInf
                lastInf = 0.0
            }
        }
        if (segments.isEmpty() && !isEncrypted) return null
        return HlsMediaPlan(
            mediaPlaylistUrl = mediaPlaylistUrl,
            initMapUrl = initMapUrl,
            segmentUrls = segments,
            totalDurationSec = totalDuration,
            bandwidthBps = bandwidthBps,
            width = width,
            height = height,
            isFmp4 = initMapUrl != null,
            isEncrypted = isEncrypted,
            audioPlaylistUrl = audioPlaylistUrl
        )
    }

    private fun fetchText(url: String, headers: Map<String, String>, client: OkHttpClient): String? {
        return runCatching {
            val req = buildRequest(url, headers, method = "GET")
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                res.body?.string()
            }
        }.getOrNull()
    }

    private fun resolveUrl(baseUrl: String, candidate: String): String {
        val c = candidate.trim()
        if (c.startsWith("http://", ignoreCase = true) || c.startsWith("https://", ignoreCase = true)) {
            return c
        }
        val base = baseUrl.toHttpUrlOrNull() ?: return c
        return base.resolve(c)?.toString() ?: c
    }
}
