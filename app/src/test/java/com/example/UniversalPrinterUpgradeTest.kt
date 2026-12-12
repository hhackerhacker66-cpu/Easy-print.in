package com.example

import com.example.data.model.AppSettings
import com.example.data.model.ColorMode
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintPhase
import com.example.data.model.PrinterLanguage
import com.example.data.model.PrinterProtocol
import com.example.printing.DirectPrintEngine
import com.example.printing.IppCodec
import com.example.printing.NetworkProtocolEngine
import com.example.printing.PrintDocumentFormatter
import com.example.printing.UniversalPrinterDrivers
import com.example.printing.WifiNetworkBinder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import kotlin.concurrent.thread

/**
 * Comprehensive verification suite for the Universal Printer Engine upgrade:
 * - All 26+ requested printer brands (manufacturer detection, USB VID mapping, drivers, paper sizes)
 * - End-to-end Custom Paper Size & A3 dimension/IPP media keyword propagation
 * - Real loopback IPP Server-Busy (0x0507) detection & LPR non-zero rejection verification
 * - Duplicate job fingerprint guard
 */
class UniversalPrinterUpgradeTest {

    @Test
    fun universalDriverRegistry_supportsAll26RequestedBrandsByNameAndUsbVendorId() {
        val brandCases = listOf(
            Triple("HP", "HP Smart Tank 580-590 series", 0x03F0),
            Triple("Canon", "Canon PIXMA G3010", 0x04A9),
            Triple("Epson", "Epson EcoTank L3250", 0x04B8),
            Triple("Brother", "Brother DCP-T520W", 0x04F9),
            Triple("Samsung", "Samsung Xpress M2020W", 0x04E8),
            Triple("Xerox", "Xerox VersaLink B405", 0x0924),
            Triple("Pantum", "Pantum P2500W", 0x232B),
            Triple("Ricoh", "Ricoh Aficio SP 210", 0x05CA),
            Triple("Kyocera", "Kyocera ECOSYS P2235dn", 0x0482),
            Triple("Lexmark", "Lexmark B2236dw", 0x043D),
            Triple("Sharp", "Sharp MX-M3071", 0x04DD),
            Triple("Fujifilm", "FujiFilm ApeosPrint C325dw", 0x04CB),
            Triple("Toshiba", "Toshiba e-STUDIO 2525AC", 0x08A6),
            Triple("Konica Minolta", "Konica Minolta bizhub C300i", 0x132B),
            Triple("OKI", "OKI B432dn", 0x06BC),
            Triple("Zebra", "Zebra ZD421", 0x0A5F),
            Triple("Dymo", "Dymo LabelWriter 550", 0x0922),
            Triple("Kodak", "Kodak Verite 55W", 0x040A),
            Triple("Dell", "Dell E310dw", 0x413C),
            Triple("Panasonic", "Panasonic KX-MB1500", 0x04DA),
            Triple("Citizen", "Citizen CL-S621", 0x1D90),
            Triple("Fujitsu", "Fujitsu FTP-628WSL", 0x04C5),
            Triple("TSC", "TSC TE210 Label", 0x1203),
            Triple("Rongta", "Rongta RP326 Thermal", 0x0FE6),
            Triple("Bixolon", "Bixolon SRP-350", 0x1504),
            Triple("Godex", "Godex G500 Label", 0x195F)
        )

        assertTrue("Expected at least 26 supported brands", UniversalPrinterDrivers.SUPPORTED_BRANDS.size >= 26)

        brandCases.forEach { (expectedBrand, modelName, vid) ->
            assertEquals(
                "Name detection failed for $expectedBrand",
                expectedBrand,
                UniversalPrinterDrivers.identifyManufacturer(modelName, modelName)
            )
            assertEquals(
                "USB VID detection failed for $expectedBrand (0x${vid.toString(16)})",
                expectedBrand,
                UniversalPrinterDrivers.identifyManufacturer("USB Printer", "USB", usbVendorId = vid)
            )

            val printer = DiscoveredPrinter(
                id = "test_${expectedBrand.lowercase()}",
                name = modelName,
                model = modelName,
                manufacturer = expectedBrand,
                isHpPrinter = expectedBrand == "HP",
                connectionType = ConnectionType.WIFI_IPP,
                protocol = PrinterProtocol.IPP_EVERYWHERE,
                ipAddress = "192.168.1.50",
                port = 631,
                usbVendorId = vid
            )
            val selection = UniversalPrinterDrivers.selectBestDriverAndLanguage(
                printer = printer,
                sourceMime = "application/pdf",
                options = PrintJobOptions()
            )
            assertEquals(expectedBrand, selection.manufacturer)
            assertTrue("Driver name should not be blank for $expectedBrand", selection.driverName.isNotBlank())
            val papers = UniversalPrinterDrivers.effectiveSupportedPaperSizes(printer)
            assertTrue("Supported paper sizes should not be empty for $expectedBrand", papers.isNotEmpty())
        }
    }

