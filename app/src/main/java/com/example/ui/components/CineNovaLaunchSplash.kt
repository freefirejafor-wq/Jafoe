package com.example.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SoraFontFamily
import com.example.ui.theme.TextMuted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private val StudioEaseOut = CubicBezierEasing(0.16f, 1.0f, 0.30f, 1.0f)
private val StudioEaseIn = CubicBezierEasing(0.40f, 0.0f, 0.20f, 1.0f)

/**
 * Cinema-studio emblem intro for CineNova:
 * - Pure GPU graphicsLayer transforms (zero per-frame Compose relayout)
 * - Fast, confident studio reveal (~1.05s mobile, ~0.55s TV / 1-4GB RAM) with subtle scarlet spotlight halo
 * - Instant tap/remote skip + guaranteed failsafe timer
 */
@Composable
fun CineNovaLaunchSplash(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val isBudgetRam = remember(context) { context.isBudgetRamHardware() }
    val fastIntro = isTvDevice || isBudgetRam

    val reveal = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }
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

    // Off-main-thread startup chime (skipped on TV & 1-4GB RAM for zero cold-start contention)
    val audioDisposed = remember { AtomicBoolean(false) }
    val audioPlayerRef = remember { AtomicReference<MediaPlayer?>(null) }

    LaunchedEffect(context, fastIntro) {
        if (fastIntro) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (audioDisposed.get()) return@withContext
            runCatching {
                val afd = context.resources.openRawResourceFd(R.raw.cinenova_startup) ?: return@runCatching
                val mp = MediaPlayer()
                var handedOff = false
                try {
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
                    if (audioDisposed.get()) return@runCatching
                    audioPlayerRef.set(mp)
                    handedOff = true
                    mp.setVolume(0.65f, 0.65f)
                    mp.setOnPreparedListener { ready ->
                        if (audioDisposed.get()) {
                            audioPlayerRef.compareAndSet(ready, null)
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
                } catch (_: Throwable) {
                    if (handedOff) audioPlayerRef.compareAndSet(mp, null)
                    runCatching { mp.release() }
                } finally {
                    if (!handedOff) runCatching { mp.release() }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            audioDisposed.set(true)
            audioPlayerRef.getAndSet(null)?.let { mp ->
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
            }
        }
    }

    LaunchedEffect(fastIntro) {
        runCatching { splashFocusRequester.requestFocus() }
        delay(if (fastIntro) 950L else 1_750L)
        triggerFinished()
    }

    LaunchedEffect(isExiting, fastIntro) {
        if (!isExiting) {
            reveal.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (fastIntro) 420 else 860,
                    easing = StudioEaseOut
                )
            )
            delay(if (fastIntro) 100L else 220L)
            isExiting = true
        } else {
            exit.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (fastIntro) 150 else 260,
                    easing = StudioEaseIn
                )
            )
            triggerFinished()
        }
    }

    val wordmark = remember {
        buildAnnotatedString {
            withStyle(SpanStyle(color = PureWhite, fontWeight = FontWeight.ExtraBold)) {
                append("CINE")
            }
            withStyle(SpanStyle(color = CinemaRed, fontWeight = FontWeight.Bold)) {
                append("NOVA")
            }
        }
    }

    val spotlightBrush = remember {
        Brush.radialGradient(
            colors = listOf(
                CinemaRed.copy(alpha = 0.24f),
                CinemaRed.copy(alpha = 0.06f),
                Color.Transparent
            )
        )
    }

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
            .graphicsLayer {
                val e = exit.value
                alpha = 1f - e
                val zoomOut = 1f + e * 0.06f
                scaleX = zoomOut
                scaleY = zoomOut
            }
            .background(ObsidianBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                isExiting = true
            },
        contentAlignment = Alignment.Center
    ) {
        // Subtle Crimson Cinema Projector Glow behind emblem (skip on 1-4GB RAM for zero overdraw)
        if (!isBudgetRam) {
            Box(
                modifier = Modifier
                    .size(if (isTvDevice) 260.dp else 210.dp)
                    .graphicsLayer {
                        val p = reveal.value
                        alpha = (p * 1.15f).coerceIn(0f, 1f)
                        val s = 0.65f + 0.35f * p
                        scaleX = s
                        scaleY = s
                    }
                    .background(spotlightBrush, CircleShape)
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.graphicsLayer {
                    val p = reveal.value
                    val emblemT = (p / 0.62f).coerceIn(0f, 1f)
                    alpha = emblemT
                    val s = 0.72f + 0.28f * emblemT
                    scaleX = s
                    scaleY = s
                }
            ) {
                CineNovaBrandMark(
                    size = if (isTvDevice) 72.dp else 62.dp,
                    cornerRadius = if (isTvDevice) 20.dp else 17.dp,
                    showContainer = true
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = wordmark,
                fontFamily = SoraFontFamily,
                fontSize = if (isTvDevice) 26.sp else 22.sp,
                letterSpacing = 3.2.sp,
                maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    val p = reveal.value
                    val wordT = ((p - 0.25f) / 0.65f).coerceIn(0f, 1f)
                    alpha = wordT
                    translationY = (1f - wordT) * 10.dp.toPx()
                }
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "CINEMA STREAMING",
                fontFamily = SoraFontFamily,
                fontSize = if (isTvDevice) 10.5.sp else 9.5.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 3.8.sp,
                color = TextMuted,
                maxLines = 1,
                modifier = Modifier.graphicsLayer {
                    val p = reveal.value
                    val subT = ((p - 0.48f) / 0.52f).coerceIn(0f, 1f)
                    alpha = subT * 0.85f
                }
            )
        }
    }
}
