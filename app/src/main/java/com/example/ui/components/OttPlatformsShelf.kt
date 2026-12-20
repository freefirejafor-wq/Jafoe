package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextSecondary

data class OttProviderSpec(
    val key: String,
    val label: String,
    val mark: String,
    val subMark: String = "",
    val gradientStart: Color,
    val gradientEnd: Color,
    val textColor: Color = Color.White,
    val markFontSize: Int = 18,
    val isItalic: Boolean = false
)

/**
 * Complete directory of ALL live OTT Platforms backed by MovieBox + MovieLinkBD.
 * Ordered with the most popular regional (Bangladesh & India) and global OTTs first.
 */
val CineNovaOttProviders: List<OttProviderSpec> = listOf(
    OttProviderSpec(
        key = "netflix",
        label = "Netflix",
        mark = "N",
        gradientStart = Color(0xFF1A0507),
        gradientEnd = Color(0xFF0A0A0A),
        textColor = Color(0xFFE50914),
        markFontSize = 34
    ),
    OttProviderSpec(
        key = "hoichoi",
        label = "Hoichoi",
        mark = "hoichoi",
        gradientStart = Color(0xFFE5192E),
        gradientEnd = Color(0xFFB30D1E),
        textColor = Color.White,
        markFontSize = 15
    ),
    OttProviderSpec(
        key = "chorki",
        label = "Chorki",
        mark = "Chorki",
        gradientStart = Color(0xFF1A0F1F),
        gradientEnd = Color(0xFF0D0812),
        textColor = Color(0xFFFF2B5E),
        markFontSize = 16
    ),
    OttProviderSpec(
        key = "prime",
        label = "Prime Video",
        mark = "prime",
        subMark = "video",
        gradientStart = Color(0xFF00A8E1),
        gradientEnd = Color(0xFF005B9F),
        textColor = Color.White,
        markFontSize = 16
    ),
    OttProviderSpec(
        key = "bongo",
        label = "Bongo",
        mark = "BONGO",
        gradientStart = Color(0xFFE62429),
        gradientEnd = Color(0xFFA61217),
        textColor = Color.White,
        markFontSize = 15
    ),
    OttProviderSpec(
        key = "jiohotstar",
        label = "JioHotstar",
        mark = "Jio",
        subMark = "Hotstar",
        gradientStart = Color(0xFF1E3A8A),
        gradientEnd = Color(0xFF7E22CE),
        textColor = Color.White,
        markFontSize = 19
    ),
    OttProviderSpec(
        key = "zee5",
        label = "ZEE5",
        mark = "ZEE5",
        gradientStart = Color(0xFF1E102E),
        gradientEnd = Color(0xFF0B0712),
        textColor = Color(0xFFF5D0FE),
        markFontSize = 18
    ),
    OttProviderSpec(
        key = "sonyliv",
        label = "SonyLIV",
        mark = "SONY",
        subMark = "LIV",
        gradientStart = Color(0xFF1C2342),
        gradientEnd = Color(0xFF0C1021),
        textColor = Color(0xFF60A5FA),
        markFontSize = 14
    ),
    OttProviderSpec(
        key = "iscreen",
        label = "iScreen",
        mark = "i",
        subMark = "Screen",
        gradientStart = Color(0xFFDC2626),
        gradientEnd = Color(0xFF7F1D1D),
        textColor = Color.White,
        markFontSize = 24
    ),
    OttProviderSpec(
        key = "deepto",
        label = "DeeptoPlay",
        mark = "Deepto",
        subMark = "PLAY",
        gradientStart = Color(0xFFEA580C),
        gradientEnd = Color(0xFF9A3412),
        textColor = Color.White,
        markFontSize = 14
    ),
    OttProviderSpec(
        key = "disney",
        label = "Disney+",
        mark = "Disney+",
        gradientStart = Color(0xFF0E4494),
        gradientEnd = Color(0xFF071E47),
        textColor = Color.White,
        markFontSize = 15,
        isItalic = true
    ),
    OttProviderSpec(
        key = "hbomax",
        label = "HBO Max",
        mark = "max",
        gradientStart = Color(0xFF1E1B4B),
        gradientEnd = Color(0xFF3B0764),
        textColor = Color.White,
        markFontSize = 22
    ),
    OttProviderSpec(
        key = "crunchyroll",
        label = "Crunchyroll",
        mark = "CR",
        subMark = "ANIME",
        gradientStart = Color(0xFFF97316),
        gradientEnd = Color(0xFFEA580C),
        textColor = Color.White,
        markFontSize = 22
    ),
    OttProviderSpec(
        key = "appletv",
        label = "Apple TV+",
        mark = "tv+",
        gradientStart = Color(0xFF1F2430),
        gradientEnd = Color(0xFF0B0E14),
        textColor = Color.White,
        markFontSize = 23
    ),
    OttProviderSpec(
        key = "mxplayer",
        label = "MX Player",
        mark = "MX",
        subMark = "PLAYER",
        gradientStart = Color(0xFF0284C7),
        gradientEnd = Color(0xFF0369A1),
        textColor = Color.White,
        markFontSize = 22
    ),
    OttProviderSpec(
        key = "hulu",
        label = "Hulu",
        mark = "hulu",
        gradientStart = Color(0xFF16A34A),
        gradientEnd = Color(0xFF0F5132),
        textColor = Color(0xFFBBF7D0),
        markFontSize = 21
    ),
    OttProviderSpec(
        key = "paramount",
        label = "Paramount+",
        mark = "P+",
        subMark = "Mount",
        gradientStart = Color(0xFF1D4ED8),
        gradientEnd = Color(0xFF0F256E),
        textColor = Color.White,
        markFontSize = 22
    ),
    OttProviderSpec(
        key = "viki",
        label = "Viki",
        mark = "Viki",
        subMark = "K-Drama",
        gradientStart = Color(0xFF0EA5E9),
        gradientEnd = Color(0xFF0369A1),
        textColor = Color.White,
        markFontSize = 20
    ),
    OttProviderSpec(
        key = "viu",
        label = "Viu",
        mark = "viu",
        gradientStart = Color(0xFFF59E0B),
        gradientEnd = Color(0xFFB45309),
        textColor = Color(0xFF111827),
        markFontSize = 24
    ),
    OttProviderSpec(
        key = "showmax",
        label = "Showmax",
        mark = "S",
        subMark = "Showmax",
        gradientStart = Color(0xFFBE185D),
        gradientEnd = Color(0xFF4C0519),
        textColor = Color.White,
        markFontSize = 22
    )
)

