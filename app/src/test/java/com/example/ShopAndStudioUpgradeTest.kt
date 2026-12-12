package com.example

import com.example.data.local.AutoPrintOrderEntity
import com.example.data.local.CustomerRecordEntity
import com.example.data.local.PrintJobEntity
import com.example.data.local.ShopTransactionEntity
import com.example.engine.PhotoEditorEngine
import com.example.passport.PassportLayoutEngine
import com.example.passport.PassportPaperPreset
import com.example.passport.PassportStudioState
import com.example.shop.ShopAnalyticsEngine
import com.example.shop.ShopReportExporter
import com.example.shop.ShopReportPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ShopAndStudioUpgradeTest {

    @Test
    fun photoCropAspectRatiosAndLockedCornerDraggingStayAccurate() {
        val srcW = 2000
        val srcH = 1500
        PhotoEditorEngine.CropAspectPreset.entries.forEach { preset ->
            val ratio = preset.aspectRatio ?: return@forEach
            val rect = PhotoEditorEngine.aspectRatioCrop(srcW, srcH, ratio)
            val cropW = (rect.right - rect.left) * srcW
            val cropH = (rect.bottom - rect.top) * srcH
            val actualRatio = cropW / cropH
            assertTrue("Preset ${preset.label} aspect mismatch: $actualRatio vs $ratio", abs(actualRatio - ratio) < 0.08f)
        }

        // Aspect-locked drag on Bottom-Right handle keeps 35:45 passport ratio intact
        val passportRatio = 35f / 45f
        val start = PhotoEditorEngine.aspectRatioCrop(srcW, srcH, passportRatio)
        val dragged = PhotoEditorEngine.adjustCropWithAspectLock(
            current = start,
            handle = 3,
            dx = -0.10f,
            dy = -0.10f,
            lockedAspect = passportRatio,
            srcWidth = srcW,
            srcHeight = srcH
        )
        val newRatio = ((dragged.right - dragged.left) * srcW) / ((dragged.bottom - dragged.top) * srcH)
        assertTrue("Locked drag ratio should stay close to $passportRatio (got $newRatio)", abs(newRatio - passportRatio) < 0.04f)
    }

    @Test
    fun faceCenteringAnd360RotationMathProduceValidOutputs() {
        val centered = PhotoEditorEngine.computeFaceCenteredCrop(
            faceCenterX = 520f,
            faceCenterY = 420f,
            eyeDistance = 120f,
            srcWidth = 1000,
            srcHeight = 1200,
            targetAspect = 35f / 45f
        )
        assertTrue(centered.left in 0f..0.9f && centered.right in 0.1f..1f)
        assertTrue(centered.top in 0f..0.9f && centered.bottom in 0.1f..1f)
        val centerNormX = (centered.left + centered.right) / 2f
        assertTrue("Face X should be centered near 0.52 (got $centerNormX)", abs(centerNormX - 0.52f) < 0.06f)

        val (w45, h45) = PhotoEditorEngine.computeOutputDimensions(
            srcWidth = 1000,
            srcHeight = 1000,
            crop = PhotoEditorEngine.NormalizedCropRect(),
            rotationDegrees = 0,
            resizePercent = 100,
            fineRotationDegrees = 45f
        )
        assertTrue("45° rotated 1000x1000 bounding box should expand (~1414), got $w45 x $h45", w45 > 1380 && h45 > 1380)
    }

    @Test
    fun passportMultiPhotoDistributionCoversAllSlotsEvenly() {
        val base = PassportStudioState(
            paperPreset = PassportPaperPreset.A4,
            photoWidthMm = 35f,
            photoHeightMm = 45f,
            quantity = 12
        )
        val arranged = base.copy(slots = PassportLayoutEngine.autoArrangeSlots(base))
        val distributed = PassportLayoutEngine.distributeMultiplePhotos(
            arranged,
            listOf("/tmp/p1.jpg", "/tmp/p2.jpg", "/tmp/p3.jpg")
        )
        assertEquals(12, distributed.slots.size)
        assertEquals(4, distributed.slots.count { it.imagePath == "/tmp/p1.jpg" })
        assertEquals(4, distributed.slots.count { it.imagePath == "/tmp/p2.jpg" })
        assertEquals(4, distributed.slots.count { it.imagePath == "/tmp/p3.jpg" })

        val reassigned = PassportLayoutEngine.assignPhotoToSelectedSlot(
            distributed.copy(selectedSlotId = distributed.slots.first().id),
            "/tmp/p3.jpg"
        )
        assertEquals("/tmp/p3.jpg", reassigned.slots.first().imagePath)
    }

    @Test
    fun shopIncomeSummaryMatchesExactProfitFormulaAndPeriodFiltering() {
        val now = 1_765_550_000_000L // fixed timestamp
        val tenDaysAgo = now - 10L * 24 * 60 * 60 * 1000

        val txList = listOf(
            // Today's income = 250 + 150 + 300 + 150 = 850 (Cash: 500, UPI: 350)
            ShopTransactionEntity(type = "INCOME", category = "BW_PRINT", colorMode = "BW", paymentMethod = "CASH", amount = 250.0, customerName = "Ravi", createdAtMs = now),
            ShopTransactionEntity(type = "INCOME", category = "COLOR_PRINT", colorMode = "COLOR", paymentMethod = "UPI", amount = 150.0, customerName = "Ananya", createdAtMs = now),
            ShopTransactionEntity(type = "INCOME", category = "PHOTOCOPY", colorMode = "NONE", paymentMethod = "CASH", amount = 250.0, customerName = "Suresh", createdAtMs = now),
            ShopTransactionEntity(type = "INCOME", category = "PHOTOCOPY", colorMode = "NONE", paymentMethod = "UPI", amount = 50.0, customerName = "Meera", createdAtMs = now),
            ShopTransactionEntity(type = "INCOME", category = "LAMINATION", colorMode = "NONE", paymentMethod = "UPI", amount = 150.0, customerName = "Kiran", createdAtMs = now),
            // Today's expense = 100
            ShopTransactionEntity(type = "EXPENSE", category = "PAPER_INK", paymentMethod = "CASH", amount = 100.0, createdAtMs = now),
            // Older entry (10 days ago) should NOT be in Today or Weekly
            ShopTransactionEntity(type = "INCOME", category = "BW_PRINT", colorMode = "BW", paymentMethod = "CASH", amount = 500.0, customerName = "Old", createdAtMs = tenDaysAgo)
        )

        val orders = listOf(
            AutoPrintOrderEntity(
                orderCode = "AP-101", shopName = "Mandeep Print", customerName = "PendingUser",
                originalFileName = "doc.pdf", filePath = "/tmp/doc.pdf", mimeType = "application/pdf",
                printType = "A4", colorMode = "BW", pageCount = 2, copies = 1, totalPrice = 10.0,
                status = "PENDING_PAYMENT", createdAtMs = now
            )
        )

        val today = ShopAnalyticsEngine.computeIncomeSummary(txList, orders, ShopReportPeriod.TODAY, now)
        assertEquals(850.0, today.totalIncome, 0.01)
        assertEquals(400.0, today.printingIncome, 0.01)
        assertEquals(300.0, today.photocopyIncome, 0.01)
        assertEquals(150.0, today.colorPrintIncome, 0.01)
        assertEquals(250.0, today.bwPrintIncome, 0.01)
        assertEquals(150.0, today.otherIncome, 0.01)
        assertEquals(500.0, today.cashReceived, 0.01)
        assertEquals(350.0, today.upiReceived, 0.01)
        assertEquals(100.0, today.totalExpenses, 0.01)
        assertEquals(750.0, today.netProfit, 0.01)
        assertEquals(5, today.customerCount)
        assertEquals(1, today.pendingOrders)

        val allTime = ShopAnalyticsEngine.computeIncomeSummary(txList, orders, ShopReportPeriod.ALL_TIME, now)
        assertEquals(1350.0, allTime.totalIncome, 0.01)
        assertEquals(1250.0, allTime.netProfit, 0.01)
    }

    @Test
    fun printStatisticsNeverCountFailedOrCancelledJobsAsSuccessfulPrints() {
        val now = 1_765_550_000_000L
        val jobs = listOf(
            PrintJobEntity(
                documentName = "a.pdf", filePath = "/tmp/a.pdf", mimeType = "application/pdf",
                printerId = "p1", printerName = "HP LaserJet", connectionType = "WIFI_IPP",
                pages = 4, completedPages = 4, copies = 2, paperSize = "A4", colorMode = "GRAYSCALE",
                status = "COMPLETED", statusDetail = "OK", createdAtMs = now, completedAtMs = now
            ),
            PrintJobEntity(
                documentName = "b.jpg", filePath = "/tmp/b.jpg", mimeType = "image/jpeg",
                printerId = "p2", printerName = "Epson EcoTank", connectionType = "USB_OTG",
                pages = 2, completedPages = 2, copies = 1, paperSize = "A4", colorMode = "COLOR",
                status = "SENT", statusDetail = "Sent", createdAtMs = now, completedAtMs = now
            ),
            // FAILED job with 20 pages — MUST NOT count as printed pages or successful!
            PrintJobEntity(
                documentName = "fail.pdf", filePath = "/tmp/fail.pdf", mimeType = "application/pdf",
                printerId = "p1", printerName = "HP LaserJet", connectionType = "WIFI_IPP",
                pages = 20, completedPages = 0, copies = 3, paperSize = "A4", colorMode = "COLOR",
                status = "FAILED", statusDetail = "Paper jam", createdAtMs = now, completedAtMs = now
            ),
            // CANCELLED job with 15 pages — MUST NOT count as printed pages or successful!
            PrintJobEntity(
                documentName = "cancel.pdf", filePath = "/tmp/cancel.pdf", mimeType = "application/pdf",
                printerId = "p1", printerName = "HP LaserJet", connectionType = "WIFI_IPP",
                pages = 15, completedPages = 0, copies = 1, paperSize = "A4", colorMode = "GRAYSCALE",
                status = "CANCELLED", statusDetail = "Cancelled", createdAtMs = now, completedAtMs = now
            )
        )

        val stats = ShopAnalyticsEngine.computePrintStatistics(jobs, now)
        assertEquals(4, stats.totalJobs)
        assertEquals(2, stats.successfulJobs)
        assertEquals(1, stats.failedJobs)
        assertEquals(1, stats.cancelledJobs)
        assertEquals(10, stats.pagesPrintedToday) // 4*2 + 2*1 = 10 ONLY!
        assertEquals(8, stats.bwPagesToday)
        assertEquals(2, stats.colorPagesToday)
        assertEquals(10, stats.totalPagesAllTime)
        assertEquals(2, stats.printerWiseStats.size)
        val hpStat = stats.printerWiseStats.first { it.printerName == "HP LaserJet" }
        assertEquals(8, hpStat.printedPages)
        assertEquals(1, hpStat.successfulJobs)
        assertEquals(1, hpStat.failedJobs)
        assertEquals(1, hpStat.cancelledJobs)
    }

    @Test
    fun backupJsonAndExcelWorkbookRoundTripCleanly() {
        val now = 1_765_550_000_000L
        val tx = listOf(
            ShopTransactionEntity(
                type = "INCOME", category = "COLOR_PRINT", colorMode = "COLOR",
                paymentMethod = "UPI", amount = 120.0, customerName = "Mandeep & Co",
                pages = 6, notes = "Urgent <A4> print", createdAtMs = now
            )
        )
        val customers = listOf(
            CustomerRecordEntity(name = "Mandeep & Co", phone = "9876543210", totalSpent = 120.0, totalOrders = 1, lastVisitMs = now)
        )

        val rawJson = ShopReportExporter.buildBackupJson("Mandeep Print Hub", tx, customers, now)
        val parsed = ShopReportExporter.parseBackupJson(rawJson).getOrThrow()
        assertEquals(1, parsed.first.size)
        assertEquals(120.0, parsed.first.first().amount, 0.01)
        assertEquals("Mandeep & Co", parsed.second.first().name)

        val income = ShopAnalyticsEngine.computeIncomeSummary(tx, emptyList(), ShopReportPeriod.TODAY, now)
        val stats = ShopAnalyticsEngine.computePrintStatistics(emptyList(), now)
        val excelXml = ShopReportExporter.buildExcelWorkbookXml("Mandeep Print Hub", "₹", income, stats, tx, customers)
        assertTrue(excelXml.contains("<Worksheet ss:Name=\"Summary\">"))
        assertTrue(excelXml.contains("<Worksheet ss:Name=\"Income_Expenses\">"))
        assertTrue(excelXml.contains("<Worksheet ss:Name=\"Print_Statistics\">"))
        assertTrue(excelXml.contains("<Worksheet ss:Name=\"Customers\">"))
        assertTrue(excelXml.contains("Mandeep &amp; Co"))
        assertTrue(excelXml.contains("Urgent &lt;A4&gt; print"))
    }
}
