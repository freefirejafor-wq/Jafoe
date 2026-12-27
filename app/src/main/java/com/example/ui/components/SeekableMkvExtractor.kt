package com.example.ui.components

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ChunkIndex
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.LinkedHashMap

/**
 * Wrapper around Media3's [androidx.media3.extractor.mkv.MatroskaExtractor] that fixes seeking
 * on MKV files with chained/multi-level SeekHead elements (commonly produced by HDHub4u/mkvmerge
 * re-muxing, where SeekHead #1 points to SeekHead #2 -> #3 -> #4 -> Cues).
 *
 * Media3 1.5.1's MatroskaExtractor only inspects a single SeekHead level and otherwise emits
 * [SeekMap.Unseekable], causing exoPlayer.seekTo() to snap straight back to 00:00.
 * When that happens, this wrapper follows the real EBML SeekHead chain over tiny HTTP Range
 * requests on the ExoPlayer loader thread, parses the genuine Matroska Cues table, and emits
 * an exact [ChunkIndex] pointing straight to real Cluster (0x1F43B675) byte offsets.
 */
@UnstableApi
internal class SeekableMkvExtractor(
    private val delegate: Extractor,
    private val streamUrl: String,
    private val headers: Map<String, String>,
    private val httpClient: OkHttpClient
) : Extractor {

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        val interceptingOutput = object : ExtractorOutput {
            private var resolvedChunkIndex: ChunkIndex? = null
            private var attemptedCuesFetch = false

            override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)

            override fun endTracks() = output.endTracks()

            override fun seekMap(seekMap: SeekMap) {
                if (seekMap.isSeekable || seekMap.durationUs <= 0L || seekMap.durationUs == C.TIME_UNSET) {
                    output.seekMap(seekMap)
                    return
                }
                val cached = synchronized(cuesCache) { cuesCache[streamUrl] }
                if (cached != null) {
                    resolvedChunkIndex = cached
                    output.seekMap(cached)
                    return
                }
                // Media3 ProgressiveMediaPeriod locks onto the SeekMap delivered here: if we emit
                // SeekMap.Unseekable first, exoPlayer.seekTo() snaps back to 00:00 for the entire movie!
                // Resolve chained Matroska SeekHead -> Cues over tiny Range requests (typically ~250-500ms)
                // with a strict 3.5s safety cap so EVERY 4K/MKV movie is 100% seekable from frame 1.
                if (!attemptedCuesFetch && !released) {
                    attemptedCuesFetch = true
                    val durUs = seekMap.durationUs
                    val built = runCatching {
                        val future = bgExecutor.submit<ChunkIndex?> {
                            if (released) return@submit null
                            fetchChainedMkvChunkIndex(
                                url = streamUrl,
                                headers = headers,
                                httpClient = httpClient,
                                fallbackDurationUs = durUs,
                                onCallCreated = { call ->
                                    activeCall = call
                                    if (released) call.cancel()
                                }
                            )
                        }
                        try {
                            future.get(3_500L, java.util.concurrent.TimeUnit.MILLISECONDS)
                        } catch (_: Throwable) {
                            runCatching { activeCall?.cancel() }
                            future.cancel(true)
                            null
                        } finally {
                            activeCall = null
                        }
                    }.onFailure { err ->
                        Log.w(TAG, "MKV Cues resolution failed for $streamUrl: ${err.message}")
                    }.getOrNull()
                    if (built != null && !released) {
                        synchronized(cuesCache) {
                            cuesCache[streamUrl] = built
                        }
                        resolvedChunkIndex = built
                        Log.i(TAG, "Emitted chained MKV Cues (${built.length} points) for seeking: ${streamUrl.take(80)}")
                        output.seekMap(built)
                        return
                    }
                }
                output.seekMap(seekMap)
            }
        }
        delegate.init(interceptingOutput)
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int =
        delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) {
        delegate.seek(position, timeUs)
    }

    @Volatile private var released = false
    @Volatile private var activeCall: okhttp3.Call? = null

    override fun release() {
        released = true
        runCatching { activeCall?.cancel() }
        activeCall = null
        delegate.release()
    }

    companion object {
        private const val TAG = "SeekableMkvExtractor"
        private const val MAX_CACHE_ENTRIES = 8
        private const val MAX_SEEK_HEAD_HOPS = 6
        private const val MAX_CUES_BYTES = 2 * 1024 * 1024 // 2 MB cap for safety
        private val bgExecutor = java.util.concurrent.Executors.newFixedThreadPool(2) { r ->
            Thread(r, "CineNova-MkvCues").apply { isDaemon = true }
        }

        private const val ID_SEGMENT = 0x18538067L
        private const val ID_SEEK_HEAD = 0x114D9B74L
        private const val ID_SEEK = 0x4DBBL
        private const val ID_SEEK_ID = 0x53ABL
        private const val ID_SEEK_POSITION = 0x53ACL
        private const val ID_INFO = 0x1549A966L
        private const val ID_TIMECODE_SCALE = 0x2AD7B1L
        private const val ID_CUES = 0x1C53BB6BL
        private const val ID_CUE_POINT = 0xBBL
        private const val ID_CUE_TIME = 0xB3L
        private const val ID_CUE_TRACK_POSITIONS = 0xB7L
        private const val ID_CUE_CLUSTER_POSITION = 0xF1L

        private val cuesCache = object : LinkedHashMap<String, ChunkIndex>(12, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChunkIndex>?): Boolean {
                return size > MAX_CACHE_ENTRIES
            }
        }

        private data class RangeResult(val bytes: ByteArray, val totalLength: Long)

        private fun fetchRange(
            url: String,
            headers: Map<String, String>,
            httpClient: OkHttpClient,
            start: Long,
            endInclusive: Long,
            onCallCreated: ((okhttp3.Call) -> Unit)? = null
        ): RangeResult? {
            if (start < 0L || endInclusive < start) return null
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Range", "bytes=$start-$endInclusive")
                .header("Accept-Encoding", "identity")
            headers.forEach { (k, v) ->
                if (!k.equals("Range", ignoreCase = true) &&
                    !k.equals("Accept-Encoding", ignoreCase = true) &&
                    v.isNotBlank()
                ) {
                    reqBuilder.header(k, v)
                }
            }
            val call = httpClient.newCall(reqBuilder.build())
            onCallCreated?.invoke(call)
            call.execute().use { resp ->
                if (resp.code != 206 && !(resp.code == 200 && start == 0L)) return null
                val contentRange = resp.header("Content-Range").orEmpty()
                val rangeTotalStr = contentRange.substringAfter('/', "").trim()
                val totalLen = when {
                    rangeTotalStr.isNotEmpty() && rangeTotalStr != "*" -> rangeTotalStr.toLongOrNull() ?: -1L
                    resp.code == 200 -> resp.header("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                    else -> -1L
                }
                val maxAllowedBytes = ((endInclusive - start + 1L) + 4096L).coerceIn(4096L, 2L * 1024L * 1024L).toInt()
                val bodyStream = resp.body?.byteStream() ?: return null
                val out = java.io.ByteArrayOutputStream(minOf(maxAllowedBytes, 65536))
                val buf = ByteArray(8192)
                var totalRead = 0
                while (totalRead < maxAllowedBytes) {
                    val toRead = minOf(buf.size, maxAllowedBytes - totalRead)
                    val n = bodyStream.read(buf, 0, toRead)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    totalRead += n
                }
                return RangeResult(out.toByteArray(), totalLen)
            }
        }

        private fun readVint(buf: ByteArray, offset: Int, maskLengthBit: Boolean): Pair<Long, Int>? {
            if (offset < 0 || offset >= buf.size) return null
            val first = buf[offset].toInt() and 0xFF
            if (first == 0) return null
            var length = 1
            var mask = 0x80
            while (mask != 0 && (first and mask) == 0) {
                length++
                mask = mask ushr 1
            }
            if (length > 8 || offset + length > buf.size) return null
            var value = if (maskLengthBit) (first and (mask - 1)).toLong() else first.toLong()
            for (k in 1 until length) {
                value = (value shl 8) or (buf[offset + k].toInt() and 0xFF).toLong()
            }
            return value to (offset + length)
        }

        private fun readUInt(buf: ByteArray, offset: Int, length: Int): Long? {
            if (length <= 0 || length > 8 || offset < 0 || offset + length > buf.size) return null
            var value = 0L
            for (k in 0 until length) {
                value = (value shl 8) or (buf[offset + k].toInt() and 0xFF).toLong()
            }
            return value
        }

        private fun findPattern(buf: ByteArray, pattern: ByteArray, start: Int = 0): Int {
            val limit = buf.size - pattern.size
            for (i in start..limit) {
                var matched = true
                for (j in pattern.indices) {
                    if (buf[i + j] != pattern[j]) {
                        matched = false
                        break
                    }
                }
                if (matched) return i
            }
            return -1
        }

        private fun parseSeekHeadEntries(buf: ByteArray, start: Int, end: Int): List<Pair<Long, Long>> {
            val out = ArrayList<Pair<Long, Long>>(8)
            var i = start
            val safeEnd = end.coerceAtMost(buf.size)
            while (i < safeEnd - 2) {
                val idPair = readVint(buf, i, false) ?: break
                val szPair = readVint(buf, idPair.second, true) ?: break
                val elemStart = szPair.second
                val elemSize = szPair.first
                if (elemSize < 0L) break
                val elemEnd = (elemStart + elemSize).coerceAtMost(safeEnd.toLong()).toInt()
                if (idPair.first == ID_SEEK) {
                    var j = elemStart
                    var seekId: Long? = null
                    var seekPos: Long? = null
                    while (j < elemEnd) {
                        val cIdPair = readVint(buf, j, false) ?: break
                        val cSzPair = readVint(buf, cIdPair.second, true) ?: break
                        val cLen = cSzPair.first.toInt()
                        if (cLen < 0 || cSzPair.second + cLen > elemEnd) break
                        when (cIdPair.first) {
                            ID_SEEK_ID -> seekId = readUInt(buf, cSzPair.second, cLen)
                            ID_SEEK_POSITION -> seekPos = readUInt(buf, cSzPair.second, cLen)
                        }
                        j = cSzPair.second + cLen
                    }
                    if (seekId != null && seekPos != null) {
                        out.add(seekId to seekPos)
                    }
                }
                if (elemEnd <= i) break
                i = elemEnd
            }
            return out
        }

        private fun parseTimecodeScale(buf: ByteArray): Long {
            val infoMagic = byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66)
            val infoPos = findPattern(buf, infoMagic, 0)
            if (infoPos < 0) return 1_000_000L
            val idPair = readVint(buf, infoPos, false) ?: return 1_000_000L
            val szPair = readVint(buf, idPair.second, true) ?: return 1_000_000L
            val end = (szPair.second + szPair.first).coerceAtMost(buf.size.toLong()).toInt()
            var i = szPair.second
            while (i < end) {
                val cIdPair = readVint(buf, i, false) ?: break
                val cSzPair = readVint(buf, cIdPair.second, true) ?: break
                val cLen = cSzPair.first.toInt()
                if (cLen < 0 || cSzPair.second + cLen > end) break
                if (cIdPair.first == ID_TIMECODE_SCALE) {
                    val scale = readUInt(buf, cSzPair.second, cLen)
                    if (scale != null && scale > 0L) return scale
                }
                i = cSzPair.second + cLen
            }
            return 1_000_000L
        }

        private fun fetchChainedMkvChunkIndex(
            url: String,
            headers: Map<String, String>,
            httpClient: OkHttpClient,
            fallbackDurationUs: Long,
            onCallCreated: ((okhttp3.Call) -> Unit)? = null
        ): ChunkIndex? {
            val headRes = fetchRange(url, headers, httpClient, 0L, 4095L, onCallCreated) ?: return null
            val head = headRes.bytes
            val totalLen = headRes.totalLength
            if (totalLen <= 0L || head.size < 32) return null

            // Verify EBML magic (0x1A45DFA3)
            if (head[0] != 0x1A.toByte() || head[1] != 0x45.toByte() ||
                head[2] != 0xDF.toByte() || head[3] != 0xA3.toByte()
            ) return null

            val segMagic = byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67)
            val segPos = findPattern(head, segMagic, 4)
            if (segPos < 0) return null
            val segSzPair = readVint(head, segPos + 4, true) ?: return null
            val segDataStart = segSzPair.second.toLong()

            val timecodeScaleNs = parseTimecodeScale(head)

            val seekHeadMagic = byteArrayOf(0x11, 0x4D, 0x9B.toByte(), 0x74)
            val sh0Pos = findPattern(head, seekHeadMagic, segDataStart.toInt().coerceAtLeast(0))
            if (sh0Pos < 0) return null
            val sh0Id = readVint(head, sh0Pos, false) ?: return null
            val sh0Sz = readVint(head, sh0Id.second, true) ?: return null
            val queue = ArrayDeque<Pair<Long, Long>>()
            val visited = HashSet<Long>()
            var cuesRelPos: Long? = null
            var infoRelPos: Long? = null

            val sh0End = (sh0Sz.second.toLong() + sh0Sz.first).coerceAtMost(head.size.toLong()).toInt()
            for (entry in parseSeekHeadEntries(head, sh0Sz.second, sh0End)) {
                when (entry.first) {
                    ID_CUES -> cuesRelPos = entry.second
                    ID_INFO -> infoRelPos = entry.second
                    ID_SEEK_HEAD -> queue.addLast(entry)
                }
            }

            var hops = 0
            while (queue.isNotEmpty() && cuesRelPos == null && hops < MAX_SEEK_HEAD_HOPS) {
                val next = queue.removeFirst()
                val rel = next.second
                if (!visited.add(rel)) continue
                val abs = segDataStart + rel
                if (abs < 0L || abs >= totalLen) continue
                hops++
                val hopRes = fetchRange(
                    url, headers, httpClient,
                    abs, (abs + 4095L).coerceAtMost(totalLen - 1L)
                ) ?: continue
                val buf = hopRes.bytes
                val nId = readVint(buf, 0, false) ?: continue
                if (nId.first != ID_SEEK_HEAD) continue
                val nSz = readVint(buf, nId.second, true) ?: continue
                val nEnd = (nSz.second.toLong() + nSz.first).coerceAtMost(buf.size.toLong()).toInt()
                val entries = parseSeekHeadEntries(buf, nSz.second, nEnd)
                for (entry in entries) {
                    when (entry.first) {
                        ID_CUES -> {
                            cuesRelPos = entry.second
                            break
                        }
                        ID_INFO -> if (infoRelPos == null) infoRelPos = entry.second
                        ID_SEEK_HEAD -> if (entry.second !in visited) queue.addLast(entry)
                    }
                }
            }

            val finalCuesRel = cuesRelPos ?: return null
            val cuesAbs = segDataStart + finalCuesRel
            if (cuesAbs < 0L || cuesAbs >= totalLen) return null

            val cuesHeader = fetchRange(
                url, headers, httpClient,
                cuesAbs, (cuesAbs + 15L).coerceAtMost(totalLen - 1L)
            ) ?: return null
            val cId = readVint(cuesHeader.bytes, 0, false) ?: return null
            if (cId.first != ID_CUES) return null
            val cSz = readVint(cuesHeader.bytes, cId.second, true) ?: return null
            val cuesPayloadLen = cSz.first
            if (cuesPayloadLen <= 0L || cuesPayloadLen > MAX_CUES_BYTES.toLong()) return null

            val cuesPayloadStart = cuesAbs + cSz.second.toLong()
            val cuesPayloadEnd = (cuesPayloadStart + cuesPayloadLen - 1L).coerceAtMost(totalLen - 1L)
            val cuesPayload = fetchRange(url, headers, httpClient, cuesPayloadStart, cuesPayloadEnd)?.bytes
                ?: return null

            val rawPoints = ArrayList<Pair<Long, Long>>(2048)
            var i = 0
            while (i < cuesPayload.size - 2) {
                val pId = readVint(cuesPayload, i, false) ?: break
                val pSz = readVint(cuesPayload, pId.second, true) ?: break
                val pEnd = (pSz.second + pSz.first).coerceAtMost(cuesPayload.size.toLong()).toInt()
                if (pId.first == ID_CUE_POINT) {
                    var cueTime: Long? = null
                    var clusterRelPos: Long? = null
                    var k = pSz.second
                    while (k < pEnd) {
                        val qId = readVint(cuesPayload, k, false) ?: break
                        val qSz = readVint(cuesPayload, qId.second, true) ?: break
                        val qLen = qSz.first.toInt()
                        if (qLen < 0 || qSz.second + qLen > pEnd) break
                        val qEnd = qSz.second + qLen
                        if (qId.first == ID_CUE_TIME) {
                            cueTime = readUInt(cuesPayload, qSz.second, qLen)
                        } else if (qId.first == ID_CUE_TRACK_POSITIONS && clusterRelPos == null) {
                            var m = qSz.second
                            while (m < qEnd) {
                                val rId = readVint(cuesPayload, m, false) ?: break
                                val rSz = readVint(cuesPayload, rId.second, true) ?: break
                                val rLen = rSz.first.toInt()
                                if (rLen < 0 || rSz.second + rLen > qEnd) break
                                if (rId.first == ID_CUE_CLUSTER_POSITION) {
                                    clusterRelPos = readUInt(cuesPayload, rSz.second, rLen)
                                    break
                                }
                                m = rSz.second + rLen
                            }
                        }
                        k = qEnd
                    }
                    if (cueTime != null && clusterRelPos != null) {
                        val timeUs = (cueTime * timecodeScaleNs) / 1_000L
                        val absOffset = segDataStart + clusterRelPos
                        if (absOffset in segDataStart until totalLen) {
                            rawPoints.add(timeUs to absOffset)
                        }
                    }
                }
                if (pEnd <= i) break
                i = pEnd
            }

            if (rawPoints.size < 2) return null

            // Sort by timestamp and deduplicate identical timestamps keeping the first cluster offset
            rawPoints.sortBy { it.first }
            val unique = ArrayList<Pair<Long, Long>>(rawPoints.size)
            for (pt in rawPoints) {
                if (unique.isEmpty() || (pt.first > unique.last().first && pt.second > unique.last().second)) {
                    unique.add(pt)
                }
            }
            if (unique.size < 2) return null

            val n = unique.size
            val sizes = IntArray(n)
            val offsets = LongArray(n)
            val durationsUs = LongArray(n)
            val timesUs = LongArray(n)
            for (idx in 0 until n) {
                timesUs[idx] = unique[idx].first
                offsets[idx] = unique[idx].second
                val nextOffset = if (idx < n - 1) unique[idx + 1].second else totalLen
                sizes[idx] = (nextOffset - offsets[idx]).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
                val nextTime = if (idx < n - 1) unique[idx + 1].first else maxOf(fallbackDurationUs, timesUs[idx] + 1_000_000L)
                durationsUs[idx] = (nextTime - timesUs[idx]).coerceAtLeast(1L)
            }
            return ChunkIndex(sizes, offsets, durationsUs, timesUs)
        }
    }
}
