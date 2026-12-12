package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.media.FaceDetector
import com.example.data.model.PaperSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure Kotlin + Android Canvas Professional Photo Cropping, 360° Rotation, Flip,
 * Aspect Ratios, Automatic Face Centering, Optional Background Removal,
 * Brightness/Contrast/Saturation/Sharpness, Annotations, and High-Resolution PDF Engine.
 */
object PhotoEditorEngine {

    enum class CropAspectPreset(val label: String, val aspectRatio: Float?) {
        FREE("Free", null),
        SQUARE_1_1("1:1", 1f),
        RATIO_2_3("2:3", 2f / 3f),
        RATIO_3_4("3:4", 3f / 4f),
        RATIO_4_5("4:5", 4f / 5f),
        RATIO_5_7("5:7", 5f / 7f),
        RATIO_9_16("9:16", 9f / 16f),
        PASSPORT_35_45("Passport", 35f / 45f),
        ID_CARD_CR80("ID Card", 85.6f / 54f),
        PAPER_A4("A4", 210f / 297f),
        PAPER_A5("A5", 148f / 210f),
        PAPER_LETTER("Letter", 215.9f / 279.4f),
        CUSTOM("Custom", null)
    }

    data class NormalizedCropRect(
        val left: Float = 0f,
        val top: Float = 0f,
        val right: Float = 1f,
        val bottom: Float = 1f
    ) {
        fun clamped(): NormalizedCropRect {
            val l = left.coerceIn(0f, 0.90f)
            val t = top.coerceIn(0f, 0.90f)
            val r = right.coerceIn(l + 0.08f, 1f)
            val b = bottom.coerceIn(t + 0.08f, 1f)
            return NormalizedCropRect(l, t, r, b)
        }
    }

    data class TextAnnotation(
        val id: Long = System.nanoTime(),
        val text: String,
        val normX: Float = 0.5f,
        val normY: Float = 0.5f,
        val colorArgb: Int = Color.parseColor("#DC2626"),
        val sizeFraction: Float = 0.055f // relative to image width
    )

    data class DrawPoint(val normX: Float, val normY: Float)

    data class FreehandStroke(
        val points: List<DrawPoint>,
        val colorArgb: Int = Color.parseColor("#155EEF"),
        val strokeFraction: Float = 0.008f
    )

    data class PhotoEditState(
        val file: File,
        val crop: NormalizedCropRect = NormalizedCropRect(),
        val rotationDegrees: Int = 0,
        val fineRotationDegrees: Float = 0f, // -180f..180f for full 360° rotation
        val flipHorizontal: Boolean = false,
        val flipVertical: Boolean = false,
        val resizePercent: Int = 100, // 40..150%
        val brightness: Float = 0f, // -100..100
        val contrast: Float = 1f, // 0.5..2.0
        val saturation: Float = 1f, // 0.0..2.0
        val sharpness: Float = 0f, // 0.0..1.0
        val removeBackground: Boolean = false,
        val backgroundColorArgb: Int = Color.WHITE,
        val filter: ImageProcessingEngine.ScanFilter = ImageProcessingEngine.ScanFilter.ORIGINAL,
        val textAnnotations: List<TextAnnotation> = emptyList(),
        val strokes: List<FreehandStroke> = emptyList()
    ) {
        val totalRotationDegrees: Float
            get() = ((rotationDegrees.toFloat() + fineRotationDegrees) % 360f + 360f) % 360f
    }

    /**
     * Computes exact cropped & resized output dimensions (pure math — unit-testable on JVM).
     */
    fun computeOutputDimensions(
        srcWidth: Int,
        srcHeight: Int,
        crop: NormalizedCropRect,
        rotationDegrees: Int,
        resizePercent: Int,
        maxDimension: Int = 3200,
        fineRotationDegrees: Float = 0f
    ): Pair<Int, Int> {
        val c = crop.clamped()
        val cropW = (srcWidth * (c.right - c.left)).roundToInt().coerceAtLeast(16)
        val cropH = (srcHeight * (c.bottom - c.top)).roundToInt().coerceAtLeast(16)
        val totalDeg = ((rotationDegrees + fineRotationDegrees) % 360f + 360f) % 360f
        val (rotW, rotH) = if (abs(fineRotationDegrees) < 0.05f) {
            val rot = ((rotationDegrees % 360) + 360) % 360
            if (rot == 90 || rot == 270) cropH to cropW else cropW to cropH
        } else {
            val rad = Math.toRadians(totalDeg.toDouble())
            val cosA = abs(cos(rad))
            val sinA = abs(sin(rad))
            val bw = (cropW * cosA + cropH * sinA).roundToInt().coerceAtLeast(16)
            val bh = (cropW * sinA + cropH * cosA).roundToInt().coerceAtLeast(16)
            bw to bh
        }
        val scale = resizePercent.coerceIn(30, 200) / 100f
        var outW = (rotW * scale).roundToInt().coerceAtLeast(32)
        var outH = (rotH * scale).roundToInt().coerceAtLeast(32)
        val largest = maxOf(outW, outH)
        if (largest > maxDimension) {
            val down = maxDimension.toFloat() / largest.toFloat()
            outW = (outW * down).roundToInt().coerceAtLeast(32)
            outH = (outH * down).roundToInt().coerceAtLeast(32)
        }
        return outW to outH
    }

