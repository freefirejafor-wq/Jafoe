package com.example.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class OttProviderSpec(
    val key: String,
    val label: String,
    val mark: String,
    val subMark: String = "",
    val gradientStart: Color,
    val gradientMid: Color,
    val gradientEnd: Color,
    val textColor: Color = Color.White,
    val accentColor: Color = Color.White,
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
        gradientStart = Color(0xFF1F0608),
        gradientMid = Color(0xFF110405),
        gradientEnd = Color(0xFF050505),
        textColor = Color(0xFFE50914),
        accentColor = Color(0xFFFF1F2B)
    ),
    OttProviderSpec(
        key = "hoichoi",
        label = "Hoichoi",
        mark = "hoichoi",
        gradientStart = Color(0xFFFF243B),
        gradientMid = Color(0xFFE01126),
        gradientEnd = Color(0xFF990918),
        textColor = Color.White,
        accentColor = Color(0xFFFFD1D6)
    ),
    OttProviderSpec(
        key = "chorki",
        label = "Chorki",
        mark = "Chorki",
        gradientStart = Color(0xFF230E29),
        gradientMid = Color(0xFF14091A),
        gradientEnd = Color(0xFF09050D),
        textColor = Color.White,
        accentColor = Color(0xFFFF2B5E)
    ),
    OttProviderSpec(
        key = "prime",
        label = "Prime Video",
        mark = "prime",
        gradientStart = Color(0xFF00B4EE),
        gradientMid = Color(0xFF0078C8),
        gradientEnd = Color(0xFF003F7D),
        textColor = Color.White,
        accentColor = Color(0xFF67E8F9)
    ),
    OttProviderSpec(
        key = "bongo",
        label = "Bongo",
        mark = "BONGO",
        gradientStart = Color(0xFFF42C32),
        gradientMid = Color(0xFFD6191F),
        gradientEnd = Color(0xFF8C0D12),
        textColor = Color.White,
        accentColor = Color.White
    ),
    OttProviderSpec(
        key = "jiohotstar",
        label = "JioHotstar",
        mark = "JioHotstar",
        gradientStart = Color(0xFF1A3C9E),
        gradientMid = Color(0xFF5B21B6),
        gradientEnd = Color(0xFFC026D3),
        textColor = Color.White,
        accentColor = Color(0xFF38BDF8)
    ),
    OttProviderSpec(
        key = "zee5",
        label = "ZEE5",
        mark = "ZEE5",
        gradientStart = Color(0xFF23113A),
        gradientMid = Color(0xFF130B24),
        gradientEnd = Color(0xFF080510),
        textColor = Color.White,
        accentColor = Color(0xFFD946EF)
    ),
    OttProviderSpec(
        key = "sonyliv",
        label = "SonyLIV",
        mark = "SONY",
        subMark = "LIV",
        gradientStart = Color(0xFF1A2240),
        gradientMid = Color(0xFF10162B),
        gradientEnd = Color(0xFF080C18),
        textColor = Color.White,
        accentColor = Color(0xFF38BDF8)
    ),
    OttProviderSpec(
        key = "iscreen",
        label = "iScreen",
        mark = "i",
        subMark = "Screen",
        gradientStart = Color(0xFFEF233C),
        gradientMid = Color(0xFFC81326),
        gradientEnd = Color(0xFF7B0C17),
        textColor = Color.White,
        accentColor = Color.White
    ),
    OttProviderSpec(
        key = "deepto",
        label = "DeeptoPlay",
        mark = "Deepto",
        subMark = "PLAY",
        gradientStart = Color(0xFFFF7A18),
        gradientMid = Color(0xFFEA580C),
        gradientEnd = Color(0xFF9A3412),
        textColor = Color.White,
        accentColor = Color(0xFFFEF08A)
    ),
    OttProviderSpec(
        key = "disney",
        label = "Disney+",
        mark = "Disney+",
        gradientStart = Color(0xFF0B3B8C),
        gradientMid = Color(0xFF082560),
        gradientEnd = Color(0xFF041234),
        textColor = Color.White,
        accentColor = Color(0xFF67E8F9),
        isItalic = true
    ),
    OttProviderSpec(
        key = "hbomax",
        label = "HBO Max",
        mark = "max",
        gradientStart = Color(0xFF1D4ED8),
        gradientMid = Color(0xFF1E1B4B),
        gradientEnd = Color(0xFF2E1065),
        textColor = Color.White,
        accentColor = Color(0xFF93C5FD)
    ),
    OttProviderSpec(
        key = "crunchyroll",
        label = "Crunchyroll",
        mark = "CR",
        gradientStart = Color(0xFFFF7B1C),
        gradientMid = Color(0xFFF47521),
        gradientEnd = Color(0xFFC84B08),
        textColor = Color.White,
        accentColor = Color.White
    ),
    OttProviderSpec(
        key = "appletv",
        label = "Apple TV+",
        mark = "tv+",
        gradientStart = Color(0xFF2C3240),
        gradientMid = Color(0xFF171B24),
        gradientEnd = Color(0xFF090B10),
        textColor = Color.White,
        accentColor = Color(0xFFE2E8F0)
    ),
    OttProviderSpec(
        key = "mxplayer",
        label = "MX Player",
        mark = "MX",
        gradientStart = Color(0xFF0EA5E9),
        gradientMid = Color(0xFF0284C7),
        gradientEnd = Color(0xFF075985),
        textColor = Color.White,
        accentColor = Color.White
    ),
    OttProviderSpec(
        key = "hulu",
        label = "Hulu",
        mark = "hulu",
        gradientStart = Color(0xFF0D2818),
        gradientMid = Color(0xFF081C11),
        gradientEnd = Color(0xFF040F09),
        textColor = Color(0xFF1CE783),
        accentColor = Color(0xFF1CE783)
    ),
    OttProviderSpec(
        key = "paramount",
        label = "Paramount+",
        mark = "P+",
        gradientStart = Color(0xFF1D6CE0),
        gradientMid = Color(0xFF1442A6),
        gradientEnd = Color(0xFF0A205C),
        textColor = Color.White,
        accentColor = Color(0xFFBAE6FD)
    ),
    OttProviderSpec(
        key = "viki",
        label = "Viki",
        mark = "Viki",
        gradientStart = Color(0xFF22B8F0),
        gradientMid = Color(0xFF0284C7),
        gradientEnd = Color(0xFF075985),
        textColor = Color.White,
        accentColor = Color(0xFFBAE6FD)
    ),
    OttProviderSpec(
        key = "viu",
        label = "Viu",
        mark = "viu",
        gradientStart = Color(0xFFFACC15),
        gradientMid = Color(0xFFF59E0B),
        gradientEnd = Color(0xFFD97706),
        textColor = Color(0xFF111827),
        accentColor = Color(0xFF111827)
    ),
    OttProviderSpec(
        key = "showmax",
        label = "Showmax",
        mark = "S",
        subMark = "max",
        gradientStart = Color(0xFFDB2777),
        gradientMid = Color(0xFF9D174D),
        gradientEnd = Color(0xFF4C0519),
        textColor = Color.White,
        accentColor = Color(0xFFFBCFE8)
    )
)

