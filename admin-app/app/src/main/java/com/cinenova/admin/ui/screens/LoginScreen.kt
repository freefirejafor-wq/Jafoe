package com.cinenova.admin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinenova.admin.ui.components.GlassCard
import com.cinenova.admin.ui.theme.AdminBg
import com.cinenova.admin.ui.theme.AdminBgDeep
import com.cinenova.admin.ui.theme.AdminCyan
import com.cinenova.admin.ui.theme.AdminPrimary
import com.cinenova.admin.ui.theme.AdminRed
import com.cinenova.admin.ui.theme.AdminTextMuted
import com.cinenova.admin.ui.theme.AdminTextPrimary
import com.cinenova.admin.ui.theme.AdminTextSecondary

@Composable
fun LoginScreen(
    isVerifying: Boolean,
    error: String?,
    onLogin: (String) -> Unit
) {
    var tokenInput by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(AdminBg, AdminBgDeep))
            )
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        GlassCard(
            borderColor = AdminPrimary.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Brush.linearGradient(listOf(AdminPrimary, AdminCyan))),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "N",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Black,
                        color = AdminTextPrimary
                    )
                }
                Text(
                    text = "CineNova Admin",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Private Command Center combining GitHub Releases & Firebase Telemetry. Your token is encrypted with Android Keystore on this phone only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AdminTextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    label = { Text("GitHub Admin Token (Contents: Read/Write)") },
                    placeholder = { Text("github_pat_... or ghp_...") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = AdminRed,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Button(
                    onClick = { onLogin(tokenInput) },
                    enabled = !isVerifying,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AdminPrimary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    if (isVerifying) {
                        CircularProgressIndicator(
                            color = AdminTextPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Text("Unlock Command Center", fontWeight = FontWeight.Bold)
                    }
                }
                Text(
                    text = "Target: adriyanmimu-tech/CineNova-Releases • Firebase: cine-nova-14434",
                    style = MaterialTheme.typography.labelSmall,
                    color = AdminTextMuted,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