    /**
     * Computes a centered aspect-ratio crop rectangle inside [0..1] normalized image coordinates.
     */
    fun aspectRatioCrop(imageWidth: Int, imageHeight: Int, targetAspect: Float): NormalizedCropRect {
        val safeAspect = targetAspect.coerceIn(0.15f, 6.0f)
        val imgAspect = imageWidth.toFloat() / imageHeight.coerceAtLeast(1)
        val fill = 0.94f
        val pad = (1f - fill) / 2f
        return if (imgAspect > safeAspect) {
            val fracW = (fill * safeAspect / imgAspect).coerceIn(0.12f, fill)
            val marginX = (1f - fracW) / 2f
            NormalizedCropRect(marginX, pad, 1f - marginX, 1f - pad).clamped()
        } else {
            val fracH = (fill * imgAspect / safeAspect).coerceIn(0.12f, fill)
            val marginY = (1f - fracH) / 2f
            NormalizedCropRect(pad, marginY, 1f - pad, 1f - marginY).clamped()
        }
    }

    /**
     * Adjusts a crop rectangle when dragging a corner handle (0=TL, 1=TR, 2=BL, 3=BR, 4=MOVE),
     * optionally preserving a locked physical aspect ratio (pure math — unit-testable on JVM).
     */
    fun adjustCropWithAspectLock(
        current: NormalizedCropRect,
        handle: Int,
        dx: Float,
        dy: Float,
        lockedAspect: Float?,
        srcWidth: Int,
        srcHeight: Int
    ): NormalizedCropRect {
        val c = current.clamped()
        if (handle == 4) {
            val cw = c.right - c.left
            val ch = c.bottom - c.top
            val nl = (c.left + dx).coerceIn(0f, 1f - cw)
            val nt = (c.top + dy).coerceIn(0f, 1f - ch)
            return NormalizedCropRect(nl, nt, nl + cw, nt + ch)
        }
        if (lockedAspect == null || lockedAspect <= 0f) {
            return when (handle) {
                0 -> c.copy(left = c.left + dx, top = c.top + dy).clamped()
                1 -> c.copy(right = c.right + dx, top = c.top + dy).clamped()
                2 -> c.copy(left = c.left + dx, bottom = c.bottom + dy).clamped()
                3 -> c.copy(right = c.right + dx, bottom = c.bottom + dy).clamped()
                else -> c
            }
        }
        // Convert locked pixel aspect ratio into normalized (widthFrac / heightFrac) ratio
        val imgAspect = srcWidth.toFloat() / srcHeight.coerceAtLeast(1)
        val normAspect = (lockedAspect / imgAspect).coerceIn(0.1f, 10f)

        var l = c.left
        var t = c.top
        var r = c.right
        var b = c.bottom

        when (handle) {
            0 -> {
                l = (c.left + dx).coerceIn(0f, c.right - 0.08f)
                val newW = r - l
                val newH = (newW / normAspect).coerceIn(0.08f, b)
                t = (b - newH).coerceIn(0f, b - 0.08f)
                val adjW = (b - t) * normAspect
                l = (r - adjW).coerceIn(0f, r - 0.08f)
            }
            1 -> {
                r = (c.right + dx).coerceIn(c.left + 0.08f, 1f)
                val newW = r - l
                val newH = (newW / normAspect).coerceIn(0.08f, b)
                t = (b - newH).coerceIn(0f, b - 0.08f)
                val adjW = (b - t) * normAspect
                r = (l + adjW).coerceIn(l + 0.08f, 1f)
            }
            2 -> {
                l = (c.left + dx).coerceIn(0f, c.right - 0.08f)
                val newW = r - l
                val newH = (newW / normAspect).coerceIn(0.08f, 1f - t)
                b = (t + newH).coerceIn(t + 0.08f, 1f)
                val adjW = (b - t) * normAspect
                l = (r - adjW).coerceIn(0f, r - 0.08f)
            }
            3 -> {
                r = (c.right + dx).coerceIn(c.left + 0.08f, 1f)
                val newW = r - l
                val newH = (newW / normAspect).coerceIn(0.08f, 1f - t)
                b = (t + newH).coerceIn(t + 0.08f, 1f)
                val adjW = (b - t) * normAspect
                r = (l + adjW).coerceIn(l + 0.08f, 1f)
            }
        }
        return NormalizedCropRect(l, t, r, b).clamped()
    }

