package com.example.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SoraFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private val MinimalBg = Color(0xFF070A12)
private val NovaAccent = Color(0xFF8AB4FF)
private val RailTrack = Color(0xFF1A2236)
private val HairlineTint = Color(0x33FFFFFF)

private val CrispEase = CubicBezierEasing(0.20f, 0.90f, 0.25f, 1.0f)

/**
 * Minimal horizontal studio lockup launch screen for CineNova.
 * Clean, compact, calm breathing room — no full-screen rings, laser slits, or corner brackets.
 * Skippable immediately on tap or TV remote key press; hard failsafe exit timer guarantees zero hang.
 */
@Composable
fun CineNovaLaunchSplash(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val isLowRam = remember(context) { context.isLowRamHardware() }

    val progress = remember { Animatable(0f) }
    val exitFade = remember { Animatable(0f) }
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

    // Off-main-thread non-blocking startup chime (skipped on low-RAM devices)
    val audioDisposed = remember { AtomicBoolean(false) }
    val audioPlayerRef = remember { AtomicReference<MediaPlayer?>(null) }

    LaunchedEffect(context, isLowRam, isTvDevice) {
        if (isLowRam || isTvDevice) return@LaunchedEffect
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
                mp.setVolume(0.75f, 0.75f)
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
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
            }
        }
    }

    // Hard failsafe timer: guarantees splash always exits cleanly without blocking startup
    LaunchedEffect(isTvDevice) {
        runCatching { splashFocusRequester.requestFocus() }
        delay(if (isTvDevice) 1_100L else 3_800L)
        triggerFinished()
    }

    LaunchedEffect(isExiting, isTvDevice) {
        if (!isExiting) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (isTvDevice) 580 else 2200,
                    easing = FastOutSlowInEasing
                )
            )
            delay(if (isTvDevice) 100L else 450L)
            isExiting = true
        } else {
            exitFade.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (isTvDevice) 160 else 350,
                    easing = CrispEase
                )
            )
            triggerFinished()
        }
    }

    val p = progress.value
    // On Android TV, render the complete N | CineNova lockup crisp and visible from frame 1 so cold-start
    // frame drops never hide the "CineNova" wordmark before entering Home.
    val iconIn = if (isTvDevice) 1f else CrispEase.transform((p / 0.42f).coerceIn(0f, 1f))
    val barIn = if (isTvDevice) 1f else CrispEase.transform(((p - 0.16f) / 0.34f).coerceIn(0f, 1f))
    val textIn = if (isTvDevice) 1f else CrispEase.transform(((p - 0.24f) / 0.44f).coerceIn(0f, 1f))
    val railProgress = if (isTvDevice) p.coerceIn(0.18f, 1f) else CrispEase.transform(((p - 0.10f) / 0.90f).coerceIn(0f, 1f))
    val rootAlpha = 1f - exitFade.value

    val wordmark = remember {
        buildAnnotatedString {
            withStyle(SpanStyle(color = PureWhite, fontWeight = FontWeight.Bold)) {
                append("Cine")
            }
            withStyle(SpanStyle(color = NovaAccent, fontWeight = FontWeight.Medium)) {
                append("Nova")
            }
        }
    }

    val markSize = if (isTvDevice) 44.dp else 36.dp
    val markRadius = if (isTvDevice) 12.dp else 10.dp
    val dividerHeight = if (isTvDevice) 26.dp else 22.dp
    val titleSize = if (isTvDevice) 31.sp else 26.sp
    val railWidth = if (isTvDevice) 132.dp else 108.dp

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
            .graphicsLayer { alpha = rootAlpha }
            .background(MinimalBg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                isExiting = true
            },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Compact horizontal brand lockup — clean, centered, ample negative space
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isTvDevice) 14.dp else 12.dp)
            ) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        alpha = iconIn
                        translationX = (1f - iconIn) * -10.dp.toPx()
                        val s = 0.90f + 0.10f * iconIn
                        scaleX = s
                        scaleY = s
                    }
                ) {
                    CineNovaBrandMark(
                        size = markSize,
                        cornerRadius = markRadius,
                        showContainer = true
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(dividerHeight)
                        .graphicsLayer {
                            alpha = barIn
                            scaleY = barIn
                        }
                        .background(HairlineTint)
                )

                Text(
                    text = wordmark,
                    fontFamily = SoraFontFamily,
                    fontSize = titleSize,
                    letterSpacing = (-0.5).sp,
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        alpha = textIn
                        translationX = (1f - textIn) * 12.dp.toPx()
                    }
                )
            }

            Spacer(modifier = Modifier.height(if (isTvDevice) 22.dp else 18.dp))

            // Minimal hairline progress glide
            Box(
                modifier = Modifier
                    .width(railWidth)
                    .height(2.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(RailTrack)
                    .graphicsLayer { alpha = barIn }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(railWidth * railProgress)
                        .clip(RoundedCornerShape(999.dp))
                        .background(NovaAccent)
                )
            }
        }
    }
}
