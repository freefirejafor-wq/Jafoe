package com.example.ui.components

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent as AndroidKeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CaptionTrack
import com.example.data.model.DubOption
import com.example.data.model.StreamOption
import com.example.data.remote.BanglaSubtitleEngine
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class VideoResizeOption(val label: String, val scaleFactor: Float) {
    ZOOM_OUT_85("Zoom 85%", 0.85f),
    TV_SAFE_94("TV Safe", 0.94f),
    FIT("Fit", 1.0f),
    ZOOM("Fill", 1.0f),
    ZOOM_115("Zoom 115%", 1.15f),
    ZOOM_130("Zoom 130%", 1.30f),
    ZOOM_150("Zoom 150%", 1.50f),
    FILL("Stretch", 1.0f);

    fun stepZoom(zoomIn: Boolean): VideoResizeOption {
        val ladder = listOf(ZOOM_OUT_85, TV_SAFE_94, FIT, ZOOM, ZOOM_115, ZOOM_130, ZOOM_150)
        val idx = ladder.indexOf(this).takeIf { it >= 0 } ?: 2
        val nextIdx = (idx + if (zoomIn) 1 else -1).coerceIn(0, ladder.lastIndex)
        return ladder[nextIdx]
    }
}

private enum class ActiveDragMode {
    NONE,
    BRIGHTNESS,
    VOLUME,
    HORIZONTAL_SEEK
}

private tailrec fun Context.findPlayerActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findPlayerActivity()
    else -> null
}

private fun readInitialBrightness(context: Context, activity: Activity?): Float {
    val winBrightness = activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    if (winBrightness in 0f..1f) return winBrightness
    val sysVal = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
    }.getOrDefault(128)
    // Honor / Huawei / Xiaomi / OnePlus often use 0..1023, 0..2047, 0..4095 or 0..10000 instead of 0..255
    val configMax = runCatching {
        val resId = context.resources.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
        if (resId != 0) context.resources.getInteger(resId) else 255
    }.getOrDefault(255).coerceAtLeast(255)
    val effectiveMax = when {
        sysVal <= configMax -> configMax
        sysVal <= 1023 -> 1023
        sysVal <= 2047 -> 2047
        sysVal <= 4095 -> 4095
        sysVal <= 10000 -> 10000
        else -> sysVal.coerceAtLeast(255)
    }
    return (sysVal.toFloat() / effectiveMax.toFloat()).coerceIn(0.05f, 1f)
}

private fun applyWindowBrightness(activity: Activity?, level: Float) {
    val window = activity?.window ?: return
    val params = window.attributes
    params.screenBrightness = level.coerceIn(0.01f, 1f)
    window.attributes = params
}

private fun readNormalizedVolume(audioManager: AudioManager?): Float {
    if (audioManager == null) return 0.7f
    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, maxVol)
    return curVol.toFloat() / maxVol.toFloat()
}

private fun applyNormalizedVolume(audioManager: AudioManager?, level: Float) {
    if (audioManager == null) return
    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    val target = (level.coerceIn(0f, 1f) * maxVol).roundToInt().coerceIn(0, maxVol)
    runCatching {
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
    }
}

internal fun formatPlayerTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}

internal fun formatRemainingDuration(ms: Long): String {
    if (ms <= 0L) return "0m left"
    // Round up to the next minute so "0m left" never shows while playback still has seconds remaining.
    val totalMinutes = (ms + 59_999L) / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return when {
        hours > 0L && minutes > 0L -> "${hours}h ${minutes}m left"
        hours > 0L -> "${hours}h left"
        else -> "${minutes}m left"
    }
}

internal fun formatClockTimeAmPm(): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

