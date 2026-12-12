package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.LivePrintState
import com.example.data.model.PrintPhase
import com.example.ui.components.AnimatedPrinterStatusCard
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LivePrintScreen(
    state: LivePrintState,
    formatBytes: (Long) -> String,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDone: () -> Unit
) {
    val isActive = state.phase in listOf(
        PrintPhase.PREPARING,
        PrintPhase.CONNECTING,
        PrintPhase.TRANSMITTING,
        PrintPhase.PRINTING_ON_DEVICE
    )
    val isSentToPrinter = state.phase == PrintPhase.SENT_TO_PRINTER
    val isCompleted = state.phase == PrintPhase.COMPLETED
    val isFailed = state.phase == PrintPhase.FAILED
    val isCancelled = state.phase == PrintPhase.CANCELLED
    val isIdle = state.phase == PrintPhase.IDLE

    val timeFmt = remember { SimpleDateFormat("HH:mm:ss • dd MMM yyyy", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp)
            .testTag("live_print_screen"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Animated Print Status Card (Printer Graphic + Live Thumbnail + Progress + Cancel)
        AnimatedPrinterStatusCard(
            state = state,
            onCancel = onCancel,
            onRetry = onRetry,
            onDone = onDone
        )

        // Truthful Hardware Telemetry Badge
        val phaseBadgeText = when (state.phase) {
            PrintPhase.PREPARING -> "HARDWARE RASTERIZING"
            PrintPhase.CONNECTING -> "CONNECTING TO PRINTER"
            PrintPhase.TRANSMITTING -> "TRANSMITTING PRINT STREAM"
            PrintPhase.SENT_TO_PRINTER -> "SENT • AWAITING PHYSICAL PAPER OUTPUT"
            PrintPhase.PRINTING_ON_DEVICE -> if (state.isTelemetryPhysical) "PRINTING • LIVE IPP TELEMETRY" else "PRINTING ON DEVICE"
            PrintPhase.COMPLETED -> "COMPLETED • CONFIRMED BY PRINTER"
            PrintPhase.FAILED -> "FAILED"
            PrintPhase.CANCELLED -> "CANCELLED"
            PrintPhase.IDLE -> "IDLE"
        }
        StatusPillBadge(
            text = phaseBadgeText,
            dotColor = when {
                isCompleted -> StatusGreen
                isSentToPrinter -> MaterialTheme.colorScheme.primary
                isFailed -> StatusRed
                isCancelled -> StatusAmber
                else -> MaterialTheme.colorScheme.primary
            }
        )

        // Detailed Real-Time Job Telemetry & Troubleshooting Card
        if (!isIdle) {
            val totalImpressions = (state.totalPages * state.copies)
                .coerceAtLeast(state.totalImpressions.coerceAtLeast(1))
            val pageProgressLabel = when {
                isCompleted -> "$totalImpressions/$totalImpressions pages (Confirmed)"
                state.isTelemetryPhysical && state.completedPages > 0 ->
                    "${state.completedPages}/$totalImpressions pages"
                state.isTelemetryPhysical -> "0/$totalImpressions pages (Queued on printer)"
                else -> "${state.totalPages} page(s) × ${state.copies} copy(ies)"
            }

            EasyPrintCard(contentPadding = PaddingValues(18.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Live Job Telemetry",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    HorizontalDivider()
                    JobDetailRow("Document", state.documentName.ifBlank { "—" })
                    JobDetailRow("Printer", state.printer?.name ?: "—")
                    JobDetailRow(
                        "Connection",
                        state.printer?.let {
                            "${it.connectionType.label} • ${state.activeProtocolLabel.ifBlank { it.protocol.label }}"
                        } ?: "—"
                    )
                    if (state.connectionStatusLabel.isNotBlank()) {
                        JobDetailRow("Link Status", state.connectionStatusLabel)
                    }
                    if (state.activeDriverName.isNotBlank()) {
                        JobDetailRow("Driver", state.activeDriverName)
                    }
                    if (state.activeLanguageLabel.isNotBlank()) {
                        JobDetailRow("Print Language", state.activeLanguageLabel)
                    }
                    if (state.startedAtMs > 0L) {
                        JobDetailRow("Submitted At", timeFmt.format(Date(state.startedAtMs)))
                    }
                    JobDetailRow("Pages & Copies", pageProgressLabel)

                    if (state.totalBytes > 0) {
                        JobDetailRow(
                            "Transferred",
                            "${formatBytes(state.bytesSent)} / ${formatBytes(state.totalBytes)}"
                        )
                    }

                    state.estimatedSecondsRemaining?.takeIf { it > 0 && isActive }?.let { eta ->
                        JobDetailRow("Est. Remaining", "${eta}s")
                    }

                    if (state.statusMessage.isNotBlank()) {
                        HorizontalDivider()
                        Text(
                            text = state.statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    state.errorReason?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusRed.copy(alpha = 0.12f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                state.diagnosticSummary?.takeIf { it.isNotBlank() }?.let { diag ->
                                    Text(
                                        text = diag,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = StatusRed,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = err,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusRed
                                )
                                if (state.diagnosticFixes.isNotEmpty()) {
                                    HorizontalDivider(color = StatusRed.copy(alpha = 0.25f))
                                    Text(
                                        text = "Recommended Fixes:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    state.diagnosticFixes.forEach { fix ->
                                        Text(
                                            text = "• $fix",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun JobDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
