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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinenova.admin.data.model.AdminConfig
import com.cinenova.admin.data.model.GitHubReleaseInfo
import com.cinenova.admin.ui.components.GlassCard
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
fun UpdatesScreen(
    state: AdminUiState,
    onUpdateConfig: ((AdminConfig) -> AdminConfig) -> Unit,
    onDownloadAndTestApk: (String, String) -> Unit,
    onRolloutRelease: (GitHubReleaseInfo, Boolean, Boolean, Boolean, String) -> Unit
) {
    val cfg = state.config
    val latest = state.latestRelease
    var includeMobile by remember { mutableStateOf(true) }
    var includeTv by remember { mutableStateOf(true) }
    var rolloutForce by remember { mutableStateOf(false) }
    var changelog by remember(latest?.tagName) {
        mutableStateOf("Faster streaming, bug fixes, and smoother playback.")
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Staged Update Approval Gate (Test on Admin Phone FIRST -> 1-Click Rollout)
        item {
            GlassCard(
                borderColor = if (state.pendingApprovalRelease != null) AdminGold.copy(alpha = 0.7f) else AdminGreen.copy(alpha = 0.4f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Admin Update Approval Gate", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "When ON, users only get a new update after you test & approve it here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AdminTextSecondary
                        )
                    }
                    Switch(
                        checked = cfg.requireAdminUpdateApproval,
                        onCheckedChange = { on -> onUpdateConfig { it.copy(requireAdminUpdateApproval = on) } }
                    )
                }
                Spacer(Modifier.height(10.dp))

                if (latest == null) {
                    Text("No GitHub release found yet.", style = MaterialTheme.typography.bodySmall, color = AdminTextMuted)
                } else {
                    val isPending = state.pendingApprovalRelease != null
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(
                            text = if (isPending) "READY TO TEST" else "LIVE TO USERS",
                            ok = if (isPending) null else true
                        )
                        Text(latest.tagName, style = MaterialTheme.typography.titleSmall)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Live Mobile: v${cfg.mobileLatestVersionName.ifBlank { cfg.latestVersionName }} (code ${if (cfg.mobileLatestVersionCode > 0) cfg.mobileLatestVersionCode else cfg.latestVersionCode})  •  " +
                            "Live TV: v${cfg.tvLatestVersionName.ifBlank { cfg.latestVersionName }} (code ${if (cfg.tvLatestVersionCode > 0) cfg.tvLatestVersionCode else cfg.latestVersionCode})",
                        style = MaterialTheme.typography.labelSmall,
                        color = AdminTextMuted
                    )
                    Spacer(Modifier.height(10.dp))

                    // Test APKs on Admin phone before approving
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        latest.mobileApkAsset?.let { mAsset ->
                            OutlinedButton(
                                onClick = { onDownloadAndTestApk(mAsset.downloadUrl, mAsset.name) },
                                enabled = state.apkDownloadProgress == null,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Test Mobile")
                            }
                        }
                        latest.tvApkAsset?.let { tAsset ->
                            OutlinedButton(
                                onClick = { onDownloadAndTestApk(tAsset.downloadUrl, tAsset.name) },
                                enabled = state.apkDownloadProgress == null,
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Test TV APK")
                            }
                        }
                    }

                    state.apkDownloadProgress?.let { prog ->
                        Spacer(Modifier.height(8.dp))
                        Text("Downloading ${state.downloadingApkName} (${(prog * 100).toInt()}%)…", style = MaterialTheme.typography.labelSmall, color = AdminCyan)
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(progress = { prog }, modifier = Modifier.fillMaxWidth())
                    }
                    state.pendingApkMessage?.let { msg ->
                        Spacer(Modifier.height(6.dp))
                        Text(msg, style = MaterialTheme.typography.bodySmall, color = AdminGreen)
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = includeMobile, onCheckedChange = { includeMobile = it })
                        Text("Mobile", style = MaterialTheme.typography.bodySmall)
                        Checkbox(checked = includeTv, onCheckedChange = { includeTv = it })
                        Text("TV", style = MaterialTheme.typography.bodySmall)
                        Checkbox(checked = rolloutForce, onCheckedChange = { rolloutForce = it })
                        Text("Force Update", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = changelog,
                        onValueChange = { changelog = it },
                        label = { Text("Update Message / Changelog") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onRolloutRelease(latest, includeMobile, includeTv, rolloutForce, changelog) },
                        enabled = (includeMobile || includeTv) && !state.isPublishing,
                        colors = ButtonDefaults.buttonColors(containerColor = AdminPrimary),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text("1-Click Rollout ${latest.tagName} to All Users", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Maintenance Mode
        item {
            GlassCard(borderColor = if (cfg.maintenanceMode) AdminRed.copy(alpha = 0.7f) else AdminPrimary.copy(alpha = 0.25f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Maintenance Mode", style = MaterialTheme.typography.titleMedium)
                        Text("Pauses online browsing while Offline Vault still works", style = MaterialTheme.typography.bodySmall, color = AdminTextSecondary)
                    }
                    Switch(
                        checked = cfg.maintenanceMode,
                        onCheckedChange = { on -> onUpdateConfig { it.copy(maintenanceMode = on) } }
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfg.maintenanceTitle,
                    onValueChange = { v -> onUpdateConfig { it.copy(maintenanceTitle = v) } },
                    label = { Text("Maintenance Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfg.maintenanceMessage,
                    onValueChange = { v -> onUpdateConfig { it.copy(maintenanceMessage = v) } },
                    label = { Text("Maintenance Message") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Manual Version Overrides
        item {
            GlassCard {
                Text("Manual Update Override", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfg.updateTitle,
                    onValueChange = { v -> onUpdateConfig { it.copy(updateTitle = v) } },
                    label = { Text("Update Dialog Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfg.updateUrl,
                    onValueChange = { v -> onUpdateConfig { it.copy(updateUrl = v) } },
                    label = { Text("Default APK URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Force Update Required", style = MaterialTheme.typography.titleSmall)
                    Switch(
                        checked = cfg.forceUpdate,
                        onCheckedChange = { on -> onUpdateConfig { it.copy(forceUpdate = on) } }
                    )
                }
            }
        }
    }
}