@Composable
internal fun CinedorPlayerControlsOverlay(
    title: String,
    isPlaying: Boolean,
    isBuffering: Boolean,
    currentPositionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    isFullscreen: Boolean,
    playbackSpeed: Float,
    resizeOption: VideoResizeOption,
    sleepTimerMinutes: Int,
    sleepRemainingSec: Int,
    hasNextEpisode: Boolean,
    streams: List<StreamOption>,
    selectedStream: StreamOption,
    audioTracks: List<EmbeddedAudioTrack> = emptyList(),
    onSelectAudioTrack: (EmbeddedAudioTrack) -> Unit = {},
    dubOptions: List<DubOption> = emptyList(),
    currentDubLabel: String = "",
    onSelectDub: (DubOption) -> Unit = {},
    captions: List<CaptionTrack>,
    selectedCaption: CaptionTrack?,
    onBack: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onTempSpeedBoost: (Boolean) -> Unit,
    onSelectResize: (VideoResizeOption) -> Unit,
    onSelectSleepTimer: (Int) -> Unit,
    onNextEpisode: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSelectStream: (StreamOption) -> Unit,
    onSelectCaption: (CaptionTrack?) -> Unit,
    onOpenAddSubtitle: () -> Unit = {},
    onTranslateCaptionToBangla: (CaptionTrack) -> Unit = {},
    isTranslatingBangla: Boolean = false,
    streamDialogueTranslateEnabled: Boolean = false,
    onToggleStreamDialogueTranslate: () -> Unit = {},
    onTranslateMovieToBangla: () -> Unit = {},
    onEnterPip: (() -> Unit)? = null,
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    subtitleScale: Float = 1.0f,
    subtitleColorKey: String = "WHITE",
    subtitlePillBg: Boolean = false,
    subtitleFontKey: String = SubtitleStyleOptions.defaultFontKey,
    subtitlePositionY: Float = 0.06f,
    subtitlePositionX: Float = 0.0f,
    onSelectSubtitlePosition: (Float, Float) -> Unit = { _, _ -> },
    onSelectSubtitleScale: (Float) -> Unit = {},
    onSelectSubtitleColor: (String) -> Unit = {},
    onToggleSubtitleBg: (Boolean) -> Unit = {},
    onSelectSubtitleFont: (String) -> Unit = {},
    subtitleOffsetMs: Long = 0L,
    onAdjustSubtitleOffset: (Long) -> Unit = {},
    backgroundAudioEnabled: Boolean = false,
    onToggleBackgroundAudio: (Boolean) -> Unit = {},
    audioBoostLevel: AudioBoostLevel = AudioBoostLevel.OFF,
    onSelectAudioBoost: (AudioBoostLevel) -> Unit = {},
    dolbyAudioProfile: DolbyAudioProfile = DolbyAudioProfile.OFF,
    onSelectDolbyProfile: (DolbyAudioProfile) -> Unit = {},
    allowSkipIntro: Boolean = true,
    initialResumeMs: Long = 0L,
    onBrightnessLevelChanged: (Float) -> Unit = {},
    diagnostics: PlayerDiagnostics = PlayerDiagnostics(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val activity = remember(context) { context.findPlayerActivity() }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }

    // Android TV top-left live clock for the "Time & Movie Info" HUD.
    var tvTimeMovieInfoEnabled by rememberSaveable { mutableStateOf(true) }
    var tvClockText by remember { mutableStateOf(formatClockTimeAmPm()) }
    LaunchedEffect(isTvDevice) {
        if (!isTvDevice) return@LaunchedEffect
        while (true) {
            tvClockText = formatClockTimeAmPm()
            delay(15_000L)
        }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var settingsDrawerOpen by remember { mutableStateOf(false) }
    var settingsDrawerTab by remember { mutableStateOf(SmartPanelTab.ALL) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }

    // Seekbar & Gesture Seek state
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }
    var gestureSeekActive by remember { mutableStateOf(false) }
    var gestureSeekStartMs by remember { mutableLongStateOf(0L) }
    var gestureSeekTargetMs by remember { mutableLongStateOf(0L) }

    // Android TV / Remote Accelerated Scrubbing state (smoothly seeks 10m / 20m / 1h+ without seek-storming ExoPlayer)
    var tvScrubActive by remember { mutableStateOf(false) }
    var tvScrubStartMs by remember { mutableLongStateOf(0L) }
    var tvScrubTargetMs by remember { mutableLongStateOf(0L) }
    var tvScrubDirection by remember { mutableIntStateOf(0) }
    var tvScrubStreak by remember { mutableIntStateOf(0) }
    var tvScrubLastEventMs by remember { mutableLongStateOf(0L) }
    var tvScrubCommitTick by remember { mutableIntStateOf(0) }
    var tvScrubKeyHeld by remember { mutableStateOf(false) }
    var tvScrubLastStepMs by remember { mutableLongStateOf(0L) }
    var playPauseFocused by remember { mutableStateOf(false) }

    // Brightness & Volume Smart State (Volume 0..100% system + 101..200% Boost)
    // On Android TV/HDMI boxes, start at 100% full brightness so software dimmer only dims when user lowers it.
    var brightnessLevel by remember(isTvDevice) {
        mutableFloatStateOf(if (isTvDevice) 1.0f else readInitialBrightness(context, activity))
    }
    val initialSysVol = remember(audioManager) { readNormalizedVolume(audioManager) }
    val latestAudioBoostLevel by rememberUpdatedState(audioBoostLevel)
    val latestOnSelectAudioBoost by rememberUpdatedState(onSelectAudioBoost)
    var volumeLevel by remember {
        mutableFloatStateOf(
            if (initialSysVol >= 0.98f) 1f + boostExtraFromLevel(audioBoostLevel) else initialSysVol
        )
    }
    var lastNonZeroVolume by remember { mutableFloatStateOf(if (volumeLevel > 0.02f) volumeLevel else 0.45f) }

    LaunchedEffect(brightnessLevel) {
        onBrightnessLevelChanged(brightnessLevel)
    }

    fun applyCombinedBrightness(next: Float) {
        val minBrightness = if (isTvDevice) 0.15f else 0.01f
        val clamped = next.coerceIn(minBrightness, 1f)
        brightnessLevel = clamped
        if (!isTvDevice) {
            applyWindowBrightness(activity, clamped)
        }
        onBrightnessLevelChanged(clamped)
    }

    val latestAudioBoostLevelForApply by rememberUpdatedState(audioBoostLevel)
    val latestOnSelectAudioBoostForApply by rememberUpdatedState(onSelectAudioBoost)

    fun applyCombinedVolume(next: Float) {
        val clamped = next.coerceIn(0f, 2f)
        volumeLevel = clamped
        if (clamped > 0.02f) lastNonZeroVolume = clamped
        applyNormalizedVolume(audioManager, clamped.coerceIn(0f, 1f))
        val targetBoost = boostLevelFromCombinedVolume(clamped)
        if (targetBoost != latestAudioBoostLevelForApply) {
            latestOnSelectAudioBoostForApply(targetBoost)
        }
    }
    var activeHudType by remember { mutableStateOf<GestureHudType?>(null) }
    var hudHideTick by remember { mutableIntStateOf(0) }
    var isDraggingVerticalHud by remember { mutableStateOf(false) }
    var pinnedBrightnessSlider by remember { mutableStateOf(false) }

    fun openPlayerPanel(tab: SmartPanelTab) {
        interactionTick++
        pinnedBrightnessSlider = false
        settingsDrawerTab = tab
        settingsDrawerOpen = true
    }

    val hasMultipleAudioChoices = audioTracks.size > 1 || dubOptions.size > 1
    val activeDubLabel = dubOptions.firstOrNull { it.isCurrent }?.label?.takeIf { it.isNotBlank() }
        ?: currentDubLabel
    val effectiveControlsVisible = controlsVisible && !isLocked && !settingsDrawerOpen && !gestureSeekActive && !isDraggingVerticalHud
    LaunchedEffect(effectiveControlsVisible) {
        onControlsVisibilityChanged(effectiveControlsVisible)
    }

    // Press-and-hold 2x Speed Boost
    var isSpeedBoostHolding by remember { mutableStateOf(false) }

    // Double-Tap Cumulative Seek Feedback
    var doubleTapVisible by remember { mutableStateOf(false) }
    var doubleTapForward by remember { mutableStateOf(true) }
    var doubleTapAccumSec by remember { mutableIntStateOf(0) }
    var doubleTapTick by remember { mutableIntStateOf(0) }

    // Status Toast Pill (Aspect Ratio / Sleep Timer / Lock)
    var statusToastText by remember { mutableStateOf<String?>(null) }
    var statusToastTick by remember { mutableIntStateOf(0) }

    var containerWidthPx by remember { mutableIntStateOf(1) }
    var containerHeightPx by remember { mutableIntStateOf(1) }

    val latestIsPlaying by rememberUpdatedState(isPlaying)
    val latestPositionMs by rememberUpdatedState(currentPositionMs)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestIsLocked by rememberUpdatedState(isLocked)
    val latestSettingsOpen by rememberUpdatedState(settingsDrawerOpen)
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)
    val latestOnSeekBy by rememberUpdatedState(onSeekBy)
    val latestOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val latestOnTempSpeedBoost by rememberUpdatedState(onTempSpeedBoost)
    val latestOnToggleFullscreen by rememberUpdatedState(onToggleFullscreen)
    val latestOnSelectResize by rememberUpdatedState(onSelectResize)
    val latestResizeOption by rememberUpdatedState(resizeOption)
    val latestIsFullscreen by rememberUpdatedState(isFullscreen)

    // Restore original system brightness control when leaving player
    DisposableEffect(activity) {
        val originalBrightness = activity?.window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        onDispose {
            val window = activity?.window ?: return@onDispose
            val lp = window.attributes
            lp.screenBrightness = originalBrightness
            window.attributes = lp
        }
    }

    // Auto-hide controls cleanly after 3.6s while playing (never hide while scrubbing on touch or TV)
    LaunchedEffect(
        controlsVisible,
        isPlaying,
        isScrubbing,
        tvScrubActive,
        gestureSeekActive,
        isDraggingVerticalHud,
        settingsDrawerOpen,
        interactionTick,
        isLocked
    ) {
        if (controlsVisible && isPlaying && !isScrubbing && !tvScrubActive && !gestureSeekActive && !settingsDrawerOpen && !isDraggingVerticalHud) {
            delay(
                when {
                    isLocked -> 2200L
                    isTvDevice -> 3200L
                    else -> 3600L
                }
            )
            controlsVisible = false
            pinnedBrightnessSlider = false
        }
    }

    // Auto-hide Brightness / Volume HUD smoothly after drag or tap finishes
    LaunchedEffect(hudHideTick, isDraggingVerticalHud, pinnedBrightnessSlider) {
        if (!isDraggingVerticalHud && (activeHudType != null || pinnedBrightnessSlider)) {
            delay(if (pinnedBrightnessSlider) 2400L else 900L)
            activeHudType = null
            pinnedBrightnessSlider = false
        }
    }

    // Auto-hide Double-Tap seek overlay
    LaunchedEffect(doubleTapTick) {
        if (doubleTapTick > 0) {
            delay(800L)
            doubleTapVisible = false
            doubleTapAccumSec = 0
        }
    }

    // Auto-hide status toast pill
    LaunchedEffect(statusToastTick) {
        if (statusToastTick > 0) {
            delay(1300L)
            statusToastText = null
        }
    }

    fun computeTvScrubStepMs(streak: Int, totalDurationMs: Long): Long {
        return when {
            totalDurationMs in 1L..(5 * 60_000L) -> when {
                streak <= 2 -> 5_000L
                streak <= 5 -> 10_000L
                else -> 15_000L
            }
            totalDurationMs in (5 * 60_000L + 1L)..(35 * 60_000L) -> when {
                streak <= 2 -> 10_000L
                streak <= 5 -> 20_000L
                streak <= 10 -> 30_000L
                else -> 60_000L
            }
            else -> when {
                streak <= 2 -> 10_000L
                streak <= 5 -> 30_000L
                streak <= 10 -> 60_000L
                streak <= 18 -> 120_000L
                else -> 300_000L
            }
        }
    }

    fun formatTvStepBadge(stepMs: Long, direction: Int): String? {
        if (stepMs <= 0L) return null
        val arrow = if (direction >= 0) "»" else "«"
        val sec = (stepMs / 1000L).toInt()
        val label = when {
            sec >= 60 && sec % 60 == 0 -> "${sec / 60}m"
            sec >= 60 -> "${sec / 60}m ${sec % 60}s"
            else -> "${sec}s"
        }
        return "$arrow $label"
    }

    fun stepTvScrub(forward: Boolean, isRepeat: Boolean, keyHeld: Boolean = true) {
        if (latestIsLocked || latestSettingsOpen) return
        val now = System.currentTimeMillis()
        val dir = if (forward) 1 else -1
        val dur = latestDurationMs
        if (!tvScrubActive) {
            tvScrubActive = true
            tvScrubStartMs = latestPositionMs
            tvScrubTargetMs = latestPositionMs
            tvScrubDirection = dir
            tvScrubStreak = 1
        } else {
            if (dir == tvScrubDirection && (isRepeat || now - tvScrubLastEventMs <= 750L)) {
                tvScrubStreak += 1
            } else {
                tvScrubDirection = dir
                tvScrubStreak = 1
            }
        }
        tvScrubLastEventMs = now
        tvScrubKeyHeld = keyHeld
        val stepMs = computeTvScrubStepMs(tvScrubStreak, dur)
        tvScrubLastStepMs = stepMs
        val rawNext = tvScrubTargetMs + (dir * stepMs)
        tvScrubTargetMs = if (dur > 0L) rawNext.coerceIn(0L, dur) else rawNext.coerceAtLeast(0L)
        if (!controlsVisible) {
            controlsVisible = true
        }
        tvScrubCommitTick++
        interactionTick++
    }

    fun commitTvScrubNow() {
        if (!tvScrubActive) return
        val target = tvScrubTargetMs
        tvScrubActive = false
        tvScrubKeyHeld = false
        tvScrubStreak = 0
        tvScrubDirection = 0
        tvScrubLastStepMs = 0L
        latestOnSeekTo(target)
        interactionTick++
    }

    fun cancelTvScrub() {
        if (!tvScrubActive) return
        tvScrubActive = false
        tvScrubKeyHeld = false
        tvScrubStreak = 0
        tvScrubDirection = 0
        tvScrubLastStepMs = 0L
        interactionTick++
    }

    // Commit TV accelerated scrub quickly once user stops pressing/holding Left/Right
    LaunchedEffect(tvScrubActive, tvScrubCommitTick, tvScrubKeyHeld) {
        if (!tvScrubActive) return@LaunchedEffect
        delay(if (tvScrubKeyHeld) 480L else 240L)
        commitTvScrubNow()
    }

    val effectivePos = when {
        tvScrubActive -> tvScrubTargetMs
        gestureSeekActive -> gestureSeekTargetMs
        isScrubbing -> scrubPositionMs
        else -> currentPositionMs
    }
    val safeDuration = durationMs.coerceAtLeast(0L)
    val hasKnownDuration = safeDuration > 0L
    val remainingMs = if (hasKnownDuration) (safeDuration - effectivePos).coerceAtLeast(0L) else 0L
    val playerFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val seekBarFocusRequester = remember { FocusRequester() }
    val fullscreenFocusRequester = remember { FocusRequester() }
    val unlockFocusRequester = remember { FocusRequester() }
    var rootDirectlyFocused by remember { mutableStateOf(false) }
    var requestSeekBarFocusOnOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = tvScrubActive) {
        cancelTvScrub()
    }

    BackHandler(enabled = settingsDrawerOpen) {
        settingsDrawerOpen = false
        interactionTick++
    }

    // Guard Back press while Screen Lock is active so user must unlock first
    androidx.activity.compose.BackHandler(enabled = isLocked) {
        controlsVisible = true
        interactionTick++
        statusToastText = "Screen locked — unlock first"
        statusToastTick++
    }

    // Only transition initial TV focus when overlay visibility / lock / drawer state changes — NEVER steal focus on buffering/seek or when browsing below inline player!
    // Include controlsVisible so waking the Unlock pill while locked ALWAYS re-focuses unlockFocusRequester!
    LaunchedEffect(isTvDevice, effectiveControlsVisible, controlsVisible, settingsDrawerOpen, isLocked, isFullscreen) {
        if (!isTvDevice || settingsDrawerOpen) return@LaunchedEffect
        when {
            isLocked && controlsVisible -> {
                delay(60L)
                val moved = runCatching { unlockFocusRequester.requestFocus(); true }.getOrDefault(false)
                if (!moved && isFullscreen) runCatching { playerFocusRequester.requestFocus() }
            }
            effectiveControlsVisible -> {
                if (!isFullscreen && !rootDirectlyFocused && !tvScrubActive && !requestSeekBarFocusOnOpen) {
                    return@LaunchedEffect
                }
                delay(60L)
                val moved = if (requestSeekBarFocusOnOpen || tvScrubActive) {
                    requestSeekBarFocusOnOpen = false
                    runCatching { seekBarFocusRequester.requestFocus(); true }.getOrDefault(false)
                } else {
                    runCatching { playPauseFocusRequester.requestFocus(); true }.getOrDefault(false)
                }
                if (!moved) {
                    val seekFocused = runCatching { seekBarFocusRequester.requestFocus(); true }.getOrDefault(false)
                    if (!seekFocused && isFullscreen) runCatching { playerFocusRequester.requestFocus() }
                }
            }
            else -> {
                requestSeekBarFocusOnOpen = false
                if (isFullscreen) {
                    delay(70L)
                    runCatching { playerFocusRequester.requestFocus() }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(playerFocusRequester)
            .onFocusChanged { rootDirectlyFocused = it.isFocused }
            .onPreviewKeyEvent { keyEvent ->
                val nativeCode = keyEvent.nativeKeyEvent.keyCode
                val isScrubKey = keyEvent.key == Key.DirectionLeft ||
                    keyEvent.key == Key.DirectionRight ||
                    keyEvent.key == Key.MediaFastForward ||
                    keyEvent.key == Key.MediaRewind ||
                    nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_SKIP_FORWARD ||
                    nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD ||
                    nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_STEP_FORWARD ||
                    nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_STEP_BACKWARD
                if (keyEvent.type == KeyEventType.KeyUp) {
                    if (tvScrubActive && isScrubKey) {
                        tvScrubKeyHeld = false
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val isRepeat = keyEvent.nativeKeyEvent.repeatCount > 0
                when {
                    nativeCode == AndroidKeyEvent.KEYCODE_INFO ||
                        nativeCode == AndroidKeyEvent.KEYCODE_PROG_RED ||
                        nativeCode == AndroidKeyEvent.KEYCODE_F -> {
                        if (!latestIsLocked) {
                            statusToastText = if (latestIsFullscreen) "Exit Fullscreen" else "Fullscreen"
                            statusToastTick++
                            interactionTick++
                            latestOnToggleFullscreen()
                            true
                        } else {
                            false
                        }
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_TV_ZOOM_MODE -> {
                        if (!latestIsLocked) {
                            val nextIdx = (latestResizeOption.ordinal + 1) % VideoResizeOption.entries.size
                            val nextMode = VideoResizeOption.entries[nextIdx]
                            statusToastText = "Display: ${nextMode.label}"
                            statusToastTick++
                            interactionTick++
                            latestOnSelectResize(nextMode)
                            true
                        } else {
                            false
                        }
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_ZOOM_IN ||
                        keyEvent.key == Key.ZoomIn -> {
                        if (!latestIsLocked) {
                            val nextMode = latestResizeOption.stepZoom(zoomIn = true)
                            statusToastText = "Zoom: ${nextMode.label}"
                            statusToastTick++
                            interactionTick++
                            latestOnSelectResize(nextMode)
                            true
                        } else {
                            false
                        }
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_ZOOM_OUT ||
                        keyEvent.key == Key.ZoomOut -> {
                        if (!latestIsLocked) {
                            val nextMode = latestResizeOption.stepZoom(zoomIn = false)
                            statusToastText = "Zoom: ${nextMode.label}"
                            statusToastTick++
                            interactionTick++
                            latestOnSelectResize(nextMode)
                            true
                        } else {
                            false
                        }
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_BRIGHTNESS_UP -> {
                        if (!latestIsLocked) {
                            applyCombinedBrightness(brightnessLevel + 0.10f)
                            activeHudType = GestureHudType.BRIGHTNESS
                            hudHideTick++
                            interactionTick++
                            true
                        } else false
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_BRIGHTNESS_DOWN -> {
                        if (!latestIsLocked) {
                            applyCombinedBrightness(brightnessLevel - 0.10f)
                            activeHudType = GestureHudType.BRIGHTNESS
                            hudHideTick++
                            interactionTick++
                            true
                        } else false
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_MENU -> {
                        if (!latestIsLocked) {
                            openPlayerPanel(SmartPanelTab.ALL)
                            true
                        } else {
                            false
                        }
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_CAPTIONS -> {
                        if (!latestIsLocked) {
                            openPlayerPanel(SmartPanelTab.SUBTITLES)
                            true
                        } else {
                            false
                        }
                    }
                    nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> {
                        if (!latestIsLocked) {
                            openPlayerPanel(if (hasMultipleAudioChoices) SmartPanelTab.AUDIO else SmartPanelTab.ALL)
                            true
                        } else {
                            false
                        }
                    }
                    keyEvent.key == Key.MediaPlayPause ||
                        keyEvent.key == Key.Spacebar -> {
                        if (!latestIsLocked && !latestSettingsOpen) {
                            if (tvScrubActive) {
                                commitTvScrubNow()
                            } else {
                                latestOnTogglePlayPause()
                                controlsVisible = true
                                interactionTick++
                            }
                            true
                        } else {
                            false
                        }
                    }
                    keyEvent.key == Key.MediaPlay -> {
                        if (!latestIsLocked && !latestSettingsOpen) {
                            if (tvScrubActive) commitTvScrubNow()
                            else if (!latestIsPlaying) latestOnTogglePlayPause()
                            controlsVisible = true
                            interactionTick++
                            true
                        } else false
                    }
                    keyEvent.key == Key.MediaPause -> {
                        if (!latestIsLocked && !latestSettingsOpen) {
                            if (tvScrubActive) commitTvScrubNow()
                            else if (latestIsPlaying) latestOnTogglePlayPause()
                            controlsVisible = true
                            interactionTick++
                            true
                        } else false
                    }
                    keyEvent.key == Key.MediaFastForward ||
                        nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_SKIP_FORWARD ||
                        nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> {
                        if (!latestIsLocked && !latestSettingsOpen) {
                            requestSeekBarFocusOnOpen = true
                            stepTvScrub(forward = true, isRepeat = isRepeat)
                            true
                        } else false
                    }
                    keyEvent.key == Key.MediaRewind ||
                        nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD ||
                        nativeCode == AndroidKeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> {
                        if (!latestIsLocked && !latestSettingsOpen) {
                            requestSeekBarFocusOnOpen = true
                            stepTvScrub(forward = false, isRepeat = isRepeat)
                            true
                        } else false
                    }
                    (keyEvent.key == Key.Back || keyEvent.key == Key.Escape) && tvScrubActive -> {
                        cancelTvScrub()
                        true
                    }
                    (keyEvent.key == Key.Back || keyEvent.key == Key.Escape) && latestSettingsOpen -> {
                        settingsDrawerOpen = false
                        interactionTick++
                        true
                    }
                    keyEvent.key == Key.DirectionCenter ||
                        keyEvent.key == Key.Enter ||
                        keyEvent.key == Key.NumPadEnter -> {
                        when {
                            latestIsLocked && !latestSettingsOpen -> {
                                controlsVisible = true
                                interactionTick++
                                if (rootDirectlyFocused) {
                                    runCatching { unlockFocusRequester.requestFocus() }
                                    true
                                } else {
                                    false
                                }
                            }
                            tvScrubActive -> {
                                commitTvScrubNow()
                                true
                            }
                            // On Android TV inline preview (!isFullscreen), pressing OK enlarges directly to Fullscreen!
                            isTvDevice && !latestIsFullscreen && !latestSettingsOpen && rootDirectlyFocused -> {
                                latestOnToggleFullscreen()
                                true
                            }
                            !effectiveControlsVisible && !latestSettingsOpen -> {
                                controlsVisible = true
                                interactionTick++
                                true
                            }
                            effectiveControlsVisible && !latestSettingsOpen && rootDirectlyFocused -> {
                                latestOnTogglePlayPause()
                                interactionTick++
                                true
                            }
                            else -> {
                                interactionTick++
                                false
                            }
                        }
                    }
                    keyEvent.key == Key.DirectionDown -> {
                        if (latestIsLocked) {
                            controlsVisible = true
                            interactionTick++
                            runCatching { unlockFocusRequester.requestFocus() }
                            true
                        } else {
                            if (tvScrubActive) {
                                commitTvScrubNow()
                            }
                            if (isTvDevice && !latestIsFullscreen && !latestSettingsOpen) {
                                // Never swallow Down in TV inline preview so remote smoothly reaches Fullscreen & Episodes below!
                                false
                            } else if (!effectiveControlsVisible && !latestSettingsOpen) {
                                requestSeekBarFocusOnOpen = true
                                controlsVisible = true
                                interactionTick++
                                true
                            } else {
                                interactionTick++
                                false
                            }
                        }
                    }
                    keyEvent.key == Key.DirectionUp -> {
                        if (latestIsLocked) {
                            controlsVisible = true
                            interactionTick++
                            runCatching { unlockFocusRequester.requestFocus() }
                            true
                        } else {
                            if (tvScrubActive) {
                                commitTvScrubNow()
                            }
                            if (!effectiveControlsVisible && !latestSettingsOpen && latestIsFullscreen) {
                                controlsVisible = true
                                interactionTick++
                                true
                            } else {
                                interactionTick++
                                false
                            }
                        }
                    }
                    keyEvent.key == Key.DirectionLeft -> {
                        if (!latestIsLocked && !latestSettingsOpen &&
                            (tvScrubActive || (latestIsFullscreen && (!effectiveControlsVisible || (isTvDevice && playPauseFocused))))
                        ) {
                            requestSeekBarFocusOnOpen = true
                            stepTvScrub(forward = false, isRepeat = isRepeat)
                            true
                        } else {
                            interactionTick++
                            false
                        }
                    }
                    keyEvent.key == Key.DirectionRight -> {
                        if (!latestIsLocked && !latestSettingsOpen &&
                            (tvScrubActive || (latestIsFullscreen && (!effectiveControlsVisible || (isTvDevice && playPauseFocused))))
                        ) {
                            requestSeekBarFocusOnOpen = true
                            stepTvScrub(forward = true, isRepeat = isRepeat)
                            true
                        } else {
                            interactionTick++
                            false
                        }
                    }
                    else -> false
                }
            }
            .focusable()
            .onSizeChanged {
                containerWidthPx = it.width.coerceAtLeast(1)
                containerHeightPx = it.height.coerceAtLeast(1)
            }
            // Unified conflict-free gesture engine:
            // Left vertical swipe = Brightness • Right vertical swipe = Sound • Horizontal swipe = Seek
            // Single tap = Toggle controls • Double tap = -10s / Play-Pause / +10s • Hold = 2.0x Speed
            .pointerInput(Unit) {
                coroutineScope {
                    var lastTapTimeMs = 0L
                    var lastTapX = 0f
                    var pendingSingleTapJob: Job? = null

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val pointerId = down.id
                        val startPos = down.position
                        val slopPx = (viewConfiguration.touchSlop * 0.5f).coerceIn(10f, 18f)

                        var dragMode = ActiveDragMode.NONE
                        var baseBrightness = 0.5f
                        var baseVolume = 0.5f
                        var lastAppliedVolStep = -1
                        var wasBoosted = false

                        val boostJob = launch {
                            delay(420L)
                            if (dragMode == ActiveDragMode.NONE && !latestIsLocked && !latestSettingsOpen) {
                                wasBoosted = true
                                isSpeedBoostHolding = true
                                latestOnTempSpeedBoost(true)
                            }
                        }

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                    break
                                }

                                val dx = change.position.x - startPos.x
                                val dy = change.position.y - startPos.y

                                if (dragMode == ActiveDragMode.NONE) {
                                    if (abs(dx) > slopPx || abs(dy) > slopPx) {
                                        boostJob.cancel()
                                        if (wasBoosted) {
                                            wasBoosted = false
                                            isSpeedBoostHolding = false
                                            latestOnTempSpeedBoost(false)
                                        }
                                        pendingSingleTapJob?.cancel()
                                        pendingSingleTapJob = null

                                        if (!latestIsLocked && !latestSettingsOpen) {
                                            if (abs(dy) >= abs(dx) * 0.85f) {
                                                isDraggingVerticalHud = true
                                                val isLeftHalf = startPos.x < containerWidthPx * 0.5f
                                                if (isLeftHalf) {
                                                    baseBrightness = if (isTvDevice) brightnessLevel else readInitialBrightness(context, activity)
                                                    brightnessLevel = baseBrightness
                                                    activeHudType = GestureHudType.BRIGHTNESS
                                                    dragMode = ActiveDragMode.BRIGHTNESS
                                                } else {
                                                    val curSys = readNormalizedVolume(audioManager)
                                                    baseVolume = if (curSys >= 0.98f && volumeLevel > 1f) volumeLevel else curSys
                                                    volumeLevel = baseVolume
                                                    lastAppliedVolStep = runCatching {
                                                        audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
                                                    }.getOrDefault(-1)
                                                    activeHudType = GestureHudType.VOLUME
                                                    dragMode = ActiveDragMode.VOLUME
                                                }
                                            } else if (latestDurationMs > 0L) {
                                                gestureSeekStartMs = latestPositionMs
                                                gestureSeekTargetMs = latestPositionMs
                                                gestureSeekActive = true
                                                dragMode = ActiveDragMode.HORIZONTAL_SEEK
                                            }
                                        }
                                    }
                                }

                                when (dragMode) {
                                    ActiveDragMode.BRIGHTNESS -> {
                                        change.consume()
                                        val sensitivityPx = (containerHeightPx * 0.55f).coerceIn(110f, 340f)
                                        val next = (baseBrightness - (dy / sensitivityPx)).coerceIn(0.01f, 1f)
                                        applyCombinedBrightness(next)
                                        activeHudType = GestureHudType.BRIGHTNESS
                                    }
                                    ActiveDragMode.VOLUME -> {
                                        change.consume()
                                        val sensitivityPx = (containerHeightPx * 0.48f).coerceIn(100f, 310f)
                                        val next = (baseVolume - (dy / sensitivityPx) * 1.35f).coerceIn(0f, 2f)
                                        volumeLevel = next
                                        if (next > 0.02f) lastNonZeroVolume = next
                                        val sysNorm = next.coerceIn(0f, 1f)
                                        val maxVol = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                                        val targetStep = (sysNorm * maxVol).roundToInt().coerceIn(0, maxVol)
                                        if (targetStep != lastAppliedVolStep) {
                                            lastAppliedVolStep = targetStep
                                            runCatching {
                                                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                                            }
                                        }
                                        val targetBoost = boostLevelFromCombinedVolume(next)
                                        if (targetBoost != latestAudioBoostLevel) {
                                            latestOnSelectAudioBoost(targetBoost)
                                        }
                                        activeHudType = GestureHudType.VOLUME
                                    }
                                    ActiveDragMode.HORIZONTAL_SEEK -> {
                                        change.consume()
                                        val spanMs = minOf(latestDurationMs.coerceAtLeast(60_000L), 120_000L)
                                        val fracDelta = dx / containerWidthPx.toFloat().coerceAtLeast(1f)
                                        val nextMs = (gestureSeekStartMs + (fracDelta * spanMs).toLong())
                                            .coerceIn(0L, latestDurationMs.coerceAtLeast(0L))
                                        gestureSeekTargetMs = nextMs
                                    }
                                    ActiveDragMode.NONE -> Unit
                                }
                            }
                        } finally {
                            boostJob.cancel()
                            if (wasBoosted) {
                                isSpeedBoostHolding = false
                                latestOnTempSpeedBoost(false)
                            }
                            if (isDraggingVerticalHud) {
                                isDraggingVerticalHud = false
                                hudHideTick++
                            }
                            if (gestureSeekActive && dragMode != ActiveDragMode.HORIZONTAL_SEEK) {
                                gestureSeekActive = false
                            }
                        }

                        if (wasBoosted) {
                            return@awaitEachGesture
                        }

                        when (dragMode) {
                            ActiveDragMode.BRIGHTNESS, ActiveDragMode.VOLUME -> {
                                isDraggingVerticalHud = false
                                hudHideTick++
                            }
                            ActiveDragMode.HORIZONTAL_SEEK -> {
                                val target = gestureSeekTargetMs
                                gestureSeekActive = false
                                latestOnSeekTo(target)
                                interactionTick++
                            }
                            ActiveDragMode.NONE -> {
                                if (latestSettingsOpen) {
                                    settingsDrawerOpen = false
                                    return@awaitEachGesture
                                }
                                val now = System.currentTimeMillis()
                                val isDoubleTap = (now - lastTapTimeMs) <= 250L &&
                                    abs(startPos.x - lastTapX) < containerWidthPx * 0.35f
                                if (isDoubleTap) {
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = null
                                    lastTapTimeMs = now
                                    lastTapX = startPos.x

                                    if (latestIsLocked) {
                                        controlsVisible = true
                                        interactionTick++
                                    } else {
                                        val fraction = startPos.x / containerWidthPx.toFloat().coerceAtLeast(1f)
                                        when {
                                            fraction < 0.35f -> {
                                                val canRewind = latestPositionMs > 500L
                                                latestOnSeekBy(-10_000L)
                                                if (canRewind) {
                                                    if (doubleTapVisible && !doubleTapForward) {
                                                        doubleTapAccumSec += 10
                                                    } else {
                                                        doubleTapForward = false
                                                        doubleTapAccumSec = 10
                                                    }
                                                    doubleTapVisible = true
                                                    doubleTapTick++
                                                }
                                            }
                                            fraction > 0.65f -> {
                                                val dur = latestDurationMs
                                                val canAdvance = dur <= 0L || latestPositionMs < (dur - 500L)
                                                latestOnSeekBy(10_000L)
                                                if (canAdvance) {
                                                    if (doubleTapVisible && doubleTapForward) {
                                                        doubleTapAccumSec += 10
                                                    } else {
                                                        doubleTapForward = true
                                                        doubleTapAccumSec = 10
                                                    }
                                                    doubleTapVisible = true
                                                    doubleTapTick++
                                                }
                                            }
                                            else -> {
                                                latestOnTogglePlayPause()
                                                controlsVisible = true
                                                interactionTick++
                                            }
                                        }
                                    }
                                } else {
                                    lastTapTimeMs = now
                                    lastTapX = startPos.x
                                    pendingSingleTapJob?.cancel()
                                    pendingSingleTapJob = launch {
                                        delay(275L)
                                        controlsVisible = !controlsVisible
                                        interactionTick++
                                    }
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // Center Horizontal Gesture Seek / Scrubbing / TV Fast-Forward Preview Card
        GestureSeekPreviewHud(
            visible = tvScrubActive || gestureSeekActive || isScrubbing,
            targetPositionMs = when {
                tvScrubActive -> tvScrubTargetMs
                gestureSeekActive -> gestureSeekTargetMs
                else -> scrubPositionMs
            },
            durationMs = safeDuration,
            deltaMs = when {
                tvScrubActive -> tvScrubTargetMs - tvScrubStartMs
                gestureSeekActive -> gestureSeekTargetMs - gestureSeekStartMs
                else -> 0L
            },
            stepBadgeText = if (tvScrubActive && tvScrubStreak >= 2) {
                formatTvStepBadge(tvScrubLastStepMs, tvScrubDirection)
            } else {
                null
            },
            hintText = if (tvScrubActive && isTvDevice) {
                "Hold ◀/▶ to speed up • OK to jump • Back to cancel"
            } else {
                null
            },
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = if (isFullscreen) 48.dp else 20.dp)
        )

        // Top-Center 2x Speed Boost Hold Pill
        SpeedBoostHoldPill(
            visible = isSpeedBoostHolding,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (isFullscreen) 22.dp else 12.dp)
        )

        // Double-Tap Side Seek Arc Feedback (-10s / +10s)
        DoubleTapSeekOverlay(
            visible = doubleTapVisible && !doubleTapForward,
            isForward = false,
            accumulatedSeconds = doubleTapAccumSec,
            isFullscreen = isFullscreen,
            modifier = Modifier.align(Alignment.CenterStart)
        )
        DoubleTapSeekOverlay(
            visible = doubleTapVisible && doubleTapForward,
            isForward = true,
            accumulatedSeconds = doubleTapAccumSec,
            isFullscreen = isFullscreen,
            modifier = Modifier.align(Alignment.CenterEnd)
        )

        // Status Toast Pill (Display Mode / Sleep Timer / Lock Feedback)
        AnimatedVisibility(
            visible = statusToastText != null && !tvScrubActive && !gestureSeekActive && !isScrubbing && !isSpeedBoostHolding,
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (isFullscreen) 64.dp else 44.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xE6000000),
                modifier = Modifier.border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            ) {
                Text(
                    text = statusToastText.orEmpty(),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // Stats for Nerds: live technical diagnostics overlay (stays visible when HUD auto-hides)
        if (showDiagnostics && !isLocked && !settingsDrawerOpen) {
            val diagBufferSec = diagnostics.bufferMs.coerceAtLeast(0L) / 1000f
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                    .padding(
                        start = if (isFullscreen && isTvDevice) 18.dp else 12.dp,
                        top = if (isFullscreen) 64.dp else 46.dp
                    )
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.74f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("player_diagnostics_overlay"),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "STATS FOR NERDS",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 9.5.sp,
                        letterSpacing = 1.sp
                    ),
                    color = CinemaGold
                )
                val framePrefix = if (diagnostics.frameRate.isNotBlank()) " • ${diagnostics.frameRate}" else ""
                Text(
                    text = "Video: ${diagnostics.resolution} • ${diagnostics.videoCodec}$framePrefix",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontFeatureSettings = "tnum"),
                    color = PureWhite
                )
                Text(
                    text = "Audio: ${diagnostics.audioCodec}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = PureWhite
                )
                Text(
                    text = "Engine: ${diagnostics.transport}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = Color.White.copy(alpha = 0.80f)
                )
                val bitratePrefix = if (diagnostics.bitrateKbps > 0) " • ${diagnostics.bitrateKbps} kbps" else ""
                Text(
                    text = "Buffer: ${String.format(java.util.Locale.US, "%.1fs", diagBufferSec)}$bitratePrefix",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontFeatureSettings = "tnum"),
                    color = Color.White.copy(alpha = 0.80f)
                )
                Text(
                    text = "Frames: ${diagnostics.renderedFrames} rendered • ${diagnostics.droppedFrames} dropped • ${diagnostics.playbackSpeed}x",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontFeatureSettings = "tnum"),
                    color = if (diagnostics.droppedFrames > 30) CinemaRed else Color.White.copy(alpha = 0.80f)
                )
            }
        }

        // Screen Locked Minimal Unlock Button (Works in both Portrait & Fullscreen)
        AnimatedVisibility(
            visible = controlsVisible && isLocked,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(200)),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = if (isFullscreen) 26.dp else 14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xDF000000),
                onClick = {
                    isLocked = false
                    controlsVisible = true
                    statusToastText = "Controls Unlocked"
                    statusToastTick++
                    interactionTick++
                },
                modifier = Modifier
                    .focusRequester(unlockFocusRequester)
                    .border(0.85.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .tvFocusHighlight(CircleShape)
                    .testTag("player_unlock_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Unlock screen",
                        tint = PureWhite,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Unlock",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
            }
        }

        // Main Flagship Cinema Controls Overlay (Apple TV+ / Infuse / Netflix 2025 Style)
        AnimatedVisibility(
            visible = effectiveControlsVisible,
            enter = fadeIn(tween(if (isTvDevice) 115 else 160)),
            exit = fadeOut(tween(if (isTvDevice) 145 else 200)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f))
            ) {
                // 1. ULTRA-CLEAN MINIMAL TOP BAR (Zero Crowded Icons)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xD80A0D18),
                                    Color(0x660A0D18),
                                    Color.Transparent
                                )
                            )
                        )
                        .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                        .padding(
                            start = when {
                                isFullscreen && isTvDevice -> 16.dp
                                isFullscreen -> 10.dp
                                else -> 6.dp
                            },
                            end = when {
                                isFullscreen && isTvDevice -> 20.dp
                                isFullscreen -> 12.dp
                                else -> 10.dp
                            },
                            top = when {
                                isFullscreen && isTvDevice -> 10.dp
                                isFullscreen -> 8.dp
                                else -> 6.dp
                            },
                            bottom = 12.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Clean Back Button
                    IconButton(
                        onClick = {
                            interactionTick++
                            onBack()
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.34f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .tvFocusHighlight(CircleShape)
                            .testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = if (isFullscreen) "Exit fullscreen" else "Back",
                            tint = PureWhite,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    // Title + Subtle Quality Tag (Never cramped)
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isFullscreen && isTvDevice && tvTimeMovieInfoEnabled) {
                            // Compact single-line TV corner pill (clock • remaining • title) — auto-hides with controls
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier
                                    .widthIn(max = 640.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color(0xA60B0F1A))
                                    .border(0.65.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                                    .padding(horizontal = 12.dp, vertical = 5.5.dp)
                                    .testTag("tv_time_movie_info_chip")
                            ) {
                                Text(
                                    text = tvClockText.lowercase(Locale.getDefault()),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = Color.White,
                                    maxLines = 1
                                )
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = Color.White.copy(alpha = 0.45f)
                                )
                                Text(
                                    text = if (hasKnownDuration) formatRemainingDuration(remainingMs) else "LIVE",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = if (hasKnownDuration) CinemaGold else CinemaRed,
                                    maxLines = 1
                                )
                                if (title.isNotBlank()) {
                                    Text(
                                        text = "•",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = Color.White.copy(alpha = 0.45f)
                                    )
                                    Text(
                                        text = title,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        color = Color.White.copy(alpha = 0.96f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        val qualBadge = selectedStream.quality.trim()
                        if (qualBadge.isNotBlank() && isFullscreen) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.White.copy(alpha = 0.14f),
                                onClick = { openPlayerPanel(SmartPanelTab.QUALITY) },
                                modifier = Modifier.tvFocusHighlight(RoundedCornerShape(6.dp))
                            ) {
                                Text(
                                    text = qualBadge,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    ),
                                    color = PureWhite,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }

                        if (sleepRemainingSec > 0) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CinemaGold.copy(alpha = 0.18f),
                                onClick = { openPlayerPanel(SmartPanelTab.SPEED) },
                                modifier = Modifier
                                    .border(0.65.dp, CinemaGold.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                    .tvFocusHighlight(RoundedCornerShape(6.dp))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = CinedorIcons.Bedtime,
                                        contentDescription = "Sleep timer active",
                                        tint = CinemaGold,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = formatSleepTimer(sleepRemainingSec),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = CinemaGold
                                    )
                                }
                            }
                        }
                    }

                    // Unified Frosted Glass Action Capsule on Right (Sleek Apple TV+ / iOS Dock)
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.44f))
                            .border(0.65.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isFullscreen) {
                            if (isTvDevice) {
                                // Android TV D-Pad Brightness Stepper (- / Sun% / +)
                                TvInlineStepperCapsule(
                                    icon = brightnessIconFor(brightnessLevel),
                                    valueText = "${(brightnessLevel * 100f).roundToInt()}%",
                                    accentColor = CinemaGold,
                                    onDecrease = {
                                        interactionTick++
                                        applyCombinedBrightness(brightnessLevel - 0.10f)
                                        activeHudType = GestureHudType.BRIGHTNESS
                                        hudHideTick++
                                        statusToastText = "Brightness: ${(brightnessLevel * 100f).roundToInt()}%"
                                        statusToastTick++
                                    },
                                    onIncrease = {
                                        interactionTick++
                                        applyCombinedBrightness(brightnessLevel + 0.10f)
                                        activeHudType = GestureHudType.BRIGHTNESS
                                        hudHideTick++
                                        statusToastText = "Brightness: ${(brightnessLevel * 100f).roundToInt()}%"
                                        statusToastTick++
                                    },
                                    decreaseDesc = "Decrease brightness",
                                    increaseDesc = "Increase brightness",
                                    testTagPrefix = "player_tv_brightness"
                                )

                                // Android TV D-Pad Sound Stepper (- / Vol% / +, supports up to 200% Boost)
                                TvInlineStepperCapsule(
                                    icon = volumeIconFor(volumeLevel),
                                    valueText = "${(volumeLevel * 100f).roundToInt()}%",
                                    accentColor = if (volumeLevel > 1.02f) CinemaGold else PureWhite,
                                    onDecrease = {
                                        interactionTick++
                                        applyCombinedVolume(volumeLevel - 0.10f)
                                        activeHudType = GestureHudType.VOLUME
                                        hudHideTick++
                                        val pct = (volumeLevel * 100f).roundToInt()
                                        statusToastText = if (pct > 100) "Sound: $pct% Boost" else "Sound: $pct%"
                                        statusToastTick++
                                    },
                                    onIncrease = {
                                        interactionTick++
                                        applyCombinedVolume(volumeLevel + 0.10f)
                                        activeHudType = GestureHudType.VOLUME
                                        hudHideTick++
                                        val pct = (volumeLevel * 100f).roundToInt()
                                        statusToastText = if (pct > 100) "Sound: $pct% Boost" else "Sound: $pct%"
                                        statusToastTick++
                                    },
                                    decreaseDesc = "Decrease volume",
                                    increaseDesc = "Increase volume",
                                    testTagPrefix = "player_tv_volume"
                                )
                            } else {
                                GlassTopIconButton(
                                    icon = brightnessIconFor(brightnessLevel),
                                    contentDescription = "Adjust brightness",
                                    active = pinnedBrightnessSlider,
                                    onClick = {
                                        interactionTick++
                                        pinnedBrightnessSlider = !pinnedBrightnessSlider
                                        if (pinnedBrightnessSlider) {
                                            activeHudType = GestureHudType.BRIGHTNESS
                                            hudHideTick++
                                        } else if (activeHudType == GestureHudType.BRIGHTNESS) {
                                            activeHudType = null
                                        }
                                    },
                                    testTag = "player_brightness_button"
                                )
                            }

                            GlassTopIconButton(
                                icon = volumeIconFor(volumeLevel),
                                contentDescription = if (volumeLevel <= 0.01f) "Unmute" else "Mute",
                                active = volumeLevel <= 0.01f,
                                onClick = {
                                    interactionTick++
                                    val cur = readNormalizedVolume(audioManager)
                                    if (cur > 0.01f || volumeLevel > 0.01f) {
                                        lastNonZeroVolume = volumeLevel.coerceAtLeast(cur)
                                        applyCombinedVolume(0f)
                                    } else {
                                        val restore = lastNonZeroVolume.coerceIn(0.35f, 1.5f)
                                        applyCombinedVolume(restore)
                                    }
                                    activeHudType = GestureHudType.VOLUME
                                    hudHideTick++
                                },
                                testTag = "player_mute_button"
                            )
                        }

                        if (onEnterPip != null) {
                            GlassTopIconButton(
                                icon = CinedorIcons.PictureInPicture,
                                contentDescription = "Picture in Picture",
                                active = false,
                                onClick = {
                                    interactionTick++
                                    onEnterPip()
                                },
                                testTag = "player_pip_button"
                            )
                        }

                        GlassTopIconButton(
                            icon = CinedorIcons.LockOpen,
                            contentDescription = "Lock screen",
                            active = false,
                            onClick = {
                                isLocked = true
                                pinnedBrightnessSlider = false
                                controlsVisible = true
                                statusToastText = "Controls Locked"
                                statusToastTick++
                                interactionTick++
                            },
                            testTag = "player_lock_button"
                        )

                        GlassTopIconButton(
                            icon = CinedorIcons.Tune,
                            contentDescription = "Smart player settings",
                            active = playbackSpeed != 1.0f || sleepRemainingSec > 0,
                            onClick = { openPlayerPanel(SmartPanelTab.ALL) },
                            testTag = "player_settings_button"
                        )
                    }
                }

                // 2. SLEEK TRANSLUCENT CINEMA GLASS CENTER TRANSPORT (-10s • Play/Pause • +10s)
                if (!isBuffering || !isPlaying) {
                    val sideVisualSize = if (isFullscreen) 48.dp else 40.dp
                    val centerBtnSize = if (isFullscreen) 68.dp else 56.dp
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(if (isFullscreen) 52.dp else 26.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (isTvDevice) {
                                    stepTvScrub(forward = false, isRepeat = false, keyHeld = false)
                                } else {
                                    interactionTick++
                                    onSeekBy(-10_000L)
                                }
                            },
                            modifier = Modifier
                                .tvFocusHighlight(CircleShape)
                                .testTag("player_rewind_10")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(sideVisualSize)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.28f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = CinedorIcons.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = PureWhite.copy(alpha = 0.94f),
                                    modifier = Modifier.size(if (isFullscreen) 30.dp else 25.dp)
                                )
                            }
                        }

                        // Frosted Dark Cinema Glass Orb with luminous hairline specular border
                        Box(
                            modifier = Modifier
                                .size(centerBtnSize)
                                .focusRequester(playPauseFocusRequester)
                                .onFocusChanged { playPauseFocused = it.isFocused || it.hasFocus }
                                .clip(CircleShape)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color(0xCC181818),
                                            Color(0xE6050505)
                                        )
                                    )
                                )
                                .border(
                                    width = 1.dp,
                                    brush = Brush.verticalGradient(
                                        listOf(
                                            Color.White.copy(alpha = 0.36f),
                                            Color.White.copy(alpha = 0.10f)
                                        )
                                    ),
                                    shape = CircleShape
                                )
                                .tvFocusHighlight(CircleShape)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (tvScrubActive) {
                                        commitTvScrubNow()
                                    } else {
                                        interactionTick++
                                        onTogglePlayPause()
                                    }
                                }
                                .testTag("player_center_play_pause"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) CinedorIcons.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = PureWhite,
                                modifier = Modifier.size(if (isFullscreen) 36.dp else 30.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (isTvDevice) {
                                    stepTvScrub(forward = true, isRepeat = false, keyHeld = false)
                                } else {
                                    interactionTick++
                                    onSeekBy(10_000L)
                                }
                            },
                            modifier = Modifier
                                .then(
                                    if (!isFullscreen) {
                                        Modifier.safeDirectionalFocus(down = fullscreenFocusRequester)
                                    } else {
                                        Modifier
                                    }
                                )
                                .tvFocusHighlight(CircleShape)
                                .testTag("player_forward_10")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(sideVisualSize)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.28f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = CinedorIcons.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = PureWhite.copy(alpha = 0.94f),
                                    modifier = Modifier.size(if (isFullscreen) 30.dp else 25.dp)
                                )
                            }
                        }
                    }
                }

                // 3. ULTRA-CLEAN CINEMA BOTTOM DECK (No Redundant Play Icon • Refined Scrubber • Crisp Chips)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.50f),
                                    Color.Black.copy(alpha = 0.90f)
                                )
                            )
                        )
                        .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                        .then(if (isFullscreen && isTvDevice) Modifier.navigationBarsPadding() else Modifier)
                        .padding(
                            start = when {
                                isFullscreen && isTvDevice -> 32.dp
                                isFullscreen -> 20.dp
                                else -> 14.dp
                            },
                            end = when {
                                isFullscreen && isTvDevice -> 32.dp
                                isFullscreen -> 20.dp
                                else -> 10.dp
                            },
                            top = 12.dp,
                            bottom = when {
                                isFullscreen && isTvDevice -> 28.dp
                                isFullscreen -> 14.dp
                                else -> 6.dp
                            }
                        )
                ) {
                    if (isFullscreen) {
                        // Fullscreen Row 1: Timestamp • Full-width Cinema Red Scrubber • Duration
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = formatPlayerTime(effectivePos),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = PureWhite
                            )
                            SleekVideoSeekBar(
                                positionMs = effectivePos,
                                bufferedMs = bufferedPositionMs,
                                durationMs = safeDuration,
                                isScrubbing = isScrubbing || tvScrubActive,
                                onScrubStart = { targetMs ->
                                    isScrubbing = true
                                    scrubPositionMs = targetMs
                                    interactionTick++
                                },
                                onScrubMove = { targetMs -> scrubPositionMs = targetMs },
                                onScrubEnd = { targetMs ->
                                    isScrubbing = false
                                    onSeekTo(targetMs)
                                    interactionTick++
                                },
                                onTvScrubStep = { forward, isRepeat ->
                                    stepTvScrub(forward = forward, isRepeat = isRepeat)
                                },
                                onTvScrubRelease = {
                                    tvScrubKeyHeld = false
                                },
                                onTvScrubConfirm = {
                                    if (tvScrubActive) {
                                        commitTvScrubNow()
                                    } else {
                                        interactionTick++
                                        onTogglePlayPause()
                                    }
                                },
                                focusRequester = seekBarFocusRequester,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                            )
                            Text(
                                text = when {
                                    !hasKnownDuration -> "LIVE"
                                    isTvDevice -> "-${formatPlayerTime(remainingMs)}"
                                    else -> formatPlayerTime(safeDuration)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (!hasKnownDuration) CinemaRed else Color.White.copy(alpha = 0.65f)
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Fullscreen Row 2: Sleek Centered Utility Pills (Speed • CC • বাংলা • Next Ep • Fit • Exit FS)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GlassTopPillButton(
                                    icon = CinedorIcons.Speed,
                                    label = if (playbackSpeed == 1.0f) "1.0x" else "${playbackSpeed}x",
                                    active = playbackSpeed != 1.0f,
                                    onClick = { openPlayerPanel(SmartPanelTab.SPEED) },
                                    testTag = "player_speed_button"
                                )
                                val isYouTubeStream = selectedStream.format.equals("YOUTUBE", ignoreCase = true)
                                if (!isYouTubeStream) {
                                    if (hasMultipleAudioChoices) {
                                        val activeAudio = audioTracks.firstOrNull { it.isSelected }?.label
                                            ?: activeDubLabel.ifBlank { "Audio" }
                                        GlassTopPillButton(
                                            icon = CinedorIcons.VolumeUp,
                                            label = activeAudio.take(10),
                                            active = true,
                                            onClick = { openPlayerPanel(SmartPanelTab.AUDIO) },
                                            testTag = "player_audio_track_button"
                                        )
                                    }
                                    GlassTopPillButton(
                                        icon = CinedorIcons.ClosedCaption,
                                        label = if (isTranslatingBangla) "বাংলা…" else "Subtitles",
                                        active = selectedCaption != null || isTranslatingBangla,
                                        onClick = { openPlayerPanel(SmartPanelTab.SUBTITLES) },
                                        testTag = "player_caption_button"
                                    )
                                    GlassTopPillButton(
                                        icon = CinedorIcons.Translate,
                                        label = if (isTranslatingBangla) "বাংলা…" else "→ বাংলা",
                                        active = BanglaSubtitleEngine.isVerifiedAutoBanglaTrack(
                                            selectedCaption ?: CaptionTrack("", "", "", "")
                                        ) || streamDialogueTranslateEnabled,
                                        onClick = {
                                            interactionTick++
                                            onTranslateMovieToBangla()
                                        },
                                        testTag = "player_translate_bangla_button"
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (hasNextEpisode) {
                                    Surface(
                                        shape = CircleShape,
                                        color = PureWhite,
                                        onClick = {
                                            interactionTick++
                                            onNextEpisode()
                                        },
                                        modifier = Modifier
                                            .tvFocusHighlight(CircleShape, CinemaRed)
                                            .testTag("player_next_episode_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = "Next Ep",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                color = OnPureWhite
                                            )
                                            Icon(
                                                imageVector = CinedorIcons.SkipNext,
                                                contentDescription = "Next episode",
                                                tint = OnPureWhite,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }

                                if (isTvDevice && currentPositionMs >= 15_000L) {
                                    GlassTopPillButton(
                                        icon = Icons.Rounded.Refresh,
                                        label = "Start Over",
                                        active = false,
                                        onClick = {
                                            interactionTick++
                                            onSeekTo(0L)
                                            statusToastText = "Started from 00:00"
                                            statusToastTick++
                                        },
                                        testTag = "player_start_over_button"
                                    )
                                }

                                if (isTvDevice) {
                                    // Android TV: Zoom Out (-) • Aspect/Zoom Mode • Zoom In (+) Capsule
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.44f))
                                            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                            .padding(horizontal = 3.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.White.copy(alpha = 0.10f),
                                            onClick = {
                                                interactionTick++
                                                val nextMode = resizeOption.stepZoom(zoomIn = false)
                                                statusToastText = "Zoom: ${nextMode.label}"
                                                statusToastTick++
                                                onSelectResize(nextMode)
                                            },
                                            modifier = Modifier
                                                .size(28.dp)
                                                .tvFocusHighlight(CircleShape, PureWhite)
                                                .testTag("player_zoom_out_button")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "−",
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 15.sp
                                                    ),
                                                    color = PureWhite
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = if (resizeOption != VideoResizeOption.FIT) PureWhite.copy(alpha = 0.22f) else Color.Transparent,
                                            onClick = {
                                                interactionTick++
                                                val nextIdx = (resizeOption.ordinal + 1) % VideoResizeOption.entries.size
                                                val nextMode = VideoResizeOption.entries[nextIdx]
                                                statusToastText = "Display: ${nextMode.label}"
                                                statusToastTick++
                                                onSelectResize(nextMode)
                                            },
                                            modifier = Modifier
                                                .tvFocusHighlight(CircleShape, PureWhite)
                                                .testTag("player_resize_button")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = CinedorIcons.AspectRatio,
                                                    contentDescription = "Cycle display zoom mode",
                                                    tint = PureWhite,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Text(
                                                    text = resizeOption.label,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.sp
                                                    ),
                                                    color = PureWhite,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = Color.White.copy(alpha = 0.10f),
                                            onClick = {
                                                interactionTick++
                                                val nextMode = resizeOption.stepZoom(zoomIn = true)
                                                statusToastText = "Zoom: ${nextMode.label}"
                                                statusToastTick++
                                                onSelectResize(nextMode)
                                            },
                                            modifier = Modifier
                                                .size(28.dp)
                                                .tvFocusHighlight(CircleShape, CinemaRed)
                                                .testTag("player_zoom_in_button")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "+",
                                                    style = MaterialTheme.typography.titleSmall.copy(
                                                        fontWeight = FontWeight.ExtraBold,
                                                        fontSize = 15.sp
                                                    ),
                                                    color = PureWhite
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    // Mobile: original clean Fit / Fill / Stretch pill
                                    val mobileResizeModes = remember {
                                        listOf(VideoResizeOption.FIT, VideoResizeOption.ZOOM, VideoResizeOption.FILL)
                                    }
                                    GlassTopPillButton(
                                        icon = CinedorIcons.AspectRatio,
                                        label = resizeOption.label,
                                        active = resizeOption != VideoResizeOption.FIT,
                                        onClick = {
                                            interactionTick++
                                            val curIdx = mobileResizeModes.indexOf(resizeOption).takeIf { it >= 0 } ?: 0
                                            val nextMode = mobileResizeModes[(curIdx + 1) % mobileResizeModes.size]
                                            statusToastText = "Display: ${nextMode.label}"
                                            statusToastTick++
                                            onSelectResize(nextMode)
                                        },
                                        testTag = "player_resize_button"
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        interactionTick++
                                        pinnedBrightnessSlider = false
                                        onToggleFullscreen()
                                    },
                                    modifier = Modifier
                                        .tvFocusHighlight(CircleShape)
                                        .testTag("player_fullscreen_button")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.42f))
                                            .border(0.65.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = CinedorIcons.FullscreenExit,
                                            contentDescription = "Exit fullscreen",
                                            tint = PureWhite,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        // Portrait Row 1: Crisp Timestamps (left) + Quick CC / Fit / Fullscreen (right)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = formatPlayerTime(effectivePos),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = PureWhite,
                                    maxLines = 1
                                )
                                Text(
                                    text = "/ ${formatPlayerTime(safeDuration)}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = Color.White.copy(alpha = 0.60f),
                                    maxLines = 1
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (!selectedStream.format.equals("YOUTUBE", ignoreCase = true)) {
                                    if (hasMultipleAudioChoices) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color.White.copy(alpha = 0.16f),
                                            onClick = { openPlayerPanel(SmartPanelTab.AUDIO) },
                                            modifier = Modifier
                                                .tvFocusHighlight(RoundedCornerShape(6.dp))
                                                .testTag("player_audio_track_button")
                                        ) {
                                            Text(
                                                text = "AUDIO",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 10.sp
                                                ),
                                                color = PureWhite,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (selectedCaption != null) PureWhite else Color.White.copy(alpha = 0.14f),
                                        onClick = { openPlayerPanel(SmartPanelTab.SUBTITLES) },
                                        modifier = Modifier
                                            .tvFocusHighlight(RoundedCornerShape(6.dp))
                                            .testTag("player_caption_button")
                                    ) {
                                        Text(
                                            text = if (isTranslatingBangla) "বাংলা…" else "CC",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp
                                            ),
                                            color = if (selectedCaption != null) OnPureWhite else PureWhite,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        interactionTick++
                                        val nextMode = if (isTvDevice) {
                                            val nextIdx = (resizeOption.ordinal + 1) % VideoResizeOption.entries.size
                                            VideoResizeOption.entries[nextIdx]
                                        } else {
                                            val mobileModes = listOf(VideoResizeOption.FIT, VideoResizeOption.ZOOM, VideoResizeOption.FILL)
                                            val curIdx = mobileModes.indexOf(resizeOption).takeIf { it >= 0 } ?: 0
                                            mobileModes[(curIdx + 1) % mobileModes.size]
                                        }
                                        statusToastText = "Display: ${nextMode.label}"
                                        statusToastTick++
                                        onSelectResize(nextMode)
                                    },
                                    modifier = Modifier
                                        .safeDirectionalFocus(
                                            right = fullscreenFocusRequester,
                                            down = seekBarFocusRequester
                                        )
                                        .tvFocusHighlight(CircleShape)
                                        .testTag("player_resize_button")
                                ) {
                                    Icon(
                                        imageVector = CinedorIcons.AspectRatio,
                                        contentDescription = "Change aspect ratio",
                                        tint = PureWhite,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        interactionTick++
                                        pinnedBrightnessSlider = false
                                        onToggleFullscreen()
                                    },
                                    modifier = Modifier
                                        .focusRequester(fullscreenFocusRequester)
                                        .safeDirectionalFocus(
                                            up = playPauseFocusRequester,
                                            down = seekBarFocusRequester
                                        )
                                        .tvFocusHighlight(CircleShape, CinemaRed)
                                        .testTag("player_fullscreen_button")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.42f))
                                            .border(0.75.dp, Color.White.copy(alpha = 0.22f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = CinedorIcons.Fullscreen,
                                            contentDescription = "Enter fullscreen",
                                            tint = PureWhite,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Portrait Row 2: Edge-to-Edge Ultra-Slim Cinema Red Scrubber
                        SleekVideoSeekBar(
                            positionMs = effectivePos,
                            bufferedMs = bufferedPositionMs,
                            durationMs = safeDuration,
                            isScrubbing = isScrubbing || tvScrubActive,
                            onScrubStart = { targetMs ->
                                isScrubbing = true
                                scrubPositionMs = targetMs
                                interactionTick++
                            },
                            onScrubMove = { targetMs -> scrubPositionMs = targetMs },
                            onScrubEnd = { targetMs ->
                                isScrubbing = false
                                onSeekTo(targetMs)
                                interactionTick++
                            },
                            onTvScrubStep = { forward, isRepeat ->
                                stepTvScrub(forward = forward, isRepeat = isRepeat)
                            },
                            onTvScrubRelease = {
                                tvScrubKeyHeld = false
                            },
                            onTvScrubConfirm = {
                                if (tvScrubActive) {
                                    commitTvScrubNow()
                                } else {
                                    interactionTick++
                                    onTogglePlayPause()
                                }
                            },
                            focusRequester = seekBarFocusRequester,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp)
                        )
                    }
                }
            }
        }

        // Modern Vertical Edge Brightness Slider (Left Edge — shown ONLY while swiping brightness or tapping Sun icon)
        val showBrightnessVerticalHud = !settingsDrawerOpen && !isLocked && (
            activeHudType == GestureHudType.BRIGHTNESS ||
                pinnedBrightnessSlider
            )
        VerticalEdgeMeterHud(
            visible = showBrightnessVerticalHud,
            type = GestureHudType.BRIGHTNESS,
            level = brightnessLevel,
            isFullscreen = isFullscreen,
            onLevelChange = { next ->
                isDraggingVerticalHud = true
                applyCombinedBrightness(next)
                activeHudType = GestureHudType.BRIGHTNESS
                interactionTick++
            },
            onInteractionFinished = {
                isDraggingVerticalHud = false
                pinnedBrightnessSlider = false
                hudHideTick++
            },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                .padding(
                    start = if (isFullscreen) 18.dp else 10.dp,
                    bottom = if (isFullscreen) 44.dp else 0.dp
                )
        )

        // Modern Vertical Edge Volume Slider (Right Edge — shown ONLY while swiping sound or tapping Mute/Volume)
        val showVolumeVerticalHud = !settingsDrawerOpen && !isLocked && (
            activeHudType == GestureHudType.VOLUME
            )
        VerticalEdgeMeterHud(
            visible = showVolumeVerticalHud,
            type = GestureHudType.VOLUME,
            level = volumeLevel,
            isFullscreen = isFullscreen,
            onLevelChange = { next ->
                isDraggingVerticalHud = true
                applyCombinedVolume(next)
                activeHudType = GestureHudType.VOLUME
                interactionTick++
            },
            onInteractionFinished = {
                isDraggingVerticalHud = false
                hudHideTick++
            },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .then(if (isFullscreen) Modifier.displayCutoutPadding() else Modifier)
                .padding(
                    end = if (isFullscreen) 18.dp else 10.dp,
                    bottom = if (isFullscreen) 44.dp else 0.dp
                )
        )

        // Skip Intro & floating Resumed/Start Over pills removed for a clean, unobstructed cinema frame.

        // Title & Time info now lives strictly inside the top controls bar so it auto-hides cleanly
        // after tapping/clicking instead of staying permanently pinned over the video.

        // In-Player Smart Settings Drawer (Brightness, Sound, Speed, Quality, CC, Style, Fit, Sleep Timer)
        SmartPlayerSettingsDrawer(
            visible = settingsDrawerOpen && !isLocked,
            activeTab = settingsDrawerTab,
            onSelectTab = { nextTab ->
                settingsDrawerTab = nextTab
                interactionTick++
            },
            isFullscreen = isFullscreen,
            brightnessLevel = brightnessLevel,
            volumeLevel = volumeLevel,
            playbackSpeed = playbackSpeed,
            resizeOption = resizeOption,
            sleepTimerMinutes = sleepTimerMinutes,
            sleepRemainingSec = sleepRemainingSec,
            streams = streams,
            selectedStream = selectedStream,
            audioTracks = audioTracks,
            onSelectAudioTrack = { track ->
                onSelectAudioTrack(track)
                statusToastText = "Audio: ${track.label}"
                statusToastTick++
            },
            dubOptions = dubOptions,
            currentDubLabel = activeDubLabel,
            onSelectDub = { dub ->
                onSelectDub(dub)
                settingsDrawerOpen = false
                interactionTick++
                statusToastText = "Audio: ${dub.label}"
                statusToastTick++
            },
            captions = captions,
            selectedCaption = selectedCaption,
            onBrightnessChange = { next ->
                applyCombinedBrightness(next)
            },
            onVolumeChange = { next ->
                applyCombinedVolume(next)
            },
            onSelectSpeed = { spd ->
                onSelectSpeed(spd)
                statusToastText = "Speed: ${spd}x"
                statusToastTick++
            },
            onSelectResize = { mode ->
                onSelectResize(mode)
                statusToastText = "Display: ${mode.label}"
                statusToastTick++
            },
            onSelectSleepTimer = { mins ->
                onSelectSleepTimer(mins)
                statusToastText = if (mins == 0) "Sleep Timer: Off" else "Sleep Timer: ${mins}m"
                statusToastTick++
            },
            onSelectStream = onSelectStream,
            onSelectCaption = onSelectCaption,
            onOpenAddSubtitle = onOpenAddSubtitle,
            onTranslateCaptionToBangla = onTranslateCaptionToBangla,
            isTranslatingBangla = isTranslatingBangla,
            streamDialogueTranslateEnabled = streamDialogueTranslateEnabled,
            onToggleStreamDialogueTranslate = onToggleStreamDialogueTranslate,
            onTranslateMovieToBangla = onTranslateMovieToBangla,
            subtitleScale = subtitleScale,
            subtitleColorKey = subtitleColorKey,
            subtitlePillBg = subtitlePillBg,
            subtitleFontKey = subtitleFontKey,
            subtitlePositionY = subtitlePositionY,
            subtitlePositionX = subtitlePositionX,
            onSelectSubtitlePosition = { nextY, nextX ->
                onSelectSubtitlePosition(nextY, nextX)
                val pctY = kotlin.math.round(nextY.coerceIn(0f, 0.85f) * 100f).toInt()
                statusToastText = "Subtitle Position: $pctY%"
                statusToastTick++
            },
            onSelectSubtitleScale = { nextScale ->
                val clamped = nextScale.coerceIn(0.50f, 3.00f)
                onSelectSubtitleScale(clamped)
                statusToastText = "Subtitle Size: ${kotlin.math.round(clamped * 100f).toInt()}%"
                statusToastTick++
            },
            onSelectSubtitleColor = { nextColor ->
                onSelectSubtitleColor(nextColor)
                statusToastText = "Subtitle Color: $nextColor"
                statusToastTick++
            },
            onToggleSubtitleBg = { nextBg ->
                onToggleSubtitleBg(nextBg)
                statusToastText = if (nextBg) "Subtitle Box: On" else "Subtitle Box: Off"
                statusToastTick++
            },
            onSelectSubtitleFont = { nextFont ->
                onSelectSubtitleFont(nextFont)
                statusToastText = "Subtitle Font: ${SubtitleStyleOptions.fontForKey(nextFont).label}"
                statusToastTick++
            },
            subtitleOffsetMs = subtitleOffsetMs,
            onAdjustSubtitleOffset = { deltaMs ->
                val nextMs = if (deltaMs == 0L) 0L else (subtitleOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
                onAdjustSubtitleOffset(deltaMs)
                val secLabel = String.format(java.util.Locale.US, "%+.1fs", nextMs / 1000f)
                statusToastText = if (nextMs == 0L) "Subtitle Sync: 0.0s" else "Subtitle Sync: $secLabel"
                statusToastTick++
            },
            backgroundAudioEnabled = backgroundAudioEnabled,
            onToggleBackgroundAudio = { enabled ->
                onToggleBackgroundAudio(enabled)
                statusToastText = if (enabled) "Background Audio: ON" else "Background Audio: OFF"
                statusToastTick++
            },
            tvTimeMovieInfoEnabled = tvTimeMovieInfoEnabled,
            onToggleTvTimeMovieInfo = { enabled ->
                tvTimeMovieInfoEnabled = enabled
                statusToastText = if (enabled) "Time & Movie Info: ON" else "Time & Movie Info: OFF"
                statusToastTick++
            },
            diagnosticsVisible = showDiagnostics,
            onToggleDiagnostics = { enabled ->
                showDiagnostics = enabled
                settingsDrawerOpen = false
                interactionTick++
                statusToastText = if (enabled) "Stats for Nerds: ON" else "Stats for Nerds: OFF"
                statusToastTick++
            },
            audioBoostLevel = audioBoostLevel,
            onSelectAudioBoost = { lvl ->
                onSelectAudioBoost(lvl)
                statusToastText = if (lvl == AudioBoostLevel.OFF) "Audio Boost: Off" else "Audio Boost: ${lvl.label}"
                statusToastTick++
            },
            dolbyAudioProfile = dolbyAudioProfile,
            onSelectDolbyProfile = { prof ->
                val wasOff = dolbyAudioProfile == DolbyAudioProfile.OFF
                onSelectDolbyProfile(prof)
                statusToastText = when {
                    prof == DolbyAudioProfile.OFF && wasOff -> "Dolby Audio: ON"
                    prof == DolbyAudioProfile.OFF -> "Dolby Audio: OFF"
                    else -> "Dolby: ${prof.label}"
                }
                statusToastTick++
            },
            onDismiss = {
                settingsDrawerOpen = false
                interactionTick++
            }
        )
    }
}

