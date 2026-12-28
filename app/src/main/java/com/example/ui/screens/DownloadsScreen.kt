package com.example.ui.screens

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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.DownloadStatus
import com.example.data.local.DownloadedMediaItem
import com.example.data.local.EpisodeWatchProgress
import com.example.data.local.WatchHistoryItem
import com.example.data.local.buildEpisodeProgressKey
import com.example.data.local.formatBytesDisplay
import com.example.data.local.sanitizeLocalDocId
import com.example.data.model.MediaItem
import com.example.data.remote.MovieBoxDirectClient
import com.example.ui.components.CinedorPosterImage
import com.example.ui.components.PosterCard
import com.example.ui.components.SectionHeaderRow
import com.example.ui.components.isAndroidTvDevice
import com.example.ui.components.rememberPosterGridColumns
import com.example.ui.components.safeDirectionalFocus
import com.example.ui.components.tvFocusHighlight
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinemaTintedSurface
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.GlassSoftRim
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.MidnightCanvasDeep
import com.example.ui.theme.MidnightGlowTop
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceVariant
import com.example.ui.theme.OnPureWhite
import com.example.ui.theme.PureWhite
import com.example.ui.theme.ScrimDeep
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DownloadsScreen(
    downloads: List<DownloadedMediaItem>,
    availableStorageBytes: Long,
    history: List<WatchHistoryItem> = emptyList(),
    episodeProgress: Map<String, EpisodeWatchProgress> = emptyMap(),
    forYouRecommendations: List<MediaItem> = emptyList(),
    onPlayOffline: (DownloadedMediaItem) -> Unit,
    onPauseDownload: (String) -> Unit,
    onRetryDownload: (DownloadedMediaItem) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onClearAllDownloads: () -> Unit,
    onExploreClick: () -> Unit,
    onOpenMedia: (MediaItem) -> Unit = {},
    onSaveToGallery: (DownloadedMediaItem) -> Unit = {},
    contentEntryFocusRequester: FocusRequester? = null,
    railFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    var selectedFilter by remember { mutableIntStateOf(0) } // 0=All, 1=Ready, 2=Active, 3=Paused/Failed
    var showClearConfirm by remember { mutableStateOf(false) }

    val completedCount = remember(downloads) { downloads.count { it.status == DownloadStatus.COMPLETED } }
    val activeCount = remember(downloads) { downloads.count { it.isActive } }
    val pausedOrFailedCount = remember(downloads) {
        downloads.count { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
    }
    LaunchedEffect(pausedOrFailedCount, selectedFilter) {
        if (selectedFilter == 3 && pausedOrFailedCount == 0) {
            selectedFilter = 0
        }
    }
    val usedBytes = remember(downloads) {
        downloads.sumOf {
            if (it.status == DownloadStatus.COMPLETED) it.totalBytes.coerceAtLeast(it.downloadedBytes) else it.downloadedBytes
        }
    }

    val filteredList = remember(downloads, selectedFilter) {
        when (selectedFilter) {
            1 -> downloads.filter { it.status == DownloadStatus.COMPLETED }
            2 -> downloads.filter { it.isActive }
            3 -> downloads.filter { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.FAILED }
            else -> downloads
        }
    }
    val groupedEntries = remember(filteredList) {
        buildDownloadEntries(filteredList)
    }

    val context = LocalContext.current
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }
    val gridColumns = rememberPosterGridColumns(isTvDevice)
    val firstBodyFocusRequester = remember { FocusRequester() }
    val firstFilterFocusRequester = remember { FocusRequester() }
    val recommendedRows = remember(forYouRecommendations, gridColumns) {
        forYouRecommendations.take(gridColumns * 3).chunked(gridColumns)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to MidnightGlowTop,
                    0.35f to ObsidianBackground,
                    1.0f to MidnightCanvasDeep
                )
            )
            .statusBarsPadding()
            .testTag("downloads_screen"),
        contentPadding = PaddingValues(bottom = 108.dp)
    ) {
        item(key = "downloads_top_bar") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.5.dp)
                            .height(32.dp)
                            .clip(CircleShape)
                            .background(CinemaRed)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.vault_title),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 24.sp,
                                letterSpacing = (-0.4).sp
                            ),
                            color = PureWhite
                        )
                        Text(
                            text = stringResource(R.string.vault_free_storage, formatBytesDisplay(availableStorageBytes)),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary
                        )
                    }
                }

                if (downloads.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(ObsidianCard)
                            .border(0.8.dp, ErrorRed.copy(alpha = 0.35f), CircleShape)
                            .tvFocusHighlight(CircleShape, PureWhite)
                            .safeDirectionalFocus(down = if (isTvDevice) firstFilterFocusRequester else null)
                            .clickable { showClearConfirm = true }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                            .testTag("downloads_clear_all_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = CinedorIcons.DeleteSweep,
                            contentDescription = stringResource(R.string.vault_clear_all),
                            tint = ErrorRed,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = stringResource(R.string.vault_clear_all),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = ErrorRed
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(ObsidianCard)
                            .border(0.8.dp, GlassSoftRim, CircleShape)
                            .tvFocusHighlight(CircleShape, PureWhite)
                            .safeDirectionalFocus(down = if (isTvDevice) firstFilterFocusRequester else null)
                            .clickable(onClick = onExploreClick)
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                            .testTag("downloads_top_explore_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = CinedorIcons.FolderCopy,
                            contentDescription = stringResource(R.string.vault_browse),
                            tint = PureWhite,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = stringResource(R.string.vault_browse),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        // Pro Storage & Activity Dashboard Card (when vault has items)
        if (downloads.isNotEmpty()) {
            item(key = "downloads_storage_card") {
                val totalCapacity = (usedBytes + availableStorageBytes).coerceAtLeast(1L)
                val usedRatio = (usedBytes.toFloat() / totalCapacity.toFloat()).coerceIn(0.02f, 1f)
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF141822),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        CinemaRed.copy(alpha = 0.08f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(CinemaRed.copy(alpha = 0.16f))
                                        .border(0.7.dp, CinemaRed.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                                ) {
                                    Icon(
                                        imageVector = CinedorIcons.Download,
                                        contentDescription = null,
                                        tint = PureWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Offline Storage",
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        ),
                                        color = PureWhite
                                    )
                                    Text(
                                        text = "${formatBytesDisplay(usedBytes)} used • ${formatBytesDisplay(availableStorageBytes)} free",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = TextSecondary
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = LiveEmerald.copy(alpha = 0.14f),
                                modifier = Modifier.border(0.6.dp, LiveEmerald.copy(alpha = 0.35f), RoundedCornerShape(50))
                            ) {
                                Text(
                                    text = "${downloads.size} file${if (downloads.size != 1) "s" else ""}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.5.sp
                                    ),
                                    color = LiveEmerald,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                        LinearProgressIndicator(
                            progress = { usedRatio },
                            color = CinemaRed,
                            trackColor = Color.White.copy(alpha = 0.10f),
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple("Ready", "$completedCount", LiveEmerald),
                                Triple("Active", "$activeCount", CinemaRed),
                                Triple("Paused", "$pausedOrFailedCount", CinemaGold)
                            ).forEach { (statLabel, statValue, accent) ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF0E1118),
                                    modifier = Modifier
                                        .weight(1f)
                                        .border(0.65.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = statLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = TextSecondary
                                        )
                                        Text(
                                            text = statValue,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 12.sp
                                            ),
                                            color = if (statValue == "0") TextMuted else accent
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }

        // Unified Filter Pills
        item(key = "downloads_filter_pills") {
            val pills = buildList {
                add(0 to stringResource(R.string.vault_filter_all, downloads.size))
                add(1 to stringResource(R.string.vault_filter_ready, completedCount))
                add(2 to stringResource(R.string.vault_filter_active, activeCount))
                if (pausedOrFailedCount > 0) {
                    add(3 to "Paused ($pausedOrFailedCount)")
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(pills, key = { it.first }) { (idx, label) ->
                    val selected = selectedFilter == idx
                    val isFirstPill = idx == 0
                    Box(
                        modifier = Modifier
                            .then(
                                if (isFirstPill && isTvDevice) {
                                    Modifier
                                        .focusRequester(firstFilterFocusRequester)
                                        .then(
                                            if (contentEntryFocusRequester != null) {
                                                Modifier.focusRequester(contentEntryFocusRequester)
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .safeDirectionalFocus(
                                            left = railFocusRequester,
                                            down = firstBodyFocusRequester
                                        )
                                } else if (isTvDevice) {
                                    Modifier.safeDirectionalFocus(down = firstBodyFocusRequester)
                                } else {
                                    Modifier
                                }
                            )
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) PureWhite else ObsidianCard)
                            .border(
                                width = if (selected) 1.3.dp else 0.9.dp,
                                color = if (selected) PureWhite else ObsidianBorder,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .tvFocusHighlight(RoundedCornerShape(14.dp), PureWhite)
                            .clickable { selectedFilter = idx }
                            .padding(horizontal = 15.dp, vertical = 8.dp)
                            .testTag("downloads_filter_$idx"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp
                            ),
                            color = if (selected) Color.Black else TextSecondary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (filteredList.isEmpty()) {
            item(key = "downloads_empty") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ObsidianCard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .border(0.7.dp, GlassSoftRim, RoundedCornerShape(16.dp))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        EmptyVaultBoxIllustration(modifier = Modifier.size(96.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (downloads.isEmpty()) {
                                stringResource(R.string.vault_empty_title)
                            } else {
                                "No downloads in this filter"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = PureWhite,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.vault_empty_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(18.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = PureWhite,
                            modifier = Modifier
                                .then(
                                    if (isTvDevice) {
                                        Modifier
                                            .focusRequester(firstBodyFocusRequester)
                                            .safeDirectionalFocus(
                                                up = firstFilterFocusRequester,
                                                left = railFocusRequester
                                            )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clip(RoundedCornerShape(10.dp))
                                .tvFocusHighlight(RoundedCornerShape(10.dp), PureWhite)
                                .clickable(onClick = onExploreClick)
                                .testTag("downloads_explore_cta")
                        ) {
                            Text(
                                text = stringResource(R.string.vault_discover_cta),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                ),
                                color = OnPureWhite,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        } else {
            itemsIndexed(
                groupedEntries,
                key = { _, entry -> entry.key }
            ) { idx, entry ->
                val focusMod = if (isTvDevice && idx == 0) {
                    Modifier
                        .focusRequester(firstBodyFocusRequester)
                        .safeDirectionalFocus(
                            up = firstFilterFocusRequester,
                            left = railFocusRequester
                        )
                } else if (isTvDevice && railFocusRequester != null) {
                    Modifier.safeDirectionalFocus(left = railFocusRequester)
                } else {
                    Modifier
                }
                when (entry) {
                    is DownloadListEntry.SeriesGroup -> {
                        DownloadSeriesGroupCard(
                            group = entry,
                            showGalleryExport = !isTvDevice,
                            history = history,
                            episodeProgress = episodeProgress,
                            onPlayOffline = onPlayOffline,
                            onSaveToGallery = onSaveToGallery,
                            onPause = onPauseDownload,
                            onRetry = onRetryDownload,
                            onDelete = onDeleteDownload,
                            cardModifier = focusMod
                        )
                    }
                    is DownloadListEntry.SingleItem -> {
                        val watchState = resolveDownloadWatchProgress(entry.item, history, episodeProgress)
                        DownloadItemCard(
                            item = entry.item,
                            watchProgress = watchState,
                            showGalleryExport = !isTvDevice,
                            onPlayOffline = { onPlayOffline(entry.item) },
                            onSaveToGallery = { onSaveToGallery(entry.item) },
                            onPause = { onPauseDownload(entry.item.id) },
                            onRetry = { onRetryDownload(entry.item) },
                            onDelete = { onDeleteDownload(entry.item.id) },
                            cardModifier = focusMod
                        )
                    }
                }
            }
        }

        if (recommendedRows.isNotEmpty()) {
            item(key = "downloads_for_you_header") {
                Spacer(modifier = Modifier.height(22.dp))
                SectionHeaderRow(title = stringResource(R.string.vault_recommended))
                Spacer(modifier = Modifier.height(14.dp))
            }
            itemsIndexed(
                recommendedRows,
                key = { idx, row -> "vault_rec_${idx}_${row.firstOrNull()?.id.orEmpty()}" }
            ) { _, rowItems ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowItems.forEach { media ->
                        PosterCard(
                            item = media,
                            onClick = { onOpenMedia(media) },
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
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = ObsidianCard,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Delete all downloads?") },
            text = { Text("This will permanently remove all downloaded videos from your device storage.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearAllDownloads()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.White)
                ) {
                    Text("Delete All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }
}

@Composable
private fun EmptyVaultBoxIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(ObsidianSurfaceVariant.copy(alpha = 0.72f), Color.Transparent),
                center = Offset(w * 0.50f, h * 0.80f),
                radius = w * 0.44f
            ),
            topLeft = Offset(w * 0.10f, h * 0.68f),
            size = Size(w * 0.80f, h * 0.24f)
        )

        val backFace = Path().apply {
            moveTo(w * 0.27f, h * 0.34f)
            lineTo(w * 0.72f, h * 0.28f)
            lineTo(w * 0.72f, h * 0.68f)
            lineTo(w * 0.27f, h * 0.74f)
            close()
        }
        drawPath(backFace, color = ObsidianSurface)

        val frontFace = Path().apply {
            moveTo(w * 0.28f, h * 0.44f)
            lineTo(w * 0.64f, h * 0.48f)
            lineTo(w * 0.64f, h * 0.79f)
            lineTo(w * 0.28f, h * 0.74f)
            close()
        }
        drawPath(frontFace, color = ObsidianBorder)

        val rightFace = Path().apply {
            moveTo(w * 0.64f, h * 0.48f)
            lineTo(w * 0.76f, h * 0.38f)
            lineTo(w * 0.76f, h * 0.68f)
            lineTo(w * 0.64f, h * 0.79f)
            close()
        }
        drawPath(rightFace, color = ObsidianSurfaceVariant)

        val leftFlap = Path().apply {
            moveTo(w * 0.28f, h * 0.44f)
            lineTo(w * 0.15f, h * 0.35f)
            lineTo(w * 0.50f, h * 0.38f)
            lineTo(w * 0.64f, h * 0.48f)
            close()
        }
        drawPath(leftFlap, color = Color(0xFF27272A))

        val rightFlap = Path().apply {
            moveTo(w * 0.64f, h * 0.48f)
            lineTo(w * 0.85f, h * 0.44f)
            lineTo(w * 0.76f, h * 0.38f)
            close()
        }
        drawPath(rightFlap, color = Color(0xFF1F1F23))

        drawArc(
            color = CinemaRed.copy(alpha = 0.75f),
            startAngle = -75f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = Offset(w * 0.68f, h * 0.16f),
            size = Size(w * 0.16f, w * 0.16f),
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        )
        drawArc(
            color = PureWhite.copy(alpha = 0.35f),
            startAngle = -75f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = Offset(w * 0.65f, h * 0.12f),
            size = Size(w * 0.23f, w * 0.23f),
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

private sealed class DownloadListEntry(val key: String) {
    data class SingleItem(val item: DownloadedMediaItem) : DownloadListEntry("single_${item.id}")
    data class SeriesGroup(
        val groupKey: String,
        val title: String,
        val posterUrl: String,
        val episodes: List<DownloadedMediaItem>
    ) : DownloadListEntry("group_$groupKey")
}

private val MULTI_SPACE_REGEX = Regex("""\s+""")

private fun buildDownloadEntries(list: List<DownloadedMediaItem>): List<DownloadListEntry> {
    val buckets = LinkedHashMap<String, MutableList<DownloadedMediaItem>>()
    for (item in list) {
        val normTitle = item.title.trim().lowercase().replace(MULTI_SPACE_REGEX, " ")
        val canonicalBase = MovieBoxDirectClient.cleanDubBaseTitle(item.title).ifBlank { normTitle }
        val isEpisode = item.season > 0 && item.episode > 0
        // Group series episodes by canonical series title so episodes downloaded across different
        // mirrors, dubs, or search cards always stay unified in one expandable series group!
        val showKey = if (isEpisode && canonicalBase.length >= 2) {
            "series:$canonicalBase"
        } else {
            item.contentId.trim().ifBlank { canonicalBase }
        }
        buckets.getOrPut(showKey) { mutableListOf() }.add(item)
    }
    return buckets.entries.map { (showKey, items) ->
        val isSeries = items.size > 1 || items.any { it.season > 0 && it.episode > 0 }
        if (isSeries) {
            val sortedEps = items.sortedWith(
                compareBy<DownloadedMediaItem>(
                    { it.season.coerceAtLeast(1) },
                    { it.episode.coerceAtLeast(0) },
                    { it.createdAtMillis }
                )
            )
            val rep = sortedEps.first()
            DownloadListEntry.SeriesGroup(
                groupKey = showKey,
                title = MovieBoxDirectClient.cleanSearchTitle(rep.title).ifBlank { rep.title },
                posterUrl = sortedEps.firstOrNull { it.posterUrl.isNotBlank() }?.posterUrl.orEmpty(),
                episodes = sortedEps
            )
        } else {
            DownloadListEntry.SingleItem(items.first())
        }
    }
}

private fun resolveDownloadWatchProgress(
    item: DownloadedMediaItem,
    history: List<WatchHistoryItem>,
    episodeProgress: Map<String, EpisodeWatchProgress>
): EpisodeWatchProgress? {
    val isMovie = item.season <= 0
    val key = buildEpisodeProgressKey(
        contentId = item.contentId,
        title = item.title,
        season = if (isMovie) 0 else item.season,
        episode = if (isMovie) 0 else item.episode
    )
    episodeProgress[key]?.let { return it }

    val docId = sanitizeLocalDocId(item.contentId, item.title)
    val normTitle = item.title.trim().lowercase()
    val hist = history.firstOrNull { h ->
        val sameShow = h.id == docId || h.contentId == item.contentId || h.title.trim().lowercase() == normTitle
        sameShow && (isMovie || (h.season == item.season && h.episode == item.episode))
    } ?: return null
    if (hist.durationMs <= 0L) return null
    return EpisodeWatchProgress(
        positionMs = hist.positionMs,
        durationMs = hist.durationMs,
        updatedAtMillis = hist.updatedAtMillis
    )
}

@Composable
private fun DownloadSeriesGroupCard(
    group: DownloadListEntry.SeriesGroup,
    showGalleryExport: Boolean,
    history: List<WatchHistoryItem>,
    episodeProgress: Map<String, EpisodeWatchProgress>,
    onPlayOffline: (DownloadedMediaItem) -> Unit,
    onSaveToGallery: (DownloadedMediaItem) -> Unit,
    onPause: (String) -> Unit,
    onRetry: (DownloadedMediaItem) -> Unit,
    onDelete: (String) -> Unit,
    cardModifier: Modifier = Modifier
) {
    var expanded by remember(group.groupKey) { mutableStateOf(true) }
    val totalBytes = remember(group.episodes) {
        group.episodes.sumOf {
            if (it.status == DownloadStatus.COMPLETED) it.totalBytes.coerceAtLeast(it.downloadedBytes) else it.downloadedBytes
        }
    }
    val watchedCount = remember(group.episodes, history, episodeProgress) {
        group.episodes.count { resolveDownloadWatchProgress(it, history, episodeProgress)?.isWatched == true }
    }
    val readyCount = remember(group.episodes) {
        group.episodes.count { it.status == DownloadStatus.COMPLETED }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF141822),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .border(
                width = 0.85.dp,
                color = if (readyCount == group.episodes.size) LiveEmerald.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.09f),
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .testTag("download_group_${group.groupKey}")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Group header (poster, title, episode count, watched count, expand/collapse)
            // Attach cardModifier (firstBodyFocusRequester + up/left D-pad) directly to this focusable header Row!
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(cardModifier)
                    .tvFocusHighlight(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp), PureWhite)
                    .clickable { expanded = !expanded }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 78.dp, height = 54.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(ObsidianSurface)
                ) {
                    CinedorPosterImage(
                        primaryUrl = group.posterUrl,
                        title = group.title,
                        targetWidthPx = 180,
                        targetHeightPx = 124,
                        showTitleOnError = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(ScrimDeep)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "${group.episodes.size} EP",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = PureWhite
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = PureWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    val metaText = buildList {
                        add("${group.episodes.size} episodes")
                        if (totalBytes > 0L) add(formatBytesDisplay(totalBytes))
                        if (watchedCount > 0) add("$watchedCount/${group.episodes.size} watched")
                    }.joinToString(" • ")
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (watchedCount == group.episodes.size && watchedCount > 0) LiveEmerald else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse episodes" else "Expand episodes",
                    tint = TextSecondary,
                    modifier = Modifier.size(24.dp)
                )
            }

            if (expanded) {
                group.episodes.forEachIndexed { epIdx, ep ->
                    if (epIdx > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp)
                                .height(0.6.dp)
                                .background(Color.White.copy(alpha = 0.08f))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.7.dp)
                                .background(Color.White.copy(alpha = 0.10f))
                        )
                    }
                    DownloadGroupEpisodeRow(
                        item = ep,
                        watchProgress = resolveDownloadWatchProgress(ep, history, episodeProgress),
                        showGalleryExport = showGalleryExport,
                        onPlayOffline = { onPlayOffline(ep) },
                        onSaveToGallery = { onSaveToGallery(ep) },
                        onPause = { onPause(ep.id) },
                        onRetry = { onRetry(ep) },
                        onDelete = { onDelete(ep.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadGroupEpisodeRow(
    item: DownloadedMediaItem,
    watchProgress: EpisodeWatchProgress?,
    showGalleryExport: Boolean,
    onPlayOffline: () -> Unit,
    onSaveToGallery: () -> Unit,
    onPause: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit
) {
    val isReady = item.status == DownloadStatus.COMPLETED
    val isDownloading = item.isActive
    val isFailed = item.status == DownloadStatus.FAILED
    val watched = watchProgress?.isWatched == true
    val pct = watchProgress?.progressPercent ?: 0
    val hasWatchProgress = watchProgress != null && watchProgress.positionMs > 5_000L
    val dubBadge = remember(item.title, item.id) { extractDownloadDubBadge(item) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusHighlight(RoundedCornerShape(8.dp), PureWhite)
            .clickable {
                when {
                    isReady -> onPlayOffline()
                    isDownloading -> onPause()
                    else -> onRetry()
                }
            }
            .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp)
            .testTag("download_ep_${item.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(
                    when {
                        watched -> LiveEmerald.copy(alpha = 0.18f)
                        isReady -> PureWhite
                        isFailed -> ErrorRed.copy(alpha = 0.18f)
                        else -> ObsidianSurfaceVariant
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            when {
                isReady && watched -> Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Watched",
                    tint = LiveEmerald,
                    modifier = Modifier.size(20.dp)
                )
                isReady -> Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play episode",
                    tint = OnPureWhite,
                    modifier = Modifier.size(20.dp)
                )
                isDownloading -> CircularProgressIndicator(
                    color = CinemaRed,
                    strokeWidth = 2.2.dp,
                    modifier = Modifier.size(18.dp)
                )
                isFailed -> Icon(
                    imageVector = CinedorIcons.ErrorOutline,
                    contentDescription = "Failed",
                    tint = ErrorRed,
                    modifier = Modifier.size(18.dp)
                )
                else -> Icon(
                    imageVector = CinedorIcons.Pause,
                    contentDescription = "Paused",
                    tint = CinemaGold,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.episodeLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = PureWhite
                )
                if (dubBadge.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = CinemaGold.copy(alpha = 0.16f),
                        modifier = Modifier.border(0.5.dp, CinemaGold.copy(alpha = 0.36f), RoundedCornerShape(5.dp))
                    ) {
                        Text(
                            text = dubBadge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = CinemaGold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = item.quality.ifBlank { "HD" },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (isReady) LiveEmerald else TextSecondary
                )
                Text("•", color = TextMuted, fontSize = 11.sp)
                Text(
                    text = item.sizeSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            when {
                isReady && watched -> {
                    Text(
                        text = "Watched • Tap to replay",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = LiveEmerald
                    )
                }
                isReady && hasWatchProgress && watchProgress != null -> {
                    LinearProgressIndicator(
                        progress = { watchProgress.progressFraction.coerceIn(0.03f, 1f) },
                        color = CinemaRed,
                        trackColor = ObsidianSurfaceVariant,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$pct% watched • Offline Ready",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                isReady -> {
                    Text(
                        text = "Offline Ready • Not watched yet",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                isDownloading -> {
                    LinearProgressIndicator(
                        progress = { item.progressFraction.coerceAtLeast(0.03f) },
                        color = CinemaRed,
                        trackColor = ObsidianSurfaceVariant,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (item.status == DownloadStatus.QUEUED) "Queued • waiting…" else "Downloading ${item.progressPercent}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                isFailed -> {
                    Text(
                        text = item.errorMessage.ifBlank { "Download failed • Tap to retry" },
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRed,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                else -> {
                    LinearProgressIndicator(
                        progress = { item.progressFraction },
                        color = CinemaGold,
                        trackColor = ObsidianSurfaceVariant,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Paused at ${item.progressPercent}% • Tap to resume",
                        style = MaterialTheme.typography.labelSmall,
                        color = CinemaGold
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                isDownloading -> {
                    IconButton(onClick = onPause, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(CinedorIcons.Pause, contentDescription = "Pause download", tint = TextPrimary, modifier = Modifier.size(19.dp))
                    }
                }
                isReady && showGalleryExport -> {
                    IconButton(onClick = onSaveToGallery, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(CinedorIcons.Download, contentDescription = "Save to Gallery", tint = LiveEmerald, modifier = Modifier.size(19.dp))
                    }
                }
                !isReady -> {
                    IconButton(onClick = onRetry, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(
                            imageVector = if (isFailed) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                            contentDescription = if (isFailed) "Retry download" else "Resume download",
                            tint = PureWhite,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                Icon(CinedorIcons.DeleteOutline, contentDescription = "Delete episode", tint = TextMuted, modifier = Modifier.size(19.dp))
            }
        }
    }
}

@Composable
private fun DownloadItemCard(
    item: DownloadedMediaItem,
    watchProgress: EpisodeWatchProgress? = null,
    showGalleryExport: Boolean = true,
    onPlayOffline: () -> Unit,
    onSaveToGallery: () -> Unit = {},
    onPause: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    cardModifier: Modifier = Modifier
) {
    val isReady = item.status == DownloadStatus.COMPLETED
    val isDownloading = item.isActive
    val isFailed = item.status == DownloadStatus.FAILED
    val dubBadge = remember(item.title, item.id) { extractDownloadDubBadge(item) }
    val cleanDisplayTitle = remember(item.title) {
        item.title.replace(Regex("""\s*\[[^]]*]"""), "").trim().ifBlank { item.title }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF141822),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .border(
                width = 0.85.dp,
                color = when {
                    isReady -> LiveEmerald.copy(alpha = 0.34f)
                    isDownloading -> CinemaRed.copy(alpha = 0.36f)
                    isFailed -> ErrorRed.copy(alpha = 0.36f)
                    else -> Color.White.copy(alpha = 0.09f)
                },
                shape = RoundedCornerShape(18.dp)
            )
            .clip(RoundedCornerShape(18.dp))
            .testTag("download_card_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .then(cardModifier)
                    .clip(RoundedCornerShape(12.dp))
                    .tvFocusHighlight(RoundedCornerShape(12.dp), PureWhite)
                    .clickable {
                        when {
                            isReady -> onPlayOffline()
                            isDownloading -> onPause()
                            else -> onRetry()
                        }
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
            Box(
                modifier = Modifier
                    .size(width = 108.dp, height = 74.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(ObsidianSurface),
                contentAlignment = Alignment.Center
            ) {
                CinedorPosterImage(
                    primaryUrl = item.posterUrl,
                    title = item.title,
                    targetWidthPx = 220,
                    targetHeightPx = 150,
                    showTitleOnError = false,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = if (isReady) 0.24f else 0.52f))
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(ScrimDeep)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.quality.ifBlank { "HD" },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (isReady) LiveEmerald else PureWhite
                    )
                }

                when {
                    isReady -> {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(PureWhite),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play offline",
                                tint = OnPureWhite,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    isDownloading -> {
                        CircularProgressIndicator(
                            color = CinemaRed,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    isFailed -> {
                        Icon(
                            imageVector = CinedorIcons.ErrorOutline,
                            contentDescription = "Failed",
                            tint = ErrorRed,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = CinedorIcons.Pause,
                            contentDescription = "Paused",
                            tint = CinemaGold,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cleanDisplayTitle,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    ),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (dubBadge.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = CinemaGold.copy(alpha = 0.16f),
                            modifier = Modifier.border(0.5.dp, CinemaGold.copy(alpha = 0.36f), RoundedCornerShape(5.dp))
                        ) {
                            Text(
                                text = dubBadge,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = CinemaGold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = item.episodeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isReady) LiveEmerald else PureWhite
                    )
                    Text("•", color = TextMuted, fontSize = 11.sp)
                    Text(
                        text = item.sizeSummary,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(7.dp))

                when {
                    isReady && watchProgress?.isWatched == true -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = LiveEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Watched • Offline Ready",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = LiveEmerald
                            )
                        }
                    }
                    isReady && watchProgress != null && watchProgress.positionMs > 5_000L -> {
                        LinearProgressIndicator(
                            progress = { watchProgress.progressFraction.coerceIn(0.03f, 1f) },
                            color = CinemaRed,
                            trackColor = ObsidianSurfaceVariant,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "${watchProgress.progressPercent}% watched • Offline Ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    isReady -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = LiveEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Offline Ready • Tap to Watch",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = LiveEmerald
                            )
                        }
                    }
                    isDownloading -> {
                        LinearProgressIndicator(
                            progress = { item.progressFraction.coerceAtLeast(0.03f) },
                            color = CinemaRed,
                            trackColor = ObsidianSurfaceVariant,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = if (item.status == DownloadStatus.QUEUED) "Queued • waiting…" else "Downloading ${item.progressPercent}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    isFailed -> {
                        Text(
                            text = item.errorMessage.ifBlank { "Download failed • Tap to retry" },
                            style = MaterialTheme.typography.labelSmall,
                            color = ErrorRed,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    else -> {
                        LinearProgressIndicator(
                            progress = { item.progressFraction },
                            color = CinemaGold,
                            trackColor = ObsidianSurfaceVariant,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "Paused at ${item.progressPercent}% • Tap to resume",
                            style = MaterialTheme.typography.labelSmall,
                            color = CinemaGold
                        )
                    }
                }
            }
            }

            Spacer(modifier = Modifier.width(4.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    isDownloading -> {
                        IconButton(
                            onClick = onPause,
                            modifier = Modifier.tvFocusHighlight(CircleShape)
                        ) {
                            Icon(
                                imageVector = CinedorIcons.Pause,
                                contentDescription = "Pause download",
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    isReady && showGalleryExport -> {
                        IconButton(
                            onClick = onSaveToGallery,
                            modifier = Modifier
                                .tvFocusHighlight(CircleShape)
                                .testTag("download_save_gallery_${item.id}")
                        ) {
                            Icon(
                                imageVector = CinedorIcons.Download,
                                contentDescription = "Save to phone Gallery",
                                tint = LiveEmerald,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    !isReady -> {
                        IconButton(
                            onClick = onRetry,
                            modifier = Modifier.tvFocusHighlight(CircleShape)
                        ) {
                            Icon(
                                imageVector = if (isFailed) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                                contentDescription = if (isFailed) "Retry download" else "Resume download",
                                tint = PureWhite,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.tvFocusHighlight(CircleShape)
                ) {
                    Icon(
                        imageVector = CinedorIcons.DeleteOutline,
                        contentDescription = "Delete download",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

private fun extractDownloadDubBadge(item: DownloadedMediaItem): String {
    val bracket = Regex("""\[([^]]+)]""").find(item.title)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (bracket.isNotBlank() && bracket.length <= 20) return bracket
    val fromId = item.id.substringAfter("_dub_", "").trim()
    if (fromId.isNotBlank()) {
        return fromId.split('_').filter { it.isNotBlank() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercaseChar() } }
            .take(18)
    }
    return ""
}
