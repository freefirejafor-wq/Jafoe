package com.example.ui.components

import android.content.Context
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.res.ResourcesCompat
import com.example.R

data class SubtitleColorOption(
    val key: String,
    val label: String,
    val argb: Int
)

/**
 * Shared subtitle appearance choices for both Media3 embedded captions and the Compose
 * external subtitle overlay, including bundled Bangla-capable fonts.
 */
object SubtitleStyleOptions {
    val colors: List<SubtitleColorOption> = listOf(
        SubtitleColorOption("WHITE", "White", 0xFFFFFFFF.toInt()),
        SubtitleColorOption("YELLOW", "Yellow", 0xFFFFD54F.toInt()),
        SubtitleColorOption("CYAN", "Cyan", 0xFF4DD0E1.toInt()),
        SubtitleColorOption("LIME", "Lime", 0xFFAEEA00.toInt()),
        SubtitleColorOption("ORANGE", "Orange", 0xFFFF9800.toInt()),
        SubtitleColorOption("PINK", "Pink", 0xFFFF80AB.toInt()),
        SubtitleColorOption("BLUE", "Blue", 0xFF64B5F6.toInt()),
        SubtitleColorOption("PURPLE", "Purple", 0xFFCE93D8.toInt()),
        SubtitleColorOption("RED", "Red", 0xFFFF5252.toInt())
    )

    val colorKeys: List<String> = colors.map { it.key }

    fun argbForKey(key: String): Int {
        val normalized = key.trim().uppercase()
        if (normalized == "GOLD") return 0xFFFFD54F.toInt()
        return colors.firstOrNull { it.key == normalized }?.argb ?: 0xFFFFFFFF.toInt()
    }

    fun composeColorForKey(key: String): Color = Color(argbForKey(key))

    enum class SubtitleFontOption(
        val key: String,
        val label: String,
        val regularRes: Int,
        val boldRes: Int
    ) {
        HIND_SILIGURI(
            key = "HIND_SILIGURI",
            label = "Hind Siliguri",
            regularRes = R.font.hind_siliguri_regular,
            boldRes = R.font.hind_siliguri_bold
        ),
        NOTO_SANS_BENGALI(
            key = "NOTO_SANS_BENGALI",
            label = "Noto Bengali",
            regularRes = R.font.noto_sans_bengali_regular,
            boldRes = R.font.noto_sans_bengali_bold
        ),
        ATMA(
            key = "ATMA",
            label = "Atma",
            regularRes = R.font.atma_regular,
            boldRes = R.font.atma_bold
        ),
        SYSTEM(
            key = "SYSTEM",
            label = "Default",
            regularRes = 0,
            boldRes = 0
        )
    }

    val fonts: List<SubtitleFontOption> = SubtitleFontOption.entries
    val defaultFontKey: String = SubtitleFontOption.HIND_SILIGURI.key

    fun fontForKey(key: String): SubtitleFontOption =
        fonts.firstOrNull { it.key.equals(key.trim(), ignoreCase = true) }
            ?: SubtitleFontOption.HIND_SILIGURI

    fun composeFontFamily(key: String): FontFamily? {
        val option = fontForKey(key)
        if (option.regularRes == 0 || option.boldRes == 0) return null
        return FontFamily(
            Font(option.regularRes, FontWeight.Normal),
            Font(option.boldRes, FontWeight.Bold)
        )
    }

    fun typefaceForKey(context: Context, key: String): Typeface {
        val option = fontForKey(key)
        if (option.boldRes == 0) return Typeface.DEFAULT_BOLD
        return runCatching { ResourcesCompat.getFont(context, option.boldRes) }
            .getOrNull() ?: Typeface.DEFAULT_BOLD
    }
}
