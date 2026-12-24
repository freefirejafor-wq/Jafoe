package com.cinenova.admin.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.cinenova.admin.data.model.PinnedMediaItem
import com.cinenova.admin.data.model.PosterFeedCategory
import com.cinenova.admin.ui.components.AdminPosterTile
import com.cinenova.admin.ui.components.GlassCard
import com.cinenova.admin.ui.components.MovieBoxNotifPreview
import com.cinenova.admin.ui.theme.AdminCyan
import com.cinenova.admin.ui.theme.AdminPrimary
import com.cinenova.admin.ui.theme.AdminRed
import com.cinenova.admin.ui.theme.AdminTextMuted
import com.cinenova.admin.ui.theme.AdminTextSecondary
import com.cinenova.admin.ui.viewmodel.AdminUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostersScreen(
    state: AdminUiState,
    onSelectCategory: (PosterFeedCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onPushPosterNow: (PinnedMediaItem, String, String, String) -> Unit,
    onPinHero: (PinnedMediaItem) -> Unit,
    onPinShelf: (PinnedMediaItem) -> Unit,
    onRemoveHero: (String) -> Unit,
    onRemoveShelf: (String) -> Unit,
    onShelfTitleChange: (String) -> Unit,
    buildFcmPayload: (String, String, String, String) -> String
) {
    val context = LocalContext.current
    var selectedPoster by remember { mutableStateOf<PinnedMediaItem?>(null) }
    var showCustomPin by remember { mutableStateOf(false) }

    val displayedItems = if (state.searchQuery.isNotBlank() && state.searchResults.isNotEmpty()) {
        state.searchResults
    } else {
        state.posterItems
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Search + Custom Link Pin
        item {
            GlassCard {
                Text("Movie Posters & Instant Push", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(3.dp))
                Text(
                    "Tap any poster below to push a rich movie notification to users' phones or pin it to CineNova Home.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AdminTextSecondary
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("Search Movie, Anime, K-Drama…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = onSearchSubmit,
                        enabled = !state.isSearching,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Text(if (state.isSearching) "…" else "Find")
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { showCustomPin = !showCustomPin },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(if (showCustomPin) "Hide Custom Link Composer" else "+ Pin Custom YouTube / MP4 / M3U8")
                }
                if (showCustomPin) {
                    Spacer(Modifier.height(10.dp))
                    CustomLinkPinBox(
                        onPinHero = { onPinHero(it); showCustomPin = false },
                        onPinShelf = { onPinShelf(it); showCustomPin = false }
                    )
                }
            }
        }

        // Category Filter Chips (Matches CineNova tabs including 18+)
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PosterFeedCategory.entries) { cat ->
                    FilterChip(
                        selected = state.activePosterCategory == cat && state.searchResults.isEmpty(),
                        onClick = {
                            onSearchQueryChange("")
                            onSelectCategory(cat)
                        },
                        label = { Text(cat.label, fontWeight = FontWeight.Bold) },
                        modifier = Modifier.height(48.dp)
                    )
                }
            }
        }

        // Visual 3-Column Poster Grid (Exactly like CineNova Home!)
        item {
            if (state.isLoadingPosters || state.isSearching) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = AdminCyan)
                }
            } else if (displayedItems.isEmpty()) {
                GlassCard {
                    Text(
                        "No posters loaded yet. Tap a category chip or search above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AdminTextMuted
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    displayedItems.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            rowItems.forEach { item ->
                                val badge = when {
                                    state.config.pinnedHero.any { it.id == item.id } -> "HERO"
                                    state.config.pinnedShelf.any { it.id == item.id } -> "PIN"
                                    else -> ""
                                }
                                AdminPosterTile(
                                    item = item,
                                    badgeText = badge,
                                    onClick = { selectedPoster = item },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // Pinned Hero Banners List
        item {
            GlassCard {
                Text("Hero Banners (${state.config.pinnedHero.size})", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                if (state.config.pinnedHero.isEmpty()) {
                    Text("No pinned hero banners yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.config.pinnedHero.forEach { item ->
                            PinnedMiniRow(item = item, onPush = { selectedPoster = item }, onRemove = { onRemoveHero(item.id) })
                        }
                    }
                }
            }
        }

        // Pinned Featured Shelf List
        item {
            GlassCard {
                Text("Featured Shelf (${state.config.pinnedShelf.size})", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.config.featuredShelfTitle,
                    onValueChange = onShelfTitleChange,
                    label = { Text("Shelf Title Shown in CineNova") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (state.config.pinnedShelf.isEmpty()) {
                    Text("No pinned shelf items yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.config.pinnedShelf.forEach { item ->
                            PinnedMiniRow(item = item, onPush = { selectedPoster = item }, onRemove = { onRemoveShelf(item.id) })
                        }
                    }
                }
            }
        }
    }

    // Poster Tap -> Push Notification & Pin Sheet
    selectedPoster?.let { item ->
        var pushTitle by remember(item.id) { mutableStateOf("Watch Now: ${item.title}") }
        var pushBody by remember(item.id) {
            mutableStateOf(
                item.description.take(120).ifBlank {
                    "Fresh HD drop on CineNova! Tap to stream or download offline."
                }
            )
        }
        var ctaLabel by remember(item.id) { mutableStateOf("Watch Now") }

        ModalBottomSheet(onDismissRequest = { selectedPoster = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Poster Push & Pin", style = MaterialTheme.typography.titleMedium)
                MovieBoxNotifPreview(
                    title = pushTitle,
                    body = pushBody,
                    posterUrl = item.posterUrl,
                    meta = listOfNotNull(
                        item.year.takeIf { it.isNotBlank() },
                        item.rating.takeIf { it.isNotBlank() }?.let { "★ $it" },
                        item.mediaType,
                        ctaLabel
                    ).joinToString(" • ")
                )
                OutlinedTextField(
                    value = pushTitle,
                    onValueChange = { pushTitle = it },
                    label = { Text("Notification Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pushBody,
                    onValueChange = { pushBody = it },
                    label = { Text("Notification Message") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ctaLabel,
                    onValueChange = { ctaLabel = it },
                    label = { Text("Button Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        onPushPosterNow(item, pushTitle, pushBody, ctaLabel)
                        selectedPoster = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AdminPrimary),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Send Poster Notification Now", fontWeight = FontWeight.Bold)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onPinHero(item); selectedPoster = null },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Pin Hero")
                    }
                    OutlinedButton(
                        onClick = { onPinShelf(item); selectedPoster = null },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Pin Shelf")
                    }
                }
                TextButton(
                    onClick = {
                        val json = buildFcmPayload(pushTitle, pushBody, item.posterUrl, "")
                        copyAndToast(context, json, "Copied FCM payload JSON!")
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Copy FCM Topic Payload (cinenova_all)", color = AdminCyan)
                }
            }
        }
    }
}

@Composable
private fun PinnedMiniRow(
    item: PinnedMediaItem,
    onPush: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = item.posterUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 40.dp, height = 56.dp)
                .clip(RoundedCornerShape(8.dp))
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${item.mediaType} • ${item.year.ifBlank { item.source }}", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
        }
        TextButton(onClick = onPush, modifier = Modifier.height(48.dp)) { Text("Push", color = AdminCyan) }
        TextButton(onClick = onRemove, modifier = Modifier.height(48.dp)) { Text("Del", color = AdminRed) }
    }
}

@Composable
private fun CustomLinkPinBox(
    onPinHero: (PinnedMediaItem) -> Unit,
    onPinShelf: (PinnedMediaItem) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var videoUrl by remember { mutableStateOf("") }
    var posterUrl by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("2026") }

    fun build(): PinnedMediaItem? {
        if (title.isBlank() || videoUrl.isBlank()) return null
        val isYt = videoUrl.contains("youtu", true)
        return PinnedMediaItem(
            id = "custom_${System.currentTimeMillis()}",
            title = title.trim(),
            posterUrl = posterUrl.trim(),
            backdropUrl = posterUrl.trim(),
            mediaType = "MOVIE",
            source = if (isYt) "youtube" else "direct",
            year = year.trim(),
            detailPath = videoUrl.trim()
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = videoUrl, onValueChange = { videoUrl = it }, label = { Text("YouTube / MP4 / M3U8 URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = posterUrl, onValueChange = { posterUrl = it }, label = { Text("Poster HTTPS URL (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = year, onValueChange = { year = it }, label = { Text("Year") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { build()?.let(onPinHero) }, modifier = Modifier.weight(1f).height(48.dp)) {
                Text("Add to Hero")
            }
            Button(onClick = { build()?.let(onPinShelf) }, modifier = Modifier.weight(1f).height(48.dp)) {
                Text("Add to Shelf")
            }
        }
    }
}
