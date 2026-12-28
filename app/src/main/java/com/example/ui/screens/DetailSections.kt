package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadedMediaItem
import com.example.data.local.EpisodeWatchProgress
import com.example.data.local.buildDownloadId
import com.example.data.local.buildEpisodeProgressKey
import com.example.data.model.CaptionTrack
import com.example.data.model.CastMember
import com.example.data.model.CommentItem
import com.example.data.model.DubOption
import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaCategoryType
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.SeasonInfo
import com.example.data.model.StreamOption
import com.example.data.remote.BanglaSubtitleEngine
import com.example.data.remote.SubtitleTargetLanguage
import com.example.data.remote.YouTubeFeedClient
import com.example.data.remote.CinePulseJsonParser
import com.example.ui.components.CinedorPosterImage
import com.example.ui.components.cinemaClickable
import com.example.ui.components.isAndroidTvDevice
import com.example.ui.components.tvFocusHighlight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaTintedSurface
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSoftRim
import com.example.ui.theme.HotBadgeRed
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.components.formatPlayerTime
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.DetailUiState

@Composable
internal fun DetailHeaderMetaSection(
    displayItem: MediaItem,
    detail: MediaDetail?,
    infoExpanded: Boolean,
    onToggleInfo: () -> Unit,
    isInWatchlist: Boolean,
    isSportsLiveItem: Boolean,
    isYouTubeItem: Boolean = false,
    isTvDevice: Boolean = false,
    isPlayingOfflineNow: Boolean,
    currentDownloadRecord: DownloadedMediaItem?,
    captions: List<CaptionTrack>,
    selectedCaption: CaptionTrack?,
    isTranslatingBangla: Boolean = false,
    isMovie: Boolean = true,
    selectedSeason: Int = 1,
    selectedEpisode: Int = 1,
    resumePositionMs: Long = 0L,
    onResumeFromPrevious: () -> Unit = {},
    onStartOver: () -> Unit = {},
    onToggleWatchlist: () -> Unit,
    onToggleFullscreen: () -> Unit = {},
    fullscreenFocusRequester: FocusRequester? = null,
    onShare: () -> Unit,
    onDownloadClick: () -> Unit,
    onViewDownloads: () -> Unit,
    onRetryStream: () -> Unit,
    onToggleSubtitlesPanel: () -> Unit,
    onOpenAddSubtitle: () -> Unit = {},
    onOpenStaff: (CastMember) -> Unit,
    isPlayingTrailer: Boolean = false,
    onToggleTrailer: (() -> Unit)? = null
) {
    val isDownloadDone = currentDownloadRecord?.status == DownloadStatus.COMPLETED &&
        currentDownloadRecord.localFilePath.isNotBlank()
    val isDownloadActive = currentDownloadRecord?.isActive == true
    val haptics = LocalHapticFeedback.current

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        // Signature vertical crimson bar + editorial bold title + crimson Info >
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(CinemaRed)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = displayItem.title,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    lineHeight = 27.sp,
                    letterSpacing = (-0.4).sp
                ),
                color = PureWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            val hasOfficialTrailer = onToggleTrailer != null &&
                !detail?.trailerUrl.isNullOrBlank() &&
                com.example.data.remote.RemoteHotPatchRuntime.enableTrailerButton
            if (hasOfficialTrailer) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isPlayingTrailer) PureWhite else Color(0xFF1A2746))
                        .border(
                            0.75.dp,
                            if (isPlayingTrailer) PureWhite else Color.White.copy(alpha = 0.24f),
                            CircleShape
                        )
                        .tvFocusHighlight(CircleShape, PureWhite)
                        .clickable { onToggleTrailer?.invoke() }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                        .testTag("detail_trailer_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlayingTrailer) "Back to full stream" else "Watch trailer",
                        tint = if (isPlayingTrailer) OnPureWhite else CinemaGold,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = if (isPlayingTrailer) "Full" else "Trailer",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.sp
                        ),
                        color = if (isPlayingTrailer) OnPureWhite else PureWhite,
                        maxLines = 1
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .tvFocusHighlight(RoundedCornerShape(10.dp), CinemaRed)
                    .clickable(onClick = onToggleInfo)
                    .padding(start = 8.dp, end = 2.dp)
            ) {
                Text(
                    text = "Info",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    ),
                    color = CinemaRed
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Toggle info",
                    tint = CinemaRed,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Bold Gold Star Rating + Clean Pipe-Separated Metadata
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (displayItem.rating.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = CinemaGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = displayItem.rating,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp
                        ),
                        color = CinemaGold
                    )
                }
            }
            val metaTail = buildList {
                if (displayItem.year.isNotBlank()) add(displayItem.year)
                if (displayItem.country.isNotBlank()) add(displayItem.country)
                if (displayItem.genres.isNotEmpty()) {
                    add(displayItem.genres.filter { it.isNotBlank() }.take(3).joinToString(", "))
                }
                val seasonCount = maxOf(detail?.seasons?.size ?: 0, detail?.seasonCount ?: 0)
                if (seasonCount > 0) {
                    add("$seasonCount Season${if (seasonCount > 1) "s" else ""}")
                } else if (detail?.durationText?.isNotBlank() == true) {
                    add(detail.durationText)
                }
                val audioCount = detail?.dubs?.size ?: 0
                if (audioCount > 1) add("$audioCount Audio")
                if (displayItem.viewCountText.isNotBlank()) add(displayItem.viewCountText)
            }
            if (metaTail.isNotEmpty()) {
                Text(
                    text = metaTail.joinToString("  |  "),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    ),
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        @Suppress("UNUSED_VARIABLE")
        val unusedInfoState = infoExpanded to onOpenStaff
        @Suppress("UNUSED_VARIABLE")
        val unusedResumeState = Triple(resumePositionMs, onResumeFromPrevious, onStartOver)

        Spacer(modifier = Modifier.height(14.dp))

        if (isTvDevice) {
            // Android TV: Preserve classic 2-row D-pad action layout (Wishlist/Share/Download + Subtitles/Server/Fullscreen)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PremiumActionPill(
                    icon = if (isInWatchlist) CinedorIcons.Bookmark else CinedorIcons.BookmarkBorder,
                    label = if (isInWatchlist) "Saved" else "Wishlist",
                    active = isInWatchlist,
                    compact = false,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleWatchlist()
                    },
                    testTag = "detail_watchlist_button",
                    modifier = Modifier.weight(1f)
                )
                PremiumActionPill(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.share),
                    active = false,
                    compact = false,
                    onClick = onShare,
                    testTag = "detail_share_button",
                    modifier = Modifier.weight(1f)
                )
                if (!isSportsLiveItem && !isYouTubeItem) {
                    val dlLabel = when {
                        isDownloadDone -> "Vault"
                        isDownloadActive -> "${currentDownloadRecord?.progressPercent ?: 0}%"
                        else -> stringResource(R.string.detail_download)
                    }
                    PremiumActionPill(
                        icon = if (isDownloadDone) CinedorIcons.DownloadDone else CinedorIcons.Download,
                        label = dlLabel,
                        active = isDownloadDone || isDownloadActive,
                        compact = false,
                        onClick = if (isDownloadDone) onViewDownloads else onDownloadClick,
                        testTag = "detail_download_pill",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isYouTubeItem) {
                    val ccPillLabel = when {
                        isTranslatingBangla -> "বাংলা…"
                        selectedCaption != null -> "CC On"
                        else -> "Subtitles"
                    }
                    CompactUtilityPill(
                        icon = CinedorIcons.ClosedCaption,
                        label = ccPillLabel,
                        active = selectedCaption != null || isTranslatingBangla,
                        onClick = onToggleSubtitlesPanel,
                        testTag = "detail_subtitles_toggle",
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!isPlayingOfflineNow && !isYouTubeItem) {
                    CompactUtilityPill(
                        icon = Icons.Rounded.Refresh,
                        label = if (isSportsLiveItem) "Refresh" else "Server",
                        active = false,
                        onClick = onRetryStream,
                        testTag = "detail_refresh_stream",
                        modifier = Modifier.weight(1f)
                    )
                }
                CompactUtilityPill(
                    icon = CinedorIcons.Fullscreen,
                    label = "Fullscreen",
                    active = false,
                    onClick = onToggleFullscreen,
                    testTag = "detail_fullscreen_action",
                    modifier = Modifier
                        .weight(1f)
                        .then(if (fullscreenFocusRequester != null) Modifier.focusRequester(fullscreenFocusRequester) else Modifier)
                )
            }
        } else {
            // Mobile: Studio-grade Netflix / Apple TV+ vertical Icon-above-Label action bar — zero text truncation!
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PremiumActionPill(
                    icon = if (isInWatchlist) CinedorIcons.Bookmark else CinedorIcons.BookmarkBorder,
                    label = if (isInWatchlist) "Saved" else "My List",
                    active = isInWatchlist,
                    compact = true,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggleWatchlist()
                    },
                    testTag = "detail_watchlist_button",
                    modifier = Modifier.weight(1f)
                )
                PremiumActionPill(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.share),
                    active = false,
                    compact = true,
                    onClick = onShare,
                    testTag = "detail_share_button",
                    modifier = Modifier.weight(1f)
                )
                if (!isSportsLiveItem && !isYouTubeItem) {
                    val dlLabel = when {
                        isDownloadDone -> "Vault"
                        isDownloadActive -> "${currentDownloadRecord?.progressPercent ?: 0}%"
                        else -> stringResource(R.string.detail_download)
                    }
                    PremiumActionPill(
                        icon = if (isDownloadDone) CinedorIcons.DownloadDone else CinedorIcons.Download,
                        label = dlLabel,
                        active = isDownloadDone || isDownloadActive,
                        compact = true,
                        onClick = if (isDownloadDone) onViewDownloads else onDownloadClick,
                        testTag = "detail_download_pill",
                        modifier = Modifier.weight(1f)
                    )
                }
                if (!isPlayingOfflineNow && !isYouTubeItem) {
                    PremiumActionPill(
                        icon = Icons.Rounded.Refresh,
                        label = if (isSportsLiveItem) "Refresh" else "Server",
                        active = false,
                        compact = true,
                        onClick = onRetryStream,
                        testTag = "detail_refresh_stream",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailResourcesSection(
    item: MediaItem,
    state: DetailUiState,
    detail: MediaDetail?,
    downloads: List<DownloadedMediaItem>,
    episodeProgress: Map<String, EpisodeWatchProgress> = emptyMap(),
    onSetEpisodeWatched: (Int, Int, Boolean) -> Unit = { _, _, _ -> },
    onSetSeasonWatched: (Int, Boolean) -> Unit = { _, _ -> },
    isSportsLiveItem: Boolean,
    isPlayingOfflineNow: Boolean,
    subtitlesExpanded: Boolean,
    allEpisodesExpanded: Boolean,
    sportsChannelDropdownExpanded: Boolean,
    streamDialogueTranslateEnabled: Boolean = false,
    onToggleSportsDropdown: (Boolean) -> Unit,
    onOpenResourceInfo: () -> Unit,
    onOpenLanguageSheet: () -> Unit,
    onOpenQualitySheet: () -> Unit,
    onOpenSeasonSheet: () -> Unit,
    onSelectSeason: ((SeasonInfo) -> Unit)? = null,
    onToggleAllEpisodes: () -> Unit,
    onToggleSubtitlesPanel: () -> Unit = {},
    onSelectEpisode: (Int, Int) -> Unit,
    onSelectStream: (StreamOption) -> Unit,
    onSelectCaption: (CaptionTrack?) -> Unit,
    onTranslateCaptionToBangla: (CaptionTrack) -> Unit = {},
    onTranslateToLanguage: (SubtitleTargetLanguage) -> Unit = {},
    onToggleStreamDialogueTranslate: () -> Unit = {},
    onTranslateMovieToBangla: () -> Unit = {},
    onOpenAddSubtitle: () -> Unit = {},
    onSelectDub: (DubOption) -> Unit = {},
    onDownloadAllEpisodes: () -> Unit = {}
) {
    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val seasons = detail?.seasons.orEmpty()
    val currentSeason = seasons.firstOrNull { it.seasonNumber == state.selectedSeason }
        ?: seasons.firstOrNull()

    val availableDubs = remember(detail, item) {
        val parsed = detail?.dubs.orEmpty()
        if (parsed.isNotEmpty()) {
            parsed.map { it.copy(label = CinePulseJsonParser.sanitizeDubLabel(it.label)) }
        } else {
            listOf(
                DubOption(
                    subjectId = item.id,
                    label = CinePulseJsonParser.inferDubLabel(item.title, item.languageBadge),
                    detailPath = item.detailPath,
                    isCurrent = true
                )
            )
        }
    }
    val activeDub = availableDubs.firstOrNull { it.isCurrent } ?: availableDubs.first()
    fun progressForEpisode(ep: EpisodeInfo): EpisodeWatchProgress? {
        val directKey = buildEpisodeProgressKey(item.id, item.title, ep.season, ep.episode)
        episodeProgress[directKey]?.let { return it }
        val resolved = detail?.item
        if (resolved != null && (resolved.id != item.id || resolved.title != item.title)) {
            val resolvedKey = buildEpisodeProgressKey(resolved.id, resolved.title, ep.season, ep.episode)
            episodeProgress[resolvedKey]?.let { return it }
        }
        return null
    }

    // Open OLED Resources layout (no heavy outer box, matching reference screenshot)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .height(22.dp)
                    .clip(CircleShape)
                    .background(CinemaRed)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = if (isSportsLiveItem) "Live Channels" else "Resources",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp,
                    letterSpacing = (-0.3).sp
                ),
                color = PureWhite
            )
            Spacer(modifier = Modifier.width(8.dp))
            val resourceSubtitle = when {
                isSportsLiveItem -> "Live Feed"
                isPlayingOfflineNow -> "Saved Offline"
                !detail?.uploadedBy.isNullOrBlank() -> {
                    val uploader = detail?.uploadedBy.orEmpty().trim()
                    if (uploader.endsWith("etc.", ignoreCase = true)) {
                        "by $uploader"
                    } else {
                        "by $uploader"
                    }
                }
                else -> ""
            }
            if (resourceSubtitle.isNotBlank()) {
                Text(
                    text = resourceSubtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            val isSeriesWithMultiple = currentSeason != null && currentSeason.episodes.size > 1
            if (isSeriesWithMultiple && !isSportsLiveItem && !item.source.equals("youtube", ignoreCase = true) && !item.id.startsWith("yt_")) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = CinemaRed.copy(alpha = 0.16f),
                    border = BorderStroke(0.8.dp, CinemaRed.copy(alpha = 0.55f)),
                    onClick = onDownloadAllEpisodes,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .tvFocusHighlight(RoundedCornerShape(50), CinemaRed)
                        .testTag("download_all_episodes_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = CinedorIcons.Download,
                            contentDescription = "Download all episodes",
                            tint = PureWhite,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "All Ep",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            ),
                            color = PureWhite,
                            maxLines = 1
                        )
                    }
                }
            }
            if (currentSeason != null && currentSeason.episodes.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .tvFocusHighlight(RoundedCornerShape(10.dp), CinemaRed)
                        .clickable(onClick = onToggleAllEpisodes)
                        .padding(horizontal = 6.dp)
                        .testTag("episodes_all_toggle")
                ) {
                    Text(
                        text = if (allEpisodesExpanded) "Hide" else "All (${currentSeason.episodes.size})",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        ),
                        color = CinemaRed
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Toggle all episodes",
                        tint = CinemaRed,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (!isSportsLiveItem) {
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, CircleShape)
                        .tvFocusHighlight(CircleShape)
                        .clickable(onClick = onOpenResourceInfo)
                        .testTag("detail_resources_info_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "?",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        ),
                        color = TextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (isSportsLiveItem) {
            if (state.streams.size > 1) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    PremiumResourceDropdownPill(
                        icon = CinedorIcons.GraphicEq,
                        label = state.selectedStream?.label ?: "Select Channel",
                        highlighted = true,
                        onClick = { onToggleSportsDropdown(true) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownMenu(
                        expanded = sportsChannelDropdownExpanded,
                        onDismissRequest = { onToggleSportsDropdown(false) }
                    ) {
                        state.streams.forEach { opt ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = opt.label,
                                        color = if (state.selectedStream?.url == opt.url) PureWhite else TextSecondary
                                    )
                                },
                                onClick = {
                                    onToggleSportsDropdown(false)
                                    onSelectStream(opt)
                                }
                            )
                        }
                    }
                }
            }
        } else {
            // Signature Dual Dropdown Pills Row (Audio Dub + Season / Unified Quality)
            val hasSeasonSelector = currentSeason != null && (seasons.size > 1 || currentSeason.episodes.isNotEmpty())
            val hasStreams = state.streams.isNotEmpty()
            val qLabel = state.selectedStream?.quality?.ifBlank { "HD" } ?: "Auto"
            val mobileQualityLabel = state.selectedStream?.let { stream ->
                val q = stream.quality.ifBlank { "HD" }
                val fmt = stream.format.trim().takeIf {
                    it.isNotBlank() && it.length <= 4 && !q.contains(it, ignoreCase = true)
                }
                if (fmt != null && q.length <= 6) "$q • $fmt" else q
            } ?: "Auto"
            val qualityPillText = if (isTvDevice) "${stringResource(R.string.detail_quality)}: $qLabel" else mobileQualityLabel
            val isYouTube = item.source.equals("youtube", ignoreCase = true) || item.id.startsWith("yt_")

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PremiumResourceDropdownPill(
                    icon = CinedorIcons.GraphicEq,
                    label = activeDub.label,
                    highlighted = false,
                    compact = !isTvDevice,
                    onClick = onOpenLanguageSheet,
                    testTag = "detail_language_dub_button",
                    modifier = Modifier.weight(1f)
                )

                if (hasSeasonSelector && currentSeason != null) {
                    PremiumResourceDropdownPill(
                        icon = CinedorIcons.Layers,
                        label = formatSeasonTitle(currentSeason),
                        highlighted = false,
                        compact = !isTvDevice,
                        onClick = onOpenSeasonSheet,
                        testTag = "detail_season_selector_button",
                        modifier = Modifier.weight(1f)
                    )
                } else if (hasStreams) {
                    PremiumResourceDropdownPill(
                        icon = CinedorIcons.HighQuality,
                        label = qualityPillText,
                        highlighted = false,
                        compact = !isTvDevice,
                        onClick = onOpenQualitySheet,
                        testTag = "detail_quality_selector_button",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Secondary compact resource selector strip (Quality when Seasons took Row 1 + Bangla CC)
            val showSecondaryQuality = hasSeasonSelector && hasStreams
            if (showSecondaryQuality || !isYouTube) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showSecondaryQuality) {
                        ResourceSelectorChip(
                            icon = CinedorIcons.HighQuality,
                            label = qualityPillText,
                            highlighted = false,
                            compact = !isTvDevice,
                            onClick = onOpenQualitySheet,
                            testTag = "detail_quality_selector_button",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (!isYouTube) {
                        val activeCode = state.selectedCaption?.language?.lowercase().orEmpty()
                        val ccChipLabel = when {
                            state.isTranslatingBangla -> "CC: …"
                            state.selectedCaption == null -> "CC: Off"
                            activeCode.startsWith("bn") -> "CC: বাংলা"
                            activeCode.startsWith("en") -> "CC: EN"
                            activeCode.startsWith("fr") -> "CC: FR"
                            activeCode.startsWith("id") -> "CC: ID"
                            activeCode.startsWith("ar") -> "CC: AR"
                            else -> "CC: ${state.selectedCaption.language.uppercase().take(4).ifBlank { "ON" }}"
                        }
                        ResourceSelectorChip(
                            icon = CinedorIcons.ClosedCaption,
                            label = ccChipLabel,
                            highlighted = state.selectedCaption != null || state.isTranslatingBangla,
                            compact = !isTvDevice,
                            onClick = onToggleSubtitlesPanel,
                            testTag = "detail_resources_subtitle_chip",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Consolidated Seasons + Audio/Dub strip: switch episodes and language variants on the same page.
            if (!isYouTube && currentSeason != null && (seasons.size > 1 || availableDubs.size > 1)) {
                Spacer(modifier = Modifier.height(10.dp))
                SeriesSeasonsDubsInlinePanel(
                    seasons = seasons,
                    selectedSeason = currentSeason.seasonNumber,
                    dubs = availableDubs,
                    onSelectSeason = { se ->
                        val selectSeasonCb = onSelectSeason
                        if (selectSeasonCb != null) {
                            selectSeasonCb(se)
                        } else {
                            val firstEp = se.episodes.firstOrNull()?.episode ?: 1
                            onSelectEpisode(se.seasonNumber, firstEp)
                        }
                    },
                    onSelectDub = onSelectDub
                )
            }
        }

        val isYouTubeItem = item.source.equals("youtube", ignoreCase = true) || item.id.startsWith("yt_")
        AnimatedVisibility(visible = subtitlesExpanded && !isYouTubeItem) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (state.isTranslatingBangla) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianCard)
                            .border(0.75.dp, GlassHairline, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        CircularProgressIndicator(
                            color = PureWhite,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = state.subtitleStatusMessage ?: "Translating subtitles…",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = PureWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Clean compact subtitle selector: Off + 5 curated languages + Upload only
                val curatedSubLangs = listOf(
                    SubtitleTargetLanguage.BENGALI to "বাংলা",
                    SubtitleTargetLanguage.ENGLISH to "English",
                    SubtitleTargetLanguage.FRENCH to "Français",
                    SubtitleTargetLanguage.INDONESIAN to "Indonesian",
                    SubtitleTargetLanguage.ARABIC to "العربية"
                )
                fun findTrackForLang(lang: SubtitleTargetLanguage): CaptionTrack? =
                    state.captions.firstOrNull { track ->
                        val code = track.language.lowercase()
                        val lbl = track.label.lowercase()
                        when (lang) {
                            SubtitleTargetLanguage.BENGALI -> code.startsWith("bn") || lbl.contains("bangla") || lbl.contains("bengali") || lbl.contains("বাংলা")
                            SubtitleTargetLanguage.ENGLISH -> code.startsWith("en") || lbl.contains("english")
                            SubtitleTargetLanguage.FRENCH -> code.startsWith("fr") || lbl.contains("french") || lbl.contains("français") || lbl.contains("francais")
                            SubtitleTargetLanguage.INDONESIAN -> code.startsWith("id") || lbl.contains("indonesian") || lbl.contains("bahasa")
                            SubtitleTargetLanguage.ARABIC -> code.startsWith("ar") || lbl.contains("arabic") || lbl.contains("العربية")
                            else -> false
                        }
                    }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val offSelected = state.selectedCaption == null && !streamDialogueTranslateEnabled
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (offSelected) PureWhite else ObsidianCard,
                        border = BorderStroke(0.75.dp, if (offSelected) PureWhite else GlassHairline),
                        onClick = { onSelectCaption(null) },
                        modifier = Modifier
                            .height(32.dp)
                            .tvFocusHighlight(RoundedCornerShape(8.dp))
                            .testTag("detail_subtitle_off_chip")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Off",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = if (offSelected) OnPureWhite else TextSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    curatedSubLangs.forEach { (lang, chipLabel) ->
                        val matchedTrack = findTrackForLang(lang)
                        val isSelected = state.selectedCaption?.let { sel ->
                            val sc = sel.language.lowercase()
                            val sl = sel.label.lowercase()
                            when (lang) {
                                SubtitleTargetLanguage.BENGALI -> sc.startsWith("bn") || sl.contains("বাংলা") || sl.contains("bangla")
                                SubtitleTargetLanguage.ENGLISH -> sc.startsWith("en") || sl.contains("english")
                                SubtitleTargetLanguage.FRENCH -> sc.startsWith("fr") || sl.contains("french") || sl.contains("français")
                                SubtitleTargetLanguage.INDONESIAN -> sc.startsWith("id") || sl.contains("indonesian") || sl.contains("bahasa")
                                SubtitleTargetLanguage.ARABIC -> sc.startsWith("ar") || sl.contains("arabic") || sl.contains("العربية")
                                else -> false
                            }
                        } ?: (lang == SubtitleTargetLanguage.BENGALI && streamDialogueTranslateEnabled)

                        // Keep Surface always focus-enabled on Android TV so clicking বাংলা never disables
                        // a focused Material3 FilterChip mid-click (which crashed Compose FocusTargetNode on TV).
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) PureWhite else ObsidianCard,
                            border = BorderStroke(0.75.dp, if (isSelected) PureWhite else GlassHairline),
                            onClick = {
                                if (!state.isTranslatingBangla) {
                                    if (matchedTrack != null) {
                                        onSelectCaption(matchedTrack)
                                    } else {
                                        onTranslateToLanguage(lang)
                                    }
                                }
                            },
                            modifier = Modifier
                                .height(32.dp)
                                .tvFocusHighlight(RoundedCornerShape(8.dp))
                                .testTag("subtitle_translate_${lang.code}")
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = chipLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSelected) OnPureWhite else TextPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ObsidianSurfaceVariant,
                        border = BorderStroke(0.75.dp, GlassHairline),
                        onClick = onOpenAddSubtitle,
                        modifier = Modifier
                            .height(32.dp)
                            .tvFocusHighlight(RoundedCornerShape(8.dp))
                            .testTag("detail_add_subtitle_chip")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+ Upload",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = PureWhite,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // Passive Movie Resource Summary Card (TV only — on Mobile, Quality & Switch are unified into the single crisp quality dropdown above)
        if (isTvDevice && !isSportsLiveItem && (currentSeason == null || currentSeason.episodes.isEmpty())) {
            Spacer(modifier = Modifier.height(12.dp))
            val displayItemForResource = detail?.item ?: item
            val baseResTitle = detail?.resourceTitle?.takeIf { it.isNotBlank() }
                ?: displayItemForResource.title
            val qualTag = state.selectedStream?.quality?.takeIf { it.isNotBlank() }
                ?: displayItemForResource.qualityBadge.takeIf { it.isNotBlank() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ObsidianCard)
                    .border(0.85.dp, GlassSoftRim, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("detail_original_resource_card"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = baseResTitle,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(activeDub.label, qualTag, state.selectedStream?.format).joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.streams.size > 1) {
                    Text(
                        text = "Switch",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(ObsidianSurfaceVariant)
                            .border(0.6.dp, GlassSoftRim, RoundedCornerShape(8.dp))
                            .clickable(onClick = onOpenQualitySheet)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Episodes Strip (01, 02, 03, 04, 05...) + Rich Expanded Episode List
        if (currentSeason != null && currentSeason.episodes.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(
                    currentSeason.episodes,
                    key = { idx, ep -> "ep_${ep.season}_${ep.episode}_$idx" }
                ) { _, ep ->
                    val selected = state.selectedSeason == ep.season && state.selectedEpisode == ep.episode
                    val epDownloadId = buildDownloadId(item.id, item.title, false, ep.season, ep.episode)
                    val epDownloaded = downloads.any { it.id == epDownloadId && it.status == DownloadStatus.COMPLETED }
                    val epProgress = progressForEpisode(ep)
                    val epWatched = epProgress?.isWatched == true
                    val epPartialFraction = if (!epWatched && epProgress != null && epProgress.positionMs > 5_000L) {
                        epProgress.progressFraction
                    } else 0f
                    Box(
                        modifier = Modifier
                            .size(width = 58.dp, height = 54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) PureWhite else ObsidianCard)
                            .border(
                                width = if (selected) 1.5.dp else 0.9.dp,
                                color = if (selected) PureWhite else GlassSoftRim,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .tvFocusHighlight(RoundedCornerShape(14.dp), PureWhite)
                            .cinemaClickable(shape = RoundedCornerShape(14.dp), pressedScale = 0.94f) {
                                onSelectEpisode(ep.season, ep.episode)
                            }
                            .testTag("episode_chip_${ep.season}_${ep.episode}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ep.episode.toString().padStart(2, '0'),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 15.5.sp
                            ),
                            color = if (selected) Color.Black else TextSecondary
                        )
                        if (epWatched) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Episode watched",
                                tint = if (selected) Color.Black else LiveEmerald,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .size(12.dp)
                            )
                        }
                        if (epPartialFraction > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth(epPartialFraction.coerceIn(0f, 1f))
                                    .height(3.dp)
                                    .background(if (selected) Color.Black.copy(alpha = 0.78f) else CinemaRed)
                            )
                        }
                        if (epDownloaded) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(5.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(LiveEmerald)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = allEpisodesExpanded) {
                val allEps = currentSeason.episodes
                val chunkSize = 50
                val needsRanges = allEps.size > 60
                val initialRangeIdx = remember(currentSeason.seasonNumber, state.selectedEpisode, allEps.size) {
                    if (!needsRanges) 0
                    else {
                        val pos = allEps.indexOfFirst { it.episode == state.selectedEpisode }.coerceAtLeast(0)
                        pos / chunkSize
                    }
                }
                var selectedRangeIdx by remember(currentSeason.seasonNumber, allEps.size) {
                    mutableIntStateOf(initialRangeIdx)
                }
                val rangeChunks = remember(allEps) {
                    if (needsRanges) allEps.chunked(chunkSize) else listOf(allEps)
                }
                val safeRangeIdx = selectedRangeIdx.coerceIn(0, (rangeChunks.size - 1).coerceAtLeast(0))
                val visibleEps = rangeChunks.getOrNull(safeRangeIdx).orEmpty()
                val hasRichMetadata = remember(visibleEps) {
                    visibleEps.any {
                        it.title.isNotBlank() || it.thumbnailUrl.isNotBlank() || it.durationText.isNotBlank()
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(ObsidianSurface)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val seasonWatchedCount = allEps.count { progressForEpisode(it)?.isWatched == true }
                    val allSeasonWatched = allEps.isNotEmpty() && seasonWatchedCount >= allEps.size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = buildString {
                                append(formatSeasonTitle(currentSeason))
                                append(" • ${allEps.size} Episodes")
                                if (seasonWatchedCount > 0) append(" • $seasonWatchedCount watched")
                            },
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextSecondary,
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                        if (!isSportsLiveItem) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = if (allSeasonWatched) LiveEmerald.copy(alpha = 0.16f) else ObsidianCard,
                                onClick = { onSetSeasonWatched(currentSeason.seasonNumber, !allSeasonWatched) },
                                modifier = Modifier
                                    .tvFocusHighlight(RoundedCornerShape(9.dp), PureWhite)
                                    .border(
                                        0.8.dp,
                                        if (allSeasonWatched) LiveEmerald.copy(alpha = 0.45f) else GlassSoftRim,
                                        RoundedCornerShape(9.dp)
                                    )
                                    .testTag("episode_season_mark_all")
                            ) {
                                Text(
                                    text = if (allSeasonWatched) "Unmark season" else "Mark season watched",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (allSeasonWatched) LiveEmerald else PureWhite,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    if (needsRanges) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rangeChunks.forEachIndexed { rIdx, chunk ->
                                val firstNo = chunk.firstOrNull()?.episode ?: (rIdx * chunkSize + 1)
                                val lastNo = chunk.lastOrNull()?.episode ?: ((rIdx + 1) * chunkSize)
                                val activeRange = rIdx == safeRangeIdx
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (activeRange) PureWhite else ObsidianCard,
                                    onClick = { selectedRangeIdx = rIdx },
                                    modifier = Modifier
                                        .tvFocusHighlight(RoundedCornerShape(10.dp), PureWhite)
                                        .border(
                                            width = if (activeRange) 1.3.dp else 0.9.dp,
                                            color = if (activeRange) PureWhite else GlassSoftRim,
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                ) {
                                    Text(
                                        text = "$firstNo–$lastNo",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (activeRange) Color.Black else TextSecondary,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (hasRichMetadata) {
                        visibleEps.forEach { ep ->
                            val selected = state.selectedSeason == ep.season && state.selectedEpisode == ep.episode
                            val epProgress = progressForEpisode(ep)
                            val epWatched = epProgress?.isWatched == true
                            val epPartialFraction = if (!epWatched && epProgress != null && epProgress.positionMs > 5_000L) {
                                epProgress.progressFraction
                            } else 0f
                            val epProgressLabel = when {
                                epWatched -> "Watched"
                                epProgress != null && epProgress.positionMs > 5_000L -> "${epProgress.progressPercent}% watched"
                                else -> null
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) CinemaTintedSurface else ObsidianCard)
                                    .border(
                                        width = if (selected) 1.3.dp else 0.9.dp,
                                        color = if (selected) PureWhite.copy(alpha = 0.78f) else GlassSoftRim,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .tvFocusHighlight(RoundedCornerShape(12.dp), PureWhite)
                                    .cinemaClickable(shape = RoundedCornerShape(12.dp), pressedScale = 0.98f) {
                                        onSelectEpisode(ep.season, ep.episode)
                                        onToggleAllEpisodes()
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (ep.thumbnailUrl.isNotBlank()) {
                                    CinedorPosterImage(
                                        primaryUrl = ep.thumbnailUrl,
                                        title = ep.title,
                                        targetWidthPx = 180,
                                        targetHeightPx = 110,
                                        showTitleOnError = false,
                                        modifier = Modifier
                                            .size(width = 88.dp, height = 52.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ep.title.ifBlank { "Episode ${ep.episode}" },
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                                        ),
                                        color = if (selected) PureWhite else TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val meta = listOfNotNull(
                                        "EP ${ep.episode.toString().padStart(2, '0')}",
                                        ep.durationText.takeIf { it.isNotBlank() },
                                        epProgressLabel
                                    ).joinToString(" • ")
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (epWatched) LiveEmerald else TextSecondary
                                    )
                                    if (epPartialFraction > 0.01f) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(110.dp)
                                                .height(3.dp)
                                                .clip(CircleShape)
                                                .background(ObsidianSurfaceVariant)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(epPartialFraction.coerceIn(0f, 1f))
                                                    .height(3.dp)
                                                    .background(CinemaRed)
                                            )
                                        }
                                    }
                                }
                                if (!isSportsLiveItem) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Surface(
                                        shape = CircleShape,
                                        color = if (epWatched) LiveEmerald.copy(alpha = 0.16f) else ObsidianSurfaceVariant,
                                        onClick = { onSetEpisodeWatched(ep.season, ep.episode, !epWatched) },
                                        modifier = Modifier
                                            .tvFocusHighlight(CircleShape, PureWhite)
                                            .border(
                                                0.7.dp,
                                                if (epWatched) LiveEmerald.copy(alpha = 0.45f) else GlassSoftRim,
                                                CircleShape
                                            )
                                            .testTag("episode_watched_toggle_${ep.season}_${ep.episode}")
                                    ) {
                                        Icon(
                                            imageVector = if (epWatched) Icons.Rounded.CheckCircle else Icons.Rounded.Check,
                                            contentDescription = if (epWatched) "Mark episode unwatched" else "Mark episode watched",
                                            tint = if (epWatched) LiveEmerald else TextSecondary,
                                            modifier = Modifier
                                                .padding(7.dp)
                                                .size(19.dp)
                                        )
                                    }
                                }
                                if (selected) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Playing",
                                        tint = PureWhite,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        visibleEps.chunked(5).forEach { rowEps ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowEps.forEach { ep ->
                                    val selected = state.selectedSeason == ep.season && state.selectedEpisode == ep.episode
                                    val epProgress = progressForEpisode(ep)
                                    val epWatched = epProgress?.isWatched == true
                                    val epPartialFraction = if (!epWatched && epProgress != null && epProgress.positionMs > 5_000L) {
                                        epProgress.progressFraction
                                    } else 0f
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (selected) PureWhite else ObsidianCard)
                                            .border(
                                                width = if (selected) 1.4.dp else 0.9.dp,
                                                color = if (selected) PureWhite else GlassSoftRim,
                                                shape = RoundedCornerShape(12.dp)
                                            )
                                            .tvFocusHighlight(RoundedCornerShape(12.dp), PureWhite)
                                            .cinemaClickable(shape = RoundedCornerShape(12.dp), pressedScale = 0.95f) {
                                                onSelectEpisode(ep.season, ep.episode)
                                                onToggleAllEpisodes()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = ep.episode.toString().padStart(2, '0'),
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                                            ),
                                            color = if (selected) Color.Black else if (epWatched) LiveEmerald else TextSecondary
                                        )
                                        if (epWatched) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = "Episode watched",
                                                tint = if (selected) Color.Black else LiveEmerald,
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(4.dp)
                                                    .size(12.dp)
                                            )
                                        }
                                        if (epPartialFraction > 0.01f) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .fillMaxWidth(epPartialFraction.coerceIn(0f, 1f))
                                                    .height(3.dp)
                                                    .background(if (selected) Color.Black.copy(alpha = 0.78f) else CinemaRed)
                                            )
                                        }
                                    }
                                }
                                repeat(5 - rowEps.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesSeasonsDubsInlinePanel(
    seasons: List<SeasonInfo>,
    selectedSeason: Int,
    dubs: List<DubOption>,
    onSelectSeason: (SeasonInfo) -> Unit,
    onSelectDub: (DubOption) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianCard)
            .border(0.85.dp, GlassSoftRim, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("detail_seasons_dubs_panel"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (dubs.size > 1) {
            Text(
                text = "Audio & Dub (${dubs.size})",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                dubs.forEach { dub ->
                    val selected = dub.isCurrent
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) PureWhite else ObsidianSurfaceVariant,
                        border = BorderStroke(
                            width = if (selected) 1.2.dp else 0.8.dp,
                            color = if (selected) PureWhite else GlassSoftRim
                        ),
                        onClick = { if (!selected) onSelectDub(dub) },
                        modifier = Modifier
                            .tvFocusHighlight(RoundedCornerShape(50), PureWhite)
                            .testTag("inline_dub_${dub.label.lowercase().replace(' ', '_')}")
                    ) {
                        Text(
                            text = dub.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                fontSize = 12.5.sp
                            ),
                            color = if (selected) Color.Black else TextPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
        if (seasons.size > 1) {
            Text(
                text = "Seasons (${seasons.size})",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                seasons.forEach { se ->
                    val selected = se.seasonNumber == selectedSeason
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = if (selected) PureWhite else ObsidianSurfaceVariant,
                        border = BorderStroke(
                            width = if (selected) 1.2.dp else 0.8.dp,
                            color = if (selected) PureWhite else GlassSoftRim
                        ),
                        onClick = { if (!selected) onSelectSeason(se) },
                        modifier = Modifier
                            .tvFocusHighlight(RoundedCornerShape(11.dp), PureWhite)
                            .testTag("inline_season_${se.seasonNumber}")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = formatSeasonTitle(se),
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    fontSize = 12.5.sp
                                ),
                                color = if (selected) Color.Black else TextPrimary,
                                maxLines = 1
                            )
                            if (se.episodes.isNotEmpty()) {
                                Text(
                                    text = "${se.episodes.size} Ep",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (selected) Color.Black.copy(alpha = 0.72f) else TextMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailBottomTabsHeader(
    selectedBottomTab: Int,
    totalCommentCount: Int,
    onSelectTab: (Int) -> Unit,
    onPostComment: (String) -> Unit = {}
) {
    var postSheetOpen by remember { mutableStateOf(false) }
    var commentDraft by remember { mutableStateOf("") }
    Spacer(modifier = Modifier.height(14.dp))
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .tvFocusHighlight(RoundedCornerShape(8.dp))
                    .clickable { onSelectTab(0) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.detail_related),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = if (selectedBottomTab == 0) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 16.sp
                    ),
                    color = if (selectedBottomTab == 0) PureWhite else TextSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(if (selectedBottomTab == 0) CinemaRed else Color.Transparent)
                )
            }

            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .tvFocusHighlight(RoundedCornerShape(8.dp))
                    .clickable { onSelectTab(1) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    val countLabel = when {
                        totalCommentCount >= 1000 -> YouTubeFeedClient.formatCompactCount(totalCommentCount.toLong())
                        totalCommentCount >= 100 -> "99+"
                        else -> totalCommentCount.toString()
                    }
                    Text(
                        text = "${stringResource(R.string.detail_comments)} ($countLabel)",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = if (selectedBottomTab == 1) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 16.sp
                        ),
                        color = if (selectedBottomTab == 1) PureWhite else TextSecondary
                    )
                    if (totalCommentCount > 0) {
                        Box(
                            modifier = Modifier
                                .padding(start = 4.dp, top = 2.dp)
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(HotBadgeRed)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(if (selectedBottomTab == 1) CinemaRed else Color.Transparent)
                )
            }
            }
            if (selectedBottomTab == 1) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .tvFocusHighlight(CircleShape, PureWhite)
                        .clickable { postSheetOpen = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Post comment",
                        tint = Color(0xFF4F8EFF),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Post",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color(0xFF82B6FF)
                    )
                }
            }
        }
        HorizontalDivider(color = GlassSoftRim)
    }
    if (postSheetOpen) {
        ModalBottomSheet(
            onDismissRequest = { postSheetOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF101522),
            dragHandle = null
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Text(
                    text = "Write a comment",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = PureWhite
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = commentDraft,
                    onValueChange = { commentDraft = it },
                    placeholder = { Text("Share your thoughts…", color = TextMuted) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = PureWhite,
                        unfocusedTextColor = PureWhite,
                        focusedBorderColor = Color(0xFF4F8EFF),
                        unfocusedBorderColor = Color(0xFF2B3448),
                        cursorColor = Color(0xFF4F8EFF)
                    )
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Surface(
                        onClick = {
                            if (commentDraft.isNotBlank()) {
                                onPostComment(commentDraft)
                                commentDraft = ""
                                postSheetOpen = false
                            }
                        },
                        shape = CircleShape,
                        color = Color(0xFF2B5FD1)
                    ) {
                        Text(
                            text = "Post",
                            color = PureWhite,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
}

@Composable
internal fun FloatingDownloadCta(
    isPlayingOfflineNow: Boolean,
    currentDownloadRecord: DownloadedMediaItem?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val floatingIsDownloading = currentDownloadRecord?.isActive == true
    val floatingIsCompleted = currentDownloadRecord?.status == DownloadStatus.COMPLETED &&
        currentDownloadRecord.localFilePath.isNotBlank()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CinemaRed,
        shadowElevation = 4.dp,
        modifier = modifier
            .padding(bottom = 16.dp)
            .clip(RoundedCornerShape(14.dp))
            .tvFocusHighlight(RoundedCornerShape(14.dp), PureWhite)
            .clickable(onClick = onClick)
            .testTag("detail_floating_download_button")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 26.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when {
                isPlayingOfflineNow -> {
                    Icon(
                        imageVector = CinedorIcons.OfflinePin,
                        contentDescription = "Offline saved",
                        tint = PureWhite,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Offline Mode",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                }
                floatingIsDownloading -> {
                    CircularProgressIndicator(
                        color = PureWhite,
                        strokeWidth = 2.2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Downloading ${currentDownloadRecord?.progressPercent ?: 0}%",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                }
                floatingIsCompleted -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Play offline",
                        tint = PureWhite,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Play Offline",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                }
                else -> {
                    Icon(
                        imageVector = CinedorIcons.DownloadForOffline,
                        contentDescription = "Download video",
                        tint = PureWhite,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.detail_download),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                }
            }
        }
    }
}

@Composable
private fun PremiumResourceDropdownPill(
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
    testTag: String? = null,
    modifier: Modifier = Modifier
) {
    val pillRadius = if (compact) RoundedCornerShape(12.dp) else RoundedCornerShape(16.dp)
    val pillHeight = if (compact) 40.dp else 54.dp
    val bgBrush = if (highlighted) {
        Brush.verticalGradient(listOf(CinemaTintedSurface, ObsidianCard))
    } else if (compact) {
        Brush.verticalGradient(listOf(Color(0xFF141414), Color(0xFF0A0A0A)))
    } else {
        Brush.verticalGradient(listOf(ObsidianCard, ObsidianCard))
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(pillHeight)
            .clip(pillRadius)
            .background(bgBrush)
            .border(
                width = if (highlighted) 1.2.dp else 0.85.dp,
                color = if (highlighted) PureWhite.copy(alpha = 0.72f) else GlassSoftRim,
                shape = pillRadius
            )
            .tvFocusHighlight(pillRadius, PureWhite)
            .cinemaClickable(shape = pillRadius, pressedScale = 0.96f, onClick = onClick)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 9.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 24.dp else 34.dp)
                    .clip(RoundedCornerShape(if (compact) 7.dp else 10.dp))
                    .background(if (compact) Color.White.copy(alpha = 0.10f) else ObsidianSurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = PureWhite,
                    modifier = Modifier.size(if (compact) 14.dp else 18.dp)
                )
            }
            Spacer(modifier = Modifier.width(if (compact) 7.dp else 8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = if (compact) 12.5.sp else 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = PureWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(if (compact) 16.dp else 18.dp)
            )
        }
    }
}

@Composable
private fun ResourceSelectorChip(
    icon: ImageVector? = null,
    label: String,
    highlighted: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
    testTag: String? = null,
    modifier: Modifier = Modifier
) {
    val chipRadius = if (compact) RoundedCornerShape(12.dp) else RoundedCornerShape(14.dp)
    val bgBrush = if (highlighted) {
        Brush.verticalGradient(listOf(CinemaTintedSurface, ObsidianCard))
    } else if (compact) {
        Brush.verticalGradient(listOf(Color(0xFF141414), Color(0xFF0A0A0A)))
    } else {
        Brush.verticalGradient(listOf(ObsidianCard, ObsidianCard))
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .then(if (compact) Modifier.height(40.dp) else Modifier.heightIn(min = 48.dp))
            .clip(chipRadius)
            .background(bgBrush)
            .border(
                width = if (highlighted) 1.2.dp else 0.85.dp,
                color = if (highlighted) PureWhite.copy(alpha = 0.72f) else GlassSoftRim,
                shape = chipRadius
            )
            .tvFocusHighlight(chipRadius, PureWhite)
            .cinemaClickable(shape = chipRadius, pressedScale = 0.96f, onClick = onClick)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 9.dp else 12.dp, vertical = if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 6.dp)
        ) {
            if (icon != null) {
                if (compact) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color.White.copy(alpha = 0.10f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = PureWhite,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                } else {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = PureWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = if (compact) 12.5.sp else 13.sp,
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = PureWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun PremiumActionPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    compact: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val pillRadius = RoundedCornerShape(12.dp)
    val bgColor = if (active) PureWhite else ObsidianCard
    val borderColor = if (active) PureWhite else GlassHairline

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(if (compact) 54.dp else 46.dp)
            .clip(pillRadius)
            .background(bgColor)
            .border(
                width = if (active) 1.dp else 0.75.dp,
                color = borderColor,
                shape = pillRadius
            )
            .tvFocusHighlight(pillRadius, PureWhite)
            .cinemaClickable(shape = pillRadius, pressedScale = if (compact) 0.96f else 1f, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        if (compact) {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) OnPureWhite else PureWhite,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 11.sp,
                        letterSpacing = 0.1.sp
                    ),
                    color = if (active) OnPureWhite else TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) OnPureWhite else PureWhite,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = 12.8.sp,
                        letterSpacing = 0.05.sp
                    ),
                    color = if (active) OnPureWhite else PureWhite,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CompactUtilityPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    val bgColor = if (active) PureWhite else ObsidianSurface
    val borderColor = if (active) PureWhite else GlassHairline
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(38.dp)
            .clip(shape)
            .background(bgColor)
            .border(
                width = if (active) 1.dp else 0.75.dp,
                color = borderColor,
                shape = shape
            )
            .tvFocusHighlight(shape, PureWhite)
            .cinemaClickable(shape = shape, pressedScale = 1f, onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) OnPureWhite else PureWhite.copy(alpha = 0.86f),
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold,
                    fontSize = 11.8.sp
                ),
                color = if (active) OnPureWhite else PureWhite.copy(alpha = 0.90f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun CommentCard(comment: CommentItem) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianCard,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .border(0.65.dp, GlassSoftRim, RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(ObsidianSurfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (comment.avatarUrl.isNotBlank()) {
                    AsyncImage(
                        model = comment.avatarUrl,
                        contentDescription = comment.author,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = comment.author.take(1).uppercase().ifBlank { "C" },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = comment.author,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (comment.timeText.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = comment.timeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = comment.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                val likesLabel = comment.likesText.ifBlank {
                    if (comment.likes > 0) YouTubeFeedClient.formatCompactCount(comment.likes.toLong()) else ""
                }
                if (likesLabel.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "♥ $likesLabel",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }
    }
}