    /**
     * Pure math helper that centers a crop frame around a detected face with standard
     * passport/portrait head & eye headroom (eyes placed ~42% from top of crop box).
     */
    fun computeFaceCenteredCrop(
        faceCenterX: Float,
        faceCenterY: Float,
        eyeDistance: Float,
        srcWidth: Int,
        srcHeight: Int,
        targetAspect: Float
    ): NormalizedCropRect {
        val w = srcWidth.coerceAtLeast(1).toFloat()
        val h = srcHeight.coerceAtLeast(1).toFloat()
        val safeAspect = targetAspect.coerceIn(0.25f, 3.5f)
        // Standard studio framing: crop height ≈ 4.6× inter-eye distance
        var cropH = (eyeDistance * 4.6f).coerceIn(h * 0.25f, h)
        var cropW = cropH * safeAspect
        if (cropW > w) {
            cropW = w
            cropH = (cropW / safeAspect).coerceAtMost(h)
        }
        val leftPx = (faceCenterX - cropW * 0.5f).coerceIn(0f, (w - cropW).coerceAtLeast(0f))
        val topPx = (faceCenterY - cropH * 0.42f).coerceIn(0f, (h - cropH).coerceAtLeast(0f))
        return NormalizedCropRect(
            left = leftPx / w,
            top = topPx / h,
            right = (leftPx + cropW) / w,
            bottom = (topPx + cropH) / h
        ).clamped()
    }

    /**
     * Offline Android FaceDetector auto-centering helper.
     * Returns Pair(cropRect, faceDetected). Falls back cleanly to centered aspect crop if no face found.
     */
    suspend fun detectFaceAndCenterCrop(
        bitmap: Bitmap,
        targetAspect: Float = 35f / 45f
    ): Pair<NormalizedCropRect, Boolean> = withContext(Dispatchers.Default) {
        val fallback = aspectRatioCrop(bitmap.width, bitmap.height, targetAspect)
        try {
            // FaceDetector requires even width and RGB_565 format
            val maxSide = 640
            val scale = if (maxOf(bitmap.width, bitmap.height) > maxSide) {
                maxSide.toFloat() / maxOf(bitmap.width, bitmap.height).toFloat()
            } else 1f
            val detW = ((bitmap.width * scale).roundToInt().coerceAtLeast(64)) and 0xFFFFFFFE.toInt()
            val detH = (bitmap.height * scale).roundToInt().coerceAtLeast(64)
            val scaled = Bitmap.createBitmap(detW, detH, Bitmap.Config.RGB_565)
            try {
                Canvas(scaled).drawBitmap(
                    bitmap,
                    Rect(0, 0, bitmap.width, bitmap.height),
                    Rect(0, 0, detW, detH),
                    Paint(Paint.FILTER_BITMAP_FLAG)
                )
                val faces = arrayOfNulls<FaceDetector.Face>(3)
                val detector = FaceDetector(detW, detH, 3)
                val count = detector.findFaces(scaled, faces)
                if (count > 0) {
                    val best = faces.filterNotNull().maxByOrNull { it.confidence() * it.eyesDistance() }
                    if (best != null && best.eyesDistance() > 4f) {
                        val mid = PointF()
                        best.getMidPoint(mid)
                        val sx = bitmap.width.toFloat() / detW.toFloat()
                        val sy = bitmap.height.toFloat() / detH.toFloat()
                        val rect = computeFaceCenteredCrop(
                            faceCenterX = mid.x * sx,
                            faceCenterY = mid.y * sy,
                            eyeDistance = best.eyesDistance() * sx,
                            srcWidth = bitmap.width,
                            srcHeight = bitmap.height,
                            targetAspect = targetAspect
                        )
                        return@withContext rect to true
                    }
                }
            } finally {
                scaled.recycle()
            }
        } catch (_: Throwable) {
            // Fallback cleanly when face detector is unavailable
        }
        fallback to false
    }

