package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.RotateLeft
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.model.PaperSize
import com.example.engine.ImageProcessingEngine
import com.example.engine.PdfProcessingEngine
import com.example.engine.PhotoEditorEngine
import com.example.ui.EasyPrintViewModel
import com.example.ui.components.EasyPrintCard
import com.example.ui.components.EasyPrintOutlinedButton
import com.example.ui.components.EasyPrintPrimaryButton
import com.example.ui.components.StatusPillBadge
import com.example.ui.theme.StatusGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot

private enum class StudioToolMode(val label: String) {
    EDIT("EDIT"),
    CROP("CROP"),
    ANNOTATE("ANNOTATE")
}

private enum class CropHandle {
    NONE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE
}

@Composable
fun PhotoEditorStudioScreen(
    viewModel: EasyPrintViewModel,
    initialMode: String = "EDIT",
    onPrintFile: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var toolMode by remember(initialMode) {
        mutableStateOf(
            when (initialMode.uppercase()) {
                "CROP" -> StudioToolMode.CROP
                "ANNOTATE" -> StudioToolMode.ANNOTATE
                else -> StudioToolMode.EDIT
            }
        )
    }

    val photos = remember { mutableStateListOf<PhotoEditorEngine.PhotoEditState>() }
    val thumbnails = remember { mutableStateListOf<Bitmap?>() }
    var selectedIdx by remember { mutableIntStateOf(0) }

    var activeSourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showOriginalCompare by remember { mutableStateOf(false) }
    var showFinalPreviewDialog by remember { mutableStateOf(false) }
    var finalPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    // Zoom & Reposition (Pan) state in EDIT mode
    var viewZoom by remember { mutableFloatStateOf(1f) }
    var viewPanX by remember { mutableFloatStateOf(0f) }
    var viewPanY by remember { mutableFloatStateOf(0f) }

    // Professional Crop & Undo/Redo state
    var selectedAspectPreset by remember { mutableStateOf(PhotoEditorEngine.CropAspectPreset.FREE) }
    var customWidthMm by remember { mutableStateOf("100") }
    var customHeightMm by remember { mutableStateOf("150") }
    var showFaceGuide by remember { mutableStateOf(false) }
    val undoHistory = remember { mutableStateListOf<PhotoEditorEngine.PhotoEditState>() }
    val redoHistory = remember { mutableStateListOf<PhotoEditorEngine.PhotoEditState>() }

    // Annotation controls
    var showAddTextDialog by remember { mutableStateOf(false) }
    var freehandDrawActive by remember { mutableStateOf(false) }
    var selectedInkColor by remember { mutableIntStateOf(AndroidColor.parseColor("#DC2626")) }
    var activeStrokePoints by remember { mutableStateOf<List<PhotoEditorEngine.DrawPoint>>(emptyList()) }
    var pdfPaperSize by remember { mutableStateOf(PaperSize.A4) }

    val activePhoto = photos.getOrNull(selectedIdx)

    // Clean up bitmaps on dispose to prevent memory leaks
    DisposableEffect(Unit) {
        onDispose {
            activeSourceBitmap?.recycle()
            renderedPreviewBitmap?.recycle()
            finalPreviewBitmap?.recycle()
            thumbnails.forEach { it?.recycle() }
        }
    }

    // Load active photo source bitmap whenever selection changes
    LaunchedEffect(activePhoto?.file?.absolutePath) {
        viewZoom = 1f
        viewPanX = 0f
        viewPanY = 0f
        undoHistory.clear()
        redoHistory.clear()
        val file = activePhoto?.file
        val old = activeSourceBitmap
        activeSourceBitmap = if (file != null) {
            withContext(Dispatchers.IO) { PhotoEditorEngine.decodeSampledBitmap(file, 1200) }
        } else null
        old?.recycle()
    }

    // Re-render live edited preview when color/rotation/flip/bg/sharpness/annotations change
    LaunchedEffect(
        activePhoto?.file?.absolutePath,
        activePhoto?.rotationDegrees,
        activePhoto?.fineRotationDegrees,
        activePhoto?.flipHorizontal,
        activePhoto?.flipVertical,
        activePhoto?.brightness,
        activePhoto?.contrast,
        activePhoto?.saturation,
        activePhoto?.sharpness,
        activePhoto?.removeBackground,
        activePhoto?.backgroundColorArgb,
        activePhoto?.filter,
        activePhoto?.crop,
        activePhoto?.textAnnotations,
        activePhoto?.strokes,
        toolMode
    ) {
        val current = activePhoto ?: run {
            renderedPreviewBitmap = null
            return@LaunchedEffect
        }
        // In CROP mode we display the uncropped image with interactive crop handles overlaid;
        // in EDIT / ANNOTATE mode we show the live cropped + color-adjusted + annotated preview!
        val previewState = if (toolMode == StudioToolMode.CROP) {
            current.copy(
                crop = PhotoEditorEngine.NormalizedCropRect(),
                textAnnotations = emptyList(),
                strokes = emptyList()
            )
        } else current

        val old = renderedPreviewBitmap
        renderedPreviewBitmap = PhotoEditorEngine.renderEditedBitmap(previewState, maxDimension = 1000)
        old?.recycle()
    }

    fun pushUndoSnapshot() {
        val cur = photos.getOrNull(selectedIdx) ?: return
        if (undoHistory.lastOrNull() != cur) {
            if (undoHistory.size >= 30) undoHistory.removeAt(0)
            undoHistory.add(cur)
            redoHistory.clear()
        }
    }

    fun updateActivePhoto(
        recordUndo: Boolean = false,
        transform: (PhotoEditorEngine.PhotoEditState) -> PhotoEditorEngine.PhotoEditState
    ) {
        if (selectedIdx in photos.indices) {
            if (recordUndo) pushUndoSnapshot()
            photos[selectedIdx] = transform(photos[selectedIdx])
        }
    }

    fun importPhotoUris(uris: List<android.net.Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            isBusy = true
            uris.forEach { uri ->
                viewModel.repository.importUriToWorkspace(uri, "Images", "photo_edit").onSuccess { file ->
                    val thumb = withContext(Dispatchers.IO) {
                        PhotoEditorEngine.decodeSampledBitmap(file, 200)
                    }
                    photos.add(PhotoEditorEngine.PhotoEditState(file = file))
                    thumbnails.add(thumb)
                }.onFailure {
                    viewModel.showMessage("Could not import photo: ${it.message}")
                }
            }
            if (photos.isNotEmpty() && selectedIdx !in photos.indices) {
                selectedIdx = 0
            } else if (photos.isNotEmpty()) {
                selectedIdx = photos.lastIndex
            }
            viewModel.refreshFiles()
            isBusy = false
        }
    }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris -> importPhotoUris(uris) }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> importPhotoUris(uris) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("photo_editor_studio_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Upload Bar (Gallery & File Manager, supports multiple photos)
        item {
            EasyPrintCard(contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Photo Upload, Edit & Crop Studio", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${photos.size} photo(s) loaded • Crop, rotate, resize, brightness, contrast, annotations & PDF",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EasyPrintPrimaryButton(
                            text = if (photos.isEmpty()) "Upload Photos" else "Add Photos",
                            icon = Icons.Rounded.AddPhotoAlternate,
                            onClick = {
                                galleryPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("photo_studio_upload_gallery")
                        )
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("image/*")) },
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("photo_studio_upload_files")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("File Manager")
                        }
                    }

                    // Multi-photo thumbnail strip
                    if (photos.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            photos.forEachIndexed { idx, _ ->
                                val isSel = idx == selectedIdx
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            width = if (isSel) 2.5.dp else 1.dp,
                                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { selectedIdx = idx }
                                ) {
                                    thumbnails.getOrNull(idx)?.let { bmp ->
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Photo ${idx + 1}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(2.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.65f))
                                            .clickable {
                                                thumbnails.getOrNull(idx)?.recycle()
                                                thumbnails.removeAt(idx)
                                                photos.removeAt(idx)
                                                selectedIdx = selectedIdx.coerceIn(0, (photos.size - 1).coerceAtLeast(0))
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove photo",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (activePhoto == null) {
            item {
                EasyPrintCard(contentPadding = PaddingValues(28.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "Upload photo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(48.dp)
                        )
                        Text("Select One or More Photos", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Upload photos from your gallery or file manager to crop manually, rotate, resize, zoom, adjust brightness & contrast, add text/ink annotations, convert to PDF, or print directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            // Mode Toolbar: Explicit EDIT | CROP | ANNOTATE buttons
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = toolMode == StudioToolMode.EDIT,
                        onClick = {
                            toolMode = StudioToolMode.EDIT
                            freehandDrawActive = false
                        },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("EDIT") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_mode_edit_button")
                    )
                    FilterChip(
                        selected = toolMode == StudioToolMode.CROP,
                        onClick = {
                            toolMode = StudioToolMode.CROP
                            freehandDrawActive = false
                            viewZoom = 1f; viewPanX = 0f; viewPanY = 0f
                        },
                        leadingIcon = { Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("CROP") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_mode_crop_button")
                    )
                    FilterChip(
                        selected = toolMode == StudioToolMode.ANNOTATE,
                        onClick = {
                            toolMode = StudioToolMode.ANNOTATE
                            viewZoom = 1f; viewPanX = 0f; viewPanY = 0f
                        },
                        leadingIcon = { Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        label = { Text("ANNOTATE") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("photo_mode_annotate_button")
                    )
                }
            }

            // Interactive Canvas Preview (Manual Crop Handles / Zoom & Pan / Freehand Draw)
            item {
                val displayBmp = if (showOriginalCompare) activeSourceBitmap else (renderedPreviewBitmap ?: activeSourceBitmap)
                val outDims = activeSourceBitmap?.let { src ->
                    PhotoEditorEngine.computeOutputDimensions(
                        srcWidth = src.width,
                        srcHeight = src.height,
                        crop = activePhoto.crop,
                        rotationDegrees = activePhoto.rotationDegrees,
                        resizePercent = activePhoto.resizePercent,
                        fineRotationDegrees = activePhoto.fineRotationDegrees
                    )
                }

                EasyPrintCard(contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPillBadge(
                                text = when {
                                    showOriginalCompare -> "ORIGINAL PHOTO"
                                    toolMode == StudioToolMode.CROP -> "DRAG CORNERS • ${selectedAspectPreset.label.uppercase()}"
                                    toolMode == StudioToolMode.ANNOTATE && freehandDrawActive -> "DRAWING MODE ACTIVE"
                                    else -> outDims?.let { "${it.first} × ${it.second} px" } ?: "LIVE PREVIEW"
                                },
                                dotColor = if (toolMode == StudioToolMode.CROP) MaterialTheme.colorScheme.primary else StatusGreen
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    enabled = undoHistory.isNotEmpty(),
                                    onClick = {
                                        if (undoHistory.isNotEmpty() && selectedIdx in photos.indices) {
                                            redoHistory.add(photos[selectedIdx])
                                            photos[selectedIdx] = undoHistory.removeAt(undoHistory.lastIndex)
                                        }
                                    },
                                    modifier = Modifier.testTag("photo_undo_button")
                                ) {
                                    Icon(Icons.Rounded.Undo, contentDescription = "Undo edit")
                                }
                                IconButton(
                                    enabled = redoHistory.isNotEmpty(),
                                    onClick = {
                                        if (redoHistory.isNotEmpty() && selectedIdx in photos.indices) {
                                            undoHistory.add(photos[selectedIdx])
                                            photos[selectedIdx] = redoHistory.removeAt(redoHistory.lastIndex)
                                        }
                                    },
                                    modifier = Modifier.testTag("photo_redo_button")
                                ) {
                                    Icon(Icons.Rounded.Redo, contentDescription = "Redo edit")
                                }
                                IconButton(
                                    onClick = {
                                        pushUndoSnapshot()
                                        viewZoom = 1f; viewPanX = 0f; viewPanY = 0f
                                        selectedAspectPreset = PhotoEditorEngine.CropAspectPreset.FREE
                                        updateActivePhoto { PhotoEditorEngine.PhotoEditState(file = it.file) }
                                        viewModel.showMessage("Original image restored")
                                    },
                                    modifier = Modifier.testTag("photo_restore_original_button")
                                ) {
                                    Icon(Icons.Rounded.Restore, contentDescription = "Restore original image")
                                }
                                IconButton(onClick = { showOriginalCompare = !showOriginalCompare }) {
                                    Icon(
                                        Icons.Rounded.Compare,
                                        contentDescription = "Compare with original",
                                        tint = if (showOriginalCompare) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            isBusy = true
                                            val old = finalPreviewBitmap
                                            finalPreviewBitmap = PhotoEditorEngine.renderEditedBitmap(activePhoto, 1400)
                                            old?.recycle()
                                            showFinalPreviewDialog = true
                                            isBusy = false
                                        }
                                    }
                                ) {
                                    Icon(Icons.Rounded.Visibility, contentDescription = "Full screen preview")
                                }
                            }
                        }

                        var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
                        var draggingHandle by remember { mutableStateOf(CropHandle.NONE) }

                        val cropHandlePrimary = MaterialTheme.colorScheme.primary
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.82f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .onSizeChanged { boxSize = it }
                                .then(
                                    when {
                                        toolMode == StudioToolMode.CROP -> Modifier.pointerInput(selectedIdx, selectedAspectPreset, customWidthMm, customHeightMm) {
                                            detectDragGestures(
                                                onDragStart = { offset ->
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    val nx = offset.x / w
                                                    val ny = offset.y / h
                                                    val c = photos.getOrNull(selectedIdx)?.crop ?: return@detectDragGestures
                                                    val thresh = 0.13f
                                                    draggingHandle = when {
                                                        hypot(nx - c.left, ny - c.top) < thresh -> CropHandle.TOP_LEFT
                                                        hypot(nx - c.right, ny - c.top) < thresh -> CropHandle.TOP_RIGHT
                                                        hypot(nx - c.left, ny - c.bottom) < thresh -> CropHandle.BOTTOM_LEFT
                                                        hypot(nx - c.right, ny - c.bottom) < thresh -> CropHandle.BOTTOM_RIGHT
                                                        nx in c.left..c.right && ny in c.top..c.bottom -> CropHandle.MOVE
                                                        else -> CropHandle.NONE
                                                    }
                                                    if (draggingHandle != CropHandle.NONE) pushUndoSnapshot()
                                                },
                                                onDragEnd = { draggingHandle = CropHandle.NONE },
                                                onDragCancel = { draggingHandle = CropHandle.NONE },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    val dx = dragAmount.x / w
                                                    val dy = dragAmount.y / h
                                                    val handleIdx = when (draggingHandle) {
                                                        CropHandle.TOP_LEFT -> 0
                                                        CropHandle.TOP_RIGHT -> 1
                                                        CropHandle.BOTTOM_LEFT -> 2
                                                        CropHandle.BOTTOM_RIGHT -> 3
                                                        CropHandle.MOVE -> 4
                                                        CropHandle.NONE -> -1
                                                    }
                                                    if (handleIdx >= 0) {
                                                        val lockedAspect = when (selectedAspectPreset) {
                                                            PhotoEditorEngine.CropAspectPreset.FREE -> null
                                                            PhotoEditorEngine.CropAspectPreset.CUSTOM -> {
                                                                val cw = customWidthMm.toFloatOrNull()
                                                                val ch = customHeightMm.toFloatOrNull()
                                                                if (cw != null && ch != null && cw > 5f && ch > 5f) cw / ch else null
                                                            }
                                                            else -> selectedAspectPreset.aspectRatio
                                                        }
                                                        val srcW = activeSourceBitmap?.width ?: 1000
                                                        val srcH = activeSourceBitmap?.height ?: 1000
                                                        updateActivePhoto { st ->
                                                            st.copy(
                                                                crop = PhotoEditorEngine.adjustCropWithAspectLock(
                                                                    current = st.crop,
                                                                    handle = handleIdx,
                                                                    dx = dx,
                                                                    dy = dy,
                                                                    lockedAspect = lockedAspect,
                                                                    srcWidth = srcW,
                                                                    srcHeight = srcH
                                                                )
                                                            )
                                                        }
                                                    }
                                                }
                                            )
                                        }

                                        toolMode == StudioToolMode.ANNOTATE && freehandDrawActive -> Modifier.pointerInput(selectedIdx, selectedInkColor) {
                                            detectDragGestures(
                                                onDragStart = { offset ->
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    activeStrokePoints = listOf(
                                                        PhotoEditorEngine.DrawPoint((offset.x / w).coerceIn(0f, 1f), (offset.y / h).coerceIn(0f, 1f))
                                                    )
                                                },
                                                onDrag = { change, _ ->
                                                    change.consume()
                                                    val w = boxSize.width.coerceAtLeast(1).toFloat()
                                                    val h = boxSize.height.coerceAtLeast(1).toFloat()
                                                    val pt = PhotoEditorEngine.DrawPoint(
                                                        (change.position.x / w).coerceIn(0f, 1f),
                                                        (change.position.y / h).coerceIn(0f, 1f)
                                                    )
                                                    activeStrokePoints = activeStrokePoints + pt
                                                },
                                                onDragEnd = {
                                                    if (activeStrokePoints.size >= 2) {
                                                        val finished = PhotoEditorEngine.FreehandStroke(
                                                            points = activeStrokePoints,
                                                            colorArgb = selectedInkColor
                                                        )
                                                        updateActivePhoto { it.copy(strokes = it.strokes + finished) }
                                                    }
                                                    activeStrokePoints = emptyList()
                                                },
                                                onDragCancel = { activeStrokePoints = emptyList() }
                                            )
                                        }

                                        else -> Modifier.pointerInput(selectedIdx) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                val nextZoom = (viewZoom * zoom).coerceIn(1f, 3.5f)
                                                viewZoom = nextZoom
                                                if (nextZoom > 1.02f) {
                                                    viewPanX = (viewPanX + pan.x).coerceIn(-350f, 350f)
                                                    viewPanY = (viewPanY + pan.y).coerceIn(-350f, 350f)
                                                } else {
                                                    viewPanX = 0f
                                                    viewPanY = 0f
                                                }
                                            }
                                        }
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (displayBmp != null) {
                                Image(
                                    bitmap = displayBmp.asImageBitmap(),
                                    contentDescription = "Edited photo preview",
                                    contentScale = if (toolMode == StudioToolMode.CROP) ContentScale.FillBounds else ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer(
                                            scaleX = if (toolMode == StudioToolMode.EDIT) viewZoom else 1f,
                                            scaleY = if (toolMode == StudioToolMode.EDIT) viewZoom else 1f,
                                            translationX = if (toolMode == StudioToolMode.EDIT) viewPanX else 0f,
                                            translationY = if (toolMode == StudioToolMode.EDIT) viewPanY else 0f
                                        )
                                )
                            }

                            // Interactive Crop Frame Overlay
                            if (toolMode == StudioToolMode.CROP) {
                                val c = activePhoto.crop
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val l = c.left * size.width
                                    val t = c.top * size.height
                                    val r = c.right * size.width
                                    val b = c.bottom * size.height
                                    val mask = Color.Black.copy(alpha = 0.55f)
                                    // Outside shaded masks
                                    drawRect(mask, Offset(0f, 0f), Size(size.width, t))
                                    drawRect(mask, Offset(0f, b), Size(size.width, size.height - b))
                                    drawRect(mask, Offset(0f, t), Size(l, b - t))
                                    drawRect(mask, Offset(r, t), Size(size.width - r, b - t))

                                    // Crop border + rule-of-thirds grid
                                    drawRect(
                                        color = Color.White,
                                        topLeft = Offset(l, t),
                                        size = Size(r - l, b - t),
                                        style = Stroke(width = 3f)
                                    )
                                    val thirdW = (r - l) / 3f
                                    val thirdH = (b - t) / 3f
                                    for (i in 1..2) {
                                        drawLine(Color.White.copy(alpha = 0.45f), Offset(l + thirdW * i, t), Offset(l + thirdW * i, b), 1.2f)
                                        drawLine(Color.White.copy(alpha = 0.45f), Offset(l, t + thirdH * i), Offset(r, t + thirdH * i), 1.2f)
                                    }
                                    // Optional Face-Centering Assistance Guide (oval head + eye line + center vertical axis)
                                    if (showFaceGuide) {
                                        val cx = (l + r) / 2f
                                        val cw = r - l
                                        val ch = b - t
                                        val ovalW = cw * 0.52f
                                        val ovalH = ch * 0.56f
                                        drawOval(
                                            color = Color(0xFF38BDF8).copy(alpha = 0.85f),
                                            topLeft = Offset(cx - ovalW / 2f, t + ch * 0.14f),
                                            size = Size(ovalW, ovalH),
                                            style = Stroke(width = 2.4f)
                                        )
                                        // Eye alignment horizontal guide (~42% from top)
                                        val eyeY = t + ch * 0.42f
                                        drawLine(
                                            color = Color(0xFF38BDF8).copy(alpha = 0.75f),
                                            start = Offset(l + cw * 0.15f, eyeY),
                                            end = Offset(r - cw * 0.15f, eyeY),
                                            strokeWidth = 1.8f
                                        )
                                        // Center vertical alignment guide
                                        drawLine(
                                            color = Color(0xFF38BDF8).copy(alpha = 0.55f),
                                            start = Offset(cx, t + ch * 0.08f),
                                            end = Offset(cx, b - ch * 0.08f),
                                            strokeWidth = 1.4f
                                        )
                                    }

                                    // Draggable corner circles
                                    listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { corner ->
                                        drawCircle(cropHandlePrimary, radius = 15f, center = corner)
                                        drawCircle(Color.White, radius = 9f, center = corner)
                                    }
                                }
                            }

                            // Live Freehand Stroke preview while dragging
                            if (activeStrokePoints.size >= 2) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val path = Path()
                                    activeStrokePoints.forEachIndexed { idx, pt ->
                                        val px = pt.normX * size.width
                                        val py = pt.normY * size.height
                                        if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                    }
                                    drawPath(
                                        path = path,
                                        color = Color(selectedInkColor),
                                        style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Tool Controls Card for EDIT / CROP / ANNOTATE
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (toolMode) {
                            StudioToolMode.EDIT -> {
                                Text("Rotate (360°), Flip, Background & Color", style = MaterialTheme.typography.titleSmall)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { updateActivePhoto(recordUndo = true) { it.copy(rotationDegrees = (it.rotationDegrees + 270) % 360) } },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.RotateLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("-90°", style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = { updateActivePhoto(recordUndo = true) { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) } },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("+90°", style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = { updateActivePhoto(recordUndo = true) { it.copy(flipHorizontal = !it.flipHorizontal) } },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("photo_flip_h_button")
                                    ) {
                                        Icon(Icons.Rounded.Flip, contentDescription = "Flip Horizontal", modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Flip H", style = MaterialTheme.typography.labelMedium)
                                    }
                                    OutlinedButton(
                                        onClick = { updateActivePhoto(recordUndo = true) { it.copy(flipVertical = !it.flipVertical) } },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("photo_flip_v_button")
                                    ) {
                                        Icon(Icons.Rounded.Flip, contentDescription = "Flip Vertical", modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Flip V", style = MaterialTheme.typography.labelMedium)
                                    }
                                }

                                Text("360° Fine Rotation: ${activePhoto.totalRotationDegrees.toInt()}°", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.fineRotationDegrees,
                                    onValueChange = { v -> updateActivePhoto { it.copy(fineRotationDegrees = v) } },
                                    valueRange = -180f..180f,
                                    modifier = Modifier.testTag("photo_360_rotation_slider")
                                )

                                // Optional Background Removal Toggle + Studio Backdrop Color Swatches
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.AutoFixHigh,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column {
                                            Text("Background Removal (Optional)", style = MaterialTheme.typography.labelLarge)
                                            Text(
                                                "Clean studio backdrop replacement",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = activePhoto.removeBackground,
                                        onCheckedChange = { enabled ->
                                            updateActivePhoto(recordUndo = true) { it.copy(removeBackground = enabled) }
                                        },
                                        modifier = Modifier.testTag("photo_remove_bg_switch")
                                    )
                                }

                                if (activePhoto.removeBackground) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Backdrop:", style = MaterialTheme.typography.labelMedium)
                                        listOf(
                                            "White" to AndroidColor.WHITE,
                                            "Sky Blue" to AndroidColor.parseColor("#DBEAFE"),
                                            "Studio Blue" to AndroidColor.parseColor("#2563EB"),
                                            "Light Gray" to AndroidColor.parseColor("#F1F5F9")
                                        ).forEach { (label, argb) ->
                                            FilterChip(
                                                selected = activePhoto.backgroundColorArgb == argb,
                                                onClick = { updateActivePhoto(recordUndo = true) { it.copy(backgroundColorArgb = argb) } },
                                                label = { Text(label) }
                                            )
                                        }
                                    }
                                }

                                // Filter Chips
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ImageProcessingEngine.ScanFilter.entries.forEach { f ->
                                        FilterChip(
                                            selected = activePhoto.filter == f,
                                            onClick = { updateActivePhoto(recordUndo = true) { it.copy(filter = f) } },
                                            label = { Text(f.label) }
                                        )
                                    }
                                }

                                Text("Brightness: ${activePhoto.brightness.toInt()}", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.brightness,
                                    onValueChange = { v -> updateActivePhoto { it.copy(brightness = v) } },
                                    valueRange = -100f..100f
                                )

                                Text("Contrast: ${"%.2f".format(activePhoto.contrast)}×", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.contrast,
                                    onValueChange = { v -> updateActivePhoto { it.copy(contrast = v) } },
                                    valueRange = 0.5f..2.0f
                                )

                                Text("Saturation: ${(activePhoto.saturation * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.saturation,
                                    onValueChange = { v -> updateActivePhoto { it.copy(saturation = v) } },
                                    valueRange = 0f..2.0f
                                )

                                Text("Sharpness: ${(activePhoto.sharpness * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.sharpness,
                                    onValueChange = { v -> updateActivePhoto { it.copy(sharpness = v) } },
                                    valueRange = 0f..1.0f
                                )

                                Text("Resize Output: ${activePhoto.resizePercent}%", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = activePhoto.resizePercent.toFloat(),
                                    onValueChange = { v -> updateActivePhoto { it.copy(resizePercent = v.toInt()) } },
                                    valueRange = 40f..150f
                                )

                                Text("Zoom & Pan Preview: ${"%.1f".format(viewZoom)}× (pinch or drag preview)", style = MaterialTheme.typography.labelMedium)
                                Slider(
                                    value = viewZoom,
                                    onValueChange = { z ->
                                        viewZoom = z
                                        if (z <= 1.02f) { viewPanX = 0f; viewPanY = 0f }
                                    },
                                    valueRange = 1f..4.0f
                                )
                            }

                            StudioToolMode.CROP -> {
                                Text("Pro Crop, Aspect Ratios & Face Centering", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Drag corners to resize or drag inside the frame to reposition. Lock any ratio or use Auto Face Center for passport/ID shots.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                val srcW = activeSourceBitmap?.width ?: 1000
                                val srcH = activeSourceBitmap?.height ?: 1000

                                // Auto Face Detection & Face Guide Row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val bmp = activeSourceBitmap ?: return@OutlinedButton
                                            scope.launch {
                                                isBusy = true
                                                val aspect = selectedAspectPreset.aspectRatio ?: (35f / 45f)
                                                val (rect, detected) = PhotoEditorEngine.detectFaceAndCenterCrop(bmp, aspect)
                                                updateActivePhoto(recordUndo = true) { it.copy(crop = rect) }
                                                showFaceGuide = true
                                                viewModel.showMessage(
                                                    if (detected) "Face detected and centered automatically"
                                                    else "Centered crop applied (adjust manually with face guide)"
                                                )
                                                isBusy = false
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("photo_auto_face_center_button")
                                    ) {
                                        Icon(Icons.Rounded.FaceRetouchingNatural, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Auto Face Center", style = MaterialTheme.typography.labelMedium)
                                    }
                                    FilterChip(
                                        selected = showFaceGuide,
                                        onClick = { showFaceGuide = !showFaceGuide },
                                        label = { Text(if (showFaceGuide) "Guide ON" else "Face Guide") }
                                    )
                                }

                                // All Requested Aspect Ratio & Paper Size Presets
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PhotoEditorEngine.CropAspectPreset.entries.forEach { preset ->
                                        FilterChip(
                                            selected = selectedAspectPreset == preset,
                                            onClick = {
                                                selectedAspectPreset = preset
                                                when (preset) {
                                                    PhotoEditorEngine.CropAspectPreset.FREE -> Unit
                                                    PhotoEditorEngine.CropAspectPreset.CUSTOM -> {
                                                        val cw = customWidthMm.toFloatOrNull() ?: 100f
                                                        val ch = customHeightMm.toFloatOrNull() ?: 150f
                                                        if (cw > 5f && ch > 5f) {
                                                            updateActivePhoto(recordUndo = true) {
                                                                it.copy(crop = PhotoEditorEngine.aspectRatioCrop(srcW, srcH, cw / ch))
                                                            }
                                                        }
                                                    }
                                                    else -> {
                                                        preset.aspectRatio?.let { ratio ->
                                                            updateActivePhoto(recordUndo = true) {
                                                                it.copy(crop = PhotoEditorEngine.aspectRatioCrop(srcW, srcH, ratio))
                                                            }
                                                        }
                                                    }
                                                }
                                            },
                                            label = { Text(preset.label) }
                                        )
                                    }
                                }

                                // Custom Paper Width × Height inputs when CUSTOM is selected
                                if (selectedAspectPreset == PhotoEditorEngine.CropAspectPreset.CUSTOM) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = customWidthMm,
                                            onValueChange = { v ->
                                                customWidthMm = v.filter { it.isDigit() || it == '.' }.take(6)
                                                val cw = customWidthMm.toFloatOrNull()
                                                val ch = customHeightMm.toFloatOrNull()
                                                if (cw != null && ch != null && cw > 5f && ch > 5f) {
                                                    updateActivePhoto { it.copy(crop = PhotoEditorEngine.aspectRatioCrop(srcW, srcH, cw / ch)) }
                                                }
                                            },
                                            label = { Text("Width (mm)") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = customHeightMm,
                                            onValueChange = { v ->
                                                customHeightMm = v.filter { it.isDigit() || it == '.' }.take(6)
                                                val cw = customWidthMm.toFloatOrNull()
                                                val ch = customHeightMm.toFloatOrNull()
                                                if (cw != null && ch != null && cw > 5f && ch > 5f) {
                                                    updateActivePhoto { it.copy(crop = PhotoEditorEngine.aspectRatioCrop(srcW, srcH, cw / ch)) }
                                                }
                                            },
                                            label = { Text("Height (mm)") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            selectedAspectPreset = PhotoEditorEngine.CropAspectPreset.FREE
                                            updateActivePhoto(recordUndo = true) {
                                                it.copy(crop = PhotoEditorEngine.NormalizedCropRect(0f, 0f, 1f, 1f))
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(0.42f)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Full")
                                    }
                                    EasyPrintPrimaryButton(
                                        text = "Apply Crop",
                                        icon = Icons.Rounded.Crop,
                                        onClick = {
                                            toolMode = StudioToolMode.EDIT
                                            viewModel.showMessage("Crop applied to photo")
                                        },
                                        modifier = Modifier
                                            .weight(0.58f)
                                            .testTag("apply_crop_button")
                                    )
                                }
                            }

                            StudioToolMode.ANNOTATE -> {
                                Text("Text & Freehand Annotations", style = MaterialTheme.typography.titleSmall)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EasyPrintPrimaryButton(
                                        text = "Add Text",
                                        icon = Icons.Rounded.TextFields,
                                        onClick = { showAddTextDialog = true },
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(
                                        onClick = { freehandDrawActive = !freehandDrawActive },
                                        shape = RoundedCornerShape(14.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (freehandDrawActive) "Drawing ON" else "Draw Pen")
                                    }
                                }

                                // Ink & Text Color Swatches
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Color:", style = MaterialTheme.typography.labelMedium)
                                    listOf(
                                        AndroidColor.parseColor("#DC2626"),
                                        AndroidColor.parseColor("#155EEF"),
                                        AndroidColor.parseColor("#0F172A"),
                                        AndroidColor.parseColor("#059669"),
                                        AndroidColor.WHITE
                                    ).forEach { argb ->
                                        Box(
                                            modifier = Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .background(Color(argb))
                                                .border(
                                                    width = if (selectedInkColor == argb) 3.dp else 1.dp,
                                                    color = if (selectedInkColor == argb) MaterialTheme.colorScheme.primary else Color.Gray,
                                                    shape = CircleShape
                                                )
                                                .clickable { selectedInkColor = argb }
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                    IconButton(
                                        enabled = activePhoto.strokes.isNotEmpty() || activePhoto.textAnnotations.isNotEmpty(),
                                        onClick = {
                                            updateActivePhoto { st ->
                                                when {
                                                    st.strokes.isNotEmpty() -> st.copy(strokes = st.strokes.dropLast(1))
                                                    st.textAnnotations.isNotEmpty() -> st.copy(textAnnotations = st.textAnnotations.dropLast(1))
                                                    else -> st
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Undo, contentDescription = "Undo annotation")
                                    }
                                }

                                if (activePhoto.textAnnotations.isNotEmpty()) {
                                    activePhoto.textAnnotations.forEach { note ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("Text: \"${note.text}\"", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                            TextButton(
                                                onClick = {
                                                    updateActivePhoto { st ->
                                                        st.copy(textAnnotations = st.textAnnotations.filterNot { it.id == note.id })
                                                    }
                                                }
                                            ) { Text("Remove") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Save, Multi-Photo to PDF & Direct Print Actions Card
            item {
                EasyPrintCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Save, Convert to PDF & Direct Print", style = MaterialTheme.typography.titleSmall)

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PaperSize.entries.forEach { ps ->
                                FilterChip(
                                    selected = pdfPaperSize == ps,
                                    onClick = { pdfPaperSize = ps },
                                    label = { Text(ps.label.substringBefore(" (")) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EasyPrintOutlinedButton(
                                text = "Save Photo",
                                icon = Icons.Rounded.Save,
                                enabled = !isBusy,
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        val outFile = File(
                                            File(viewModel.repository.workspaceRoot, "Images"),
                                            "Edited_Photo_${System.currentTimeMillis() % 100000}.jpg"
                                        )
                                        PhotoEditorEngine.saveEditedPhoto(activePhoto, outFile).fold(
                                            onSuccess = { saved ->
                                                PhotoEditorEngine.decodeSampledBitmap(saved, 2200)?.let { bmp ->
                                                    PdfProcessingEngine.saveBitmapToGallery(context, bmp, saved.name, false, 94)
                                                    bmp.recycle()
                                                }
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Saved ${saved.name} to EasyPrint & Gallery")
                                            },
                                            onFailure = { viewModel.showMessage("Save failed: ${it.message}") }
                                        )
                                        isBusy = false
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_edited_photo_button")
                            )

                            EasyPrintOutlinedButton(
                                text = "To PDF (${photos.size})",
                                icon = Icons.Rounded.PictureAsPdf,
                                enabled = !isBusy,
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        val outPdf = File(
                                            File(viewModel.repository.workspaceRoot, "PDFs"),
                                            "Photos_${photos.size}pg_${System.currentTimeMillis() % 10000}.pdf"
                                        )
                                        PhotoEditorEngine.convertEditedPhotosToPdf(
                                            states = photos.toList(),
                                            paperSize = pdfPaperSize,
                                            outputFile = outPdf
                                        ).fold(
                                            onSuccess = { pdf ->
                                                viewModel.refreshFiles()
                                                viewModel.showMessage("Created ${pdf.name} (${photos.size} page PDF)")
                                                onPrintFile(pdf)
                                            },
                                            onFailure = { viewModel.showMessage("PDF creation failed: ${it.message}") }
                                        )
                                        isBusy = false
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("photos_to_pdf_button")
                            )
                        }

                        EasyPrintPrimaryButton(
                            text = if (photos.size > 1) "Print All ${photos.size} Edited Photos" else "Print Edited Photo Directly",
                            icon = Icons.Rounded.Print,
                            enabled = !isBusy,
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    if (photos.size > 1) {
                                        val outPdf = File(
                                            File(viewModel.repository.workspaceRoot, "PDFs"),
                                            "PrintPhotos_${System.currentTimeMillis() % 10000}.pdf"
                                        )
                                        PhotoEditorEngine.convertEditedPhotosToPdf(
                                            states = photos.toList(),
                                            paperSize = pdfPaperSize,
                                            outputFile = outPdf
                                        ).fold(
                                            onSuccess = { onPrintFile(it) },
                                            onFailure = { viewModel.showMessage("Print prepare failed: ${it.message}") }
                                        )
                                    } else {
                                        val outFile = File(
                                            File(viewModel.repository.workspaceRoot, "Images"),
                                            "PrintReady_${System.currentTimeMillis() % 10000}.jpg"
                                        )
                                        PhotoEditorEngine.saveEditedPhoto(activePhoto, outFile).fold(
                                            onSuccess = { onPrintFile(it) },
                                            onFailure = { viewModel.showMessage("Print prepare failed: ${it.message}") }
                                        )
                                    }
                                    isBusy = false
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("print_edited_photo_button")
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }

    // Add Text Annotation Dialog
    if (showAddTextDialog) {
        var noteText by remember { mutableStateOf("") }
        var posY by remember { mutableFloatStateOf(0.82f) }
        var fontSizeFrac by remember { mutableFloatStateOf(0.06f) }
        AlertDialog(
            onDismissRequest = { showAddTextDialog = false },
            title = { Text("Add Text Annotation") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { if (it.length <= 60) noteText = it },
                        label = { Text("Annotation Text") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Vertical Position: ${(posY * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                    Slider(value = posY, onValueChange = { posY = it }, valueRange = 0.1f..0.92f)
                    Text("Text Size", style = MaterialTheme.typography.labelSmall)
                    Slider(value = fontSizeFrac, onValueChange = { fontSizeFrac = it }, valueRange = 0.035f..0.11f)
                }
            },
            confirmButton = {
                EasyPrintPrimaryButton(
                    text = "Add to Photo",
                    enabled = noteText.trim().isNotEmpty(),
                    onClick = {
                        updateActivePhoto { st ->
                            st.copy(
                                textAnnotations = st.textAnnotations + PhotoEditorEngine.TextAnnotation(
                                    text = noteText.trim(),
                                    normX = 0.5f,
                                    normY = posY,
                                    colorArgb = selectedInkColor,
                                    sizeFraction = fontSizeFrac
                                )
                            )
                        }
                        showAddTextDialog = false
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showAddTextDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Full Preview Before Saving / Printing Dialog
    if (showFinalPreviewDialog) {
        AlertDialog(
            onDismissRequest = { showFinalPreviewDialog = false },
            title = { Text("Edited Photo Preview") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    finalPreviewBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Final edited photo preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: CircularProgressIndicator()
                }
            },
            confirmButton = {
                TextButton(onClick = { showFinalPreviewDialog = false }) { Text("Done") }
            }
        )
    }
}
