package com.example.printing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PaperSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * Native Wi-Fi IP Printer Scanner Engine (eSCL / AirScan / Mopria Scan).
 *
 * Works directly with HP Smart Tank / DeskJet / LaserJet MFP, Canon PIXMA/MAXIFY,
 * Epson EcoTank/WorkForce, Brother MFC/DCP, Xerox, and all AirScan/Mopria Wi-Fi MFPs:
 * - Routes every request over WifiNetworkBinder (TRANSPORT_WIFI + process binding + self-signed HTTPS)
 *   so Wi-Fi Direct (192.168.223.1) and local router IP scanning work even when Mobile Data is ON!
 * - Supports Color (RGB24), Grayscale (Grayscale8), and Crisp Black & White (BlackAndWhite1 with
 *   automatic hardware fallback to Grayscale8 + local adaptive B&W thresholding).
 * - Supports A4, Letter, Legal, A5, and Photo paper regions, 150/200/300/600 DPI, Flatbed & Multi-Page ADF.
 * - Handles HTTP 426 TLS upgrade and HTTP 503 scanner warm-up retries automatically.
 */
class EsclScannerEngine(
    private val context: Context?,
    private val wifiBinder: WifiNetworkBinder = WifiNetworkBinder(context)
) {

    enum class ScanColorMode(val label: String, val esclWireValue: String) {
        COLOR("Color", "RGB24"),
        GRAYSCALE("Grayscale", "Grayscale8"),
        BLACK_AND_WHITE("Black & White", "BlackAndWhite1")
    }

    data class ScannerCapabilitiesInfo(
        val makeAndModel: String,
        val supportedColorModes: List<String>,
        val supportedFormats: List<String>,
        val supportsPlaten: Boolean,
        val supportsAdf: Boolean,
        val maxWidth300: Int,
        val maxHeight300: Int
    )

    suspend fun fetchCapabilities(scanner: DiscoveredScanner): Result<ScannerCapabilitiesInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                wifiBinder.withBoundWifiNetwork(scanner.host) {
                    val client = wifiBinder.buildPrinterHttpClient(
                        targetHost = scanner.host,
                        connectTimeoutSec = 6,
                        readTimeoutSec = 10
                    )
                    val base = buildBaseUrl(scanner)
                    val req = Request.Builder()
                        .url("$base/ScannerCapabilities")
                        .get()
                        .header("Connection", "close")
                        .build()
                    val xml = client.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) error("Scanner returned HTTP ${res.code}")
                        res.body?.string().orEmpty()
                    }
                    parseCapabilitiesXml(xml, scanner.name)
                }
            }
        }

    suspend fun testConnection(scanner: DiscoveredScanner): Result<String> =
        fetchCapabilities(scanner).map { "Connected to ${it.makeAndModel}" }

    /**
     * Initiates a physical scan job on the network printer's scanner bed (Platen) or ADF feeder,
     * streams every scanned page into [outputDir], and optionally applies crisp Black & White
     * processing if the printer hardware only supports Grayscale8.
     */
    suspend fun scanPages(
        scanner: DiscoveredScanner,
        dpi: Int = 300,
        colorMode: String = "RGB24", // RGB24, Grayscale8, or BlackAndWhite1
        format: String = "image/jpeg", // image/jpeg or application/pdf
        inputSource: String = "Platen", // Platen or Feeder
        paperSize: PaperSize = PaperSize.A4,
        outputDir: File,
        onStatusUpdate: ((String) -> Unit)? = null
    ): Result<List<File>> = withContext(Dispatchers.IO) {
        runCatching {
            wifiBinder.withBoundWifiNetwork(scanner.host) {
                val wantBlackAndWhite = colorMode.equals("BlackAndWhite1", ignoreCase = true)
                val caps = fetchCapabilities(scanner).getOrNull()
                val hwColorMode = when {
                    wantBlackAndWhite && caps != null && caps.supportedColorModes.none { it.equals("BlackAndWhite1", true) } ->
                        "Grayscale8"
                    else -> colorMode
                }
                val needsLocalBwThreshold = wantBlackAndWhite &&
                    !hwColorMode.equals("BlackAndWhite1", true) &&
                    format.equals("image/jpeg", true)

                val width300 = ((paperSize.widthMm / 25.4f) * 300f).roundToInt()
                    .coerceIn(600, caps?.maxWidth300 ?: 2550)
                val height300 = ((paperSize.heightMm / 25.4f) * 300f).roundToInt()
                    .coerceIn(600, caps?.maxHeight300 ?: 3508)

                var activeScanner = scanner
                var jobLocation: String? = null
                val colorModesToTry = listOf(hwColorMode, "Grayscale8", "RGB24").distinct()

                onStatusUpdate?.invoke("Connecting to ${scanner.name} (${scanner.host})...")

                for (wireColor in colorModesToTry) {
                    val client = wifiBinder.buildPrinterHttpClient(
                        targetHost = activeScanner.host,
                        connectTimeoutSec = 8,
                        readTimeoutSec = 75,
                        writeTimeoutSec = 20
                    )
                    val base = buildBaseUrl(activeScanner)
                    val scanSettingsXml = buildScanSettingsXml(
                        width300 = width300,
                        height300 = height300,
                        inputSource = inputSource,
                        colorMode = wireColor,
                        dpi = dpi,
                        format = format
                    )

                    val createReq = Request.Builder()
                        .url("$base/ScanJobs")
                        .post(scanSettingsXml.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                        .header("Connection", "close")
                        .build()

                    val (code, location) = client.newCall(createReq).execute().use { res ->
                        res.code to res.header("Location")
                    }

                    if (code == 426 && !activeScanner.isSecure) {
                        // Printer demands HTTPS eSCL (common on newer HP Smart Tank firmware)
                        activeScanner = activeScanner.copy(isSecure = true)
                        val tlsClient = wifiBinder.buildPrinterHttpClient(activeScanner.host, 8, 75, 20)
                        val tlsReq = Request.Builder()
                            .url("${buildBaseUrl(activeScanner)}/ScanJobs")
                            .post(scanSettingsXml.toRequestBody("text/xml; charset=utf-8".toMediaType()))
                            .header("Connection", "close")
                            .build()
                        val tlsLoc = tlsClient.newCall(tlsReq).execute().use { res ->
                            if (res.code in 200..299) res.header("Location") else null
                        }
                        if (!tlsLoc.isNullOrBlank()) {
                            jobLocation = tlsLoc
                            break
                        }
                    } else if (code in 200..299 && !location.isNullOrBlank()) {
                        jobLocation = location
                        break
                    } else if (code == 503) {
                        error("Scanner is currently busy (HTTP 503). Wait a few seconds and try again.")
                    } else if (code == 409) {
                        // Try next compatible ColorMode (e.g., BlackAndWhite1 -> Grayscale8)
                        continue
                    } else if (wireColor == colorModesToTry.last()) {
                        error("Scanner rejected scan job (HTTP $code). Place document on glass/feeder and close lid.")
                    }
                }

                val resolvedLocation = jobLocation
                    ?: error("Scanner did not accept the scan job or return a ScanJob Location URI.")

                val normalizedLocation = if (resolvedLocation.startsWith("http")) {
                    resolvedLocation.trimEnd('/')
                } else {
                    val scheme = if (activeScanner.isSecure) "https" else "http"
                    "$scheme://${activeScanner.host}:${activeScanner.port}/${resolvedLocation.trimStart('/')}"
                }

                if (!outputDir.exists()) outputDir.mkdirs()
                val savedFiles = mutableListOf<File>()
                val ext = if (format.contains("pdf", ignoreCase = true)) "pdf" else "jpg"
                var pageIndex = 1

                val downloadClient = wifiBinder.buildPrinterHttpClient(
                    targetHost = activeScanner.host,
                    connectTimeoutSec = 10,
                    readTimeoutSec = 90,
                    writeTimeoutSec = 20
                )

                while (pageIndex <= 50) {
                    onStatusUpdate?.invoke("Scanning page $pageIndex from ${activeScanner.name}...")
                    var pageBytes: ByteArray? = null
                    var noMorePages = false

                    // Retry briefly on HTTP 503 while the physical scanner head warms up & sweeps the glass
                    for (attempt in 1..6) {
                        val nextReq = Request.Builder()
                            .url("$normalizedLocation/NextDocument")
                            .get()
                            .header("Connection", "close")
                            .build()
                        val (code, bytes) = downloadClient.newCall(nextReq).execute().use { docRes ->
                            docRes.code to (if (docRes.isSuccessful) docRes.body?.bytes() else null)
                        }
                        when {
                            code in 200..299 && bytes != null && bytes.isNotEmpty() -> {
                                pageBytes = bytes
                                break
                            }
                            code == 404 -> {
                                noMorePages = true
                                break
                            }
                            code == 503 && attempt < 6 -> {
                                delay(900)
                            }
                            else -> {
                                if (savedFiles.isNotEmpty()) {
                                    noMorePages = true
                                    break
                                } else {
                                    error("Scanner download failed (HTTP $code). Check paper on scanner glass.")
                                }
                            }
                        }
                    }

                    if (noMorePages || pageBytes == null) break

                    val outFile = File(
                        outputDir,
                        "PrinterScan_${System.currentTimeMillis()}_p$pageIndex.$ext"
                    )
                    FileOutputStream(outFile).use { it.write(pageBytes) }

                    // If user asked for Black & White and hardware sent Grayscale8 JPEG, binarize cleanly!
                    if (needsLocalBwThreshold) {
                        runCatching { applyCrispBlackAndWhiteInPlace(outFile) }
                    }

                    savedFiles.add(outFile)
                    pageIndex++
                    if (inputSource.equals("Platen", ignoreCase = true)) break
                }

                if (savedFiles.isEmpty()) error("No pages received from scanner. Place a document on the scanner glass and retry.")
                savedFiles
            }
        }
    }

    private fun applyCrispBlackAndWhiteInPlace(jpegFile: File) {
        val src = BitmapFactory.decodeFile(jpegFile.absolutePath) ?: return
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val luma = (((c shr 16) and 0xFF) * 30 + ((c shr 8) and 0xFF) * 59 + (c and 0xFF) * 11) / 100
            pixels[i] = if (luma > 158) Color.WHITE else Color.BLACK
        }
        val bw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bw.setPixels(pixels, 0, w, 0, 0, w, h)
        src.recycle()
        FileOutputStream(jpegFile).use { bw.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bw.recycle()
    }

    private fun buildBaseUrl(scanner: DiscoveredScanner): String {
        val scheme = if (scanner.isSecure) "https" else "http"
        val path = scanner.rootPath.trimEnd('/').let { if (it.startsWith("/")) it else "/$it" }
        return "$scheme://${scanner.host}:${scanner.port}$path"
    }

    companion object {
        fun buildScanSettingsXml(
            width300: Int,
            height300: Int,
            inputSource: String,
            colorMode: String,
            dpi: Int,
            format: String
        ): String = """
            <?xml version="1.0" encoding="UTF-8"?>
            <scan:ScanSettings xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03"
                               xmlns:pwg="http://www.pwg.org/schemas/2010/12/sm">
                <pwg:Version>2.0</pwg:Version>
                <pwg:ScanRegions>
                    <pwg:ScanRegion>
                        <pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits>
                        <pwg:XOffset>0</pwg:XOffset>
                        <pwg:YOffset>0</pwg:YOffset>
                        <pwg:Width>$width300</pwg:Width>
                        <pwg:Height>$height300</pwg:Height>
                    </pwg:ScanRegion>
                </pwg:ScanRegions>
                <scan:InputSource>$inputSource</scan:InputSource>
                <scan:ColorMode>$colorMode</scan:ColorMode>
                <scan:XResolution>$dpi</scan:XResolution>
                <scan:YResolution>$dpi</scan:YResolution>
                <pwg:DocumentFormat>$format</pwg:DocumentFormat>
            </scan:ScanSettings>
        """.trimIndent()

        fun parseCapabilitiesXml(xml: String, fallbackName: String): ScannerCapabilitiesInfo {
            val model = Regex("<[^>]*MakeAndModel[^>]*>(.*?)</[^>]*MakeAndModel>")
                .find(xml)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() } ?: fallbackName
            val colorModes = Regex("<[^>]*ColorMode[^>]*>(.*?)</[^>]*ColorMode>")
                .findAll(xml).map { it.groupValues[1].trim() }.distinct().toList()
                .ifEmpty { listOf("RGB24", "Grayscale8") }
            val formats = Regex("<[^>]*DocumentFormat[^>]*>(.*?)</[^>]*DocumentFormat>")
                .findAll(xml).map { it.groupValues[1].trim() }.distinct().toList()
                .ifEmpty { listOf("image/jpeg", "application/pdf") }
            val maxW = Regex("<[^>]*MaxWidth[^>]*>(\\d+)</[^>]*MaxWidth>")
                .find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 2550
            val maxH = Regex("<[^>]*MaxHeight[^>]*>(\\d+)</[^>]*MaxHeight>")
                .find(xml)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 3508
            return ScannerCapabilitiesInfo(
                makeAndModel = model,
                supportedColorModes = colorModes,
                supportedFormats = formats,
                supportsPlaten = xml.contains("Platen", ignoreCase = true) || !xml.contains("Adf", ignoreCase = true),
                supportsAdf = xml.contains("Adf", ignoreCase = true) || xml.contains("Feeder", ignoreCase = true),
                maxWidth300 = maxW,
                maxHeight300 = maxH
            )
        }
    }
}
