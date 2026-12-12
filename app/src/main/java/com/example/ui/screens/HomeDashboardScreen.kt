package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Portrait
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Scanner
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.LivePrintState
import com.example.data.model.PrintPhase
import com.example.data.model.PrinterStatus
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintCompactTileCard
import com.example.ui.components.EasyPrintIconBadge
import com.example.ui.components.EasyPrintSectionHeader
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.HpBrandBlue
import com.example.ui.theme.LocalEasyPrintStyle
import com.example.ui.theme.StatusAmber
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed

@Composable
fun HomeDashboardScreen(
    activePrinter: DiscoveredPrinter?,
    nearbyCount: Int,
    activeQueueCount: Int,
    pendingAutoPrintCount: Int,
    livePrintState: LivePrintState,
    autoPrintEnabled: Boolean,
    todayNetProfit: Double = 0.0,
    todayIncome: Double = 0.0,
    todayPagesPrinted: Int = 0,
    currencySymbol: String = "₹",
    onNavigateShopDashboard: () -> Unit = {},
    onNavigateDirectPrint: (mode: String) -> Unit,
    onNavigatePassportStudio: () -> Unit,
    onNavigateAutoPrint: () -> Unit,
    onNavigatePdfTools: (initialTab: Int) -> Unit,
    onNavigatePhotoStudio: (initialMode: String) -> Unit,
    onNavigateIdCard: (aadhaarMode: Boolean) -> Unit,
    onNavigateScanner: (initialTab: Int) -> Unit,
    onNavigatePrinters: (filter: String) -> Unit,
    onNavigateQueueHistory: () -> Unit,
    onNavigateLivePrint: () -> Unit,
    onNavigateFiles: () -> Unit,
    onNavigateThemes: () -> Unit,
    onNavigateSettings: () -> Unit
) {
    val style = LocalEasyPrintStyle.current
    val cs = MaterialTheme.colorScheme

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_dashboard_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active / Latest Print Job Banner (Real-Time Monitor shortcut)
        if (livePrintState.phase != PrintPhase.IDLE) {
            item {
                EasyPrintCard(
                    onClick = onNavigateLivePrint,
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        EasyPrintIconBadge(
                            icon = Icons.Rounded.Print,
                            contentDescription = "Active print job",
                            size = 42.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            val phaseBanner = when (livePrintState.phase) {
                                PrintPhase.PREPARING, PrintPhase.CONNECTING, PrintPhase.TRANSMITTING -> "SENDING TO PRINTER"
                                PrintPhase.SENT_TO_PRINTER -> "SENT TO PRINTER"
                                PrintPhase.PRINTING_ON_DEVICE -> "PRINTING IN PROGRESS"
                                PrintPhase.COMPLETED -> "PRINTING COMPLETED"
                                PrintPhase.FAILED -> "PRINT FAILED — TAP TO RETRY"
                                PrintPhase.CANCELLED -> "PRINT CANCELLED"
                                PrintPhase.IDLE -> "PRINT MONITOR"
                            }
                            Text(
                                text = phaseBanner,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (livePrintState.phase == PrintPhase.FAILED) StatusRed else cs.primary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = livePrintState.documentName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        StatusPillBadge(
                            text = when (livePrintState.phase) {
                                PrintPhase.SENT_TO_PRINTER -> "Sent"
                                PrintPhase.COMPLETED -> "Done"
                                PrintPhase.FAILED -> "Failed"
                                PrintPhase.CANCELLED -> "Cancelled"
                                else -> livePrintState.progressPercent?.let { "$it%" } ?: "Live"
                            },
                            dotColor = when (livePrintState.phase) {
                                PrintPhase.FAILED -> StatusRed
                                PrintPhase.CANCELLED -> StatusAmber
                                else -> StatusGreen
                            }
                        )
                    }
                }
            }
        }

        // Connected Printer Status Card
        item {
            EasyPrintCard(
                modifier = Modifier.testTag("active_printer_banner"),
                onClick = { onNavigatePrinters("ALL") },
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isOnline = activePrinter != null &&
                        activePrinter.status != PrinterStatus.OFFLINE &&
                        activePrinter.status != PrinterStatus.DISCONNECTED
                    EasyPrintIconBadge(
                        icon = if (activePrinter?.connectionType?.name == "USB_OTG") {
                            Icons.Rounded.Usb
                        } else {
                            Icons.Rounded.Print
                        },
                        contentDescription = "Active printer",
                        size = 48.dp,
                        tint = if (activePrinter?.isHpPrinter == true) HpBrandBlue else cs.primary,
                        containerColor = if (activePrinter?.isHpPrinter == true) {
                            HpBrandBlue.copy(alpha = 0.14f)
                        } else {
                            cs.primaryContainer
                        }
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activePrinter?.name ?: "No Printer Connected",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = activePrinter?.let {
                                val endpoint = it.ipAddress.ifBlank { it.connectionType.label }
                                "${it.protocol.label} • $endpoint"
                            } ?: "Tap to find nearby Wi-Fi, IPP, or USB printers",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPillBadge(
                        text = when {
                            activePrinter == null -> "$nearbyCount Found"
                            activePrinter.status == PrinterStatus.PAPER_EMPTY -> "No Paper"
                            isOnline -> "Ready"
                            else -> "Offline"
                        },
                        dotColor = when {
                            activePrinter == null -> StatusAmber
                            activePrinter.status == PrinterStatus.PAPER_EMPTY -> StatusRed
                            isOnline -> StatusGreen
                            else -> StatusRed
                        }
                    )
                }
            }
        }

        // Primary Hero Action: Direct Print (Theme-harmonized)
        item {
            Button(
                onClick = { onNavigateDirectPrint("DIRECT") },
                shape = RoundedCornerShape(style.cardCorner),
                colors = ButtonDefaults.buttonColors(
                    containerColor = cs.primary,
                    contentColor = cs.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 76.dp)
                    .testTag("card_direct_print")
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(cs.onPrimary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Print,
                        contentDescription = "Direct Print",
                        tint = cs.onPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DIRECT PRINT",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = cs.onPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "PDF or Photo • A4 Preview • Wi-Fi & USB OTG",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimary.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = cs.onPrimary.copy(alpha = 0.85f),
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Shop Income & Daily Print Stats Overview Card
        item {
            EasyPrintCard(
                modifier = Modifier.testTag("card_shop_income_dashboard"),
                onClick = onNavigateShopDashboard,
                contentPadding = PaddingValues(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EasyPrintIconBadge(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = "Shop Income Dashboard",
                        size = 46.dp,
                        tint = StatusGreen,
                        containerColor = StatusGreen.copy(alpha = 0.14f)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Shop Income & Print Stats",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Today: $currencySymbol${todayIncome.toInt()} • Profit: $currencySymbol${todayNetProfit.toInt()} • $todayPagesPrinted pg",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = "Open Shop Dashboard",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // Compact Quick Access Strip (Non-duplicative shortcuts)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickChipPill(
                    label = "Shop Ledger",
                    icon = Icons.Rounded.AccountBalanceWallet,
                    onClick = onNavigateShopDashboard
                )
                QuickChipPill(
                    label = "Live Jobs",
                    icon = Icons.Rounded.Print,
                    onClick = onNavigateLivePrint
                )
                QuickChipPill(
                    label = if (activeQueueCount > 0) "Queue ($activeQueueCount)" else "Queue",
                    icon = Icons.Rounded.History,
                    onClick = onNavigateQueueHistory
                )
                QuickChipPill(
                    label = "Files",
                    icon = Icons.Rounded.FolderOpen,
                    onClick = onNavigateFiles
                )
                QuickChipPill(
                    label = "Themes",
                    icon = Icons.Rounded.Palette,
                    onClick = onNavigateThemes
                )
            }
        }

        // Core Studios Grid (2x2)
        item { EasyPrintSectionHeader("Core Studios") }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EasyPrintCompactTileCard(
                    title = "Passport Photo",
                    subtitle = "A4 sheets, crop, edit & arrange",
                    icon = Icons.Rounded.Portrait,
                    badgeText = "STUDIO",
                    onClick = onNavigatePassportStudio,
                    testTagName = "card_passport_photo_studio",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                EasyPrintCompactTileCard(
                    title = "IP Scanner",
                    subtitle = "Scan from Wi-Fi printer glass/ADF",
                    icon = Icons.Rounded.Scanner,
                    badgeText = "WI-FI",
                    badgeColor = HpBrandBlue.copy(alpha = 0.14f),
                    badgeTextColor = HpBrandBlue,
                    iconTint = HpBrandBlue,
                    iconContainer = HpBrandBlue.copy(alpha = 0.14f),
                    onClick = { onNavigateScanner(3) },
                    testTagName = "card_ip_printer_scanner",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EasyPrintCompactTileCard(
                    title = "Auto Print QR",
                    subtitle = if (autoPrintEnabled) "Counter QR live for customers" else "Shop QR customer print queue",
                    icon = Icons.Rounded.QrCodeScanner,
                    badgeText = if (pendingAutoPrintCount > 0) "$pendingAutoPrintCount NEW" else "SHOP",
                    badgeColor = if (pendingAutoPrintCount > 0) StatusGreen.copy(alpha = 0.16f) else cs.primaryContainer,
                    badgeTextColor = if (pendingAutoPrintCount > 0) StatusGreen else cs.primary,
                    onClick = onNavigateAutoPrint,
                    testTagName = "card_auto_print_qr",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                EasyPrintCompactTileCard(
                    title = "Photo Editor",
                    subtitle = "Crop, rotate, filters & print",
                    icon = Icons.Rounded.PhotoLibrary,
                    badgeText = "EDIT",
                    onClick = { onNavigatePhotoStudio("EDIT") },
                    testTagName = "card_photo_editor",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        // Identity Cards Grid (1x2)
        item { EasyPrintSectionHeader("Cards & Identity") }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EasyPrintCompactTileCard(
                    title = "ID Card Print",
                    subtitle = "Front & back CR80 A4 sheet",
                    icon = Icons.Rounded.Badge,
                    onClick = { onNavigateIdCard(false) },
                    testTagName = "card_id_print",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                EasyPrintCompactTileCard(
                    title = "Aadhaar Print",
                    subtitle = "Local e-Aadhaar smart card crop",
                    icon = Icons.Rounded.VerifiedUser,
                    badgeText = "OFFLINE",
                    badgeColor = StatusGreen.copy(alpha = 0.15f),
                    badgeTextColor = StatusGreen,
                    onClick = { onNavigateIdCard(true) },
                    testTagName = "card_aadhaar_print",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        // PDF & Camera Scanning Grid (2x2)
        item { EasyPrintSectionHeader("PDF & Camera Scan") }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EasyPrintCompactTileCard(
                    title = "PDF Tools",
                    subtitle = "Merge, split, compress & edit",
                    icon = Icons.Rounded.PictureAsPdf,
                    onClick = { onNavigatePdfTools(0) },
                    testTagName = "card_pdf_tools",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                EasyPrintCompactTileCard(
                    title = "Image to PDF",
                    subtitle = "Combine photos to A4 PDF",
                    icon = Icons.Rounded.Image,
                    onClick = { onNavigatePdfTools(5) },
                    testTagName = "card_image_to_pdf",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EasyPrintCompactTileCard(
                    title = "PDF to Image",
                    subtitle = "Export pages as JPG or PNG",
                    icon = Icons.Rounded.AutoAwesome,
                    onClick = { onNavigatePdfTools(4) },
                    testTagName = "card_pdf_to_image",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                EasyPrintCompactTileCard(
                    title = "Doc Scanner",
                    subtitle = "Camera edge detect & PDF scan",
                    icon = Icons.Rounded.DocumentScanner,
                    onClick = { onNavigateScanner(0) },
                    testTagName = "card_doc_scanner",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun QuickChipPill(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val style = LocalEasyPrintStyle.current
    val shape = RoundedCornerShape(style.buttonCorner)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = style.cardElevation,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
