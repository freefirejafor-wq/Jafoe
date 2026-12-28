package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.File
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.example.R
import com.example.data.local.BackgroundPlaybackService
import com.example.data.model.CaptionTrack
import com.example.data.model.DubOption
import com.example.data.model.StreamOption
import com.example.data.remote.BanglaSubtitleEngine
import com.example.data.remote.CineNovaNetworkEngine
import com.example.data.remote.CinePulseApiClient
import com.example.data.remote.FastLoadCache
import com.example.data.remote.MovieBoxDirectClient
import com.example.data.remote.ServerHealthScorer
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassPillSurface
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CipherSuite
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.TlsVersion
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val PLAYER_TAG = "CinePulsePlayer"

// Remembers the last proven-working CDN transport so subsequent videos connect immediately on attempt #1
@Volatile
private var lastWorkingHakunaEngine: TransportEngine? = null

@OptIn(UnstableApi::class)
private object Media3PlaybackCache {
    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache? {
        cache?.let { return it }
        return synchronized(this) {
            cache?.let { return@synchronized it }
            runCatching {
                SimpleCache(
                    File(context.applicationContext.cacheDir, "cinedor_media_cache"),
                    LeastRecentlyUsedCacheEvictor(64L * 1024L * 1024L),
                    StandaloneDatabaseProvider(context.applicationContext)
                )
            }.getOrNull()?.also { cache = it }
        }
    }
}

object PipPlaybackBridge {
    @Volatile var onTogglePlayPause: (() -> Unit)? = null
    @Volatile var onSeekBy: ((Long) -> Unit)? = null
    @Volatile var onSeekTo: ((Long) -> Unit)? = null
    @Volatile var onNextEpisode: (() -> Unit)? = null
    @Volatile var onPlaybackStateChanged: ((Boolean) -> Unit)? = null
    @Volatile var onStopBackgroundPlayback: (() -> Unit)? = null
    @Volatile var onPauseForDownload: (() -> Unit)? = null
}

/**
 * Chrome-like TLS 1.2 cipher suite specification that avoids Android Conscrypt's default
 * TLS 1.3 + OkHttp JA3/HTTP2 fingerprint rejected with HTTP 426 on EdgeNext (enacdn.net) POPs.
 */
internal val chromeTls12Spec: ConnectionSpec by lazy {
    ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
        .tlsVersions(TlsVersion.TLS_1_2)
        .cipherSuites(
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384,
            CipherSuite.TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256
        )
        .build()
}

@Volatile
internal var lastCdnErrorDiagnostic: String = ""

/**
 * Matches real Chrome <video> GET behavior on media CDNs:
 * - Always sends Range: bytes=0- when missing (ExoPlayer omits Range at position=0)
 * - Uses Chrome's Accept-Encoding: identity;q=1, *;q=0 instead of bare identity
 * - Strips unsolicited Origin header on video CDNs
 * - Captures exact CDN Server/Upgrade/Via headers on 4xx/5xx responses for clear diagnostics
 */
private val chromeVideoNetworkInterceptor = Interceptor { chain ->
    val original = chain.request()
    val host = original.url.host.lowercase()
    val isMediaCdn = host.contains("hakunaymatata.com") || host.contains("aoneroom.com")
    val builder = original.newBuilder()
    if (isMediaCdn) {
        if (original.header("Range") == null) {
            builder.header("Range", "bytes=0-")
        }
        builder.header("Accept-Encoding", "identity;q=1, *;q=0")
        builder.removeHeader("Origin")
    }
    val response = chain.proceed(builder.build())
    if (response.code >= 400) {
        val srv = response.header("Server").orEmpty().ifBlank { "unknown" }
        val upg = response.header("Upgrade").orEmpty()
        val via = response.header("Via").orEmpty()
        val snippet = runCatching {
            response.peekBody(256).string().replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim().take(90)
        }.getOrDefault("")
        val diag = buildString {
            append("HTTP ${response.code} ($host • Server: $srv")
            if (upg.isNotBlank()) append(" • Upgrade: $upg")
            if (via.isNotBlank()) append(" • Via: $via")
            append(")")
            if (snippet.isNotBlank()) append(" — $snippet")
        }
        lastCdnErrorDiagnostic = diag
        Log.w(PLAYER_TAG, "CDN error diagnostic: $diag")
    }
    response
}

private fun buildMediaOkHttpClient(
    dns: Dns,
    protocols: List<Protocol>,
    useChromeTls12: Boolean
): OkHttpClient {
    return directFastOkHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .protocols(protocols)
        .apply {
            if (useChromeTls12) {
                connectionSpecs(listOf(chromeTls12Spec, ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
            }
        }
        .dns(dns)
        .addNetworkInterceptor(chromeVideoNetworkInterceptor)
        .build()
}

// Primary streaming OkHttp client: Chrome TLS 1.2 + HTTP/1.1 + Chrome <video> Range interceptor
internal val sharedMediaOkHttpClient: OkHttpClient by lazy {
    buildMediaOkHttpClient(
        dns = MovieBoxDirectClient.TENGINE_CDN_DNS,
        protocols = listOf(Protocol.HTTP_1_1),
        useChromeTls12 = true
    )
}

// Global EdgeNext POP failover OkHttp client (SG / US / BD / JP POPs with Chrome TLS 1.2 + HTTP/1.1)
internal val edgePopMediaOkHttpClient: OkHttpClient by lazy {
    buildMediaOkHttpClient(
        dns = MovieBoxDirectClient.EDGE_POP_FALLBACK_DNS,
        protocols = listOf(Protocol.HTTP_1_1),
        useChromeTls12 = true
    )
}

// HTTP/2 fallback OkHttp client for servers that prefer H2
internal val h2MediaOkHttpClient: OkHttpClient by lazy {
    buildMediaOkHttpClient(
        dns = MovieBoxDirectClient.TENGINE_CDN_DNS,
        protocols = listOf(Protocol.HTTP_2, Protocol.HTTP_1_1),
        useChromeTls12 = true
    )
}

// Clean high-throughput client for non-Hakuna direct 4K/MKV/R2/FSL/PixelDrain streams (no Range/Accept-Encoding rewrite)
internal val directFastOkHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectionPool(CineNovaNetworkEngine.sharedConnectionPool)
        .dns(CineNovaNetworkEngine.dohDns)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .build()
}

private enum class TransportEngine {
    LOCAL_FILE,
    OKHTTP_CHROME_H1,
    NATIVE_HTTP_URL_CONN,
    OKHTTP_EDGE_POP_H1,
    OKHTTP_H2,
    CHROMIUM_WEBVIEW,
    YOUTUBE_EMBED
}

private data class PlaybackProfile(
    val name: String,
    val url: String,
    val referer: String?,
    val userAgent: String,
    val engine: TransportEngine
)

private fun isBlockedCdnReferer(ref: String?): Boolean {
    if (ref.isNullOrBlank()) return false
    return ref.contains("fmoviesunblocked", ignoreCase = true) ||
        ref.contains("aoneroom.com", ignoreCase = true) ||
        ref.contains("moviebox.ph", ignoreCase = true) ||
        ref.contains("movie-box.co", ignoreCase = true)
}

/**
 * Identifies MKV or large direct-download mirror streams (HDHub4u / R2 / FSL / Workers / PixelDrain / HubCDN)
 * that need direct HTTP Range seeking (bypassing the 120MB disk cache) and must NOT be routed into
 * Chromium WebView HTML5 <video> (which cannot decode MKV or raw mirror links and throws media_err_4).
 */
private fun isMkvOrDirectMirrorStream(url: String, format: String, streamId: String = ""): Boolean {
    val lowerUrl = url.lowercase()
    val pathLower = lowerUrl.substringBefore('?')
    return format.equals("MKV", ignoreCase = true) ||
        streamId.startsWith("hd4u_", ignoreCase = true) ||
        pathLower.endsWith(".mkv") ||
        lowerUrl.contains(".mkv") ||
        pathLower.endsWith(".webm") ||
        lowerUrl.contains("r2.cloudflarestorage.com") ||
        lowerUrl.contains("fsl-lover") ||
        lowerUrl.contains("fsl.gigabytes") ||
        lowerUrl.contains("fsl.") ||
        lowerUrl.contains("workers.dev") ||
        lowerUrl.contains("pixeldrain") ||
        lowerUrl.contains("hubcdn")
}

private fun buildPlaybackProfiles(stream: StreamOption, isTvDevice: Boolean = false): List<PlaybackProfile> {
    val trimmedUrl = stream.url.trim()
    if (stream.format.equals("YOUTUBE", ignoreCase = true) ||
        trimmedUrl.contains("youtube.com/embed/", ignoreCase = true) ||
        trimmedUrl.contains("youtube-nocookie.com/embed/", ignoreCase = true)
    ) {
        return listOf(
            PlaybackProfile(
                name = "YouTube Official",
                url = trimmedUrl,
                referer = "https://www.youtube.com/",
                userAgent = MovieBoxDirectClient.CHROME_USER_AGENT,
                engine = TransportEngine.YOUTUBE_EMBED
            )
        )
    }
    if (trimmedUrl.startsWith("file://", ignoreCase = true) ||
        trimmedUrl.startsWith("content://", ignoreCase = true) ||
        trimmedUrl.startsWith("/")
    ) {
        val fileUri = if (trimmedUrl.startsWith("/")) Uri.fromFile(File(trimmedUrl)).toString() else trimmedUrl
        return listOf(
            PlaybackProfile(
                name = "Offline",
                url = fileUri,
                referer = null,
                userAgent = MovieBoxDirectClient.CHROME_USER_AGENT,
                engine = TransportEngine.LOCAL_FILE
            )
        )
    }

    val ua = stream.headers["User-Agent"] ?: MovieBoxDirectClient.CHROME_USER_AGENT
    val isHakunaCdn = stream.url.contains(".hakunaymatata.com", ignoreCase = true) ||
        stream.url.contains(".aoneroom.com", ignoreCase = true)
    val explicitReferer = stream.headers["Referer"]?.let { ref ->
        if (isHakunaCdn && isBlockedCdnReferer(ref)) null else ref
    }
    // Only inject MovieBox's movie-box.co Referer on MovieBox/Hakuna CDNs — NEVER corrupt MovieLinkBD streams!
    val primaryRef = if (isHakunaCdn) {
        explicitReferer ?: MovieBoxDirectClient.DEFAULT_REFERER
    } else {
        explicitReferer
    }
    val secondaryRef = if (isHakunaCdn) {
        MovieBoxDirectClient.WHITELISTED_STREAM_REFERERS
            .firstOrNull { !it.equals(primaryRef, ignoreCase = true) }
            ?: MovieBoxDirectClient.DEFAULT_REFERER
    } else {
        explicitReferer
    }
    val isLiveOrAdaptive = stream.format.equals("HLS", ignoreCase = true) ||
        stream.format.equals("DASH", ignoreCase = true) ||
        stream.format.equals("LIVE", ignoreCase = true) ||
        stream.url.contains(".m3u8", ignoreCase = true) ||
        stream.url.contains("/hls/", ignoreCase = true) ||
        stream.url.contains(".mpd", ignoreCase = true) ||
        stream.url.contains("/live/", ignoreCase = true)
    val isProgressiveMp4 = !isLiveOrAdaptive
    val isDirectMirrorOrMkv = isMkvOrDirectMirrorStream(stream.url, stream.format, stream.id)

    val baseProfiles = buildList {
        // 1. Chrome TLS 1.2 + HTTP/1.1 + Range: bytes=0- via OkHttp (fastest & avoids Conscrypt TLS 1.3 426)
        add(
            PlaybackProfile(
                name = "Direct HD",
                url = stream.url,
                referer = primaryRef,
                userAgent = ua,
                engine = TransportEngine.OKHTTP_CHROME_H1
            )
        )
        // 2. Android native HttpsURLConnection (DefaultHttpDataSource — separate TLS stack)
        add(
            PlaybackProfile(
                name = "Standard Stream",
                url = stream.url,
                referer = secondaryRef,
                userAgent = ua,
                engine = TransportEngine.NATIVE_HTTP_URL_CONN
            )
        )
        // 3. Global EdgeNext POP failover (SG/US/BD/JP POPs) for hakunaymatata.com streams
        if (isHakunaCdn) {
            add(
                PlaybackProfile(
                    name = "Global CDN",
                    url = stream.url,
                    referer = primaryRef,
                    userAgent = ua,
                    engine = TransportEngine.OKHTTP_EDGE_POP_H1
                )
            )
        }
        // 4. HTTP/2 fallback
        add(
            PlaybackProfile(
                name = "Fast Mirror",
                url = stream.url,
                referer = if (isHakunaCdn) "https://123movienow.cc/" else primaryRef,
                userAgent = ua,
                engine = TransportEngine.OKHTTP_H2
            )
        )
        // 5. Real Chromium Blink HTML5 <video> fallback (genuine Chrome TLS/JA3/HTTP2 + Referer)
        // Skip on Android TV (causes WebView stalls & media_err_4 on stripped TV WebViews) and skip for
        // MKV / large direct mirrors because WebView cannot decode them and blocks mirror failover.
        if (isProgressiveMp4 && !isDirectMirrorOrMkv && !isTvDevice) {
            add(
                PlaybackProfile(
                    name = "Web Engine",
                    url = stream.url,
                    referer = primaryRef,
                    userAgent = ua,
                    engine = TransportEngine.CHROMIUM_WEBVIEW
                )
            )
        }
    }

    val preferredEngine = if (isHakunaCdn) lastWorkingHakunaEngine else null
    return if (preferredEngine != null) {
        val hit = baseProfiles.firstOrNull { it.engine == preferredEngine }
        if (hit != null) listOf(hit) + baseProfiles.filterNot { it === hit } else baseProfiles
    } else {
        baseProfiles
    }
}

/**
 * Prevents ExoPlayer from stalling on HTTP 426/428/429/401/403/404/410 CDN rejections,
 * handing control immediately to our multi-transport failover.
 */
@OptIn(UnstableApi::class)
class CinedorLoadErrorHandlingPolicy : DefaultLoadErrorHandlingPolicy(4) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val httpCode = findHttpStatusCode(loadErrorInfo.exception)
        if (httpCode in setOf(426, 428, 429, 403, 401, 404, 410)) {
            return C.TIME_UNSET
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }
}

@OptIn(UnstableApi::class)
internal fun findHttpStatusCode(throwable: Throwable?): Int? {
    var cause: Throwable? = throwable
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            return cause.responseCode
        }
        cause = cause.cause
    }
    return null
}

@OptIn(UnstableApi::class)
private fun findFailedRequestUrl(throwable: Throwable?): String? {
    var cause: Throwable? = throwable
    while (cause != null) {
        if (cause is HttpDataSource.HttpDataSourceException) {
            return cause.dataSpec.uri.toString()
        }
        cause = cause.cause
    }
    return null
}

private fun describePlaybackError(error: PlaybackException): Triple<String, String, Int?> {
    val httpCode = findHttpStatusCode(error)
    return when (httpCode) {
        429, 428, 426 -> Triple(
            "CDN Mirror Rejected Link (HTTP $httpCode)",
            "This CDN edge requires a fresh signed link. Tap Refresh Stream or switch quality below.",
            httpCode
        )
        403, 401 -> Triple(
            "Stream Access Restricted (HTTP $httpCode)",
            "This CDN mirror rejected the signed link. Tap Refresh Stream to fetch a fresh mirror.",
            httpCode
        )
        else -> {
            val rootMsg = error.cause?.localizedMessage?.takeIf { it.isNotBlank() }
            val title = if (httpCode != null) "CDN returned HTTP $httpCode" else (error.localizedMessage ?: error.errorCodeName)
            val subtitle = rootMsg ?: "Try switching server/quality below or tap Refresh Stream."
            Triple(title, subtitle, httpCode)
        }
    }
}

private data class ParsedSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

private fun parseSubtitleTimestampMs(raw: String): Long? {
    val clean = raw.trim().replace(',', '.')
    val parts = clean.split(":")
    return when (parts.size) {
        3 -> {
            val h = parts[0].toLongOrNull() ?: return null
            val m = parts[1].toLongOrNull() ?: return null
            val secParts = parts[2].split(".")
            val s = secParts[0].toLongOrNull() ?: return null
            val ms = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
            ((h * 3600L) + (m * 60L) + s) * 1000L + ms
        }
        2 -> {
            val m = parts[0].toLongOrNull() ?: return null
            val secParts = parts[1].split(".")
            val s = secParts[0].toLongOrNull() ?: return null
            val ms = secParts.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
            ((m * 60L) + s) * 1000L + ms
        }
        else -> null
    }
}

private fun parseSrtOrVttCues(rawText: String): List<ParsedSubtitleCue> {
    if (rawText.isBlank()) return emptyList()
    val cues = ArrayList<ParsedSubtitleCue>(256)
    val lines = rawText.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    var idx = 0
    while (idx < lines.size) {
        val line = lines[idx].trim()
        if (line.contains("-->")) {
            val halves = line.split("-->", limit = 2)
            val startMs = parseSubtitleTimestampMs(halves[0])
            val endToken = halves.getOrNull(1)?.trim()?.substringBefore(" ")?.substringBefore("\t").orEmpty()
            val endMs = parseSubtitleTimestampMs(endToken)
            idx++
            val body = StringBuilder()
            while (idx < lines.size && lines[idx].isNotBlank()) {
                val cleaned = lines[idx]
                    .replace(Regex("<[^>]+>"), "")
                    .replace(Regex("\\{\\\\[^}]+\\}"), "")
                    .trim()
                if (cleaned.isNotBlank()) {
                    if (body.isNotEmpty()) body.append('\n')
                    body.append(cleaned)
                }
                idx++
            }
            if (startMs != null && endMs != null && endMs > startMs && body.isNotEmpty()) {
                cues.add(ParsedSubtitleCue(startMs, endMs, body.toString()))
            }
        } else {
            idx++
        }
    }
    return cues.sortedBy { it.startMs }
}

private suspend fun loadExternalSubtitleCues(
    context: Context,
    captionUrl: String,
    referer: String = ""
): List<ParsedSubtitleCue> =
    withContext(Dispatchers.IO) {
        val trimmed = captionUrl.trim()
        if (trimmed.isBlank()) return@withContext emptyList()
        val rawText = runCatching {
            when {
                trimmed.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(trimmed).path ?: return@runCatching ""
                    val bytes = File(path).takeIf { it.exists() }?.readBytes() ?: ByteArray(0)
                    if (bytes.isEmpty()) "" else BanglaSubtitleEngine.decodeSubtitleBytes(bytes, trimmed)
                }
                trimmed.startsWith("content://", ignoreCase = true) -> {
                    val bytes = context.contentResolver.openInputStream(Uri.parse(trimmed))?.use { it.readBytes() } ?: ByteArray(0)
                    if (bytes.isEmpty()) "" else BanglaSubtitleEngine.decodeSubtitleBytes(bytes, trimmed)
                }
                trimmed.startsWith("http", ignoreCase = true) -> {
                    BanglaSubtitleEngine.fetchSubtitleText(
                        url = trimmed,
                        context = context,
                        referer = referer
                    )
                }
                else -> ""
            }
        }.getOrDefault("")
        if (rawText.isBlank()) return@withContext emptyList()
        runCatching {
            val parsedEngineCues = BanglaSubtitleEngine.parseSubtitleCues(rawText)
            if (parsedEngineCues.isNotEmpty()) {
                parsedEngineCues.mapNotNull { cue ->
                    val startMs = parseSubtitleTimestampMs(cue.startVtt) ?: return@mapNotNull null
                    val endMs = (parseSubtitleTimestampMs(cue.endVtt) ?: (startMs + 1_200L))
                        .coerceAtLeast(startMs + 800L)
                    ParsedSubtitleCue(startMs, endMs, cue.text)
                }.sortedBy { it.startMs }
            } else {
                parseSrtOrVttCues(rawText)
            }
        }.getOrDefault(emptyList())
    }

