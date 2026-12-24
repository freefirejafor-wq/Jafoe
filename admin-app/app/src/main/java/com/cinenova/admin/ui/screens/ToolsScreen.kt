package com.cinenova.admin.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinenova.admin.data.model.AdminConfig
import com.cinenova.admin.data.storage.StoredFirebaseSettings
import com.cinenova.admin.ui.components.GlassCard
import com.cinenova.admin.ui.components.StatusPill
import com.cinenova.admin.ui.theme.AdminCyan
import com.cinenova.admin.ui.theme.AdminPrimary
import com.cinenova.admin.ui.theme.AdminRed
import com.cinenova.admin.ui.theme.AdminTextMuted
import com.cinenova.admin.ui.theme.AdminTextSecondary
import com.cinenova.admin.ui.viewmodel.AdminUiState

@Composable
fun ToolsScreen(
    state: AdminUiState,
    onUpdateConfig: ((AdminConfig) -> AdminConfig) -> Unit,
    onRunHealthCheck: () -> Unit,
    onSaveFirebaseSettings: (StoredFirebaseSettings) -> Unit,
    onApplyRawJson: (String) -> String?,
    buildFcmPayload: (String, String, String, String) -> String,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val cfg = state.config

    var fbProject by remember(state.firebaseSettings) { mutableStateOf(state.firebaseSettings.projectId) }
    var fbDb by remember(state.firebaseSettings) { mutableStateOf(state.firebaseSettings.databaseId) }
    var fbKey by remember(state.firebaseSettings) { mutableStateOf(state.firebaseSettings.webApiKey) }
    var fbUrl by remember(state.firebaseSettings) { mutableStateOf(state.firebaseSettings.telemetryUrl) }

    var rawJson by remember(state.rawConfigJson) { mutableStateOf(state.rawConfigJson) }
    var jsonError by remember { mutableStateOf<String?>(null) }

    var fcmTitle by remember { mutableStateOf("🔥 New HD Drop on CineNova!") }
    var fcmBody by remember { mutableStateOf("Stream fresh 2026 movies, anime & K-drama in HD.") }
    var fcmImage by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Auto-Push Scheduler
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Push Engine", style = MaterialTheme.typography.titleMedium)
                        Text("MovieBox-style local poster notifications", style = MaterialTheme.typography.bodySmall, color = AdminTextSecondary)
                    }
                    Switch(
                        checked = cfg.autoPushEnabled,
                        onCheckedChange = { on -> onUpdateConfig { it.copy(autoPushEnabled = on) } }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        Triple("8/d", 8, 120),
                        Triple("5/d", 5, 180),
                        Triple("2/d", 2, 360),
                        Triple("Off", 0, 180)
                    ).forEach { (label, cap, mins) ->
                        FilterChip(
                            selected = cfg.autoPushDailyCap == cap,
                            onClick = {
                                onUpdateConfig {
                                    it.copy(
                                        autoPushEnabled = cap > 0,
                                        autoPushDailyCap = cap,
                                        autoPushIntervalMinutes = mins
                                    )
                                }
                            },
                            label = { Text(label) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cfg.autoPushDailyCap.toString(),
                        onValueChange = { s -> s.toIntOrNull()?.let { v -> onUpdateConfig { it.copy(autoPushDailyCap = v.coerceIn(0, 50)) } } },
                        label = { Text("Cap/day") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cfg.autoPushIntervalMinutes.toString(),
                        onValueChange = { s -> s.toIntOrNull()?.let { v -> onUpdateConfig { it.copy(autoPushIntervalMinutes = v.coerceIn(15, 1440)) } } },
                        label = { Text("Interval(m)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cfg.autoPushFirstDelayMinutes.toString(),
                        onValueChange = { s -> s.toIntOrNull()?.let { v -> onUpdateConfig { it.copy(autoPushFirstDelayMinutes = v.coerceIn(1, 120)) } } },
                        label = { Text("Delay(m)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // In-App Broadcast Notice
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("In-App Notice & Alert", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = cfg.noticeEnabled,
                        onCheckedChange = { on -> onUpdateConfig { it.copy(noticeEnabled = on) } }
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfg.noticeTitle,
                    onValueChange = { v -> onUpdateConfig { it.copy(noticeTitle = v) } },
                    label = { Text("Notice Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = cfg.noticeMessage,
                    onValueChange = { v -> onUpdateConfig { it.copy(noticeMessage = v) } },
                    label = { Text("Notice Message") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cfg.noticeActionLabel,
                        onValueChange = { v -> onUpdateConfig { it.copy(noticeActionLabel = v) } },
                        label = { Text("Button") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cfg.noticeActionUrl,
                        onValueChange = { v -> onUpdateConfig { it.copy(noticeActionUrl = v) } },
                        label = { Text("HTTPS URL") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f)
                    )
                }
            }
        }

        // Firebase Telemetry Setup (Live Online / Country / Installs)
        item {
            GlassCard {
                Text("Firebase Live Telemetry Setup", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Reads real online users, installs, and country stats from Firestore analytics/live_summary OR a custom HTTPS JSON endpoint.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AdminTextSecondary
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = fbProject, onValueChange = { fbProject = it }, label = { Text("Firebase Project ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = fbDb, onValueChange = { fbDb = it }, label = { Text("Firestore Database ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = fbKey,
                    onValueChange = { fbKey = it },
                    label = { Text("Firebase Web API Key (stored encrypted)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = fbUrl, onValueChange = { fbUrl = it }, label = { Text("Or Custom Telemetry JSON URL (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onSaveFirebaseSettings(StoredFirebaseSettings(fbProject, fbDb, fbKey, fbUrl)) },
                    colors = ButtonDefaults.buttonColors(containerColor = AdminPrimary),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Save & Refresh Telemetry", fontWeight = FontWeight.Bold)
                }
            }
        }

        // FCM Topic Payload Builder
        item {
            GlassCard {
                Text("FCM Instant Push Builder", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = fcmTitle, onValueChange = { fcmTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = fcmBody, onValueChange = { fcmBody = it }, label = { Text("Message") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = fcmImage, onValueChange = { fcmImage = it }, label = { Text("Poster URL (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        copyAndToast(context, buildFcmPayload(fcmTitle, fcmBody, fcmImage, ""), "Copied FCM JSON payload!")
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Copy cinenova_all FCM JSON")
                }
            }
        }

        // Server Health Check
        item {
            GlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live Server Health", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = onRunHealthCheck, enabled = !state.isCheckingHealth, modifier = Modifier.height(48.dp)) {
                        Text(if (state.isCheckingHealth) "Checking…" else "Ping All")
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (state.healthChecks.isEmpty()) {
                    Text("Tap Ping All to test mirror response times.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.healthChecks.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(entry.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                StatusPill(
                                    text = if (entry.ok) "${entry.latencyMs}ms • ${entry.statusCode}" else "ERR",
                                    ok = entry.ok
                                )
                            }
                        }
                    }
                }
            }
        }

        // Raw JSON Editor & Backup
        item {
            GlassCard {
                Text("Live config.json Editor", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it; jsonError = null },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                )
                jsonError?.let {
                    Text(it, color = AdminRed, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { copyAndToast(context, rawJson, "Copied config.json backup") },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Copy Backup")
                    }
                    Button(
                        onClick = { jsonError = onApplyRawJson(rawJson) },
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text("Apply JSON")
                    }
                }
            }
        }

        // Recent Config Commit History
        item {
            GlassCard {
                Text("Recent Publish History", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                if (state.commits.isEmpty()) {
                    Text("No commit history loaded.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.commits.take(8).forEach { c ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(c.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text(c.sha, style = MaterialTheme.typography.labelSmall, color = AdminCyan)
                            }
                        }
                    }
                }
            }
        }

        // Sign Out
        item {
            OutlinedButton(
                onClick = onSignOut,
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Sign Out & Clear Encrypted Token", color = AdminRed, fontWeight = FontWeight.Bold)
            }
        }
    }
}
