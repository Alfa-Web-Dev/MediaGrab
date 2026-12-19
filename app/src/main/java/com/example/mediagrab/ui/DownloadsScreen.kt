package com.example.mediagrab.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mediagrab.DownloadCenter
import com.example.mediagrab.DownloadItem
import com.example.mediagrab.R
import com.example.mediagrab.Status

private enum class Filter(val label: String) {
    ALL("All"), VIDEO("Video"), AUDIO("Audio"), ACTIVE("Active"), FAILED("Failed")
}

@Composable
fun DownloadsScreen(padding: PaddingValues) {
    val all by DownloadCenter.items.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var filter by remember { mutableStateOf(Filter.ALL) }
    var confirmClear by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<DownloadItem?>(null) }

    val shown = all
        .filter {
            when (filter) {
                Filter.ALL -> true
                Filter.VIDEO -> !it.audioOnly
                Filter.AUDIO -> it.audioOnly
                Filter.ACTIVE -> it.status == Status.QUEUED || it.status == Status.RUNNING
                Filter.FAILED -> it.status == Status.FAILED || it.status == Status.CANCELLED
            }
        }
        .sortedByDescending { it.createdAt }

    val activeCount = all.count { it.status == Status.QUEUED || it.status == Status.RUNNING }
    val doneCount = all.count { it.status == Status.DONE }
    val finishedCount = all.size - activeCount

    Column(
        Modifier
            .fillMaxSize()
            .padding(padding),
    ) {
        if (all.isNotEmpty()) {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Filter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    buildString {
                        append("$doneCount saved")
                        if (activeCount > 0) append("  ·  $activeCount in progress")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (activeCount > 0) {
                    TextButton(onClick = { DownloadCenter.cancelAll() }) { Text("Cancel all") }
                }
                if (finishedCount > 0) {
                    TextButton(onClick = { confirmClear = true }) { Text("Clear history") }
                }
            }
        }

        if (shown.isEmpty()) {
            EmptyState(filtered = all.isNotEmpty())
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(shown, key = { it.id }) { item ->
                    DownloadCard(
                        item = item,
                        onOpen = { openFile(ctx, item) },
                        onShare = { shareFile(ctx, item) },
                        onRetry = { DownloadCenter.retry(ctx, item.id) },
                        onCancel = { DownloadCenter.cancel(item.id) },
                        onDelete = { deleteTarget = item },
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear history?") },
            text = { Text("This removes finished items from the list. Saved files stay in your Downloads folder.") },
            confirmButton = {
                TextButton(onClick = { DownloadCenter.clearFinished(); confirmClear = false }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
        )
    }

    deleteTarget?.let { t ->
        val hasFile = t.status == Status.DONE && t.savedUri != null
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove from list?") },
            text = { Text(t.title, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                Row {
                    TextButton(onClick = { DownloadCenter.remove(t.id, false); deleteTarget = null }) { Text("List only") }
                    if (hasFile) {
                        TextButton(onClick = { DownloadCenter.remove(t.id, true); deleteTarget = null }) {
                            Text("Delete file too", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EmptyState(filtered: Boolean) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.empty_downloads),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            if (filtered) "Nothing here" else "No downloads yet",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            if (filtered) "Try another filter." else "Paste a link on Home, or browse a site and tap Download.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = item.status == Status.QUEUED || item.status == Status.RUNNING
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Thumb(item.thumbnail, item.audioOnly, Modifier.size(96.dp, 54.dp))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        item.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    val meta = listOf(item.presetLabel, formatSize(item.sizeBytes)).filter { it.isNotEmpty() }
                    Text(
                        meta.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (item.status) {
                Status.RUNNING -> {
                    LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "${(item.progress * 100).toInt()}%" + if (item.eta.isNotEmpty()) "  ·  ${item.eta}" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Status.QUEUED -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Waiting in queue…", style = MaterialTheme.typography.bodySmall)
                }
                Status.DONE -> Text(
                    "Saved to Downloads",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Status.FAILED -> Text(
                    item.error ?: "Failed",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Status.CANCELLED -> Text(
                    "Cancelled",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                when {
                    active -> TextButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = null, Modifier.size(18.dp))
                        Text("  Cancel")
                    }
                    item.status == Status.DONE && item.savedUri != null -> {
                        TextButton(onClick = onOpen) {
                            Icon(painterResource(R.drawable.ic_open), contentDescription = null, Modifier.size(18.dp))
                            Text("  Open")
                        }
                        IconButton(onClick = onShare) { Icon(Icons.Default.Share, contentDescription = "Share") }
                    }
                    else -> TextButton(onClick = onRetry) {
                        Icon(Icons.Default.Refresh, contentDescription = null, Modifier.size(18.dp))
                        Text("  Retry")
                    }
                }
                if (!active) {
                    IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Remove") }
                }
            }
        }
    }
}

private fun mimeFor(item: DownloadItem): String = when {
    item.audioOnly && item.audioFormat == "mp3" -> "audio/mpeg"
    item.audioOnly -> "audio/mp4"
    else -> "video/mp4"
}

private fun openFile(ctx: Context, item: DownloadItem) {
    val uri = item.savedUri?.let { Uri.parse(it) } ?: return
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mimeFor(item))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(ctx, "No app found to open this file", Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(ctx, "The file is no longer available", Toast.LENGTH_SHORT).show()
    }
}

private fun shareFile(ctx: Context, item: DownloadItem) {
    val uri = item.savedUri?.let { Uri.parse(it) } ?: return
    val send = Intent(Intent.ACTION_SEND)
        .setType(mimeFor(item))
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toast.makeText(ctx, "Could not share this file", Toast.LENGTH_SHORT).show()
    }
}