    @Test
    fun labelAndThermalBrands_selectExpectedNativeLanguagesOverRaw9100() {
        val tsc = DiscoveredPrinter(
            id = "tsc_net",
            name = "TSC TE210",
            model = "TSC TE210",
            manufacturer = "TSC",
            isHpPrinter = false,
            connectionType = ConnectionType.RAW_SOCKET,
            protocol = PrinterProtocol.RAW_9100,
            ipAddress = "192.168.1.90",
            port = 9100
        )
        assertEquals(
            PrinterLanguage.TSPL,
            UniversalPrinterDrivers.selectBestDriverAndLanguage(tsc, "application/pdf", PrintJobOptions()).preferredLanguage
        )

        val zebra = tsc.copy(id = "zebra_net", name = "Zebra ZD421", model = "ZD421", manufacturer = "Zebra")
        assertEquals(
            PrinterLanguage.ZPL,
            UniversalPrinterDrivers.selectBestDriverAndLanguage(zebra, "application/pdf", PrintJobOptions()).preferredLanguage
        )

        val rongta = tsc.copy(id = "rongta_net", name = "Rongta RP326", model = "RP326", manufacturer = "Rongta")
        assertEquals(
            PrinterLanguage.ESC_POS,
            UniversalPrinterDrivers.selectBestDriverAndLanguage(rongta, "application/pdf", PrintJobOptions()).preferredLanguage
        )
    }

    @Test
    fun customPaperSizeAndA3_propagateThroughOptionsIppAndFormatter() {
        val customOpts = PrintJobOptions(
            copies = 2,
            paperSize = PaperSize.CUSTOM,
            customWidthMm = 100f,
            customHeightMm = 150f,
            colorMode = ColorMode.COLOR
        )
        assertEquals(100f, customOpts.effectiveWidthMm(), 0.01f)
        assertEquals(150f, customOpts.effectiveHeightMm(), 0.01f)
        assertEquals("custom_easyprint_100x150mm", customOpts.effectiveIppMediaKeyword())

        val (ptW, ptH) = PrintDocumentFormatter.pageDimensionsPoints(customOpts)
        assertEquals(283, ptW)
        assertEquals(425, ptH)

        val ippHeader = IppCodec.buildPrintJobHeader(
            printerUri = "ipp://192.168.1.50:631/ipp/print",
            jobName = "CustomLabel",
            documentFormat = "image/pwg-raster",
            options = customOpts,
            includeExtendedJobAttributes = true
        )
        val ascii = String(ippHeader, StandardCharsets.ISO_8859_1)
        assertTrue("IPP header must carry custom PWG media keyword", ascii.contains("custom_easyprint_100x150mm"))

        val a3Opts = PrintJobOptions(paperSize = PaperSize.A3)
        assertEquals(297f, a3Opts.effectiveWidthMm(), 0.01f)
        assertEquals(420f, a3Opts.effectiveHeightMm(), 0.01f)
        assertEquals("iso_a3_297x420mm", a3Opts.effectiveIppMediaKeyword())
    }

