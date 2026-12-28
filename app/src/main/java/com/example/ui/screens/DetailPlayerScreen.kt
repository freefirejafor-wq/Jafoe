package com.example.ui.screens

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadedMediaItem
import com.example.data.local.EpisodeWatchProgress
import com.example.data.local.buildDownloadId
import com.example.data.model.CaptionTrack
import com.example.data.model.CastMember
import com.example.data.model.DubOption
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.StaffDetail
import com.example.data.model.StreamOption
import com.example.data.remote.CinePulseJsonParser
import com.example.ui.components.AddSubtitleDialog
import com.example.ui.components.ApiErrorOrKeyCard
import com.example.ui.components.CinePulseVideoPlayer
import com.example.ui.components.CinedorPosterImage
import com.example.ui.components.PipPlaybackBridge
import com.example.ui.components.PosterCard
import com.example.ui.components.formatPlayerTime
import com.example.ui.components.isAndroidTvDevice
import com.example.ui.components.rememberPosterGridColumns
import com.example.ui.components.tvFocusHighlight
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.MidnightCanvasDeep
import com.example.ui.theme.MidnightGlowTop
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.viewmodel.DetailUiState
import com.example.ui.viewmodel.UiState
import kotlinx.coroutines.delay

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun DetailPlayerScreen(
    state: DetailUiState,
    isInWatchlist: Boolean,
    downloads: List<DownloadedMediaItem> = emptyList(),
    episodeProgress: Map<String, EpisodeWatchProgress> = emptyMap(),
    onSetEpisodeWatched: (Int, Int, Boolean) -> Unit = { _, _, _ -> },
    onSetSeasonWatched: (Int, Boolean) -> Unit = { _, _ -> },
    staffState: UiState<StaffDetail>? = null,
    subtitleScale: Float = 1.0f,
    onUpdateSubtitleScale: (Float) -> Unit = {},
    autoPlayNextEpisode: Boolean = true,
    isInPipMode: Boolean = false,
    onEnterPip: (() -> Unit)? = null,
    isMinimized: Boolean = false,
    isMiniPlaying: Boolean = true,
    miniBottomPadding: Dp = 88.dp,
    onMinimize: () -> Unit = {},
    onExpandFromMini: () -> Unit = {},
    onCloseMini: () -> Unit = {},
    onBack: () -> Unit,
    onToggleWatchlist: (MediaItem) -> Unit,
    onSelectEpisode: (season: Int, episode: Int) -> Unit,
    onSelectStream: (StreamOption) -> Unit,
    onSelectCaption: (CaptionTrack?) -> Unit,
    onAddSubtitleFile: (Uri, String, Boolean) -> Unit = { _, _, _ -> },
    onAddSubtitleUrl: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onAddSubtitleText: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onTranslateCaptionToBangla: (CaptionTrack) -> Unit = {},
    onTranslateToLanguage: (com.example.data.remote.SubtitleTargetLanguage) -> Unit = {},
    onTranslateMovieToBangla: () -> Unit = {},
    onSelectDub: (DubOption) -> Unit = {},
    onPostComment: (String) -> Unit = {},
    onDownloadStream: (StreamOption, Boolean) -> Unit = { _, _ -> },
    onDownloadSelectedEpisodes: (Set<Int>, String, Boolean) -> Unit = { _, _, _ -> },
    onDownloadAllEpisodes: () -> Unit = {},
    onPlayOffline: (DownloadedMediaItem) -> Unit = {},
    onViewDownloads: () -> Unit = {},
    onRetryStream: () -> Unit,
    onRetryDetail: () -> Unit,
    onOpenRelated: (MediaItem) -> Unit,
    onOpenStaff: (CastMember) -> Unit = {},
    onCloseStaff: () -> Unit = {},
    onProgressUpdate: (positionMs: Long, durationMs: Long, force: Boolean) -> Unit,
    onStreamExhausted: (StreamOption, Int?) -> Boolean
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val appName = stringResource(R.string.app_name)
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val gridColumns = rememberPosterGridColumns(isTvDevice)
    val activeItemKey = state.selectedItem?.id
    // On Android TV, open directly into 100% Fullscreen playback so the video immediately fills the TV;
    // pressing Back exits to the Detail + Episodes + Resources screen with the Fullscreen button auto-focused!
    var isFullscreen by rememberSaveable { mutableStateOf(isTvDevice) }
    var previousPlayerItemKey by remember { mutableStateOf(activeItemKey) }
    var preserveFullscreenForDubSwitch by remember { mutableStateOf(false) }
    LaunchedEffect(activeItemKey) {
        if (activeItemKey != previousPlayerItemKey) {
            if (!preserveFullscreenForDubSwitch) {
                isFullscreen = isTvDevice
            }
            preserveFullscreenForDubSwitch = false
            previousPlayerItemKey = activeItemKey
        }
    }
    val tvFullscreenBtnFocusRequester = remember { FocusRequester() }
    LaunchedEffect(isTvDevice, isFullscreen, isMinimized, activeItemKey) {
        if (isTvDevice && !isFullscreen && !isMinimized) {
            delay(90L)
            runCatching { tvFullscreenBtnFocusRequester.requestFocus() }
        }
    }
    var infoExpanded by remember(activeItemKey) { mutableStateOf(false) }
    var subtitlesExpanded by remember(activeItemKey) { mutableStateOf(false) }
    var allEpisodesExpanded by remember(activeItemKey) { mutableStateOf(false) }
    var qualitySheetVisible by remember(activeItemKey) { mutableStateOf(false) }
    var languageSheetVisible by remember(activeItemKey) { mutableStateOf(false) }
    var resourceInfoDialogVisible by remember(activeItemKey) { mutableStateOf(false) }
    var sportsChannelDropdownExpanded by remember(activeItemKey) { mutableStateOf(false) }
    var seasonSheetVisible by remember(activeItemKey) { mutableStateOf(false) }
    var downloadSheetVisible by remember(activeItemKey) { mutableStateOf(false) }
    var downloadSheetSelectAll by remember(activeItemKey) { mutableStateOf(false) }
    var addSubtitleDialogVisible by remember(activeItemKey) { mutableStateOf(false) }
    var selectedBottomTab by remember(activeItemKey) { mutableIntStateOf(0) }
    // Auto-Bangla subtitles ON by default for all content; turning subtitles Off disables this cleanly.
    var streamDialogueTranslateEnabled by rememberSaveable(activeItemKey) { mutableStateOf(true) }

    val toggleStreamDialogueTranslate: () -> Unit = {
        streamDialogueTranslateEnabled = !streamDialogueTranslateEnabled
    }
    val handleSelectCaption: (CaptionTrack?) -> Unit = { track ->
        if (track == null) {
            streamDialogueTranslateEnabled = false
        } else if (
            track.language.lowercase().startsWith("bn") ||
            track.label.contains("বাংলা") ||
            track.label.contains("bangla", ignoreCase = true)
        ) {
            streamDialogueTranslateEnabled = true
        }
        onSelectCaption(track)
    }

    // On Android TV, yield home poster bitmap RAM to Media3's 4K/HEVC decoder & FFmpeg audio buffers when opening a title
    LaunchedEffect(activeItemKey, isTvDevice) {
        if (isTvDevice && activeItemKey != null) {
            runCatching {
                coil.Coil.imageLoader(context).memoryCache?.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)
            }
        }
    }

    // Smooth orientation & immersive bar control without flicker on toggle (skip orientation lock on TV)
    LaunchedEffect(isFullscreen, isTvDevice) {
        val activity = context.findActivity() ?: return@LaunchedEffect
        if (!isTvDevice) {
            runCatching {
                activity.requestedOrientation = if (isFullscreen) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }
        val window = activity.window ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode = if (isFullscreen) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                }
                window.attributes = lp
            }
        }
        runCatching {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
                if (isTvDevice && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    @Suppress("DEPRECATION")
                    window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = (
                        android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                            android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                            android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                            android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        )
                }
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
                if (isTvDevice && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    @Suppress("DEPRECATION")
                    window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                    @Suppress("DEPRECATION")
                    window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_VISIBLE
                }
            }
        }
        if (isTvDevice && isFullscreen) {
            // Some Android TV firmwares re-show system bars/taskbar shortly after window focus;
            // re-assert immersive fullscreen once more so the video stays truly edge-to-edge.
            delay(600L)
            runCatching {
                WindowCompat.getInsetsController(window, window.decorView)
                    .hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(isFullscreen, isInPipMode, isMinimized) {
        if (isFullscreen || isInPipMode || isMinimized) {
            qualitySheetVisible = false
            languageSheetVisible = false
            resourceInfoDialogVisible = false
            sportsChannelDropdownExpanded = false
            seasonSheetVisible = false
            downloadSheetVisible = false
            onCloseStaff()
        }
        if (isMinimized && isFullscreen) {
            isFullscreen = false
        }
    }

    DisposableEffect(isTvDevice) {
        onDispose {
            val activity = context.findActivity()
            if (!isTvDevice) {
                runCatching {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            activity?.window?.let { w ->
                runCatching {
                    WindowCompat.getInsetsController(w, w.decorView).show(WindowInsetsCompat.Type.systemBars())
                    if (isTvDevice && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                        @Suppress("DEPRECATION")
                        w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
                        @Suppress("DEPRECATION")
                        w.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_VISIBLE
                    }
                }
            }
        }
    }

    val handleBackAction: () -> Unit = {
        when {
            isFullscreen -> isFullscreen = false
            isTvDevice -> onBack()
            state.selectedStream != null && isMiniPlaying && state.streamError.isNullOrBlank() -> onMinimize()
            else -> onBack()
        }
    }

    BackHandler(enabled = !isMinimized) {
        handleBackAction()
    }

    val item = state.selectedItem ?: return
    val downloadableStreams = remember(state.streams) {
        state.streams.filter { opt ->
            val u = opt.url.trim()
            u.startsWith("http", ignoreCase = true) &&
                !com.example.data.remote.StreamSizeProbe.isDashStream(opt)
        }.sortedWith(
            compareByDescending<StreamOption> {
                com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(it)
            }.thenByDescending { !com.example.data.remote.StreamSizeProbe.isHlsStream(it) }
        )
    }
    val isLandscapeInline = !isFullscreen && !isInPipMode && !isMinimized &&
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var isPlayingTrailer by remember(activeItemKey) { mutableStateOf(false) }

    val effectivePlayerFull = isInPipMode || (isFullscreen && !isMinimized)
    val showInAppMiniPopup = isMinimized && !isInPipMode && !isTvDevice
    val detailForMiniHeader: MediaDetail? = (state.detailState as? UiState.Success)?.data
    val miniDisplayTitle = (detailForMiniHeader?.item ?: item).title
    val ambientAccentTop = remember(item.accentColorHex, detailForMiniHeader?.item?.accentColorHex) {
        val hex = detailForMiniHeader?.item?.accentColorHex?.ifBlank { item.accentColorHex }.orEmpty()
        com.example.ui.components.parseHexColorOrNull(hex)?.let { c ->
            androidx.compose.ui.graphics.lerp(MidnightGlowTop, c, 0.28f)
        } ?: MidnightGlowTop
    }

    // Draggable floating 16:9 mini-popup state (reset cleanly when expanded/closed)
    var rootSizePx by remember { mutableStateOf(IntSize.Zero) }
    var miniPopupSizePx by remember { mutableStateOf(IntSize.Zero) }
    var miniDragOffsetX by remember { mutableFloatStateOf(0f) }
    var miniDragOffsetY by remember { mutableFloatStateOf(0f) }
    var miniControlsVisible by remember { mutableStateOf(false) }
    var miniControlsHideTick by remember { mutableIntStateOf(0) }
    var miniPlaybackFraction by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    LaunchedEffect(showInAppMiniPopup) {
        if (!showInAppMiniPopup) {
            miniDragOffsetX = 0f
            miniDragOffsetY = 0f
            miniControlsVisible = false
        }
    }

    LaunchedEffect(showInAppMiniPopup, miniControlsVisible, isMiniPlaying, miniControlsHideTick) {
        if (showInAppMiniPopup && miniControlsVisible && isMiniPlaying) {
            delay(3200L)
            miniControlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { rootSizePx = it }
    ) {
        // Layer 1: Background + detail list (only composed when expanded & not fullscreen/PiP)
        if (!isMinimized && !effectivePlayerFull) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to ambientAccentTop,
                            0.45f to ObsidianBackground,
                            1.0f to MidnightCanvasDeep
                        )
                    )
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Reserved slot matching the exact live video surface height directly above
                if (isLandscapeInline) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (isTvDevice) 280.dp else 220.dp)
                    )
                } else {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    )
                }
                val currentDownloadId = remember(item.id, item.title, state.isMovie, state.selectedSeason, state.selectedEpisode) {
                    buildDownloadId(item.id, item.title, state.isMovie, state.selectedSeason, state.selectedEpisode)
                }
        val currentDownloadRecord = remember(downloads, currentDownloadId) {
            downloads.firstOrNull { it.id == currentDownloadId }
        }
        val isPlayingOfflineNow = state.selectedStream?.let { sel ->
            sel.format.equals("OFFLINE", ignoreCase = true) ||
                sel.url.startsWith("file://", ignoreCase = true) ||
                sel.url.startsWith("content://", ignoreCase = true)
        } == true
        val detail: MediaDetail? = (state.detailState as? UiState.Success)?.data
        val displayItem = detail?.item ?: item
        val isSportsLiveItem = displayItem.source.equals("sports", ignoreCase = true)
        val isYouTubeItem = displayItem.source.equals("youtube", ignoreCase = true) ||
            displayItem.id.startsWith("yt_")

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp)
            ) {
                item(key = "header_meta") {
                    DetailHeaderMetaSection(
                        displayItem = displayItem,
                        detail = detail,
                        infoExpanded = infoExpanded,
                        onToggleInfo = { infoExpanded = !infoExpanded },
                        isInWatchlist = isInWatchlist,
                        isSportsLiveItem = isSportsLiveItem,
                        isYouTubeItem = isYouTubeItem,
                        isTvDevice = isTvDevice,
                        isPlayingOfflineNow = isPlayingOfflineNow,
                        currentDownloadRecord = currentDownloadRecord,
                        captions = state.captions,
                        selectedCaption = state.selectedCaption,
                        isTranslatingBangla = state.isTranslatingBangla,
                        isMovie = state.isMovie,
                        selectedSeason = state.selectedSeason,
                        selectedEpisode = state.selectedEpisode,
                        resumePositionMs = state.resumePositionMs,
                        onResumeFromPrevious = {
                            PipPlaybackBridge.onSeekTo?.invoke(state.resumePositionMs)
                            if (isTvDevice) isFullscreen = true
                        },
                        onStartOver = {
                            PipPlaybackBridge.onSeekTo?.invoke(0L)
                            if (isTvDevice) isFullscreen = true
                        },
                        onToggleWatchlist = { onToggleWatchlist(displayItem) },
                        onToggleFullscreen = { isFullscreen = !isFullscreen },
                        fullscreenFocusRequester = if (isTvDevice) tvFullscreenBtnFocusRequester else null,
                        onShare = {
                            runCatching {
                                val shareText = if (isYouTubeItem) {
                                    val vidId = com.example.data.remote.YouTubeFeedClient.extractRawVideoIdFromMedia(displayItem)
                                    "Watch ${displayItem.title} on $appName!\nhttps://www.youtube.com/watch?v=$vidId"
                                } else {
                                    "Watch ${displayItem.title} on $appName!"
                                }
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share via"))
                            }.onFailure {
                                Toast.makeText(context, "Unable to open share sheet", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onDownloadClick = {
                            val isDone = currentDownloadRecord?.status == DownloadStatus.COMPLETED &&
                                currentDownloadRecord.localFilePath.isNotBlank()
                            val isActive = currentDownloadRecord?.isActive == true
                            when {
                                isDone && currentDownloadRecord != null && !isPlayingOfflineNow -> {
                                    onPlayOffline(currentDownloadRecord)
                                }
                                isActive -> onViewDownloads()
                                else -> {
                                    downloadSheetSelectAll = false
                                    downloadSheetVisible = true
                                }
                            }
                        },
                        onViewDownloads = onViewDownloads,
                        onRetryStream = onRetryStream,
                        onToggleSubtitlesPanel = { subtitlesExpanded = !subtitlesExpanded },
                        onOpenAddSubtitle = { addSubtitleDialogVisible = true },
                        onOpenStaff = onOpenStaff,
                        isPlayingTrailer = isPlayingTrailer,
                        onToggleTrailer = detail?.trailerUrl?.takeIf { it.isNotBlank() }?.let {
                            { isPlayingTrailer = !isPlayingTrailer }
                        }
                    )
                }

                item(key = "resources_section") {
                    DetailResourcesSection(
                        item = item,
                        state = state,
                        detail = detail,
                        downloads = downloads,
                        episodeProgress = episodeProgress,
                        onSetEpisodeWatched = onSetEpisodeWatched,
                        onSetSeasonWatched = onSetSeasonWatched,
                        isSportsLiveItem = isSportsLiveItem,
                        isPlayingOfflineNow = isPlayingOfflineNow,
                        subtitlesExpanded = subtitlesExpanded,
                        allEpisodesExpanded = allEpisodesExpanded,
                        sportsChannelDropdownExpanded = sportsChannelDropdownExpanded,
                        streamDialogueTranslateEnabled = streamDialogueTranslateEnabled,
                        onToggleSportsDropdown = { sportsChannelDropdownExpanded = it },
                        onOpenResourceInfo = { resourceInfoDialogVisible = true },
                        onOpenLanguageSheet = { languageSheetVisible = true },
                        onOpenQualitySheet = { qualitySheetVisible = true },
                        onOpenSeasonSheet = { seasonSheetVisible = true },
                        onSelectSeason = { se ->
                            isPlayingTrailer = false
                            onSelectEpisode(se.seasonNumber, se.episodes.firstOrNull()?.episode ?: 1)
                        },
                        onToggleAllEpisodes = { allEpisodesExpanded = !allEpisodesExpanded },
                        onToggleSubtitlesPanel = { subtitlesExpanded = !subtitlesExpanded },
                        onSelectEpisode = { se, ep ->
                            isPlayingTrailer = false
                            onSelectEpisode(se, ep)
                            if (isTvDevice) isFullscreen = true
                        },
                        onSelectStream = onSelectStream,
                        onSelectCaption = handleSelectCaption,
                        onTranslateCaptionToBangla = onTranslateCaptionToBangla,
                        onTranslateToLanguage = { lang ->
                            if (lang == com.example.data.remote.SubtitleTargetLanguage.BENGALI) {
                                streamDialogueTranslateEnabled = true
                            }
                            onTranslateToLanguage(lang)
                        },
                        onToggleStreamDialogueTranslate = toggleStreamDialogueTranslate,
                        onTranslateMovieToBangla = {
                            streamDialogueTranslateEnabled = true
                            onTranslateMovieToBangla()
                        },
                        onOpenAddSubtitle = { addSubtitleDialogVisible = true },
                        onSelectDub = { dub ->
                            isPlayingTrailer = false
                            onSelectDub(dub)
                        },
                        onDownloadAllEpisodes = {
                            downloadSheetSelectAll = true
                            downloadSheetVisible = true
                        }
                    )
                }

                when (val detailState = state.detailState) {
                    is UiState.Loading -> {
                        item(key = "detail_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = PureWhite, strokeWidth = 2.5.dp)
                            }
                        }
                    }

                    is UiState.Error -> {
                        item(key = "detail_error") {
                            ApiErrorOrKeyCard(
                                message = detailState.message,
                                isApiKeyMissing = detailState.isApiKeyMissing,
                                onRetry = onRetryDetail
                            )
                        }
                    }

                    is UiState.Success -> {
                        val loadedDetail = detailState.data
                        item(key = "detail_tabs") {
                            DetailBottomTabsHeader(
                                selectedBottomTab = selectedBottomTab,
                                totalCommentCount = maxOf(loadedDetail.totalCommentsCount, loadedDetail.comments.size),
                                onSelectTab = { selectedBottomTab = it },
                                onPostComment = onPostComment
                            )
                        }

                        if (selectedBottomTab == 0) {
                            if (loadedDetail.related.isEmpty()) {
                                item(key = "related_empty") {
                                    Text(
                                        text = "No similar titles listed yet.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextMuted,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            } else {
                                val rows = loadedDetail.related.chunked(gridColumns)
                                itemsIndexed(
                                    rows,
                                    key = { idx, row -> "rel_${idx}_${row.firstOrNull()?.id.orEmpty()}" }
                                ) { _, rowItems ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEach { rel ->
                                            PosterCard(
                                                item = rel,
                                                onClick = { onOpenRelated(rel) },
                                                cardWidth = null,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(gridColumns - rowItems.size) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        } else {
                            if (loadedDetail.comments.isEmpty()) {
                                item(key = "comments_empty") {
                                    Text(
                                        text = "No viewer comments yet for this title.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextMuted,
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    loadedDetail.comments,
                                    key = { idx, comment -> "cmt_${comment.id}_$idx" }
                                ) { _, comment ->
                                    CommentCard(comment = comment)
                                }
                            }
                        }
                    }
                }
            }

            if (!isSportsLiveItem && !isYouTubeItem) {
                val floatingIsDownloading = currentDownloadRecord?.isActive == true
                val floatingIsCompleted = currentDownloadRecord?.status == DownloadStatus.COMPLETED &&
                    currentDownloadRecord.localFilePath.isNotBlank()
                // Only float when download is active/ready/offline so idle red button never covers More Like This posters.
                if (floatingIsDownloading || floatingIsCompleted || isPlayingOfflineNow) {
                    FloatingDownloadCta(
                        isPlayingOfflineNow = isPlayingOfflineNow,
                        currentDownloadRecord = currentDownloadRecord,
                        onClick = {
                            when {
                                isPlayingOfflineNow -> onViewDownloads()
                                floatingIsCompleted && currentDownloadRecord != null -> onPlayOffline(currentDownloadRecord)
                                floatingIsDownloading -> onViewDownloads()
                                else -> {
                                    downloadSheetSelectAll = false
                                    downloadSheetVisible = true
                                }
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
        }
        }

        // Layer 2 & 3: Single persistent Media3 Video Player surface (NEVER recreated when toggling mini-popup / PiP!)
        val miniEdgeMarginPx = with(density) { 10.dp.toPx() }
        val miniTopSafePx = with(density) { 44.dp.toPx() }
        val miniBottomAnchorPx = with(density) { (miniBottomPadding + 8.dp).toPx() }
        val playerOuterModifier = when {
            effectivePlayerFull -> Modifier
                .fillMaxSize()
                .background(Color.Black)
            showInAppMiniPopup -> Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = miniBottomPadding + 8.dp)
                .navigationBarsPadding()
                .offset {
                    IntOffset(
                        x = miniDragOffsetX.roundToInt(),
                        y = miniDragOffsetY.roundToInt()
                    )
                }
                .onSizeChanged { miniPopupSizePx = it }
                .width(228.dp)
                .aspectRatio(16f / 9f)
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(14.dp),
                    ambientColor = Color.Black,
                    spotColor = Color(0xFF060E24)
                )
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.28f),
                            Color.White.copy(alpha = 0.09f)
                        )
                    ),
                    shape = RoundedCornerShape(14.dp)
                )
                .pointerInput(rootSizePx, miniPopupSizePx, miniBottomAnchorPx) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val minX = -(rootSizePx.width - miniPopupSizePx.width - miniEdgeMarginPx * 2f)
                            .coerceAtLeast(0f)
                        val minY = -(rootSizePx.height - miniPopupSizePx.height - miniBottomAnchorPx - miniTopSafePx)
                            .coerceAtLeast(0f)
                        miniDragOffsetX = (miniDragOffsetX + dragAmount.x).coerceIn(minX, 0f)
                        miniDragOffsetY = (miniDragOffsetY + dragAmount.y).coerceIn(minY, 0f)
                    }
                }
                .testTag("mini_player_bar")
            isLandscapeInline -> Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .height(if (isTvDevice) 280.dp else 220.dp)
                .background(Color.Black)
            else -> Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
        }
        Box(
            modifier = playerOuterModifier,
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = if (isLandscapeInline) {
                    Modifier
                        .height(if (isTvDevice) 280.dp else 220.dp)
                        .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
                        .background(Color.Black)
                } else {
                    Modifier.fillMaxSize()
                }
            ) {
                val detailForTitle: MediaDetail? = (state.detailState as? UiState.Success)?.data
                val trailerOption = remember(detailForTitle?.trailerUrl, item.id) {
                    val url = detailForTitle?.trailerUrl.orEmpty()
                    if (url.startsWith("http", ignoreCase = true)) {
                        StreamOption(
                            id = "official_trailer_${item.id}",
                            label = "Official Trailer",
                            quality = "Trailer",
                            url = url,
                            format = "MP4",
                            headers = mapOf(
                                "User-Agent" to com.example.data.remote.MovieBoxDirectClient.CHROME_USER_AGENT,
                                "Referer" to com.example.data.remote.MovieBoxDirectClient.DEFAULT_REFERER
                            )
                        )
                    } else {
                        null
                    }
                }
                val activeStream = if (isPlayingTrailer && trailerOption != null) trailerOption else state.selectedStream
                val playerTitle = buildString {
                    append((detailForTitle?.item ?: item).title)
                    if (isPlayingTrailer && trailerOption != null) {
                        append(" • Official Trailer")
                    } else if ((detailForTitle?.seasons?.isNotEmpty() == true) || state.selectedSeason > 1 || state.selectedEpisode > 1) {
                        append(" • S${state.selectedSeason} E${state.selectedEpisode}")
                    }
                }
                val nextEpisodeTarget = remember(detailForTitle, state.selectedSeason, state.selectedEpisode) {
                    val seasons = detailForTitle?.seasons.orEmpty()
                    if (seasons.isEmpty()) return@remember null
                    val curSeasonIdx = seasons.indexOfFirst { it.seasonNumber == state.selectedSeason }
                    if (curSeasonIdx < 0) return@remember null
                    val curEps = seasons[curSeasonIdx].episodes
                    val curEpIdx = curEps.indexOfFirst { it.episode == state.selectedEpisode }
                    when {
                        curEpIdx >= 0 && curEpIdx + 1 < curEps.size -> {
                            val nextEp = curEps[curEpIdx + 1]
                            nextEp.season to nextEp.episode
                        }
                        curSeasonIdx + 1 < seasons.size -> {
                            seasons[curSeasonIdx + 1].episodes.firstOrNull()?.let { it.season to it.episode }
                        }
                        else -> null
                    }
                }

                if (activeStream != null) {
                    // Keep playerSubtitle independent of activeStream.quality so switching quality
                    // never resets Media3VideoPlayer's preserved playback position or manual audio track!
                    val playerSubtitle = listOfNotNull(
                        (detailForTitle?.item ?: item).country.takeIf { it.isNotBlank() },
                        "CineNova"
                    ).distinct().joinToString(" • ")
                    val playerArtwork = (detailForTitle?.item ?: item).posterUrl
                        .ifBlank { (detailForTitle?.item ?: item).backdropUrl }
                    val isSportsStream = (detailForTitle?.item ?: item).source.equals("sports", ignoreCase = true)
                    val playerDubs = remember(detailForTitle, item) {
                        val parsed = detailForTitle?.dubs.orEmpty()
                        if (parsed.isNotEmpty()) {
                            parsed.map { it.copy(label = CinePulseJsonParser.sanitizeDubLabel(it.label)) }
                        } else {
                            listOf(
                                DubOption(
                                    subjectId = item.id,
                                    label = CinePulseJsonParser.inferDubLabel(item.title, item.languageBadge, item.genres),
                                    detailPath = item.detailPath,
                                    isCurrent = true
                                )
                            )
                        }
                    }
                    val playerCurrentDubLabel = playerDubs.firstOrNull { it.isCurrent }?.label
                        ?: item.languageBadge.takeIf { it.isNotBlank() }
                        ?: playerDubs.firstOrNull()?.label.orEmpty()

                    CinePulseVideoPlayer(
                        title = playerTitle,
                        subtitle = playerSubtitle,
                        artworkUrl = playerArtwork,
                        stream = activeStream,
                        streams = state.streams,
                        caption = state.selectedCaption,
                        captions = state.captions,
                        initialPositionMs = state.resumePositionMs,
                        isFullscreen = isFullscreen,
                        allowSkipIntro = !state.isMovie && !isSportsStream,
                        onBack = handleBackAction,
                        onToggleFullscreen = { isFullscreen = !isFullscreen },
                        onSelectStream = { opt ->
                            isPlayingTrailer = false
                            onSelectStream(opt)
                        },
                        onSelectCaption = handleSelectCaption,
                        onOpenAddSubtitle = { addSubtitleDialogVisible = true },
                        onTranslateCaptionToBangla = onTranslateCaptionToBangla,
                        isTranslatingBangla = state.isTranslatingBangla,
                        streamDialogueTranslateEnabled = streamDialogueTranslateEnabled && !isInPipMode && !isMinimized,
                        onToggleStreamDialogueTranslate = toggleStreamDialogueTranslate,
                        onTranslateMovieToBangla = {
                            streamDialogueTranslateEnabled = true
                            onTranslateMovieToBangla()
                        },
                        onProgressUpdate = { pos, dur, force ->
                            if (!isPlayingTrailer) {
                                if (dur > 0L) {
                                    miniPlaybackFraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                                }
                                onProgressUpdate(pos, dur, force)
                            }
                        },
                        onStreamExhausted = { failedOpt, errCode ->
                            isPlayingTrailer = false
                            onStreamExhausted(failedOpt, errCode)
                        },
                        onRefreshStream = onRetryStream,
                        hasNextEpisode = nextEpisodeTarget != null,
                        onNextEpisode = {
                            nextEpisodeTarget?.let { (nextS, nextE) ->
                                onSelectEpisode(nextS, nextE)
                            }
                        },
                        subtitleScale = subtitleScale,
                        onUpdateSubtitleScale = onUpdateSubtitleScale,
                        autoPlayNextEpisode = autoPlayNextEpisode,
                        isInPipMode = isInPipMode,
                        isMinimized = isMinimized,
                        preferredAudioLanguage = item.languageBadge.ifBlank {
                            (state.detailState as? UiState.Success)?.data?.dubs?.firstOrNull { it.isCurrent }?.label.orEmpty()
                        },
                        dubOptions = playerDubs,
                        currentDubLabel = playerCurrentDubLabel,
                        onSelectDub = { dub ->
                            isPlayingTrailer = false
                            if (isFullscreen) {
                                preserveFullscreenForDubSwitch = true
                            }
                            onSelectDub(dub)
                        },
                        onEnterPip = onEnterPip,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CinedorPosterImage(
                        primaryUrl = item.backdropUrl.ifBlank { item.posterUrl },
                        fallbackUrl = item.posterUrl,
                        title = item.title,
                        targetWidthPx = 1280,
                        targetHeightPx = 720,
                        showTitleOnError = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!isMinimized) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.58f)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (state.isStreamLoading) {
                                CircularProgressIndicator(
                                    color = PureWhite,
                                    strokeWidth = 2.6.dp,
                                    modifier = Modifier.size(34.dp)
                                )
                            } else {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                ) {
                                    Text(
                                        text = state.streamError ?: "Tap retry to load stream",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(PureWhite)
                                            .tvFocusHighlight(CircleShape)
                                            .clickable(onClick = onRetryStream)
                                            .padding(horizontal = 20.dp, vertical = 10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = OnPureWhite)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Load Stream", style = MaterialTheme.typography.labelLarge, color = OnPureWhite)
                                        }
                                    }
                                }
                            }
                        }

                        IconButton(
                            onClick = handleBackAction,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(if (isFullscreen) 14.dp else 4.dp)
                                .size(48.dp)
                                .tvFocusHighlight(CircleShape)
                                .testTag("detail_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = if (isFullscreen) "Exit fullscreen" else "Back",
                                tint = Color.White
                            )
                        }
                    }
                }

                // Floating 16:9 mini-popup interactive controls overlay (tap to toggle, double-tap to expand)
                if (showInAppMiniPopup) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = {
                                        miniControlsVisible = !miniControlsVisible
                                        if (miniControlsVisible) miniControlsHideTick++
                                    },
                                    onDoubleTap = { onExpandFromMini() }
                                )
                            }
                    ) {
                        AnimatedVisibility(
                            visible = miniControlsVisible,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.50f))
                            ) {
                                // Top bar: compact title + close (X)
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, end = 4.dp, top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = miniDisplayTitle,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 10.sp
                                        ),
                                        color = PureWhite.copy(alpha = 0.90f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.45f))
                                            .clickable(onClick = onCloseMini)
                                            .testTag("mini_player_close"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Close mini player",
                                            tint = PureWhite,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }

                                // Center expand button (re-opens full DetailPlayerScreen)
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f))
                                        .border(0.8.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                                        .clickable(onClick = onExpandFromMini)
                                        .testTag("mini_player_expand"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = CinedorIcons.Fullscreen,
                                        contentDescription = "Expand player",
                                        tint = PureWhite,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }

                                // Bottom control row: -10s, Play/Pause, +10s
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                PipPlaybackBridge.onSeekBy?.invoke(-10_000L)
                                                miniControlsHideTick++
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = CinedorIcons.Replay10,
                                            contentDescription = "Rewind 10 seconds",
                                            tint = PureWhite,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(PureWhite.copy(alpha = 0.16f))
                                            .clickable {
                                                PipPlaybackBridge.onTogglePlayPause?.invoke()
                                                miniControlsHideTick++
                                            }
                                            .testTag("mini_player_toggle_play"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isMiniPlaying) CinedorIcons.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isMiniPlaying) "Pause" else "Play",
                                            tint = PureWhite,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                PipPlaybackBridge.onSeekBy?.invoke(10_000L)
                                                miniControlsHideTick++
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = CinedorIcons.Forward10,
                                            contentDescription = "Forward 10 seconds",
                                            tint = PureWhite,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Always-visible sleek hairline progress bar along bottom edge
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .background(Color.White.copy(alpha = 0.18f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(miniPlaybackFraction)
                                    .height(2.5.dp)
                                    .background(CinemaRed)
                            )
                        }
                    }
                }
            }
        }
    }

    // Render AddSubtitleDialog ABOVE the fullscreen early-return so users can pick .srt files
    // directly inside Fullscreen without ever pressing Back or shrinking the player!
    if (addSubtitleDialogVisible) {
        AddSubtitleDialog(
            onAddSubtitleFile = onAddSubtitleFile,
            onAddSubtitleUrl = onAddSubtitleUrl,
            onAddSubtitleText = onAddSubtitleText,
            onDismiss = { addSubtitleDialogVisible = false }
        )
    }

    if (effectivePlayerFull || isMinimized) return

    if (resourceInfoDialogVisible) {
        ResourceInfoDialog(onDismiss = { resourceInfoDialogVisible = false })
    }

    if (qualitySheetVisible && state.streams.isNotEmpty()) {
        StreamQualitySheet(
            streams = state.streams,
            selectedStream = state.selectedStream,
            onSelectStream = { opt ->
                isPlayingTrailer = false
                onSelectStream(opt)
            },
            onDismiss = { qualitySheetVisible = false }
        )
    }

    if (languageSheetVisible) {
        val detailForDubs: MediaDetail? = (state.detailState as? UiState.Success)?.data
        val sheetDubs = remember(detailForDubs, item) {
            val parsed = detailForDubs?.dubs.orEmpty()
            if (parsed.isNotEmpty()) {
                parsed.map { it.copy(label = CinePulseJsonParser.sanitizeDubLabel(it.label)) }
            } else {
                listOf(
                    DubOption(
                        subjectId = item.id,
                        label = CinePulseJsonParser.inferDubLabel(item.title, item.languageBadge, item.genres),
                        detailPath = item.detailPath,
                        isCurrent = true
                    )
                )
            }
        }
        LanguageDubSheet(
            dubs = sheetDubs,
            onSelectDub = { dub ->
                isPlayingTrailer = false
                onSelectDub(dub)
            },
            onDismiss = { languageSheetVisible = false }
        )
    }

    if (seasonSheetVisible) {
        val detailForSeasons: MediaDetail? = (state.detailState as? UiState.Success)?.data
        val sheetSeasons = detailForSeasons?.seasons.orEmpty()
        if (sheetSeasons.isNotEmpty()) {
            SeasonPickerSheet(
                seasons = sheetSeasons,
                selectedSeason = state.selectedSeason,
                onSelectSeason = { se ->
                    isPlayingTrailer = false
                    val firstEp = se.episodes.firstOrNull()?.episode ?: 1
                    onSelectEpisode(se.seasonNumber, firstEp)
                },
                onDismiss = { seasonSheetVisible = false }
            )
        }
    }

    if (downloadSheetVisible) {
        val dlDetail = (state.detailState as? UiState.Success)?.data
        val dlSeason = dlDetail?.seasons?.firstOrNull { it.seasonNumber == state.selectedSeason }
            ?: dlDetail?.seasons?.firstOrNull()
        DownloadQualitySheet(
            title = item.title,
            isMovie = state.isMovie,
            season = state.selectedSeason,
            episode = state.selectedEpisode,
            episodes = dlSeason?.episodes.orEmpty(),
            defaultSelectAll = downloadSheetSelectAll,
            isTvDevice = isTvDevice,
            isStreamLoading = state.isStreamLoading,
            downloadableStreams = downloadableStreams,
            onDownloadStream = { chosenStream, toGallery ->
                // Pause active foreground streaming on the same video so downloading never consumes 2x mobile data
                com.example.ui.components.PipPlaybackBridge.onPauseForDownload?.invoke()
                onDownloadStream(chosenStream, toGallery)
            },
            onDownloadSelectedEpisodes = { eps, qual, toGallery ->
                com.example.ui.components.PipPlaybackBridge.onPauseForDownload?.invoke()
                onDownloadSelectedEpisodes(eps, qual, toGallery)
            },
            onRetryStream = onRetryStream,
            onDismiss = {
                downloadSheetVisible = false
                downloadSheetSelectAll = false
            }
        )
    }

    if (infoExpanded) {
        val loadedInfoDetail = (state.detailState as? UiState.Success)?.data
        MediaInfoSheet(
            displayItem = loadedInfoDetail?.item ?: item,
            detail = loadedInfoDetail,
            isLoadingDetail = state.detailState is UiState.Loading,
            onOpenStaff = { member ->
                infoExpanded = false
                onOpenStaff(member)
            },
            onDismiss = { infoExpanded = false }
        )
    }

    if (staffState != null) {
        StaffProfileSheet(
            staffState = staffState,
            onOpenRelated = onOpenRelated,
            onDismiss = onCloseStaff
        )
    }
}