private fun findActiveCueText(cues: List<ParsedSubtitleCue>, positionMs: Long): String {
    if (cues.isEmpty()) return ""
    var lo = 0
    var hi = cues.lastIndex
    var candidate = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (cues[mid].startMs <= positionMs) {
            candidate = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    if (candidate < 0) return ""
    // Check candidate and immediate neighbors for overlapping cues
    var i = candidate
    while (i >= 0 && positionMs - cues[i].startMs <= 15_000L) {
        val c = cues[i]
        if (positionMs in c.startMs..c.endMs) return c.text
        i--
    }
    return ""
}

private fun buildConfiguredMediaItem(
    activeProfile: PlaybackProfile,
    stream: StreamOption,
    @Suppress("UNUSED_PARAMETER") caption: CaptionTrack?
): MediaItem {
    // Keep ExoPlayer MediaItem purely video/audio so external subtitles NEVER stall startup
    // or force player.prepare() buffer resets when Bangla subtitles finish translating.
    val itemBuilder = MediaItem.Builder().setUri(Uri.parse(activeProfile.url))
    val isLiveFormat = stream.format.equals("LIVE", ignoreCase = true)
    when {
        stream.format.equals("HLS", ignoreCase = true) ||
            isLiveFormat ||
            activeProfile.url.contains(".m3u8", ignoreCase = true) ||
            activeProfile.url.contains("/hls/", ignoreCase = true) -> {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            if (isLiveFormat) {
                itemBuilder.setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(4_000L)
                        .setMinPlaybackSpeed(0.97f)
                        .setMaxPlaybackSpeed(1.03f)
                        .build()
                )
            }
        }
        stream.format.equals("DASH", ignoreCase = true) ||
            activeProfile.url.contains(".mpd", ignoreCase = true) -> {
            itemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            if (isLiveFormat) {
                itemBuilder.setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setTargetOffsetMs(4_000L)
                        .setMinPlaybackSpeed(0.97f)
                        .setMaxPlaybackSpeed(1.03f)
                        .build()
                )
            }
        }
        stream.format.equals("MKV", ignoreCase = true) ||
            activeProfile.url.substringBefore('?').endsWith(".mkv", ignoreCase = true) ||
            activeProfile.url.contains(".mkv", ignoreCase = true) -> {
            itemBuilder.setMimeType(MimeTypes.VIDEO_MATROSKA)
        }
    }
    return itemBuilder.build()
}

