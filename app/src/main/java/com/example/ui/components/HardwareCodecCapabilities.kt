package com.example.ui.components

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Log
import com.example.data.model.StreamOption
import com.example.data.remote.ServerHealthScorer

/**
 * Inspects device hardware decoders via MediaCodecList once at startup to determine:
 * - Maximum smooth hardware-decoded video resolution (2160p / 1440p / 1080p / 720p)
 * - Hardware support for HEVC (H.265), VP9, AV1, and Dolby/DTS audio formats
 * Used by both Media3 DefaultTrackSelector and smart quality selection so playback
 * picks the sharpest quality the device can decode smoothly without dropped frames.
 */
object HardwareCodecCapabilities {
    private const val TAG = "HardwareCodecs"

    data class DeviceProfile(
        val maxHardwareHeight: Int,
        val maxHardwareWidth: Int,
        val supportsHevcHardware: Boolean,
        val supportsHevcMain10Hardware: Boolean,
        val supportsVp9Hardware: Boolean,
        val supportsAv1Hardware: Boolean,
        val supportsAc3Hardware: Boolean,
        val supportsEac3Hardware: Boolean,
        val supportsDtsHardware: Boolean
    )

    val profile: DeviceProfile by lazy { inspectDeviceCodecs() }

    private fun inspectDeviceCodecs(): DeviceProfile {
        var maxH = 720
        var maxW = 1280
        var hevcHw = false
        var hevcMain10Hw = false
        var vp9Hw = false
        var av1Hw = false
        var ac3Hw = false
        var eac3Hw = false
        var dtsHw = false

        runCatching {
            val codecInfos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            for (info in codecInfos) {
                if (info.isEncoder) continue
                val isHw = isHardwareDecoder(info)
                for (rawType in info.supportedTypes) {
                    val mime = rawType.lowercase()
                    when (mime) {
                        "video/avc", "video/hevc", "video/x-vnd.on2.vp9", "video/av01" -> {
                            if (isHw) {
                                if (mime == "video/hevc") {
                                    hevcHw = true
                                    val profileLevels = runCatching { info.getCapabilitiesForType(rawType)?.profileLevels }.getOrNull()
                                    if (profileLevels != null) {
                                        for (pl in profileLevels) {
                                            val p = pl.profile
                                            if (p == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                                                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                                                    p == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10) ||
                                                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                                                    p == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
                                            ) {
                                                hevcMain10Hw = true
                                                break
                                            }
                                        }
                                    }
                                }
                                if (mime == "video/x-vnd.on2.vp9") vp9Hw = true
                                if (mime == "video/av01") av1Hw = true
                                val caps = runCatching { info.getCapabilitiesForType(rawType)?.videoCapabilities }.getOrNull()
                                if (caps != null) {
                                    when {
                                        caps.isSizeSupported(3840, 2160) -> {
                                            if (maxH < 2160) {
                                                maxH = 2160
                                                maxW = 3840
                                            }
                                        }
                                        caps.isSizeSupported(2560, 1440) -> {
                                            if (maxH < 1440) {
                                                maxH = 1440
                                                maxW = 2560
                                            }
                                        }
                                        caps.isSizeSupported(1920, 1080) -> {
                                            if (maxH < 1080) {
                                                maxH = 1080
                                                maxW = 1920
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "audio/ac3" -> if (isHw) ac3Hw = true
                        "audio/eac3", "audio/eac3-joc" -> if (isHw) eac3Hw = true
                        "audio/vnd.dts", "audio/vnd.dts.hd" -> if (isHw) dtsHw = true
                    }
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "MediaCodecList inspection fallback: ${err.message}")
            maxH = 1080
            maxW = 1920
        }

        val result = DeviceProfile(
            maxHardwareHeight = maxH,
            maxHardwareWidth = maxW,
            supportsHevcHardware = hevcHw,
            supportsHevcMain10Hardware = hevcMain10Hw,
            supportsVp9Hardware = vp9Hw,
            supportsAv1Hardware = av1Hw,
            supportsAc3Hardware = ac3Hw,
            supportsEac3Hardware = eac3Hw,
            supportsDtsHardware = dtsHw
        )
        Log.d(
            TAG,
            "Hardware profile: max=${result.maxHardwareWidth}x${result.maxHardwareHeight}, HEVC=$hevcHw, HEVC10=$hevcMain10Hw, VP9=$vp9Hw, AV1=$av1Hw, AC3=$ac3Hw, EAC3=$eac3Hw, DTS=$dtsHw"
        )
        return result
    }

    fun isHardwareDecoder(info: MediaCodecInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return info.isHardwareAccelerated && !info.isSoftwareOnly
        }
        val name = info.name.lowercase()
        val isSoftware = name.startsWith("omx.google.") ||
            name.startsWith("c2.android.") ||
            name.contains(".sw.") ||
            name.contains("ffmpeg") ||
            name.contains("libav")
        return !isSoftware
    }

    private val HEIGHT_2160_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:2160p?|4k|uhd|ultra\s*hd)(?:[^a-z0-9]|$)""")
    private val HEIGHT_1440_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:1440p?|2k)(?:[^a-z0-9]|$)""")
    private val HEIGHT_1080_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:1080p?|fhd|full\s*hd)(?:[^a-z0-9]|$)""")
    private val HEIGHT_720_REGEX = Regex("""(?i)(?:^|[^a-z0-9])720p?(?:[^a-z0-9]|$)""")
    private val HEIGHT_540_REGEX = Regex("""(?i)(?:^|[^a-z0-9])540p?(?:[^a-z0-9]|$)""")
    private val HEIGHT_480_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:480p?|sd)(?:[^a-z0-9]|$)""")
    private val HEIGHT_360_REGEX = Regex("""(?i)(?:^|[^a-z0-9])360p?(?:[^a-z0-9]|$)""")
    private val HDR_10BIT_REGEX = Regex("""(?i)(?:^|[^a-z0-9])(?:10-?bit|hdr10|hdr|dovi|dolby\s*vision|ds4k|main10|dv)(?:[^a-z0-9]|$)""")

    /** Extracts vertical resolution height (e.g. 2160, 1080, 720, 480) from a stream's metadata. */
    fun extractStreamHeight(opt: StreamOption): Int {
        // Match metadata fields first to avoid false positives on CDN domains/hashes (e.g., hdhub4u, random URL tokens)
        val metaText = "${opt.quality} ${opt.label}"
        val urlPath = opt.url.substringBefore('?').substringAfter("://").substringAfter('/', "")
        val text = "$metaText $urlPath"
        return when {
            HEIGHT_2160_REGEX.containsMatchIn(text) -> 2160
            HEIGHT_1440_REGEX.containsMatchIn(text) -> 1440
            HEIGHT_1080_REGEX.containsMatchIn(text) -> 1080
            HEIGHT_720_REGEX.containsMatchIn(text) -> 720
            HEIGHT_540_REGEX.containsMatchIn(text) -> 540
            HEIGHT_480_REGEX.containsMatchIn(metaText) -> 480
            HEIGHT_360_REGEX.containsMatchIn(text) -> 360
            metaText.contains("hd", ignoreCase = true) -> 720
            else -> 720
        }
    }

    /** True if the stream metadata indicates 10-bit HEVC, HDR10, Dolby Vision, or DS4K encoding. */
    fun is10BitOrHdrStream(opt: StreamOption): Boolean {
        val urlPath = opt.url.substringBefore('?').substringAfter("://").substringAfter('/', "")
        val combined = "${opt.label} ${opt.quality} ${opt.format} $urlPath"
        return HDR_10BIT_REGEX.containsMatchIn(combined)
    }

    /** Checks if stream codec/resolution is smoothly supported by the device's hardware decoders. */
    fun isHardwareSmooth(opt: StreamOption, isTvDevice: Boolean = false): Boolean {
        val p = profile
        val h = extractStreamHeight(opt)
        // Budget Android TV boxes often report conservative maxHardwareHeight even when 1080p H.264/HEVC plays smoothly;
        // never demote 1080p/720p below blurry 360p/480p on Android TV.
        val effectiveMaxH = if (isTvDevice) maxOf(p.maxHardwareHeight, 1080) else p.maxHardwareHeight
        if (h > effectiveMaxH) return false
        val combined = "${opt.label} ${opt.format} ${opt.url}".lowercase()
        if ((combined.contains("av1") || combined.contains("av01")) && !p.supportsAv1Hardware) return false
        if ((combined.contains("hevc") || combined.contains("h265") || combined.contains("x265")) && !p.supportsHevcHardware && h >= 1080) {
            return false
        }
        // Many phones report 4K 8-bit HEVC support but silently render a BLACK screen with audio on 10-bit/HDR/DV!
        if (is10BitOrHdrStream(opt) && !p.supportsHevcMain10Hardware) {
            return false
        }
        return true
    }

    /**
     * Ranks candidate streams by hardware compatibility, sharpest resolution (unlocks true 4K 2160p
     * on 4K-capable phones & TVs in Auto/4K mode, falls back cleanly to 1080p -> 720p),
     * adaptive efficiency, and persistent ServerHealthScorer score.
     */
    fun rankStreamsForDevice(
        streams: List<StreamOption>,
        preferredQuality: String,
        isTvDevice: Boolean
    ): List<StreamOption> {
        if (streams.size <= 1) return streams
        val p = profile
        val pref = preferredQuality.trim().lowercase()
        val isAuto = pref.isBlank() || pref == "auto"
        val targetHeight = when {
            pref == "4k" || pref.contains("2160") -> 2160
            pref.contains("1080") -> minOf(1080, p.maxHardwareHeight.coerceAtLeast(720))
            pref.contains("720") -> 720
            pref.contains("480") -> 480
            pref.contains("360") -> 360
            isAuto -> when {
                p.maxHardwareHeight >= 2160 -> 2160
                p.maxHardwareHeight >= 1440 -> 1440
                p.maxHardwareHeight >= 1080 -> 1080
                else -> 720
            }
            else -> minOf(2160, p.maxHardwareHeight)
        }

        return streams.sortedByDescending { opt ->
            val h = extractStreamHeight(opt)
            val is10BitHdr = is10BitOrHdrStream(opt)
            val smooth = isHardwareSmooth(opt, isTvDevice) || (pref == "4k" && h == 2160 && p.supportsHevcHardware && (!is10BitHdr || p.supportsHevcMain10Hardware))
            val health = ServerHealthScorer.getScore(opt.url)
            val isHlsOrDash = opt.format.equals("HLS", ignoreCase = true) ||
                opt.format.equals("DASH", ignoreCase = true) ||
                opt.url.contains(".m3u8", ignoreCase = true) ||
                opt.url.contains(".mpd", ignoreCase = true)

            var score = health.toDouble()
            if (smooth) score += 85.0 else score -= 90.0
            if (isAuto && is10BitHdr && !p.supportsHevcMain10Hardware) score -= 75.0

            // Strictly tiered resolution scoring up to targetHeight so 4K 2160p > 1440p > 1080p > 720p > 480p
            score += when {
                h == targetHeight && h >= 2160 -> 115.0
                h == targetHeight -> 95.0
                h < targetHeight -> when {
                    h >= 1440 -> 80.0
                    h >= 1080 -> 70.0
                    h >= 720 -> 44.0
                    h >= 480 -> 24.0
                    else -> 8.0
                }
                // Stream exceeds user's explicit cap (e.g., 2160p when user chose 1080p)
                smooth -> 52.0
                else -> 0.0
            }
            // Adaptive HLS/DASH gets a light tie-breaker bonus at equal resolution (never overrides 4K over 1080p)
            if (isHlsOrDash) score += 6.0

            // Smart fast-loading Auto mode: prefer light/fast 4K HEVC (<= 12 GB) over giant 20+ GB raw MKV remuxes
            // that buffer on regular Wi-Fi/4G, while still allowing explicit manual 4K selection!
            val sizeText = opt.sizeText.ifBlank {
                Regex("""(\d+(?:\.\d+)?\s*(?:GB|MB))""", RegexOption.IGNORE_CASE).find(opt.label)?.groupValues?.getOrNull(1).orEmpty()
            }
            val sizeGb = Regex("""(\d+(?:\.\d+)?)\s*GB""", RegexOption.IGNORE_CASE)
                .find(sizeText)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
            if (isAuto && !isTvDevice && sizeGb >= 18.0) {
                score -= 18.0
            } else if (isAuto && !isTvDevice && sizeGb in 12.0..17.99) {
                score -= 8.0
            }
            val combinedUrl = opt.url.lowercase()
            if (combinedUrl.contains("fsl") || combinedUrl.contains("workers.dev") || combinedUrl.contains("pixeldrain")) {
                score += 12.0
            }
            score
        }
    }
}