@Composable
private fun TvInlineStepperCapsule(
    icon: ImageVector,
    valueText: String,
    accentColor: Color,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    decreaseDesc: String,
    increaseDesc: String,
    testTagPrefix: String
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .padding(horizontal = 3.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.45f),
            onClick = onDecrease,
            modifier = Modifier
                .size(28.dp)
                .tvFocusHighlight(CircleShape, CinemaRed)
                .testTag("${testTagPrefix}_minus")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "−",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    ),
                    color = PureWhite
                )
            }
        }
        Row(
            modifier = Modifier.padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = "$decreaseDesc / $increaseDesc",
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                color = accentColor,
                maxLines = 1
            )
        }
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.45f),
            onClick = onIncrease,
            modifier = Modifier
                .size(28.dp)
                .tvFocusHighlight(CircleShape, CinemaRed)
                .testTag("${testTagPrefix}_plus")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "+",
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    ),
                    color = PureWhite
                )
            }
        }
    }
}

@Composable
private fun GlassTopIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (active) PureWhite else Color.Transparent)
            .tvFocusHighlight(CircleShape)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) OnPureWhite else PureWhite,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun GlassTopPillButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = CircleShape,
        color = if (active) PureWhite else Color.Black.copy(alpha = 0.40f),
        onClick = onClick,
        modifier = Modifier
            .border(
                width = 0.75.dp,
                color = if (active) PureWhite else Color.White.copy(alpha = 0.14f),
                shape = CircleShape
            )
            .tvFocusHighlight(CircleShape)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) OnPureWhite else PureWhite,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                color = if (active) OnPureWhite else PureWhite,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SleekVideoSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    isScrubbing: Boolean,
    onScrubStart: (Long) -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    onTvScrubStep: ((forward: Boolean, isRepeat: Boolean) -> Unit)? = null,
    onTvScrubRelease: (() -> Unit)? = null,
    onTvScrubConfirm: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var isFocused by remember { mutableStateOf(false) }
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestOnScrubStart by rememberUpdatedState(onScrubStart)
    val latestOnScrubMove by rememberUpdatedState(onScrubMove)
    val latestOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val latestOnTvScrubStep by rememberUpdatedState(onTvScrubStep)
    val latestOnTvScrubRelease by rememberUpdatedState(onTvScrubRelease)
    val latestOnTvScrubConfirm by rememberUpdatedState(onTvScrubConfirm)

    val progressFraction = if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val bufferedFraction = if (durationMs > 0L) {
        (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { isFocused = it.isFocused }
            .tvFocusHighlight(RoundedCornerShape(8.dp), CinemaRed)
            .onPreviewKeyEvent { keyEvent ->
                if (!isFocused) return@onPreviewKeyEvent false
                if (keyEvent.type == KeyEventType.KeyUp) {
                    return@onPreviewKeyEvent when (keyEvent.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            latestOnTvScrubRelease?.invoke()
                            true
                        }
                        else -> false
                    }
                }
                if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val isRepeat = keyEvent.nativeKeyEvent.repeatCount > 0
                when (keyEvent.key) {
                    Key.DirectionLeft -> {
                        latestOnTvScrubStep?.invoke(false, isRepeat)
                        true
                    }
                    Key.DirectionRight -> {
                        latestOnTvScrubStep?.invoke(true, isRepeat)
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        latestOnTvScrubConfirm?.invoke()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val dur = latestDurationMs
                    if (dur <= 0L) return@awaitEachGesture
                    down.consume()
                    dragFraction = (down.position.x / widthPx).coerceIn(0f, 1f)
                    latestOnScrubStart((dragFraction * dur).toLong())
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed() || !change.pressed) {
                                break
                            }
                            change.consume()
                            dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                            latestOnScrubMove((dragFraction * latestDurationMs.coerceAtLeast(1L)).toLong())
                        }
                    } finally {
                        latestOnScrubEnd((dragFraction * latestDurationMs.coerceAtLeast(0L)).toLong())
                    }
                }
            }
            .testTag("player_video_seekbar"),
        contentAlignment = Alignment.Center
    ) {
        val activeHighlight = isScrubbing || isFocused
        val isTvSeekBar = LocalContext.current.isAndroidTvDevice()
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = if (isTvSeekBar || isFocused) 6.dp else 0.dp)
        ) {
            val centerY = size.height / 2f
            val trackHeight = if (activeHighlight) 5.5.dp.toPx() else 2.8.dp.toPx()
            val thumbRadius = if (activeHighlight) 8.dp.toPx() else 4.6.dp.toPx()
            val trackTop = centerY - trackHeight / 2f
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)

            // Unplayed track
            drawRoundRect(
                color = Color.White.copy(alpha = 0.22f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight),
                cornerRadius = corner
            )

            // Buffered track
            val bufWidth = (size.width * bufferedFraction).coerceIn(0f, size.width)
            if (bufWidth > 0f) {
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.42f),
                    topLeft = Offset(0f, trackTop),
                    size = Size(bufWidth, trackHeight),
                    cornerRadius = corner
                )
            }

            // Played track (Apple TV+ luxury luminous white)
            val playedWidth = (size.width * progressFraction).coerceIn(0f, size.width)
            if (playedWidth > 0f) {
                drawRoundRect(
                    color = PureWhite,
                    topLeft = Offset(0f, trackTop),
                    size = Size(playedWidth, trackHeight),
                    cornerRadius = corner
                )
            }

            // Minimal refined scrubber dot (Apple TV+ style)
            val thumbX = playedWidth.coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
            if (activeHighlight) {
                drawCircle(
                    color = PureWhite.copy(alpha = 0.28f),
                    radius = thumbRadius * 1.65f,
                    center = Offset(thumbX, centerY)
                )
            }
            drawCircle(
                color = Color.White,
                radius = thumbRadius,
                center = Offset(thumbX, centerY)
            )
        }
    }
}