@OptIn(UnstableApi::class)
private fun applyCaptionTrackSelection(
    player: ExoPlayer,
    caption: CaptionTrack?,
    streamDialogueTranslateEnabled: Boolean,
    externalSubsLoaded: Boolean = false
) {
    val builder = player.trackSelectionParameters.buildUpon()
        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
    when {
        caption != null && caption.url.isNotBlank() && externalSubsLoaded -> {
            // External subtitles are rendered by Compose (externalSubCues) — disable ExoPlayer's
            // embedded text track once external cues are actually loaded so captions never overlap!
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        caption != null -> {
            // Embedded caption track, OR external caption still loading/failed — keep ExoPlayer's
            // embedded text track available as a graceful fallback instead of showing nothing.
            builder
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguage(caption.language.ifBlank { "bn" })
                .setSelectUndeterminedTextLanguage(true)
        }
        streamDialogueTranslateEnabled -> {
            builder
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguage(null)
                .setSelectUndeterminedTextLanguage(true)
        }
        else -> {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
    }
    player.trackSelectionParameters = builder.build()
}

@OptIn(UnstableApi::class)
@Composable
fun CinePulseVideoPlayer(
    title: String,
    subtitle: String = "",
    artworkUrl: String = "",
    stream: StreamOption,
    streams: List<StreamOption>,
    caption: CaptionTrack?,
    captions: List<CaptionTrack>,
    initialPositionMs: Long,
    isFullscreen: Boolean,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSelectStream: (StreamOption) -> Unit,
    onSelectCaption: (CaptionTrack?) -> Unit,
    onOpenAddSubtitle: () -> Unit = {},
    onTranslateCaptionToBangla: (CaptionTrack) -> Unit = {},
    isTranslatingBangla: Boolean = false,
    streamDialogueTranslateEnabled: Boolean = false,
    onToggleStreamDialogueTranslate: () -> Unit = {},
    onTranslateMovieToBangla: () -> Unit = {},
    onProgressUpdate: (positionMs: Long, durationMs: Long, force: Boolean) -> Unit,
    onStreamExhausted: (StreamOption, Int?) -> Boolean = { _, _ -> false },
    onRefreshStream: () -> Unit = {},
    hasNextEpisode: Boolean = false,
    onNextEpisode: () -> Unit = {},
    subtitleScale: Float = 1.0f,
    onUpdateSubtitleScale: (Float) -> Unit = {},
    autoPlayNextEpisode: Boolean = true,
    isInPipMode: Boolean = false,
    isMinimized: Boolean = false,
    preferredAudioLanguage: String = "",
    dubOptions: List<DubOption> = emptyList(),
    currentDubLabel: String = "",
    onSelectDub: (DubOption) -> Unit = {},
    onEnterPip: (() -> Unit)? = null,
    allowSkipIntro: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val latestOnStreamExhausted by rememberUpdatedState(onStreamExhausted)
    val latestOnRefreshStream by rememberUpdatedState(onRefreshStream)
    val latestOnProgressUpdate by rememberUpdatedState(onProgressUpdate)
    val latestOnNextEpisode by rememberUpdatedState(onNextEpisode)
    val latestIsInPipMode by rememberUpdatedState(isInPipMode)
    val hidePlayerChrome = isInPipMode || isMinimized
    val latestStreamDialogueTranslateEnabled by rememberUpdatedState(streamDialogueTranslateEnabled)

    val profiles = remember(stream.url, stream.headers, isTvDevice) { buildPlaybackProfiles(stream, isTvDevice) }

    var profileIndex by remember(stream.url, stream.headers) { mutableIntStateOf(0) }
    var captionBypassed by remember(stream.url, caption?.url) { mutableStateOf(false) }
    var retryNonce by remember(stream.url) { mutableIntStateOf(0) }
    val checkedTrapOrPreviewUrls = remember(title, subtitle) { mutableSetOf<String>() }
    var isBuffering by remember(stream.url, profileIndex, retryNonce) { mutableStateOf(true) }
    var isPlaying by remember(stream.url, profileIndex, retryNonce) { mutableStateOf(true) }
    var isEnded by remember(stream.url, profileIndex, retryNonce) { mutableStateOf(false) }
    var nextEpisodeCountdownSec by remember(stream.url) { mutableIntStateOf(0) }
    var currentPositionMs by remember(stream.url) { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var bufferedPositionMs by remember(stream.url) { mutableLongStateOf(0L) }
    var durationMs by remember(stream.url) { mutableLongStateOf(0L) }
    var playbackError by remember(stream.url, profileIndex, retryNonce) {
        mutableStateOf<Triple<String, String, Int?>?>(null)
    }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    val latestOnUpdateSubtitleScale by rememberUpdatedState(onUpdateSubtitleScale)
    var activeSubtitleScale by remember { mutableFloatStateOf(subtitleScale.coerceIn(0.50f, 3.00f)) }
    var lastPersistedScale by remember { mutableFloatStateOf(subtitleScale.coerceIn(0.50f, 3.00f)) }
    LaunchedEffect(subtitleScale) {
        val incoming = subtitleScale.coerceIn(0.50f, 3.00f)
        if (kotlin.math.abs(incoming - lastPersistedScale) > 0.01f) {
            lastPersistedScale = incoming
            activeSubtitleScale = incoming
        }
    }
    LaunchedEffect(activeSubtitleScale) {
        val pending = activeSubtitleScale.coerceIn(0.50f, 3.00f)
        if (kotlin.math.abs(pending - lastPersistedScale) > 0.005f) {
            delay(180L)
            lastPersistedScale = pending
            latestOnUpdateSubtitleScale(pending)
        }
    }
    val playerPrefs = remember(context) {
        context.applicationContext.getSharedPreferences("cinepulse_player_prefs", Context.MODE_PRIVATE)
    }
    var subtitleColorKey by remember {
        mutableStateOf(playerPrefs.getString("subtitle_color_key", "WHITE") ?: "WHITE")
    }
    // Subtitle black box is OFF (clear text) by default; user can enable it manually from Subtitle settings.
    var subtitlePillBg by remember {
        mutableStateOf(playerPrefs.getBoolean("subtitle_pill_bg", false))
    }
    var subtitleFontKey by remember {
        mutableStateOf(
            playerPrefs.getString("subtitle_font_key", SubtitleStyleOptions.defaultFontKey)
                ?: SubtitleStyleOptions.defaultFontKey
        )
    }
    // User-customizable subtitle position (vertical: 0.0 bottom .. 0.85 top, horizontal: -0.35 left .. +0.35 right)
    var subtitlePosY by remember {
        mutableFloatStateOf(playerPrefs.getFloat("subtitle_pos_y", 0.06f).coerceIn(0.0f, 0.85f))
    }
    var subtitlePosX by remember {
        mutableFloatStateOf(playerPrefs.getFloat("subtitle_pos_x", 0.0f).coerceIn(-0.35f, 0.35f))
    }
    val persistSubtitlePos: (Float, Float) -> Unit = { nextY, nextX ->
        val cy = nextY.coerceIn(0.0f, 0.85f)
        val cx = nextX.coerceIn(-0.35f, 0.35f)
        subtitlePosY = cy
        subtitlePosX = cx
        playerPrefs.edit()
            .putFloat("subtitle_pos_y", cy)
            .putFloat("subtitle_pos_x", cx)
            .apply()
    }
    var subtitleOffsetMs by remember(stream.url) { mutableStateOf(0L) }
    var backgroundAudioEnabled by remember(isTvDevice) {
        val defaultBg = !isTvDevice
        val saved = if (playerPrefs.contains("background_audio_enabled")) {
            playerPrefs.getBoolean("background_audio_enabled", defaultBg)
        } else {
            defaultBg
        }
        mutableStateOf(saved)
    }
    val latestBackgroundAudio by rememberUpdatedState(backgroundAudioEnabled)
    val latestTitle by rememberUpdatedState(title)
    val latestSubtitle by rememberUpdatedState(subtitle.ifBlank { "CineNova Cinema" })
    val latestArtworkUrl by rememberUpdatedState(artworkUrl)
    val persistBackgroundAudio: (Boolean) -> Unit = { enabled ->
        backgroundAudioEnabled = enabled
        playerPrefs.edit().putBoolean("background_audio_enabled", enabled).apply()
        if (!enabled) {
            BackgroundPlaybackService.stop(context)
        }
    }
    var audioBoostLevel by remember {
        val savedName = playerPrefs.getString("audio_boost_level", AudioBoostLevel.OFF.name)
        mutableStateOf(
            AudioBoostLevel.entries.firstOrNull { it.name == savedName } ?: AudioBoostLevel.OFF
        )
    }
    var dolbyAudioProfile by remember(isTvDevice) {
        // Default OFF on all devices so unmodified playback never gets muted by OEM AudioFlinger/DSP quirks.
        val defaultProfile = DolbyAudioProfile.OFF
        val savedProf = playerPrefs.getString("dolby_audio_profile", defaultProfile.name)
        val userExplicitlyEnabled = playerPrefs.getBoolean("dolby_audio_user_explicit", false)
        mutableStateOf(
            if (userExplicitlyEnabled) {
                DolbyAudioProfile.entries.firstOrNull { it.name == savedProf } ?: defaultProfile
            } else {
                DolbyAudioProfile.OFF
            }
        )
    }
    var lastActiveDolbyProfile by remember {
        val savedLast = playerPrefs.getString("last_active_dolby_profile", DolbyAudioProfile.DOLBY_ATMOS.name)
        mutableStateOf(
            DolbyAudioProfile.entries.firstOrNull { it.name == savedLast && it != DolbyAudioProfile.OFF }
                ?: DolbyAudioProfile.DOLBY_ATMOS
        )
    }
    val persistAudioBoost: (AudioBoostLevel) -> Unit = { lvl ->
        audioBoostLevel = lvl
        playerPrefs.edit().putString("audio_boost_level", lvl.name).apply()
    }
    val persistDolbyProfile: (DolbyAudioProfile) -> Unit = { prof ->
        val next = if (prof == DolbyAudioProfile.OFF && dolbyAudioProfile == DolbyAudioProfile.OFF) {
            lastActiveDolbyProfile
        } else {
            prof
        }
        dolbyAudioProfile = next
        if (next != DolbyAudioProfile.OFF) {
            lastActiveDolbyProfile = next
            playerPrefs.edit()
                .putString("dolby_audio_profile", next.name)
                .putString("last_active_dolby_profile", next.name)
                .putBoolean("dolby_audio_user_explicit", true)
                .apply()
        } else {
            playerPrefs.edit()
                .putString("dolby_audio_profile", DolbyAudioProfile.OFF.name)
                .putBoolean("dolby_audio_user_explicit", false)
                .apply()
        }
    }
    val isLowRamDevice = remember(context) { context.isLowRamHardware() }
    var preferSoftwareAudioDecoder by remember(stream.url) { mutableStateOf(false) }
    var useTextureViewFallback by remember(stream.url) { mutableStateOf(false) }
    var hasRenderedFirstFrame by remember(stream.url, profileIndex, retryNonce, useTextureViewFallback) { mutableStateOf(false) }
    var blackScreenNotice by remember(stream.url) { mutableStateOf<String?>(null) }
    var isTempBoosted by remember(stream.url) { mutableStateOf(false) }
    // Always start in Fit (preserve original aspect ratio, no cropping) on both mobile & Android TV.
    var resizeOption by remember {
        mutableStateOf(VideoResizeOption.FIT)
    }
    var softwareBrightnessLevel by remember { mutableFloatStateOf(1.0f) }
    var sleepTimerMinutes by remember { mutableIntStateOf(0) }
    var sleepRemainingSec by remember { mutableIntStateOf(0) }
    // Key by title+initialPositionMs (NOT stream.url or changing quality) so switching quality/mirror preserves current playback time & audio!
    var preservedPositionMs by remember(title, initialPositionMs) { mutableLongStateOf(initialPositionMs.coerceAtLeast(0L)) }
    var manualAudioLangCode by remember(title) { mutableStateOf("") }
    var blackScreenFailedUrls by remember(title) { mutableStateOf<Set<String>>(emptySet()) }
    var nextEpisodeDispatched by remember(stream.url) { mutableStateOf(false) }
    val playbackAttemptStartMs = remember(stream.url, profileIndex, retryNonce) { android.os.SystemClock.elapsedRealtime() }
    var recordedTtffForAttempt by remember(stream.url, profileIndex, retryNonce) { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var ytWebViewRef by remember { mutableStateOf<WebView?>(null) }
    var ytHasPlayedOnce by remember(stream.url) { mutableStateOf(false) }
    var ytCoverVisible by remember(stream.url) { mutableStateOf(true) }
    var liveStreamCueRaw by remember(stream.url) { mutableStateOf("") }
    var liveStreamCueBangla by remember(stream.url) { mutableStateOf("") }
    var embeddedAudioTracks by remember(stream.url, profileIndex, retryNonce) {
        mutableStateOf<List<EmbeddedAudioTrack>>(emptyList())
    }
    var playerDiagnostics by remember(stream.url, profileIndex, retryNonce) {
        mutableStateOf(PlayerDiagnostics())
    }

    val speeds = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f) }
    val activeProfile = profiles[profileIndex.coerceIn(0, profiles.lastIndex)]
    val isWebViewMode = activeProfile.engine == TransportEngine.CHROMIUM_WEBVIEW
    val isYouTubeMode = activeProfile.engine == TransportEngine.YOUTUBE_EMBED
    val effectiveCaption = if (captionBypassed) null else caption
    val latestEffectiveCaption by rememberUpdatedState(effectiveCaption)
    val liveCueOverlayActive = streamDialogueTranslateEnabled &&
        (effectiveCaption == null || !BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(effectiveCaption))

    val exoPlayer = remember(stream.url, profileIndex, retryNonce, isWebViewMode, isYouTubeMode, preferSoftwareAudioDecoder) {
        if (isWebViewMode || isYouTubeMode) {
            null
        } else {
            lastCdnErrorDiagnostic = ""
            val isHakunaUrl = activeProfile.url.contains(".hakunaymatata.com", ignoreCase = true) ||
                activeProfile.url.contains(".aoneroom.com", ignoreCase = true)
            val requestHeaders = LinkedHashMap<String, String>().apply {
                if (isHakunaUrl) {
                    putAll(MovieBoxDirectClient.CHROME_VIDEO_HEADERS)
                } else {
                    // Prevent proxy/CDN gzip wrapping so 4K/MKV HTTP 206 Range seeking stays exact & instant
                    put("Accept-Encoding", "identity")
                }
                if (!activeProfile.referer.isNullOrBlank()) {
                    put("Referer", activeProfile.referer)
                }
                stream.headers.forEach { (k, v) ->
                    val skipOrigin = isHakunaUrl && k.equals("Origin", ignoreCase = true)
                    if (!k.equals("User-Agent", ignoreCase = true) &&
                        !k.equals("Referer", ignoreCase = true) &&
                        !skipOrigin &&
                        v.isNotBlank()
                    ) {
                        put(k, v)
                    }
                }
            }

            // Wrap HTTP factories in DefaultDataSource.Factory so local file:// and content:// .vtt subtitles
            // always load alongside https:// video streams!
            val rawDataSourceFactory: DataSource.Factory = when (activeProfile.engine) {
                TransportEngine.LOCAL_FILE -> {
                    DefaultDataSource.Factory(context)
                }
                TransportEngine.NATIVE_HTTP_URL_CONN -> {
                    val httpFactory = DefaultHttpDataSource.Factory()
                        .setUserAgent(activeProfile.userAgent)
                        .setDefaultRequestProperties(requestHeaders)
                        .setAllowCrossProtocolRedirects(true)
                        .setConnectTimeoutMs(8_000)
                        .setReadTimeoutMs(18_000)
                    DefaultDataSource.Factory(context, httpFactory)
                }
                TransportEngine.OKHTTP_EDGE_POP_H1 -> {
                    val httpFactory = OkHttpDataSource.Factory(edgePopMediaOkHttpClient)
                        .setUserAgent(activeProfile.userAgent)
                        .setDefaultRequestProperties(requestHeaders)
                    DefaultDataSource.Factory(context, httpFactory)
                }
                TransportEngine.OKHTTP_H2 -> {
                    val httpFactory = OkHttpDataSource.Factory(h2MediaOkHttpClient)
                        .setUserAgent(activeProfile.userAgent)
                        .setDefaultRequestProperties(requestHeaders)
                    DefaultDataSource.Factory(context, httpFactory)
                }
                else -> {
                    val chosenClient = if (isHakunaUrl) sharedMediaOkHttpClient else directFastOkHttpClient
                    val httpFactory = OkHttpDataSource.Factory(chosenClient)
                        .setUserAgent(activeProfile.userAgent)
                        .setDefaultRequestProperties(requestHeaders)
                    DefaultDataSource.Factory(context, httpFactory)
                }
            }
            val isProgressiveRemote = activeProfile.engine != TransportEngine.LOCAL_FILE &&
                !stream.format.equals("HLS", ignoreCase = true) &&
                !stream.format.equals("DASH", ignoreCase = true) &&
                !stream.format.equals("LIVE", ignoreCase = true) &&
                !activeProfile.url.contains(".m3u8", ignoreCase = true) &&
                !activeProfile.url.contains(".mpd", ignoreCase = true)
            val isMkvOrLargeDirect = isMkvOrDirectMirrorStream(activeProfile.url, stream.format, stream.id)
            val streamHeight = HardwareCodecCapabilities.extractStreamHeight(stream)
            val is4kStream = streamHeight >= 2160 ||
                stream.quality.contains("4k", ignoreCase = true) ||
                stream.quality.contains("2160", ignoreCase = true) ||
                stream.label.contains("4k", ignoreCase = true) ||
                stream.label.contains("2160", ignoreCase = true)
            // Bypass the 120MB SimpleCache for 4K, MKV, and large direct mirrors:
            // On TV eMMC flash and high-bitrate 4K streams, simultaneous disk write+read stalls playback.
            val dataSourceFactory: DataSource.Factory = if (isProgressiveRemote && !isMkvOrLargeDirect && !is4kStream) {
                val diskCache = Media3PlaybackCache.get(context)
                if (diskCache != null) {
                    CacheDataSource.Factory()
                        .setCache(diskCache)
                        .setUpstreamDataSourceFactory(rawDataSourceFactory)
                        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                } else {
                    rawDataSourceFactory
                }
            } else {
                rawDataSourceFactory
            }

            val baseExtractorsFactory = DefaultExtractorsFactory()
                .setConstantBitrateSeekingEnabled(true)
                .setConstantBitrateSeekingAlwaysEnabled(true)
                .setMp4ExtractorFlags(Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS)
            val extractorsFactory: ExtractorsFactory = if (isMkvOrLargeDirect && activeProfile.url.startsWith("http", ignoreCase = true)) {
                val cueHeaders = LinkedHashMap(requestHeaders).apply {
                    put("User-Agent", activeProfile.userAgent)
                }
                ExtractorsFactory {
                    baseExtractorsFactory.createExtractors().map { ext ->
                        if (ext is MatroskaExtractor) {
                            SeekableMkvExtractor(
                                delegate = ext,
                                streamUrl = activeProfile.url,
                                headers = cueHeaders,
                                httpClient = directFastOkHttpClient
                            )
                        } else {
                            ext
                        }
                    }.toTypedArray()
                }
            } else {
                baseExtractorsFactory
            }
            val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                .setLoadErrorHandlingPolicy(CinedorLoadErrorHandlingPolicy())

            // Fast startup + RAM-tiered buffer: prevents LMK/OOM on 1/2/3/4 GB RAM devices while staying instant on 6GB+.
            val isBudgetRamDevice = context.isBudgetRamHardware()
            val fastLoadControl = if (isLowRamDevice && !is4kStream) {
                // 1–2 GB RAM: ultra-lean 24MB cap so OS never kills the app mid-movie
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        12_000,
                        28_000,
                        if (isTvDevice) 450 else 550,
                        if (isTvDevice) 1_600 else 2_000
                    )
                    .setBackBuffer(if (isTvDevice) 8_000 else 5_000, isTvDevice)
                    .setTargetBufferBytes(24 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
            } else if (is4kStream && isTvDevice) {
                // TV 4K fast-start + OOM-safe profile: strictly enforces byte cap on 1–4GB TV boxes
                // while starting frame 1 in ~1s instead of waiting 3s!
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ if (isLowRamDevice) 14_000 else if (isBudgetRamDevice) 20_000 else 28_000,
                        /* maxBufferMs = */ if (isLowRamDevice) 28_000 else if (isBudgetRamDevice) 42_000 else 60_000,
                        /* bufferForPlaybackMs = */ 1_000,
                        /* bufferForPlaybackAfterRebufferMs = */ 4_000
                    )
                    .setBackBuffer(if (isLowRamDevice) 3_000 else 6_000, false)
                    .setTargetBufferBytes((if (isLowRamDevice) 40 else if (isBudgetRamDevice) 68 else 96) * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build()
            } else if (is4kStream) {
                // Mobile 4K fast-start anti-stall profile (strictly byte-capped on 1–4GB phones).
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ if (isLowRamDevice) 16_000 else if (isBudgetRamDevice) 22_000 else 30_000,
                        /* maxBufferMs = */ if (isLowRamDevice) 32_000 else if (isBudgetRamDevice) 50_000 else 75_000,
                        /* bufferForPlaybackMs = */ 800,
                        /* bufferForPlaybackAfterRebufferMs = */ 3_500
                    )
                    .setBackBuffer(if (isLowRamDevice) 5_000 else if (isBudgetRamDevice) 10_000 else 16_000, !isLowRamDevice)
                    .setTargetBufferBytes((if (isLowRamDevice) 48 else if (isBudgetRamDevice) 80 else 140) * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(!isBudgetRamDevice)
                    .build()
            } else if (isTvDevice) {
                // TV fast-start profile: faster first frame + RAM-safe back-buffer.
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        if (isBudgetRamDevice) 16_000 else 20_000,
                        if (isBudgetRamDevice) 40_000 else 55_000,
                        350,
                        1_500
                    )
                    .setBackBuffer(if (isBudgetRamDevice) 14_000 else 25_000, true)
                    .setTargetBufferBytes((if (isBudgetRamDevice) 44 else 64) * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(!isBudgetRamDevice)
                    .build()
            } else {
                // Mobile snappy instant-start profile: start first frame at 300ms while staying lean on 3–4GB RAM.
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        if (isBudgetRamDevice) 15_000 else 18_000,
                        if (isBudgetRamDevice) 38_000 else 50_000,
                        300,
                        1_200
                    )
                    .setBackBuffer(if (isBudgetRamDevice) 10_000 else 15_000, true)
                    .setTargetBufferBytes((if (isBudgetRamDevice) 42 else 64) * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(!isBudgetRamDevice)
                    .build()
            }

            // Hardware-first video codec selector; on Android TV 4K/MKV streams prefer reliable software PCM
            // audio decoders to avoid distorted/choppy OEM TV hardware AC-3/E-AC-3 audio.
            val useTvSafeAudioDecoder = preferSoftwareAudioDecoder || (isTvDevice && (is4kStream || isMkvOrLargeDirect))
            val hwPreferredSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                val codecs = MediaCodecSelector.DEFAULT.getDecoderInfos(
                    mimeType,
                    requiresSecureDecoder,
                    requiresTunnelingDecoder
                )
                val isAudio = mimeType.startsWith("audio/", ignoreCase = true)
                codecs.sortedByDescending { codec ->
                    val name = codec.name.lowercase()
                    val isSw = codec.softwareOnly ||
                        name.startsWith("omx.google.") ||
                        name.startsWith("c2.android.")
                    if (isAudio && useTvSafeAudioDecoder) {
                        if (isSw) 2 else 1
                    } else {
                        if (codec.hardwareAccelerated && !isSw) 2 else if (!isSw) 1 else 0
                    }
                }
            }
            // Enable bundled FFmpeg audio decoder on BOTH Phone and Android TV (also live-tunable via config.json hotPatch)
            val ffmpegAvailable = isBundledFfmpegAudioAvailable()
            val remoteFfmpegMode = com.example.data.remote.RemoteHotPatchRuntime.ffmpegAudioMode
            val extensionMode = when {
                !ffmpegAvailable || remoteFfmpegMode == "off" -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                remoteFfmpegMode == "prefer" -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                remoteFfmpegMode == "on" -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
                preferSoftwareAudioDecoder || is4kStream || isMkvOrLargeDirect ->
                    DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
                else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            }
            val renderersFactory = object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    context: Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean
                ): AudioSink {
                    // Safe ITU-R BS.775 5.1/7.1 surround -> 2.0 stereo downmix:
                    // passes through 1ch/2ch/non-PCM16 with ZERO exceptions (AudioFormat.NOT_SET) while
                    // ensuring 4K/MKV 5.1/7.1 Dolby/DTS/TrueHD/Opus tracks NEVER play silent!
                    val downmixProcessor = SafeSurroundDownmixAudioProcessor()
                    // Disable float output on TV and 4K/MKV streams so multi-channel audio decodes to 16-bit PCM for downmix.
                    val useFloat = if (isTvDevice || is4kStream || isMkvOrLargeDirect) false else enableFloatOutput
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(useFloat)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(downmixProcessor))
                        .build()
                }
            }
                .setExtensionRendererMode(extensionMode)
                .setEnableDecoderFallback(true)
                .setAllowedVideoJoiningTimeMs(5_000L)
                .setMediaCodecSelector(hwPreferredSelector)

            // Balanced fast-start bitrate estimate (8 Mbps TV / 4.5 Mbps Mobile) so frame 1 launches
            // immediately without stalling on oversized 4K chunks, then upgrades seamlessly.
            val hwProfile = HardwareCodecCapabilities.profile
            val maxW = if (isTvDevice && hwProfile.supportsHevcHardware) maxOf(hwProfile.maxHardwareWidth, 3840) else hwProfile.maxHardwareWidth
            val maxH = if (isTvDevice && hwProfile.supportsHevcHardware) maxOf(hwProfile.maxHardwareHeight, 2160) else hwProfile.maxHardwareHeight
            val highQualityBandwidthMeter = DefaultBandwidthMeter.Builder(context)
                .setInitialBitrateEstimate(
                    when {
                        is4kStream && isTvDevice -> 16_000_000L
                        is4kStream -> 12_000_000L
                        isTvDevice -> 8_000_000L
                        else -> 4_500_000L
                    }
                )
                .build()
            // Responsive adaptive selection: hold 4K smoothly on fast links while still stepping down gracefully if congested.
            val stableTrackFactory = AdaptiveTrackSelection.Factory(
                /* minDurationForQualityIncreaseMs = */ 2_500,
                /* maxDurationForQualityDecreaseMs = */ if (is4kStream) 25_000 else 15_000,
                /* minDurationToRetainAfterDiscardMs = */ if (is4kStream) 20_000 else 15_000,
                /* bandwidthFraction = */ if (is4kStream) 0.85f else 0.78f
            )
            val trackSelector = DefaultTrackSelector(context, stableTrackFactory).apply {
                setParameters(
                    buildUponParameters()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                        .setMaxVideoSize(maxW, maxH)
                        .setViewportSize(maxW, maxH, true)
                        .setMaxVideoBitrate(Int.MAX_VALUE)
                        .setForceHighestSupportedBitrate(false)
                        .setAllowVideoMixedMimeTypeAdaptiveness(true)
                        .setAllowAudioMixedMimeTypeAdaptiveness(!isTvDevice)
                        .setExceedAudioConstraintsIfNecessary(true)
                        .setExceedRendererCapabilitiesIfNecessary(true)
                        .apply {
                            val rawAudioHint = manualAudioLangCode.ifBlank {
                                preferredAudioLanguage.ifBlank { stream.audioLanguage }
                            }.lowercase(java.util.Locale.US)
                            val isoAudio = when {
                                rawAudioHint.contains("sub") && !rawAudioHint.contains("dub") -> ""
                                rawAudioHint == "en" || rawAudioHint.contains("english") -> "en"
                                rawAudioHint == "hi" || rawAudioHint.contains("hindi") -> "hi"
                                rawAudioHint == "bn" || rawAudioHint.contains("bengali") || rawAudioHint.contains("bangla") -> "bn"
                                rawAudioHint == "ta" || rawAudioHint.contains("tamil") -> "ta"
                                rawAudioHint == "te" || rawAudioHint.contains("telugu") -> "te"
                                rawAudioHint == "ml" || rawAudioHint.contains("malayalam") -> "ml"
                                rawAudioHint == "kn" || rawAudioHint.contains("kannada") -> "kn"
                                rawAudioHint == "ja" || rawAudioHint.contains("japanese") -> "ja"
                                rawAudioHint == "ko" || rawAudioHint.contains("korean") -> "ko"
                                rawAudioHint == "es" || rawAudioHint.contains("spanish") -> "es"
                                rawAudioHint == "fr" || rawAudioHint.contains("french") -> "fr"
                                rawAudioHint == "ar" || rawAudioHint.contains("arabic") -> "ar"
                                rawAudioHint == "ur" || rawAudioHint.contains("urdu") -> "ur"
                                rawAudioHint.length in 2..3 && rawAudioHint.all(Char::isLetter) -> rawAudioHint
                                else -> ""
                            }
                            if (isoAudio.isNotBlank()) {
                                setPreferredAudioLanguage(isoAudio)
                            }
                            if (isTvDevice || is4kStream || isMkvOrLargeDirect) {
                                // Prefer broadly compatible AAC/MP3 first, then AC-3/E-AC-3/Atmos/DTS/TrueHD/Opus/FLAC via FFmpeg.
                                setPreferredAudioMimeTypes(
                                    MimeTypes.AUDIO_AAC,
                                    MimeTypes.AUDIO_MPEG,
                                    MimeTypes.AUDIO_AC3,
                                    MimeTypes.AUDIO_E_AC3,
                                    MimeTypes.AUDIO_E_AC3_JOC,
                                    MimeTypes.AUDIO_DTS,
                                    MimeTypes.AUDIO_DTS_HD,
                                    MimeTypes.AUDIO_TRUEHD,
                                    MimeTypes.AUDIO_OPUS,
                                    MimeTypes.AUDIO_FLAC
                                )
                            }
                        }
                )
            }

            // Use SPATIALIZATION_BEHAVIOR_NEVER to prevent buggy OEM/TV spatializers from muting stereo/HDMI audio.
            val mediaAudioAttributes = AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
                .build()

            runCatching {
                ExoPlayer.Builder(context, renderersFactory)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .setTrackSelector(trackSelector)
                    .setBandwidthMeter(highQualityBandwidthMeter)
                    .setLoadControl(fastLoadControl)
                    .setAudioAttributes(mediaAudioAttributes, true)
                    .setHandleAudioBecomingNoisy(true)
                    .setWakeMode(C.WAKE_MODE_NETWORK)
                    .apply {
                        if (isTvDevice) {
                            // Avoid HDMI frame-rate re-sync pauses/audio glitches during 4K startup on TVs.
                            setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
                        }
                    }
                    .build()
                    .apply {
                        volume = 1f
                        if (isTvDevice || is4kStream || isMkvOrLargeDirect) {
                            setSeekParameters(SeekParameters.CLOSEST_SYNC)
                        } else {
                            setSeekParameters(SeekParameters.PREVIOUS_SYNC)
                        }
                        runCatching { applyCaptionTrackSelection(this, effectiveCaption, streamDialogueTranslateEnabled, externalSubsLoaded = false) }
                        setMediaItem(buildConfiguredMediaItem(activeProfile, stream, effectiveCaption))
                        val seekTarget = preservedPositionMs
                        if (seekTarget > 0L) {
                            seekTo(seekTarget)
                        }
                        playbackParameters = PlaybackParameters(playbackSpeed)
                        playWhenReady = true
                        prepare()
                    }
            }.getOrElse { primaryErr ->
                Log.e(PLAYER_TAG, "Primary ExoPlayer init failed (${primaryErr.javaClass.simpleName}): ${primaryErr.message}")
                runCatching {
                    ExoPlayer.Builder(context)
                        .setMediaSourceFactory(mediaSourceFactory)
                        .build()
                        .apply {
                            volume = 1f
                            setMediaItem(buildConfiguredMediaItem(activeProfile, stream, null))
                            val seekTarget = preservedPositionMs
                            if (seekTarget > 0L) seekTo(seekTarget)
                            playWhenReady = true
                            prepare()
                        }
                }.onFailure { fallbackErr ->
                    Log.e(PLAYER_TAG, "Fallback ExoPlayer init failed (${fallbackErr.javaClass.simpleName}): ${fallbackErr.message}")
                }.getOrNull()
            }
        }
    }

    // Stats for Nerds polling: sample live codec / resolution / buffer / decoder frame counters once per second.
    LaunchedEffect(exoPlayer, activeProfile.url) {
        val player = exoPlayer
        if (player == null) {
            playerDiagnostics = PlayerDiagnostics()
            return@LaunchedEffect
        }
        while (true) {
            runCatching {
                val vf = player.videoFormat
                val af = player.audioFormat
                val vs = player.videoSize
                val vc = player.videoDecoderCounters
                val width = when {
                    vs.width > 0 -> vs.width
                    vf != null && vf.width > 0 -> vf.width
                    else -> 0
                }
                val height = when {
                    vs.height > 0 -> vs.height
                    vf != null && vf.height > 0 -> vf.height
                    else -> 0
                }
                val resolution = if (width > 0 && height > 0) "${width}×${height}" else "—"
                fun prettyCodec(codecs: String?, mime: String?, isVideo: Boolean): String {
                    val raw = codecs.orEmpty().trim()
                    if (raw.isNotBlank()) {
                        val main = raw.substringBefore(',').substringBefore('.').uppercase(java.util.Locale.US)
                        return main.ifBlank { raw.take(16) }
                    }
                    val m = mime.orEmpty().lowercase(java.util.Locale.US)
                    return when {
                        m.contains("hevc") || m.contains("h265") -> "HEVC"
                        m.contains("avc") || m.contains("h264") -> "H.264"
                        m.contains("vp9") -> "VP9"
                        m.contains("vp8") -> "VP8"
                        m.contains("av1") -> "AV1"
                        m.contains("eac3") -> "E-AC3"
                        m.contains("ac3") -> "AC3"
                        m.contains("mp4a") || m.contains("aac") -> "AAC"
                        m.contains("opus") -> "Opus"
                        m.contains("vorbis") -> "Vorbis"
                        m.contains("flac") -> "FLAC"
                        m.contains("dts") -> "DTS"
                        m.isNotBlank() && isVideo -> m.substringAfter('/').uppercase(java.util.Locale.US)
                        m.isNotBlank() -> m.substringAfter('/').uppercase(java.util.Locale.US)
                        else -> "—"
                    }
                }
                fun codecExtras(fmt: androidx.media3.common.Format?, isVideo: Boolean): String {
                    if (fmt == null) return ""
                    return if (isVideo) {
                        if (fmt.frameRate > 0f && fmt.frameRate.isFinite()) {
                            String.format(java.util.Locale.US, "%.0f fps", fmt.frameRate)
                        } else ""
                    } else {
                        val parts = mutableListOf<String>()
                        if (fmt.channelCount > 0) parts.add("${fmt.channelCount}ch")
                        if (fmt.sampleRate > 0) parts.add("${fmt.sampleRate / 1000}kHz")
                        parts.joinToString(" • ")
                    }
                }
                val vCodec = prettyCodec(vf?.codecs, vf?.sampleMimeType, true)
                val aCodec = prettyCodec(af?.codecs, af?.sampleMimeType, false)
                val aExtra = codecExtras(af, false)
                val vExtra = codecExtras(vf, true)
                val bestBitrate = listOfNotNull(
                    vf?.bitrate?.takeIf { it > 0 },
                    vf?.peakBitrate?.takeIf { it > 0 },
                    vf?.averageBitrate?.takeIf { it > 0 },
                    af?.bitrate?.takeIf { it > 0 }
                ).maxOrNull() ?: 0
                val bufMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
                val engineLabel = "${activeProfile.engine.name} • ${stream.format.ifBlank { "AUTO" }}${if (stream.quality.isNotBlank()) " • ${stream.quality}" else ""}"
                playerDiagnostics = PlayerDiagnostics(
                    resolution = resolution,
                    videoCodec = if (vExtra.isNotBlank()) "$vCodec • $vExtra" else vCodec,
                    frameRate = "",
                    audioCodec = if (aExtra.isNotBlank()) "$aCodec • $aExtra" else aCodec,
                    transport = engineLabel,
                    bufferMs = bufMs,
                    droppedFrames = vc?.droppedBufferCount ?: 0,
                    renderedFrames = vc?.renderedOutputBufferCount ?: 0,
                    bitrateKbps = bestBitrate / 1000,
                    playbackSpeed = player.playbackParameters.speed
                )
            }
            delay(1000L)
        }
    }

    // Never leave the user on an infinite spinner if OEM ExoPlayer init threw and returned null.
    LaunchedEffect(exoPlayer, isWebViewMode, isYouTubeMode, stream.url, profileIndex, retryNonce) {
        if (exoPlayer == null && !isWebViewMode && !isYouTubeMode) {
            if (profileIndex < profiles.lastIndex) {
                profileIndex += 1
            } else if (!latestOnStreamExhausted(stream, null)) {
                isBuffering = false
                isPlaying = false
                playbackError = Triple(
                    "Player Error",
                    "Unable to initialize video player on this device. Tap Retry to try again.",
                    null
                )
            }
        }
    }

    // Load external subtitles asynchronously on Dispatchers.IO with ZERO ExoPlayer buffer reset or stall.
    // Key ONLY by caption (NOT stream.url) so switching quality/mirrors never reloads or wipes subtitles!
    var externalSubCues by remember(effectiveCaption?.url, effectiveCaption?.id) { mutableStateOf<List<ParsedSubtitleCue>>(emptyList()) }
    LaunchedEffect(effectiveCaption?.url, effectiveCaption?.id) {
        val capUrl = effectiveCaption?.url.orEmpty()
        if (capUrl.isBlank()) {
            externalSubCues = emptyList()
        } else {
            val loaded = loadExternalSubtitleCues(context, capUrl, referer = stream.headers["Referer"].orEmpty())
            if (loaded.isEmpty()) {
                Log.w("CinePulsePlayer", "External subtitle returned 0 cues: $capUrl")
            }
            externalSubCues = loaded
        }
    }

    // Zero-frame startup watchdog: if a CDN POP stalls at startup OR resume, jump to next mirror/transport.
    LaunchedEffect(exoPlayer, profileIndex, retryNonce, isBuffering, playbackError) {
        if (exoPlayer == null || !isBuffering || playbackError != null) return@LaunchedEffect
        if (profileIndex >= profiles.lastIndex) return@LaunchedEffect
        val startPos = currentPositionMs
        val isSlowHeaderStream = isMkvOrDirectMirrorStream(activeProfile.url, stream.format, stream.id)
        val is4kWatchdog = HardwareCodecCapabilities.extractStreamHeight(stream) >= 2160 ||
            stream.quality.contains("4k", ignoreCase = true) ||
            stream.quality.contains("2160", ignoreCase = true)
        val watchdogDelayMs = when {
            isSlowHeaderStream || is4kWatchdog -> 7_500L
            else -> 4_800L
        }
        delay(watchdogDelayMs)
        if (exoPlayer.currentPosition <= startPos + 500L &&
            exoPlayer.bufferedPosition <= startPos + 2_000L &&
            exoPlayer.playbackState == Player.STATE_BUFFERING &&
            playbackError == null
        ) {
            Log.w(PLAYER_TAG, "Startup stall watchdog triggered on ${activeProfile.name}; switching transport (${profileIndex + 1}/${profiles.size})")
            profileIndex += 1
        }
    }

    // Black-screen self-healing watchdog (fixes 4K / 10-bit HEVC audio playing with black screen on phones):
    // 1. On phones, retry once with TextureView (bypasses buggy OEM SurfaceView HDR/10-bit overlay planes)
    // 2. If still no video frames, auto-fallback to a compatible 1080p/720p non-10bit stream (tracking tried URLs to prevent ping-pong loops).
    LaunchedEffect(exoPlayer, isPlaying, isBuffering, hasRenderedFirstFrame, playbackError, useTextureViewFallback) {
        if (exoPlayer == null || isWebViewMode || isYouTubeMode || playbackError != null) return@LaunchedEffect
        if (hasRenderedFirstFrame || !isPlaying || isBuffering) return@LaunchedEffect
        delay(3_800L)
        if (!hasRenderedFirstFrame && playbackError == null && exoPlayer.playbackState == Player.STATE_READY && exoPlayer.isPlaying) {
            if (!isTvDevice && !useTextureViewFallback) {
                Log.w(PLAYER_TAG, "No video frame after 3.8s while audio playing on ${stream.label}; retrying with TextureView")
                preservedPositionMs = exoPlayer.currentPosition.coerceAtLeast(preservedPositionMs)
                blackScreenNotice = "Fixing blank video display..."
                useTextureViewFallback = true
            } else {
                val updatedBlackList = blackScreenFailedUrls + stream.url
                blackScreenFailedUrls = updatedBlackList
                val safeFallback = streams
                    .filter { it.url !in updatedBlackList && !it.format.equals("YOUTUBE", true) }
                    .sortedByDescending { opt ->
                        val is4k = HardwareCodecCapabilities.extractStreamHeight(opt) >= 2160
                        val is10Bit = HardwareCodecCapabilities.is10BitOrHdrStream(opt)
                        val isMp4OrHls = opt.format.equals("MP4", true) || opt.format.equals("HLS", true)
                        (if (!is4k) 100 else 0) + (if (!is10Bit) 50 else 0) + (if (isMp4OrHls) 20 else 0)
                    }
                    .firstOrNull { opt ->
                        HardwareCodecCapabilities.extractStreamHeight(opt) < HardwareCodecCapabilities.extractStreamHeight(stream) ||
                            !HardwareCodecCapabilities.is10BitOrHdrStream(opt)
                    }
                if (safeFallback != null) {
                    Log.w(PLAYER_TAG, "Persistent blank video frame; auto-switching to ${safeFallback.label}")
                    preservedPositionMs = exoPlayer.currentPosition.coerceAtLeast(preservedPositionMs)
                    blackScreenNotice = "4K display unsupported on this device — switched to ${safeFallback.quality.ifBlank { "HD" }}"
                    onSelectStream(safeFallback)
                } else if (latestOnStreamExhausted(stream, null)) {
                    blackScreenNotice = "Switched to compatible video server"
                }
            }
        }
    }

    LaunchedEffect(blackScreenNotice) {
        if (blackScreenNotice != null) {
            delay(4_500L)
            blackScreenNotice = null
        }
    }

    val externalSubsLoaded = externalSubCues.isNotEmpty()
    LaunchedEffect(exoPlayer, streamDialogueTranslateEnabled, effectiveCaption?.id, externalSubsLoaded) {
        val player = exoPlayer ?: return@LaunchedEffect
        runCatching { applyCaptionTrackSelection(player, effectiveCaption, streamDialogueTranslateEnabled, externalSubsLoaded) }
        if (!liveCueOverlayActive) {
            liveStreamCueRaw = ""
            liveStreamCueBangla = ""
        }
    }

    // Clear temporary 2x hold boost if playback error interrupts gesture
    LaunchedEffect(playbackError) {
        if (playbackError != null && isTempBoosted) {
            isTempBoosted = false
            exoPlayer?.playbackParameters = PlaybackParameters(playbackSpeed)
        }
    }

    // Auto-Play Next Episode countdown when current episode ends (guarded against double-dispatch)
    LaunchedEffect(isEnded, hasNextEpisode, autoPlayNextEpisode) {
        if (isEnded && hasNextEpisode && autoPlayNextEpisode && !nextEpisodeDispatched) {
            for (sec in 5 downTo 1) {
                nextEpisodeCountdownSec = sec
                delay(1000L)
                if (!isEnded) {
                    nextEpisodeCountdownSec = 0
                    return@LaunchedEffect
                }
            }
            nextEpisodeCountdownSec = 0
            if (!nextEpisodeDispatched) {
                nextEpisodeDispatched = true
                latestOnNextEpisode()
            }
        } else {
            nextEpisodeCountdownSec = 0
        }
    }

    // Pause cleanly if the user dismisses Android PiP window via X/swipe (ON_STOP fires before onPiPChanged(false)!)
    var wasInPipMode by remember { mutableStateOf(false) }
    LaunchedEffect(isInPipMode) {
        if (wasInPipMode && !isInPipMode && !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            if (!latestBackgroundAudio) {
                runCatching { exoPlayer?.pause() }
                runCatching { BackgroundPlaybackService.stop(context) }
            }
        }
        wasInPipMode = isInPipMode
    }

    var activeAudioSessionId by remember(exoPlayer) {
        mutableIntStateOf(exoPlayer?.audioSessionId ?: C.AUDIO_SESSION_ID_UNSET)
    }

    // Hardware Dolby Spatial Audio (only attached when user explicitly enables a DSP profile or boost)
    DisposableEffect(exoPlayer, activeAudioSessionId, audioBoostLevel, dolbyAudioProfile, isTvDevice, isLowRamDevice) {
        if (exoPlayer == null || activeAudioSessionId == 0 || activeAudioSessionId == C.AUDIO_SESSION_ID_UNSET) {
            return@DisposableEffect onDispose { }
        }
        val audioHandle = DolbyAudioEngine.attach(
            audioSessionId = activeAudioSessionId,
            profile = dolbyAudioProfile,
            boostLevel = audioBoostLevel,
            isTvOrLowRam = isTvDevice || isLowRamDevice
        )
        onDispose {
            audioHandle.release()
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) {
            return@DisposableEffect onDispose { }
        }
        activeAudioSessionId = exoPlayer.audioSessionId
        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                activeAudioSessionId = audioSessionId
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
                if (blackScreenNotice == "Fixing blank video display...") {
                    blackScreenNotice = null
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                isEnded = state == Player.STATE_ENDED
                if (state == Player.STATE_READY) {
                    playbackError = null
                    runCatching {
                        if (exoPlayer.volume < 0.99f) exoPlayer.volume = 1f
                    }
                    if (!recordedTtffForAttempt) {
                        recordedTtffForAttempt = true
                        val actualTtffMs = (android.os.SystemClock.elapsedRealtime() - playbackAttemptStartMs).coerceIn(50L, 15_000L)
                        ServerHealthScorer.recordSuccess(activeProfile.url, actualTtffMs)
                    }
                    val isHakuna = activeProfile.url.contains(".hakunaymatata.com", ignoreCase = true) ||
                        activeProfile.url.contains(".aoneroom.com", ignoreCase = true)
                    if (isHakuna && activeProfile.engine != TransportEngine.CHROMIUM_WEBVIEW) {
                        lastWorkingHakunaEngine = activeProfile.engine
                    }
                    val dur = exoPlayer.duration
                    if (dur > 0L) {
                        durationMs = dur
                        val isOffline = stream.format.equals("OFFLINE", ignoreCase = true)
                        val isLive = stream.format.equals("LIVE", ignoreCase = true)
                        val isMbCdn = isHakuna ||
                            activeProfile.url.contains("inmoviebox.com", ignoreCase = true) ||
                            stream.url.contains("hakunaymatata.com", ignoreCase = true) ||
                            stream.url.contains("aoneroom.com", ignoreCase = true) ||
                            stream.url.contains("inmoviebox.com", ignoreCase = true)
                        val isTrailerOrShort = stream.label.contains("Trailer", ignoreCase = true) ||
                            latestTitle.contains("Trailer", ignoreCase = true)
                        if (isMbCdn && !isOffline && !isLive && !isYouTubeMode && !isWebViewMode && !isTrailerOrShort &&
                            checkedTrapOrPreviewUrls.add(stream.url)
                        ) {
                            when {
                                // MovieBox 21-23s anti-scraper "This version will be discontinued soon" decoy clip
                                dur in 10_000L..45_000L -> {
                                    Log.w(PLAYER_TAG, "Detected MovieBox decoy notice clip (${dur}ms); stopping & switching server")
                                    runCatching {
                                        exoPlayer.playWhenReady = false
                                        exoPlayer.pause()
                                        exoPlayer.stop()
                                    }
                                    isPlaying = false
                                    isBuffering = false
                                    if (!latestOnStreamExhausted(stream, 451)) {
                                        playbackError = Triple(
                                            "Notice Video Blocked",
                                            "This server returned a discontinued-version notice clip instead of the movie. Searching or try another server.",
                                            451
                                        )
                                    }
                                }
                                // MovieBox exact 15:00 (900s) limited guest preview
                                dur in 895_000L..905_000L -> {
                                    Log.w(PLAYER_TAG, "Detected MovieBox 15:00 limited preview (${dur}ms); trying full server")
                                    latestOnStreamExhausted(stream, 402)
                                }
                            }
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    runCatching {
                        if (exoPlayer.volume < 0.99f) exoPlayer.volume = 1f
                    }
                }
                PipPlaybackBridge.onPlaybackStateChanged?.invoke(playing)
                BackgroundPlaybackService.updateIfRunning(
                    context = context,
                    title = latestTitle,
                    subtitle = latestSubtitle,
                    isPlaying = playing,
                    artworkUrl = latestArtworkUrl,
                    positionMs = runCatching { exoPlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(0L),
                    durationMs = runCatching { exoPlayer.duration.coerceAtLeast(0L) }.getOrDefault(0L)
                )
            }

            override fun onTracksChanged(tracks: Tracks) {
                // 1) Enumerate all embedded multi-audio tracks (Bangla / Hindi / English / Japanese in HLS/MKV)
                runCatching {
                    val foundAudio = mutableListOf<EmbeddedAudioTrack>()
                    var groupIdx = 0
                    for (group in tracks.groups) {
                        if (group.type == C.TRACK_TYPE_AUDIO) {
                            for (idx in 0 until group.length) {
                                if (!group.isTrackSupported(idx)) continue
                                val fmt = group.getTrackFormat(idx)
                                val langCode = fmt.language.orEmpty().trim()
                                val prettyLang = when (langCode.lowercase(java.util.Locale.US)) {
                                    "bn", "ben" -> "Bangla"
                                    "hi", "hin" -> "Hindi"
                                    "en", "eng" -> "English"
                                    "ja", "jpn" -> "Japanese"
                                    "ko", "kor" -> "Korean"
                                    "ta", "tam" -> "Tamil"
                                    "te", "tel" -> "Telugu"
                                    "ml", "mal" -> "Malayalam"
                                    "kn", "kan" -> "Kannada"
                                    "es", "spa" -> "Spanish"
                                    "fr", "fre", "fra" -> "French"
                                    "zh", "chi", "zho" -> "Chinese"
                                    "ar", "ara" -> "Arabic"
                                    "ur", "urd" -> "Urdu"
                                    "", "und" -> ""
                                    else -> runCatching {
                                        java.util.Locale(langCode).getDisplayLanguage(java.util.Locale.ENGLISH)
                                            .replaceFirstChar { it.uppercase() }
                                    }.getOrDefault(langCode.uppercase())
                                }
                                val rawLabel = fmt.label.orEmpty().trim()
                                val displayLabel = when {
                                    rawLabel.isNotBlank() && prettyLang.isNotBlank() &&
                                        !rawLabel.contains(prettyLang, ignoreCase = true) -> "$prettyLang ($rawLabel)"
                                    rawLabel.isNotBlank() -> rawLabel
                                    prettyLang.isNotBlank() -> prettyLang
                                    else -> "Audio Track ${foundAudio.size + 1}"
                                }
                                val chTag = when {
                                    fmt.channelCount >= 6 -> "5.1 Surround"
                                    fmt.channelCount == 2 -> "Stereo"
                                    fmt.channelCount == 1 -> "Mono"
                                    else -> ""
                                }
                                val codecTag = when {
                                    fmt.sampleMimeType?.contains("eac3", true) == true -> "Dolby Digital+"
                                    fmt.sampleMimeType?.contains("ac3", true) == true -> "Dolby AC-3"
                                    fmt.sampleMimeType?.contains("dts", true) == true -> "DTS"
                                    fmt.sampleMimeType?.contains("opus", true) == true -> "Opus"
                                    fmt.sampleMimeType?.contains("mp4a", true) == true -> "AAC"
                                    else -> ""
                                }
                                val detail = listOf(chTag, codecTag).filter { it.isNotBlank() }.joinToString(" • ")
                                foundAudio.add(
                                    EmbeddedAudioTrack(
                                        groupIndex = groupIdx,
                                        trackIndex = idx,
                                        label = displayLabel,
                                        languageCode = langCode,
                                        detailTag = detail,
                                        isSelected = group.isTrackSelected(idx)
                                    )
                                )
                            }
                        }
                        groupIdx++
                    }
                    embeddedAudioTracks = foundAudio
                }

                val activeCap = latestEffectiveCaption ?: return
                // External subtitles are rendered exclusively via Compose overlay (externalSubCues);
                // keep ExoPlayer's embedded text tracks disabled to prevent double English+Bangla captions.
                if (activeCap.url.isNotBlank()) return
                val expectedId = "cinedor_sub_${activeCap.id}"
                runCatching {
                    for (group in tracks.groups) {
                        if (group.type != C.TRACK_TYPE_TEXT) continue
                        for (idx in 0 until group.length) {
                            val fmt = group.getTrackFormat(idx)
                            val isTargetExternal = fmt.id?.contains(expectedId) == true ||
                                (fmt.label == activeCap.label && fmt.language == activeCap.language.ifBlank { "bn" })
                            if (isTargetExternal) {
                                if (!group.isTrackSelected(idx)) {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, idx))
                                        .build()
                                }
                                return
                            }
                        }
                    }
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                val activeCap = latestEffectiveCaption
                val shouldLiveTranslate = latestStreamDialogueTranslateEnabled &&
                    (activeCap == null || !BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(activeCap))
                if (!shouldLiveTranslate) return

                val joined = cueGroup.cues
                    .mapNotNull { it.text?.toString()?.trim() }
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                if (joined.isBlank()) {
                    liveStreamCueRaw = ""
                    liveStreamCueBangla = ""
                    return
                }
                if (BanglaSubtitleEngine.hasBengaliScript(joined)) {
                    liveStreamCueRaw = ""
                    liveStreamCueBangla = joined
                    return
                }
                liveStreamCueRaw = joined
                scope.launch {
                    val translated = runCatching {
                        BanglaSubtitleEngine.translateTextToBengali(joined)
                    }.getOrDefault("")
                    if (liveStreamCueRaw == joined && translated.isNotBlank()) {
                        liveStreamCueBangla = translated
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val httpCode = findHttpStatusCode(error)
                val failedUrl = findFailedRequestUrl(error)
                val detailed = describePlaybackError(error)
                ServerHealthScorer.recordFailure(activeProfile.url, httpCode)
                Log.w(PLAYER_TAG, "Playback error on ${activeProfile.name} (${stream.url}): HTTP=$httpCode ${detailed.first}")

                val currentCap = latestEffectiveCaption
                val failedOnCaption = currentCap != null &&
                    !failedUrl.isNullOrBlank() &&
                    failedUrl.equals(currentCap.url, ignoreCase = true)
                if (currentCap != null && !captionBypassed && failedOnCaption) {
                    captionBypassed = true
                    return
                }

                // Auto-recover from audio/hardware decoder init failures by switching to FFmpeg/software audio decoding
                val isDecoderOrAudioFailure = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
                if (isDecoderOrAudioFailure && !preferSoftwareAudioDecoder) {
                    Log.w(PLAYER_TAG, "Audio/decoder failure (${error.errorCode}); retrying with FFmpeg software audio decoder")
                    preferSoftwareAudioDecoder = true
                    return
                }

                // This exact stream URL failed: clear it from FastLoad memory so next load re-probes
                FastLoadCache.forgetUrl(activeProfile.url)

                // Skip redundant HTTP transport retries on fatal decoder failures once software decoder was already tried
                val isUnrecognizedContainer = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ||
                    error.cause?.message?.contains("None of the available extractors", ignoreCase = true) == true
                if ((isUnrecognizedContainer || isDecoderOrAudioFailure) && latestOnStreamExhausted(stream, httpCode)) {
                    return
                }

                if (!isUnrecognizedContainer && !isDecoderOrAudioFailure &&
                    (httpCode == null || httpCode in setOf(426, 428, 429, 403, 401, 502, 503)) &&
                    profileIndex < profiles.lastIndex
                ) {
                    profileIndex += 1
                    return
                }

                if (latestOnStreamExhausted(stream, httpCode)) {
                    return
                }

                isBuffering = false
                isPlaying = false
                playbackError = detailed
            }
        }
        exoPlayer.addListener(listener)
        PipPlaybackBridge.onTogglePlayPause = {
            runCatching {
                if (exoPlayer.isPlaying) {
                    exoPlayer.pause()
                } else {
                    if (exoPlayer.playbackState == Player.STATE_ENDED) {
                        exoPlayer.seekTo(0L)
                    }
                    exoPlayer.play()
                }
            }
        }
        PipPlaybackBridge.onSeekBy = { deltaMs ->
            runCatching {
                val dur = exoPlayer.duration
                val rawTarget = (exoPlayer.currentPosition + deltaMs).coerceAtLeast(0L)
                val clamped = if (dur > 0L) rawTarget.coerceAtMost(dur) else rawTarget
                exoPlayer.seekTo(clamped)
            }
        }
        PipPlaybackBridge.onSeekTo = { targetMs ->
            runCatching {
                val dur = exoPlayer.duration
                val clamped = if (dur > 0L) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
                exoPlayer.seekTo(clamped)
            }
        }
        PipPlaybackBridge.onStopBackgroundPlayback = {
            runCatching { exoPlayer.pause() }
        }
        PipPlaybackBridge.onPauseForDownload = {
            runCatching {
                if (exoPlayer.isPlaying || exoPlayer.playWhenReady) {
                    exoPlayer.pause()
                }
            }
        }
        runCatching {
            PipPlaybackBridge.onPlaybackStateChanged?.invoke(exoPlayer.isPlaying || exoPlayer.playWhenReady)
        }

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            var ctxRef: Context = context
            while (ctxRef is android.content.ContextWrapper && ctxRef !is android.app.Activity) {
                ctxRef = ctxRef.baseContext
            }
            val hostActivity = ctxRef as? android.app.Activity
            val inAndroidPip = latestIsInPipMode ||
                (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N &&
                    hostActivity?.isInPictureInPictureMode == true)
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    // Save playback position on pause, NEVER pause here so PiP plays continuously
                    runCatching {
                        val pos = exoPlayer.currentPosition
                        val dur = exoPlayer.duration
                        if (dur > 0L && pos > 0L) {
                            latestOnProgressUpdate(pos, dur, true)
                        }
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    runCatching {
                        val pos = exoPlayer.currentPosition
                        val dur = exoPlayer.duration
                        if (dur > 0L && pos > 0L) {
                            latestOnProgressUpdate(pos, dur, true)
                        }
                        // Keep playing with Foreground Media Service when Screen-Off Audio is ON
                        if (!inAndroidPip && !latestBackgroundAudio) {
                            exoPlayer.pause()
                            BackgroundPlaybackService.stop(context)
                        } else if (!inAndroidPip && latestBackgroundAudio && (exoPlayer.isPlaying || exoPlayer.playWhenReady)) {
                            BackgroundPlaybackService.startOrUpdate(
                                context = context,
                                title = latestTitle,
                                subtitle = latestSubtitle,
                                isPlaying = exoPlayer.isPlaying,
                                artworkUrl = latestArtworkUrl,
                                positionMs = pos.coerceAtLeast(0L),
                                durationMs = dur.coerceAtLeast(0L)
                            )
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            PipPlaybackBridge.onTogglePlayPause = null
            PipPlaybackBridge.onSeekBy = null
            PipPlaybackBridge.onSeekTo = null
            PipPlaybackBridge.onNextEpisode = null
            PipPlaybackBridge.onStopBackgroundPlayback = null
            PipPlaybackBridge.onPauseForDownload = null
            PipPlaybackBridge.onPlaybackStateChanged?.invoke(false)
            // Do NOT kill BackgroundPlaybackService while background-audio is active and playing (e.g. auto-next episode or retry)
            val keepBgFgsAlive = latestBackgroundAudio && !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!keepBgFgsAlive) {
                runCatching { BackgroundPlaybackService.stop(context) }
            }
            runCatching {
                val pos = exoPlayer.currentPosition
                val dur = exoPlayer.duration
                if (pos > 0L) {
                    preservedPositionMs = pos
                }
                if (dur > 0L && pos > 0L) {
                    latestOnProgressUpdate(pos, dur, true)
                }
            }
            runCatching { lifecycleOwner.lifecycle.removeObserver(lifecycleObserver) }
            runCatching { exoPlayer.removeListener(listener) }
            runCatching { exoPlayer.release() }
        }
    }

    var playerControlsShown by remember { mutableStateOf(true) }
    val latestPlayerControlsShown by rememberUpdatedState(playerControlsShown)
    val latestHasExternalSubs by rememberUpdatedState(externalSubCues.isNotEmpty())
    val latestLiveCueActive by rememberUpdatedState(liveCueOverlayActive)

    LaunchedEffect(exoPlayer, stream.url, initialPositionMs) {
        if (exoPlayer == null) return@LaunchedEffect
        var lastSavedAtMs = System.currentTimeMillis()
        // Never mute at start: audio must begin immediately for every source/server.
        runCatching { exoPlayer.volume = 1f }
        while (true) {
            val pos = runCatching { exoPlayer.currentPosition.coerceAtLeast(0L) }.getOrDefault(currentPositionMs)
            val buf = runCatching { exoPlayer.bufferedPosition.coerceAtLeast(0L) }.getOrDefault(bufferedPositionMs)
            val dur = runCatching { exoPlayer.duration }.getOrDefault(durationMs)
            val needsFineTicks = latestPlayerControlsShown || latestHasExternalSubs || latestLiveCueActive
            if (needsFineTicks) {
                currentPositionMs = pos
                bufferedPositionMs = buf
            } else if (kotlin.math.abs(pos - currentPositionMs) >= 1_000L) {
                currentPositionMs = pos
                bufferedPositionMs = buf
            }
            if (dur > 0L && dur != durationMs) durationMs = dur
            if (pos > 0L) preservedPositionMs = pos

            val now = System.currentTimeMillis()
            if (exoPlayer.isPlaying && dur > 0L && now - lastSavedAtMs >= 8_000L) {
                lastSavedAtMs = now
                latestOnProgressUpdate(pos, dur, false)
            }
            val pollDelayMs = when {
                needsFineTicks && isTvDevice -> 300L
                needsFineTicks -> 250L
                isTvDevice -> 1_000L
                else -> 900L
            }
            delay(pollDelayMs)
        }
    }

    // Independent Sleep Timer (survives caption/quality switches)
    val latestExoPlayer by rememberUpdatedState(exoPlayer)
    val latestWebView by rememberUpdatedState(webViewRef)
    val latestYtWebView by rememberUpdatedState(ytWebViewRef)

    // Wire PiP RemoteAction & Foreground Background Audio controls for YouTube mode as well
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    DisposableEffect(isYouTubeMode, ytWebViewRef) {
        if (!isYouTubeMode || ytWebViewRef == null) {
            return@DisposableEffect onDispose { }
        }
        val ytWv = ytWebViewRef
        PipPlaybackBridge.onTogglePlayPause = {
            ytWv?.evaluateJavascript("if(window.ytTogglePlay){window.ytTogglePlay();}", null)
        }
        PipPlaybackBridge.onSeekBy = { deltaMs ->
            val sec = deltaMs / 1000.0
            ytWv?.evaluateJavascript("if(window.ytSeekBy){window.ytSeekBy($sec);}", null)
        }
        PipPlaybackBridge.onSeekTo = { targetMs ->
            val sec = targetMs / 1000.0
            ytWv?.evaluateJavascript("if(window.ytSeekTo){window.ytSeekTo($sec);}", null)
        }
        PipPlaybackBridge.onStopBackgroundPlayback = {
            ytWv?.evaluateJavascript("if(window.ytPause){window.ytPause();}", null)
        }
        PipPlaybackBridge.onPauseForDownload = {
            ytWv?.evaluateJavascript("if(window.ytPause){window.ytPause();}", null)
        }
        PipPlaybackBridge.onPlaybackStateChanged?.invoke(isPlaying)
        val ytLifecycleObserver = LifecycleEventObserver { _, event ->
            var ctxRef: Context = context
            while (ctxRef is android.content.ContextWrapper && ctxRef !is android.app.Activity) {
                ctxRef = ctxRef.baseContext
            }
            val hostActivity = ctxRef as? android.app.Activity
            val inAndroidPip = latestIsInPipMode ||
                (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N &&
                    hostActivity?.isInPictureInPictureMode == true)
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (!inAndroidPip && latestBackgroundAudio && latestIsPlaying) {
                        BackgroundPlaybackService.startOrUpdate(
                            context = context,
                            title = latestTitle,
                            subtitle = latestSubtitle,
                            isPlaying = true,
                            artworkUrl = latestArtworkUrl,
                            positionMs = currentPositionMs,
                            durationMs = durationMs
                        )
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(ytLifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(ytLifecycleObserver)
            PipPlaybackBridge.onTogglePlayPause = null
            PipPlaybackBridge.onSeekBy = null
            PipPlaybackBridge.onSeekTo = null
            PipPlaybackBridge.onStopBackgroundPlayback = null
            PipPlaybackBridge.onPauseForDownload = null
            PipPlaybackBridge.onPlaybackStateChanged?.invoke(false)
            BackgroundPlaybackService.stop(context)
        }
    }

    // Wire PipPlaybackBridge for Chromium WebView fallback mode so mini-popup, PiP, and Pause-on-Download work seamlessly
    DisposableEffect(isWebViewMode, webViewRef) {
        if (!isWebViewMode || webViewRef == null) {
            return@DisposableEffect onDispose { }
        }
        val cw = webViewRef
        PipPlaybackBridge.onTogglePlayPause = {
            cw?.evaluateJavascript("if(window.cwTogglePlay){window.cwTogglePlay();}", null)
        }
        PipPlaybackBridge.onSeekBy = { deltaMs ->
            val targetSec = ((currentPositionMs + deltaMs).coerceAtLeast(0L)) / 1000.0
            cw?.evaluateJavascript("if(window.cwSeekTo){window.cwSeekTo($targetSec);}", null)
        }
        PipPlaybackBridge.onSeekTo = { targetMs ->
            val sec = targetMs.coerceAtLeast(0L) / 1000.0
            cw?.evaluateJavascript("if(window.cwSeekTo){window.cwSeekTo($sec);}", null)
        }
        PipPlaybackBridge.onStopBackgroundPlayback = {
            cw?.evaluateJavascript("var v=document.querySelector('video');if(v&&!v.paused){v.pause();}", null)
        }
        PipPlaybackBridge.onPauseForDownload = {
            cw?.evaluateJavascript("var v=document.querySelector('video');if(v&&!v.paused){v.pause();}", null)
        }
        PipPlaybackBridge.onPlaybackStateChanged?.invoke(isPlaying)
        onDispose {
            PipPlaybackBridge.onTogglePlayPause = null
            PipPlaybackBridge.onSeekBy = null
            PipPlaybackBridge.onSeekTo = null
            PipPlaybackBridge.onStopBackgroundPlayback = null
            PipPlaybackBridge.onPauseForDownload = null
            PipPlaybackBridge.onPlaybackStateChanged?.invoke(false)
        }
    }

    // Keep System Media Card (Notification Shade & Lock Screen) live with poster, play/pause & seekbar
    LaunchedEffect(
        backgroundAudioEnabled,
        isInPipMode,
        playbackError,
        isPlaying,
        title,
        subtitle,
        artworkUrl,
        durationMs,
        hasNextEpisode
    ) {
        PipPlaybackBridge.onNextEpisode = if (hasNextEpisode) ({ latestOnNextEpisode() }) else null
        if (!backgroundAudioEnabled || isInPipMode || playbackError != null) {
            if (!backgroundAudioEnabled || isInPipMode) {
                BackgroundPlaybackService.stop(context)
            }
            return@LaunchedEffect
        }
        // Android 12-16 (targetSdk 36) requires starting mediaPlayback FGS while the Activity is in foreground!
        // When backgroundAudioEnabled is ON and actively playing, start/update FGS proactively while foregrounded
        // so leaving the app / locking the screen NEVER throws ForegroundServiceStartNotAllowedException.
        if (isPlaying || BackgroundPlaybackService.isServiceRunning) {
            BackgroundPlaybackService.startOrUpdate(
                context = context,
                title = latestTitle,
                subtitle = latestSubtitle,
                isPlaying = isPlaying,
                artworkUrl = latestArtworkUrl,
                positionMs = currentPositionMs,
                durationMs = durationMs
            )
        }
        if (isPlaying) {
            while (true) {
                delay(2500L)
                if (BackgroundPlaybackService.isServiceRunning) {
                    BackgroundPlaybackService.updateIfRunning(
                        context = context,
                        title = latestTitle,
                        subtitle = latestSubtitle,
                        isPlaying = true,
                        artworkUrl = latestArtworkUrl,
                        positionMs = currentPositionMs,
                        durationMs = durationMs
                    )
                }
            }
        }
    }

    LaunchedEffect(sleepTimerMinutes) {
        if (sleepTimerMinutes <= 0) {
            sleepRemainingSec = 0
            return@LaunchedEffect
        }
        sleepRemainingSec = sleepTimerMinutes * 60
        while (sleepRemainingSec > 0) {
            delay(1000L)
            if (isPlaying) {
                sleepRemainingSec = (sleepRemainingSec - 1).coerceAtLeast(0)
            }
        }
        latestExoPlayer?.pause()
        latestWebView?.evaluateJavascript("var v=document.getElementById('v');if(v){v.pause();}", null)
        latestYtWebView?.evaluateJavascript("if(window.ytPause){window.ytPause();}", null)
        sleepTimerMinutes = 0
    }

    // Clean Cinema Pause & Startup Shield for YouTube (hides YouTube's forced pause/load chrome)
    LaunchedEffect(isYouTubeMode, isPlaying, isBuffering, isEnded, ytHasPlayedOnce) {
        if (!isYouTubeMode) {
            ytCoverVisible = false
            return@LaunchedEffect
        }
        if (!isPlaying || isEnded || !ytHasPlayedOnce) {
            ytCoverVisible = true
        } else if (!isBuffering) {
            // Fast settle delay so video appears almost immediately while masking YouTube's fade-out
            delay(if (currentPositionMs < 3_500L) 350L else 220L)
            ytCoverVisible = false
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
    ) {
        var lastWebProgressSaveMs by remember { mutableLongStateOf(0L) }
        if (isYouTubeMode) {
            YouTubeEmbedPlayerView(
                embedUrl = activeProfile.url,
                initialPositionMs = preservedPositionMs,
                playbackSpeed = playbackSpeed,
                backgroundAudioEnabled = backgroundAudioEnabled,
                keepScreenAwake = (isPlaying || isBuffering) && !isEnded && playbackError == null,
                onWebViewReady = { ytWebViewRef = it },
                onReady = { durMs ->
                    isBuffering = false
                    playbackError = null
                    if (durMs > 0L) durationMs = durMs
                },
                onStateChanged = { playing, buffering, ended ->
                    isPlaying = playing
                    isBuffering = buffering
                    isEnded = ended
                    if (playing) ytHasPlayedOnce = true
                    PipPlaybackBridge.onPlaybackStateChanged?.invoke(playing)
                },
                onProgress = { posMs, durMs, bufMs ->
                    currentPositionMs = posMs
                    if (durMs > 0L) durationMs = durMs
                    if (bufMs > 0L) bufferedPositionMs = bufMs
                    if (posMs > 0L) preservedPositionMs = posMs
                    if (posMs > 500L) ytHasPlayedOnce = true
                    val nowMs = System.currentTimeMillis()
                    if (durMs > 0L && posMs > 0L && nowMs - lastWebProgressSaveMs >= 8_000L) {
                        lastWebProgressSaveMs = nowMs
                        latestOnProgressUpdate(posMs, durMs, false)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Cinema OLED Shield masks YouTube's forced pause/load title, logo, share & related cards
            AnimatedVisibility(
                visible = ytCoverVisible && !isInPipMode,
                enter = fadeIn(tween(100)),
                exit = fadeOut(tween(240)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xF8000000),
                                    Color(0xEE000000),
                                    Color(0xFA000000)
                                )
                            )
                        )
                )
            }
        } else if (isWebViewMode) {
            val webInitialPosMs = remember(activeProfile.url, retryNonce) { preservedPositionMs }
            ChromiumFallbackVideoView(
                streamUrl = activeProfile.url,
                referer = activeProfile.referer ?: MovieBoxDirectClient.DEFAULT_REFERER,
                initialPositionMs = webInitialPosMs,
                playbackSpeed = playbackSpeed,
                onWebViewReady = { webViewRef = it },
                onPlaying = {
                    isPlaying = true
                    isBuffering = false
                    isEnded = false
                    playbackError = null
                    PipPlaybackBridge.onPlaybackStateChanged?.invoke(true)
                },
                onPaused = {
                    isPlaying = false
                    isBuffering = false
                    PipPlaybackBridge.onPlaybackStateChanged?.invoke(false)
                },
                onEnded = {
                    isPlaying = false
                    isBuffering = false
                    isEnded = true
                    PipPlaybackBridge.onPlaybackStateChanged?.invoke(false)
                },
                onBuffering = { buffering ->
                    isBuffering = buffering
                },
                onProgress = { posMs, durMs, bufMs ->
                    currentPositionMs = posMs
                    if (durMs > 0L) durationMs = durMs
                    if (bufMs > 0L) bufferedPositionMs = bufMs
                    if (posMs > 0L) preservedPositionMs = posMs
                    val nowMs = System.currentTimeMillis()
                    if (durMs > 0L && posMs > 0L && nowMs - lastWebProgressSaveMs >= 8_000L) {
                        lastWebProgressSaveMs = nowMs
                        latestOnProgressUpdate(posMs, durMs, false)
                    }
                },
                onError = { errDetail ->
                    Log.w(PLAYER_TAG, "Chromium fallback player failed on ${stream.url}: $errDetail | lastDiag=$lastCdnErrorDiagnostic")
                    val isCdn426 = lastCdnErrorDiagnostic.contains("HTTP 426", ignoreCase = true)
                    val code = if (isCdn426) 426 else null
                    if (!latestOnStreamExhausted(stream, code)) {
                        isBuffering = false
                        val diagLine = when {
                            lastCdnErrorDiagnostic.isNotBlank() -> lastCdnErrorDiagnostic
                            errDetail.contains("media_err_4", ignoreCase = true) ->
                                "Video format unsupported by this mirror — try switching server or quality."
                            else -> "Player error: $errDetail"
                        }
                        playbackError = if (isCdn426) {
                            Triple(
                                "CDN Mirror Rejected Link (HTTP 426)",
                                "This video mirror rejected the current link. Tap Refresh Stream or switch quality/server below.\n$diagLine",
                                426
                            )
                        } else {
                            Triple(
                                "Stream Unavailable or Unsupported",
                                "This link could not be played right now. Tap Refresh Stream or pick another channel/quality.\n$diagLine",
                                403
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else if (exoPlayer != null) {
            val targetResizeMode = when (resizeOption) {
                VideoResizeOption.ZOOM_OUT_85,
                VideoResizeOption.TV_SAFE_94,
                VideoResizeOption.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                VideoResizeOption.ZOOM,
                VideoResizeOption.ZOOM_115,
                VideoResizeOption.ZOOM_130,
                VideoResizeOption.ZOOM_150 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                VideoResizeOption.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            }
            val zoomScale = resizeOption.scaleFactor
            val banglaCaptionStyle = remember(subtitleColorKey, subtitlePillBg, subtitleFontKey, context) {
                val fgColor = SubtitleStyleOptions.argbForKey(subtitleColorKey)
                val bgColor = if (subtitlePillBg) 0xE0090C12.toInt() else android.graphics.Color.TRANSPARENT
                val captionTypeface = SubtitleStyleOptions.typefaceForKey(context, subtitleFontKey)
                CaptionStyleCompat(
                    fgColor,
                    bgColor,
                    android.graphics.Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                    android.graphics.Color.BLACK,
                    captionTypeface
                )
            }
            val controlsFloorPad = when {
                playerControlsShown && !isInPipMode && isTvDevice && isFullscreen -> 0.28f
                playerControlsShown && !isInPipMode && isFullscreen -> 0.24f
                playerControlsShown && !isInPipMode -> 0.28f
                else -> 0.0f
            }
            val baseSubBottomPad = maxOf(subtitlePosY.coerceIn(0.02f, 0.82f), controlsFloorPad)
            // Keep captions safely inside visible screen bounds when SurfaceView is zoomed > 100%
            val subBottomPad = if (isTvDevice && isFullscreen && zoomScale > 1.01f) {
                (baseSubBottomPad + (zoomScale - 1f) * 0.38f).coerceAtMost(0.82f)
            } else {
                baseSubBottomPad
            }
            val hasExternalSubOverlay = externalSubCues.isNotEmpty()
            val hideBuiltInSubtitleView = liveCueOverlayActive || hasExternalSubOverlay
            val subConfigKey = remember(banglaCaptionStyle, subBottomPad, activeSubtitleScale, hideBuiltInSubtitleView) {
                listOf(banglaCaptionStyle, subBottomPad, activeSubtitleScale, hideBuiltInSubtitleView)
            }
            var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
            LaunchedEffect(playerViewRef, isFullscreen, targetResizeMode, zoomScale, isTvDevice) {
                if (!isTvDevice) return@LaunchedEffect
                val pv = playerViewRef ?: return@LaunchedEffect
                fun forceSyncSurfaceBounds() {
                    pv.resizeMode = targetResizeMode
                    pv.requestLayout()
                    pv.videoSurfaceView?.requestLayout()
                    pv.invalidate()
                }
                pv.post { forceSyncSurfaceBounds() }
                delay(120L)
                pv.post { forceSyncSurfaceBounds() }
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
                // On Android TV fullscreen (SurfaceView): use clean fillMaxSize() at 1.0x; never apply graphicsLayer scale
                // to SurfaceView in inline preview (!isFullscreen) because hardware SurfaceView bleeds over controls below.
                val isScaledOnTv = kotlin.math.abs(zoomScale - 1.0f) >= 0.005f
                val videoZoomModifier = when {
                    isTvDevice && isFullscreen && isScaledOnTv -> Modifier.requiredSize(
                        width = maxWidth * zoomScale,
                        height = maxHeight * zoomScale
                    )
                    else -> Modifier.fillMaxSize()
                }
                key(useTextureViewFallback) {
                    AndroidView(
                        factory = { ctx ->
                            val layoutRes = if (useTextureViewFallback) {
                                R.layout.cinedor_player_view_texture
                            } else {
                                R.layout.cinedor_player_view
                            }
                            val inflatedPlayerView = runCatching {
                                LayoutInflater.from(ctx).inflate(layoutRes, null, false) as PlayerView
                            }.getOrElse { err ->
                                Log.e(PLAYER_TAG, "PlayerView inflate failed (${err.javaClass.simpleName}): ${err.message}")
                                PlayerView(ctx)
                            }
                            inflatedPlayerView.apply {
                                player = exoPlayer
                                keepScreenOn = true
                                useController = false
                                isClickable = false
                                isFocusable = false
                                isFocusableInTouchMode = false
                                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                                resizeMode = targetResizeMode
                                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                                subtitleView?.apply {
                                    setApplyEmbeddedStyles(false)
                                    setApplyEmbeddedFontSizes(false)
                                    setStyle(banglaCaptionStyle)
                                    setBottomPaddingFraction(subBottomPad)
                                    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * activeSubtitleScale)
                                    visibility = if (hideBuiltInSubtitleView) View.GONE else View.VISIBLE
                                }
                                tag = subConfigKey
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                playerViewRef = this
                            }
                        },
                        update = { view ->
                            if (playerViewRef !== view) {
                                playerViewRef = view
                            }
                            if (view.player != exoPlayer) {
                                view.player = exoPlayer
                            }
                            val wantScreenOn = isPlaying && playbackError == null
                            if (view.keepScreenOn != wantScreenOn) {
                                view.keepScreenOn = wantScreenOn
                            }
                            if (view.resizeMode != targetResizeMode) {
                                view.resizeMode = targetResizeMode
                                view.requestLayout()
                                view.videoSurfaceView?.requestLayout()
                            }
                            if (view.tag != subConfigKey) {
                                view.tag = subConfigKey
                                view.subtitleView?.apply {
                                    setApplyEmbeddedStyles(false)
                                    setApplyEmbeddedFontSizes(false)
                                    setStyle(banglaCaptionStyle)
                                    setBottomPaddingFraction(subBottomPad)
                                    setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * activeSubtitleScale)
                                    visibility = if (hideBuiltInSubtitleView) View.GONE else View.VISIBLE
                                }
                            }
                        },
                        onRelease = { view ->
                            if (playerViewRef === view) {
                                playerViewRef = null
                            }
                            view.player = null
                        },
                        modifier = videoZoomModifier
                    )
                }
            }
        }

        // Software Brightness Dimmer Overlay over video frame (guarantees visible Brightness control on Android TV / HDMI!)
        val softwareDimAlpha = if (isTvDevice) {
            ((1f - softwareBrightnessLevel) * 0.78f).coerceIn(0f, 0.78f)
        } else {
            0f
        }
        if (softwareDimAlpha > 0.01f && !isInPipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = softwareDimAlpha))
            )
        }

        val noticeText = blackScreenNotice
        if (!noticeText.isNullOrBlank() && !isInPipMode && playbackError == null) {
            Surface(
                shape = CircleShape,
                color = Color(0xDC000000),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (isFullscreen) 18.dp else 10.dp)
                    .border(0.75.dp, GlassHairline, CircleShape)
            ) {
                Text(
                    text = noticeText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = PureWhite,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        var slowNetworkHint by remember(stream.url, profileIndex, retryNonce) { mutableStateOf(false) }
        LaunchedEffect(isBuffering, playbackError, stream.url, profileIndex) {
            if (!isBuffering || playbackError != null || isYouTubeMode) {
                slowNetworkHint = false
                return@LaunchedEffect
            }
            delay(5_000L)
            if (isBuffering && playbackError == null) {
                slowNetworkHint = true
            }
        }

        if (isBuffering && playbackError == null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    color = PureWhite,
                    strokeWidth = 2.6.dp,
                    modifier = Modifier.size(34.dp)
                )
                val lighterFallback = remember(streams, stream.url) {
                    val curRes = HardwareCodecCapabilities.extractStreamHeight(stream)
                    streams
                        .filter { it.url != stream.url && !it.format.equals("YOUTUBE", true) }
                        .mapNotNull { opt ->
                            val r = HardwareCodecCapabilities.extractStreamHeight(opt)
                            if (r in 240 until curRes) r to opt else null
                        }
                        .maxByOrNull { it.first }
                        ?.second
                }
                if (slowNetworkHint && lighterFallback != null && !isInPipMode) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xDF000000),
                        modifier = Modifier
                            .border(0.75.dp, GlassHairline, CircleShape)
                            .tvFocusHighlight(CircleShape)
                            .clickable {
                                exoPlayer?.let { p ->
                                    if (p.currentPosition > 0L) preservedPositionMs = p.currentPosition
                                }
                                onSelectStream(lighterFallback)
                            }
                    ) {
                        Text(
                            text = "Slow net? Switch to ${lighterFallback.quality.ifBlank { "480p" }} Fast",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = PureWhite,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        val err = playbackError
        if (err != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.84f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ObsidianBackground.copy(alpha = 0.95f),
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = err.first,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = err.second,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        val needsFreshLink = err.third in setOf(429, 428, 426, 403, 401)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = PureWhite,
                            onClick = {
                                if (needsFreshLink) {
                                    latestOnRefreshStream()
                                } else {
                                    profileIndex = 0
                                    captionBypassed = false
                                    retryNonce += 1
                                }
                            },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp), CinemaRed)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = if (needsFreshLink) "Refresh stream" else "Retry playback",
                                    tint = OnPureWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (needsFreshLink) "Refresh Stream" else "Retry",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = OnPureWhite
                                )
                            }
                        }
                    }
                }
            }
        }

        // Smart Cinema Controls Overlay (hidden automatically in Picture-in-Picture or Mini-Popup mode)
        if (!isWebViewMode && !isYouTubeMode && playbackError == null && exoPlayer != null && !hidePlayerChrome) {
            CinedorPlayerControlsOverlay(
                title = title,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                currentPositionMs = currentPositionMs,
                bufferedPositionMs = bufferedPositionMs,
                durationMs = durationMs,
                isFullscreen = isFullscreen,
                playbackSpeed = playbackSpeed,
                resizeOption = resizeOption,
                sleepTimerMinutes = sleepTimerMinutes,
                sleepRemainingSec = sleepRemainingSec,
                hasNextEpisode = hasNextEpisode,
                streams = streams,
                selectedStream = stream,
                audioTracks = embeddedAudioTracks,
                onSelectAudioTrack = { chosen ->
                    runCatching {
                        if (chosen.languageCode.isNotBlank()) {
                            manualAudioLangCode = chosen.languageCode
                        }
                        val grp = exoPlayer.currentTracks.groups.getOrNull(chosen.groupIndex)
                        if (grp != null && grp.type == C.TRACK_TYPE_AUDIO) {
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .setOverrideForType(TrackSelectionOverride(grp.mediaTrackGroup, chosen.trackIndex))
                                .build()
                        }
                    }
                },
                dubOptions = dubOptions,
                currentDubLabel = currentDubLabel,
                onSelectDub = onSelectDub,
                captions = captions,
                selectedCaption = effectiveCaption,
                onBack = onBack,
                onTogglePlayPause = {
                    if (exoPlayer.playbackState == Player.STATE_ENDED) {
                        isEnded = false
                        exoPlayer.seekTo(0L)
                        exoPlayer.play()
                    } else if (exoPlayer.isPlaying) {
                        exoPlayer.pause()
                    } else {
                        exoPlayer.play()
                    }
                },
                onSeekTo = { targetMs ->
                    val liveDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                    val clamped = if (liveDur > 0L) targetMs.coerceIn(0L, liveDur) else targetMs.coerceAtLeast(0L)
                    exoPlayer.seekTo(clamped)
                    currentPositionMs = clamped
                    preservedPositionMs = clamped
                },
                onSeekBy = { deltaMs ->
                    val liveDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                    val target = (exoPlayer.currentPosition + deltaMs).coerceAtLeast(0L)
                    val clamped = if (liveDur > 0L) target.coerceAtMost(liveDur) else target
                    exoPlayer.seekTo(clamped)
                    currentPositionMs = clamped
                    preservedPositionMs = clamped
                },
                onSelectSpeed = { newSpeed ->
                    playbackSpeed = newSpeed
                    if (!isTempBoosted) {
                        exoPlayer.playbackParameters = PlaybackParameters(newSpeed)
                    }
                },
                onTempSpeedBoost = { active ->
                    isTempBoosted = active
                    val targetSpeed = if (active) 2.0f else playbackSpeed
                    exoPlayer.playbackParameters = PlaybackParameters(targetSpeed)
                },
                onSelectResize = { mode ->
                    resizeOption = mode
                },
                onSelectSleepTimer = { mins ->
                    sleepTimerMinutes = mins
                    sleepRemainingSec = mins * 60
                },
                onNextEpisode = onNextEpisode,
                onToggleFullscreen = onToggleFullscreen,
                onSelectStream = onSelectStream,
                onSelectCaption = { track ->
                    captionBypassed = false
                    onSelectCaption(track)
                },
                onOpenAddSubtitle = onOpenAddSubtitle,
                onTranslateCaptionToBangla = onTranslateCaptionToBangla,
                isTranslatingBangla = isTranslatingBangla,
                streamDialogueTranslateEnabled = streamDialogueTranslateEnabled,
                onToggleStreamDialogueTranslate = onToggleStreamDialogueTranslate,
                onTranslateMovieToBangla = onTranslateMovieToBangla,
                onEnterPip = onEnterPip,
                onControlsVisibilityChanged = { playerControlsShown = it },
                subtitleScale = activeSubtitleScale,
                subtitleColorKey = subtitleColorKey,
                subtitlePillBg = subtitlePillBg,
                subtitleFontKey = subtitleFontKey,
                subtitlePositionY = subtitlePosY,
                subtitlePositionX = subtitlePosX,
                onSelectSubtitlePosition = persistSubtitlePos,
                onSelectSubtitleScale = { activeSubtitleScale = it.coerceIn(0.50f, 3.00f) },
                onSelectSubtitleColor = { nextColor ->
                    subtitleColorKey = nextColor
                    playerPrefs.edit().putString("subtitle_color_key", nextColor).apply()
                },
                onToggleSubtitleBg = { nextBg ->
                    subtitlePillBg = nextBg
                    playerPrefs.edit().putBoolean("subtitle_pill_bg", nextBg).apply()
                },
                onSelectSubtitleFont = { nextFont ->
                    subtitleFontKey = nextFont
                    playerPrefs.edit().putString("subtitle_font_key", nextFont).apply()
                },
                subtitleOffsetMs = subtitleOffsetMs,
                onAdjustSubtitleOffset = { deltaMs ->
                    subtitleOffsetMs = if (deltaMs == 0L) 0L else (subtitleOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
                },
                backgroundAudioEnabled = backgroundAudioEnabled,
                onToggleBackgroundAudio = persistBackgroundAudio,
                audioBoostLevel = audioBoostLevel,
                onSelectAudioBoost = persistAudioBoost,
                dolbyAudioProfile = dolbyAudioProfile,
                onSelectDolbyProfile = persistDolbyProfile,
                allowSkipIntro = allowSkipIntro,
                initialResumeMs = initialPositionMs,
                onBrightnessLevelChanged = { softwareBrightnessLevel = it },
                diagnostics = playerDiagnostics,
                modifier = Modifier.fillMaxSize()
            )
        } else if ((isYouTubeMode || (isWebViewMode && playbackError == null)) && !hidePlayerChrome) {
            // Unified modern Apple TV+/Netflix controller for BOTH YouTube & Chromium WebView fallback
            CinedorPlayerControlsOverlay(
                title = title,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                currentPositionMs = currentPositionMs,
                bufferedPositionMs = bufferedPositionMs,
                durationMs = durationMs,
                isFullscreen = isFullscreen,
                playbackSpeed = playbackSpeed,
                resizeOption = resizeOption,
                sleepTimerMinutes = sleepTimerMinutes,
                sleepRemainingSec = sleepRemainingSec,
                hasNextEpisode = if (isWebViewMode) hasNextEpisode else false,
                allowSkipIntro = allowSkipIntro,
                streams = streams,
                selectedStream = stream,
                dubOptions = dubOptions,
                currentDubLabel = currentDubLabel,
                onSelectDub = onSelectDub,
                captions = if (isWebViewMode) captions else emptyList(),
                selectedCaption = if (isWebViewMode) effectiveCaption else null,
                onBack = onBack,
                onTogglePlayPause = {
                    if (isYouTubeMode) {
                        ytWebViewRef?.evaluateJavascript("if(window.ytTogglePlay){window.ytTogglePlay();}", null)
                    } else {
                        webViewRef?.evaluateJavascript("if(window.cwTogglePlay){window.cwTogglePlay();}", null)
                    }
                    isPlaying = !isPlaying
                },
                onSeekTo = { targetMs ->
                    val clamped = if (durationMs > 0L) targetMs.coerceIn(0L, durationMs) else targetMs.coerceAtLeast(0L)
                    currentPositionMs = clamped
                    preservedPositionMs = clamped
                    val sec = clamped / 1000.0
                    if (isYouTubeMode) {
                        ytWebViewRef?.evaluateJavascript("if(window.ytSeekTo){window.ytSeekTo($sec);}", null)
                    } else {
                        webViewRef?.evaluateJavascript("if(window.cwSeekTo){window.cwSeekTo($sec);}", null)
                    }
                },
                onSeekBy = { deltaMs ->
                    val raw = (currentPositionMs + deltaMs).coerceAtLeast(0L)
                    val clamped = if (durationMs > 0L) raw.coerceAtMost(durationMs) else raw
                    currentPositionMs = clamped
                    preservedPositionMs = clamped
                    val sec = clamped / 1000.0
                    if (isYouTubeMode) {
                        ytWebViewRef?.evaluateJavascript("if(window.ytSeekTo){window.ytSeekTo($sec);}", null)
                    } else {
                        webViewRef?.evaluateJavascript("if(window.cwSeekTo){window.cwSeekTo($sec);}", null)
                    }
                },
                onSelectSpeed = { newSpeed ->
                    playbackSpeed = newSpeed
                    if (!isTempBoosted) {
                        if (isYouTubeMode) {
                            ytWebViewRef?.evaluateJavascript("if(window.ytSetRate){window.ytSetRate($newSpeed);}", null)
                        } else {
                            webViewRef?.evaluateJavascript("if(window.cwSetRate){window.cwSetRate($newSpeed);}", null)
                        }
                    }
                },
                onTempSpeedBoost = { active ->
                    isTempBoosted = active
                    val targetSpeed = if (active) 2.0f else playbackSpeed
                    if (isYouTubeMode) {
                        ytWebViewRef?.evaluateJavascript("if(window.ytSetRate){window.ytSetRate($targetSpeed);}", null)
                    } else {
                        webViewRef?.evaluateJavascript("if(window.cwSetRate){window.cwSetRate($targetSpeed);}", null)
                    }
                },
                onSelectResize = { mode ->
                    resizeOption = mode
                    if (isYouTubeMode) {
                        val scale = when (mode) {
                            VideoResizeOption.ZOOM_OUT_85 -> 0.85f
                            VideoResizeOption.TV_SAFE_94 -> 0.94f
                            VideoResizeOption.FIT -> 1.0f
                            VideoResizeOption.ZOOM -> 1.18f
                            VideoResizeOption.ZOOM_115 -> 1.15f
                            VideoResizeOption.ZOOM_130 -> 1.30f
                            VideoResizeOption.ZOOM_150 -> 1.50f
                            VideoResizeOption.FILL -> 1.34f
                        }
                        ytWebViewRef?.evaluateJavascript("if(window.ytSetScale){window.ytSetScale($scale);}", null)
                    } else {
                        val fitMode = when (mode) {
                            VideoResizeOption.ZOOM_OUT_85,
                            VideoResizeOption.TV_SAFE_94,
                            VideoResizeOption.FIT -> "contain"
                            VideoResizeOption.FILL -> "fill"
                            VideoResizeOption.ZOOM,
                            VideoResizeOption.ZOOM_115,
                            VideoResizeOption.ZOOM_130,
                            VideoResizeOption.ZOOM_150 -> "cover"
                        }
                        webViewRef?.evaluateJavascript("if(window.cwSetFit){window.cwSetFit('$fitMode');}", null)
                    }
                },
                onSelectSleepTimer = { mins ->
                    sleepTimerMinutes = mins
                    sleepRemainingSec = mins * 60
                },
                onNextEpisode = if (isWebViewMode) onNextEpisode else ({}),
                onToggleFullscreen = onToggleFullscreen,
                onSelectStream = onSelectStream,
                onSelectCaption = { track ->
                    if (isWebViewMode) {
                        captionBypassed = false
                        onSelectCaption(track)
                    }
                },
                onOpenAddSubtitle = onOpenAddSubtitle,
                onTranslateCaptionToBangla = onTranslateCaptionToBangla,
                isTranslatingBangla = isTranslatingBangla,
                streamDialogueTranslateEnabled = streamDialogueTranslateEnabled,
                onToggleStreamDialogueTranslate = onToggleStreamDialogueTranslate,
                onTranslateMovieToBangla = onTranslateMovieToBangla,
                subtitleScale = activeSubtitleScale,
                subtitleColorKey = subtitleColorKey,
                subtitlePillBg = subtitlePillBg,
                subtitleFontKey = subtitleFontKey,
                subtitlePositionY = subtitlePosY,
                subtitlePositionX = subtitlePosX,
                onSelectSubtitlePosition = persistSubtitlePos,
                onSelectSubtitleScale = { activeSubtitleScale = it.coerceIn(0.50f, 3.00f) },
                onSelectSubtitleColor = { nextColor ->
                    subtitleColorKey = nextColor
                    playerPrefs.edit().putString("subtitle_color_key", nextColor).apply()
                },
                onToggleSubtitleBg = { nextBg ->
                    subtitlePillBg = nextBg
                    playerPrefs.edit().putBoolean("subtitle_pill_bg", nextBg).apply()
                },
                onSelectSubtitleFont = { nextFont ->
                    subtitleFontKey = nextFont
                    playerPrefs.edit().putString("subtitle_font_key", nextFont).apply()
                },
                subtitleOffsetMs = subtitleOffsetMs,
                onAdjustSubtitleOffset = { deltaMs ->
                    subtitleOffsetMs = if (deltaMs == 0L) 0L else (subtitleOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
                },
                onEnterPip = onEnterPip,
                onControlsVisibilityChanged = { playerControlsShown = it },
                backgroundAudioEnabled = backgroundAudioEnabled,
                onToggleBackgroundAudio = persistBackgroundAudio,
                initialResumeMs = initialPositionMs,
                onBrightnessLevelChanged = { softwareBrightnessLevel = it },
                modifier = Modifier.fillMaxSize()
            )
        } else if (playbackError != null) {
            // Ensure user can always exit cleanly when an error overlay is shown
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(48.dp)
                    .tvFocusHighlight(CircleShape)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = if (isFullscreen) "Exit fullscreen" else "Back",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (nextEpisodeCountdownSec > 0 && !hidePlayerChrome && playbackError == null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = if (isFullscreen) 64.dp else 54.dp)
                    .clip(CircleShape)
                    .background(GlassPillSurface)
                    .border(0.75.dp, GlassHairline, CircleShape)
                    .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Next episode in ${nextEpisodeCountdownSec}s",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(PureWhite)
                        .tvFocusHighlight(CircleShape, CinemaRed)
                        .clickable {
                            isEnded = false
                            nextEpisodeCountdownSec = 0
                            latestOnNextEpisode()
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Play Now",
                        style = MaterialTheme.typography.labelSmall,
                        color = OnPureWhite
                    )
                }
                Text(
                    text = "Cancel",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .tvFocusHighlight(CircleShape)
                        .clickable {
                            isEnded = false
                            nextEpisodeCountdownSec = 0
                        }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }

            val activeExternalSubText = remember(externalSubCues, currentPositionMs, subtitleOffsetMs) {
                findActiveCueText(externalSubCues, (currentPositionMs + subtitleOffsetMs).coerceAtLeast(0L))
            }
            if (!hidePlayerChrome && playbackError == null && (activeExternalSubText.isNotBlank() || liveCueOverlayActive)) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize()
                ) {
                    val containerW = constraints.maxWidth.coerceAtLeast(1).toFloat()
                    val containerH = constraints.maxHeight.coerceAtLeast(1).toFloat()
                    val minControlsBottomDp = when {
                        playerControlsShown && isFullscreen && isTvDevice -> 90.dp
                        playerControlsShown && isFullscreen -> 68.dp
                        playerControlsShown -> 56.dp
                        else -> 0.dp
                    }
                    val customBottomDp = maxHeight * subtitlePosY.coerceIn(0.0f, 0.85f)
                    val effectiveBottomDp = maxOf(customBottomDp, minControlsBottomDp)
                    val xOffsetPx = (containerW * subtitlePosX.coerceIn(-0.35f, 0.35f)).roundToInt()

                    if (activeExternalSubText.isNotBlank()) {
                        val subTextColor = SubtitleStyleOptions.composeColorForKey(subtitleColorKey)
                        val subTextFontFamily = SubtitleStyleOptions.composeFontFamily(subtitleFontKey)
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(start = 14.dp, end = 14.dp, bottom = effectiveBottomDp)
                                .offset { IntOffset(xOffsetPx, 0) }
                                .then(
                                    if (!isTvDevice) {
                                        Modifier.pointerInput(containerW, containerH) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                val nextY = (subtitlePosY - (dragAmount.y / containerH)).coerceIn(0.0f, 0.85f)
                                                val nextX = (subtitlePosX + (dragAmount.x / containerW)).coerceIn(-0.35f, 0.35f)
                                                persistSubtitlePos(nextY, nextX)
                                            }
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                                .clip(RoundedCornerShape(5.dp))
                                .background(if (subtitlePillBg) Color(0xCC000000) else Color.Transparent)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = activeExternalSubText,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = (11.5f * activeSubtitleScale).sp,
                                    lineHeight = (15.0f * activeSubtitleScale).sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = subTextFontFamily
                                ),
                                color = subTextColor,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else if (liveCueOverlayActive) {
                        MovieDialogueBanglaOverlay(
                            banglaText = liveStreamCueBangla,
                            sourceText = liveStreamCueRaw,
                            isFullscreen = isFullscreen,
                            subtitleScale = activeSubtitleScale,
                            textColor = SubtitleStyleOptions.composeColorForKey(subtitleColorKey),
                            fontFamily = SubtitleStyleOptions.composeFontFamily(subtitleFontKey),
                            showBackground = subtitlePillBg,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = effectiveBottomDp)
                                .offset { IntOffset(xOffsetPx, 0) }
                                .then(
                                    if (!isTvDevice) {
                                        Modifier.pointerInput(containerW, containerH) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                val nextY = (subtitlePosY - (dragAmount.y / containerH)).coerceIn(0.0f, 0.85f)
                                                val nextX = (subtitlePosX + (dragAmount.x / containerW)).coerceIn(-0.35f, 0.35f)
                                                persistSubtitlePos(nextY, nextX)
                                            }
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                        )
                    }
                }
            }
        }
    }

/**
 * Genuine Chromium Blink HTML5 <video> fallback player.
 * Used automatically when CDN WAFs (such as EdgeNext HTTP 426) reject non-browser TLS/JA3 stacks:
 * loading with baseUrl="https://moviebox01.com/" lets Android System WebView (real Chrome) send
 * authentic Chrome BoringSSL TLS/JA3, HTTP/2 frames, Referer, Sec-Fetch-Dest: video, and Range headers.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ChromiumFallbackVideoView(
    streamUrl: String,
    referer: String,
    initialPositionMs: Long,
    playbackSpeed: Float,
    onWebViewReady: (WebView?) -> Unit,
    onPlaying: () -> Unit,
    onPaused: () -> Unit,
    onEnded: () -> Unit,
    onBuffering: (Boolean) -> Unit,
    onProgress: (Long, Long, Long) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestOnPlaying by rememberUpdatedState(onPlaying)
    val latestOnPaused by rememberUpdatedState(onPaused)
    val latestOnEnded by rememberUpdatedState(onEnded)
    val latestOnBuffering by rememberUpdatedState(onBuffering)
    val latestOnProgress by rememberUpdatedState(onProgress)
    val latestOnError by rememberUpdatedState(onError)

    val holderRef = remember { arrayOfNulls<WebView>(1) }

    val safeBaseUrl = remember(referer) {
        val trimmed = referer.trim()
        if (trimmed.startsWith("https://")) trimmed else MovieBoxDirectClient.DEFAULT_REFERER
    }

    val htmlContent = remember(streamUrl, initialPositionMs, playbackSpeed) {
        val quotedUrl = JSONObject.quote(streamUrl)
        val startSeconds = (initialPositionMs / 1000.0).coerceAtLeast(0.0)
        """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"/>
          <meta name="referrer" content="unsafe-url"/>
          <style>
            html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;display:flex;align-items:center;justify-content:center;}
            video{width:100%;height:100%;object-fit:contain;background:#000;pointer-events:none;}
          </style>
        </head>
        <body>
          <video id="v" autoplay playsinline preload="auto" referrerpolicy="unsafe-url"></video>
          <script>
            (function(){
              var v = document.getElementById('v');
              var started = false;
              var lastSent = 0;
              v.src = $quotedUrl;
              v.playbackRate = $playbackSpeed;
              window.cwTogglePlay = function(){ if(v.paused){ v.play().catch(function(){}); } else { v.pause(); } };
              window.cwSeekTo = function(s){ try { v.currentTime = Math.max(0, s); } catch(e){} };
              window.cwSetRate = function(r){ try { v.playbackRate = r; } catch(e){} };
              window.cwSetFit = function(mode){ try { v.style.objectFit = mode || 'contain'; } catch(e){} };
              v.addEventListener('loadedmetadata', function(){
                if ($startSeconds > 1 && v.duration > $startSeconds) {
                  try { v.currentTime = $startSeconds; } catch(e){}
                }
                v.play().catch(function(){});
              });
              v.addEventListener('playing', function(){
                started = true;
                if (window.CinedorBridge) CinedorBridge.onPlaying();
              });
              v.addEventListener('pause', function(){
                if (!v.ended && window.CinedorBridge) CinedorBridge.onPaused();
              });
              v.addEventListener('ended', function(){
                if (window.CinedorBridge) CinedorBridge.onEnded();
              });
              v.addEventListener('canplay', function(){
                if (window.CinedorBridge) CinedorBridge.onBuffering(false);
              });
              v.addEventListener('waiting', function(){
                if (window.CinedorBridge) CinedorBridge.onBuffering(true);
              });
              v.addEventListener('timeupdate', function(){
                var now = Date.now();
                if (now - lastSent > 450 && v.duration > 0) {
                  lastSent = now;
                  var bufMs = 0;
                  try {
                    if (v.buffered && v.buffered.length > 0) {
                      bufMs = Math.floor(v.buffered.end(v.buffered.length - 1) * 1000);
                    }
                  } catch(e){}
                  if (window.CinedorBridge) CinedorBridge.onProgress(Math.floor(v.currentTime*1000), Math.floor(v.duration*1000), bufMs);
                }
              });
              v.addEventListener('error', function(){
                var code = v.error ? v.error.code : 0;
                if (window.CinedorBridge) CinedorBridge.onError('media_err_' + code);
              });
              v.play().catch(function(){});
              setTimeout(function(){
                if (!started && v.readyState < 2 && window.CinedorBridge) {
                  CinedorBridge.onBuffering(false);
                  CinedorBridge.onError('timeout');
                }
              }, 12000);
            })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = holderRef[0] ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    wv.evaluateJavascript("var v=document.getElementById('v');if(v){v.pause();}", null)
                    wv.onPause()
                }
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> wv.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    AndroidView(
        factory = { ctx ->
            runCatching {
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    keepScreenOn = true
                    isClickable = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = false
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = if (streamUrl.startsWith("https://", ignoreCase = true)) {
                            WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        } else {
                            WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        }
                        allowFileAccess = false
                        allowContentAccess = false
                        allowFileAccessFromFileURLs = false
                        allowUniversalAccessFromFileURLs = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        setGeolocationEnabled(false)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            safeBrowsingEnabled = true
                        }
                        userAgentString = MovieBoxDirectClient.CHROME_USER_AGENT
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun getDefaultVideoPoster(): android.graphics.Bitmap {
                            return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                    }
                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun onPlaying() {
                                mainHandler.post { latestOnPlaying() }
                            }

                            @JavascriptInterface
                            fun onPaused() {
                                mainHandler.post { latestOnPaused() }
                            }

                            @JavascriptInterface
                            fun onEnded() {
                                mainHandler.post { latestOnEnded() }
                            }

                            @JavascriptInterface
                            fun onBuffering(buffering: Boolean) {
                                mainHandler.post { latestOnBuffering(buffering) }
                            }

                            @JavascriptInterface
                            fun onProgress(posMs: Long, durMs: Long, bufMs: Long) {
                                val safePos = posMs.coerceAtLeast(0L)
                                val safeDur = durMs.coerceAtLeast(0L)
                                val safeBuf = bufMs.coerceIn(0L, 24L * 60L * 60L * 1000L)
                                mainHandler.post { latestOnProgress(safePos, safeDur, safeBuf) }
                            }

                            @JavascriptInterface
                            fun onError(detail: String) {
                                val safeDetail = detail.take(120)
                                    .filter { it.isLetterOrDigit() || it == '_' || it == '-' || it == ':' || it == ' ' }
                                    .trim()
                                    .ifBlank { "media_error" }
                                mainHandler.post { latestOnError(safeDetail) }
                            }
                        },
                        "CinedorBridge"
                    )
                    tag = streamUrl
                    loadDataWithBaseURL(safeBaseUrl, htmlContent, "text/html", "utf-8", null)
                    holderRef[0] = this
                    onWebViewReady(this)
                }
            }.getOrElse { err ->
                mainHandler.post { latestOnError("WebView unavailable: ${err.message ?: "missing system WebView"}") }
                View(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            }
        },
        update = { view ->
            val wv = view as? WebView ?: return@AndroidView
            holderRef[0] = wv
            if (wv.tag != streamUrl) {
                wv.tag = streamUrl
                wv.loadDataWithBaseURL(safeBaseUrl, htmlContent, "text/html", "utf-8", null)
            }
        },
        onRelease = { view ->
            val wv = view as? WebView ?: return@AndroidView
            onWebViewReady(null)
            holderRef[0] = null
            runCatching {
                wv.stopLoading()
                wv.removeJavascriptInterface("CinedorBridge")
                wv.loadUrl("about:blank")
                wv.destroy()
            }
        },
        modifier = modifier
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeEmbedPlayerView(
    embedUrl: String,
    initialPositionMs: Long = 0L,
    playbackSpeed: Float = 1.0f,
    backgroundAudioEnabled: Boolean = false,
    keepScreenAwake: Boolean = true,
    onWebViewReady: (WebView?) -> Unit = {},
    onReady: (Long) -> Unit,
    onStateChanged: (playing: Boolean, buffering: Boolean, ended: Boolean) -> Unit = { _, _, _ -> },
    onProgress: (posMs: Long, durMs: Long, bufMs: Long) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val holderRef = remember { arrayOfNulls<WebView>(1) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val latestOnReady by rememberUpdatedState(onReady)
    val latestOnStateChanged by rememberUpdatedState(onStateChanged)
    val latestOnProgress by rememberUpdatedState(onProgress)
    val latestOnWebViewReady by rememberUpdatedState(onWebViewReady)
    val latestBackgroundAudio by rememberUpdatedState(backgroundAudioEnabled)
    val appOrigin = remember(context) { "https://${context.packageName}" }

    val videoId = remember(embedUrl) {
        Regex("""(?:embed/|v=|youtu\.be/)([A-Za-z0-9_-]{11})""")
            .find(embedUrl)?.groupValues?.getOrNull(1).orEmpty()
    }
    val startSec = remember(embedUrl) { (initialPositionMs / 1000L).coerceAtLeast(0L) }

    val fallbackIframeUrl = remember(embedUrl, appOrigin, startSec) {
        val encodedOrigin = Uri.encode(appOrigin)
        buildString {
            append(embedUrl)
            if (!embedUrl.contains("controls=", ignoreCase = true)) {
                append(if (embedUrl.contains("?")) "&controls=0" else "?controls=0")
            }
            if (!embedUrl.contains("origin=", ignoreCase = true)) {
                append("&origin=$encodedOrigin&enablejsapi=1")
            }
            if (startSec > 2L && !embedUrl.contains("start=", ignoreCase = true)) {
                append("&start=$startSec")
            }
        }
    }

    val htmlPage = remember(videoId, fallbackIframeUrl, appOrigin, startSec, playbackSpeed) {
        val qVideoId = JSONObject.quote(videoId)
        val qOrigin = JSONObject.quote(appOrigin)
        val qFallback = JSONObject.quote(fallbackIframeUrl)
        """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"/>
          <style>
            html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}
            #wrap{position:fixed;inset:0;width:100%;height:100%;overflow:hidden;pointer-events:none;background:#000;}
            #player,iframe{width:100%;height:100%;border:0;display:block;background:#000;pointer-events:none;transform-origin:center center;transition:transform 0.2s ease;}
          </style>
        </head>
        <body>
          <div id="wrap"><div id="player"></div></div>
          <script>
            // Keep YouTube IFrame active in screen-off / background audio mode by spoofing page visibility
            try {
              Object.defineProperty(document, 'hidden', { get: function() { return false; }, configurable: true });
              Object.defineProperty(document, 'webkitHidden', { get: function() { return false; }, configurable: true });
              Object.defineProperty(document, 'visibilityState', { get: function() { return 'visible'; }, configurable: true });
              ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'freeze'].forEach(function(evtName) {
                window.addEventListener(evtName, function(e) { e.stopImmediatePropagation(); }, true);
                document.addEventListener(evtName, function(e) { e.stopImmediatePropagation(); }, true);
              });
            } catch (e) {}

            var ytPlayer = null;
            var ytReady = false;
            var fallbackLoaded = false;
            var userPaused = false;
            var hasStarted = false;
            var bufferingSinceMs = 0;
            var pausedSinceMs = 0;
            var lastRecoveryAttemptMs = 0;
            var bufferStallRecoveries = 0;

            function ytSetScale(s) {
              var el = document.querySelector('#wrap iframe') || document.getElementById('player');
              if (el) el.style.transform = 'scale(' + s + ')';
            }
            function ytPlay() {
              userPaused = false;
              try { if (ytPlayer && ytPlayer.playVideo) ytPlayer.playVideo(); } catch (e) {}
            }
            function ytPause() {
              userPaused = true;
              try { if (ytPlayer && ytPlayer.pauseVideo) ytPlayer.pauseVideo(); } catch (e) {}
            }
            function ytTogglePlay() {
              try {
                if (!ytPlayer || !ytPlayer.getPlayerState) return;
                var st = ytPlayer.getPlayerState();
                if (st === 1 || st === 3) {
                  userPaused = true;
                  ytPlayer.pauseVideo();
                } else {
                  userPaused = false;
                  if (st === 0 && ytPlayer.seekTo) ytPlayer.seekTo(0, true);
                  ytPlayer.playVideo();
                }
              } catch (e) {}
            }
            function ytSeekTo(sec) {
              try {
                if (ytPlayer && ytPlayer.seekTo) ytPlayer.seekTo(Math.max(0, sec), true);
                if (!userPaused && ytPlayer && ytPlayer.playVideo) ytPlayer.playVideo();
              } catch (e) {}
            }
            function ytSeekBy(deltaSec) {
              try {
                if (ytPlayer && ytPlayer.getCurrentTime && ytPlayer.seekTo) {
                  var cur = ytPlayer.getCurrentTime() || 0;
                  ytPlayer.seekTo(Math.max(0, cur + deltaSec), true);
                  if (!userPaused && ytPlayer.playVideo) ytPlayer.playVideo();
                }
              } catch (e) {}
            }
            function ytSetRate(rate) {
              try { if (ytPlayer && ytPlayer.setPlaybackRate) ytPlayer.setPlaybackRate(rate); } catch (e) {}
            }

            function loadFallbackIframe() {
              if (ytReady || fallbackLoaded) return;
              fallbackLoaded = true;
              var wrap = document.getElementById('wrap');
              wrap.innerHTML = '<iframe allow="autoplay; encrypted-media; picture-in-picture" referrerpolicy="strict-origin-when-cross-origin" src=' + $qFallback + '></iframe>';
              try { if (window.YtAndroid) YtAndroid.onReady(0); } catch (e) {}
              try { if (window.YtAndroid) YtAndroid.onState(true, false, false); } catch (e) {}
            }

            window.onYouTubeIframeAPIReady = function() {
              if (fallbackLoaded || !$qVideoId) { loadFallbackIframe(); return; }
              ytPlayer = new YT.Player('player', {
                videoId: $qVideoId,
                width: '100%',
                height: '100%',
                playerVars: {
                  autoplay: 1,
                  playsinline: 1,
                  controls: 0,
                  rel: 0,
                  modestbranding: 1,
                  iv_load_policy: 3,
                  fs: 0,
                  disablekb: 1,
                  cc_load_policy: 0,
                  start: $startSec,
                  origin: $qOrigin
                },
                events: {
                  onReady: function(ev) {
                    ytReady = true;
                    try { ev.target.setPlaybackRate($playbackSpeed); } catch (e) {}
                    try { ev.target.playVideo(); } catch (e) {}
                    var dur = 0;
                    try { dur = Math.round((ev.target.getDuration() || 0) * 1000); } catch (e) {}
                    try { if (window.YtAndroid) YtAndroid.onReady(dur); } catch (e) {}
                  },
                  onStateChange: function(ev) {
                    var st = ev.data;
                    var playing = (st === 1);
                    var buffering = (st === 3 || st === -1);
                    var ended = (st === 0);
                    if (playing) {
                      hasStarted = true;
                      bufferingSinceMs = 0;
                      pausedSinceMs = 0;
                      bufferStallRecoveries = 0;
                    } else if (buffering) {
                      if (!bufferingSinceMs) bufferingSinceMs = Date.now();
                      pausedSinceMs = 0;
                    } else {
                      bufferingSinceMs = 0;
                    }
                    if (ended) {
                      userPaused = true;
                      pausedSinceMs = 0;
                    }
                    // Auto-recover if YouTube unexpectedly pauses (background throttle / mid-roll check / focus dip)
                    if (st === 2 && !userPaused && hasStarted) {
                      if (!pausedSinceMs) pausedSinceMs = Date.now();
                      var now = Date.now();
                      if (now - lastRecoveryAttemptMs > 1500) {
                        lastRecoveryAttemptMs = now;
                        setTimeout(function() {
                          try {
                            if (!userPaused && ytPlayer && ytPlayer.playVideo) {
                              ytPlayer.playVideo();
                            }
                          } catch (e) {}
                        }, 300);
                        return;
                      }
                    } else {
                      pausedSinceMs = 0;
                    }
                    try { if (window.YtAndroid) YtAndroid.onState(playing, buffering, ended); } catch (e) {}
                  },
                  onError: function() {
                    loadFallbackIframe();
                  }
                }
              });
            };

            setInterval(function() {
              try {
                if (!ytPlayer || !ytReady || !ytPlayer.getCurrentTime) return;
                // Watchdog: break infinite ~45s buffer stalls by nudging seekTo or reloading fresh stream at curPos
                if (!userPaused && hasStarted) {
                  var nowMs = Date.now();
                  if (bufferingSinceMs > 0 && (nowMs - bufferingSinceMs > 5500)) {
                    bufferingSinceMs = nowMs;
                    bufferStallRecoveries++;
                    try {
                      var curSec = ytPlayer.getCurrentTime ? (ytPlayer.getCurrentTime() || 0) : 0;
                      if (bufferStallRecoveries >= 2 && $qVideoId && ytPlayer.loadVideoById) {
                        bufferStallRecoveries = 0;
                        ytPlayer.loadVideoById({ videoId: $qVideoId, startSeconds: Math.max(0, Math.floor(curSec)) });
                      } else if (ytPlayer.seekTo) {
                        ytPlayer.seekTo(Math.max(0, curSec + 0.15), true);
                        if (ytPlayer.playVideo) ytPlayer.playVideo();
                      } else if (ytPlayer.playVideo) {
                        ytPlayer.playVideo();
                      }
                    } catch (e) {}
                  } else if (ytPlayer.getPlayerState && ytPlayer.getPlayerState() === 2 && (nowMs - lastRecoveryAttemptMs > 2200)) {
                    lastRecoveryAttemptMs = nowMs;
                    try { ytPlayer.playVideo(); } catch (e) {}
                  }
                }
                var pos = Math.round((ytPlayer.getCurrentTime() || 0) * 1000);
                var dur = Math.round((ytPlayer.getDuration() || 0) * 1000);
                var frac = ytPlayer.getVideoLoadedFraction ? (ytPlayer.getVideoLoadedFraction() || 0) : 0;
                var buf = dur > 0 ? Math.round(dur * frac) : 0;
                if (window.YtAndroid) YtAndroid.onProgress(pos, dur, buf);
              } catch (e) {}
            }, 300);

            setTimeout(function() {
              if (!ytReady) loadFallbackIframe();
            }, 4500);

            var tag = document.createElement('script');
            tag.src = 'https://www.youtube.com/iframe_api';
            document.head.appendChild(tag);
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    val jsBridge = remember {
        object {
            @JavascriptInterface
            fun onReady(durMs: Long) {
                val safeDur = durMs.coerceAtLeast(0L)
                mainHandler.post { latestOnReady(safeDur) }
            }

            @JavascriptInterface
            fun onState(playing: Boolean, buffering: Boolean, ended: Boolean) {
                mainHandler.post { latestOnStateChanged(playing, buffering, ended) }
            }

            @JavascriptInterface
            fun onProgress(posMs: Long, durMs: Long, bufMs: Long) {
                val safePos = posMs.coerceAtLeast(0L)
                val safeDur = durMs.coerceAtLeast(0L)
                val safeBuf = bufMs.coerceIn(0L, 24L * 60L * 60L * 1000L)
                mainHandler.post { latestOnProgress(safePos, safeDur, safeBuf) }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val wv = holderRef[0] ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    if (!latestBackgroundAudio) {
                        wv.evaluateJavascript("if(window.ytPause){window.ytPause();}", null)
                        wv.onPause()
                    }
                }
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> wv.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        factory = { ctx ->
            runCatching {
                object : WebView(ctx) {
                    override fun onWindowVisibilityChanged(visibility: Int) {
                        val effective = if (latestBackgroundAudio && isAttachedToWindow) View.VISIBLE else visibility
                        super.onWindowVisibilityChanged(effective)
                    }

                    override fun dispatchWindowVisibilityChanged(visibility: Int) {
                        val effective = if (latestBackgroundAudio && isAttachedToWindow) View.VISIBLE else visibility
                        super.dispatchWindowVisibilityChanged(effective)
                    }
                }.apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    keepScreenOn = true
                    isClickable = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        allowFileAccess = false
                        allowContentAccess = false
                        allowFileAccessFromFileURLs = false
                        allowUniversalAccessFromFileURLs = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        setGeolocationEnabled(false)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            safeBrowsingEnabled = true
                        }
                        // Match native Android Chromium engine cleanly (avoids Desktop UA vs Sec-CH-UA mismatch)
                        userAgentString = WebSettings.getDefaultUserAgent(ctx)
                            .replace("; wv)", ")")
                            .replace("Version/4.0 ", "")
                    }
                    runCatching {
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    }
                    addJavascriptInterface(jsBridge, "YtAndroid")
                    webChromeClient = object : WebChromeClient() {
                        override fun getDefaultVideoPoster(): android.graphics.Bitmap {
                            return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val target = request?.url ?: return true
                            val host = target.host?.lowercase(java.util.Locale.US).orEmpty()
                            val isYoutubeEmbedHost = host == "www.youtube.com" ||
                                host == "youtube.com" ||
                                host == "www.youtube-nocookie.com" ||
                                host == "youtube-nocookie.com"
                            if (target.scheme.equals("https", ignoreCase = true) &&
                                isYoutubeEmbedHost &&
                                target.path.orEmpty().startsWith("/embed/")
                            ) {
                                return false
                            }
                            return true
                        }
                    }
                    tag = videoId.ifBlank { fallbackIframeUrl }
                    loadDataWithBaseURL("$appOrigin/", htmlPage, "text/html", "utf-8", null)
                    holderRef[0] = this
                    latestOnWebViewReady(this)
                }
            }.getOrElse {
                View(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            }
        },
        update = { view ->
            val wv = view as? WebView ?: return@AndroidView
            holderRef[0] = wv
            wv.keepScreenOn = keepScreenAwake
            val key = videoId.ifBlank { fallbackIframeUrl }
            if (wv.tag != key) {
                wv.tag = key
                wv.loadDataWithBaseURL("$appOrigin/", htmlPage, "text/html", "utf-8", null)
            }
        },
        onRelease = { view ->
            val wv = view as? WebView ?: return@AndroidView
            holderRef[0] = null
            mainHandler.removeCallbacksAndMessages(null)
            latestOnWebViewReady(null)
            runCatching {
                wv.removeJavascriptInterface("YtAndroid")
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.destroy()
            }
        },
        modifier = modifier
    )
}

@Volatile
private var cachedFfmpegAudioAvailable: Boolean? = null

private fun isBundledFfmpegAudioAvailable(): Boolean {
    cachedFfmpegAudioAvailable?.let { return it }
    val available = runCatching {
        // Jellyfin's media3-ffmpeg-decoder artifact exposes androidx.media3.decoder.ffmpeg.FfmpegLibrary
        val cls = runCatching {
            Class.forName("androidx.media3.decoder.ffmpeg.FfmpegLibrary")
        }.getOrElse {
            Class.forName("org.jellyfin.media3.decoder.ffmpeg.FfmpegLibrary")
        }
        val method = cls.getMethod("isAvailable")
        method.invoke(null) as? Boolean ?: false
    }.getOrDefault(false)
    cachedFfmpegAudioAvailable = available
    return available
}

/**
 * Crash-proof 5.1 / 7.1 surround -> 2.0 stereo downmix audio processor for Media3 ExoPlayer.
 * Unlike Media3's built-in ChannelMixingAudioProcessor (which throws UnhandledAudioFormatException
 * whenever a channel count like 1ch/2ch or encoding like PCM_FLOAT isn't registered), this processor
 * returns AudioFormat.NOT_SET (zero-cost pass-through) for all mono/stereo/non-PCM16 streams and ONLY
 * activates ITU-R BS.775 downmixing for 3..8-channel PCM-16 surround tracks (Dolby AC-3/E-AC-3/DTS/TrueHD).
 */
@UnstableApi
internal class SafeSurroundDownmixAudioProcessor : androidx.media3.common.audio.BaseAudioProcessor() {
    override fun onConfigure(
        inputAudioFormat: androidx.media3.common.audio.AudioProcessor.AudioFormat
    ): androidx.media3.common.audio.AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount <= 2) {
            return androidx.media3.common.audio.AudioProcessor.AudioFormat.NOT_SET
        }
        return androidx.media3.common.audio.AudioProcessor.AudioFormat(
            inputAudioFormat.sampleRate,
            2,
            C.ENCODING_PCM_16BIT
        )
    }

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        val ch = inputAudioFormat.channelCount
        if (ch <= 2 || !inputBuffer.hasRemaining()) {
            inputBuffer.position(inputBuffer.limit())
            return
        }
        val frameBytesIn = ch * 2
        val frameCount = inputBuffer.remaining() / frameBytesIn
        if (frameCount <= 0) return
        val out = replaceOutputBuffer(frameCount * 4)
        for (f in 0 until frameCount) {
            val left: Float
            val right: Float
            when (ch) {
                6 -> { // 5.1 surround: FL, FR, FC, LFE, BL, BR
                    val fl = inputBuffer.short.toFloat()
                    val fr = inputBuffer.short.toFloat()
                    val fc = inputBuffer.short.toFloat()
                    inputBuffer.short // skip LFE to prevent bass clipping
                    val bl = inputBuffer.short.toFloat()
                    val br = inputBuffer.short.toFloat()
                    left = (fl + 0.7071f * fc + 0.7071f * bl) * 0.65f
                    right = (fr + 0.7071f * fc + 0.7071f * br) * 0.65f
                }
                8 -> { // 7.1 surround: FL, FR, FC, LFE, BL, BR, SL, SR
                    val fl = inputBuffer.short.toFloat()
                    val fr = inputBuffer.short.toFloat()
                    val fc = inputBuffer.short.toFloat()
                    inputBuffer.short // skip LFE
                    val bl = inputBuffer.short.toFloat()
                    val br = inputBuffer.short.toFloat()
                    val sl = inputBuffer.short.toFloat()
                    val sr = inputBuffer.short.toFloat()
                    left = (fl + 0.7071f * fc + 0.55f * bl + 0.55f * sl) * 0.58f
                    right = (fr + 0.7071f * fc + 0.55f * br + 0.55f * sr) * 0.58f
                }
                else -> { // Generic 3/4/5/7ch surround -> balanced stereo
                    val fl = inputBuffer.short.toFloat()
                    val fr = inputBuffer.short.toFloat()
                    var extra = 0f
                    for (c in 2 until ch) {
                        extra += inputBuffer.short.toFloat()
                    }
                    val scale = 1f / (1f + 0.5f * (ch - 2))
                    left = (fl + 0.5f * extra) * scale
                    right = (fr + 0.5f * extra) * scale
                }
            }
            out.putShort(left.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            out.putShort(right.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        out.flip()
    }
}