    fun decodeSampledBitmap(file: File, maxSide: Int = 1800): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    /**
     * Renders the final edited bitmap with manual crop, 360° rotation, H/V flips,
     * optional background removal, resize, brightness, contrast, saturation, sharpness,
     * filter, freehand annotations, and text overlays baked in.
     */
    suspend fun renderEditedBitmap(
        state: PhotoEditState,
        maxDimension: Int = 2800
    ): Bitmap? = withContext(Dispatchers.IO) {
        val source = decodeSampledBitmap(state.file, maxDimension) ?: return@withContext null
        try {
            // 1. Apply manual crop
            val c = state.crop.clamped()
            val left = (source.width * c.left).roundToInt().coerceIn(0, source.width - 1)
            val top = (source.height * c.top).roundToInt().coerceIn(0, source.height - 1)
            val cropW = (source.width * (c.right - c.left)).roundToInt().coerceIn(1, source.width - left)
            val cropH = (source.height * (c.bottom - c.top)).roundToInt().coerceIn(1, source.height - top)
            var working = Bitmap.createBitmap(source, left, top, cropW, cropH)

            // 2. Apply full 360° rotation + horizontal/vertical flip
            val totalRot = state.totalRotationDegrees
            val needsMatrix = totalRot > 0.05f || state.flipHorizontal || state.flipVertical
            if (needsMatrix) {
                val m = Matrix().apply {
                    if (state.flipHorizontal || state.flipVertical) {
                        postScale(
                            if (state.flipHorizontal) -1f else 1f,
                            if (state.flipVertical) -1f else 1f,
                            working.width / 2f,
                            working.height / 2f
                        )
                    }
                    if (totalRot > 0.05f) {
                        postRotate(totalRot)
                    }
                }
                val transformed = Bitmap.createBitmap(working, 0, 0, working.width, working.height, m, true)
                if (working != source) working.recycle()
                working = transformed
            }

            // 3. Optional background removal (border-seeded BFS flood-fill with soft edge feathering)
            if (state.removeBackground) {
                val bgRemoved = removeBackdrop(working, state.backgroundColorArgb)
                if (working != source) working.recycle()
                working = bgRemoved
            }

            // 4. Compute high-resolution output dimensions & draw with color adjustments
            val (targetW, targetH) = computeOutputDimensions(
                srcWidth = source.width,
                srcHeight = source.height,
                crop = c,
                rotationDegrees = state.rotationDegrees,
                resizePercent = state.resizePercent,
                maxDimension = maxDimension,
                fineRotationDegrees = state.fineRotationDegrees
            )
            var out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(if (state.removeBackground) state.backgroundColorArgb else Color.WHITE)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.colorFilter = buildColorFilter(
                brightness = state.brightness,
                contrast = state.contrast,
                saturation = state.saturation,
                filter = state.filter
            )
            canvas.drawBitmap(
                working,
                Rect(0, 0, working.width, working.height),
                RectF(0f, 0f, targetW.toFloat(), targetH.toFloat()),
                paint
            )
            if (working != source) working.recycle()

            // 5. Optional sharpness enhancement (fast 3x3 unsharp kernel)
            if (state.sharpness > 0.02f) {
                val sharpened = applySharpness(out, state.sharpness.coerceIn(0f, 1f))
                out.recycle()
                out = sharpened
            }

            val finalCanvas = Canvas(out)

            // 6. Bake Freehand Pen Annotations
            for (stroke in state.strokes) {
                if (stroke.points.size < 2) continue
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = stroke.colorArgb
                    style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    strokeWidth = (targetW * stroke.strokeFraction).coerceAtLeast(3f)
                }
                val path = Path()
                stroke.points.forEachIndexed { idx, pt ->
                    val px = pt.normX * targetW
                    val py = pt.normY * targetH
                    if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                finalCanvas.drawPath(path, strokePaint)
            }

            // 7. Bake Text Annotations (with crisp backing halo for readability)
            for (note in state.textAnnotations) {
                if (note.text.isBlank()) continue
                val fontSize = (targetW * note.sizeFraction).coerceIn(20f, 180f)
                val x = note.normX * targetW
                val y = note.normY * targetH
                val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = if (note.colorArgb == Color.WHITE) Color.argb(180, 15, 23, 42) else Color.argb(200, 255, 255, 255)
                    style = Paint.Style.STROKE
                    strokeWidth = fontSize * 0.14f
                    textSize = fontSize
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = note.colorArgb
                    style = Paint.Style.FILL
                    textSize = fontSize
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                finalCanvas.drawText(note.text, x, y, haloPaint)
                finalCanvas.drawText(note.text, x, y, fillPaint)
            }

            out
        } finally {
            source.recycle()
        }
    }