    @Test
    fun duplicateJobGuard_blocksImmediateIdenticalResubmissionAndAllowsDifferentPaper() {
        assertTrue(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.IDLE,
                lastFingerprint = "fp_a4",
                newFingerprint = "fp_a4",
                elapsedMs = 1500L,
                forceRetry = false
            )
        )
        assertFalse(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.IDLE,
                lastFingerprint = "fp_a4",
                newFingerprint = "fp_custom_100x150",
                elapsedMs = 1500L,
                forceRetry = false
            )
        )
        assertFalse(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.IDLE,
                lastFingerprint = "fp_a4",
                newFingerprint = "fp_a4",
                elapsedMs = 15_000L,
                forceRetry = false
            )
        )
        assertTrue(
            DirectPrintEngine.shouldBlockDuplicate(
                currentPhase = PrintPhase.TRANSMITTING,
                lastFingerprint = "fp_a4",
                newFingerprint = "fp_other",
                elapsedMs = 10_000L,
                forceRetry = false
            )
        )
    }

    @Test
    fun autoPrintPermanentQrSettings_persistTokenAndPreferredPrinterFields() {
        val defaults = AppSettings()
        assertEquals("", defaults.autoPrintPermanentToken)
        assertEquals("", defaults.autoPrintPreferredPrinterId)

        val configured = defaults.copy(
            autoPrintPermanentToken = "0123456789abcdef0123456789abcdef",
            autoPrintPreferredPrinterId = "wifi_ipp_192.168.1.50"
        )
        assertEquals("0123456789abcdef0123456789abcdef", configured.autoPrintPermanentToken)
        assertEquals("wifi_ipp_192.168.1.50", configured.autoPrintPreferredPrinterId)
    }

    @Test
    fun ippServerBusy0507_isFlaggedForAutomaticBackoffRetry() = runBlocking {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true, name = "loopback-ipp-busy") {
            while (!server.isClosed) {
                val client = try { server.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) {
                    client.use { sock ->
                        sock.soTimeout = 4000
                        val inp = BufferedInputStream(sock.getInputStream())
                        val out = sock.getOutputStream()
                        val headerBytes = readUntilHeaderEnd(inp) ?: return@use
                        val headerText = String(headerBytes, StandardCharsets.ISO_8859_1)
                        val contentLength = Regex("(?i)Content-Length:\\s*(\\d+)")
                            .find(headerText)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                        val body = readExactBytes(inp, contentLength)
                        val reqId = ((body[4].toInt() and 0xFF) shl 24) or
                            ((body[5].toInt() and 0xFF) shl 16) or
                            ((body[6].toInt() and 0xFF) shl 8) or
                            (body[7].toInt() and 0xFF)
                        val busyIpp = buildBusyIppResponse(reqId)
                        val http = "HTTP/1.1 200 OK\r\nContent-Type: application/ipp\r\nContent-Length: ${busyIpp.size}\r\nConnection: close\r\n\r\n"
                        out.write(http.toByteArray(StandardCharsets.ISO_8859_1))
                        out.write(busyIpp)
                        out.flush()
                    }
                }
            }
        }

        val tempPayload = File.createTempFile("busy_test_", ".pwg").apply {
            writeBytes("RaS2TEST".toByteArray(StandardCharsets.ISO_8859_1))
        }
        try {
            val engine = NetworkProtocolEngine(WifiNetworkBinder(null))
            val printer = DiscoveredPrinter(
                id = "busy-printer",
                name = "Brother HL-L2350DW",
                model = "HL-L2350DW",
                manufacturer = "Brother",
                isHpPrinter = false,
                connectionType = ConnectionType.WIFI_IPP,
                protocol = PrinterProtocol.IPP_EVERYWHERE,
                ipAddress = "127.0.0.1",
                port = server.localPort,
                resourcePath = "/ipp/print"
            )
            val result = engine.submitIppDocument(
                printer = printer,
                payloadFile = tempPayload,
                docName = "BusyDoc.pdf",
                docMime = "image/pwg-raster",
                options = PrintJobOptions(),
                timeoutSec = 5,
                preferCreateJob = false
            ) { _, _ -> }

            assertFalse("Busy printer must never report fake success", result.success)
            assertTrue("IPP 0x0507 must set isServerBusy = true", result.isServerBusy)
            assertEquals(0x0507, result.statusCode)
        } finally {
            tempPayload.delete()
            server.close()
        }
    }

    @Test
    fun lprNonZeroAck_failsTruthfullyInsteadOfReportingFakeSuccess() = runBlocking {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true, name = "loopback-lpr-nack") {
            try {
                server.accept().use { sock ->
                    val inp = BufferedInputStream(sock.getInputStream())
                    while (true) {
                        val b = inp.read()
                        if (b == -1 || b == '\n'.code) break
                    }
                    // Reject receive-job command with non-zero LPD NACK (0x01)
                    sock.getOutputStream().write(1)
                    sock.getOutputStream().flush()
                }
            } catch (_: Exception) {
            }
        }

        val tempPayload = File.createTempFile("lpr_nack_", ".bin").apply {
            writeBytes(ByteArray(256) { 0x41 })
        }
        try {
            val engine = NetworkProtocolEngine(WifiNetworkBinder(null))
            var failedWithRejection = false
            try {
                engine.sendLprJob(
                    host = "127.0.0.1",
                    port = server.localPort,
                    queueName = "RAW",
                    payloadFile = tempPayload,
                    docName = "Rejected.pdf",
                    copies = 1,
                    timeoutSec = 4
                ) { _, _, _ -> }
            } catch (e: Exception) {
                failedWithRejection = e.message?.contains("rejected", ignoreCase = true) == true ||
                    e.message?.contains("LPR", ignoreCase = true) == true
            }
            assertTrue("LPR non-zero NACK must throw truthful rejection error", failedWithRejection)
        } finally {
            tempPayload.delete()
            server.close()
        }
    }

    private fun buildBusyIppResponse(requestId: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(2)
        out.writeByte(0)
        out.writeShort(0x0507) // server-error-busy
        out.writeInt(requestId)
        out.writeByte(IppCodec.TAG_OPERATION_ATTRIBUTES)
        writeStrAttr(out, IppCodec.TAG_CHARSET, "attributes-charset", "utf-8")
        writeStrAttr(out, IppCodec.TAG_NATURAL_LANGUAGE, "attributes-natural-language", "en")
        out.writeByte(IppCodec.TAG_END_OF_ATTRIBUTES)
        out.flush()
        return baos.toByteArray()
    }

    private fun writeStrAttr(out: DataOutputStream, tag: Int, name: String, value: String) {
        val nb = name.toByteArray(StandardCharsets.UTF_8)
        val vb = value.toByteArray(StandardCharsets.UTF_8)
        out.writeByte(tag)
        out.writeShort(nb.size)
        out.write(nb)
        out.writeShort(vb.size)
        out.write(vb)
    }

    private fun readUntilHeaderEnd(inp: InputStream): ByteArray? {
        val baos = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = inp.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toByteArray()
            baos.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return baos.toByteArray()
                b == '\r'.code -> 1
                else -> 0
            }
        }
    }

    private fun readExactBytes(inp: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var read = 0
        while (read < count) {
            val n = inp.read(buf, read, count - read)
            if (n <= 0) throw IOException("EOF")
            read += n
        }
        return buf
    }
}
