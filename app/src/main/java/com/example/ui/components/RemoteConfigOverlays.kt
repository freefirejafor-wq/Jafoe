package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.BuildConfig
import com.example.R
import com.example.data.local.InAppApkUpdater
import com.example.data.local.InstallLaunchResult
import com.example.data.local.UserPreferences
import com.example.data.model.ApiStatusInfo
import java.io.File
import com.example.data.model.ContentSource
import com.example.data.remote.RemoteAppConfig
import com.example.data.remote.RemoteConfigRepository
import com.example.ui.theme.CinemaGold
import com.example.ui.theme.CinemaRed
import com.example.ui.theme.CinedorIcons
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ErrorRed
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
import com.example.ui.theme.SoraFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.RemoteConfigUiState

internal fun openExternalHttpsUrl(context: Context, url: String) {
    val safe = RemoteConfigRepository.sanitizeHttpsUrl(url)
    if (safe.isBlank()) return
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safe)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "Could not open link", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun RemoteNoticeBanner(
    config: RemoteAppConfig,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianCard,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .border(0.75.dp, GlassHairline, RoundedCornerShape(14.dp))
            .testTag("remote_notice_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(CinemaRed),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CinedorIcons.Campaign,
                    contentDescription = null,
                    tint = PureWhite,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = config.noticeTitle,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = PureWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = config.noticeMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (config.noticeActionUrl.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(PureWhite)
                            .clickable { openExternalHttpsUrl(context, config.noticeActionUrl) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = config.noticeActionLabel.ifBlank { "Open Link" },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = OnPureWhite
                        )
                        Icon(
                            imageVector = CinedorIcons.OpenInNew,
                            contentDescription = null,
                            tint = OnPureWhite,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_notice_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss announcement",
                    tint = TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun RemoteSponsorPromoCard(
    config: RemoteAppConfig,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = ObsidianCard,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .border(0.75.dp, GlassHairline, RoundedCornerShape(14.dp))
            .clickable { openExternalHttpsUrl(context, config.sponsorUrl) }
            .testTag("remote_sponsor_promo_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(CinemaGold.copy(alpha = 0.16f))
                        .border(0.5.dp, CinemaGold.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = config.sponsorBadge.ifBlank { "SPONSORED" },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                            letterSpacing = 0.5.sp
                        ),
                        color = CinemaGold
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = config.sponsorTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = PureWhite,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (config.sponsorSubtitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = config.sponsorSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(PureWhite)
                    .clickable { openExternalHttpsUrl(context, config.sponsorUrl) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = config.sponsorActionLabel.ifBlank { "Open" },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = OnPureWhite
                )
                Icon(
                    imageVector = CinedorIcons.OpenInNew,
                    contentDescription = null,
                    tint = OnPureWhite,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
fun RemoteUpdateDialog(
    config: RemoteAppConfig,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val dlState by InAppApkUpdater.downloadState.collectAsState()
    val isDownloading = dlState.isDownloading && dlState.apkUrl == config.updateUrl
    val progressFraction = if (dlState.apkUrl == config.updateUrl) dlState.progressFraction else 0f
    val downloadedBytes = if (dlState.apkUrl == config.updateUrl) dlState.downloadedBytes else 0L
    val totalBytes = if (dlState.apkUrl == config.updateUrl) dlState.totalBytes else -1L
    val downloadedFile = dlState.downloadedFile?.takeIf { dlState.apkUrl == config.updateUrl }
    var needsInstallPermission by remember { mutableStateOf(false) }
    var localErrorMessage by remember { mutableStateOf<String?>(null) }
    val errorMessage = localErrorMessage ?: dlState.errorMessage.takeIf { dlState.apkUrl == config.updateUrl }
    val primaryActionFocus = remember { FocusRequester() }
    val isTvDevice = remember(context) { context.isAndroidTvDevice() }

    LaunchedEffect(isTvDevice) {
        if (isTvDevice) {
            runCatching { primaryActionFocus.requestFocus() }
        }
    }

    fun triggerInstall(file: File) {
        when (InAppApkUpdater.launchApkInstall(context, file)) {
            InstallLaunchResult.LAUNCHED -> {
                needsInstallPermission = false
                localErrorMessage = null
            }
            InstallLaunchResult.NEEDS_PERMISSION -> {
                needsInstallPermission = true
                localErrorMessage = null
                val opened = InAppApkUpdater.openUnknownSourcesSettings(context)
                if (opened) {
                    Toast.makeText(
                        context,
                        "Allow 'Install unknown apps' for CineNova, then tap Install Now",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    localErrorMessage = "Enable 'Install unknown apps' in TV Settings → Security for CineNova, then tap Install Now."
                }
            }
            InstallLaunchResult.FAILED -> {
                localErrorMessage = "Could not launch installer on this device. Tap Download in Browser below."
            }
        }
    }

    Dialog(
        onDismissRequest = {
            if (!config.forceUpdate && !isDownloading) onDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = !config.forceUpdate && !isDownloading,
            dismissOnClickOutside = !config.forceUpdate && !isDownloading
        )
    ) {
        val cardShape = RoundedCornerShape(26.dp)
        val ctaShape = RoundedCornerShape(16.dp)
        val cardBg = remember {
            Brush.verticalGradient(
                listOf(
                    Color(0xFF18284B),
                    Color(0xFF0E172E),
                    Color(0xFF0A1121)
                )
            )
        }
        val cardBorder = remember {
            Brush.linearGradient(
                listOf(
                    ElectricCyan.copy(alpha = 0.58f),
                    Color.White.copy(alpha = 0.16f),
                    CinemaRed.copy(alpha = 0.48f)
                )
            )
        }

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val maxDialogHeight = (maxHeight * 0.88f).coerceAtLeast(320.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxDialogHeight)
                    .shadow(
                        elevation = 22.dp,
                        shape = cardShape,
                        ambientColor = Color.Black,
                        spotColor = CinemaRed.copy(alpha = 0.55f)
                    )
                    .clip(cardShape)
                    .background(cardBg, cardShape)
                    .border(1.dp, cardBorder, cardShape)
                    .testTag("remote_update_dialog")
            ) {
                // Subtle top ambient Sapphire glow inside the glass card
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(110.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    ElectricCyan.copy(alpha = 0.16f),
                                    Color.Transparent
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                // Glowing ambient halo + sculpted icon squircle
                Box(
                    modifier = Modifier.size(76.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        ElectricCyan.copy(alpha = 0.34f),
                                        CinemaRed.copy(alpha = 0.12f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .shadow(10.dp, RoundedCornerShape(18.dp), spotColor = ElectricCyan)
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF399BFF), CinemaRed, Color(0xFF143880))
                                )
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = CinedorIcons.SystemUpdate,
                            contentDescription = null,
                            tint = PureWhite,
                            modifier = Modifier.size(29.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Sleek glass version transition pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF0A1224).copy(alpha = 0.72f))
                        .border(0.75.dp, ElectricCyan.copy(alpha = 0.38f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        ),
                        color = Color(0xFF9EB0CC)
                    )
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = ElectricCyan
                    )
                    Text(
                        text = "v${config.latestVersionName}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = SoraFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = ElectricCyan
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = config.updateTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = SoraFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.5.sp,
                        lineHeight = 23.sp
                    ),
                    color = PureWhite,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(12.dp))

                // Structured "What's New" changelog box
                val changelogLines = remember(config.updateMessage) {
                    config.updateMessage
                        .lines()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .map { line ->
                            line.replace(Regex("""^(?:[-*•]+|\d+[.)])\s*"""), "").trim()
                        }
                        .filter { it.isNotBlank() }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF091224).copy(alpha = 0.78f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "WHAT'S NEW",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 10.sp,
                            letterSpacing = 1.1.sp
                        ),
                        color = ElectricCyan
                    )
                    if (changelogLines.size <= 1) {
                        Text(
                            text = changelogLines.firstOrNull() ?: config.updateMessage,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 12.8.sp,
                                lineHeight = 18.sp
                            ),
                            color = Color(0xFFD2DDF0)
                        )
                    } else {
                        changelogLines.forEach { bullet ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(ElectricCyan)
                                )
                                Text(
                                    text = bullet,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.5.sp
                                    ),
                                    color = Color(0xFFD2DDF0),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                if (isDownloading) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                    ) {
                        if (totalBytes > 0L) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progressFraction.coerceIn(0.04f, 1f))
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(Brush.horizontalGradient(listOf(CinemaRed, ElectricCyan)))
                            )
                        } else {
                            LinearProgressIndicator(
                                color = ElectricCyan,
                                trackColor = Color.Transparent,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    val pctText = if (totalBytes > 0L) "${(progressFraction * 100f).toInt()}%" else ""
                    val dlMb = downloadedBytes / (1024.0 * 1024.0)
                    val totMb = if (totalBytes > 0L) totalBytes / (1024.0 * 1024.0) else 0.0
                    val statusLine = if (totalBytes > 0L) {
                        String.format("Downloading %s • %.1f / %.1f MB", pctText, dlMb, totMb)
                    } else {
                        String.format("Downloading update… %.1f MB", dlMb)
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = ElectricCyan
                    )
                }

                    }
                if (needsInstallPermission && downloadedFile != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Download complete! Allow 'Install unknown apps' for CineNova, then tap Install Now.",
                        style = MaterialTheme.typography.labelSmall,
                        color = CinemaGold,
                        textAlign = TextAlign.Center
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = ErrorRed,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))

                val readyApk by androidx.compose.runtime.produceState<java.io.File?>(initialValue = null, downloadedFile) {
                    val f = downloadedFile
                    value = if (f == null) {
                        null
                    } else {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            f.takeIf { it.exists() && it.length() > 500_000L && InAppApkUpdater.isApkNewerThanInstalled(context, it) }
                        }
                    }
                }
                val primaryEnabled = !isDownloading
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(ctaShape)
                        .background(
                            if (primaryEnabled) {
                                Brush.horizontalGradient(listOf(CinemaRed, com.example.ui.theme.CinemaRedDark))
                            } else {
                                Brush.horizontalGradient(
                                    listOf(ObsidianSurfaceVariant, ObsidianSurfaceVariant)
                                )
                            }
                        )
                        .border(
                            0.85.dp,
                            Color.White.copy(alpha = if (primaryEnabled) 0.42f else 0.14f),
                            ctaShape
                        )
                        .focusRequester(primaryActionFocus)
                        .tvFocusHighlight(ctaShape, PureWhite)
                        .clickable(enabled = primaryEnabled) {
                            val verifiedApk = readyApk
                            if (verifiedApk != null) {
                                triggerInstall(verifiedApk)
                                return@clickable
                            }
                            if (!InAppApkUpdater.isDirectApkUrl(config.updateUrl)) {
                                openExternalHttpsUrl(context, config.updateUrl)
                                return@clickable
                            }
                            localErrorMessage = null
                            needsInstallPermission = false
                            InAppApkUpdater.startBackgroundDownload(
                                context = context,
                                apkUrl = config.updateUrl,
                                patchUrl = config.patchUrl,
                                patchFromVersionCode = config.patchFromVersionCode,
                                patchTargetSha256 = config.patchTargetSha256,
                                onCompleted = { result ->
                                    result.onSuccess { file ->
                                        triggerInstall(file)
                                    }.onFailure { err ->
                                        localErrorMessage = err.message ?: "Download failed. Please retry."
                                    }
                                }
                            )
                        }
                        .testTag("update_now_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                color = PureWhite,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Downloading…",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = SoraFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                ),
                                color = PureWhite
                            )
                        } else {
                            Icon(
                                imageVector = CinedorIcons.SystemUpdate,
                                contentDescription = null,
                                tint = PureWhite,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (readyApk != null) "Install Now" else stringResource(R.string.update_now),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = SoraFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                ),
                                color = PureWhite
                            )
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = { openExternalHttpsUrl(context, config.updateUrl) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(
                            text = "Download in Browser",
                            color = ElectricCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (!config.forceUpdate && !isDownloading) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = onDismiss,
                        shape = ctaShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .tvFocusHighlight(ctaShape, PureWhite)
                            .testTag("update_later_button")
                    ) {
                        Text(
                            text = stringResource(R.string.update_later),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.5.sp
                            ),
                            color = Color(0xFFAAB8D0)
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
fun MaintenanceOverlayScreen(
    config: RemoteAppConfig,
    isRefreshing: Boolean,
    readyOfflineCount: Int,
    onRetry: () -> Unit,
    onOpenOfflineDownloads: () -> Unit,
    onOpenSecretControl: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapMs by remember { mutableLongStateOf(0L) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
            .testTag("maintenance_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ObsidianCard,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.75.dp, GlassHairline, RoundedCornerShape(18.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CineNovaBrandMark(
                    size = 68.dp,
                    cornerRadius = 18.dp,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        val now = System.currentTimeMillis()
                        tapCount = if (now - lastTapMs <= 2500L) tapCount + 1 else 1
                        lastTapMs = now
                        if (tapCount >= 7) {
                            tapCount = 0
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOpenSecretControl()
                        }
                    }
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(CinemaGold.copy(alpha = 0.16f))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        tint = CinemaGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Maintenance Mode",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = CinemaGold
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = config.maintenanceTitle,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = PureWhite,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = config.maintenanceMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = onRetry,
                    enabled = !isRefreshing,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PureWhite,
                        contentColor = OnPureWhite
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .testTag("maintenance_retry_button")
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = OnPureWhite
                        )
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.maintenance_check_again),
                        fontWeight = FontWeight.Bold
                    )
                }

                if (readyOfflineCount > 0) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenOfflineDownloads,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .testTag("maintenance_offline_button")
                    ) {
                        Icon(
                            imageVector = CinedorIcons.DownloadForOffline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${stringResource(R.string.maintenance_watch_offline)} ($readyOfflineCount)",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (config.supportUrl.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = { openExternalHttpsUrl(context, config.supportUrl) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                    ) {
                        Text(config.supportLabel, color = TextSecondary, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = CinedorIcons.OpenInNew,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecretControlBottomSheet(
    preferences: UserPreferences,
    remoteState: RemoteConfigUiState,
    apiStatus: ApiStatusInfo?,
    isDualSiteActive: Boolean,
    onDismiss: () -> Unit,
    onSyncRemoteConfig: () -> Unit,
    onUpdateRemoteConfigUrl: (String) -> Unit,
    onUpdateSource: (ContentSource) -> Unit,
    onFollowRemoteSource: () -> Unit,
    onPingEngine: () -> Unit
) {
    val context = LocalContext.current
    var configUrlDraft by remember {
        mutableStateOf(preferences.remoteConfigUrl.ifBlank { RemoteConfigRepository.DEFAULT_CONFIG_URL })
    }
    var testingNotif by remember { mutableStateOf(false) }
    val cfg = remoteState.config
    val notifAllowed = remember(context) {
        com.example.data.local.ContentAlertScheduler.canPostNotifications(context)
    }

    LaunchedEffect(testingNotif) {
        if (!testingNotif) return@LaunchedEffect
        val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                com.example.data.local.ContentAlertScheduler.ensureNotificationChannel(context)
                com.example.data.local.ContentAlertScheduler.postNextFromPoolOrRemote(context, fromDismiss = false)
            }.getOrDefault(false)
        }
        Toast.makeText(
            context,
            if (ok) "Test notification sent!" else "Enable notification permission or open Home once first.",
            Toast.LENGTH_SHORT
        ).show()
        testingNotif = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
                .testTag("secret_control_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CineNovaBrandMark(size = 40.dp, cornerRadius = 11.dp)
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.secret_control_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = SoraFontFamily,
                                    fontWeight = FontWeight.ExtraBold
                                ),
                                color = TextPrimary
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ElectricCyan.copy(alpha = 0.16f))
                                    .border(0.6.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "PRO",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 9.sp
                                    ),
                                    color = ElectricCyan
                                )
                            }
                        }
                        Text(
                            text = "${stringResource(R.string.secret_control_subtitle)} • v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isDualSiteActive) LiveEmerald.copy(alpha = 0.16f) else ObsidianCard)
                        .border(
                            0.75.dp,
                            if (isDualSiteActive) LiveEmerald.copy(alpha = 0.35f) else ObsidianBorder,
                            RoundedCornerShape(8.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isDualSiteActive) "DUAL-SITE" else "DIRECT",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = if (isDualSiteActive) LiveEmerald else TextSecondary
                    )
                }
            }

            // 1. Live System Snapshot Grid
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live Status Overview",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = when {
                                remoteState.isLoading -> "Syncing…"
                                remoteState.isLiveSynced -> "● Live Synced"
                                else -> "● ${remoteState.lastError ?: "Local Default"}"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (remoteState.isLiveSynced) LiveEmerald else CinemaGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusMiniPill(
                            label = "Notice: ${if (cfg.hasActiveNotice) "ON" else "OFF"}",
                            active = cfg.hasActiveNotice,
                            modifier = Modifier.weight(1f)
                        )
                        StatusMiniPill(
                            label = "Maint: ${if (cfg.maintenanceMode) "ON" else "OFF"}",
                            active = cfg.maintenanceMode,
                            modifier = Modifier.weight(1f)
                        )
                        StatusMiniPill(
                            label = "Remote v${cfg.latestVersionName}",
                            active = cfg.hasUpdateAvailable,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusMiniPill(
                            label = "Hero Pins: ${cfg.pinnedHeroItems.size}",
                            active = cfg.pinnedHeroItems.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        )
                        StatusMiniPill(
                            label = "Shelf Pins: ${cfg.pinnedShelfItems.size}",
                            active = cfg.pinnedShelfItems.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        )
                        StatusMiniPill(
                            label = "Hidden: ${cfg.hiddenHomeSections.size}",
                            active = cfg.hiddenHomeSections.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    StatusMiniPill(
                        label = if (cfg.autoPushEnabled) {
                            "Auto-Push: ON • ${cfg.autoPushDailyCap}/day • ${cfg.autoPushIntervalMinutes}m • Perm: ${if (notifAllowed) "OK" else "OFF"}"
                        } else {
                            "Auto-Push: OFF • Perm: ${if (notifAllowed) "OK" else "OFF"}"
                        },
                        active = cfg.autoPushEnabled && notifAllowed,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 2. Owner Quick Tools (Web Admin, Test Push, Copy Diagnostics)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Quick Admin Actions",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                openExternalHttpsUrl(
                                    context,
                                    "https://adriyanmimu-tech.github.io/CineNova-Releases/admin.html"
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = Color(0xFF06111F)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("open_web_admin_button")
                        ) {
                            Icon(
                                imageVector = CinedorIcons.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Web Admin", fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { if (!testingNotif) testingNotif = true },
                            enabled = !testingNotif,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_push_notif_button")
                        ) {
                            if (testingNotif) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = PureWhite
                                )
                            } else {
                                Icon(
                                    imageVector = CinedorIcons.Campaign,
                                    contentDescription = null,
                                    tint = PureWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Test Push", color = PureWhite, maxLines = 1)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val report = buildString {
                                    appendLine("CineNova v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                                    appendLine("Android API: ${android.os.Build.VERSION.SDK_INT} (${android.os.Build.MODEL})")
                                    appendLine("Source: ${preferences.source.name} | DualSite=$isDualSiteActive")
                                    appendLine("NotifPerm: $notifAllowed | AutoPush=${cfg.autoPushEnabled} (${cfg.autoPushDailyCap}/d, ${cfg.autoPushIntervalMinutes}m)")
                                    appendLine("Synced: ${remoteState.isLiveSynced} | RemoteVer=${cfg.latestVersionName}")
                                    appendLine("Engine: ${apiStatus?.statusText ?: "Unchecked"}")
                                    appendLine("ConfigURL: ${remoteState.activeUrl}")
                                    val lastCrash = runCatching {
                                        context.applicationContext
                                            .getSharedPreferences("cinenova_crash_log", Context.MODE_PRIVATE)
                                            .getString("last_crash", null)
                                    }.getOrNull()
                                    if (!lastCrash.isNullOrBlank()) {
                                        appendLine("LastCrash: $lastCrash")
                                    }
                                }
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(android.content.ClipData.newPlainText("CineNova Diagnostics", report))
                                Toast.makeText(context, "Diagnostics copied!", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_diagnostics_button")
                        ) {
                            Text("Copy Diagnostics", color = TextSecondary, fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(
                                    android.content.ClipData.newPlainText("CineNova Config URL", remoteState.activeUrl)
                                )
                                Toast.makeText(context, "Config URL copied!", Toast.LENGTH_SHORT).show()
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("copy_config_url_button")
                        ) {
                            Text("Copy Config URL", color = TextSecondary, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }

            // 3. GitHub Remote Config Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (remoteState.isLiveSynced) CinedorIcons.CloudDone else CinedorIcons.CloudOff,
                            contentDescription = null,
                            tint = if (remoteState.isLiveSynced) LiveEmerald else CinemaGold,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = "Remote Config Endpoint",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                    }

                    OutlinedTextField(
                        value = configUrlDraft,
                        onValueChange = { configUrlDraft = it },
                        singleLine = true,
                        label = { Text("Raw config.json URL (https://)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = ObsidianBorder,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedLabelColor = ElectricCyan,
                            unfocusedLabelColor = TextSecondary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("secret_remote_config_url_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { onUpdateRemoteConfigUrl(configUrlDraft) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PureWhite,
                                contentColor = OnPureWhite
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_remote_url_button")
                        ) {
                            Text("Save & Sync", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                configUrlDraft = RemoteConfigRepository.DEFAULT_CONFIG_URL
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Default", color = TextSecondary)
                        }
                        IconButton(
                            onClick = onSyncRemoteConfig,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianSurface)
                                .testTag("sync_remote_config_button")
                        ) {
                            if (remoteState.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.sync_remote_config),
                                    tint = PureWhite
                                )
                            }
                        }
                    }
                }
            }

            // 4. Streaming Source & Engine Health Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = ObsidianCard,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ObsidianBorder, RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Catalog Source",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        if (preferences.hasLocalSourceOverride) {
                            TextButton(onClick = onFollowRemoteSource) {
                                Text("Follow Remote", color = ElectricCyan, fontSize = 12.sp)
                            }
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ContentSource.entries) { src ->
                            val selected = preferences.source == src
                            FilterChip(
                                selected = selected,
                                onClick = { onUpdateSource(src) },
                                label = { Text(src.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = PureWhite,
                                    selectedLabelColor = OnPureWhite,
                                    containerColor = ObsidianSurface,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = ObsidianBorder,
                                    selectedBorderColor = PureWhite
                                )
                            )
                        }
                    }

                    HorizontalDivider(color = ObsidianBorder.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Engine Diagnostics",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            Text(
                                text = apiStatus?.let {
                                    "${if (it.isOnline) "Online" else "Offline"} • ${it.statusText}"
                                } ?: "Tap Test Engine to check server response",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (apiStatus?.isOnline == true) LiveEmerald else TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onPingEngine,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("ping_engine_button")
                        ) {
                            Icon(
                                imageVector = CinedorIcons.Speed,
                                contentDescription = null,
                                tint = PureWhite,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.ping_engine), color = PureWhite)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusMiniPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) ElectricCyan.copy(alpha = 0.12f) else ObsidianSurface)
            .border(
                width = 0.75.dp,
                color = if (active) ElectricCyan.copy(alpha = 0.45f) else ObsidianBorder,
                shape = RoundedCornerShape(8.dp)
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            color = if (active) ElectricCyan else TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
