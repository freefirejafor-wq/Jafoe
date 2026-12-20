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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val SplashBgTop = Color(0xFF060B18)
private val SplashBgCenter = Color(0xFF0A1428)
private val SplashBgBottom = Color(0xFF03060E)
private val SplashCyan = Color(0xFF00E5FF)
private val SplashSapphire = Color(0xFF3B82F6)
private val SplashGoldHighlight = Color(0xFFFFF1C2)

/**
 * Zero-lag (~1.15s TV / ~1.34s Mobile) orbital light-swoosh CineNova brand launch intro:
 * - Audio chime initializes off-main-thread via prepareAsync() so Android TV UI never stalls
 * - Zero per-frame Brush allocations inside Canvas.onDraw (smooth 60fps on budget Mali TV GPUs)
 * - Hard timeout failsafe guarantees splash can never hang or freeze on any device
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

    val timeline = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    var isExiting by remember { mutableStateOf(false) }
    val splashFocusRequester = remember { FocusRequester() }
    val finishedOnce = remember { AtomicBoolean(false) }
    val triggerFinished = remember(onFinished) {
        {
            if (finishedOnce.compareAndSet(false, true)) {
                onFinished()
            }
        }
    }

    // Async non-blocking startup chime: zero main-thread MediaPlayer.prepare() stall on Android TV
    val audioDisposed = remember { AtomicBoolean(false) }
    val audioPlayerRef = remember { AtomicReference<MediaPlayer?>(null) }

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            if (audioDisposed.get()) return@withContext
            runCatching {
                val afd = context.resources.openRawResourceFd(R.raw.cinenova_startup) ?: return@runCatching
                val mp = MediaPlayer()
                try {
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                } finally {
                    runCatching { afd.close() }
                }
                if (audioDisposed.get()) {
                    runCatching { mp.release() }
                    return@runCatching
                }
                audioPlayerRef.set(mp)
                mp.setVolume(0.40f, 0.40f)
                mp.setOnPreparedListener { ready ->
                    if (audioDisposed.get()) {
                        runCatching { ready.release() }
                    } else {
                        runCatching { ready.start() }
                    }
                }
                mp.setOnCompletionListener { done ->
                    audioPlayerRef.compareAndSet(done, null)
                    runCatching { done.release() }
                }
                mp.setOnErrorListener { failed, _, _ ->
                    audioPlayerRef.compareAndSet(failed, null)
                    runCatching { failed.release() }
                    true
                }
                mp.prepareAsync()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioDisposed.set(true)
            audioPlayerRef.getAndSet(null)?.let { mp ->
                runCatching {
                    if (mp.isPlaying) mp.stop()
                }
                runCatching { mp.release() }
            }
        }
    }

    // Hard failsafe timer: guarantees splash ALWAYS exits even on slow/stalled TV frame clocks
    LaunchedEffect(isTvDevice) {
        runCatching { splashFocusRequester.requestFocus() }
        delay(if (isTvDevice) 1450L else 1700L)
        triggerFinished()
    }

    LaunchedEffect(isExiting) {
        if (!isExiting) {
            timeline.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (isTvDevice) 850 else 980,
                    easing = FastOutSlowInEasing
                )
            )
            delay(if (isTvDevice) 140L else 180L)
            isExiting = true
        } else {
            exitAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = if (isTvDevice) 160 else 180,
                    easing = FastOutSlowInEasing
                )
            )
            triggerFinished()
        }
    }

    // Cached static brushes (zero allocations during Canvas animation frames)
    val bgBrush = remember {
        Brush.verticalGradient(
            0.0f to SplashBgTop,
            0.5f to SplashBgCenter,
            1.0f to SplashBgBottom
        )
    }
    val underlineBrush = remember {
        Brush.horizontalGradient(
            listOf(
                Color.Transparent,
                SplashSapphire,
                PureWhite,
                CinemaGold,
                Color.Transparent
            )
        )
    }
    val cyanArcBrush = remember {
        Brush.sweepGradient(
            0.0f to Color.Transparent,
            0.35f to SplashSapphire.copy(alpha = 0.58f),
            0.78f to SplashCyan.copy(alpha = 0.96f),
            1.0f to PureWhite
        )
    }
    val goldArcBrush = remember {
        Brush.sweepGradient(
            0.0f to Color.Transparent,
            0.55f to CinemaGold.copy(alpha = 0.72f),
            1.0f to SplashGoldHighlight
        )
    }

    val p = timeline.value
    val orbitProgress = (p / 0.65f).coerceIn(0f, 1f)
    val logoAlpha = ((p - 0.10f) / 0.32f).coerceIn(0f, 1f)
    val logoScale = 0.88f + 0.12f * ((p - 0.08f) / 0.38f).coerceIn(0f, 1f)
    val flareFraction = ((p - 0.32f) / 0.34f).coerceIn(0f, 1f)
    val taglineAlpha = ((p - 0.42f) / 0.30f).coerceIn(0f, 1f)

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
            .background(bgBrush)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                isExiting = true
            },
        contentAlignment = Alignment.Center
    ) {
        // Ultra-lightweight Canvas Orbital Light-Swoosh (zero per-frame Brush allocations)
        Canvas(
            modifier = Modifier.size(if (isTvDevice) 390.dp else 300.dp)
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val rx = size.width * 0.44f
            val ry = size.height * 0.21f
            val arcTopLeft = Offset(cx - rx, cy - ry)
            val arcSize = Size(rx * 2f, ry * 2f)

            // Soft layered center bloom without per-frame radialGradient allocation
            if (logoAlpha > 0.02f) {
                drawCircle(
                    color = SplashSapphire,
                    radius = size.minDimension * 0.44f,
                    center = Offset(cx, cy),
                    alpha = 0.14f * logoAlpha
                )
                drawCircle(
                    color = SplashCyan,
                    radius = size.minDimension * 0.24f,
                    center = Offset(cx, cy),
                    alpha = 0.10f * logoAlpha
                )
            }

            rotate(degrees = -14f, pivot = Offset(cx, cy)) {
                val sweepBlue = 300f * orbitProgress
                val startBlue = 175f + (1f - orbitProgress) * 40f

                if (sweepBlue > 2f) {
                    drawArc(
                        brush = cyanArcBrush,
                        startAngle = startBlue,
                        sweepAngle = sweepBlue,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                val sweepGold = 210f * orbitProgress
                if (sweepGold > 2f) {
                    drawArc(
                        brush = goldArcBrush,
                        startAngle = startBlue + 135f,
                        sweepAngle = sweepGold,
                        useCenter = false,
                        topLeft = Offset(cx - rx * 0.92f, cy - ry * 0.90f),
                        size = Size(rx * 1.84f, ry * 1.80f),
                        style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                // Bright comet star tip (solid layered glow = 0 shader allocations per frame)
                if (orbitProgress in 0.05f..0.98f) {
                    val tipDeg = (startBlue + sweepBlue) * (PI / 180.0)
                    val tipCenter = Offset(
                        x = cx + (rx * cos(tipDeg)).toFloat(),
                        y = cy + (ry * sin(tipDeg)).toFloat()
                    )
                    drawCircle(
                        color = CinemaGold,
                        radius = 12.dp.toPx(),
                        center = tipCenter,
                        alpha = 0.34f
                    )
                    drawCircle(
                        color = PureWhite,
                        radius = 4.2.dp.toPx(),
                        center = tipCenter,
                        alpha = 0.95f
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
                size = if (isTvDevice) 56.dp else 50.dp,
                cornerRadius = 15.dp
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "CINE",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = if (isTvDevice) 40.sp else 35.sp,
                        letterSpacing = 3.5.sp
                    ),
                    color = PureWhite
                )
                Text(
                    text = "NOVA",
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = if (isTvDevice) 40.sp else 35.sp,
                        letterSpacing = 3.5.sp
                    ),
                    color = SplashCyan
                )
            }

            Spacer(modifier = Modifier.height(9.dp))

            Box(
                modifier = Modifier
                    .width(((if (isTvDevice) 230f else 184f) * flareFraction).dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(underlineBrush)
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "YOUR WORLD OF ENTERTAINMENT",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (isTvDevice) 12.sp else 10.5.sp,
                    letterSpacing = 2.5.sp
                ),
                color = TextSecondary.copy(alpha = 0.94f),
                modifier = Modifier.graphicsLayer {
                    alpha = taglineAlpha
                    translationY = (1f - taglineAlpha) * 6f
                }
            )
        }
    }
}
