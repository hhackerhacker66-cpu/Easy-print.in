package com.example.printing

import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrinterLanguage
import com.example.data.model.PrinterProtocol

/**
 * Universal Driver Manager & Printer Language Detection Engine.
 *
 * Covers 26+ major printer manufacturers natively without third-party printing apps:
 * HP (with dedicated Smart Tank 580-590 series compatibility module), Canon, Epson, Brother,
 * Samsung, Xerox, Pantum, Ricoh, Kyocera, Lexmark, Sharp, FujiFilm, Toshiba, Konica Minolta,
 * OKI, Zebra, Dymo, Kodak, Dell, Panasonic, Citizen, Fujitsu, TSC, Rongta, Bixolon, Godex,
 * Star, and standards-compliant IPP Everywhere / AirPrint / Mopria / PCL / PostScript / ESC-POS devices.
 */
object UniversalPrinterDrivers {

    val SUPPORTED_BRANDS: List<String> = listOf(
        "HP", "Canon", "Epson", "Brother", "Samsung", "Xerox", "Pantum", "Ricoh",
        "Kyocera", "Lexmark", "Sharp", "Fujifilm", "Toshiba", "Konica Minolta",
        "OKI", "Zebra", "Dymo", "Kodak", "Dell", "Panasonic", "Citizen", "Fujitsu",
        "TSC", "Rongta", "Bixolon", "Godex", "Star"
    )

    val KNOWN_USB_VENDOR_IDS: Map<Int, String> = mapOf(
        0x03F0 to "HP",
        0x04A9 to "Canon",
        0x04B8 to "Epson",
        0x04F9 to "Brother",
        0x04E8 to "Samsung",
        0x0924 to "Xerox",
        0x232B to "Pantum",
        0x05CA to "Ricoh",
        0x0482 to "Kyocera",
        0x043D to "Lexmark",
        0x04DD to "Sharp",
        0x04CB to "Fujifilm",
        0x0550 to "Fujifilm",
        0x08A6 to "Toshiba",
        0x0930 to "Toshiba",
        0x132B to "Konica Minolta",
        0x0686 to "Konica Minolta",
        0x06BC to "OKI",
        0x0A5F to "Zebra",
        0x0922 to "Dymo",
        0x040A to "Kodak",
        0x413C to "Dell",
        0x04DA to "Panasonic",
        0x1D90 to "Citizen",
        0x2730 to "Citizen",
        0x04C5 to "Fujitsu",
        0x1203 to "TSC",
        0x0FE6 to "Rongta",
        0x1FC9 to "Rongta",
        0x1504 to "Bixolon",
        0x195F to "Godex",
        0x0519 to "Star"
    )

    private val THERMAL_LABEL_BRANDS = setOf(
        "Zebra", "Dymo", "Citizen", "TSC", "Rongta", "Bixolon", "Godex", "Star", "Thermal/Label"
    )

    data class DriverSelection(
        val manufacturer: String,
        val driverName: String,
        val preferredLanguage: PrinterLanguage,
        val fallbackLanguages: List<PrinterLanguage>,
        val preferredDpi: Int,
        val preferCreateJobSendDoc: Boolean,
        val thermalPaperWidthPx: Int = 384, // 58mm=384px, 80mm=576px, 4inch=812px at 203 DPI
        val limitationNote: String = ""
    )

