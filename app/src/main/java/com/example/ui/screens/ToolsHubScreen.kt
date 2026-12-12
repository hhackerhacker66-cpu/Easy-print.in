package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Portrait
import androidx.compose.material.icons.rounded.Scanner
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.EasyPrintSectionHeader
import com.example.ui.components.FeatureActionCard
import com.example.ui.theme.HpBrandBlue
import com.example.ui.theme.StatusGreen

@Composable
fun ToolsHubScreen(
    onOpenPassportStudio: () -> Unit,
    onOpenPdfTools: (Int) -> Unit,
    onOpenPhotoStudio: (String) -> Unit,
    onOpenIdCard: (Boolean) -> Unit,
    onOpenScanner: (Int) -> Unit,
    onOpenFiles: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenThemes: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("tools_hub_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { EasyPrintSectionHeader("Photo & Passport") }

        item {
            FeatureActionCard(
                title = "Passport Photo Studio",
                subtitle = "A4/A5/A3/Letter sheets, crop, background, auto & manual arrange",
                icon = Icons.Rounded.Portrait,
                badgeText = "STUDIO",
                onClick = onOpenPassportStudio,
                testTagName = "tools_passport_studio"
            )
        }
        item {
            FeatureActionCard(
                title = "Photo Editor & Studio",
                subtitle = "Edit multiple photos, rotate, brightness, contrast & annotations",
                icon = Icons.Rounded.PhotoLibrary,
                badgeText = "EDIT",
                onClick = { onOpenPhotoStudio("EDIT") },
                testTagName = "tools_photo_editor"
            )
        }
        item {
            FeatureActionCard(
                title = "Interactive Image Cropper",
                subtitle = "Draggable crop corners with A4, Passport & ID card presets",
                icon = Icons.Rounded.Crop,
                badgeText = "CROP",
                onClick = { onOpenPhotoStudio("CROP") },
                testTagName = "tools_image_cropper"
            )
        }

        item { EasyPrintSectionHeader("PDF Studio") }

        item {
            FeatureActionCard(
                title = "PDF Tools",
                subtitle = "View, merge, split, compress, rotate, rearrange & extract pages",
                icon = Icons.Rounded.PictureAsPdf,
                onClick = { onOpenPdfTools(0) },
                testTagName = "tools_pdf_studio"
            )
        }
        item {
            FeatureActionCard(
                title = "Image to PDF Converter",
                subtitle = "Combine photos with crop, rotate, A4 fit & custom margins",
                icon = Icons.Rounded.Image,
                onClick = { onOpenPdfTools(5) },
                testTagName = "tools_image_to_pdf"
            )
        }
        item {
            FeatureActionCard(
                title = "PDF to Image Converter",
                subtitle = "Export PDF pages to crisp JPG or PNG saved to Gallery",
                icon = Icons.Rounded.AutoAwesome,
                onClick = { onOpenPdfTools(4) },
                testTagName = "tools_pdf_to_image"
            )
        }

        item { EasyPrintSectionHeader("Cards & Scanning") }

        item {
            FeatureActionCard(
                title = "ID Card Printing",
                subtitle = "Front & back upload, ISO CR80 resize & multi-card A4 sheet",
                icon = Icons.Rounded.Badge,
                onClick = { onOpenIdCard(false) },
                testTagName = "tools_id_card"
            )
        }
        item {
            FeatureActionCard(
                title = "Aadhaar Printing",
                subtitle = "Import e-Aadhaar PDF or images with 100% local card crop",
                icon = Icons.Rounded.VerifiedUser,
                badgeText = "OFFLINE",
                badgeColor = StatusGreen.copy(alpha = 0.15f),
                badgeTextColor = StatusGreen,
                onClick = { onOpenIdCard(true) },
                testTagName = "tools_aadhaar_print"
            )
        }
        item {
            FeatureActionCard(
                title = "Document Scanner",
                subtitle = "Camera edge detection, perspective warp & multi-page PDF",
                icon = Icons.Rounded.DocumentScanner,
                onClick = { onOpenScanner(0) },
                testTagName = "tools_doc_scanner"
            )
        }
        item {
            FeatureActionCard(
                title = "Image Scanner",
                subtitle = "Capture, crop, rotate, enhance contrast & save JPG or PNG",
                icon = Icons.Rounded.CameraAlt,
                onClick = { onOpenScanner(1) },
                testTagName = "tools_img_scanner"
            )
        }
        item {
            FeatureActionCard(
                title = "IP Printer Scanner",
                subtitle = "Scan documents directly from Wi-Fi printers in Color, Gray or B&W",
                icon = Icons.Rounded.Scanner,
                badgeText = "WI-FI SCAN",
                badgeColor = HpBrandBlue.copy(alpha = 0.14f),
                badgeTextColor = HpBrandBlue,
                iconTint = HpBrandBlue,
                iconContainer = HpBrandBlue.copy(alpha = 0.14f),
                onClick = { onOpenScanner(3) },
                testTagName = "tools_ip_scanner"
            )
        }

        item { EasyPrintSectionHeader("Workspace & Appearance") }

        item {
            FeatureActionCard(
                title = "File Manager",
                subtitle = "Create folders, import, rename, share & print local files",
                icon = Icons.Rounded.FolderOpen,
                onClick = onOpenFiles,
                testTagName = "tools_file_manager"
            )
        }
        item {
            FeatureActionCard(
                title = "Print Queue & History",
                subtitle = "Monitor active jobs, retry failed jobs & reprint history",
                icon = Icons.Rounded.History,
                onClick = onOpenQueue,
                testTagName = "tools_queue_history"
            )
        }
        item {
            FeatureActionCard(
                title = "App Themes",
                subtitle = "Full White, Light, Dark & Classic Sunrise with instant preview",
                icon = Icons.Rounded.Palette,
                badgeText = "4 THEMES",
                onClick = onOpenThemes,
                testTagName = "tools_themes"
            )
        }
        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}
