package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ColorMode
import com.example.data.model.ConnectionType
import com.example.data.model.LivePrintState
import com.example.data.model.PrintPhase
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private val PrinterChassisDark = Color(0xFF0E1729)
private val PrinterChassisMid = Color(0xFF1A2842)
private val PrinterSlotDark = Color(0xFF070C17)
private val PrinterGoldAccent = Color(0xFFD6A832)
private val PrinterGoldBright = Color(0xFFF2C94C)
private val PrinterLedCyan = Color(0xFF38BDF8)
private val CancelButtonRed = Color(0xFFD92D20)
private val CmykCyan = Color(0xFF06B6D4)
private val CmykMagenta = Color(0xFFEC4899)
private val CmykYellow = Color(0xFFFACC15)
private val CmykKey = Color(0xFF334155)

/**
 * Elevated Print Status Hero Card with:
 * - Animated input sheet feeding INTO the printer tray while active
 * - Sliding print-head carriage & live Color (CMYK) vs B&W ink bar animation
 * - Real emerging photo/PDF document sliding OUT of the bottom slot synced to actual progress
 * - Live progress bar (0–100%), page counter, printer connection status & job status
 * - Spring completion badge animation on success & horizontal shake animation on failure
 * - Professional "Powered by Mandeep" signature cleanly at the bottom (never over the document)
 */