    fun identifyManufacturer(name: String, model: String, rawMfg: String? = null, usbVendorId: Int = 0): String {
        KNOWN_USB_VENDOR_IDS[usbVendorId]?.let { return it }

        val combined = "${rawMfg.orEmpty()} $name $model".lowercase()
        return when {
            combined.contains("hp ") || combined.startsWith("hp") || combined.contains("hewlett") ||
                combined.contains("smart tank") || combined.contains("ink tank") ||
                combined.contains("deskjet") || combined.contains("laserjet") ||
                combined.contains("officejet") || combined.contains("envy") || combined.contains("neverstop") -> "HP"
            combined.contains("canon") || combined.contains("pixma") || combined.contains("imageclass") ||
                combined.contains("maxify") || combined.contains("selphy") -> "Canon"
            combined.contains("epson") || combined.contains("ecotank") || combined.contains("workforce") ||
                combined.contains("tm-t") || combined.contains("tm-m") || combined.contains("tm-p") -> "Epson"
            combined.contains("brother") || combined.contains("mfc-") || combined.contains("dcp-") ||
                combined.contains("hl-") || combined.contains("ql-") || combined.contains("pj-") -> "Brother"
            combined.contains("samsung") || combined.contains("xpress") || combined.contains("proxpress") -> "Samsung"
            combined.contains("fuji xerox") || combined.contains("fujifilm") || combined.contains("fuji film") ||
                combined.contains("apeos") -> "Fujifilm"
            combined.contains("xerox") || combined.contains("workcentre") || combined.contains("phaser") ||
                combined.contains("versalink") || combined.contains("altalink") -> "Xerox"
            combined.contains("pantum") -> "Pantum"
            combined.contains("ricoh") || combined.contains("aficio") || combined.contains("savin") ||
                combined.contains("lanier") -> "Ricoh"
            combined.contains("kyocera") || combined.contains("ecosys") || combined.contains("taskalfa") -> "Kyocera"
            combined.contains("lexmark") -> "Lexmark"
            combined.contains("sharp") || combined.contains("mx-") || combined.contains("bp-") -> "Sharp"
            combined.contains("toshiba") || combined.contains("e-studio") || combined.contains("b-ev") ||
                combined.contains("b-fv") || combined.contains("b-ex") -> "Toshiba"
            combined.contains("konica") || combined.contains("minolta") || combined.contains("bizhub") -> "Konica Minolta"
            combined.contains("oki ") || combined.startsWith("oki") || combined.contains("okidata") ||
                combined.contains("microline") -> "OKI"
            combined.contains("zebra") || combined.contains("zd4") || combined.contains("zd6") ||
                combined.contains("zq3") || combined.contains("zq5") || combined.contains("zt4") ||
                combined.contains("gk420") || combined.contains("gx420") || combined.contains("gc420") -> "Zebra"
            combined.contains("dymo") || combined.contains("labelwriter") -> "Dymo"
            combined.contains("kodak") || combined.contains("verite") || combined.contains("hero ") -> "Kodak"
            combined.contains("dell") -> "Dell"
            combined.contains("panasonic") || combined.contains("kx-mb") || combined.contains("kx-p") -> "Panasonic"
            combined.contains("citizen") || combined.contains("cl-s") || combined.contains("ct-s") ||
                combined.contains("cmp-") -> "Citizen"
            combined.contains("fujitsu") || combined.contains("ftp-") -> "Fujitsu"
            combined.contains("tsc") || combined.contains("te200") || combined.contains("te210") ||
                combined.contains("ttp-") || combined.contains("tdp-") || combined.contains("da210") -> "TSC"
            combined.contains("rongta") || combined.contains("rp32") || combined.contains("rp80") ||
                combined.contains("rpp02") || combined.contains("rpp200") || combined.contains("rpp300") -> "Rongta"
            combined.contains("bixolon") || combined.contains("spp-r") || combined.contains("srp-") ||
                combined.contains("slp-") -> "Bixolon"
            combined.contains("godex") || combined.contains("g500") || combined.contains("ez120") ||
                combined.contains("rt700") || combined.contains("dt4") -> "Godex"
            combined.contains("star ") || combined.startsWith("star") || combined.contains("tsp100") ||
                combined.contains("tsp143") || combined.contains("mc-print") -> "Star"
            combined.contains("xprinter") || combined.contains("pos-") || combined.contains("mpt-") ||
                combined.contains("bt-58") || combined.contains("bt-80") || combined.contains("thermal") ||
                combined.contains("receipt") -> "Thermal/Label"
            else -> rawMfg?.takeIf { it.isNotBlank() } ?: "Universal IPP"
        }
    }

    /**
     * Checks whether a printer belongs to the HP Smart Tank 580-590 (or Ink Tank / DeskJet raster-first) series.
     */
    fun isHpSmartTankOrRasterSeries(printer: DiscoveredPrinter): Boolean {
        val text = "${printer.name} ${printer.model}".lowercase()
        return text.contains("smart tank") ||
            text.contains("ink tank") ||
            text.contains("deskjet") ||
            text.contains("envy") ||
            (printer.isHpPrinter && text.contains("580")) ||
            (printer.isHpPrinter && text.contains("590")) ||
            (printer.isHpPrinter && text.contains("585")) ||
            (printer.isHpPrinter && text.contains("581"))
    }

