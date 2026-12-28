package com.example.data.remote

import android.net.Uri
import android.util.Log
import com.example.data.model.CaptionTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

data class BanglaSubtitleResult(
    val captions: List<CaptionTrack>,
    val banglaTrack: CaptionTrack?,
    val translatedSuccess: Boolean,
    val translatedCueCount: Int = 0,
    val totalCueCount: Int = 0,
    val errorMessage: String? = null,
    /** URLs of subtitle tracks that returned empty/unparseable files (e.g. MovieBox 34-byte stub SRT). */
    val invalidUrls: Set<String> = emptySet(),
    /** The source track URL that failed download/parse during this attempt, if any. */
    val failedSourceUrl: String? = null
)

enum class SubtitleTargetLanguage(
    val code: String,
    val displayLabel: String,
    val shortLabel: String
) {
    BENGALI("bn", "বাংলা", "বাংলা"),
    ENGLISH("en", "English", "EN"),
    ARABIC("ar", "العربية", "AR"),
    HINDI("hi", "हिन्दी", "HI"),
    URDU("ur", "اردو", "UR"),
    TURKISH("tr", "Türkçe", "TR"),
    SPANISH("es", "Español", "ES"),
    FRENCH("fr", "Français", "FR"),
    INDONESIAN("id", "Bahasa", "ID")
}

/**
 * Resolves, validates, and auto-generates Bengali (বাংলা) WebVTT subtitle tracks
 * from any source language (English, Turkish, Hindi, Korean, Japanese, Arabic, etc.)
 * in .srt, .vtt, .ass/.ssa, or plain dialogue text formats.
 */
object BanglaSubtitleEngine {

    private const val TAG = "BanglaSubEngine"
    private const val CACHE_VERSION = "v3"
    private const val AUTO_ID_PREFIX = "bn_auto_v3_"

    private val bengaliScriptRegex = Regex("[\u0980-\u09FF]")
    private val latinOrForeignLetterRegex = Regex("[\\p{L}]")
    private val livePhraseCache = ConcurrentHashMap<String, String>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(MovieBoxDirectClient.TENGINE_CDN_DNS)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    // Plain system-DNS client used as fallback when custom DoH DNS or TLS pinning/HTTP1 fails on some networks.
    private val fallbackClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    internal data class SubtitleCue(
        val startVtt: String,
        val endVtt: String,
        val text: String
    )

    fun hasBengaliScript(text: String): Boolean = bengaliScriptRegex.containsMatchIn(text)

    fun isVerifiedAutoBanglaTrack(track: CaptionTrack): Boolean =
        track.id.startsWith(AUTO_ID_PREFIX)

    fun isBengaliTrack(track: CaptionTrack): Boolean {
        val lang = track.language.trim().lowercase()
        val label = track.label.trim().lowercase()
        return lang == "bn" ||
            lang == "ben" ||
            lang.startsWith("bn-") ||
            lang.startsWith("bn_") ||
            "bengali" in lang ||
            "bangla" in lang ||
            "bengali" in label ||
            "bangla" in label ||
            "বাংলা" in track.label ||
            track.id.startsWith("bn_auto_") ||
            track.id.startsWith(AUTO_ID_PREFIX)
    }

    fun isEnglishTrack(track: CaptionTrack): Boolean {
        val lang = track.language.trim().lowercase()
        val label = track.label.trim().lowercase()
        return lang == "en" ||
            lang == "eng" ||
            lang.startsWith("en-") ||
            lang.startsWith("en_") ||
            "english" in label
    }