@Composable
fun AnimatedPrinterStatusCard(
    state: LivePrintState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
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
    val isColorMode = state.options.colorMode == ColorMode.COLOR

    // Load a lightweight live thumbnail of the actual PDF page 1 or photo being printed
    var previewBitmap by remember(state.filePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(state.filePath, state.mimeType) {
        previewBitmap = if (state.filePath.isNotBlank()) {
            withContext(Dispatchers.IO) { loadPrintPreviewThumbnail(state.filePath, state.mimeType) }
        } else null
    }

    // Real progress value (never faked)
    val targetProgress = when {
        isCompleted || isSentToPrinter -> 1f
        state.progressPercent != null -> (state.progressPercent.coerceIn(0, 100) / 100f)
        isActive -> 0.12f
        else -> 0f
    }
    val smoothProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "print_progress_smooth"
    )

    // Success spring scale animation
    val successScale by animateFloatAsState(
        targetValue = if (isCompleted || isSentToPrinter) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "success_badge_scale"
    )

    // Error horizontal shake animation
    val errorShake = remember { Animatable(0f) }
    LaunchedEffect(state.phase, state.diagnosticSummary) {
        if (state.phase == PrintPhase.FAILED) {
            errorShake.snapTo(0f)
            val shakes = listOf(-12f, 12f, -9f, 9f, -5f, 5f, 0f)
            for (target in shakes) {
                errorShake.animateTo(target, animationSpec = tween(durationMillis = 48))
            }
        } else {
            errorShake.snapTo(0f)
        }
    }

    val infinite = rememberInfiniteTransition(label = "printer_hardware_anim")
    val carriagePos by infinite.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 980, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "print_head_carriage"
    )
    val inputFeedProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1550, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "input_paper_feed"
    )
    val ledPulse by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "led_pulse"
    )

    val statusBadgeText = when (state.phase) {
        PrintPhase.CONNECTING -> "CONNECTING"
        PrintPhase.PREPARING -> "PREPARING"
        PrintPhase.TRANSMITTING, PrintPhase.PRINTING_ON_DEVICE -> "PRINTING"
        PrintPhase.COMPLETED -> "COMPLETED"
        PrintPhase.SENT_TO_PRINTER -> "SENT TO PRINTER"
        PrintPhase.FAILED -> "FAILED"
        PrintPhase.CANCELLED -> "CANCELLED"
        PrintPhase.IDLE -> "READY"
    }

    val headingTitle = when {
        isCompleted -> "PRINTING COMPLETED"
        isSentToPrinter -> "SENT TO PRINTER"
        isFailed && state.isPaperUnavailable -> "PAPER UNAVAILABLE"
        isFailed && state.isPrinterOffline -> "PRINTER OFFLINE"
        isFailed -> "PRINTING FAILED"
        isCancelled -> "PRINTING CANCELLED"
        isIdle -> "PRINTER READY"
        state.phase == PrintPhase.CONNECTING -> "CONNECTING PRINTER"
        state.phase == PrintPhase.PREPARING -> "PREPARING DOCUMENT"
        else -> "PRINTING"
    }

    val stageCaption = when {
        isCompleted -> "CONFIRMED COMPLETED BY PRINTER"
        isSentToPrinter -> "100% SENT — PAPER OUTPUT IN PROGRESS"
        isFailed -> (state.diagnosticSummary ?: "PRINT JOB STOPPED").uppercase()
        isCancelled -> "PRINT JOB CANCELLED BY USER"
        isIdle -> "SELECT ANY PDF OR PHOTO TO START"
        state.phase == PrintPhase.PREPARING -> "PREPARING HIGH-RESOLUTION PRINT DATA..."
        state.phase == PrintPhase.CONNECTING -> when (state.printer?.connectionType) {
            ConnectionType.USB_OTG -> "CONNECTING VIA USB OTG..."
            ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> "CONNECTING VIA BLUETOOTH..."
            ConnectionType.WIFI_DIRECT -> "CONNECTING WI-FI DIRECT..."
            else -> "CONNECTING VIA WI-FI..."
        }
        state.phase == PrintPhase.TRANSMITTING -> "TRANSMITTING PAGES TO PRINTER..."
        state.phase == PrintPhase.PRINTING_ON_DEVICE -> "PRINTING ON DEVICE..."
        else -> "PROCESSING PRINT JOB..."
    }

    val accentColor = when {
        isCompleted -> StatusGreen
        isFailed -> StatusRed
        isCancelled -> StatusAmber
        isSentToPrinter -> MaterialTheme.colorScheme.primary
        isColorMode -> PrinterGoldAccent
        else -> Color(0xFF64748B)
    }

    val totalPages = state.totalPages.coerceAtLeast(1)
    val copies = state.options.copies.coerceAtLeast(1)
    val pagesLabel = when {
        state.completedPages > 0 && isActive -> "Page ${state.completedPages.coerceAtMost(totalPages)}/$totalPages • ${copies}×"
        isCompleted -> "$totalPages pg • ${copies}× Printed"
        else -> "$totalPages pg • ${copies}× ${if (copies > 1) "Copies" else "Copy"}"
    }

    val connectionLabel = state.printer?.let { p ->
        val conn = when (p.connectionType) {
            ConnectionType.USB_OTG -> "USB OTG"
            ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> "Bluetooth"
            ConnectionType.WIFI_DIRECT -> "Wi-Fi Direct"
            else -> "Wi-Fi"
        }
        "${p.name} • $conn"
    } ?: "No Printer Selected"

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .offset { IntOffset(errorShake.value.roundToInt(), 0) }
            .shadow(elevation = 10.dp, shape = RoundedCornerShape(28.dp), clip = false)
            .testTag("animated_print_status_card"),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isFailed) 1.5.dp else 1.dp,
            color = if (isFailed) StatusRed.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top Header Row: Status Pill + Color/B&W Indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = statusBadgeText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.4.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isColorMode) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    else MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            tint = if (isColorMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (isColorMode) "COLOUR" else "B&W",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            ),
                            color = if (isColorMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bold Status Title
            Text(
                text = headingTitle,
                style = MaterialTheme.typography.titleLarge.copy(
                    letterSpacing = 1.6.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = when {
                    isCompleted -> StatusGreen
                    isFailed -> StatusRed
                    isCancelled -> StatusAmber
                    else -> MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Animated Dark-Navy Hardware Printer with Document Feeding IN & Paper Coming OUT
            Box(contentAlignment = Alignment.Center) {
                AnimatedPrinterHardwareIllustration(
                    previewBitmap = previewBitmap,
                    isColorMode = isColorMode,
                    isActive = isActive,
                    isCompleted = isCompleted || isSentToPrinter,
                    isFailed = isFailed,
                    carriagePosition = if (isActive) carriagePos else 0.5f,
                    inputFeedProgress = if (isActive) inputFeedProgress else 0f,
                    ledPulse = if (isActive) ledPulse else 1f,
                    paperFeedFraction = when {
                        isCompleted || isSentToPrinter -> 1f
                        isIdle -> 0.22f
                        else -> (0.16f + smoothProgress * 0.84f).coerceIn(0.16f, 1f)
                    }
                )

                // Completion burst badge (positioned at top-right corner of chassis, NEVER over the document)
                if ((isCompleted || isSentToPrinter) && successScale > 0.05f) {
                    Surface(
                        shape = CircleShape,
                        color = StatusGreen,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 6.dp, y = 24.dp)
                            .scale(successScale)
                            .size(38.dp)
                            .testTag("print_success_badge")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Printing completed",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                // Error alert badge (positioned at top-right corner of chassis, NEVER over the document)
                if (isFailed) {
                    Surface(
                        shape = CircleShape,
                        color = StatusRed,
                        shadowElevation = 6.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 6.dp, y = 24.dp)
                            .size(38.dp)
                            .testTag("print_error_badge")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Printing failed",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live Printer Connection & Pages Telemetry Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.weight(1.25f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (state.printer?.connectionType == ConnectionType.USB_OTG) Icons.Rounded.Usb else Icons.Rounded.Wifi,
                            contentDescription = "Printer connection",
                            tint = if (isFailed && state.isPrinterOffline) StatusRed else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = connectionLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.weight(0.95f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = "Pages count",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = pagesLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Stage Caption
            Text(
                text = stageCaption,
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = accentColor,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Real Progress Bar (0-100%)
            if (!isIdle) {
                if (state.progressPercent != null || isCompleted || isSentToPrinter) {
                    LinearProgressIndicator(
                        progress = { smoothProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .testTag("print_progress_bar"),
                        color = accentColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                } else if (isActive) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .testTag("print_progress_bar"),
                        color = accentColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                val progressText = when {
                    isCompleted -> "PROGRESS: 100% CONFIRMED"
                    isSentToPrinter -> "PROGRESS: 100% SENT"
                    isFailed -> "PROGRESS: STOPPED"
                    isCancelled -> "PROGRESS: CANCELLED"
                    state.progressPercent != null -> "PROGRESS: ${state.progressPercent}%"
                    else -> "PROGRESS: SYNCING WITH PRINTER..."
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.titleSmall.copy(
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = when {
                        isCompleted -> StatusGreen
                        isFailed -> StatusRed
                        else -> MaterialTheme.colorScheme.primary
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("print_progress_text")
                )

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Primary Action Footer: Bold Red CANCEL PRINTING while active, or RETRY / DONE
            if (isActive) {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CancelButtonRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cancel_print_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cancel,
                        contentDescription = "Cancel printing",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "CANCEL PRINTING",
                        style = MaterialTheme.typography.titleSmall.copy(
                            letterSpacing = 1.4.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = Color.White
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if ((isFailed || isCancelled || isSentToPrinter) && state.printer != null) {
                        Button(
                            onClick = onRetry,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("retry_print_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry printing",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSentToPrinter) "PRINT AGAIN" else "RETRY",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onDone,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("done_print_button")
                    ) {
                        Text(
                            text = if (isCompleted || isSentToPrinter) "DONE" else "CLOSE",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }

            // Professional Branded Signature cleanly at the bottom — NEVER over the printed document
            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("branding_powered_by_mandeep")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = PrinterGoldAccent,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Powered by Mandeep",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 1.1.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AnimatedPrinterHardwareIllustration(
    previewBitmap: Bitmap?,
    isColorMode: Boolean,
    isActive: Boolean,
    isCompleted: Boolean,
    isFailed: Boolean,
    carriagePosition: Float,
    inputFeedProgress: Float,
    ledPulse: Float,
    paperFeedFraction: Float
) {
    val rimColor = when {
        isCompleted -> StatusGreen
        isFailed -> StatusRed
        isColorMode -> PrinterGoldAccent
        else -> Color(0xFF94A3B8)
    }
    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }

    Box(
        modifier = Modifier
            .width(240.dp)
            .height(238.dp),
        contentAlignment = Alignment.TopCenter
    ) {
        // Layer 0: Animated Document Sheet Sliding INTO the Top Input Tray
        val sheetEntryOffsetY = if (isActive) {
            (4f + inputFeedProgress * 26f).dp
        } else {
            8.dp
        }
        val sheetEntryAlpha = if (isActive) {
            (1f - (inputFeedProgress * 0.55f)).coerceIn(0.35f, 1f)
        } else if (isCompleted) 0.25f else 0.85f

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = sheetEntryOffsetY)
                .width(106.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                .background(Color.White.copy(alpha = sheetEntryAlpha))
                .border(
                    width = 1.dp,
                    color = Color(0xFFCBD5E1).copy(alpha = sheetEntryAlpha),
                    shape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)
                )
                .padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            (if (isColorMode) CmykCyan else CmykKey).copy(alpha = 0.65f * sheetEntryAlpha)
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFF94A3B8).copy(alpha = 0.55f * sheetEntryAlpha))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFF94A3B8).copy(alpha = 0.45f * sheetEntryAlpha))
                )
            }
        }

        // Layer 1: Dark Navy Hardware Printer Silhouette, Panel, Ink Bar, LEDs & Sliding Carriage
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width

            // 1. Top Paper Input Tray lip
            val topTrayW = w * 0.62f
            val topTrayLeft = (w - topTrayW) / 2f
            drawRoundRect(
                color = PrinterChassisDark,
                topLeft = Offset(topTrayLeft, 24.dp.toPx()),
                size = Size(topTrayW, 34.dp.toPx()),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
            )
            // Top entry slot recess
            drawRoundRect(
                color = PrinterSlotDark,
                topLeft = Offset(topTrayLeft + 12.dp.toPx(), 34.dp.toPx()),
                size = Size(topTrayW - 24.dp.toPx(), 7.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )

            // 2. Lower Output Paper Catch Tray
            val outTrayW = w * 0.68f
            val outTrayLeft = (w - outTrayW) / 2f
            drawRoundRect(
                color = PrinterChassisDark,
                topLeft = Offset(outTrayLeft, 122.dp.toPx()),
                size = Size(outTrayW, 112.dp.toPx()),
                cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
            )

            // 3. Main Printer Chassis Body
            val bodyTop = 48.dp.toPx()
            val bodyHeight = 88.dp.toPx()
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(PrinterChassisMid, PrinterChassisDark),
                    startY = bodyTop,
                    endY = bodyTop + bodyHeight
                ),
                topLeft = Offset(4.dp.toPx(), bodyTop),
                size = Size(w - 8.dp.toPx(), bodyHeight),
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
            )
            // Trim Outline
            drawRoundRect(
                color = rimColor.copy(alpha = 0.85f),
                topLeft = Offset(4.dp.toPx(), bodyTop),
                size = Size(w - 8.dp.toPx(), bodyHeight),
                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                style = Stroke(width = 1.6.dp.toPx())
            )

            // 4. Color (CMYK) vs B&W Ink Strip on upper-right faceplate
            val ledY = bodyTop + 18.dp.toPx()
            val dotSpacing = 10.dp.toPx()
            val inkDots = if (isColorMode) {
                listOf(CmykCyan, CmykMagenta, CmykYellow, PrinterGoldBright)
            } else {
                listOf(Color(0xFFE2E8F0), Color(0xFF94A3B8), Color(0xFF64748B), Color(0xFF334155))
            }
            inkDots.forEachIndexed { idx, col ->
                val cx = w - 58.dp.toPx() + idx * dotSpacing
                val pulseAlpha = if (isActive) {
                    val phaseShift = ((carriagePosition + idx * 0.25f) % 1f)
                    (0.45f + phaseShift * 0.55f).coerceIn(0.4f, 1f)
                } else 0.9f
                drawCircle(
                    color = if (isFailed) StatusRed.copy(alpha = 0.65f) else col.copy(alpha = pulseAlpha),
                    radius = 3.2.dp.toPx(),
                    center = Offset(cx, ledY)
                )
            }

            // Status Power LED
            drawCircle(
                color = when {
                    isCompleted -> StatusGreen
                    isFailed -> StatusRed
                    else -> PrinterLedCyan.copy(alpha = if (isActive) ledPulse else 1f)
                },
                radius = 4.dp.toPx(),
                center = Offset(w - 16.dp.toPx(), ledY)
            )

            // 5. Recessed Horizontal Carriage Rail
            val slotLeft = 22.dp.toPx()
            val slotWidth = w - 44.dp.toPx()
            val railTop = bodyTop + 42.dp.toPx()
            drawRoundRect(
                color = PrinterSlotDark,
                topLeft = Offset(slotLeft, railTop),
                size = Size(slotWidth, 16.dp.toPx()),
                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
            )

            // 6. Animated Print-Head Carriage (Color CMYK glow vs B&W monochrome silver)
            val headW = 28.dp.toPx()
            val travel = (slotWidth - headW - 8.dp.toPx()).coerceAtLeast(1f)
            val headX = slotLeft + 4.dp.toPx() + travel * carriagePosition
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = if (isColorMode) {
                        listOf(CmykCyan, PrinterGoldBright, CmykMagenta)
                    } else {
                        listOf(Color(0xFFCBD5E1), Color(0xFF64748B))
                    },
                    startX = headX,
                    endX = headX + headW
                ),
                topLeft = Offset(headX, railTop + 2.dp.toPx()),
                size = Size(headW, 12.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
            )

            // 7. Paper Exit Slot Lip
            drawRoundRect(
                color = PrinterSlotDark,
                topLeft = Offset(slotLeft + 6.dp.toPx(), bodyTop + 68.dp.toPx()),
                size = Size(slotWidth - 12.dp.toPx(), 8.dp.toPx()),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
        }

        // Layer 2: Crisp "EASY PRINT" Label on the dark printer faceplate
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 18.dp, top = 58.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        isCompleted -> Icons.Rounded.CheckCircle
                        isFailed -> Icons.Rounded.ErrorOutline
                        else -> Icons.Rounded.Print
                    },
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(11.dp)
                )
            }
            Text(
                text = "EASY PRINT",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    letterSpacing = 1.0.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = Color.White
            )
        }

        // Layer 3: Real Emerging Photo / PDF Document Thumbnail sliding OUT of the bottom slot!
        // Note: Zero branding or text overlay is ever drawn on top of the document itself.
        val fullSheetHeight = 106.dp
        val visibleSheetHeight = (fullSheetHeight.value * paperFeedFraction).coerceIn(20f, fullSheetHeight.value).dp

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = 118.dp)
                .width(136.dp)
                .height(visibleSheetHeight)
                .clip(RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp))
                .background(Color.White)
                .border(
                    width = 1.5.dp,
                    color = Color.White.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(bottomStart = 6.dp, bottomEnd = 6.dp)
                )
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "Live printing document preview",
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.BottomCenter,
                    colorFilter = if (!isColorMode) grayscaleFilter else null,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Crisp fallback printed page silhouette with Color vs B&W bar accents
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.58f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                (if (isColorMode) CmykCyan else Color(0xFF1E293B)).copy(alpha = 0.78f)
                            )
                    )
                    repeat(5) { idx ->
                        val lineColor = if (isColorMode && idx == 2) CmykMagenta.copy(alpha = 0.55f)
                        else Color(0xFF94A3B8).copy(alpha = 0.55f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(if (idx == 4) 0.65f else 0.92f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(lineColor)
                        )
                    }
                }
            }
        }
    }
}

private fun loadPrintPreviewThumbnail(filePath: String, mimeType: String): Bitmap? {
    val file = File(filePath)
    if (!file.exists() || file.length() <= 0L) return null
    val isPdf = mimeType.contains("pdf", ignoreCase = true) ||
        file.extension.equals("pdf", ignoreCase = true)

    return runCatching {
        if (isPdf) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return@runCatching null
                    renderer.openPage(0).use { page ->
                        val targetW = 360
                        val scale = targetW.toFloat() / page.width.coerceAtLeast(1)
                        val targetH = (page.height * scale).toInt().coerceIn(200, 560)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        AndroidCanvas(bmp).drawColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while ((bounds.outWidth / sample) > 480 || (bounds.outHeight / sample) > 480) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }
    }.getOrNull()
}