    suspend fun saveEditedPhoto(
        state: PhotoEditState,
        outputFile: File,
        jpegQuality: Int = 96
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val rendered = renderEditedBitmap(state, maxDimension = 3200)
                ?: error("Could not decode photo ${state.file.name}")
            try {
                outputFile.parentFile?.mkdirs()
                FileOutputStream(outputFile).use { fos ->
                    rendered.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(60, 100), fos)
                }
                outputFile
            } finally {
                rendered.recycle()
            }
        }
    }

    /**
     * Converts multiple edited photos into a high-resolution multi-page PDF ready for direct printing.
     */
    suspend fun convertEditedPhotosToPdf(
        states: List<PhotoEditState>,
        paperSize: PaperSize,
        marginPoints: Int = 18,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(states.isNotEmpty()) { "Add at least one photo to create a PDF" }
            val doc = PdfDocument()
            val pageW = paperSize.widthPoints
            val pageH = paperSize.heightPoints
            val margin = marginPoints.coerceIn(0, 72).toFloat()

            states.forEachIndexed { idx, state ->
                val bmp = renderEditedBitmap(state, maxDimension = 2600)
                    ?: error("Unable to render photo #${idx + 1}")
                try {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, idx + 1).create())
                    page.canvas.drawColor(Color.WHITE)
                    val availW = (pageW - margin * 2).coerceAtLeast(32f)
                    val availH = (pageH - margin * 2).coerceAtLeast(32f)
                    val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val left = (pageW - drawW) / 2f
                    val top = (pageH - drawH) / 2f
                    page.canvas.drawBitmap(
                        bmp,
                        Rect(0, 0, bmp.width, bmp.height),
                        RectF(left, top, left + drawW, top + drawH),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    )
                    doc.finishPage(page)
                } finally {
                    bmp.recycle()
                }
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { doc.writeTo(it) }
            doc.close()
            outputFile
        }
    }

    private fun buildColorFilter(
        brightness: Float,
        contrast: Float,
        saturation: Float,
        filter: ImageProcessingEngine.ScanFilter
    ): ColorMatrixColorFilter {
        val effContrast = when (filter) {
            ImageProcessingEngine.ScanFilter.MAGIC_DOC -> (contrast * 1.25f).coerceIn(0.5f, 2.5f)
            ImageProcessingEngine.ScanFilter.BLACK_WHITE -> (contrast * 1.80f).coerceIn(0.8f, 3.0f)
            else -> contrast.coerceIn(0.5f, 2.2f)
        }
        val effBright = when (filter) {
            ImageProcessingEngine.ScanFilter.MAGIC_DOC -> brightness + 14f
            ImageProcessingEngine.ScanFilter.BLACK_WHITE -> brightness + 10f
            else -> brightness
        }
        val cm = ColorMatrix()
        val effSat = when (filter) {
            ImageProcessingEngine.ScanFilter.GRAYSCALE,
            ImageProcessingEngine.ScanFilter.BLACK_WHITE -> 0f
            ImageProcessingEngine.ScanFilter.MAGIC_DOC -> (saturation * 1.12f).coerceIn(0f, 2.2f)
            else -> saturation.coerceIn(0f, 2.2f)
        }
        cm.setSaturation(effSat)
        val t = (-0.5f * effContrast + 0.5f) * 255f + effBright
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    effContrast, 0f, 0f, 0f, t,
                    0f, effContrast, 0f, 0f, t,
                    0f, 0f, effContrast, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        return ColorMatrixColorFilter(cm)
    }

    /**
     * Fast 3×3 unsharp mask filter for crisp photo/document sharpness without external dependencies.
     */
    private fun applySharpness(src: Bitmap, amount: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = pixels.copyOf()
        val strength = amount.coerceIn(0f, 1f) * 1.35f

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = pixels[idx]
                val u = pixels[idx - w]
                val d = pixels[idx + w]
                val l = pixels[idx - 1]
                val r = pixels[idx + 1]

                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF

                val avgR = (((u shr 16) and 0xFF) + ((d shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF)) shr 2
                val avgG = (((u shr 8) and 0xFF) + ((d shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF)) shr 2
                val avgB = ((u and 0xFF) + (d and 0xFF) + (l and 0xFF) + (r and 0xFF)) shr 2

                val nr = (cr + (cr - avgR) * strength).roundToInt().coerceIn(0, 255)
                val ng = (cg + (cg - avgG) * strength).roundToInt().coerceIn(0, 255)
                val nb = (cb + (cb - avgB) * strength).roundToInt().coerceIn(0, 255)
                out[idx] = (c and 0xFF000000.toInt()) or (nr shl 16) or (ng shl 8) or nb
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Border-seeded flood-fill background remover with soft edge feathering.
     * Samples the upper & side borders to estimate backdrop color, replaces contiguous background
     * pixels with [bgColorArgb], and blends boundary pixels for clean subject edges.
     */
    private fun removeBackdrop(src: Bitmap, bgColorArgb: Int, tolerance: Int = 48): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        // Estimate backdrop RGB from top corners and upper edges
        val sampleCoords = listOf(
            0 to 0, (w - 1) to 0, (w / 4) to 0, (3 * w / 4) to 0,
            0 to (h / 4), (w - 1) to (h / 4)
        )
        var sumR = 0L; var sumG = 0L; var sumB = 0L
        sampleCoords.forEach { (sx, sy) ->
            val px = pixels[sy.coerceIn(0, h - 1) * w + sx.coerceIn(0, w - 1)]
            sumR += (px shr 16) and 0xFF
            sumG += (px shr 8) and 0xFF
            sumB += px and 0xFF
        }
        val refR = (sumR / sampleCoords.size).toInt()
        val refG = (sumG / sampleCoords.size).toInt()
        val refB = (sumB / sampleCoords.size).toInt()
        val tolSq = tolerance * tolerance * 3

        val visited = BooleanArray(w * h)
        val isBg = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var head = 0
        var tail = 0

        fun enqueueIfMatch(x: Int, y: Int) {
            val idx = y * w + x
            if (visited[idx]) return
            visited[idx] = true
            val px = pixels[idx]
            val dr = ((px shr 16) and 0xFF) - refR
            val dg = ((px shr 8) and 0xFF) - refG
            val db = (px and 0xFF) - refB
            if (dr * dr + dg * dg + db * db <= tolSq) {
                isBg[idx] = true
                queue[tail++] = idx
            }
        }

        for (x in 0 until w) {
            enqueueIfMatch(x, 0)
            enqueueIfMatch(x, h - 1)
        }
        for (y in 0 until h) {
            enqueueIfMatch(0, y)
            enqueueIfMatch(w - 1, y)
        }

        while (head < tail) {
            val idx = queue[head++]
            val x = idx % w
            val y = idx / w
            if (x > 0) enqueueIfMatch(x - 1, y)
            if (x + 1 < w) enqueueIfMatch(x + 1, y)
            if (y > 0) enqueueIfMatch(x, y - 1)
            if (y + 1 < h) enqueueIfMatch(x, y + 1)
        }

        val bgR = (bgColorArgb shr 16) and 0xFF
        val bgG = (bgColorArgb shr 8) and 0xFF
        val bgB = bgColorArgb and 0xFF

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val idx = row + x
                if (isBg[idx]) {
                    pixels[idx] = bgColorArgb
                } else if (x in 1 until (w - 1) && y in 1 until (h - 1)) {
                    // Soft 1px feathering along foreground-background edge
                    val bgNeighbors = (if (isBg[idx - 1]) 1 else 0) +
                        (if (isBg[idx + 1]) 1 else 0) +
                        (if (isBg[idx - w]) 1 else 0) +
                        (if (isBg[idx + w]) 1 else 0)
                    if (bgNeighbors > 0) {
                        val blend = bgNeighbors * 0.14f
                        val px = pixels[idx]
                        val r = (((px shr 16) and 0xFF) * (1f - blend) + bgR * blend).roundToInt().coerceIn(0, 255)
                        val g = (((px shr 8) and 0xFF) * (1f - blend) + bgG * blend).roundToInt().coerceIn(0, 255)
                        val b = ((px and 0xFF) * (1f - blend) + bgB * blend).roundToInt().coerceIn(0, 255)
                        pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