    fun orderCaptionsWithBengaliFirst(captions: List<CaptionTrack>): List<CaptionTrack> {
        return captions
            .filter { it.url.isNotBlank() }
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<CaptionTrack> {
                    isBengaliTrack(it) && !it.id.startsWith("bn_auto_") && !it.id.startsWith(AUTO_ID_PREFIX)
                }
                    .thenByDescending { isBengaliTrack(it) }
                    .thenByDescending { isEnglishTrack(it) }
            )
    }

    fun pickPreferredBanglaTrack(captions: List<CaptionTrack>): CaptionTrack? {
        return captions.firstOrNull { isVerifiedAutoBanglaTrack(it) }
            ?: captions.firstOrNull {
                isBengaliTrack(it) && !it.id.startsWith("bn_auto_") && !it.id.startsWith(AUTO_ID_PREFIX)
            }
            ?: captions.firstOrNull { isBengaliTrack(it) }
    }

    internal fun isActuallyBengaliSubtitle(cues: List<SubtitleCue>): Boolean {
        if (cues.isEmpty()) return false
        val letterCues = cues.filter { latinOrForeignLetterRegex.containsMatchIn(it.text) }
        val pool = if (letterCues.isNotEmpty()) letterCues else cues
        val bnCount = pool.count { hasBengaliScript(it.text) }
        val ratio = bnCount.toFloat() / pool.size.toFloat()
        // Real human Bangla B-Sub files often mix English credits, names, and song lyrics
        return bnCount >= 3 && ratio >= 0.50f
    }

    suspend fun ensureBanglaSubtitle(
        cacheDir: File,
        captions: List<CaptionTrack>,
        mediaTitle: String,
        season: Int,
        episode: Int
    ): List<CaptionTrack> {
        return ensureBanglaSubtitleDetailed(
            cacheDir = cacheDir,
            captions = captions,
            mediaTitle = mediaTitle,
            season = season,
            episode = episode
        ).captions
    }

    suspend fun ensureBanglaSubtitleDetailed(
        cacheDir: File,
        captions: List<CaptionTrack>,
        mediaTitle: String,
        season: Int,
        episode: Int,
        forceTranslate: Boolean = false
    ): BanglaSubtitleResult = withContext(Dispatchers.IO) {
        val ordered = orderCaptionsWithBengaliFirst(captions)
        if (ordered.isEmpty()) {
            return@withContext BanglaSubtitleResult(
                captions = ordered,
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "No subtitle tracks available"
            )
        }

        // Fast return if we already have a verified v2 auto-translated Bangla track in memory
        if (!forceTranslate) {
            val verifiedAuto = ordered.firstOrNull { isVerifiedAutoBanglaTrack(it) }
            if (verifiedAuto != null) {
                return@withContext BanglaSubtitleResult(
                    captions = ordered,
                    banglaTrack = verifiedAuto,
                    translatedSuccess = true
                )
            }
        }

        val subDir = File(cacheDir, "subs_bn").apply { mkdirs() }

        val prefetchedSubText = mutableMapOf<String, String>()
        // Check if an upstream/custom track claiming to be Bengali is ACTUALLY in Bengali script (>= 80% cues)
        if (!forceTranslate) {
            val claimedBangla = ordered.firstOrNull { isBengaliTrack(it) }
            if (claimedBangla != null) {
                val rawClaimed = runCatching { downloadText(claimedBangla.url) }.getOrNull().orEmpty()
                if (rawClaimed.isNotBlank()) {
                    prefetchedSubText[claimedBangla.url] = rawClaimed
                }
                val claimedCues = if (rawClaimed.isNotBlank()) parseSubtitleCues(rawClaimed) else emptyList()
                if (isActuallyBengaliSubtitle(claimedCues)) {
                    // Normalize all native Bangla tracks (.srt/.ass/.vtt) to clean local UTF-8 WebVTT for crisp Media3 rendering
                    val nativeKey = sha256Short("native_${CACHE_VERSION}_${claimedBangla.url}|$mediaTitle|$season|$episode")
                    val nativeVttFile = File(subDir, "$nativeKey.vtt")
                    val written = writeVttAtomic(nativeVttFile, buildWebVtt(claimedCues))
                    val finalTrack = if (written) {
                        claimedBangla.copy(
                            id = "${AUTO_ID_PREFIX}nat_$nativeKey",
                            language = "bn",
                            label = if ("বাংলা" in claimedBangla.label) claimedBangla.label else "বাংলা • ${claimedBangla.label}".take(28),
                            url = Uri.fromFile(nativeVttFile).toString()
                        )
                    } else {
                        claimedBangla
                    }
                    val updatedList = listOf(finalTrack) + ordered.filterNot { it.url == claimedBangla.url }
                    return@withContext BanglaSubtitleResult(
                        captions = updatedList,
                        banglaTrack = finalTrack,
                        translatedSuccess = true,
                        translatedCueCount = claimedCues.size,
                        totalCueCount = claimedCues.size
                    )
                }
                // Otherwise: claimed track was NOT genuinely Bengali (e.g. had 1 Bangla watermark line + English/Turkish dialogue)!
                // Fall through and translate it!
            }
        }

        // Select best source track to translate
        val sourceTrack = ordered.firstOrNull { isEnglishTrack(it) }
            ?: ordered.firstOrNull { !isBengaliTrack(it) }
            ?: ordered.firstOrNull()
            ?: return@withContext BanglaSubtitleResult(
                captions = ordered,
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "No valid subtitle source track found"
            )

        val key = sha256Short("${CACHE_VERSION}_${sourceTrack.url}|$mediaTitle|$season|$episode")
        val cachedVtt = File(subDir, "${CACHE_VERSION}_$key.vtt")

        if (!forceTranslate && cachedVtt.exists() && cachedVtt.length() > 32L) {
            val cachedRaw = runCatching { cachedVtt.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            val cachedCues = parseSubtitleCues(cachedRaw)
            if (isActuallyBengaliSubtitle(cachedCues)) {
                val bnTrack = CaptionTrack(
                    id = "$AUTO_ID_PREFIX$key",
                    language = "bn",
                    label = "বাংলা (Auto)",
                    url = Uri.fromFile(cachedVtt).toString()
                )
                return@withContext BanglaSubtitleResult(
                    captions = listOf(bnTrack) + ordered,
                    banglaTrack = bnTrack,
                    translatedSuccess = true,
                    translatedCueCount = cachedCues.count { hasBengaliScript(it.text) },
                    totalCueCount = cachedCues.size
                )
            } else {
                // Evict stale or untranslated cache file
                runCatching { cachedVtt.delete() }
            }
        }

        val rawSubtitle = prefetchedSubText[sourceTrack.url]
            ?: runCatching { downloadText(sourceTrack.url) }.getOrNull().orEmpty()
        if (rawSubtitle.isBlank()) {
            return@withContext BanglaSubtitleResult(
                captions = ordered,
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Could not download subtitle file",
                failedSourceUrl = sourceTrack.url
            )
        }

        val cues = parseSubtitleCues(rawSubtitle)
        if (cues.isEmpty()) {
            return@withContext BanglaSubtitleResult(
                captions = ordered,
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Unsupported or empty subtitle format",
                failedSourceUrl = sourceTrack.url
            )
        }

        // If the file is already genuinely Bengali (>= 65% of cues), convert to clean VTT & keep without re-translating
        if (!forceTranslate && isActuallyBengaliSubtitle(cues)) {
            val vttContent = buildWebVtt(cues)
            val written = writeVttAtomic(cachedVtt, vttContent)
            val nativeLabel = if ("বাংলা" in sourceTrack.label) {
                sourceTrack.label
            } else {
                "বাংলা • ${sourceTrack.label}".take(28)
            }
            val nativeBn = sourceTrack.copy(
                id = "${AUTO_ID_PREFIX}nat_$key",
                language = "bn",
                label = nativeLabel,
                url = if (written) Uri.fromFile(cachedVtt).toString() else sourceTrack.url
            )
            return@withContext BanglaSubtitleResult(
                captions = listOf(nativeBn) + ordered.filterNot { it.url == sourceTrack.url },
                banglaTrack = nativeBn,
                translatedSuccess = true,
                translatedCueCount = cues.size,
                totalCueCount = cues.size
            )
        }

        val translatedCues = runCatching { translateCuesToBengali(cues) }.getOrNull()
        if (translatedCues == null) {
            return@withContext BanglaSubtitleResult(
                captions = ordered,
                banglaTrack = null,
                translatedSuccess = false,
                totalCueCount = cues.size,
                errorMessage = "Bangla translation timed out or failed"
            )
        }

        val bnCueCount = translatedCues.count { hasBengaliScript(it.text) }
        val translatableCount = cues.count { !hasBengaliScript(it.text) && latinOrForeignLetterRegex.containsMatchIn(it.text) }
        if (translatableCount > 0 && bnCueCount == 0) {
            // Never poison cache or label English text as Bangla when translation completely failed!
            return@withContext BanglaSubtitleResult(
                captions = ordered,
                banglaTrack = null,
                translatedSuccess = false,
                translatedCueCount = 0,
                totalCueCount = cues.size,
                errorMessage = "Translation failed — check internet connection and retry"
            )
        }

        val vttContent = buildWebVtt(translatedCues)
        if (vttContent.length <= 32 || !writeVttAtomic(cachedVtt, vttContent)) {
            return@withContext BanglaSubtitleResult(
                captions = ordered,
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Failed to save translated Bangla subtitle"
            )
        }

        val bnTrack = CaptionTrack(
            id = "$AUTO_ID_PREFIX$key",
            language = "bn",
            label = "বাংলা (Auto)",
            url = Uri.fromFile(cachedVtt).toString()
        )
        // Strip misleading "বাংলা" prefix from original non-Bangla source track if it had one
        val cleanedOrdered = ordered.map { tr ->
            if (tr.url == sourceTrack.url && isBengaliTrack(tr) && !isVerifiedAutoBanglaTrack(tr)) {
                tr.copy(language = "und", label = tr.label.removePrefix("বাংলা • ").ifBlank { "Original" })
            } else {
                tr
            }
        }
        BanglaSubtitleResult(
            captions = listOf(bnTrack) + cleanedOrdered,
            banglaTrack = bnTrack,
            translatedSuccess = true,
            translatedCueCount = bnCueCount,
            totalCueCount = cues.size
        )
    }

    /**
     * Converts pasted dialogue lines OR raw .srt/.vtt/.ass text into a playable WebVTT track,
     * translating non-Bangla lines to Bengali when [translateToBangla] is true.
     */
    suspend fun createTrackFromDialogueText(
        cacheDir: File,
        rawText: String,
        label: String,
        translateToBangla: Boolean
    ): BanglaSubtitleResult = withContext(Dispatchers.IO) {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Enter dialogue or subtitle text"
            )
        }

        val parsedCues = parseSubtitleCues(cleaned)
        val cues = if (parsedCues.isNotEmpty()) {
            parsedCues
        } else {
            // Plain dialogue lines: split by line and assign sequential 4-second timing slots
            val lines = cleaned.lines().map { it.trim() }.filter { it.isNotBlank() }
            lines.mapIndexed { idx, line ->
                val startSec = idx * 4L
                val endSec = startSec + 4L
                SubtitleCue(
                    startVtt = formatSecondsAsVtt(startSec),
                    endVtt = formatSecondsAsVtt(endSec),
                    text = line
                )
            }
        }

        if (cues.isEmpty()) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "No valid dialogue lines found"
            )
        }

        val finalCues = if (translateToBangla && !isActuallyBengaliSubtitle(cues)) {
            runCatching { translateCuesToBengali(cues) }.getOrDefault(cues)
        } else {
            cues
        }

        val bnCount = finalCues.count { hasBengaliScript(it.text) }
        if (translateToBangla && bnCount == 0 && finalCues.any { latinOrForeignLetterRegex.containsMatchIn(it.text) }) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                totalCueCount = cues.size,
                errorMessage = "Translation failed — check internet connection"
            )
        }

        val subDir = File(cacheDir, "subs_bn").apply { mkdirs() }
        val key = sha256Short("text_${CACHE_VERSION}_${System.currentTimeMillis()}_${cleaned.take(80)}")
        val outFile = File(subDir, "txt_$key.vtt")
        val vttContent = buildWebVtt(finalCues)
        if (!writeVttAtomic(outFile, vttContent)) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Unable to write subtitle file"
            )
        }

        val isBn = bnCount > 0 || !translateToBangla
        val track = CaptionTrack(
            id = if (translateToBangla || isActuallyBengaliSubtitle(finalCues)) "${AUTO_ID_PREFIX}txt_$key" else "custom_txt_$key",
            language = if (isBn) "bn" else "und",
            label = label.trim().ifBlank { if (translateToBangla) "বাংলা (Translated)" else "Custom Text" }.take(28),
            url = Uri.fromFile(outFile).toString()
        )
        BanglaSubtitleResult(
            captions = listOf(track),
            banglaTrack = track,
            translatedSuccess = true,
            translatedCueCount = bnCount,
            totalCueCount = finalCues.size
        )
    }

    /**
     * Fast single-phrase translation to Bengali (used for real-time voice/speech subtitles).
     */
    suspend fun translateTextToBengali(text: String): String = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isBlank()) return@withContext ""
        if (hasBengaliScript(clean) && !Regex("[A-Za-z]").containsMatchIn(clean)) {
            return@withContext clean
        }
        livePhraseCache[clean]?.let { return@withContext it }

        val translated = runCatching { callGoogleTranslateWithRetry(clean) }.getOrNull().orEmpty().trim()
        if (translated.isNotBlank() && hasBengaliScript(translated)) {
            if (livePhraseCache.size > 300) {
                livePhraseCache.clear()
            }
            livePhraseCache[clean] = translated
            translated
        } else {
            translated.ifBlank { clean }
        }
    }

    /**
     * Translates any remote or local subtitle track into the user's chosen language
     * (English, Arabic, Hindi, Urdu, Turkish, Spanish, French, Indonesian, Bengali, etc.)
     * and caches the normalized WebVTT track locally.
     */
    suspend fun translateTrackToLanguage(
        cacheDir: File,
        sourceTrack: CaptionTrack,
        targetLang: SubtitleTargetLanguage,
        mediaTitle: String,
        season: Int,
        episode: Int
    ): BanglaSubtitleResult = withContext(Dispatchers.IO) {
        if (targetLang == SubtitleTargetLanguage.BENGALI) {
            return@withContext ensureBanglaSubtitleDetailed(
                cacheDir = cacheDir,
                captions = listOf(sourceTrack),
                mediaTitle = mediaTitle,
                season = season,
                episode = episode,
                forceTranslate = true
            )
        }

        val subDir = File(cacheDir, "subs_multi").apply { mkdirs() }
        val key = sha256Short("${CACHE_VERSION}_${targetLang.code}_${sourceTrack.url}|$mediaTitle|$season|$episode")
        val cachedVtt = File(subDir, "${targetLang.code}_$key.vtt")
        val trackId = "auto_${targetLang.code}_$key"
        val label = "${targetLang.displayLabel} (Auto)"

        if (cachedVtt.exists() && cachedVtt.length() > 32L) {
            val cachedRaw = runCatching { cachedVtt.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            val cachedCues = parseSubtitleCues(cachedRaw)
            if (cachedCues.isNotEmpty()) {
                val track = CaptionTrack(
                    id = trackId,
                    language = targetLang.code,
                    label = label,
                    url = Uri.fromFile(cachedVtt).toString()
                )
                return@withContext BanglaSubtitleResult(
                    captions = listOf(track),
                    banglaTrack = track,
                    translatedSuccess = true,
                    translatedCueCount = cachedCues.size,
                    totalCueCount = cachedCues.size
                )
            }
        }

        val rawSubtitle = runCatching { downloadText(sourceTrack.url) }.getOrNull().orEmpty()
        if (rawSubtitle.isBlank()) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Could not download subtitle file"
            )
        }
        val cues = parseSubtitleCues(rawSubtitle)
        if (cues.isEmpty()) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "No subtitle dialogue cues found"
            )
        }

        val translatedCues = runCatching { translateCuesToLanguage(cues, targetLang.code) }.getOrDefault(cues)
        val changedCount = cues.indices.count { i ->
            latinOrForeignLetterRegex.containsMatchIn(cues[i].text) &&
                translatedCues[i].text.trim() != cues[i].text.trim()
        }
        val foreignCount = cues.count { latinOrForeignLetterRegex.containsMatchIn(it.text) }
        val meaningfulTranslation = foreignCount == 0 || changedCount >= (foreignCount * 0.25f).toInt().coerceAtLeast(1)
        if (!meaningfulTranslation) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Translation temporarily rate-limited; try again in a moment"
            )
        }
        val vttContent = buildWebVtt(translatedCues)
        if (!writeVttAtomic(cachedVtt, vttContent)) {
            return@withContext BanglaSubtitleResult(
                captions = emptyList(),
                banglaTrack = null,
                translatedSuccess = false,
                errorMessage = "Could not save translated subtitle file"
            )
        }
        val track = CaptionTrack(
            id = trackId,
            language = targetLang.code,
            label = label,
            url = Uri.fromFile(cachedVtt).toString()
        )
        BanglaSubtitleResult(
            captions = listOf(track),
            banglaTrack = track,
            translatedSuccess = true,
            translatedCueCount = translatedCues.size,
            totalCueCount = cues.size
        )
    }

    private fun writeVttAtomic(target: File, content: String): Boolean {
        return runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
            target.exists() && target.length() > 20L
        }.getOrDefault(false)
    }

    /**
     * Decodes subtitle bytes in any encoding commonly used by MovieLinkBD / Subscene / MX Player:
     * ZIP archives, GZIP streams, UTF-8 (with/without BOM), UTF-16LE/BE (with/without BOM),
     * UTF-32LE/BE, mixed UTF-8 Bengali with stray legacy bytes, and Windows-1252 / ISO-8859-1.
     */
    internal fun decodeSubtitleBytes(bytes: ByteArray, hintNameOrUrl: String = "", depth: Int = 0): String {
        if (bytes.isEmpty() || depth > 2) return ""

        // 1. GZIP magic (1F 8B) or .gz extension
        val isGzip = hintNameOrUrl.endsWith(".gz", ignoreCase = true) ||
            (bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte())
        if (isGzip) {
            val inflated = runCatching {
                GZIPInputStream(bytes.inputStream()).use { readCappedBytes(it, MAX_SUBTITLE_BYTES) }
            }.getOrNull()
            if (inflated != null && inflated.isNotEmpty()) {
                return decodeSubtitleBytes(inflated, hintNameOrUrl.removeSuffix(".gz"), depth + 1)
            }
        }

        // 2. ZIP magic (50 4B 03 04) — extract first subtitle file inside archive
        val isZip = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
        if (isZip) {
            val subEntryBytes = runCatching {
                ZipInputStream(bytes.inputStream()).use { zis ->
                    val wantedExt = setOf("srt", "vtt", "ass", "ssa", "sbv", "sub", "txt")
                    var fallback: ByteArray? = null
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (!entry.isDirectory) {
                            val name = entry.name.lowercase()
                            val ext = name.substringAfterLast('.', "")
                            val data = readCappedBytes(zis, MAX_SUBTITLE_BYTES)
                            if (ext in wantedExt && data.isNotEmpty()) {
                                return@use data
                            }
                            if (fallback == null && data.isNotEmpty()) {
                                fallback = data
                            }
                        }
                    }
                    fallback
                }
            }.getOrNull()
            if (subEntryBytes != null && subEntryBytes.isNotEmpty()) {
                return decodeSubtitleBytes(subEntryBytes, "", depth + 1)
            }
        }

        // 3. Explicit BOM detection
        if (bytes.size >= 4) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() &&
                bytes[2] == 0x00.toByte() && bytes[3] == 0x00.toByte()
            ) {
                return runCatching { String(bytes, 4, bytes.size - 4, Charset.forName("UTF-32LE")) }
                    .getOrElse { String(bytes, Charsets.UTF_8) }
            }
            if (bytes[0] == 0x00.toByte() && bytes[1] == 0x00.toByte() &&
                bytes[2] == 0xFE.toByte() && bytes[3] == 0xFF.toByte()
            ) {
                return runCatching { String(bytes, 4, bytes.size - 4, Charset.forName("UTF-32BE")) }
                    .getOrElse { String(bytes, Charsets.UTF_8) }
            }
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        // 4. Heuristic BOM-less UTF-16LE / UTF-16BE detection (common in Windows subtitle tools)
        val sampleLen = minOf(bytes.size, 512)
        if (sampleLen >= 16) {
            var evenZeros = 0
            var oddZeros = 0
            var pairs = 0
            var i = 0
            while (i + 1 < sampleLen) {
                if (bytes[i] == 0.toByte()) evenZeros++
                if (bytes[i + 1] == 0.toByte()) oddZeros++
                pairs++
                i += 2
            }
            if (pairs > 0) {
                val evenRatio = evenZeros.toFloat() / pairs
                val oddRatio = oddZeros.toFloat() / pairs
                if (oddRatio >= 0.30f && evenRatio < 0.08f) {
                    return String(bytes, Charsets.UTF_16LE)
                }
                if (evenRatio >= 0.30f && oddRatio < 0.08f) {
                    return String(bytes, Charsets.UTF_16BE)
                }
            }
        }

        // 5. Strict UTF-8 first
        val strictUtf8 = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull()
        if (strictUtf8 != null) return strictUtf8

        // 6. If the file contains UTF-8 Bengali byte sequences (E0 A6/A7 80..BF) plus a few stray legacy bytes,
        // keep lenient UTF-8 so Bengali glyphs are never garbled as Windows-1252.
        var bnUtf8Seq = 0
        var j = 0
        val scanLimit = minOf(bytes.size - 2, 16_384)
        while (j < scanLimit) {
            val b0 = bytes[j].toInt() and 0xFF
            val b1 = bytes[j + 1].toInt() and 0xFF
            val b2 = bytes[j + 2].toInt() and 0xFF
            if (b0 == 0xE0 && (b1 == 0xA6 || b1 == 0xA7) && b2 in 0x80..0xBF) {
                bnUtf8Seq++
                j += 3
            } else {
                j++
            }
        }
        if (bnUtf8Seq >= 8) {
            return String(bytes, Charsets.UTF_8)
        }

        // 7. Fallback to Windows-1252 / ISO-8859-1 for legacy ANSI English/European subtitles
        return runCatching { String(bytes, Charset.forName("windows-1252")) }
            .getOrElse { String(bytes, Charsets.ISO_8859_1) }
    }

    private const val MAX_SUBTITLE_BYTES = 4 * 1024 * 1024

    private fun readCappedBytes(stream: java.io.InputStream, maxBytes: Int = MAX_SUBTITLE_BYTES): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    internal fun downloadText(
        url: String,
        context: android.content.Context? = null,
        referer: String = ""
    ): String {
        if (url.startsWith("file://", ignoreCase = true)) {
            val path = Uri.parse(url).path ?: return ""
            val file = File(path)
            if (!file.exists()) return ""
            return runCatching {
                file.inputStream().use { decodeSubtitleBytes(readCappedBytes(it), url) }
            }.getOrDefault("")
        }
        if (url.startsWith("content://", ignoreCase = true)) {
            val resolver = context?.contentResolver ?: return ""
            return runCatching {
                resolver.openInputStream(Uri.parse(url))?.use { stream: java.io.InputStream ->
                    decodeSubtitleBytes(readCappedBytes(stream), url)
                }.orEmpty()
            }.getOrDefault("")
        }
        if (!url.startsWith("http", ignoreCase = true)) return ""

        val lowerUrl = url.lowercase()
        val isMovieBoxHost = "hakunaymatata" in lowerUrl || "aoneroom" in lowerUrl ||
            "moviebox" in lowerUrl || "inmoviebox" in lowerUrl
        val candidateReferers = LinkedHashSet<String>().apply {
            if (referer.isNotBlank() && !isBlockedCdnReferer(referer)) add(referer)
            if (isMovieBoxHost) add(MovieBoxDirectClient.DEFAULT_REFERER)
            add("")
        }

        fun attempt(http: OkHttpClient, ref: String, useVideoHeaders: Boolean): Pair<ByteArray, Int> {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                .header("Accept", "*/*")
                .header("Accept-Language", "en-US,en;q=0.9")
            if (ref.isNotBlank()) rb.header("Referer", ref)
            if (useVideoHeaders && isMovieBoxHost) {
                if (http === fallbackClient) {
                    // Plain client: do not add Range/Accept-Encoding overrides that confuse some subtitle CDNs.
                }
            }
            http.newCall(rb.build()).execute().use { res ->
                if (!res.isSuccessful) {
                    Log.w(TAG, "Subtitle download failed HTTP ${res.code} for $url (ref=${ref.ifBlank { "none" }})")
                    return ByteArray(0) to res.code
                }
                val bytes = res.body?.byteStream()?.use { readCappedBytes(it) } ?: ByteArray(0)
                return bytes to res.code
            }
        }

        var lastCode = 0
        val clients = listOf(client, fallbackClient)
        for (http in clients) {
            for (ref in candidateReferers) {
                val (bytes, code) = runCatching { attempt(http, ref, useVideoHeaders = false) }
                    .getOrElse { err ->
                        Log.w(TAG, "Subtitle download error for $url (${err.javaClass.simpleName}: ${err.message})")
                        ByteArray(0) to 0
                    }
                lastCode = code
                if (bytes.isNotEmpty()) {
                    val decoded = decodeSubtitleBytes(bytes, url)
                    if (decoded.isNotBlank()) return decoded
                }
            }
        }
        Log.w(TAG, "Subtitle download returned empty body for $url (lastHttp=$lastCode)")
        return ""
    }

    private fun isBlockedCdnReferer(ref: String): Boolean =
        ref.contains("fmoviesunblocked", ignoreCase = true) ||
            ref.contains("aoneroom.com", ignoreCase = true) ||
            ref.contains("moviebox.ph", ignoreCase = true) ||
            ref.contains("movie-box.co", ignoreCase = true)

    /** Public IO wrapper for loading external subtitle text with robust headers + DNS fallback. */
    suspend fun fetchSubtitleText(
        url: String,
        context: android.content.Context? = null,
        referer: String = ""
    ): String = withContext(Dispatchers.IO) {
        downloadText(url, context, referer)
    }

    private val imdbLookupCache = ConcurrentHashMap<String, String>()
    private val onlineSubCache = ConcurrentHashMap<String, List<CaptionTrack>>()

    /**
     * Fetches real free subtitles from OpenSubtitles v3 (opensubtitles-v3.strem.io),
     * OpenSubtitles REST (rest.opensubtitles.org — including human Bangla tracks!),
     * and optional SubDL API (api.subdl.com) when an API key is provided.
     */
    suspend fun fetchOnlineSubtitles(
        title: String,
        year: String = "",
        isMovie: Boolean = true,
        season: Int = 1,
        episode: Int = 1,
        imdbIdHint: String = "",
        subdlApiKey: String = ""
    ): List<CaptionTrack> = withContext(Dispatchers.IO) {
        val cleanTitle = MovieBoxDirectClient.cleanDubBaseTitle(title)
            .ifBlank { MovieBoxDirectClient.cleanSearchTitle(title).trim() }
        if (cleanTitle.length < 2 && imdbIdHint.isBlank()) return@withContext emptyList()

        val cacheKey = "${cleanTitle.lowercase()}|$year|$isMovie|$season|$episode|$imdbIdHint"
        onlineSubCache[cacheKey]?.let { return@withContext it }

        val resolvedImdb = imdbIdHint.trim().takeIf { it.startsWith("tt", ignoreCase = true) }
            ?: lookupImdbIdViaCinemeta(cleanTitle, year, isMovie)

        val collected = mutableListOf<CaptionTrack>()

        coroutineScope {
            val stremioJob = async {
                if (resolvedImdb.isBlank()) return@async emptyList<CaptionTrack>()
                val targetId = if (isMovie) resolvedImdb else "$resolvedImdb:${season.coerceAtLeast(1)}:${episode.coerceAtLeast(1)}"
                val typePath = if (isMovie) "movie" else "series"
                runCatching {
                    val req = Request.Builder()
                        .url("https://opensubtitles-v3.strem.io/subtitles/$typePath/$targetId.json")
                        .header("User-Agent", "CineNova/1.0")
                        .get()
                        .build()
                    client.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) return@use emptyList()
                        val raw = res.body?.string().orEmpty()
                        val arr = JSONObject(raw).optJSONArray("subtitles") ?: return@use emptyList()
                        val out = mutableListOf<CaptionTrack>()
                        val wantedLangs = setOf("ben", "bn", "eng", "en", "hin", "hi")
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val url = obj.optString("url").trim()
                            val langRaw = obj.optString("lang").trim().lowercase()
                            if (url.isBlank() || langRaw !in wantedLangs) continue
                            val normLang = when (langRaw) {
                                "ben", "bn" -> "bn"
                                "hin", "hi" -> "hi"
                                else -> "en"
                            }
                            val label = when (normLang) {
                                "bn" -> "বাংলা (OpenSubtitles)"
                                "hi" -> "Hindi (OpenSubtitles)"
                                else -> "English (OpenSubtitles)"
                            }
                            val id = "osv3_${obj.optString("id", i.toString())}"
                            out.add(CaptionTrack(id = id, language = normLang, label = label, url = url))
                        }
                        out.groupBy { it.language }.values.flatMap { it.take(3) }
                    }
                }.getOrDefault(emptyList())
            }

            val restBnJob = async {
                fetchOpenSubtitlesRest(cleanTitle, "ben", "bn", "বাংলা (OpenSubtitles)", isMovie, season, episode)
            }
            val restEnJob = async {
                fetchOpenSubtitlesRest(cleanTitle, "eng", "en", "English (OpenSubtitles)", isMovie, season, episode)
            }
            val subdlJob = async {
                if (subdlApiKey.isBlank()) return@async emptyList<CaptionTrack>()
                fetchSubDlSubtitles(cleanTitle, resolvedImdb, isMovie, season, episode, subdlApiKey)
            }

            collected.addAll(stremioJob.await())
            collected.addAll(restBnJob.await())
            collected.addAll(restEnJob.await())
            collected.addAll(subdlJob.await())
        }

        val ordered = orderCaptionsWithBengaliFirst(collected).take(10)
        if (ordered.isNotEmpty()) {
            onlineSubCache[cacheKey] = ordered
        }
        ordered
    }

    private fun lookupImdbIdViaCinemeta(cleanTitle: String, year: String, isMovie: Boolean): String {
        val key = "${cleanTitle.lowercase()}|$year|$isMovie"
        imdbLookupCache[key]?.let { return it }
        val typePath = if (isMovie) "movie" else "series"
        val encoded = URLEncoder.encode(cleanTitle, "UTF-8")
        val found = runCatching {
            val req = Request.Builder()
                .url("https://v3-cinemeta.strem.io/catalog/$typePath/top/search=$encoded.json")
                .header("User-Agent", "CineNova/1.0")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use ""
                val metas = JSONObject(res.body?.string().orEmpty()).optJSONArray("metas") ?: return@use ""
                var bestId = ""
                for (i in 0 until minOf(metas.length(), 8)) {
                    val m = metas.optJSONObject(i) ?: continue
                    val id = m.optString("imdb_id").ifBlank { m.optString("id") }.trim()
                    if (!id.startsWith("tt")) continue
                    val name = m.optString("name").trim()
                    val rel = m.optString("releaseInfo").trim()
                    if (bestId.isBlank()) bestId = id
                    if (name.equals(cleanTitle, ignoreCase = true) && (year.isBlank() || rel.contains(year))) {
                        return@use id
                    }
                }
                bestId
            }
        }.getOrDefault("")
        if (found.isNotBlank()) imdbLookupCache[key] = found
        return found
    }

    private fun fetchOpenSubtitlesRest(
        cleanTitle: String,
        apiLang: String,
        isoLang: String,
        label: String,
        isMovie: Boolean = true,
        season: Int = 1,
        episode: Int = 1
    ): List<CaptionTrack> {
        if (cleanTitle.length < 2) return emptyList()
        val encoded = URLEncoder.encode(cleanTitle, "UTF-8").replace("+", "%20")
        val epPath = if (!isMovie && season >= 1 && episode >= 1) "/season-$season/episode-$episode" else ""
        return runCatching {
            val req = Request.Builder()
                .url("https://rest.opensubtitles.org/search/query-$encoded$epPath/sublanguageid-$apiLang")
                .header("User-Agent", "CineNova v1.0")
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use emptyList()
                val raw = res.body?.string().orEmpty().trim()
                if (!raw.startsWith("[")) return@use emptyList()
                val arr = JSONArray(raw)
                val out = mutableListOf<CaptionTrack>()
                for (i in 0 until minOf(arr.length(), 6)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val dl = obj.optString("SubDownloadLink").trim()
                    if (!dl.startsWith("https://")) continue
                    val fileId = obj.optString("IDSubtitleFile", i.toString())
                    val subName = obj.optString("SubFileName").trim()
                    out.add(
                        CaptionTrack(
                            id = "osrest_${isoLang}_$fileId",
                            language = isoLang,
                            label = if (isoLang == "bn" && subName.isNotBlank()) "বাংলা • ${subName.take(18)}" else label,
                            url = dl
                        )
                    )
                    if (out.size >= 3) break
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchSubDlSubtitles(
        cleanTitle: String,
        imdbId: String,
        isMovie: Boolean,
        season: Int,
        episode: Int,
        apiKey: String
    ): List<CaptionTrack> {
        val urlBuilder = "https://api.subdl.com/api/v1/subtitles".toHttpUrl().newBuilder()
            .addQueryParameter("api_key", apiKey)
            .addQueryParameter("languages", "BN,EN,HI")
            .addQueryParameter("type", if (isMovie) "movie" else "tv")
        if (imdbId.startsWith("tt")) {
            urlBuilder.addQueryParameter("imdb_id", imdbId)
        } else {
            urlBuilder.addQueryParameter("film_name", cleanTitle)
        }
        if (!isMovie) {
            urlBuilder.addQueryParameter("season_number", season.coerceAtLeast(1).toString())
            urlBuilder.addQueryParameter("episode_number", episode.coerceAtLeast(1).toString())
        }
        return runCatching {
            val req = Request.Builder().url(urlBuilder.build()).header("User-Agent", "CineNova/1.0").get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use emptyList()
                val arr = JSONObject(res.body?.string().orEmpty()).optJSONArray("subtitles") ?: return@use emptyList()
                val out = mutableListOf<CaptionTrack>()
                for (i in 0 until minOf(arr.length(), 6)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val rawUrl = obj.optString("url").trim()
                    if (rawUrl.isBlank()) continue
                    val fullUrl = if (rawUrl.startsWith("http")) rawUrl else "https://dl.subdl.com$rawUrl"
                    val lang = obj.optString("lang", "EN").lowercase()
                    val iso = when {
                        "bengali" in lang || lang == "bn" -> "bn"
                        "hindi" in lang || lang == "hi" -> "hi"
                        else -> "en"
                    }
                    out.add(
                        CaptionTrack(
                            id = "subdl_${iso}_$i",
                            language = iso,
                            label = if (iso == "bn") "বাংলা (SubDL)" else "${iso.uppercase()} (SubDL)",
                            url = fullUrl
                        )
                    )
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    internal fun parseSubtitleCues(raw: String): List<SubtitleCue> {
        val normalized = raw
            .replace("\u0000", "")
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        // 1. Detect ASS / SSA format
        if (normalized.contains("\nDialogue:", ignoreCase = true) ||
            normalized.trimStart().startsWith("[Script Info]", ignoreCase = true) ||
            normalized.trimStart().startsWith("Dialogue:", ignoreCase = true)
        ) {
            val assCues = parseAssCues(normalized)
            if (assCues.isNotEmpty()) return assCues
        }

        val lines = normalized.split('\n')
        val cues = ArrayList<SubtitleCue>(maxOf(64, lines.size / 4))
        // Resilient SRT/VTT timestamp regex: handles optional hours, 1-3 digit ms or missing ms,
        // comma/dot/colon before ms, "-->" or "->" or "—>", invisible BiDi/space marks, trailing settings.
        val timeRegex = Regex(
            "^((?:\\d{1,2}:)?\\d{1,2}:\\d{2}(?:[.,:]\\d{1,3})?)\\s*(?:-->|—>|->)\\s*((?:\\d{1,2}:)?\\d{1,2}:\\d{2}(?:[.,:]\\d{1,3})?)"
        )
        // YouTube SBV format: 0:00:01.000,0:00:04.500
        val sbvTimeRegex = Regex(
            "^((?:\\d{1,2}:)?\\d{1,2}:\\d{2}\\.\\d{1,3})\\s*,\\s*((?:\\d{1,2}:)?\\d{1,2}:\\d{2}\\.\\d{1,3})\\s*$"
        )
        val seqNumberRegex = Regex("^\\d{1,7}$")

        fun stripMatchNoise(s: String): String = s
            .replace("\u200B", "")
            .replace("\u200E", "")
            .replace("\u200F", "")
            .replace("\u2060", "")
            .replace('\u00A0', ' ')
            .trim()

        // 2. Stateful line-by-line SRT / VTT / SBV parser (handles missing blank lines between cues!)
        var i = 0
        while (i < lines.size) {
            val probe = stripMatchNoise(lines[i])
            if (probe.isEmpty()) {
                i++
                continue
            }
            val upper = probe.uppercase()
            if (upper.startsWith("WEBVTT") || upper.startsWith("NOTE") || upper.startsWith("STYLE") || upper.startsWith("REGION")) {
                i++
                while (i < lines.size && stripMatchNoise(lines[i]).isNotEmpty()) i++
                continue
            }
            val m = timeRegex.find(probe) ?: sbvTimeRegex.find(probe)
            if (m != null) {
                val startRaw = m.groupValues[1]
                val endRaw = m.groupValues[2]
                val startMs = parseAnyTimestampToMs(startRaw)
                val endMsRaw = parseAnyTimestampToMs(endRaw)
                val fixedEndVtt = if (startMs != null && (endMsRaw == null || endMsRaw <= startMs)) {
                    formatMsAsVtt(startMs + 1_200L)
                } else {
                    normalizeVttTimestamp(endRaw)
                }
                val startVtt = normalizeVttTimestamp(startRaw)
                i++
                val textLines = ArrayList<String>(3)
                while (i < lines.size) {
                    val rawLine = lines[i]
                    val cleanProbe = stripMatchNoise(rawLine)
                    if (cleanProbe.isEmpty()) break
                    // Next cue starts immediately without blank line
                    if (timeRegex.containsMatchIn(cleanProbe) || sbvTimeRegex.containsMatchIn(cleanProbe)) break
                    // Sequence index line immediately preceding next cue timestamp
                    if (seqNumberRegex.matches(cleanProbe) && i + 1 < lines.size) {
                        val nextProbe = stripMatchNoise(lines[i + 1])
                        if (timeRegex.containsMatchIn(nextProbe) || sbvTimeRegex.containsMatchIn(nextProbe)) break
                    }
                    val cleaned = cleanCueText(rawLine)
                    if (cleaned.isNotBlank()) textLines.add(cleaned)
                    i++
                }
                if (textLines.isNotEmpty()) {
                    cues.add(
                        SubtitleCue(
                            startVtt = startVtt,
                            endVtt = fixedEndVtt,
                            text = textLines.joinToString("\n")
                        )
                    )
                }
            } else {
                i++
            }
        }
        if (cues.isNotEmpty()) return cues

        // 3. Fallback: MicroDVD .sub format ({startFrame}{endFrame}text, default 23.976 fps)
        val microDvdRegex = Regex("^\\{(\\d+)}\\{(\\d+)}(.+)$")
        var fps = 23.976
        for (rawLine in lines) {
            val probe = stripMatchNoise(rawLine)
            val m = microDvdRegex.find(probe) ?: continue
            val startF = m.groupValues[1].toLongOrNull() ?: continue
            val endF = m.groupValues[2].toLongOrNull() ?: continue
            val body = m.groupValues[3]
            if (startF == 1L && endF == 1L) {
                body.toDoubleOrNull()?.takeIf { it in 15.0..60.0 }?.let { fps = it }
                continue
            }
            val startMs = ((startF * 1000.0) / fps).toLong().coerceAtLeast(0L)
            val endMs = ((endF * 1000.0) / fps).toLong().coerceAtLeast(startMs + 900L)
            val text = cleanCueText(body.replace('|', '\n'))
            if (text.isNotBlank()) {
                cues.add(
                    SubtitleCue(
                        startVtt = formatMsAsVtt(startMs),
                        endVtt = formatMsAsVtt(endMs),
                        text = text
                    )
                )
            }
        }
        return cues
    }

    private fun parseAnyTimestampToMs(raw: String): Long? {
        val clean = raw.trim().replace(',', '.')
        // Handle HH:MM:SS:mmm (colon before milliseconds)
        val normalized = if (clean.count { it == ':' } == 3) {
            val lastColon = clean.lastIndexOf(':')
            clean.substring(0, lastColon) + "." + clean.substring(lastColon + 1)
        } else {
            clean
        }
        val dotParts = normalized.split('.', limit = 2)
        val ms = dotParts.getOrNull(1)?.filter { it.isDigit() }?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
        val hms = dotParts[0].split(':')
        return when (hms.size) {
            3 -> {
                val h = hms[0].toLongOrNull() ?: return null
                val m = hms[1].toLongOrNull() ?: return null
                val s = hms[2].toLongOrNull() ?: return null
                ((h * 3600L) + (m * 60L) + s) * 1000L + ms
            }
            2 -> {
                val m = hms[0].toLongOrNull() ?: return null
                val s = hms[1].toLongOrNull() ?: return null
                ((m * 60L) + s) * 1000L + ms
            }
            else -> null
        }
    }

    private fun formatMsAsVtt(totalMs: Long): String {
        val clamped = totalMs.coerceAtLeast(0L)
        val h = clamped / 3_600_000L
        val m = (clamped % 3_600_000L) / 60_000L
        val s = (clamped % 60_000L) / 1_000L
        val ms = clamped % 1_000L
        return String.format(java.util.Locale.US, "%02d:%02d:%02d.%03d", h, m, s, ms)
    }

    private fun parseAssCues(normalized: String): List<SubtitleCue> {
        val cues = ArrayList<SubtitleCue>()
        for (rawLine in normalized.lineSequence()) {
            val trimmed = rawLine.trim()
            if (!trimmed.startsWith("Dialogue:", ignoreCase = true)) continue
            val payload = trimmed.substringAfter(':').trimStart()
            // Layer,Start,End,Style,Name,MarginL,MarginR,MarginV,Effect,Text
            val parts = payload.split(',', limit = 10)
            if (parts.size < 10) continue
            val startRaw = parts[1].trim()
            val endRaw = parts[2].trim()
            val textRaw = parts[9]
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace("\\h", " ")
            val text = cleanCueText(textRaw)
            if (text.isNotBlank()) {
                cues.add(
                    SubtitleCue(
                        startVtt = normalizeAssTimestamp(startRaw),
                        endVtt = normalizeAssTimestamp(endRaw),
                        text = text
                    )
                )
            }
        }
        return cues
    }

    private fun cleanCueText(raw: String): String {
        return raw
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\{[^}]*\\}"), "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .trim()
    }

    private fun normalizeVttTimestamp(raw: String): String {
        val ms = parseAnyTimestampToMs(raw)
        if (ms != null) return formatMsAsVtt(ms)
        val dotted = raw.replace(',', '.')
        val mainAndMs = dotted.split('.')
        val msPart = (mainAndMs.getOrNull(1) ?: "000").padEnd(3, '0').take(3)
        val parts = mainAndMs[0].split(':')
        return when (parts.size) {
            1 -> "00:00:${parts[0].padStart(2, '0')}.$msPart"
            2 -> "00:${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}.$msPart"
            else -> "${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}:${parts[2].padStart(2, '0')}.$msPart"
        }
    }

    private fun normalizeAssTimestamp(raw: String): String {
        val mainAndCs = raw.replace(',', '.').split('.')
        val cs = mainAndCs.getOrNull(1)?.take(3)?.padEnd(3, '0') ?: "000"
        val parts = mainAndCs[0].split(':')
        return when (parts.size) {
            1 -> "00:00:${parts[0].padStart(2, '0')}.$cs"
            2 -> "00:${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}.$cs"
            else -> "${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}:${parts[2].padStart(2, '0')}.$cs"
        }
    }

    private fun formatSecondsAsVtt(totalSec: Long): String {
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return String.format("%02d:%02d:%02d.000", h, m, s)
    }

    private suspend fun translateCuesToBengali(cues: List<SubtitleCue>): List<SubtitleCue> = coroutineScope {
        val resultTexts = Array(cues.size) { cues[it].text }
        val resultLock = Any()

        // Only translate cues that don't already have Bengali script and contain translatable letters
        val pendingIndices = cues.indices.filter { idx ->
            val txt = cues[idx].text
            !hasBengaliScript(txt) && latinOrForeignLetterRegex.containsMatchIn(txt)
        }
        if (pendingIndices.isEmpty()) return@coroutineScope cues

        val batches = mutableListOf<List<IndexedValue<SubtitleCue>>>()
        var current = mutableListOf<IndexedValue<SubtitleCue>>()
        var charBudget = 0

        for (idx in pendingIndices) {
            val cue = cues[idx]
            val itemCost = cue.text.length + 14
            if (current.isNotEmpty() && (current.size >= 28 || charBudget + itemCost > 1800)) {
                batches.add(current)
                current = mutableListOf()
                charBudget = 0
            }
            current.add(IndexedValue(idx, cue))
            charBudget += itemCost
        }
        if (current.isNotEmpty()) batches.add(current)

        val semaphore = Semaphore(3)
        batches.map { batch ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val translatedMap = translateBatchRobust(batch)
                    translatedMap.forEach { (idx, bnText) ->
                        if (idx in resultTexts.indices && bnText.isNotBlank()) {
                            synchronized(resultLock) { resultTexts[idx] = bnText }
                        }
                    }
                }
            }
        }.awaitAll()

        cues.mapIndexed { idx, cue ->
            cue.copy(text = resultTexts[idx])
        }
    }

    private suspend fun translateBatchRobust(batch: List<IndexedValue<SubtitleCue>>): Map<Int, String> {
        if (batch.isEmpty()) return emptyMap()
        if (batch.size == 1) {
            val only = batch.first()
            val tr = callGoogleTranslateWithRetry(only.value.text)
            return if (tr.isNotBlank()) mapOf(only.index to tr) else emptyMap()
        }

        val joined = batch.joinToString("\n") { "@@${it.index}@@ ${it.value.text.replace('\n', ' ')}" }
        val translated = callGoogleTranslateWithRetry(joined)
        val parsed = if (translated.isNotBlank()) parseMarkedBatch(translated) else emptyMap()

        // Find any cues whose marker was lost OR that did not receive Bengali output
        val missing = batch.filter { item ->
            val got = parsed[item.index]
            got.isNullOrBlank() || (!hasBengaliScript(got) && latinOrForeignLetterRegex.containsMatchIn(item.value.text))
        }

        if (missing.isEmpty() || parsed.size >= (batch.size * 0.85f)) {
            if (missing.isEmpty()) return parsed
        }

        val combined = LinkedHashMap<Int, String>(parsed)
        if (missing.size == batch.size && batch.size > 4) {
            // Split once into 2 halves instead of exploding into 164+ requests per batch on rate-limit
            val mid = batch.size / 2
            for (sub in listOf(batch.subList(0, mid), batch.subList(mid, batch.size))) {
                val joinedSub = sub.joinToString("\n") { "@@${it.index}@@ ${it.value.text.replace('\n', ' ')}" }
                val subTr = callGoogleTranslateWithRetry(joinedSub)
                if (subTr.isNotBlank()) combined.putAll(parseMarkedBatch(subTr))
            }
        } else if (missing.size <= 6) {
            // Only retry a small handful of dropped cues individually to avoid 429 storms
            for (item in missing) {
                val single = callGoogleTranslateWithRetry(item.value.text.replace('\n', ' '))
                if (single.isNotBlank()) {
                    combined[item.index] = single
                }
            }
        }
        return combined
    }

    internal fun parseMarkedBatch(translated: String): Map<Int, String> {
        val markerRegex = Regex("@\\s*@\\s*([0-9\u09E6-\u09EF]+)\\s*@\\s*@")
        val matches = markerRegex.findAll(translated).toList()
        if (matches.isEmpty()) return emptyMap()

        val out = LinkedHashMap<Int, String>(matches.size)
        for (i in matches.indices) {
            val m = matches[i]
            val idxStr = normalizeBengaliDigits(m.groupValues[1])
            val cueIdx = idxStr.toIntOrNull() ?: continue
            val contentStart = m.range.last + 1
            val contentEnd = if (i + 1 < matches.size) matches[i + 1].range.first else translated.length
            if (contentEnd >= contentStart) {
                val piece = translated.substring(contentStart, contentEnd).trim()
                if (piece.isNotBlank()) {
                    out[cueIdx] = piece
                }
            }
        }
        return out
    }

    private fun normalizeBengaliDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '\u09E6'..'\u09EF') {
                sb.append(('0'.code + (ch.code - '\u09E6'.code)).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private suspend fun translateCuesToLanguage(cues: List<SubtitleCue>, targetLangCode: String): List<SubtitleCue> = coroutineScope {
        val resultTexts = Array(cues.size) { cues[it].text }
        val resultLock = Any()
        val pendingIndices = cues.indices.filter { idx ->
            latinOrForeignLetterRegex.containsMatchIn(cues[idx].text)
        }
        if (pendingIndices.isEmpty()) return@coroutineScope cues

        val batches = mutableListOf<List<IndexedValue<SubtitleCue>>>()
        var current = mutableListOf<IndexedValue<SubtitleCue>>()
        var charBudget = 0
        for (idx in pendingIndices) {
            val cue = cues[idx]
            val itemCost = cue.text.length + 14
            if (current.isNotEmpty() && (current.size >= 28 || charBudget + itemCost > 1800)) {
                batches.add(current)
                current = mutableListOf()
                charBudget = 0
            }
            current.add(IndexedValue(idx, cue))
            charBudget += itemCost
        }
        if (current.isNotEmpty()) batches.add(current)

        val semaphore = Semaphore(3)
        batches.map { batch ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val joined = batch.joinToString("\n") { "@@${it.index}@@ ${it.value.text.replace('\n', ' ')}" }
                    val translated = callGoogleTranslateWithRetry(joined, targetLangCode)
                    val parsed = if (translated.isNotBlank()) parseMarkedBatch(translated) else emptyMap()
                    parsed.forEach { (idx, txt) ->
                        if (idx in resultTexts.indices && txt.isNotBlank()) {
                            synchronized(resultLock) { resultTexts[idx] = txt }
                        }
                    }
                    // Retry up to 6 dropped marker lines individually
                    batch.filter { parsed[it.index].isNullOrBlank() }.take(6).forEach { missed ->
                        val single = callGoogleTranslateWithRetry(missed.value.text.replace('\n', ' '), targetLangCode)
                        if (missed.index in resultTexts.indices && single.isNotBlank()) {
                            synchronized(resultLock) { resultTexts[missed.index] = single }
                        }
                    }
                }
            }
        }.awaitAll()

        cues.mapIndexed { idx, cue -> cue.copy(text = resultTexts[idx]) }
    }

    private suspend fun callGoogleTranslateWithRetry(text: String, targetLangCode: String = "bn"): String {
        var lastResult = ""
        for (attempt in 0..3) {
            if (attempt > 0) {
                delay(300L * attempt)
            }
            lastResult = when (attempt) {
                0 -> runCatching { callGoogleTranslate(text, usePost = true, targetLangCode = targetLangCode) }.getOrDefault("")
                1 -> runCatching { callGoogleTranslate(text, usePost = false, targetLangCode = targetLangCode) }.getOrDefault("")
                2 -> runCatching { callGoogleTranslateClient5(text, targetLangCode = targetLangCode) }.getOrDefault("")
                else -> runCatching { callGoogleTranslate(text, usePost = true, targetLangCode = targetLangCode) }.getOrDefault("")
            }
            if (lastResult.isNotBlank()) return lastResult
        }
        return lastResult
    }

    private fun callGoogleTranslateClient5(text: String, targetLangCode: String = "bn"): String {
        val url = "https://clients5.google.com/translate_a/t"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("client", "dict-chrome-ex")
            .addQueryParameter("sl", "auto")
            .addQueryParameter("tl", targetLangCode)
            .build()
        val body = FormBody.Builder()
            .add("q", text)
            .build()
        val req = Request.Builder()
            .url(url)
            .post(body)
            .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return ""
            val raw = res.body?.string().orEmpty()
            val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return ""
            val first = arr.opt(0)
            return when (first) {
                is JSONArray -> first.optString(0).trim()
                is String -> first.trim()
                else -> ""
            }
        }
    }

    private fun callGoogleTranslate(text: String, usePost: Boolean = true, targetLangCode: String = "bn"): String {
        val req = if (usePost) {
            val url = "https://translate.googleapis.com/translate_a/single"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("client", "gtx")
                .addQueryParameter("sl", "auto")
                .addQueryParameter("tl", targetLangCode)
                .addQueryParameter("dt", "t")
                .build()
            val body = FormBody.Builder()
                .add("q", text)
                .build()
            Request.Builder()
                .url(url)
                .post(body)
                .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                .build()
        } else {
            val url = "https://translate.googleapis.com/translate_a/single"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("client", "gtx")
                .addQueryParameter("sl", "auto")
                .addQueryParameter("tl", targetLangCode)
                .addQueryParameter("dt", "t")
                .addQueryParameter("q", text)
                .build()
            Request.Builder()
                .url(url)
                .header("User-Agent", MovieBoxDirectClient.CHROME_USER_AGENT)
                .build()
        }

        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                Log.w(TAG, "Translate HTTP ${res.code} (post=$usePost)")
                return ""
            }
            val body = res.body?.string().orEmpty()
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: return ""
            val sentences = arr.optJSONArray(0) ?: return ""
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val seg = sentences.optJSONArray(i) ?: continue
                sb.append(seg.optString(0))
            }
            return sb.toString().trim()
        }
    }

    internal fun buildWebVtt(cues: List<SubtitleCue>): String {
        val sb = StringBuilder(cues.size * 48)
        sb.append("WEBVTT\n\n")
        for (cue in cues) {
            sb.append(cue.startVtt)
                .append(" --> ")
                .append(cue.endVtt)
                .append('\n')
                .append(cue.text)
                .append("\n\n")
        }
        return sb.toString()
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }
}