    /**
     * Identifies legacy host-based/GDI-only printers that strictly require proprietary vendor firmware/drivers.
     */
    fun detectProprietaryLimitation(printer: DiscoveredPrinter): String {
        val text = "${printer.name} ${printer.model} ${printer.supportedFormats.joinToString(" ")}".lowercase()
        return when {
            text.contains("lbp2900") || text.contains("lbp3000") || text.contains("capt") ->
                "Canon CAPT host-based firmware requires a proprietary Windows/Linux CAPT driver and does not accept standard IPP/PDF/PCL."
            text.contains("laserjet 1018") || text.contains("laserjet 1020") || text.contains("laserjet 1005") ->
                "Legacy HP Zenographics/host-based firmware requires a proprietary firmware upload over USB on boot."
            text.contains("spl") && printer.supportedFormats.none { it.contains("pdf", true) || it.contains("pwg", true) || it.contains("pcl", true) } ->
                "This printer advertises proprietary SPL-only mode without PDF/PCL/PWG Raster support."
            else -> ""
        }
    }

    /**
     * Returns readable paper sizes supported by the printer, using live IPP media-supported when available
     * and falling back to accurate category/brand defaults for Raw/USB/Bluetooth devices.
     */
    fun effectiveSupportedPaperSizes(printer: DiscoveredPrinter): List<String> {
        if (printer.supportedMediaSizes.isNotEmpty()) {
            return printer.supportedMediaSizes.map { formatIppMediaName(it) }.distinct()
        }
        val mfg = identifyManufacturer(printer.name, printer.model, printer.manufacturer, printer.usbVendorId)
        val isThermal = mfg in THERMAL_LABEL_BRANDS ||
            printer.connectionType in setOf(ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE)
        return if (isThermal) {
            listOf("58mm Receipt", "80mm Receipt", "4×6 Label (100×150mm)", "Custom Roll/Label")
        } else {
            listOf("A4 (210×297mm)", "Letter (8.5×11in)", "Legal", "A5", "4×6 Photo", "5×7 Photo", "Custom")
        }
    }