private val OttFocusCyan = Color(0xFF00E5FF)

@Composable
fun OttPlatformsShelf(
    isTvDevice: Boolean,
    onSelectPlatform: (key: String, label: String) -> Unit,
    modifier: Modifier = Modifier,
    firstTileFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    upFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    downFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    leftFocusRequester: androidx.compose.ui.focus.FocusRequester? = null
) {
    val horizontalPad = if (isTvDevice) 24.dp else 16.dp
    // Sleek compact app-icon scale on Mobile (54dp) and crisp 68dp on Android TV
    val tileSize = if (isTvDevice) 68.dp else 54.dp
    val tileSpacing = if (isTvDevice) 12.dp else 10.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = if (isTvDevice) 18.dp else 18.dp)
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
                    .height(17.dp)
                    .clip(CircleShape)
                    .background(CinemaRed)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Browse by OTT",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = if (isTvDevice) 18.sp else 18.sp,
                        lineHeight = 21.sp,
                        letterSpacing = (-0.25).sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Netflix, Hoichoi, Chorki, Prime, JioHotstar & more",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = TextSecondary.copy(alpha = 0.74f),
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
            itemsIndexed(
                items = CineNovaOttProviders,
                key = { _, it -> "ott_provider_${it.key}" },
                contentType = { _, _ -> "ott_provider_tile" }
            ) { idx, provider ->
                OttProviderTile(
                    provider = provider,
                    tileSize = tileSize,
                    isTvDevice = isTvDevice,
                    onClick = { onSelectPlatform(provider.key, provider.label) },
                    modifier = if (isTvDevice) {
                        Modifier
                            .then(
                                if (idx == 0 && firstTileFocusRequester != null) {
                                    Modifier.focusRequester(firstTileFocusRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .focusProperties {
                                if (upFocusRequester != null) up = upFocusRequester
                                if (downFocusRequester != null) down = downFocusRequester
                                if (idx == 0 && leftFocusRequester != null) left = leftFocusRequester
                            }
                    } else {
                        Modifier
                    }
                )
            }
        }
    }
}

