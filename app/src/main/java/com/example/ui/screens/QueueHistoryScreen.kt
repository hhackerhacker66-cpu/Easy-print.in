package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PrintJobEntity
import com.example.printing.QueueItemStatus
import com.example.printing.QueuedPrintItem
import com.example.shop.PrintStatisticsSummary
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintEmptyStateCard
import com.example.ui.components.EasyPrintOutlinedButton
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun QueueHistoryScreen(
    jobs: List<PrintJobEntity>,
    queuedItems: List<QueuedPrintItem> = emptyList(),
    isQueuePaused: Boolean = false,
    printStats: PrintStatisticsSummary = PrintStatisticsSummary(),
    onEnqueueDocuments: (List<android.net.Uri>) -> Unit = {},
    onTogglePauseQueue: () -> Unit = {},
    onCancelQueuedItem: (Long) -> Unit = {},
    onRetryQueuedItem: (Long) -> Unit = {},
    onClearFinishedQueue: () -> Unit = {},
    onCancelActive: () -> Unit,
    onReprint: (PrintJobEntity) -> Unit,
    onDeleteJob: (Long) -> Unit,
    onClearHistory: () -> Unit
) {
    var filter by remember { mutableStateOf("ALL") }
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy • HH:mm:ss", Locale.getDefault()) }

    val multiDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onEnqueueDocuments(uris)
    }

    val filtered = remember(jobs, filter) {
        when (filter) {
            "ACTIVE" -> jobs.filter { it.status == "PENDING" || it.status == "PRINTING" }
            "COMPLETED" -> jobs.filter { it.status == "COMPLETED" || it.status == "SENT" }
            "FAILED" -> jobs.filter { it.status == "FAILED" || it.status == "CANCELLED" }
            else -> jobs
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("queue_history_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Multi-Document Auto Print Queue Controls Card
        item {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Multi-Document Print Queue", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Queue multiple PDFs or images with automatic page counting, pause/resume & retry.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPillBadge(
                            text = if (isQueuePaused) "PAUSED" else "ACTIVE",
                            dotColor = if (isQueuePaused) StatusAmber else StatusGreen
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EasyPrintPrimaryButton(
                            text = "Add Docs",
                            icon = Icons.Rounded.Add,
                            onClick = {
                                multiDocPicker.launch(arrayOf("application/pdf", "image/*"))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("queue_add_multiple_docs_button")
                        )
                        EasyPrintOutlinedButton(
                            text = if (isQueuePaused) "Resume" else "Pause",
                            icon = if (isQueuePaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            onClick = onTogglePauseQueue,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("queue_pause_resume_button")
                        )
                    }

                    // Live Today Print Statistics Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QueueMiniStatTile("Today Pages", "${printStats.pagesPrintedToday}", Modifier.weight(1f))
                        QueueMiniStatTile("B&W / Color", "${printStats.bwPagesToday}/${printStats.colorPagesToday}", Modifier.weight(1f))
                        QueueMiniStatTile("OK / Failed", "${printStats.successfulJobs}/${printStats.failedJobs}", Modifier.weight(1f))
                    }

                    if (queuedItems.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Queued Documents (${queuedItems.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            if (queuedItems.any { it.status !in listOf(QueueItemStatus.QUEUED, QueueItemStatus.PRINTING) }) {
                                TextButton(onClick = onClearFinishedQueue) { Text("Clear Done") }
                            }
                        }
                        queuedItems.forEach { qItem ->
                            val qDot = when (qItem.status) {
                                QueueItemStatus.COMPLETED -> StatusGreen
                                QueueItemStatus.FAILED -> StatusRed
                                QueueItemStatus.CANCELLED -> StatusAmber
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = qItem.documentName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${qItem.pageCount} pg • ${qItem.statusNote}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    StatusPillBadge(text = qItem.status.name, dotColor = qDot)
                                    if (qItem.status == QueueItemStatus.QUEUED) {
                                        IconButton(onClick = { onCancelQueuedItem(qItem.id) }) {
                                            Icon(Icons.Rounded.Cancel, contentDescription = "Cancel queued document", tint = StatusRed)
                                        }
                                    } else if (qItem.status == QueueItemStatus.FAILED || qItem.status == QueueItemStatus.CANCELLED) {
                                        IconButton(onClick = { onRetryQueuedItem(qItem.id) }) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = "Retry queued document", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Print History Filter Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "ALL" to "All (${jobs.size})",
                        "ACTIVE" to "Queue",
                        "COMPLETED" to "Completed",
                        "FAILED" to "Failed"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = filter == key,
                            onClick = { filter = key },
                            label = { Text(label) }
                        )
                    }
                }
                if (jobs.any { it.status !in listOf("PENDING", "PRINTING") }) {
                    Spacer(modifier = Modifier.width(6.dp))
                    TextButton(onClick = onClearHistory) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear")
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EasyPrintEmptyStateCard(
                    icon = Icons.Rounded.History,
                    title = "No Print Jobs Here",
                    subtitle = "Every local Wi-Fi IPP, Raw 9100, Bluetooth, and USB OTG print job is tracked here with reprint and retry support."
                )
            }
        } else {
            items(filtered, key = { it.id }) { job ->
                val isActive = job.status == "PENDING" || job.status == "PRINTING"
                val dotColor = when (job.status) {
                    "COMPLETED" -> StatusGreen
                    "SENT" -> MaterialTheme.colorScheme.primary
                    "FAILED" -> StatusRed
                    "CANCELLED" -> StatusAmber
                    else -> MaterialTheme.colorScheme.primary
                }
                val displayStatus = when (job.status) {
                    "SENT" -> "SENT TO PRINTER"
                    else -> job.status
                }

                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = job.documentName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPillBadge(text = displayStatus, dotColor = dotColor)
                        }
                        Text(
                            text = "${job.printerName} • ${job.connectionType}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val progressPart = if (job.completedPages > 0) "${job.completedPages}/${job.pages * job.copies} pages" else "${job.pages} page(s)"
                        Text(
                            text = "$progressPart • ${job.copies} copy(ies) • ${dateFmt.format(Date(job.createdAtMs))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (job.statusDetail.isNotBlank()) {
                            Text(
                                text = job.statusDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isActive) {
                                EasyPrintOutlinedButton(
                                    text = "Cancel",
                                    icon = Icons.Rounded.Cancel,
                                    onClick = onCancelActive
                                )
                            } else {
                                EasyPrintOutlinedButton(
                                    text = if (job.status == "FAILED") "Retry" else "Reprint",
                                    icon = if (job.status == "FAILED") Icons.Rounded.Refresh else Icons.Rounded.Print,
                                    onClick = { onReprint(job) }
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            IconButton(onClick = { onDeleteJob(job.id) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete job",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun QueueMiniStatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