private fun boostExtraFromLevel(level: AudioBoostLevel): Float = when (level) {
    AudioBoostLevel.OFF -> 0f
    AudioBoostLevel.MEDIUM -> 0.34f
    AudioBoostLevel.HIGH -> 0.67f
    AudioBoostLevel.MAX -> 1.0f
}

private fun boostLevelFromCombinedVolume(combined: Float): AudioBoostLevel = when {
    combined <= 1.05f -> AudioBoostLevel.OFF
    combined <= 1.40f -> AudioBoostLevel.MEDIUM
    combined <= 1.75f -> AudioBoostLevel.HIGH
    else -> AudioBoostLevel.MAX
}

@Volatile
private var cachedIsAndroidTvDevice: Boolean? = null

internal fun Context.isAndroidTvDevice(): Boolean {
    if (com.example.BuildConfig.APP_PLATFORM == "TV") return true
    cachedIsAndroidTvDevice?.let { return it }
    // Always detect real Android TV / TV Box hardware even if the Mobile/Universal APK is installed on TV
    val detected = runCatching {
        val uiModeMgr = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiModeMgr?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
        val pm = packageManager
        val hasLeanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val noTouch = !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        isTvMode || hasLeanback || noTouch
    }.getOrDefault(false)
    cachedIsAndroidTvDevice = detected
    return detected
}

