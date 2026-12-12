package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Scanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PaperSize
import com.example.engine.ImageProcessingEngine
import com.example.engine.PdfProcessingEngine
import com.example.printing.EsclScannerEngine
import com.example.ui.EasyPrintViewModel
import com.example.ui.theme.HpBrandBlue
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class PostScanFilter(val label: String) {
    ORIGINAL("Original"),
    GRAYSCALE("Grayscale"),
    BLACK_AND_WHITE("Crisp B&W")
}

/**
 * Full-featured Wi-Fi / IP Printer Scanner Panel (eSCL / AirScan / Mopria Scan).
 * Lets the user put any document in their Wi-Fi printer's Flatbed glass or ADF feeder,
 * scan directly into Easy Print in Color / Grayscale / Black & White, see an instant live
 * in-app preview, adjust B&W / Gray / Rotate, append multi-page scans, save JPG/PDF, or photocopy.
 */
@Composable
fun IpPrinterScannerPanel(
    viewModel: EasyPrintViewModel,
    scanners: List<DiscoveredScanner>,
    onPrintFile: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activePrinter by viewModel.activePrinter.collectAsStateWithLifecycle()

    var manualScannerIp by remember { mutableStateOf("") }
    var selectedScanner by remember(scanners) { mutableStateOf(scanners.firstOrNull()) }
    var capabilities by remember(selectedScanner?.id) {
        mutableStateOf<EsclScannerEngine.ScannerCapabilitiesInfo?>(null)
    }

    // Auto-populate IP from connected Wi-Fi printer when blank
    LaunchedEffect(activePrinter?.ipAddress) {
        val printerIp = activePrinter?.ipAddress?.trim().orEmpty()
        if (manualScannerIp.isBlank() && printerIp.isNotBlank()) {
            manualScannerIp = printerIp
        }
        if (selectedScanner == null && printerIp.isNotBlank()) {
            val found = viewModel.networkDiscovery.probeEsclScanner(printerIp)
            if (found != null) selectedScanner = found
        }
    }

    // Fetch capabilities whenever a scanner is selected
    LaunchedEffect(selectedScanner?.id) {
        val sc = selectedScanner ?: return@LaunchedEffect
        capabilities = viewModel.esclScannerEngine.fetchCapabilities(sc).getOrNull()
    }

    // Scan settings
    var selectedColorMode by remember { mutableStateOf(EsclScannerEngine.ScanColorMode.COLOR) }
    var esclDpi by remember { mutableIntStateOf(300) }
    var esclPaperSize by remember { mutableStateOf(PaperSize.A4) }
    var esclSource by remember { mutableStateOf("Platen") }
    var esclFormat by remember { mutableStateOf("image/jpeg") }

    // Live scan progress & results
    var isProbing by remember { mutableStateOf(false) }
    var isScanningNetwork by remember { mutableStateOf(false) }
    var scanStatusText by remember { mutableStateOf("") }
    var scanErrorText by remember { mutableStateOf<String?>(null) }

    // Multi-page scanned files session
    val scannedFiles = remember { mutableStateListOf<File>() }
    var selectedFileIndex by remember { mutableIntStateOf(0) }
    var postFilter by remember { mutableStateOf(PostScanFilter.ORIGINAL) }
    var previewRotation by remember { mutableIntStateOf(0) }
    var rawPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var displayedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val activeScannedFile = scannedFiles.getOrNull(selectedFileIndex)

    // Decode raw preview bitmap for the currently selected scanned JPG or PDF
    LaunchedEffect(activeScannedFile?.absolutePath, activeScannedFile?.lastModified()) {
        postFilter = PostScanFilter.ORIGINAL
        previewRotation = 0
        rawPreviewBitmap = activeScannedFile?.let { file ->
            withContext(Dispatchers.IO) { decodeScannedPreview(file) }
        }
    }

    // Apply instant post-scan Color / Grayscale / B&W + Rotation filter
    LaunchedEffect(rawPreviewBitmap, postFilter, previewRotation) {
        val base = rawPreviewBitmap ?: run {
            displayedPreviewBitmap = null
            return@LaunchedEffect
        }
        displayedPreviewBitmap = withContext(Dispatchers.Default) {
            val rotated = if (previewRotation % 360 != 0) {
                ImageProcessingEngine.rotateBitmap(base, previewRotation)
            } else base
            when (postFilter) {
                PostScanFilter.ORIGINAL -> rotated
                PostScanFilter.GRAYSCALE -> ImageProcessingEngine.enhanceBitmap(
                    rotated,
                    brightness = 0f,
                    contrast = 1.08f,
                    filter = ImageProcessingEngine.ScanFilter.GRAYSCALE
                )
                PostScanFilter.BLACK_AND_WHITE -> ImageProcessingEngine.enhanceBitmap(
                    rotated,
                    brightness = 6f,
                    contrast = 1.35f,
                    filter = ImageProcessingEngine.ScanFilter.BLACK_WHITE
                )
            }
        }
    }

    fun triggerScan(appendToSession: Boolean) {
        val sc = selectedScanner
        if (sc == null) {
            scanErrorText = "No IP printer scanner selected. Tap Auto-Detect or enter your Wi-Fi printer IP."
            return
        }
        scope.launch {
            isScanningNetwork = true
            scanErrorText = null
            scanStatusText = "Waking up ${sc.name} scanner..."
            val outDir = File(viewModel.repository.workspaceRoot, "Scans")
            viewModel.esclScannerEngine.scanPages(
                scanner = sc,
                dpi = esclDpi,
                colorMode = selectedColorMode.esclWireValue,
                format = esclFormat,
                inputSource = esclSource,
                paperSize = esclPaperSize,
                outputDir = outDir,
                onStatusUpdate = { status -> scanStatusText = status }
            ).fold(
                onSuccess = { files ->
                    if (!appendToSession) scannedFiles.clear()
                    scannedFiles.addAll(files)
                    selectedFileIndex = (scannedFiles.size - 1).coerceAtLeast(0)
                    scanStatusText = "Scanned ${files.size} page(s) directly from ${sc.name}"
                    viewModel.refreshFiles()
                    viewModel.showMessage("Received ${files.size} scanned page(s) from ${sc.name}")
                },
                onFailure = { err ->
                    scanErrorText = err.message ?: "Scan failed. Verify document is on scanner glass and phone is on the same Wi-Fi."
                    scanStatusText = ""
                }
            )
            isScanningNetwork = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. IP Printer Scanner Connection & Auto-Detection Card
        EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    EasyPrintIconBadge(
                        icon = Icons.Rounded.Scanner,
                        contentDescription = "IP Printer Scanner",
                        tint = HpBrandBlue,
                        containerColor = HpBrandBlue.copy(alpha = 0.14f),
                        size = 46.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "IP Printer Scanner (Wi-Fi eSCL / AirScan)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Place any document on your Wi-Fi printer glass or feeder — scan directly into Easy Print in Color, Grayscale or B&W.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Manual IP + Connect/Probe button
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = manualScannerIp,
                        onValueChange = { manualScannerIp = it },
                        label = { Text("Printer IP (e.g. 192.168.223.1)") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ip_scanner_address_input")
                    )
                    EasyPrintOutlinedButton(
                        text = if (isProbing) "Finding..." else "Find",
                        icon = if (isProbing) Icons.Rounded.Refresh else Icons.Rounded.Search,
                        onClick = {
                            scope.launch {
                                isProbing = true
                                scanErrorText = null
                                val typed = manualScannerIp.trim()
                                val candidates = buildList {
                                    if (typed.isNotBlank()) add(typed)
                                    activePrinter?.ipAddress?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    add("192.168.223.1")
                                }.distinct()

                                var detected: DiscoveredScanner? = null
                                for (ip in candidates) {
                                    detected = viewModel.networkDiscovery.probeEsclScanner(ip)
                                    if (detected != null) break
                                }
                                if (detected != null) {
                                    selectedScanner = detected
                                    manualScannerIp = detected.host
                                    viewModel.showMessage("Connected to IP Scanner: ${detected.name} (${detected.host})")
                                } else {
                                    viewModel.refreshPrinters()
                                    scanErrorText = if (typed.isNotBlank()) {
                                        "No eSCL/AirScan scanner responded at $typed. Scanning Wi-Fi network..."
                                    } else {
                                        "Scanning Wi-Fi network for All-in-One printers with scanner support..."
                                    }
                                }
                                isProbing = false
                            }
                        },
                        modifier = Modifier.testTag("ip_scanner_detect_button")
                    )
                }

                // Discovered Scanners Strip + Active Status Badge
                if (scanners.isNotEmpty() || selectedScanner != null) {
                    val allScanners = buildList {
                        selectedScanner?.let { add(it) }
                        scanners.forEach { sc -> if (none { it.host == sc.host }) add(sc) }
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        allScanners.forEach { sc ->
                            FilterChip(
                                selected = selectedScanner?.host == sc.host,
                                onClick = {
                                    selectedScanner = sc
                                    manualScannerIp = sc.host
                                    scanErrorText = null
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.Wifi,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text("${sc.name} (${sc.host})") }
                            )
                        }
                    }

                    selectedScanner?.let { sc ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatusPillBadge(
                                text = "READY • ${sc.host}:${sc.port}" + if (sc.isSecure) " (HTTPS)" else " (HTTP)",
                                dotColor = StatusGreen
                            )
                            capabilities?.let { caps ->
                                Text(
                                    text = if (caps.supportsAdf) "Flatbed + ADF" else "Flatbed Glass",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "Tip: Connect phone to your Wi-Fi router or printer's Wi-Fi Direct (HP-Setup / 192.168.223.1) and tap Find.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Scan Settings Card (Color / Grayscale / B&W, DPI, Paper Size, Source, Format)
        EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Scan Settings",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )

                // Color Mode: Color | Grayscale | Black & White
                Text(
                    text = "Color Mode",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EsclScannerEngine.ScanColorMode.entries.forEach { mode ->
                        FilterChip(
                            selected = selectedColorMode == mode,
                            onClick = { selectedColorMode = mode },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("scan_color_${mode.name.lowercase()}")
                        )
                    }
                }

                // Resolution (DPI)
                Text(
                    text = "Scan Quality (DPI)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(150, 200, 300, 600).forEach { dpiOption ->
                        FilterChip(
                            selected = esclDpi == dpiOption,
                            onClick = { esclDpi = dpiOption },
                            label = { Text("$dpiOption DPI") }
                        )
                    }
                }

                // Paper Size
                Text(
                    text = "Document Size",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        PaperSize.A4,
                        PaperSize.LETTER,
                        PaperSize.LEGAL,
                        PaperSize.A5,
                        PaperSize.PHOTO_4X6
                    ).forEach { size ->
                        FilterChip(
                            selected = esclPaperSize == size,
                            onClick = { esclPaperSize = size },
                            label = { Text(size.label.substringBefore(" (")) }
                        )
                    }
                }

                // Input Source + File Format
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = esclSource == "Platen",
                        onClick = { esclSource = "Platen" },
                        label = { Text("Flatbed Glass") }
                    )
                    FilterChip(
                        selected = esclSource == "Feeder",
                        onClick = { esclSource = "Feeder" },
                        label = { Text("Auto Feeder (ADF)") }
                    )
                    FilterChip(
                        selected = esclFormat == "image/jpeg",
                        onClick = { esclFormat = "image/jpeg" },
                        label = { Text("JPG (Editable)") }
                    )
                    FilterChip(
                        selected = esclFormat == "application/pdf",
                        onClick = { esclFormat = "application/pdf" },
                        label = { Text("Direct PDF") }
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Primary Scan Button
                EasyPrintPrimaryButton(
                    text = if (isScanningNetwork) "Scanning Document from Printer..." else "Scan Document Now",
                    icon = Icons.Rounded.Scanner,
                    enabled = !isScanningNetwork && selectedScanner != null,
                    onClick = { triggerScan(appendToSession = false) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ip_scanner_scan_now_button")
                )

                // Animated Scanner Laser Bar while physically scanning
                if (isScanningNetwork) {
                    ScannerLaserProgressBanner(
                        statusText = scanStatusText.ifBlank { "Scanning over Wi-Fi..." }
                    )
                }

                scanErrorText?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StatusRed.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusRed,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }

        // 3. Live Scanned Document Preview, Post-Scan Filters, Multi-Page & Export/Photocopy Card
        if (scannedFiles.isNotEmpty()) {
            EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Scanned Document (${scannedFiles.size} page${if (scannedFiles.size > 1) "s" else ""})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            activeScannedFile?.let { f ->
                                Text(
                                    text = f.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row {
                            IconButton(
                                onClick = { previewRotation = (previewRotation + 90) % 360 },
                                modifier = Modifier.testTag("ip_scan_rotate_button")
                            ) {
                                Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate scanned page")
                            }
                            IconButton(
                                onClick = {
                                    if (selectedFileIndex in scannedFiles.indices) {
                                        scannedFiles.removeAt(selectedFileIndex)
                                        selectedFileIndex = (selectedFileIndex - 1).coerceAtLeast(0)
                                    }
                                },
                                modifier = Modifier.testTag("ip_scan_delete_button")
                            ) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Remove scanned page", tint = StatusRed)
                            }
                        }
                    }

                    // Multi-page selector strip
                    if (scannedFiles.size > 1) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            scannedFiles.forEachIndexed { index, _ ->
                                FilterChip(
                                    selected = index == selectedFileIndex,
                                    onClick = { selectedFileIndex = index },
                                    label = { Text("Page ${index + 1}") }
                                )
                            }
                        }
                    }

                    // Crisp In-App Visual Preview Box
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = displayedPreviewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Scanned document preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(6.dp)
                            )
                        } else {
                            Text(
                                text = "Preview ready",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                    }

                    // Instant Post-Scan Color / Grayscale / B&W Switcher
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PostScanFilter.entries.forEach { f ->
                            FilterChip(
                                selected = postFilter == f,
                                onClick = { postFilter = f },
                                label = { Text(f.label) }
                            )
                        }
                    }

                    HorizontalDivider()

                    // Scan Next Page (Multi-page Flatbed Append) + Save JPG
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EasyPrintOutlinedButton(
                            text = "Scan Next",
                            icon = Icons.Rounded.Add,
                            enabled = !isScanningNetwork && selectedScanner != null,
                            onClick = { triggerScan(appendToSession = true) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ip_scan_next_page_button")
                        )

                        EasyPrintOutlinedButton(
                            text = "Save JPG",
                            icon = Icons.Rounded.Save,
                            onClick = {
                                val bmp = displayedPreviewBitmap ?: return@EasyPrintOutlinedButton
                                scope.launch {
                                    val name = "PrinterScan_${System.currentTimeMillis() % 100000}.jpg"
                                    val outFile = File(File(viewModel.repository.workspaceRoot, "Scans"), name)
                                    withContext(Dispatchers.IO) {
                                        FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 94, it) }
                                        PdfProcessingEngine.saveBitmapToGallery(context, bmp, name, isPng = false, quality = 94)
                                    }
                                    viewModel.refreshFiles()
                                    viewModel.showMessage("Saved $name to Gallery & EasyPrint/Scans")
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ip_scan_save_jpg_button")
                        )
                    }

                    // Export All Pages to PDF + Direct Print (Instant Photocopy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EasyPrintOutlinedButton(
                            text = "Save PDF",
                            icon = Icons.Rounded.PictureAsPdf,
                            onClick = {
                                scope.launch {
                                    val pdfOut = buildExportPdfFromScannedPages(
                                        contextCache = context.cacheDir,
                                        workspaceScans = File(viewModel.repository.workspaceRoot, "Scans"),
                                        scannedFiles = scannedFiles.toList(),
                                        activeIndex = selectedFileIndex,
                                        editedActiveBitmap = displayedPreviewBitmap,
                                        paperSize = esclPaperSize
                                    )
                                    if (pdfOut != null) {
                                        viewModel.refreshFiles()
                                        viewModel.showMessage("Saved ${pdfOut.name} (${scannedFiles.size} page(s))")
                                    } else {
                                        viewModel.showMessage("Could not export PDF from scanned pages")
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ip_scan_save_pdf_button")
                        )

                        EasyPrintPrimaryButton(
                            text = "Direct Print",
                            icon = Icons.Rounded.Print,
                            onClick = {
                                scope.launch {
                                    val fileToPrint = if (scannedFiles.size == 1 &&
                                        activeScannedFile != null &&
                                        postFilter == PostScanFilter.ORIGINAL &&
                                        previewRotation % 360 == 0
                                    ) {
                                        activeScannedFile
                                    } else {
                                        buildExportPdfFromScannedPages(
                                            contextCache = context.cacheDir,
                                            workspaceScans = File(viewModel.repository.workspaceRoot, "Scans"),
                                            scannedFiles = scannedFiles.toList(),
                                            activeIndex = selectedFileIndex,
                                            editedActiveBitmap = displayedPreviewBitmap,
                                            paperSize = esclPaperSize
                                        ) ?: activeScannedFile
                                    }
                                    if (fileToPrint != null) {
                                        viewModel.refreshFiles()
                                        onPrintFile(fileToPrint)
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("ip_scan_direct_print_button")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScannerLaserProgressBanner(statusText: String) {
    val infinite = rememberInfiniteTransition(label = "scanner_laser_anim")
    val sweep by infinite.animateFloat(
        initialValue = 0.05f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_sweep"
    )
    val primary = MaterialTheme.colorScheme.primary

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = primary.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, primary.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF0E1729))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val beamX = size.width * sweep
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color(0xFF38BDF8), Color.Transparent),
                            startX = (beamX - 42.dp.toPx()).coerceAtLeast(0f),
                            endX = (beamX + 42.dp.toPx()).coerceAtMost(size.width)
                        )
                    )
                    drawLine(
                        color = Color(0xFF7DD3FC),
                        start = Offset(beamX, 0f),
                        end = Offset(beamX, size.height),
                        strokeWidth = 3.dp.toPx()
                    )
                }
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelLarge,
                color = primary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun decodeScannedPreview(file: File): Bitmap? {
    if (!file.exists() || file.length() <= 0L) return null
    return runCatching {
        if (file.extension.equals("pdf", ignoreCase = true)) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return@runCatching null
                    renderer.openPage(0).use { page ->
                        val targetW = 1000
                        val scale = targetW.toFloat() / page.width.coerceAtLeast(1)
                        val targetH = (page.height * scale).toInt().coerceIn(400, 1600)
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
            while ((bounds.outWidth / sample) > 1400 || (bounds.outHeight / sample) > 1400) {
                sample *= 2
            }
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.getOrNull()
}

private suspend fun buildExportPdfFromScannedPages(
    contextCache: File,
    workspaceScans: File,
    scannedFiles: List<File>,
    activeIndex: Int,
    editedActiveBitmap: Bitmap?,
    paperSize: PaperSize
): File? = withContext(Dispatchers.IO) {
    if (scannedFiles.isEmpty()) return@withContext null
    if (!workspaceScans.exists()) workspaceScans.mkdirs()

    // If a single PDF was scanned directly and untouched, return it directly
    if (scannedFiles.size == 1 && scannedFiles.first().extension.equals("pdf", ignoreCase = true)) {
        return@withContext scannedFiles.first()
    }

    val imageItems = mutableListOf<PdfProcessingEngine.ImageToPdfItem>()
    scannedFiles.forEachIndexed { idx, file ->
        val bmpForPage = if (idx == activeIndex && editedActiveBitmap != null) {
            editedActiveBitmap
        } else {
            decodeScannedPreview(file)
        }
        if (bmpForPage != null) {
            val tmp = File(contextCache, "ip_scan_pdf_p${idx}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(tmp).use { bmpForPage.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            imageItems.add(PdfProcessingEngine.ImageToPdfItem(tmp))
        }
    }
    if (imageItems.isEmpty()) return@withContext null

    val outPdf = File(workspaceScans, "IPScan_${System.currentTimeMillis() % 100000}.pdf")
    PdfProcessingEngine.imagesToPdf(
        items = imageItems,
        paperSize = paperSize,
        marginPoints = 8,
        jpegQuality = 92,
        outputFile = outPdf
    ).getOrNull()
}
