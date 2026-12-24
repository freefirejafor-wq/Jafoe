package com.cinenova.admin.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinenova.admin.data.model.FirebaseMetricsState
import com.cinenova.admin.data.network.GitHubAdminClient
import com.cinenova.admin.ui.components.GlassCard
import com.cinenova.admin.ui.components.MetricProgressBar
import com.cinenova.admin.ui.components.StatTile
import com.cinenova.admin.ui.components.StatusPill
import com.cinenova.admin.ui.theme.AdminCyan
import com.cinenova.admin.ui.theme.AdminGold
import com.cinenova.admin.ui.theme.AdminGreen
import com.cinenova.admin.ui.theme.AdminPrimary
import com.cinenova.admin.ui.theme.AdminRed
import com.cinenova.admin.ui.theme.AdminTextMuted
import com.cinenova.admin.ui.theme.AdminTextSecondary
import com.cinenova.admin.ui.viewmodel.AdminUiState

@Composable
fun OverviewScreen(
    state: AdminUiState,
    onOpenUpdates: () -> Unit,
    onOpenPosters: () -> Unit,
    onOpenFirebaseSetup: () -> Unit
) {
    val context = LocalContext.current
    val fbProject = state.firebaseSettings.projectId.ifBlank { "cine-nova-14434" }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Pending Staged Update Approval Banner
        val pending = state.pendingApprovalRelease
        if (pending != null) {
            item {
                GlassCard(borderColor = AdminGold.copy(alpha = 0.7f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            StatusPill(text = "PENDING APPROVAL", ok = null)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "New Update Ready: ${pending.tagName}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Test it on your phone first, then tap 1-click rollout to notify all users.",
                                style = MaterialTheme.typography.bodySmall,
                                color = AdminTextSecondary
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onOpenUpdates,
                        colors = ButtonDefaults.buttonColors(containerColor = AdminGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("Inspect & Rollout", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Firebase + GitHub Live KPI Grid
        item {
            val metrics = state.firebaseMetrics
            val onlineText = if (metrics is FirebaseMetricsState.Connected) metrics.onlineNow.toString() else "—"
            val todayText = if (metrics is FirebaseMetricsState.Connected) metrics.activeToday.toString() else "—"
            val installsText = if (metrics is FirebaseMetricsState.Connected) metrics.totalInstalls.toString() else "—"

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(
                        label = "Online Now",
                        value = onlineText,
                        subtitle = if (metrics is FirebaseMetricsState.Connected) "Live Firebase" else "Link telemetry",
                        accent = AdminGreen,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Total Downloads",
                        value = state.totalGitHubDownloads.toString(),
                        subtitle = "M: ${state.mobileGitHubDownloads} • TV: ${state.tvGitHubDownloads}",
                        accent = AdminCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(
                        label = "Active Today",
                        value = todayText,
                        subtitle = "Installs: $installsText",
                        accent = AdminPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "App Status",
                        value = if (state.config.maintenanceMode) "MAINT." else "LIVE",
                        subtitle = "v${state.config.latestVersionName} • 18+ ${if (state.config.adultTabEnabled) "ON" else "OFF"}",
                        accent = if (state.config.maintenanceMode) AdminRed else AdminGreen,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(
                        label = "Pinned Posters",
                        value = (state.config.pinnedHero.size + state.config.pinnedShelf.size).toString(),
                        subtitle = "${state.config.pinnedHero.size} Hero • ${state.config.pinnedShelf.size} Shelf",
                        accent = AdminGold,
                        modifier = Modifier.weight(1f)
                    )
                    StatTile(
                        label = "Auto-Push",
                        value = if (state.config.autoPushEnabled) "ON" else "OFF",
                        subtitle = "${state.config.autoPushDailyCap}/day • ${state.config.autoPushIntervalMinutes}m",
                        accent = if (state.config.autoPushEnabled) AdminCyan else AdminRed,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Firebase Country Breakdown
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Country Breakdown (Firebase)", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        text = when (state.firebaseMetrics) {
                            is FirebaseMetricsState.Connected -> "LIVE"
                            is FirebaseMetricsState.Loading -> "SYNCING"
                            else -> "SETUP"
                        },
                        ok = when (state.firebaseMetrics) {
                            is FirebaseMetricsState.Connected -> true
                            is FirebaseMetricsState.Error -> false
                            else -> null
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                when (val fm = state.firebaseMetrics) {
                    is FirebaseMetricsState.Connected -> {
                        Text(
                            text = "Stream Plays: ${fm.totalStreamPlays} • Downloads Started: ${fm.totalDownloadsStarted} • Updated: ${fm.updatedAt}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AdminTextMuted
                        )
                        Spacer(Modifier.height(10.dp))
                        if (fm.countries.isEmpty()) {
                            Text("No country records yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextSecondary)
                        } else {
                            val maxUsers = fm.countries.maxOf { it.users }.coerceAtLeast(1)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                fm.countries.take(10).forEach { c ->
                                    MetricProgressBar(
                                        label = "${flagFor(c.code)} ${c.name}",
                                        countText = "${c.users} users",
                                        fraction = c.users.toFloat() / maxUsers.toFloat(),
                                        color = AdminGreen
                                    )
                                }
                            }
                        }
                    }
                    is FirebaseMetricsState.Error -> {
                        Text(fm.message, style = MaterialTheme.typography.bodySmall, color = AdminRed)
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenFirebaseSetup, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text("Check Firebase Connection")
                        }
                    }
                    is FirebaseMetricsState.Loading -> {
                        Text("Loading live country stats from Firebase…", style = MaterialTheme.typography.bodySmall)
                    }
                    FirebaseMetricsState.NotConfigured -> {
                        Text(
                            "Connect your Firebase Web API Key or Telemetry JSON endpoint in Tools to see real-time online count, installs, and per-country breakdown right here. Zero fake numbers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AdminTextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = onOpenFirebaseSetup, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text("Connect Firebase Telemetry")
                        }
                    }
                }
            }
        }

        // GitHub Release Downloads Chart
        item {
            GlassCard {
                Text("Release Downloads (Live GitHub)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Exact APK download counts per version from CineNova-Releases",
                    style = MaterialTheme.typography.bodySmall,
                    color = AdminTextSecondary
                )
                Spacer(Modifier.height(10.dp))
                if (state.releases.isEmpty()) {
                    Text("No releases loaded yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                } else {
                    val maxDl = state.releases.maxOf { it.totalDownloads }.coerceAtLeast(1)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.releases.take(8).forEach { rel ->
                            MetricProgressBar(
                                label = "${rel.tagName}  (M:${rel.mobileDownloads} / TV:${rel.tvDownloads})",
                                countText = "${rel.totalDownloads} DL",
                                fraction = rel.totalDownloads.toFloat() / maxDl.toFloat(),
                                color = AdminCyan
                            )
                        }
                    }
                }
            }
        }

        // Quick Actions & Firebase Console Shortcuts
        item {
            GlassCard {
                Text("Quick Actions & Firebase Console", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onOpenPosters,
                        modifier = Modifier.weight(1f).height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AdminPrimary)
                    ) {
                        Text("Push Poster", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { copyAndToast(context, GitHubAdminClient.DOWNLOAD_PAGE_URL, "Copied download page link") },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Copy Link")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { openUrl(context, "https://console.firebase.google.com/project/$fbProject/analytics/realtime") },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Realtime Users")
                    }
                    OutlinedButton(
                        onClick = { openUrl(context, "https://console.firebase.google.com/project/$fbProject/messaging") },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("FCM Console")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { openUrl(context, "https://console.firebase.google.com/project/$fbProject/analytics/app/android:com.aistudio.cinepulse.kxmrvq/overview") },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("GA4 Countries")
                    }
                    OutlinedButton(
                        onClick = { openUrl(context, GitHubAdminClient.DOWNLOAD_PAGE_URL) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Open index.html")
                    }
                }
            }
        }
    }
}

private fun flagFor(code: String): String {
    if (code.length != 2) return "🌍"
    val first = Character.codePointAt(code.uppercase(), 0) - 0x41 + 0x1F1E6
    val second = Character.codePointAt(code.uppercase(), 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

internal fun copyAndToast(context: Context, text: String, msg: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("CineNova Admin", text))
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}

internal fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
