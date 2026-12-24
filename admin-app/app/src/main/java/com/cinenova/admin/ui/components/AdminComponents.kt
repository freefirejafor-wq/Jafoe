package com.cinenova.admin.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinenova.admin.data.model.PinnedMediaItem
import com.cinenova.admin.ui.theme.AdminBgDeep
import com.cinenova.admin.ui.theme.AdminBorder
import com.cinenova.admin.ui.theme.AdminCard
import com.cinenova.admin.ui.theme.AdminCyan
import com.cinenova.admin.ui.theme.AdminGold
import com.cinenova.admin.ui.theme.AdminGreen
import com.cinenova.admin.ui.theme.AdminGreenBg
import com.cinenova.admin.ui.theme.AdminPrimary
import com.cinenova.admin.ui.theme.AdminRed
import com.cinenova.admin.ui.theme.AdminRedBg
import com.cinenova.admin.ui.theme.AdminSurface
import com.cinenova.admin.ui.theme.AdminSurfaceVar
import com.cinenova.admin.ui.theme.AdminTextMuted
import com.cinenova.admin.ui.theme.AdminTextPrimary
import com.cinenova.admin.ui.theme.AdminTextSecondary

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = AdminBorder.copy(alpha = 0.5f),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = AdminSurface,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
fun StatTile(
    label: String,
    value: String,
    subtitle: String,
    accent: Color = AdminCyan,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = AdminCard,
        border = BorderStroke(1.dp, AdminBorder.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accent)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = AdminTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = value,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = AdminTextPrimary,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = AdminTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    ok: Boolean? = true
) {
    val bg = when (ok) {
        true -> AdminGreenBg
        false -> AdminRedBg
        null -> AdminSurfaceVar
    }
    val fg = when (ok) {
        true -> AdminGreen
        false -> AdminRed
        null -> AdminGold
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.4f))
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun AdminPosterTile(
    item: PinnedMediaItem,
    badgeText: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.68f)
                .clip(RoundedCornerShape(12.dp))
                .background(AdminCard)
        ) {
            if (item.posterUrl.isNotBlank()) {
                AsyncImage(
                    model = item.posterUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, AdminBgDeep.copy(alpha = 0.78f)),
                            startY = 120f
                        )
                    )
            )
            if (item.rating.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = AdminBgDeep.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "★ ${item.rating}",
                        color = AdminGold,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (badgeText.isNotBlank()) AdminPrimary else AdminBgDeep.copy(alpha = 0.82f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            ) {
                Text(
                    text = badgeText.ifBlank { item.mediaType },
                    color = AdminTextPrimary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
            Text(
                text = "Tap to Push",
                color = AdminCyan,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Bold,
            color = AdminTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (item.year.isNotBlank()) {
            Text(
                text = item.year,
                style = MaterialTheme.typography.labelSmall,
                color = AdminTextMuted
            )
        }
    }
}

@Composable
fun MetricProgressBar(
    label: String,
    countText: String,
    fraction: Float,
    color: Color = AdminPrimary
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = AdminTextPrimary, fontWeight = FontWeight.SemiBold)
            Text(countText, style = MaterialTheme.typography.bodySmall, color = AdminCyan, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(AdminBgDeep)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceIn(0.03f, 1f))
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.horizontalGradient(listOf(AdminPrimary, color)))
            )
        }
    }
}

@Composable
fun MovieBoxNotifPreview(
    title: String,
    body: String,
    posterUrl: String,
    meta: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF141B2D),
        border = BorderStroke(1.dp, AdminBorder.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("CineNova • now", style = MaterialTheme.typography.labelSmall, color = AdminTextMuted)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = title.ifBlank { "Now Trending on CineNova!" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = body.ifBlank { "Tap to stream in crisp HD with auto subtitles." },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(meta, style = MaterialTheme.typography.labelSmall, color = AdminCyan)
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(width = 56.dp, height = 76.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AdminPrimary),
                contentAlignment = Alignment.Center
            ) {
                if (posterUrl.isNotBlank()) {
                    AsyncImage(
                        model = posterUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("N", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = AdminTextPrimary)
                }
            }
        }
    }
}

@Composable
fun PublishBar(
    status: String,
    isDirty: Boolean,
    isError: Boolean,
    isPublishing: Boolean,
    onPublish: () -> Unit
) {
    Surface(
        color = AdminBgDeep.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, if (isDirty) AdminGold.copy(alpha = 0.5f) else AdminBorder.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isDirty) "UNSAVED EDITS" else "LIVE SYNC",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isDirty) AdminGold else if (isError) AdminRed else AdminGreen
                )
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) AdminRed else AdminTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = onPublish,
                enabled = !isPublishing,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDirty) AdminPrimary else AdminSurfaceVar
                ),
                modifier = Modifier.height(48.dp)
            ) {
                if (isPublishing) {
                    CircularProgressIndicator(
                        color = AdminTextPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text("Publish Live", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}
