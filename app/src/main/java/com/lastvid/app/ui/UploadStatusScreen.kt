package com.lastvid.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lastvid.app.domain.BitrateCalculator
import com.lastvid.app.model.RecordedVideoInfo
import com.lastvid.app.model.UploadItemState
import com.lastvid.app.model.UploadStatus
import com.lastvid.app.model.WebhookItemState
import com.lastvid.app.model.WebhookStatus
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UploadStatusScreen(
    video: RecordedVideoInfo?,
    uploadStates: List<UploadItemState>,
    webhookStates: List<WebhookItemState>,
    localFileDeleted: Boolean,
    onRetryUpload: (String) -> Unit,
    onRetryWebhook: (String) -> Unit,
    onDeleteLocalFile: () -> Unit,
    onNewRecording: () -> Unit
) {
    val context = LocalContext.current
    val succeededUrls = uploadStates.mapNotNull { state ->
        state.url?.takeIf { state.status == UploadStatus.SUCCESS }?.let { state.server.name to it }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Uploads & Webhooks") })
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val text = succeededUrls.joinToString("\n") { (name, url) -> "$name: $url" }
                            copyToClipboard(context, "LastVid Links", text)
                        },
                        enabled = succeededUrls.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy All")
                    }
                    Button(
                        onClick = onNewRecording,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                    ) {
                        Text("New Recording")
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (video != null) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = video.fileName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${BitrateCalculator.formatSize(video.sizeBytes)} • " +
                                        "${BitrateCalculator.formatDuration(video.durationSeconds)} • " +
                                        "${video.resolutionLabel}@${video.fps}fps • " +
                                        if (video.muted) "Muted" else "Audio",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (localFileDeleted) {
                                    Text(
                                        text = "Local temp file deleted",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (!localFileDeleted) {
                                IconButton(onClick = onDeleteLocalFile) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete local recording",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Uploads (${succeededUrls.size}/${uploadStates.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (uploadStates.isEmpty()) {
                item {
                    Text(
                        text = "No upload servers were ticked.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(uploadStates, key = { it.server.id }) { item ->
                    UploadItemCard(
                        item = item,
                        onCopy = { url -> copyToClipboard(context, item.server.name, url) },
                        onOpen = { url ->
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }
                        },
                        onRetry = { onRetryUpload(item.server.id) }
                    )
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Webhooks",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (webhookStates.isEmpty()) {
                item {
                    Text(
                        text = "No webhooks enabled.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(webhookStates, key = { it.webhook.id }) { item ->
                    WebhookStatusCard(
                        item = item,
                        onRetry = { onRetryWebhook(item.webhook.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadItemCard(
    item: UploadItemState,
    onCopy: (String) -> Unit,
    onOpen: (String) -> Unit,
    onRetry: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.server.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                when (item.status) {
                    UploadStatus.QUEUED -> Icon(Icons.Default.Schedule, contentDescription = "Queued", modifier = Modifier.size(18.dp))
                    UploadStatus.UPLOADING -> Text("${(item.progress * 100f).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                    UploadStatus.SUCCESS -> Icon(Icons.Default.CheckCircle, contentDescription = "Done", tint = Color(0xFF4CAF50), modifier = Modifier.size(20.dp))
                    UploadStatus.FAILED -> Icon(Icons.Default.ErrorOutline, contentDescription = "Failed", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                }
            }

            when (item.status) {
                UploadStatus.QUEUED -> {
                    Text(
                        text = "Queued",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                UploadStatus.UPLOADING -> {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { item.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                UploadStatus.SUCCESS -> {
                    val url = item.url.orEmpty()
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = url,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary,
                            textDecoration = TextDecoration.Underline,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onOpen(url) }
                        )
                        IconButton(onClick = { onCopy(url) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy link", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                UploadStatus.FAILED -> {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = item.error ?: "Upload failed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onRetry) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebhookStatusCard(
    item: WebhookItemState,
    onRetry: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = item.webhook.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                SmallBadge(
                    text = if (item.isDiscord) "Discord" else "JSON",
                    containerColor = if (item.isDiscord) Color(0xFF5865F2).copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (item.isDiscord) Color(0xFF8C9EFF) else MaterialTheme.colorScheme.onSurfaceVariant
                )
                when (item.status) {
                    WebhookStatus.WAITING -> Icon(Icons.Default.Schedule, contentDescription = "Waiting", modifier = Modifier.size(18.dp))
                    WebhookStatus.SENDING -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    WebhookStatus.SENT -> Icon(Icons.Default.CheckCircle, contentDescription = "Sent", tint = Color(0xFF4CAF50), modifier = Modifier.size(20.dp))
                    WebhookStatus.FAILED -> Icon(Icons.Default.ErrorOutline, contentDescription = "Failed", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(4.dp))
            when (item.status) {
                WebhookStatus.WAITING -> Text(
                    text = "Waiting for uploads to finish",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                WebhookStatus.SENDING -> Text(
                    text = "Sending alert...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                WebhookStatus.SENT -> Text(
                    text = "Sent (HTTP ${item.httpCode ?: 200})",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF4CAF50)
                )
                WebhookStatus.FAILED -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.error ?: "Failed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetry) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    manager.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}