    private fun formatIppMediaName(raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.contains("iso_a4") || lower == "a4" -> "A4 (210×297mm)"
            lower.contains("iso_a5") || lower == "a5" -> "A5 (148×210mm)"
            lower.contains("iso_a3") || lower == "a3" -> "A3 (297×420mm)"
            lower.contains("na_letter") || lower == "letter" -> "Letter (8.5×11in)"
            lower.contains("na_legal") || lower == "legal" -> "Legal (8.5×14in)"
            lower.contains("4x6") || lower.contains("10x15") -> "4×6 Photo"
            lower.contains("5x7") -> "5×7 Photo"
            lower.contains("custom") -> "Custom Size"
            else -> raw
        }
    }

    /**
     * Selects the optimal modular driver, primary printer language, fallback languages, and DPI
     * based on manufacturer, model, connection type, and verified advertised formats.
     */
    fun selectBestDriverAndLanguage(
        printer: DiscoveredPrinter,
        sourceMime: String,
        options: PrintJobOptions
    ): DriverSelection {
        val mfg = identifyManufacturer(printer.name, printer.model, printer.manufacturer, printer.usbVendorId)
        val advertised = printer.supportedFormats.map { it.lowercase().trim() }
        val text = "${printer.name} ${printer.model}".lowercase()
        val limitation = detectProprietaryLimitation(printer)

        // 1. Bluetooth Classic SPP / BLE thermal & label printers
        if (printer.connectionType == ConnectionType.BLUETOOTH_SPP || printer.connectionType == ConnectionType.BLUETOOTH_BLE) {
            val is80mm = text.contains("80") || text.contains("3inch") || text.contains("3\"") || text.contains("rpp300")
            val is4Inch = !is80mm && (text.contains("4inch") || text.contains("100mm") || text.contains("104mm") ||
                (mfg in setOf("Zebra", "TSC", "Godex") && !text.contains("58") && !text.contains("zq2") && !text.contains("zq3")))
            val widthPx = when {
                is4Inch -> 812
                is80mm -> 576
                else -> 384
            }
            return when {
                mfg == "Zebra" || text.contains("zpl") ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "Zebra ZPL II Direct Bluetooth Driver",
                        preferredLanguage = PrinterLanguage.ZPL,
                        fallbackLanguages = listOf(PrinterLanguage.CPCL, PrinterLanguage.EPL, PrinterLanguage.ESC_POS),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
                mfg == "Bixolon" || text.contains("cpcl") ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "$mfg CPCL Mobile Bluetooth Driver",
                        preferredLanguage = PrinterLanguage.CPCL,
                        fallbackLanguages = listOf(PrinterLanguage.ESC_POS, PrinterLanguage.ZPL),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
                mfg in setOf("TSC", "Godex") || text.contains("tspl") || text.contains("label") || text.contains("gp-") ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "$mfg TSPL / ZPL Label Bluetooth Driver",
                        preferredLanguage = PrinterLanguage.TSPL,
                        fallbackLanguages = listOf(PrinterLanguage.ZPL, PrinterLanguage.EPL, PrinterLanguage.ESC_POS),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
                mfg in setOf("Citizen", "Dymo") ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "$mfg Thermal / Label Bluetooth Driver",
                        preferredLanguage = if (mfg == "Citizen" && text.contains("cl-s")) PrinterLanguage.ZPL else PrinterLanguage.ESC_POS,
                        fallbackLanguages = listOf(PrinterLanguage.ZPL, PrinterLanguage.CPCL, PrinterLanguage.EPL, PrinterLanguage.ESC_POS),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
                else ->
                    DriverSelection(
                        manufacturer = mfg,
                        driverName = "$mfg ESC/POS Universal Bluetooth Thermal Driver",
                        preferredLanguage = PrinterLanguage.ESC_POS,
                        fallbackLanguages = listOf(PrinterLanguage.CPCL, PrinterLanguage.ZPL, PrinterLanguage.TSPL),
                        preferredDpi = 203,
                        preferCreateJobSendDoc = false,
                        thermalPaperWidthPx = widthPx
                    )
            }
        }

        // 2. HP Smart Tank 580-590 & HP Ink Tank / DeskJet Compatibility Module
        if (isHpSmartTankOrRasterSeries(printer)) {
            val supportsPdf = advertised.any { it.contains("application/pdf") }
            val supportsPwg = advertised.any { it.contains("pwg-raster") }
            val supportsUrf = advertised.any { it.contains("image/urf") }
            val supportsPclm = advertised.any { it.contains("pclm") }
            val supportsJpeg = advertised.any { it.contains("image/jpeg") }

            val ordered = buildList {
                // HP Smart Tank 580-590 natively excels with PWG Raster (300 DPI), Apple URF, PCLm, and JPEG.
                // Never send raw PDF unless the printer explicitly advertised application/pdf!
                if (supportsPwg) add(PrinterLanguage.PWG_RASTER)
                if (supportsUrf) add(PrinterLanguage.APPLE_URF)
                if (supportsPclm) add(PrinterLanguage.PCLM)
                if (supportsPdf) add(PrinterLanguage.PDF)
                if (supportsJpeg && sourceMime.startsWith("image/")) add(PrinterLanguage.JPEG)
                if (isEmpty()) {
                    if (printer.protocol == PrinterProtocol.RAW_9100 || printer.protocol == PrinterProtocol.USB_RAW) {
                        add(PrinterLanguage.PCL_3)
                        add(PrinterLanguage.PCLM)
                        add(PrinterLanguage.PWG_RASTER)
                        add(PrinterLanguage.PDF)
                    } else {
                        add(PrinterLanguage.PWG_RASTER)
                        add(PrinterLanguage.APPLE_URF)
                        add(PrinterLanguage.PCLM)
                        add(PrinterLanguage.JPEG)
                        add(PrinterLanguage.PDF)
                    }
                } else {
                    listOf(
                        PrinterLanguage.PWG_RASTER,
                        PrinterLanguage.APPLE_URF,
                        PrinterLanguage.PCLM,
                        PrinterLanguage.JPEG,
                        PrinterLanguage.PDF
                    ).forEach { if (it !in this) add(it) }
                }
            }

            return DriverSelection(
                manufacturer = "HP",
                driverName = "HP Smart Tank / IPP Raster Compatibility Driver",
                preferredLanguage = ordered.first(),
                fallbackLanguages = ordered.drop(1),
                preferredDpi = 300,
                preferCreateJobSendDoc = printer.protocol != PrinterProtocol.IPP_1_1,
                limitationNote = limitation
            )
        }

        // 3. Dedicated Label / Thermal USB or Network Printers (Zebra, Dymo, Citizen, TSC, Rongta, Bixolon, Godex, Star)
        if (mfg in THERMAL_LABEL_BRANDS ||
            advertised.any { it.contains("zpl") || it.contains("epl") || it.contains("tspl") || it.contains("cpcl") || it.contains("escpos") }
        ) {
            val primary = when {
                advertised.any { it.contains("zpl") } || mfg == "Zebra" || (mfg == "Citizen" && text.contains("cl-s")) -> PrinterLanguage.ZPL
                advertised.any { it.contains("tspl") } || mfg in setOf("TSC", "Godex") -> PrinterLanguage.TSPL
                advertised.any { it.contains("epl") } || mfg == "Dymo" -> PrinterLanguage.EPL
                advertised.any { it.contains("cpcl") } || (mfg == "Bixolon" && text.contains("spp")) -> PrinterLanguage.CPCL
                else -> PrinterLanguage.ESC_POS
            }
            val fallbacks = listOf(
                PrinterLanguage.ZPL,
                PrinterLanguage.TSPL,
                PrinterLanguage.EPL,
                PrinterLanguage.CPCL,
                PrinterLanguage.ESC_POS,
                PrinterLanguage.PDF
            ).filterNot { it == primary }
            val thermalWidthPx = when {
                mfg in setOf("Zebra", "TSC", "Godex") -> 812
                text.contains("58") -> 384
                else -> 576
            }
            return DriverSelection(
                manufacturer = mfg,
                driverName = "$mfg Thermal / Label Direct Driver",
                preferredLanguage = primary,
                fallbackLanguages = fallbacks,
                preferredDpi = 203,
                preferCreateJobSendDoc = false,
                thermalPaperWidthPx = thermalWidthPx
            )
        }

        // 4. Capability-Driven Language Detection from IPP / mDNS / IEEE-1284 advertised formats
        val detectedFromPrinter = buildList {
            if (advertised.any { it.contains("application/pdf") || it == "pdf" }) add(PrinterLanguage.PDF)
            if (advertised.any { it.contains("pwg-raster") || it.contains("pwg") }) add(PrinterLanguage.PWG_RASTER)
            if (advertised.any { it.contains("image/urf") || it == "urf" }) add(PrinterLanguage.APPLE_URF)
            if (advertised.any { it.contains("pclm") }) add(PrinterLanguage.PCLM)
            if (advertised.any { it.contains("postscript") || it == "ps" }) add(PrinterLanguage.POSTSCRIPT)
            if (advertised.any { it.contains("pclxl") || it.contains("pcl6") || it.contains("pcl 6") }) add(PrinterLanguage.PCL_6)
            if (advertised.any { it.contains("pcl5") || it.contains("pcl 5") || it.contains("vnd.hp-pcl") }) add(PrinterLanguage.PCL_5)
            if (advertised.any { it.contains("pcl3") || it.contains("pcl 3") }) add(PrinterLanguage.PCL_3)
            if (advertised.any { it.contains("esc/p") || it.contains("escp") }) add(PrinterLanguage.ESC_P)
            if (advertised.any { it.contains("image/jpeg") || it.contains("jpeg") }) add(PrinterLanguage.JPEG)
            if (advertised.any { it.contains("image/png") || it.contains("png") }) add(PrinterLanguage.PNG)
        }

        // 5. Manufacturer-Aware Driver Defaults when format list is partial or Raw/LPR/USB
        val isRawLike = printer.protocol in listOf(
            PrinterProtocol.RAW_9100,
            PrinterProtocol.LPR_515,
            PrinterProtocol.USB_RAW
        )

        val defaultOrder: List<PrinterLanguage> = when (mfg) {
            "HP" -> if (isRawLike) {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PCL_6, PrinterLanguage.PCL_5, PrinterLanguage.PCL_3, PrinterLanguage.POSTSCRIPT)
            } else {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.PCLM, PrinterLanguage.JPEG)
            }
            "Epson" -> if (isRawLike) {
                listOf(PrinterLanguage.ESC_P, PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER)
            } else {
                listOf(PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.PDF, PrinterLanguage.JPEG)
            }
            "Canon" -> if (isRawLike) {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PCL_5, PrinterLanguage.POSTSCRIPT)
            } else {
                listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.JPEG)
            }
            "Brother", "Samsung", "Xerox", "Pantum", "Ricoh", "Kyocera", "Lexmark",
            "Sharp", "FujiFilm", "Toshiba", "Konica Minolta", "OKI", "Dell", "Panasonic", "Fujitsu" ->
                if (isRawLike) {
                    listOf(PrinterLanguage.PDF, PrinterLanguage.PCL_6, PrinterLanguage.PCL_5, PrinterLanguage.POSTSCRIPT)
                } else {
                    listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.POSTSCRIPT, PrinterLanguage.PCL_6)
                }
            "Kodak" -> listOf(PrinterLanguage.JPEG, PrinterLanguage.PWG_RASTER, PrinterLanguage.PDF)
            else -> listOf(PrinterLanguage.PDF, PrinterLanguage.PWG_RASTER, PrinterLanguage.APPLE_URF, PrinterLanguage.PCLM, PrinterLanguage.JPEG)
        }

        val combined = (detectedFromPrinter + defaultOrder).distinct()
        val dpi = when (options.quality.dpi) {
            150 -> if (combined.first() in listOf(PrinterLanguage.APPLE_URF, PrinterLanguage.PCLM)) 300 else 150
            else -> 300
        }

        val driverLabel = when (mfg) {
            "HP" -> "HP Universal IPP / PCL Driver"
            "Canon" -> "Canon PIXMA / imageCLASS Universal Driver"
            "Epson" -> "Epson EcoTank / ESC-P & IPP Driver"
            "Brother" -> "Brother Universal IPP / PCL6 Driver"
            "Samsung" -> "Samsung Universal PCL / IPP Driver"
            "Xerox" -> "Xerox PostScript / IPP Everywhere Driver"
            "Pantum" -> "Pantum IPP / PCL6 Driver"
            "Ricoh" -> "Ricoh PCL / PostScript / IPP Driver"
            "Kyocera" -> "Kyocera ECOSYS IPP / PCL / LPR Driver"
            "Lexmark" -> "Lexmark Universal IPP / PCL6 Driver"
            "Sharp" -> "Sharp MX/BP Universal IPP / PCL6 / PS Driver"
            "FujiFilm" -> "FujiFilm Apeos IPP / PostScript Driver"
            "Toshiba" -> "Toshiba e-STUDIO Universal IPP / PCL6 Driver"
            "Konica Minolta" -> "Konica Minolta bizhub IPP / PCL6 / PS Driver"
            "OKI" -> "OKI Universal IPP / PCL / PostScript Driver"
            "Dell" -> "Dell Universal PCL / PostScript Driver"
            "Kodak" -> "Kodak Photo JPEG / PWG Raster Driver"
            "Panasonic" -> "Panasonic Universal IPP / PCL Driver"
            "Fujitsu" -> "Fujitsu Universal IPP / PCL / Thermal Driver"
            else -> "Universal IPP Everywhere / Mopria Driver"
        }

        return DriverSelection(
            manufacturer = mfg,
            driverName = driverLabel,
            preferredLanguage = combined.first(),
            fallbackLanguages = combined.drop(1),
            preferredDpi = dpi,
            preferCreateJobSendDoc = printer.protocol == PrinterProtocol.IPP_EVERYWHERE || printer.protocol == PrinterProtocol.IPPS,
            limitationNote = limitation
        )
    }
}