@Composable
private fun OttProviderTile(
    provider: OttProviderSpec,
    tileSize: Dp,
    isTvDevice: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tileShape = RoundedCornerShape(if (isTvDevice) 15.dp else 13.dp)
    var isFocused by remember { mutableStateOf(false) }

    val bgBrush = remember(provider.key) {
        Brush.linearGradient(
            colors = listOf(provider.gradientStart, provider.gradientMid, provider.gradientEnd)
        )
    }
    val glossBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.24f),
                0.34f to Color.White.copy(alpha = 0.05f),
                0.56f to Color.Transparent,
                1.0f to Color.Black.copy(alpha = 0.28f)
            )
        )
    }

    Column(
        modifier = Modifier
            .width(tileSize + if (isTvDevice) 8.dp else 4.dp)
            .testTag("home_ott_${provider.key}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = modifier
                .size(tileSize)
                .then(
                    if (isTvDevice) {
                        Modifier
                            .then(
                                if (isFocused) {
                                    Modifier.graphicsLayer {
                                        scaleX = 1.07f
                                        scaleY = 1.07f
                                    }
                                } else {
                                    Modifier
                                }
                            )
                            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
                            .clip(tileShape)
                            .background(bgBrush, tileShape)
                            .border(
                                width = if (isFocused) 2.5.dp else 0.85.dp,
                                color = if (isFocused) OttFocusCyan else Color.White.copy(alpha = 0.22f),
                                shape = tileShape
                            )
                            .clickable(
                                role = androidx.compose.ui.semantics.Role.Button,
                                onClick = onClick
                            )
                    } else {
                        Modifier
                            .clip(tileShape)
                            .background(bgBrush, tileShape)
                            .border(0.85.dp, Color.White.copy(alpha = 0.22f), tileShape)
                            .cinemaClickable(shape = tileShape, pressedScale = 0.94f, onClick = onClick)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            // Realistic glossy iOS/Android app-icon top sheen & depth bevel
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(glossBrush)
            )

            // Authentic vector brand emblem layer
            OttBrandArtwork(
                provider = provider,
                isTvDevice = isTvDevice
            )
        }

        Spacer(modifier = Modifier.height(5.dp))

        Text(
            text = provider.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                fontSize = if (isTvDevice) 11.sp else 10.sp
            ),
            color = if (isFocused) OttFocusCyan else PureWhite.copy(alpha = 0.86f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OttBrandArtwork(
    provider: OttProviderSpec,
    isTvDevice: Boolean
) {
    val scale = if (isTvDevice) 1.18f else 1.0f
    when (provider.key) {
        "netflix" -> {
            // Iconic 3D folded Netflix crimson ribbon "N"
            Canvas(modifier = Modifier.fillMaxSize().padding(if (isTvDevice) 14.dp else 11.dp)) {
                val w = size.width
                val h = size.height
                val barW = w * 0.26f
                // Left pillar
                drawRect(
                    color = Color(0xFFB20710),
                    topLeft = Offset(w * 0.14f, 0f),
                    size = Size(barW, h)
                )
                // Right pillar
                drawRect(
                    color = Color(0xFFB20710),
                    topLeft = Offset(w - w * 0.14f - barW, 0f),
                    size = Size(barW, h)
                )
                // Diagonal bright ribbon fold
                val ribbon = Path().apply {
                    moveTo(w * 0.14f, 0f)
                    lineTo(w * 0.14f + barW, 0f)
                    lineTo(w - w * 0.14f, h)
                    lineTo(w - w * 0.14f - barW, h)
                    close()
                }
                drawPath(path = ribbon, color = Color(0xFFE50914))
            }
        }

        "prime" -> {
            // Prime Video wordmark + signature curved smile arrow
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "prime",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (13.5f * scale).sp,
                        letterSpacing = (-0.5).sp
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(bottom = (9 * scale).dp),
                    maxLines = 1,
                    softWrap = false
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val yBase = size.height * 0.65f
                    val arcPath = Path().apply {
                        moveTo(size.width * 0.22f, yBase)
                        quadraticBezierTo(size.width * 0.52f, size.height * 0.86f, size.width * 0.78f, yBase - size.height * 0.03f)
                    }
                    drawPath(
                        path = arcPath,
                        color = Color(0xFF7DD3FC),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    // Arrow tip
                    val tip = Path().apply {
                        moveTo(size.width * 0.71f, yBase - size.height * 0.08f)
                        lineTo(size.width * 0.80f, yBase - size.height * 0.03f)
                        lineTo(size.width * 0.74f, yBase + size.height * 0.07f)
                    }
                    drawPath(
                        path = tip,
                        color = Color(0xFF7DD3FC),
                        style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }
            }
        }

        "disney" -> {
            // Disney+ wishing-star arc above italic wordmark
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val arc = Path().apply {
                        moveTo(size.width * 0.16f, size.height * 0.44f)
                        quadraticBezierTo(size.width * 0.50f, size.height * 0.14f, size.width * 0.82f, size.height * 0.40f)
                    }
                    drawPath(
                        path = arc,
                        color = Color(0xFF67E8F9),
                        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.0.dp.toPx(),
                        center = Offset(size.width * 0.82f, size.height * 0.40f)
                    )
                }
                Text(
                    text = "Disney+",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontStyle = FontStyle.Italic,
                        fontSize = (11.5f * scale).sp,
                        letterSpacing = (-0.4).sp
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(top = (9 * scale).dp),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "jiohotstar" -> {
            // JioHotstar glowing 6-point starburst + clean label
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Canvas(modifier = Modifier.size((22 * scale).dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outer = size.minDimension * 0.48f
                    val inner = size.minDimension * 0.18f
                    val star = Path()
                    for (i in 0 until 12) {
                        val r = if (i % 2 == 0) outer else inner
                        val angle = (i * 30.0 - 90.0) * PI / 180.0
                        val x = cx + (r * cos(angle)).toFloat()
                        val y = cy + (r * sin(angle)).toFloat()
                        if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                    }
                    star.close()
                    drawPath(star, color = Color(0xFF67E8F9), alpha = 0.45f)
                    drawCircle(color = Color.White, radius = outer * 0.28f, center = Offset(cx, cy))
                    drawPath(star, color = Color.White, style = Stroke(width = 1.2.dp.toPx()))
                }
                Text(
                    text = "Hotstar",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = (8.8f * scale).sp,
                        letterSpacing = (-0.2).sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "zee5" -> {
            // ZEE5 neon magenta-cyan halo ring around bold ZEE5
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize().padding(5.dp)) {
                    drawCircle(
                        color = Color(0xFFD946EF),
                        radius = size.minDimension * 0.45f,
                        style = Stroke(width = 2.0.dp.toPx())
                    )
                    drawArc(
                        color = Color(0xFF22D3EE),
                        startAngle = -55f,
                        sweepAngle = 140f,
                        useCenter = false,
                        style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
                Text(
                    text = "ZEE5",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (12.5f * scale).sp,
                        letterSpacing = (-0.3).sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "chorki" -> {
            // Chorki crimson-pink 4-blade pinwheel + crisp title
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Canvas(modifier = Modifier.size((21 * scale).dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = size.minDimension * 0.44f
                    val bladeColors = listOf(Color(0xFFFF2B5E), Color(0xFFFF6B8B), Color(0xFFEF4444), Color(0xFFFB7185))
                    for (i in 0 until 4) {
                        val a1 = (i * 90.0) * PI / 180.0
                        val a2 = (i * 90.0 + 55.0) * PI / 180.0
                        val blade = Path().apply {
                            moveTo(cx, cy)
                            lineTo(cx + (r * cos(a1)).toFloat(), cy + (r * sin(a1)).toFloat())
                            lineTo(cx + (r * 0.72f * cos(a2)).toFloat(), cy + (r * 0.72f * sin(a2)).toFloat())
                            close()
                        }
                        drawPath(blade, color = bladeColors[i])
                    }
                    drawCircle(color = Color.White, radius = r * 0.22f, center = Offset(cx, cy))
                }
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "Chorki",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = (9.5f * scale).sp,
                        letterSpacing = (-0.2).sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "crunchyroll" -> {
            // Authentic Crunchyroll white crescent-eye emblem
            Canvas(modifier = Modifier.fillMaxSize().padding(if (isTvDevice) 13.dp else 10.dp)) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.45f
                drawCircle(color = Color.White, radius = outerR, center = Offset(cx, cy))
                drawCircle(
                    color = Color(0xFFF47521),
                    radius = outerR * 0.66f,
                    center = Offset(cx + outerR * 0.16f, cy - outerR * 0.04f)
                )
                drawCircle(
                    color = Color.White,
                    radius = outerR * 0.24f,
                    center = Offset(cx + outerR * 0.34f, cy - outerR * 0.16f)
                )
            }
        }

        "iscreen" -> {
            // iScreen white circle badge with crimson "i" + Screen
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size((22 * scale).dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "i",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Black,
                            fontSize = (14.5f * scale).sp
                        ),
                        color = Color(0xFFDC2626)
                    )
                }
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "Screen",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = (8.8f * scale).sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "sonyliv" -> {
            // SonyLIV crisp badge with multi-color spectrum bar
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "SONY",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = (8.5f * scale).sp,
                        letterSpacing = 0.8.sp
                    ),
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "LIV",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (15f * scale).sp,
                        letterSpacing = 0.3.sp
                    ),
                    color = Color(0xFF38BDF8),
                    maxLines = 1,
                    softWrap = false
                )
                Canvas(modifier = Modifier.width((28 * scale).dp).height(3.dp)) {
                    val seg = size.width / 4f
                    drawRoundRect(Color(0xFFEF4444), Offset(0f, 0f), Size(seg, size.height), CornerRadius(3f, 3f))
                    drawRoundRect(Color(0xFFFACC15), Offset(seg, 0f), Size(seg, size.height), CornerRadius(3f, 3f))
                    drawRoundRect(Color(0xFF22C55E), Offset(seg * 2f, 0f), Size(seg, size.height), CornerRadius(3f, 3f))
                    drawRoundRect(Color(0xFF38BDF8), Offset(seg * 3f, 0f), Size(seg, size.height), CornerRadius(3f, 3f))
                }
            }
        }

        "mxplayer" -> {
            // MX Player play-circle badge + bold MX
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Canvas(modifier = Modifier.size((21 * scale).dp)) {
                    val r = size.minDimension / 2f
                    drawCircle(color = Color.White, radius = r)
                    val play = Path().apply {
                        moveTo(size.width * 0.40f, size.height * 0.28f)
                        lineTo(size.width * 0.72f, size.height * 0.50f)
                        lineTo(size.width * 0.40f, size.height * 0.72f)
                        close()
                    }
                    drawPath(play, color = Color(0xFF0284C7))
                }
                Spacer(modifier = Modifier.height(1.dp))
                Text(
                    text = "MX",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (10f * scale).sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "paramount" -> {
            // Paramount+ mountain peak + star halo
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val peak = Path().apply {
                        moveTo(size.width * 0.18f, size.height * 0.76f)
                        lineTo(cx, size.height * 0.30f)
                        lineTo(size.width * 0.82f, size.height * 0.76f)
                        close()
                    }
                    drawPath(peak, color = Color.White.copy(alpha = 0.22f))
                    // Curved halo of tiny stars
                    for (deg in -155..-25 step 26) {
                        val rad = deg * PI / 180.0
                        val sx = cx + (size.width * 0.34f * cos(rad)).toFloat()
                        val sy = size.height * 0.56f + (size.height * 0.34f * sin(rad)).toFloat()
                        drawCircle(Color.White, radius = 1.4.dp.toPx(), center = Offset(sx, sy))
                    }
                }
                Text(
                    text = "P+",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (15f * scale).sp
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(top = (8 * scale).dp),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "hoichoi" -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "hoichoi",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (11.5f * scale).sp,
                        letterSpacing = (-0.5).sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .width((18 * scale).dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.88f))
                )
            }
        }

        "bongo" -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Canvas(modifier = Modifier.size((14 * scale).dp)) {
                    val play = Path().apply {
                        moveTo(size.width * 0.22f, size.height * 0.14f)
                        lineTo(size.width * 0.86f, size.height * 0.50f)
                        lineTo(size.width * 0.22f, size.height * 0.86f)
                        close()
                    }
                    drawPath(play, color = Color.White)
                }
                Text(
                    text = "BONGO",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (10f * scale).sp,
                        letterSpacing = 0.3.sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        "deepto" -> {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Deepto",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (10.5f * scale).sp,
                        letterSpacing = (-0.3).sp
                    ),
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
                Box(
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.26f))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = "PLAY",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = (7.2f * scale).sp,
                            letterSpacing = 0.6.sp
                        ),
                        color = Color(0xFFFEF08A),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        else -> {
            // Clean crisp brand wordmark for HBO Max, Apple TV+, Hulu, Viki, Viu, Showmax
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 3.dp)
            ) {
                val baseFont = when {
                    provider.mark.length <= 2 -> 18f
                    provider.mark.length <= 4 -> 15.5f
                    else -> 12.5f
                }
                Text(
                    text = provider.mark,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = (baseFont * scale).sp,
                        fontStyle = if (provider.isItalic) FontStyle.Italic else FontStyle.Normal,
                        letterSpacing = (-0.4).sp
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
                            fontSize = (8.5f * scale).sp,
                            letterSpacing = 0.3.sp
                        ),
                        color = provider.textColor.copy(alpha = 0.90f),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}
