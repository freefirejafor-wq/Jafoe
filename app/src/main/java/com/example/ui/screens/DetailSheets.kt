package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import android.os.Environment
import android.os.StatFs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.model.BrandSanitizer
import com.example.data.model.CastMember
import com.example.data.model.DubOption
import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaDetail
import com.example.data.model.MediaItem
import com.example.data.model.SeasonInfo
import com.example.data.model.StaffDetail
import com.example.data.model.StreamOption
import com.example.ui.components.CinedorPosterImage
import com.example.ui.components.HardwareCodecCapabilities
import com.example.ui.components.PosterCard
import com.example.ui.components.tvFocusHighlight
import com.example.data.local.formatBytesDisplay
import com.example.data.remote.CinePulseJsonParser
import com.example.data.remote.StreamSizeInfo
import com.example.data.remote.StreamSizeProbe
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSoftRim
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
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.UiState

@Composable
internal fun ResourceInfoDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = {
            Text(
                text = "About Resources",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Text(
                text = "Resources show the media stream, audio dub, and resolution currently loaded for playback. Use the Quality or Audio selector to switch anytime.",
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
            ) {
                Text("Got it", color = PureWhite, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StreamQualitySheet(
    streams: List<StreamOption>,
    selectedStream: StreamOption?,
    onSelectStream: (StreamOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
                .testTag("select_quality_sheet")
        ) {
            SheetHeaderRow(title = "Select Stream Quality", onClose = onDismiss)
            HorizontalDivider(color = GlassSoftRim, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val orderedStreams = remember(streams) {
                    streams.sortedWith(
                        compareByDescending<StreamOption> { HardwareCodecCapabilities.extractStreamHeight(it) }
                            .thenByDescending { it.label.contains("Fast", ignoreCase = true) }
                            .thenByDescending { it.format.equals("HLS", ignoreCase = true) }
                    )
                }
                orderedStreams.forEach { opt ->
                    val isSelected = selectedStream?.url == opt.url
                    val is4kOpt = HardwareCodecCapabilities.extractStreamHeight(opt) >= 2160
                    val cleanLabel = BrandSanitizer.cleanStreamLabel(
                        raw = opt.label,
                        quality = opt.quality,
                        format = opt.format
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) ObsidianSurfaceVariant else ObsidianCard)
                            .border(
                                width = 0.85.dp,
                                color = when {
                                    isSelected -> PureWhite.copy(alpha = 0.55f)
                                    is4kOpt -> Color(0x88F5B82E)
                                    else -> GlassSoftRim
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                            .tvFocusHighlight(RoundedCornerShape(12.dp))
                            .clickable {
                                onSelectStream(opt)
                                onDismiss()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(
                                        when {
                                            isSelected -> PureWhite
                                            is4kOpt -> Color(0xFFF5B82E)
                                            else -> ObsidianSurface
                                        }
                                    )
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = if (is4kOpt) "4K" else opt.quality.ifBlank { "HD" },
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = if (isSelected || is4kOpt) Color(0xFF0B0E14) else PureWhite
                                )
                            }
                            Column {
                                Text(
                                    text = cleanLabel,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) PureWhite else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = listOf(opt.format, opt.audioLanguage, opt.sizeText)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" • ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected quality",
                                tint = PureWhite,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LanguageDubSheet(
    dubs: List<DubOption>,
    onSelectDub: (DubOption) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 26.dp)
                .testTag("select_language_sheet")
        ) {
            SheetHeaderRow(
                title = "Select language",
                closeTestTag = "close_select_language_sheet",
                onClose = onDismiss
            )
            HorizontalDivider(color = GlassSoftRim, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(16.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                dubs.forEach { dub ->
                    val isSelected = dub.isCurrent
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) ObsidianSurfaceVariant else ObsidianCard)
                            .border(
                                width = 0.85.dp,
                                color = if (isSelected) PureWhite.copy(alpha = 0.55f) else GlassSoftRim,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .tvFocusHighlight(RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                if (!isSelected) onSelectDub(dub)
                            }
                            .padding(horizontal = 16.dp)
                            .testTag("dub_option_${dub.label.lowercase().replace(" ", "_")}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = dub.label,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            color = if (isSelected) PureWhite else TextPrimary
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected language",
                                tint = PureWhite,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeasonPickerSheet(
    seasons: List<SeasonInfo>,
    selectedSeason: Int,
    onSelectSeason: (SeasonInfo) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 26.dp)
                .testTag("select_season_sheet")
        ) {
            SheetHeaderRow(
                title = "Select season (${seasons.size})",
                closeTestTag = "close_select_season_sheet",
                onClose = onDismiss
            )
            HorizontalDivider(color = GlassSoftRim, thickness = 0.8.dp)
            Spacer(modifier = Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                seasons.forEach { se ->
                    val isSelected = se.seasonNumber == selectedSeason
                    val paddedTitle = formatSeasonTitle(se)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) ObsidianSurfaceVariant else ObsidianCard)
                            .border(
                                width = 0.85.dp,
                                color = if (isSelected) PureWhite.copy(alpha = 0.55f) else GlassSoftRim,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .tvFocusHighlight(RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                if (!isSelected) onSelectSeason(se)
                            }
                            .padding(horizontal = 16.dp)
                            .testTag("season_option_${se.seasonNumber}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = paddedTitle,
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = 15.sp
                                ),
                                color = if (isSelected) PureWhite else TextPrimary
                            )
                            Text(
                                text = "• ${se.episodes.size} Ep${if (se.episodes.size != 1) "s" else ""}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isSelected) PureWhite.copy(alpha = 0.82f) else TextSecondary
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Selected season",
                                tint = PureWhite,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadQualitySheet(
    title: String,
    posterUrl: String = "",
    isMovie: Boolean,
    season: Int,
    episode: Int,
    episodes: List<EpisodeInfo> = emptyList(),
    dubOptions: List<DubOption> = emptyList(),
    currentDubLabel: String = "",
    defaultSelectAll: Boolean = false,
    isTvDevice: Boolean = false,
    isStreamLoading: Boolean,
    downloadableStreams: List<StreamOption>,
    onDownloadStream: (StreamOption, Boolean) -> Unit,
    onDownloadSelectedEpisodes: (Set<Int>, String, Boolean) -> Unit = { _, _, _ -> },
    onDownloadWithDubs: (List<DubOption>, Set<Int>, String, Boolean) -> Unit = { _, _, _, _ -> },
    onRetryStream: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val dlLocationPrefs = remember(context) {
        context.applicationContext.getSharedPreferences("cinenova_download_prefs", android.content.Context.MODE_PRIVATE)
    }
    var saveToGallery by remember(isTvDevice) {
        mutableStateOf(
            if (isTvDevice) false else dlLocationPrefs.getBoolean("save_to_gallery", true)
        )
    }

    // Multi-select Audio / Dub picker (user can pick 1 dub OR 2+ dubs e.g. Hindi + English)
    val availableDubs = remember(dubOptions) {
        dubOptions.distinctBy { it.label.trim().lowercase() }
    }
    val currentDub = remember(availableDubs, currentDubLabel) {
        availableDubs.firstOrNull { it.isCurrent }
            ?: availableDubs.firstOrNull { currentDubLabel.isNotBlank() && it.label.equals(currentDubLabel, ignoreCase = true) }
            ?: availableDubs.firstOrNull()
    }
    var selectedDubLabels by remember(availableDubs, currentDub) {
        mutableStateOf(
            currentDub?.label?.let { setOf(it) } ?: emptySet()
        )
    }
    val selectedDubList = remember(availableDubs, selectedDubLabels) {
        availableDubs.filter { it.label in selectedDubLabels }
    }
    val isCustomDubSelection = availableDubs.size > 1 && (
        selectedDubList.size > 1 ||
            (selectedDubList.size == 1 && currentDub != null &&
                !selectedDubList.first().label.equals(currentDub.label, ignoreCase = true))
        )

    val showEpisodePicker = !isMovie && episodes.size > 1
    var multiSelectMode by remember(episodes, episode, defaultSelectAll) {
        mutableStateOf(showEpisodePicker && defaultSelectAll)
    }
    var selectedEpisodes by remember(episodes, episode, defaultSelectAll) {
        mutableStateOf(
            if (showEpisodePicker && defaultSelectAll) {
                episodes.map { it.episode }.toSet()
            } else {
                setOf(episode)
            }
        )
    }
    val allSelected = showEpisodePicker && selectedEpisodes.size == episodes.size
    val isBatchMode = isCustomDubSelection || (showEpisodePicker && (selectedEpisodes.size > 1 || (selectedEpisodes.size == 1 && !selectedEpisodes.contains(episode))))

    // Real device free storage computed asynchronously off the main thread
    var freeStorageBytes by remember { mutableStateOf(-1L) }
    LaunchedEffect(context) {
        freeStorageBytes = withContext(Dispatchers.IO) {
            runCatching {
                val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
                StatFs(base.absolutePath).availableBytes
            }.getOrDefault(-1L)
        }
    }
    val freeStorageLabel = remember(freeStorageBytes) {
        if (freeStorageBytes >= 0L) formatBytesDisplay(freeStorageBytes) else ""
    }
    val freeStorageColor = when {
        freeStorageBytes < 0L -> TextSecondary
        freeStorageBytes < 500L * 1024L * 1024L -> Color(0xFFE0626E)
        freeStorageBytes < 3L * 1024L * 1024L * 1024L -> CinemaGold
        else -> LiveEmerald
    }

    // Real HTTP HEAD / Content-Range & HLS segment size probing (bounded to 3 concurrent probes)
    val probedSizes = remember { mutableStateMapOf<String, StreamSizeInfo>() }
    val probingUrls = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(downloadableStreams) {
        val probeSemaphore = kotlinx.coroutines.sync.Semaphore(3)
        downloadableStreams.forEach { opt ->
            val key = opt.url.trim()
            if (key.isNotBlank() && !probedSizes.containsKey(key) && probingUrls[key] != true) {
                probingUrls[key] = true
                launch {
                    try {
                        val info = probeSemaphore.acquire().let {
                            try {
                                withContext(Dispatchers.IO) {
                                    runCatching { StreamSizeProbe.probeStreamSize(opt) }
                                        .getOrElse { StreamSizeInfo(isUnavailable = true, label = "Size N/A") }
                                }
                            } finally {
                                probeSemaphore.release()
                            }
                        }
                        probedSizes[key] = info
                    } finally {
                        probingUrls[key] = false
                    }
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E1016),
        contentColor = TextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(42.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.24f))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 16.dp)
        ) {
            // Pro Cinema Download Header Card with Poster Thumbnail + Free Storage Badge
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF151923),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(
                                    CinemaRed.copy(alpha = 0.12f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (posterUrl.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .size(width = 44.dp, height = 58.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianSurface)
                                .border(0.7.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                        ) {
                            CinedorPosterImage(
                                primaryUrl = posterUrl,
                                title = title,
                                targetWidthPx = 120,
                                targetHeightPx = 160,
                                showTitleOnError = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(CinemaRed.copy(alpha = 0.18f))
                                .border(0.8.dp, CinemaRed.copy(alpha = 0.45f), RoundedCornerShape(13.dp))
                        ) {
                            Icon(
                                imageVector = CinedorIcons.Download,
                                contentDescription = null,
                                tint = PureWhite,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                letterSpacing = (-0.2).sp
                            ),
                            color = PureWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val epLabel = when {
                            isMovie -> "Full Movie"
                            selectedEpisodes.size > 1 -> "S${season.toString().padStart(2, '0')} • ${selectedEpisodes.size} Episodes"
                            else -> "S${season.toString().padStart(2, '0')} • Ep ${(selectedEpisodes.firstOrNull() ?: episode).toString().padStart(2, '0')}"
                        }
                        val dubSubtitle = when {
                            selectedDubList.size > 1 -> "${selectedDubList.size} Dubs"
                            selectedDubList.size == 1 -> selectedDubList.first().label
                            currentDubLabel.isNotBlank() -> currentDubLabel
                            else -> "Original Audio"
                        }
                        Text(
                            text = "$epLabel • $dubSubtitle",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (freeStorageLabel.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(freeStorageColor)
                                )
                                Text(
                                    text = "$freeStorageLabel available • Original file size",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 10.5.sp
                                    ),
                                    color = freeStorageColor
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.07f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close download sheet",
                            tint = TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Sleek Save Location Switcher (Phone Gallery vs Private Vault — strictly 1× Original MB)
            if (!isTvDevice) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF151923),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.75.dp, Color.White.copy(alpha = 0.09f), RoundedCornerShape(14.dp))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        listOf(
                            Triple(true, "Phone Storage", "Download/CineNova • MX / VLC"),
                            Triple(false, "In-App Vault", "Private Offline • 1× Size")
                        ).forEach { (isGalleryOption, mainTitle, subHint) ->
                            val selected = saveToGallery == isGalleryOption
                            Surface(
                                onClick = {
                                    saveToGallery = isGalleryOption
                                    dlLocationPrefs.edit().putBoolean("save_to_gallery", isGalleryOption).apply()
                                },
                                shape = RoundedCornerShape(11.dp),
                                color = if (selected) PureWhite else Color.Transparent,
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = mainTitle,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        ),
                                        color = if (selected) OnPureWhite else TextPrimary
                                    )
                                    Text(
                                        text = subHint,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 9.5.sp,
                                            letterSpacing = 0.1.sp
                                        ),
                                        color = if (selected) OnPureWhite.copy(alpha = 0.68f) else TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Multi-Dub / Audio Selector (select 1 dub OR 2+ dubs to download together!)
            if (availableDubs.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "AUDIO / DUB LANGUAGE",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            fontSize = 10.sp
                        ),
                        color = TextMuted
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selectedDubList.size >= 2) LiveEmerald.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f),
                        modifier = Modifier.border(
                            0.6.dp,
                            if (selectedDubList.size >= 2) LiveEmerald.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.10f),
                            RoundedCornerShape(50)
                        )
                    ) {
                        Text(
                            text = if (selectedDubList.size >= 2) {
                                "${selectedDubList.size} Dubs Selected"
                            } else {
                                "Tap 2+ for Multi-Dub"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.5.sp
                            ),
                            color = if (selectedDubList.size >= 2) LiveEmerald else TextSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(
                        availableDubs,
                        key = { idx, dub -> "dl_dub_${dub.subjectId}_${dub.label}_$idx" }
                    ) { _, dub ->
                        val picked = dub.label in selectedDubLabels
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = if (picked) CinemaRed else Color(0xFF171B26),
                            modifier = Modifier
                                .clip(RoundedCornerShape(11.dp))
                                .border(
                                    width = 0.85.dp,
                                    color = if (picked) CinemaRed else Color.White.copy(alpha = 0.12f),
                                    shape = RoundedCornerShape(11.dp)
                                )
                                .tvFocusHighlight(RoundedCornerShape(11.dp))
                                .clickable {
                                    selectedDubLabels = if (picked) {
                                        (selectedDubLabels - dub.label).ifEmpty { setOf(dub.label) }
                                    } else {
                                        selectedDubLabels + dub.label
                                    }
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                if (picked) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = PureWhite,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                Text(
                                    text = dub.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 12.sp
                                    ),
                                    color = if (picked) PureWhite else TextPrimary
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            // Inline Episode selector + All Ep toggle for series
            if (showEpisodePicker) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "SELECT EPISODES",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            fontSize = 10.sp
                        ),
                        color = TextMuted
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (multiSelectMode && !allSelected) CinemaRed else Color(0xFF171B26),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(
                                    0.75.dp,
                                    if (multiSelectMode && !allSelected) CinemaRed else Color.White.copy(alpha = 0.12f),
                                    RoundedCornerShape(50)
                                )
                                .tvFocusHighlight(RoundedCornerShape(50))
                                .clickable {
                                    multiSelectMode = !multiSelectMode
                                    if (!multiSelectMode && selectedEpisodes.size > 1) {
                                        selectedEpisodes = setOf(selectedEpisodes.minOrNull() ?: episode)
                                    }
                                }
                        ) {
                            Text(
                                text = if (multiSelectMode) "✓ Multi" else "Multi",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = PureWhite,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (allSelected) PureWhite else Color(0xFF171B26),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(
                                    0.75.dp,
                                    if (allSelected) PureWhite else Color.White.copy(alpha = 0.12f),
                                    RoundedCornerShape(50)
                                )
                                .tvFocusHighlight(RoundedCornerShape(50))
                                .clickable {
                                    if (allSelected) {
                                        multiSelectMode = false
                                        selectedEpisodes = setOf(episode)
                                    } else {
                                        multiSelectMode = true
                                        selectedEpisodes = episodes.map { it.episode }.toSet()
                                    }
                                }
                        ) {
                            Text(
                                text = if (allSelected) "✓ All Ep (${episodes.size})" else "All Ep (${episodes.size})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (allSelected) OnPureWhite else PureWhite,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(7.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    itemsIndexed(
                        episodes,
                        key = { idx, ep -> "dl_ep_${ep.season}_${ep.episode}_$idx" }
                    ) { _, ep ->
                        val picked = ep.episode in selectedEpisodes
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = if (picked) PureWhite else Color(0xFF171B26),
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .border(
                                    0.75.dp,
                                    if (picked) PureWhite else Color.White.copy(alpha = 0.11f),
                                    RoundedCornerShape(9.dp)
                                )
                                .tvFocusHighlight(RoundedCornerShape(9.dp))
                                .clickable {
                                    selectedEpisodes = if (multiSelectMode) {
                                        if (picked) {
                                            (selectedEpisodes - ep.episode).ifEmpty { setOf(ep.episode) }
                                        } else {
                                            selectedEpisodes + ep.episode
                                        }
                                    } else {
                                        setOf(ep.episode)
                                    }
                                }
                        ) {
                            Text(
                                text = String.format(java.util.Locale.US, "%02d", ep.episode),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (picked) OnPureWhite else TextPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            when {
                isStreamLoading && downloadableStreams.isEmpty() && !isBatchMode -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = PureWhite,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Loading available video qualities…", color = TextSecondary)
                    }
                }

                downloadableStreams.isEmpty() && !isBatchMode -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFF151923),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "No downloadable stream loaded yet",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Tap Refresh Stream to fetch available MP4 / HLS resolutions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(11.dp))
                                    .background(PureWhite)
                                    .tvFocusHighlight(RoundedCornerShape(11.dp))
                                    .clickable {
                                        onDismiss()
                                        onRetryStream()
                                    }
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "Refresh Stream",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = OnPureWhite
                                )
                            }
                        }
                    }
                }

                isBatchMode -> {
                    val batchQualities = listOf("1080p", "720p", "480p", "Auto")
                    val dubCount = selectedDubList.size.coerceAtLeast(1)
                    val epCount = if (isMovie) 1 else selectedEpisodes.size.coerceAtLeast(1)
                    val totalFiles = dubCount * epCount
                    val dubNamesJoined = selectedDubList.joinToString(" + ") { it.label }

                    fun estimateBatchSizeHint(q: String): String {
                        val targetH = when (q) {
                            "1080p" -> 1080
                            "720p" -> 720
                            "480p" -> 480
                            else -> 0
                        }
                        val matching = if (targetH > 0) {
                            downloadableStreams.filter {
                                com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(it) in (targetH - 80)..(targetH + 80)
                            }
                        } else {
                            downloadableStreams
                        }
                        val bestBytes = matching
                            .mapNotNull { opt ->
                                val probed = probedSizes[opt.url.trim()]?.bytes?.takeIf { it > 0L }
                                probed ?: StreamSizeProbe.parseSizeTextToBytes(opt.sizeText).takeIf { it > 0L }
                            }
                            .minOrNull()
                            ?: return ""
                        val perFile = formatBytesDisplay(bestBytes)
                        return if (totalFiles > 1) {
                            val total = formatBytesDisplay(bestBytes * totalFiles)
                            " · ~$perFile/file (~$total total)"
                        } else {
                            " · ~$perFile"
                        }
                    }

                    Text(
                        text = if (isCustomDubSelection) {
                            "SELECT QUALITY FOR $dubNamesJoined".uppercase()
                        } else {
                            "SELECT BATCH QUALITY (${selectedEpisodes.size} EPISODES)"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            fontSize = 10.sp
                        ),
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        batchQualities.forEach { q ->
                            val sizeHint = estimateBatchSizeHint(q)
                            val baseDesc = when (q) {
                                "1080p" -> "Full HD • Crisp original file"
                                "720p" -> "HD • Balanced size & clarity"
                                "480p" -> "SD • Fastest download"
                                else -> "Best available original quality"
                            }
                            val isAccent = q == "1080p"
                            val badgeBg = when (q) {
                                "1080p" -> Color(0xFF2B1216)
                                "720p" -> Color(0xFF0E2920)
                                else -> Color(0xFF1E2230)
                            }
                            val badgeFg = when (q) {
                                "1080p" -> Color(0xFFFF7A82)
                                "720p" -> LiveEmerald
                                else -> TextPrimary
                            }
                            val actionTitle = when {
                                isCustomDubSelection && isMovie ->
                                    if (dubCount > 1) "Download $dubCount Dubs ($dubNamesJoined)"
                                    else "Download $dubNamesJoined"
                                isCustomDubSelection ->
                                    "Download $dubCount Dub${if (dubCount > 1) "s" else ""} × $epCount Ep"
                                else ->
                                    "Download $epCount Episodes"
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Color(0xFF151923),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(
                                        0.75.dp,
                                        if (isAccent) CinemaRed.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.09f),
                                        RoundedCornerShape(16.dp)
                                    )
                                    .tvFocusHighlight(RoundedCornerShape(16.dp))
                                    .clickable {
                                        onDismiss()
                                        if (isCustomDubSelection) {
                                            onDownloadWithDubs(selectedDubList, selectedEpisodes, q, saveToGallery)
                                        } else {
                                            onDownloadSelectedEpisodes(selectedEpisodes, q, saveToGallery)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .width(56.dp)
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(badgeBg)
                                            .border(0.75.dp, badgeFg.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                    ) {
                                        Text(
                                            text = q,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 11.5.sp
                                            ),
                                            color = badgeFg
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = actionTitle,
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.5.sp
                                            ),
                                            color = PureWhite,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = baseDesc + sizeHint,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(if (isAccent) CinemaRed else Color.White.copy(alpha = 0.09f))
                                            .border(
                                                0.7.dp,
                                                if (isAccent) CinemaRed else Color.White.copy(alpha = 0.14f),
                                                CircleShape
                                            )
                                    ) {
                                        Icon(
                                            imageVector = CinedorIcons.Download,
                                            contentDescription = "Download $q",
                                            tint = PureWhite,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    fun resolvedBytesFor(opt: StreamOption): Long {
                        val probed = probedSizes[opt.url.trim()]?.bytes ?: -1L
                        if (probed > 0L) return probed
                        return StreamSizeProbe.parseSizeTextToBytes(opt.sizeText)
                    }
                    val sortedDownloadable = downloadableStreams.sortedWith(
                        compareByDescending<StreamOption> { opt ->
                            val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(opt)
                            when {
                                h >= 2100 -> 2160
                                h >= 1400 -> 1440
                                h >= 1000 -> 1080
                                h >= 680 -> 720
                                h >= 440 -> 480
                                h >= 300 -> 360
                                else -> 720
                            }
                        }.thenBy { StreamSizeProbe.isHlsStream(it) }
                            .thenBy { opt ->
                                val b = resolvedBytesFor(opt)
                                if (b > 0L) b else Long.MAX_VALUE
                            }
                    )
                    val bucketSizes = sortedDownloadable.groupBy { opt ->
                        val h = com.example.ui.components.HardwareCodecCapabilities.extractStreamHeight(opt)
                        when {
                            h >= 2100 -> 2160
                            h >= 1000 -> 1080
                            h >= 680 -> 720
                            h >= 440 -> 480
                            else -> 360
                        }
                    }.mapValues { (_, list) ->
                        list.map { resolvedBytesFor(it) }.filter { it > 0L }
                    }
                    val highResStreams = sortedDownloadable.filter { opt ->
                        val q = opt.quality.lowercase()
                        "2160" in q || "4k" in q || "1080" in q
                    }
                    val standardStreams = sortedDownloadable.filterNot { opt ->
                        val q = opt.quality.lowercase()
                        "2160" in q || "4k" in q || "1080" in q
                    }
                    val has4k = highResStreams.any { "2160" in it.quality.lowercase() || "4k" in it.quality.lowercase() }
                    val has720 = standardStreams.any { "720" in it.quality.lowercase() }

                    @Composable
                    fun SectionLabel(text: String, count: Int) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = text,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.9.sp,
                                    fontSize = 10.sp
                                ),
                                color = TextMuted
                            )
                            Text(
                                text = "$count",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                ),
                                color = TextMuted.copy(alpha = 0.7f)
                            )
                        }
                    }

                    @Composable
                    fun DownloadStreamCard(opt: StreamOption) {
                        val urlKey = opt.url.trim()
                        val sizeInfo = probedSizes[urlKey]
                        val isProbing = probingUrls[urlKey] == true || sizeInfo == null
                        val isHls = StreamSizeProbe.isHlsStream(opt)
                        val isProtected = sizeInfo?.isEncrypted == true
                        val realBytes = sizeInfo?.bytes ?: -1L
                        val effectiveBytes = if (realBytes > 0L) realBytes else StreamSizeProbe.parseSizeTextToBytes(opt.sizeText)
                        val isLargeFile = effectiveBytes >= 1_800L * 1024L * 1024L
                        val qLower = opt.quality.lowercase()
                        val labelLower = opt.label.lowercase()
                        val is4k = "2160" in qLower || "4k" in qLower
                        val is1080 = "1080" in qLower
                        val is720 = "720" in qLower
                        val resBucket = when {
                            is4k -> 2160
                            is1080 -> 1080
                            is720 -> 720
                            "480" in qLower -> 480
                            else -> 360
                        }
                        val siblings = bucketSizes[resBucket].orEmpty()
                        val minSibling = siblings.minOrNull() ?: -1L
                        val maxSibling = siblings.maxOrNull() ?: -1L
                        val isCompactOption = "hevc" in labelLower || "compact" in labelLower || "265" in labelLower ||
                            (effectiveBytes > 0L && minSibling > 0L && maxSibling > minSibling * 13 / 10 && effectiveBytes <= minSibling * 11 / 10)
                        val isHighBitrateOption = !isCompactOption && (
                            (effectiveBytes > 0L && minSibling > 0L && effectiveBytes >= minSibling * 14 / 10) ||
                                (is720 && effectiveBytes >= 900L * 1024L * 1024L)
                            )

                        val badgeBg = when {
                            is4k -> Color(0xFF2B210B)
                            is1080 -> Color(0xFF2B1216)
                            is720 -> Color(0xFF0E2920)
                            else -> Color(0xFF1E2230)
                        }
                        val badgeRim = when {
                            is4k -> CinemaGold.copy(alpha = 0.52f)
                            is1080 -> CinemaRed.copy(alpha = 0.48f)
                            is720 -> LiveEmerald.copy(alpha = 0.42f)
                            else -> Color.White.copy(alpha = 0.14f)
                        }
                        val badgeFg = when {
                            is4k -> CinemaGold
                            is1080 -> Color(0xFFFF7A82)
                            is720 -> LiveEmerald
                            else -> TextPrimary
                        }

                        val display = remember(opt.label, opt.quality, opt.format, opt.audioLanguage) {
                            formatDownloadRowCopy(opt)
                        }

                        val formatLabel = when {
                            isHls -> "HLS"
                            opt.format.isNotBlank() -> opt.format.uppercase()
                            else -> "MP4"
                        }

                        val sizeBadgeText = when {
                            isProbing || sizeInfo == null -> "Checking…"
                            isProtected -> "Protected"
                            sizeInfo.isUnavailable -> if (opt.sizeText.isNotBlank()) opt.sizeText else "Size N/A"
                            sizeInfo.isEstimate -> sizeInfo.label
                            else -> sizeInfo.label
                        }

                        val sizeBadgeColor = when {
                            isProtected -> Color(0xFFE0626E)
                            isLargeFile -> CinemaGold
                            (sizeInfo?.bytes ?: -1L) > 0L -> LiveEmerald
                            else -> TextSecondary
                        }

                        val metaTail = buildList {
                            if (display.audioTag.isNotBlank()) add(display.audioTag)
                            add(formatLabel)
                            when {
                                isProtected -> add("DRM")
                                isCompactOption -> add("Data Saver")
                                isHighBitrateOption -> add("High Bitrate")
                                isLargeFile -> add("Large")
                            }
                        }.joinToString(" · ")

                        val cardRim = when {
                            isProtected -> Color(0x44E0626E)
                            is4k -> CinemaGold.copy(alpha = 0.28f)
                            is1080 -> CinemaRed.copy(alpha = 0.30f)
                            else -> Color.White.copy(alpha = 0.09f)
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF151923),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(0.75.dp, cardRim, RoundedCornerShape(16.dp))
                                .tvFocusHighlight(RoundedCornerShape(16.dp))
                                .clickable(enabled = !isProtected) {
                                    val enriched = if (realBytes > 0L && sizeInfo?.isEstimate == false) {
                                        opt.copy(sizeText = sizeInfo.label)
                                    } else {
                                        opt
                                    }
                                    onDismiss()
                                    onDownloadStream(enriched, saveToGallery)
                                }
                                .testTag("download_quality_${opt.quality}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .width(56.dp)
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(badgeBg)
                                        .border(0.75.dp, badgeRim, RoundedCornerShape(10.dp))
                                ) {
                                    Text(
                                        text = if (is4k) "4K" else opt.quality.ifBlank { "HD" },
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 11.5.sp,
                                            letterSpacing = 0.2.sp
                                        ),
                                        color = badgeFg,
                                        maxLines = 1
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = display.title,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.5.sp,
                                            letterSpacing = (-0.1).sp
                                        ),
                                        color = if (isProtected) TextMuted else PureWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = sizeBadgeColor.copy(alpha = 0.14f),
                                            modifier = Modifier.border(
                                                0.5.dp,
                                                sizeBadgeColor.copy(alpha = 0.28f),
                                                RoundedCornerShape(6.dp)
                                            )
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            ) {
                                                if (isProbing) {
                                                    CircularProgressIndicator(
                                                        color = TextSecondary,
                                                        strokeWidth = 1.5.dp,
                                                        modifier = Modifier.size(9.dp)
                                                    )
                                                }
                                                Text(
                                                    text = sizeBadgeText,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 10.sp
                                                    ),
                                                    color = sizeBadgeColor
                                                )
                                            }
                                        }
                                        Text(
                                            text = metaTail,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isProtected) Color.White.copy(alpha = 0.04f)
                                            else if (is1080 || is4k) CinemaRed
                                            else Color.White.copy(alpha = 0.09f)
                                        )
                                        .border(
                                            0.75.dp,
                                            if (isProtected) Color.Transparent
                                            else if (is1080 || is4k) CinemaRed
                                            else Color.White.copy(alpha = 0.15f),
                                            CircleShape
                                        )
                                ) {
                                    Icon(
                                        imageVector = if (isProtected) Icons.Rounded.Close else CinedorIcons.Download,
                                        contentDescription = "Download ${opt.quality}",
                                        tint = if (isProtected) TextMuted else PureWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (highResStreams.isNotEmpty()) {
                            SectionLabel(
                                text = if (has4k) "ULTRA & FULL HD • ORIGINAL SIZE" else "FULL HD • ORIGINAL SIZE",
                                count = highResStreams.size
                            )
                            highResStreams.forEach { opt -> DownloadStreamCard(opt) }
                        }
                        if (highResStreams.isNotEmpty() && standardStreams.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        if (standardStreams.isNotEmpty()) {
                            SectionLabel(
                                text = if (has720) "HD & SD • FAST DIRECT SAVE" else "DATA SAVER • DIRECT MP4",
                                count = standardStreams.size
                            )
                            standardStreams.forEach { opt -> DownloadStreamCard(opt) }
                        }
                    }
                }
            }
        }
    }
}

private data class DownloadRowCopy(
    val title: String,
    val audioTag: String
)

/**
 * Strips noisy bracketed language/audio suffixes from stream labels so download
 * rows stay crisp and never clip mid-bracket (e.g. "[H...").
 */
private fun formatDownloadRowCopy(opt: StreamOption): DownloadRowCopy {
    val rawClean = BrandSanitizer.cleanStreamLabel(
        raw = opt.label,
        quality = opt.quality,
        format = opt.format
    )
    // Extract compact audio tag if present in audioLanguage or raw label
    val combinedLower = "${opt.audioLanguage} $rawClean".lowercase()
    val audioTag = when {
        opt.audioLanguage.isNotBlank() && opt.audioLanguage.length <= 14 -> opt.audioLanguage.trim()
        "dual" in combinedLower -> "Dual"
        "multi" in combinedLower -> "Multi"
        "hindi" in combinedLower -> "Hindi"
        "bangla" in combinedLower || "bengali" in combinedLower -> "Bangla"
        "tamil" in combinedLower -> "Tamil"
        "telugu" in combinedLower -> "Telugu"
        "english" in combinedLower -> "Eng"
        else -> ""
    }

    // Remove bracketed fragments, trailing audio tokens, and collapse separators
    val strippedParts = rawClean
        .replace(Regex("""\[[^\]]*\]?"""), "")
        .replace(Regex("""\([^)]*\)?"""), "")
        .split("•", "|", "·")
        .map { it.trim() }
        .filter { part ->
            part.isNotBlank() &&
                !part.equals("dual", ignoreCase = true) &&
                !part.equals("multi", ignoreCase = true) &&
                !part.equals("dual audio", ignoreCase = true) &&
                !part.equals("hindi", ignoreCase = true) &&
                !part.equals("english", ignoreCase = true) &&
                !part.equals("bangla", ignoreCase = true) &&
                !part.equals("bengali", ignoreCase = true)
        }

    val title = if (strippedParts.isNotEmpty()) {
        strippedParts.take(2).joinToString(" • ")
    } else {
        val q = opt.quality.ifBlank { "HD" }
        "$q Stream"
    }
    return DownloadRowCopy(title = title, audioTag = audioTag)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StaffProfileSheet(
    staffState: UiState<StaffDetail>,
    onOpenRelated: (MediaItem) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            when (staffState) {
                is UiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = PureWhite)
                    }
                }

                is UiState.Error -> {
                    Text(
                        text = staffState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                }

                is UiState.Success -> {
                    val staff = staffState.data
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(ObsidianCard),
                            contentAlignment = Alignment.Center
                        ) {
                            if (staff.member.avatarUrl.isNotBlank()) {
                                AsyncImage(
                                    model = staff.member.avatarUrl,
                                    contentDescription = staff.member.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    text = staff.member.name.take(2).uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = staff.member.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            if (staff.member.role.isNotBlank()) {
                                Text(
                                    text = staff.member.role,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextSecondary
                                )
                            }
                        }
                    }

                    if (staff.bio.isNotBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = staff.bio,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Known For",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (staff.works.isEmpty()) {
                        Text(
                            text = "No filmography titles found yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            modifier = Modifier.padding(bottom = 16.dp)
                        )
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(bottom = 16.dp)
                        ) {
                            itemsIndexed(
                                staff.works.take(12),
                                key = { idx, work -> "work_${work.source}_${work.id}_$idx" }
                            ) { _, work ->
                                PosterCard(
                                    item = work,
                                    cardWidth = 114.dp,
                                    onClick = {
                                        onDismiss()
                                        onOpenRelated(work)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetHeaderRow(
    title: String,
    closeTestTag: String? = null,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            ),
            color = TextPrimary
        )
        IconButton(
            onClick = onClose,
            modifier = if (closeTestTag != null) Modifier.testTag(closeTestTag) else Modifier
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close",
                tint = TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MediaInfoSheet(
    displayItem: MediaItem,
    detail: MediaDetail?,
    isLoadingDetail: Boolean,
    onOpenStaff: (CastMember) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showPosterZoom by remember { mutableStateOf(false) }

    val resolvedItem = detail?.item ?: displayItem
    val posterUrl = resolvedItem.posterUrl.ifBlank { displayItem.posterUrl }.ifBlank { resolvedItem.backdropUrl }
    val synopsis = detail?.synopsis?.ifBlank { resolvedItem.description }?.ifBlank { displayItem.description }.orEmpty()
    val cast = detail?.cast.orEmpty()
    val metaParts = remember(resolvedItem, displayItem) {
        buildList {
            resolvedItem.year.ifBlank { displayItem.year }.takeIf { it.isNotBlank() }?.let { add(it) }
            resolvedItem.country.ifBlank { displayItem.country }.takeIf { it.isNotBlank() }?.let { add(it) }
            val genres = resolvedItem.genres.ifEmpty { displayItem.genres }.filter { it.isNotBlank() }
            if (genres.isNotEmpty()) add(genres.take(3).joinToString(", "))
        }
    }
    val ratingText = resolvedItem.rating.ifBlank { displayItem.rating }
    val infoFacts = remember(resolvedItem, displayItem, detail, ratingText) {
        buildList<Pair<String, String>> {
            val typeLabel = when {
                detail?.seasons?.isNotEmpty() == true -> "Series"
                resolvedItem.mediaType.name.isNotBlank() -> resolvedItem.mediaType.name
                    .lowercase()
                    .replaceFirstChar { it.uppercase() }
                else -> ""
            }
            if (typeLabel.isNotBlank()) add("Type" to typeLabel)
            if (ratingText.isNotBlank()) add("Rating" to ratingText)
            val year = resolvedItem.year.ifBlank { displayItem.year }
            if (year.isNotBlank()) add("Year" to year)
            val country = resolvedItem.country.ifBlank { displayItem.country }
            if (country.isNotBlank()) add("Country" to country)
            val seasonList = detail?.seasons.orEmpty()
            if (seasonList.isNotEmpty()) {
                val epCount = seasonList.sumOf { it.episodes.size }
                add("Seasons" to "${seasonList.size} • $epCount eps")
            }
            val dubLabels = detail?.dubs.orEmpty()
                .map { CinePulseJsonParser.sanitizeDubLabel(it.label) }
                .filter { it.isNotBlank() }
            val audioLabels = detail?.audioLanguages.orEmpty().filter { it.isNotBlank() }
            val audioText = (dubLabels + audioLabels).distinct().take(4).joinToString(", ")
            if (audioText.isNotBlank()) add("Audio" to audioText)
            val quality = resolvedItem.qualityBadge.ifBlank { displayItem.qualityBadge }
            if (quality.isNotBlank()) add("Quality" to quality)
            val release = resolvedItem.releaseDate.ifBlank { displayItem.releaseDate }
            if (release.isNotBlank()) add("Release" to release)
            val uploader = detail?.uploadedBy.orEmpty().trim()
            if (uploader.isNotBlank()) add("Source" to uploader)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = ObsidianBackground,
        contentColor = PureWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, bottom = 28.dp)
                .testTag("media_info_sheet")
        ) {
            // Top Poster + Title + Gold Rating + Close Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 78.dp, height = 108.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianCard)
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(10.dp))
                        .tvFocusHighlight(RoundedCornerShape(10.dp), CinemaRed)
                        .clickable(enabled = posterUrl.isNotBlank()) { showPosterZoom = true }
                        .testTag("media_info_poster_zoom")
                ) {
                    CinedorPosterImage(
                        primaryUrl = posterUrl,
                        fallbackUrl = resolvedItem.backdropUrl,
                        title = resolvedItem.title,
                        targetWidthPx = 280,
                        targetHeightPx = 400,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (posterUrl.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(5.dp)
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.68f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Zoom poster",
                                tint = PureWhite,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = resolvedItem.title.ifBlank { displayItem.title },
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 19.sp,
                                lineHeight = 24.sp
                            ),
                            color = PureWhite,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("media_info_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close info",
                                tint = TextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = CinedorIcons.Movie,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(15.dp)
                        )
                        if (ratingText.isNotBlank()) {
                            Text(
                                text = "|",
                                style = MaterialTheme.typography.labelMedium,
                                color = ObsidianBorder
                            )
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = CinemaGold,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = ratingText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp
                                ),
                                color = CinemaGold
                            )
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = "|",
                                style = MaterialTheme.typography.labelMedium,
                                color = ObsidianBorder
                            )
                            Text(
                                text = metaParts.joinToString(" | "),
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
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Info Synopsis Section
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(18.dp)
                        .clip(CircleShape)
                        .background(PureWhite)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Info",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp
                    ),
                    color = PureWhite
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (isLoadingDetail && synopsis.isBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 8.dp)
                ) {
                    CircularProgressIndicator(
                        color = PureWhite,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Loading story & cast info…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            } else {
                Text(
                    text = synopsis.ifBlank {
                        metaParts.joinToString(" • ").ifBlank { "No synopsis available yet for this title." }
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp
                    ),
                    color = TextSecondary
                )
            }

            if (infoFacts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(18.dp)
                            .clip(CircleShape)
                            .background(CinemaRed)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Details",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        ),
                        color = PureWhite
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianCard)
                        .border(0.85.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("media_info_details_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    infoFacts.chunked(2).forEach { factRow ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            factRow.forEach { (label, value) ->
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                        color = TextMuted
                                    )
                                    Text(
                                        text = value,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.5.sp
                                        ),
                                        color = PureWhite,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (factRow.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            // Movie / Series Scene Gallery (from MovieBox official `subject.stills`)
            val sceneStills = detail?.stills.orEmpty()
            if (sceneStills.isNotEmpty() && com.example.data.remote.RemoteHotPatchRuntime.enableSceneGallery) {
                Spacer(modifier = Modifier.height(22.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(18.dp)
                            .clip(CircleShape)
                            .background(CinemaRed)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Scenes & Stills (${sceneStills.size})",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        ),
                        color = PureWhite
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    sceneStills.forEach { stillUrl ->
                        Box(
                            modifier = Modifier
                                .size(width = 210.dp, height = 118.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ObsidianCard)
                                .border(0.8.dp, ObsidianBorder, RoundedCornerShape(12.dp))
                        ) {
                            CinedorPosterImage(
                                primaryUrl = stillUrl,
                                fallbackUrl = resolvedItem.backdropUrl,
                                title = resolvedItem.title,
                                targetWidthPx = 420,
                                targetHeightPx = 236,
                                showTitleOnError = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            // Starring (N) 4-Column Portrait Cast Grid (matching reference screenshot)
            if (cast.isNotEmpty()) {
                Spacer(modifier = Modifier.height(26.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(18.dp)
                            .clip(CircleShape)
                            .background(PureWhite)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Starring (${cast.size})",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 20.sp
                        ),
                        color = PureWhite
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                val castRows = remember(cast) { cast.chunked(4) }
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    castRows.forEach { rowMembers ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowMembers.forEach { member ->
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .tvFocusHighlight(RoundedCornerShape(10.dp), PureWhite)
                                        .clickable { onOpenStaff(member) }
                                        .testTag("info_cast_${member.id}")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.74f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ObsidianCard)
                                            .border(0.8.dp, ObsidianBorder, RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (member.avatarUrl.isNotBlank()) {
                                            AsyncImage(
                                                model = member.avatarUrl,
                                                contentDescription = member.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Person,
                                                    contentDescription = null,
                                                    tint = TextMuted.copy(alpha = 0.55f),
                                                    modifier = Modifier.size(30.dp)
                                                )
                                                Text(
                                                    text = member.name.take(2).uppercase(),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = TextMuted
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(7.dp))
                                    Text(
                                        text = member.name,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.5.sp,
                                            lineHeight = 15.5.sp
                                        ),
                                        color = PureWhite,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val roleLabel = member.role.trim().ifBlank { "Cast" }
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = roleLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp
                                        ),
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            repeat(4 - rowMembers.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPosterZoom && posterUrl.isNotBlank()) {
        Dialog(
            onDismissRequest = { showPosterZoom = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .clickable { showPosterZoom = false }
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                CinedorPosterImage(
                    primaryUrl = posterUrl,
                    fallbackUrl = resolvedItem.backdropUrl,
                    title = resolvedItem.title,
                    targetWidthPx = 900,
                    targetHeightPx = 1350,
                    modifier = Modifier
                        .fillMaxHeight(0.84f)
                        .fillMaxWidth(0.86f)
                        .aspectRatio(0.67f, matchHeightConstraintsFirst = true)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
                )
            }
        }
    }
}

internal fun formatSeasonTitle(season: SeasonInfo): String {
    val raw = season.title.trim()
    val num = Regex("^Season\\s+(\\d+)$", RegexOption.IGNORE_CASE)
        .find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return if (num != null) {
        "Season ${num.toString().padStart(2, '0')}"
    } else {
        raw.ifBlank { "Season ${season.seasonNumber.toString().padStart(2, '0')}" }
    }
}
