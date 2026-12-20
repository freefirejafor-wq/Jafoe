package com.example.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SplashBgTop = Color(0xFF060B18)
private val SplashBgCenter = Color(0xFF0A1428)
private val SplashBgBottom = Color(0xFF03060E)
private val SplashCyan = Color(0xFF00E5FF)
private val SplashSapphire = Color(0xFF3B82F6)

/**
 * Ultra-fast (~1.6s) orbital light-swoosh CineNova brand launch intro with subtle startup chime:
 * - Single lightweight Animatable timeline (zero lag on Android TV & phones)
 * - Dual electric-cyan & cinema-gold orbital swoosh around the CineNova emblem
 * - Top logo "CINENOVA" + bottom tagline "YOUR WORLD OF ENTERTAINMENT"
 * - Immediately skippable on any tap or TV remote key press
 */
@Composable
fun CineNovaLaunchSplash(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }

    // Single lightweight timeline drives orbit, logo reveal, lens flare & tagline (60fps on TV & Mobile)
    val timeline = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    var isExiting by remember { mutableStateOf(false) }
    val splashFocusRequester = remember { FocusRequester() }

    // Play subtle warm startup chime once on launch and release safely on exit/dispose
    DisposableEffect(context) {
        val player = runCatching {
            val afd = context.resources.openRawResourceFd(R.raw.cinenova_startup) ?: return@runCatching null
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                setVolume(0.42f, 0.42f)
                setOnCompletionListener { mp -> runCatching { mp.release() } }
                prepare()
                start()
            }
        }.getOrNull()

        onDispose {
            runCatching {
                player?.let { mp ->
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { splashFocusRequester.requestFocus() }
    }

    LaunchedEffect(isExiting) {
        if (!isExiting) {
            timeline.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (isTvDevice) 1150 else 1250,
                    easing = FastOutSlowInEasing
                )
            )
            delay(if (isTvDevice) 240L else 320L)
            isExiting = true
        } else {
            exitAlpha.animateTo(0f, tween(durationMillis = 220, easing = FastOutSlowInEasing))
            onFinished()
        }
    }

    val p = timeline.value
    val orbitProgress = (p / 0.62f).coerceIn(0f, 1f)
    val logoAlpha = ((p - 0.16f) / 0.34f).coerceIn(0f, 1f)
    val logoScale = 0.84f + 0.16f * ((p - 0.12f) / 0.42f).coerceIn(0f, 1f)
    val flareFraction = ((p - 0.38f) / 0.36f).coerceIn(0f, 1f)
    val taglineAlpha = ((p - 0.48f) / 0.32f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(splashFocusRequester)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown) {
                    isExiting = true
                    true
                } else {
                    false
                }
            }
            .graphicsLayer { alpha = exitAlpha.value }
            .background(
                Brush.verticalGradient(
                    0.0f to SplashBgTop,
                    0.5f to SplashBgCenter,
                    1.0f to SplashBgBottom
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                isExiting = true
            },
        contentAlignment = Alignment.Center
    ) {
        // Lightweight Canvas Orbital Light-Swoosh (Sapphire Cyan + Warm Gold)
        Canvas(
            modifier = Modifier.size(if (isTvDevice) 420.dp else 310.dp)
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val rx = size.width * 0.44f
            val ry = size.height * 0.21f
            val arcTopLeft = Offset(cx - rx, cy - ry)
            val arcSize = Size(rx * 2f, ry * 2f)

            // Soft radial center bloom
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        SplashSapphire.copy(alpha = 0.28f * logoAlpha),
                        SplashCyan.copy(alpha = 0.10f * logoAlpha),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = size.minDimension * 0.50f
                ),
                radius = size.minDimension * 0.50f,
                center = Offset(cx, cy)
            )

            rotate(degrees = -14f, pivot = Offset(cx, cy)) {
                val sweepBlue = 300f * orbitProgress
                val startBlue = 175f + (1f - orbitProgress) * 40f

                // Outer glowing cyan/sapphire orbital streak
                if (sweepBlue > 2f) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to Color.Transparent,
                            0.35f to SplashSapphire.copy(alpha = 0.55f),
                            0.78f to SplashCyan.copy(alpha = 0.95f),
                            1.0f to PureWhite
                        ),
                        startAngle = startBlue,
                        sweepAngle = sweepBlue,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Counter-accent warm cinema gold inner ribbon
                val sweepGold = 210f * orbitProgress
                if (sweepGold > 2f) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to Color.Transparent,
                            0.55f to CinemaGold.copy(alpha = 0.72f),
                            1.0f to Color(0xFFFFF1C2)
                        ),
                        startAngle = startBlue + 135f,
                        sweepAngle = sweepGold,
                        useCenter = false,
                        topLeft = Offset(cx - rx * 0.92f, cy - ry * 0.90f),
                        size = Size(rx * 1.84f, ry * 1.80f),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Bright comet star tip at the leading edge of the orbit
                if (orbitProgress in 0.05f..0.98f) {
                    val tipDeg = (startBlue + sweepBlue) * (PI / 180.0)
                    val tipX = cx + (rx * cos(tipDeg)).toFloat()
                    val tipY = cy + (ry * sin(tipDeg)).toFloat()
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(PureWhite, CinemaGold.copy(alpha = 0.75f), Color.Transparent),
                            center = Offset(tipX, tipY),
                            radius = 18.dp.toPx()
                        ),
                        radius = 18.dp.toPx(),
                        center = Offset(tipX, tipY)
                    )
                }
            }
        }

        // Foreground Brand Stack: Top Emblem + "CINENOVA" + Bottom "YOUR WORLD OF ENTERTAINMENT"
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .graphicsLayer {
                    alpha = logoAlpha
                    scaleX = logoScale
                    scaleY = logoScale
                }
        ) {
            CineNovaBrandMark(
                size = if (isTvDevice) 58.dp else 52.dp,
                cornerRadius = 15.dp
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "CINE",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = if (isTvDevice) 42.sp else 36.sp,
                        letterSpacing = 3.5.sp
                    ),
                    color = PureWhite
                )
                Text(
                    text = "NOVA",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = if (isTvDevice) 42.sp else 36.sp,
                        letterSpacing = 3.5.sp
                    ),
                    color = SplashCyan
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Horizontal sapphire-gold cinema lens-flare underline
            Box(
                modifier = Modifier
                    .width(((if (isTvDevice) 240f else 190f) * flareFraction).dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                SplashSapphire,
                                PureWhite,
                                CinemaGold,
                                Color.Transparent
                            )
                        )
                    )
            )

            Spacer(modifier = Modifier.height(11.dp))

            Text(
                text = "YOUR WORLD OF ENTERTAINMENT",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (isTvDevice) 12.5.sp else 11.sp,
                    letterSpacing = 2.6.sp
                ),
                color = TextSecondary.copy(alpha = 0.94f),
                modifier = Modifier.graphicsLayer {
                    alpha = taglineAlpha
                    translationY = (1f - taglineAlpha) * 8f
                }
            )
        }
    }
}