private val OttFocusCyan = Color(0xFF00E5FF)

@Composable
fun OttPlatformsShelf(
    isTvDevice: Boolean,
    onSelectPlatform: (key: String, label: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val horizontalPad = if (isTvDevice) 24.dp else 16.dp
    val tileSize = if (isTvDevice) 76.dp else 66.dp
    val tileSpacing = if (isTvDevice) 14.dp else 12.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = if (isTvDevice) 18.dp else 20.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(18.dp)
                    .clip(CircleShape)
                    .background(CinemaRed)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Browse by OTT",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (isTvDevice) 18.sp else 19.sp,
                        lineHeight = 22.sp,
                        letterSpacing = (-0.25).sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Netflix, Hoichoi, Chorki, Prime, JioHotstar & more",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = TextSecondary.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(tileSpacing)
        ) {
            items(
                items = CineNovaOttProviders,
                key = { "ott_provider_${it.key}" },
                contentType = { "ott_provider_tile" }
            ) { provider ->
                OttProviderTile(
                    provider = provider,
                    tileSize = tileSize,
                    isTvDevice = isTvDevice,
                    onClick = { onSelectPlatform(provider.key, provider.label) }
                )
            }
        }
    }
}

@Composable
private fun OttProviderTile(
    provider: OttProviderSpec,
    tileSize: androidx.compose.ui.unit.Dp,
    isTvDevice: Boolean,
    onClick: () -> Unit
) {
    val tileShape = RoundedCornerShape(16.dp)
    var isFocused by remember { mutableStateOf(false) }
    val bgBrush = remember(provider.key) {
        Brush.linearGradient(
            colors = listOf(provider.gradientStart, provider.gradientEnd)
        )
    }

    Column(
        modifier = Modifier
            .width(tileSize + 6.dp)
            .testTag("home_ott_${provider.key}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(tileSize)
                .then(
                    if (isTvDevice) {
                        Modifier
                            .onFocusChanged { isFocused = it.isFocused }
                            .clip(tileShape)
                            .background(bgBrush, tileShape)
                            .border(
                                width = if (isFocused) 2.6.dp else 0.9.dp,
                                color = if (isFocused) OttFocusCyan else Color.White.copy(alpha = 0.18f),
                                shape = tileShape
                            )
                            .clickable(onClick = onClick)
                    } else {
                        Modifier
                            .clip(tileShape)
                            .background(bgBrush, tileShape)
                            .border(0.9.dp, Color.White.copy(alpha = 0.20f), tileShape)
                            .cinemaClickable(shape = tileShape, pressedScale = 0.94f, onClick = onClick)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            // Subtle top glass highlight for 3D app-icon sheen
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = 0.18f),
                                0.42f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.22f)
                            )
                        )
                    )
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 4.dp)
            ) {
                Text(
                    text = provider.mark,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = provider.markFontSize.sp,
                        fontStyle = if (provider.isItalic) FontStyle.Italic else FontStyle.Normal,
                        letterSpacing = (-0.5).sp
                    ),
                    color = provider.textColor,
                    maxLines = 1,
                    softWrap = false
                )
                if (provider.subMark.isNotBlank()) {
                    Text(
                        text = provider.subMark,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.5.sp,
                            letterSpacing = 0.4.sp
                        ),
                        color = provider.textColor.copy(alpha = 0.90f),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = provider.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                fontSize = 11.sp
            ),
            color = if (isFocused) OttFocusCyan else PureWhite.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
