package com.cinenova.admin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cinenova.admin.data.model.AdminConfig
import com.cinenova.admin.ui.components.GlassCard
import com.cinenova.admin.ui.components.StatusPill
import com.cinenova.admin.ui.theme.AdminCyan
import com.cinenova.admin.ui.theme.AdminTextMuted
import com.cinenova.admin.ui.theme.AdminTextSecondary
import com.cinenova.admin.ui.viewmodel.AdminUiState

@Composable
fun LayoutScreen(
    state: AdminUiState,
    onMoveHomeSection: (Int, Int) -> Unit,
    onToggleHomeSection: (String) -> Unit,
    onResetHomeOrder: () -> Unit,
    onMoveCategoryTab: (Int, Int) -> Unit,
    onToggleCategoryTab: (String) -> Unit,
    onSetAdultEnabled: (Boolean) -> Unit,
    onSetAdultPinRequired: (Boolean) -> Unit,
    onUpdateConfig: ((AdminConfig) -> AdminConfig) -> Unit
) {
    val cfg = state.config

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 18+ Master Controls
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("18+ Adult Category Control", style = MaterialTheme.typography.titleMedium)
                        Text("Remotely show/hide 18+ tab across all phones & TVs", style = MaterialTheme.typography.bodySmall, color = AdminTextSecondary)
                    }
                    Switch(checked = cfg.adultTabEnabled, onCheckedChange = onSetAdultEnabled)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Require PIN Lock for 18+", style = MaterialTheme.typography.titleSmall)
                        Text("Prompts users to protect adult tab with a PIN", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                    }
                    Switch(checked = cfg.adultTabRequirePin, onCheckedChange = onSetAdultPinRequired)
                }
            }
        }

        // Top Navigation Category Order (Trending, Movies, Series, Anime, 18+, etc.)
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Category Tab Order", style = MaterialTheme.typography.titleMedium)
                        Text("Choose which tab appears first, second, or hidden", style = MaterialTheme.typography.bodySmall, color = AdminTextSecondary)
                    }
                    StatusPill(text = "${cfg.categoryTabOrder.size - cfg.hiddenCategoryTabs.size} ON", ok = true)
                }
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    cfg.categoryTabOrder.forEachIndexed { idx, key ->
                        val hidden = key in cfg.hiddenCategoryTabs
                        ReorderRow(
                            index = idx,
                            label = AdminConfig.CATEGORY_TAB_LABELS[key] ?: key,
                            hidden = hidden,
                            canMoveUp = idx > 0,
                            canMoveDown = idx < cfg.categoryTabOrder.lastIndex,
                            onUp = { onMoveCategoryTab(idx, -1) },
                            onDown = { onMoveCategoryTab(idx, +1) },
                            onToggle = { onToggleCategoryTab(key) }
                        )
                    }
                }
            }
        }

        // Home Section Order (Featured, Continue Watching, Trending, Anime, etc.)
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Home Screen Shelves Order", style = MaterialTheme.typography.titleMedium)
                        Text("Includes Continue Watching, Trending, Anime, Sports & more", style = MaterialTheme.typography.bodySmall, color = AdminTextSecondary)
                    }
                    OutlinedButton(onClick = onResetHomeOrder, modifier = Modifier.height(48.dp)) {
                        Text("Reset")
                    }
                }
            }
        }

        itemsIndexed(cfg.homeLayoutOrder, key = { _, k -> "home_$k" }) { idx, key ->
            val hidden = key in cfg.hiddenHomeSections
            GlassCard(
                modifier = Modifier.alpha(if (hidden) 0.55f else 1f)
            ) {
                ReorderRow(
                    index = idx,
                    label = AdminConfig.HOME_SECTION_LABELS[key] ?: key,
                    hidden = hidden,
                    canMoveUp = idx > 0,
                    canMoveDown = idx < cfg.homeLayoutOrder.lastIndex,
                    onUp = { onMoveHomeSection(idx, -1) },
                    onDown = { onMoveHomeSection(idx, +1) },
                    onToggle = { onToggleHomeSection(key) }
                )
            }
        }

        // Default Catalog Source & Community Link
        item {
            GlassCard {
                Text("Source & Community", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                val sources = listOf("" to "Auto", "all" to "All", "moviebox" to "MovieBox", "movielinkbd" to "MLBD")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sources.forEach { (value, label) ->
                        FilterChip(
                            selected = cfg.defaultSource == value,
                            onClick = { onUpdateConfig { it.copy(defaultSource = value) } },
                            label = { Text(label) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfg.supportLabel,
                    onValueChange = { v -> onUpdateConfig { it.copy(supportLabel = v) } },
                    label = { Text("Community Button Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfg.supportUrl,
                    onValueChange = { v -> onUpdateConfig { it.copy(supportUrl = v) } },
                    label = { Text("Telegram / Community HTTPS URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ReorderRow(
    index: Int,
    label: String,
    hidden: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${index + 1}.",
            style = MaterialTheme.typography.labelMedium,
            color = AdminCyan,
            modifier = Modifier.width(24.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onUp, enabled = canMoveUp, modifier = Modifier.height(48.dp)) {
            Text("↑")
        }
        TextButton(onClick = onDown, enabled = canMoveDown, modifier = Modifier.height(48.dp)) {
            Text("↓")
        }
        Switch(checked = !hidden, onCheckedChange = { onToggle() })
    }
}