@Volatile
private var cachedIsLowRamHardware: Boolean? = null

@Volatile
private var cachedIsBudgetRamHardware: Boolean? = null

/**
 * Cached low-RAM detector: catches Android Go / 1GB-2GB phones & budget TV boxes.
 */
internal fun Context.isLowRamHardware(): Boolean {
    cachedIsLowRamHardware?.let { return it }
    val detected = runCatching {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            ?: return@runCatching false
        if (am.isLowRamDevice) return@runCatching true
        val memInfo = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        memInfo.totalMem in 1L..(2_400L * 1024L * 1024L)
    }.getOrDefault(false)
    cachedIsLowRamHardware = detected
    return detected
}

/**
 * Cached 1GB / 2GB / 3GB / 4GB RAM detector for smooth GPU/memory tuning without visual compromises.
 */
internal fun Context.isBudgetRamHardware(): Boolean {
    cachedIsBudgetRamHardware?.let { return it }
    val detected = runCatching {
        if (isLowRamHardware()) return@runCatching true
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            ?: return@runCatching false
        val memInfo = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        memInfo.totalMem in 1L..(4_350L * 1024L * 1024L)
    }.getOrDefault(false)
    cachedIsBudgetRamHardware = detected
    return detected
}

/**
 * Adaptive poster grid column count so Android TV & wide screens show a crisp compact 7-column
 * cinema grid (~21 posters visible simultaneously on screen) without starving RAM on budget TV boxes.
 */
@Composable
internal fun rememberPosterGridColumns(isTvDevice: Boolean): Int {
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    return remember(screenWidthDp, isTvDevice) {
        when {
            isTvDevice && screenWidthDp >= 900 -> 7
            isTvDevice && screenWidthDp >= 720 -> 6
            isTvDevice -> 5
            screenWidthDp >= 1000 -> 6
            screenWidthDp >= 740 -> 5
            screenWidthDp >= 540 -> 4
            else -> 3
        }
    }
}

internal fun Modifier.tvFocusHighlight(
    shape: Shape = RoundedCornerShape(10.dp),
    focusBorderColor: Color = Color(0xFF00E5FF)
): Modifier {
    // Zero allocation fast-path on Mobile touch devices (eliminates composed + focus state overhead during scrolling)
    if (cachedIsAndroidTvDevice == false) return this
    return composed {
        val ctx = LocalContext.current
        if (!ctx.isAndroidTvDevice()) {
            this
        } else {
            // Read focus strictly inside drawWithContent so moving D-Pad focus triggers ZERO recompositions.
            val focusedState = remember { mutableStateOf(false) }
            val resolvedRim = if (focusBorderColor == CinemaRed || focusBorderColor == PureWhite) {
                Color(0xFF00E5FF)
            } else {
                focusBorderColor
            }
            val fillTint = resolvedRim.copy(alpha = 0.14f)
            this
                .onFocusChanged {
                    val nowFocused = it.isFocused || it.hasFocus
                    if (focusedState.value != nowFocused) {
                        focusedState.value = nowFocused
                    }
                }
                .drawWithContent {
                    drawContent()
                    if (focusedState.value) {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline = outline, color = fillTint)
                        drawOutline(
                            outline = outline,
                            color = resolvedRim,
                            style = Stroke(width = 2.4.dp.toPx())
                        )
                    }
                }
        }
    }
}

/**
 * Tactile Apple TV+ / iOS-grade micro-press spring + frosted luminous white specular ripple.
 * Replaces harsh red click shadows with crisp physical scale feedback and subtle glass shimmer.
 */
internal fun Modifier.cinemaClickable(
    shape: Shape = RoundedCornerShape(10.dp),
    pressedScale: Float = 0.965f,
    onClick: () -> Unit
): Modifier {
    // Zero-allocation fast path for TV, low-RAM, and Lite Mode: avoids composed{},
    // ripple shaders, animateFloatAsState, and per-card graphicsLayer GPU layers.
    if (pressedScale >= 0.999f) {
        return this
            .clip(shape)
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onClick
            )
    }
    return composed {
        val interactionSource = remember { MutableInteractionSource() }
        val isPressed by interactionSource.collectIsPressedAsState()
        val scale by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (isPressed) pressedScale else 1f,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = 0.75f,
                stiffness = 620f
            ),
            label = "cinema_press_scale"
        )
        this
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(
                    bounded = true,
                    color = PureWhite.copy(alpha = 0.24f)
                ),
                onClick = onClick
            )
    }
}
