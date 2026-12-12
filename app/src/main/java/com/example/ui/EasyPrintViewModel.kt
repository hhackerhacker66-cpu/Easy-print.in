package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.autoprint.AutoPrintDocumentProcessor
import com.example.autoprint.AutoPrintLocalServer
import com.example.data.local.AutoPrintOrderEntity
import com.example.data.local.CustomerRecordEntity
import com.example.data.local.PrintJobEntity
import com.example.data.local.ShopTransactionEntity
import com.example.data.model.AppSettings
import com.example.data.model.AppThemePreset
import com.example.data.model.ColorMode
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.DiscoveredScanner
import com.example.data.model.LivePrintState
import com.example.data.model.LocalFileItem
import com.example.data.model.PaperSize
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrintPhase
import com.example.data.model.PrinterStatus
import com.example.data.repository.EasyPrintRepository
import com.example.printing.AutoPrintQueueManager
import com.example.printing.DirectPrintEngine
import com.example.printing.EsclScannerEngine
import com.example.printing.NetworkPrinterDiscovery
import com.example.printing.PrintDocumentFormatter
import com.example.printing.PrintNotificationHelper
import com.example.printing.QueuedPrintItem
import com.example.printing.UsbPrinterEngine
import com.example.shop.PrintStatisticsSummary
import com.example.shop.ShopAnalyticsEngine
import com.example.shop.ShopIncomeSummary
import com.example.shop.ShopReportExporter
import com.example.shop.ShopReportPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class EasyPrintViewModel(application: Application) : AndroidViewModel(application) {

    val repository = EasyPrintRepository(application)
    val wifiBinder = com.example.printing.WifiNetworkBinder(application)
    val protocolEngine = com.example.printing.NetworkProtocolEngine(wifiBinder)
    val wifiDirectEngine = com.example.printing.WifiDirectEngine(application, wifiBinder)
    val networkDiscovery = NetworkPrinterDiscovery(application, viewModelScope, wifiBinder, protocolEngine, wifiDirectEngine)
    val usbEngine = UsbPrinterEngine(application)
    val bluetoothEngine = com.example.printing.BluetoothPrinterEngine(application)
    val diagnosticsEngine = com.example.printing.PrinterDiagnosticsEngine(wifiBinder, protocolEngine, usbEngine, bluetoothEngine)
    val esclScannerEngine = EsclScannerEngine(application, wifiBinder)
    val printEngine = DirectPrintEngine(
        context = application,
        repository = repository,
        usbEngine = usbEngine,
        scope = viewModelScope,
        wifiBinder = wifiBinder,
        protocolEngine = protocolEngine,
        bluetoothEngine = bluetoothEngine,
        notificationsEnabledProvider = { settings.value.notificationsEnabled }
    )

    private val _connectedPrinterId = MutableStateFlow<String?>(null)
    val connectedPrinterId: StateFlow<String?> = _connectedPrinterId.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _pendingDirectPrintFile = MutableStateFlow<File?>(null)
    val pendingDirectPrintFile: StateFlow<File?> = _pendingDirectPrintFile.asStateFlow()

    private val _currentFolder = MutableStateFlow(repository.workspaceRoot)
    val currentFolder: StateFlow<File> = _currentFolder.asStateFlow()

    private val _folderFiles = MutableStateFlow<List<LocalFileItem>>(emptyList())
    val folderFiles: StateFlow<List<LocalFileItem>> = _folderFiles.asStateFlow()

    private val _storageUsage = MutableStateFlow(0L to 0L)
    val storageUsage: StateFlow<Pair<Long, Long>> = _storageUsage.asStateFlow()

    val settings: StateFlow<AppSettings> = repository.settings.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings(themePreset = repository.settingsStore.getCachedThemeSync())
    )

    val printJobs: StateFlow<List<PrintJobEntity>> = repository.printJobs.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val autoPrintOrders: StateFlow<List<AutoPrintOrderEntity>> = repository.autoPrintOrders.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val shopTransactions: StateFlow<List<ShopTransactionEntity>> = repository.shopTransactions.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val customerRecords: StateFlow<List<CustomerRecordEntity>> = repository.customerRecords.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val todayIncomeSummary: StateFlow<ShopIncomeSummary> = combine(
        shopTransactions,
        autoPrintOrders
    ) { txList, orderList ->
        ShopAnalyticsEngine.computeIncomeSummary(txList, orderList, ShopReportPeriod.TODAY)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ShopIncomeSummary(ShopReportPeriod.TODAY)
    )

    val printStatistics: StateFlow<PrintStatisticsSummary> = printJobs
        .map { jobs -> ShopAnalyticsEngine.computePrintStatistics(jobs) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            PrintStatisticsSummary()
        )

    val autoPrintQueueManager = AutoPrintQueueManager(
        context = application,
        scope = viewModelScope,
        executeSinglePrint = { printer, file, docName, mime, opts, _ ->
            // Wait if another print job is currently active
            livePrintState.first { st ->
                st.phase !in listOf(
                    PrintPhase.PREPARING,
                    PrintPhase.CONNECTING,
                    PrintPhase.TRANSMITTING,
                    PrintPhase.PRINTING_ON_DEVICE
                )
            }
            val started = printEngine.startPrintJob(
                printer = printer,
                file = file,
                documentName = docName,
                mimeType = mime,
                options = opts,
                timeoutSeconds = settings.value.wifiIppTimeoutSeconds
            )
            if (!started) {
                PrintPhase.FAILED
            } else {
                // Wait for terminal phase of this job
                val terminal = livePrintState.first { st ->
                    st.documentName == docName && st.phase in listOf(
                        PrintPhase.COMPLETED,
                        PrintPhase.SENT_TO_PRINTER,
                        PrintPhase.FAILED,
                        PrintPhase.CANCELLED
                    )
                }
                terminal.phase
            }
        }
    )

    val queuedDocuments: StateFlow<List<QueuedPrintItem>> = autoPrintQueueManager.queueItems
    val isPrintQueuePaused: StateFlow<Boolean> = autoPrintQueueManager.isPaused

    private val _activeAutoPrintOrderId = MutableStateFlow<Long?>(null)
    private var lastNotifiedSignature: String = ""

    val autoPrintServer = AutoPrintLocalServer(
        context = application,
        repository = repository,
        settingsProvider = { settings.value },
        scope = viewModelScope,
        onOrderReceived = { order ->
            showMessage("New Auto Print order ${order.orderCode} (${order.originalFileName}) — Pay at Counter ₹${order.totalPrice.toInt()}")
        },
        onTokenPersisted = { token ->
            viewModelScope.launch {
                repository.updateSettings { it.copy(autoPrintPermanentToken = token) }
            }
        }
    )

    val autoPrintServerState: StateFlow<AutoPrintLocalServer.ServerState> = autoPrintServer.state

    val livePrintState: StateFlow<LivePrintState> = printEngine.livePrintState
    val wifiDirectState: StateFlow<com.example.printing.WifiDirectEngine.WifiDirectState> = wifiDirectEngine.state
    val isDiscoveringPrinters: StateFlow<Boolean> = combine(
        networkDiscovery.isScanning,
        bluetoothEngine.isScanning
    ) { netScan, btScan -> netScan || btScan }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val discoveredScanners: StateFlow<List<DiscoveredScanner>> = networkDiscovery.discoveredScanners

    /**
     * Unified real printer list combining live Wi-Fi / Wi-Fi Direct / WSD printers,
     * live USB OTG printers, live Bluetooth Classic/BLE printers, and locally saved printers.
     */
    private val liveDiscoveredPrinters = combine(
        networkDiscovery.discoveredPrinters,
        usbEngine.usbPrinters,
        bluetoothEngine.bluetoothPrinters
    ) { wifiList, usbList, btList ->
        Triple(wifiList, usbList, btList)
    }

    val allPrinters: StateFlow<List<DiscoveredPrinter>> = combine(
        liveDiscoveredPrinters,
        repository.savedPrinters,
        _connectedPrinterId,
        settings
    ) { (wifiList, usbList, btList), savedList, connectedId, appSettings ->
        val merged = LinkedHashMap<String, DiscoveredPrinter>()

        savedList.forEach { saved ->
            merged[saved.id] = saved.copy(
                isSaved = true,
                isDefault = saved.isDefault || saved.id == appSettings.defaultPrinterId,
                status = if (saved.id == connectedId) PrinterStatus.CONNECTED else PrinterStatus.DISCONNECTED
            )
        }

        (wifiList + usbList + btList).forEach { live ->
            val existing = merged[live.id]
            merged[live.id] = live.copy(
                isSaved = existing?.isSaved ?: false,
                isDefault = existing?.isDefault ?: (live.id == appSettings.defaultPrinterId),
                status = if (live.id == connectedId) PrinterStatus.CONNECTED else live.status
            )
        }

        merged.values.sortedWith(
            compareByDescending<DiscoveredPrinter> { it.status == PrinterStatus.CONNECTED }
                .thenByDescending { it.isDefault }
                .thenByDescending { it.isHpPrinter }
                .thenByDescending { it.status == PrinterStatus.AVAILABLE }
                .thenBy { it.name.lowercase() }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activePrinter: StateFlow<DiscoveredPrinter?> = combine(allPrinters, _connectedPrinterId) { list, connId ->
        list.firstOrNull { it.id == connId }
            ?: list.firstOrNull { it.isDefault && it.status != PrinterStatus.OFFLINE }
            ?: list.firstOrNull { it.status == PrinterStatus.AVAILABLE }
            ?: list.firstOrNull { it.isDefault }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    init {
        usbEngine.register()
        bluetoothEngine.register()
        refreshFiles()
        refreshStorageUsage()
        viewModelScope.launch {
            val s = repository.settings.first()
            if (s.autoDiscoverOnLaunch) {
                refreshPrinters()
            }
        }
        // Sync live print engine progress/completion back to Auto Print orders, Shop Income & local notifications
        viewModelScope.launch {
            livePrintState.collect { printState ->
                // Trigger local Android print notifications on terminal completion/failure (when enabled)
                if (settings.value.notificationsEnabled && printState.documentName.isNotBlank()) {
                    val sig = "${printState.jobId}|${printState.phase}|${printState.documentName}"
                    if (sig != lastNotifiedSignature) {
                        when (printState.phase) {
                            PrintPhase.COMPLETED, PrintPhase.SENT_TO_PRINTER -> {
                                lastNotifiedSignature = sig
                                PrintNotificationHelper.notifyPrintStatus(
                                    context = getApplication(),
                                    notificationId = (3000 + (printState.jobId % 500)).toInt(),
                                    title = "Printing Completed",
                                    body = "${printState.documentName} (${printState.totalPages} pg) printed on ${printState.printer?.name ?: "printer"}"
                                )
                            }
                            PrintPhase.FAILED -> {
                                lastNotifiedSignature = sig
                                PrintNotificationHelper.notifyPrintStatus(
                                    context = getApplication(),
                                    notificationId = (3500 + (printState.jobId % 500)).toInt(),
                                    title = "Printing Failed",
                                    body = "${printState.documentName}: ${printState.errorReason ?: printState.statusMessage}"
                                )
                            }
                            else -> Unit
                        }
                    }
                }

                val orderId = _activeAutoPrintOrderId.value ?: return@collect
                val existing = repository.getAutoPrintOrderById(orderId) ?: return@collect
                when (printState.phase) {
                    PrintPhase.PREPARING, PrintPhase.CONNECTING, PrintPhase.TRANSMITTING, PrintPhase.PRINTING_ON_DEVICE -> {
                        val pctSuffix = printState.progressPercent?.let { " ($it%)" } ?: ""
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "PRINTING",
                            detail = "${printState.statusMessage}$pctSuffix",
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath
                        )
                    }
                    PrintPhase.SENT_TO_PRINTER,
                    PrintPhase.COMPLETED -> {
                        val now = System.currentTimeMillis()
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "COMPLETED",
                            detail = printState.statusMessage.ifBlank {
                                if (printState.phase == PrintPhase.COMPLETED) "Physical printing completed"
                                else "100% transmitted to ${printState.printer?.name ?: "printer"}"
                            },
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath,
                            completedAtMs = now
                        )
                        // Automatically record confirmed counter order income into Daily Shop Ledger (deduplicated by orderCode)
                        if (existing.totalPrice > 0.0) {
                            val isColor = existing.colorMode.equals("COLOR", ignoreCase = true)
                            repository.insertShopTransaction(
                                ShopTransactionEntity(
                                    type = "INCOME",
                                    category = when (existing.printType.uppercase()) {
                                        "PASSPORT_PHOTO" -> "PASSPORT"
                                        else -> if (isColor) "COLOR_PRINT" else "BW_PRINT"
                                    },
                                    colorMode = if (isColor) "COLOR" else "BW",
                                    paymentMethod = if (existing.paymentMethod.contains("UPI", ignoreCase = true)) "UPI" else "CASH",
                                    amount = existing.totalPrice,
                                    customerName = existing.customerName.ifBlank { "Counter Customer" },
                                    notes = "Auto Print ${existing.orderCode} • ${existing.originalFileName}",
                                    pages = existing.pageCount * existing.copies,
                                    linkedOrderCode = existing.orderCode,
                                    createdAtMs = now
                                )
                            )
                        }
                        _activeAutoPrintOrderId.value = null
                    }
                    PrintPhase.FAILED -> {
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "FAILED",
                            detail = printState.errorReason ?: printState.statusMessage,
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath,
                            completedAtMs = System.currentTimeMillis()
                        )
                        _activeAutoPrintOrderId.value = null
                    }
                    PrintPhase.CANCELLED -> {
                        repository.updateAutoPrintOrderState(
                            id = orderId,
                            paymentConfirmed = true,
                            status = "FAILED",
                            detail = "Print cancelled by owner",
                            printerName = printState.printer?.name ?: existing.printerName,
                            processedPdfPath = existing.processedPdfPath,
                            completedAtMs = System.currentTimeMillis()
                        )
                        _activeAutoPrintOrderId.value = null
                    }
                    PrintPhase.IDLE -> {}
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        autoPrintServer.stop()
        networkDiscovery.stopDiscovery()
        bluetoothEngine.unregister()
        usbEngine.unregister()
        wifiBinder.unregister()
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun consumeMessage() {
        _snackbarMessage.value = null
    }

    fun refreshPrinters() {
        usbEngine.scanUsbPrinters()
        networkDiscovery.startDiscovery()
        bluetoothEngine.refreshPairedPrinters()
        if (bluetoothEngine.hasScanPermission() && bluetoothEngine.isBluetoothEnabled()) {
            bluetoothEngine.startDiscovery()
        }
    }

    fun startBluetoothDiscovery() {
        if (!bluetoothEngine.isBluetoothEnabled()) {
            showMessage("Turn ON Bluetooth in Android Settings to scan Bluetooth printers.")
            return
        }
        if (!bluetoothEngine.hasScanPermission()) {
            showMessage("Grant 'Nearby devices' Bluetooth permission to scan Bluetooth printers.")
            return
        }
        bluetoothEngine.refreshPairedPrinters()
        bluetoothEngine.startDiscovery()
        showMessage("Scanning paired & nearby Bluetooth (SPP & BLE) printers...")
    }

    fun stopDiscovery() {
        networkDiscovery.stopDiscovery()
        bluetoothEngine.stopDiscovery()
    }

    fun diagnosePrinter(
        printer: DiscoveredPrinter,
        onResult: (com.example.printing.PrinterDiagnosticsEngine.DiagnosticReport) -> Unit
    ) {
        viewModelScope.launch {
            val report = diagnosticsEngine.diagnosePrinter(printer)
            onResult(report)
        }
    }

    fun probeManualIp(ip: String, port: Int? = null, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val res = networkDiscovery.probeManualIp(ip, port)
            res.fold(
                onSuccess = { printer ->
                    repository.savePrinter(printer.copy(isSaved = true))
                    _connectedPrinterId.value = printer.id
                    showMessage("Connected to ${printer.name} (${printer.ipAddress})")
                    onDone(true)
                },
                onFailure = { err ->
                    showMessage(err.message ?: "No printer found at $ip")
                    onDone(false)
                }
            )
        }
    }

    fun connectPrinter(printer: DiscoveredPrinter) {
        viewModelScope.launch {
            when (printer.connectionType) {
                ConnectionType.USB_OTG -> {
                    val res = usbEngine.connect(printer)
                    res.fold(
                        onSuccess = { msg ->
                            _connectedPrinterId.value = printer.id
                            repository.savePrinter(printer.copy(isSaved = true))
                            showMessage(msg)
                        },
                        onFailure = { err ->
                            showMessage(err.message ?: "Unable to connect USB printer")
                        }
                    )
                }

                ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> {
                    val res = bluetoothEngine.connect(printer)
                    res.fold(
                        onSuccess = { msg ->
                            _connectedPrinterId.value = printer.id
                            repository.savePrinter(printer.copy(isSaved = true))
                            showMessage(msg)
                        },
                        onFailure = { err ->
                            showMessage(err.message ?: "Unable to connect Bluetooth printer")
                        }
                    )
                }

                else -> {
                    // Verify real reachability over Wi-Fi-bound IPP/IPPS, Raw 9100, LPR 515, or WSD (auto-probe all ports!)
                    val probeResult = if (printer.ipAddress.isNotBlank()) {
                        networkDiscovery.probeManualIp(printer.ipAddress, customPort = null)
                    } else {
                        Result.failure(IllegalStateException("Missing printer IP address"))
                    }
                    probeResult.fold(
                        onSuccess = { verified ->
                            _connectedPrinterId.value = verified.id
                            repository.savePrinter(verified.copy(isSaved = true, isDefault = printer.isDefault))
                            showMessage("Connected directly to ${verified.name} (${verified.protocol.label})")
                        },
                        onFailure = { err ->
                            showMessage(err.message ?: "Printer unreachable on local Wi-Fi")
                        }
                    )
                }
            }
        }
    }

    fun disconnectPrinter(printer: DiscoveredPrinter) {
        when (printer.connectionType) {
            ConnectionType.USB_OTG -> usbEngine.disconnect()
            ConnectionType.BLUETOOTH_SPP, ConnectionType.BLUETOOTH_BLE -> bluetoothEngine.disconnect()
            else -> {}
        }
        if (_connectedPrinterId.value == printer.id) {
            _connectedPrinterId.value = null
        }
        showMessage("Disconnected from ${printer.name}")
    }

    fun setDefaultPrinter(printer: DiscoveredPrinter) {
        viewModelScope.launch {
            repository.savePrinter(printer.copy(isSaved = true, isDefault = true))
            repository.setDefaultPrinter(printer.id)
            showMessage("${printer.name} set as default printer")
        }
    }

    fun removeSavedPrinter(printer: DiscoveredPrinter) {
        viewModelScope.launch {
            if (_connectedPrinterId.value == printer.id) _connectedPrinterId.value = null
            repository.removeSavedPrinter(printer.id)
            showMessage("Removed ${printer.name}")
        }
    }

    fun printTestPage(printer: DiscoveredPrinter, onNavigateLivePrint: () -> Unit) {
        viewModelScope.launch {
            val testFile = withContext(Dispatchers.IO) {
                PrintDocumentFormatter.generatePrinterTestPage(getApplication(), printer)
            }
            printEngine.startPrintJob(
                printer = printer,
                file = testFile,
                documentName = "EasyPrint_Test_Page.pdf",
                mimeType = "application/pdf",
                options = PrintJobOptions(),
                timeoutSeconds = settings.value.wifiIppTimeoutSeconds
            )
            onNavigateLivePrint()
        }
    }

    fun startDirectPrint(
        printer: DiscoveredPrinter,
        file: File,
        documentName: String = file.name,
        mimeType: String = repository.guessMimeType(file.name),
        options: PrintJobOptions,
        onNavigateLivePrint: () -> Unit
    ) {
        val started = printEngine.startPrintJob(
            printer = printer,
            file = file,
            documentName = documentName,
            mimeType = mimeType,
            options = options,
            timeoutSeconds = settings.value.wifiIppTimeoutSeconds
        )
        if (started) {
            onNavigateLivePrint()
        } else {
            showMessage("Print job is already in progress — duplicate submission prevented.")
            onNavigateLivePrint()
        }
    }

    fun queueFileForDirectPrint(file: File) {
        _pendingDirectPrintFile.value = file
    }

    fun consumePendingDirectPrintFile(): File? {
        val f = _pendingDirectPrintFile.value
        _pendingDirectPrintFile.value = null
        return f
    }

    fun handleIncomingShareUri(uri: Uri, onAutoPrintStarted: () -> Unit, onReadyForDirectPrint: () -> Unit) {
        viewModelScope.launch {
            val imported = repository.importUriToWorkspace(uri, "Documents", "shared_doc")
            imported.onSuccess { file ->
                val currentSettings = settings.value
                val defaultPrinter = activePrinter.value
                if (currentSettings.autoPrintEnabled && defaultPrinter != null) {
                    val opts = PrintJobOptions(
                        copies = currentSettings.defaultCopies,
                        paperSize = currentSettings.defaultPaperSize,
                        quality = currentSettings.defaultQuality,
                        colorMode = currentSettings.defaultColorMode
                    )
                    startDirectPrint(defaultPrinter, file, file.name, repository.guessMimeType(file.name), opts, onAutoPrintStarted)
                } else {
                    _pendingDirectPrintFile.value = file
                    onReadyForDirectPrint()
                }
                refreshFiles()
            }.onFailure {
                showMessage("Unable to open shared file: ${it.message}")
            }
        }
    }

    fun reprintHistoryJob(job: PrintJobEntity, onNavigateLivePrint: () -> Unit) {
        val file = File(job.filePath)
        if (!file.exists()) {
            showMessage("Original file no longer exists on device.")
            return
        }
        val targetPrinter = allPrinters.value.firstOrNull { it.id == job.printerId } ?: activePrinter.value
        if (targetPrinter == null) {
            showMessage("Connect or select a printer first to reprint.")
            return
        }
        val opts = PrintJobOptions(
            copies = job.copies.coerceIn(1, 99),
            paperSize = settings.value.defaultPaperSize,
            quality = settings.value.defaultQuality,
            colorMode = settings.value.defaultColorMode,
            orientation = settings.value.defaultOrientation
        )
        startDirectPrint(targetPrinter, file, job.documentName, job.mimeType, opts, onNavigateLivePrint)
    }

    fun deleteHistoryJob(id: Long) {
        viewModelScope.launch { repository.deletePrintJob(id) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearPrintHistory()
            showMessage("Print history cleared")
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { repository.updateSettings(transform) }
    }

    fun selectTheme(preset: AppThemePreset) {
        if (settings.value.themePreset == preset) return
        viewModelScope.launch {
            repository.updateSettings { it.copy(themePreset = preset) }
            showMessage("${preset.displayName} applied")
        }
    }

    fun openFolder(folder: File) {
        _currentFolder.value = folder
        refreshFiles()
    }

    fun navigateUpFolder(): Boolean {
        val current = _currentFolder.value
        val root = repository.workspaceRoot
        if (current.absolutePath == root.absolutePath) return false
        val parent = current.parentFile ?: root
        _currentFolder.value = if (parent.absolutePath.startsWith(root.absolutePath)) parent else root
        refreshFiles()
        return true
    }

    fun refreshFiles() {
        viewModelScope.launch {
            _folderFiles.value = repository.listFilesIn(_currentFolder.value)
            refreshStorageUsage()
        }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            repository.createFolder(_currentFolder.value, name).fold(
                onSuccess = {
                    showMessage("Created folder '${it.name}'")
                    refreshFiles()
                },
                onFailure = { showMessage(it.message ?: "Could not create folder") }
            )
        }
    }

    fun renameFile(file: File, newName: String) {
        viewModelScope.launch {
            repository.renameFile(file, newName).fold(
                onSuccess = {
                    showMessage("Renamed to '${it.name}'")
                    refreshFiles()
                },
                onFailure = { showMessage(it.message ?: "Rename failed") }
            )
        }
    }

    fun deleteFile(file: File) {
        viewModelScope.launch {
            if (repository.deleteFile(file)) {
                showMessage("Deleted '${file.name}'")
                refreshFiles()
            } else {
                showMessage("Could not delete '${file.name}'")
            }
        }
    }

    fun importFileToCurrentFolder(uri: Uri) {
        viewModelScope.launch {
            val relPath = _currentFolder.value.relativeTo(repository.workspaceRoot).path.ifBlank { "Documents" }
            repository.importUriToWorkspace(uri, relPath, "import").fold(
                onSuccess = {
                    showMessage("Saved '${it.name}' to EasyPrint/$relPath")
                    refreshFiles()
                },
                onFailure = { showMessage("Import failed: ${it.message}") }
            )
        }
    }

    fun shareFile(file: File) {
        runCatching {
            val app = getApplication<Application>()
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = repository.guessMimeType(file.name)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(Intent.createChooser(intent, "Share ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            showMessage("Share error: ${it.message}")
        }
    }

    fun refreshStorageUsage() {
        viewModelScope.launch {
            _storageUsage.value = repository.computeStorageUsageBytes()
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val freed = repository.clearAppCache()
            refreshStorageUsage()
            showMessage("Cleared ${formatBytes(freed)} temporary cache")
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format("%.2f MB", mb)
    }

    // ==================== AUTO PRINT FEATURE METHODS ====================

    fun saveAutoPrintShopName(rawName: String, onSaved: () -> Unit = {}) {
        val clean = rawName.trim().replace(Regex("[\\r\\n\\u0000]"), "")
        if (clean.isBlank()) {
            showMessage("Please enter your shop name to continue.")
            return
        }
        viewModelScope.launch {
            repository.updateSettings { it.copy(autoPrintShopName = clean) }
            val synced = repository.settings.first { it.autoPrintShopName.trim() == clean }
            // Preserve permanent QR token if one already exists; create one on first-ever setup
            autoPrintServer.start(
                regenerateToken = synced.autoPrintPermanentToken.isBlank(),
                shopNameOverride = clean,
                permanentTokenOverride = synced.autoPrintPermanentToken
            )
            showMessage("Shop '$clean' saved — Permanent Auto Print QR is ready!")
            onSaved()
        }
    }

    fun startAutoPrintServer(regenerateToken: Boolean = false) {
        viewModelScope.launch {
            val current = repository.settings.first()
            autoPrintServer.start(
                regenerateToken = regenerateToken,
                shopNameOverride = current.autoPrintShopName,
                permanentTokenOverride = current.autoPrintPermanentToken
            )
        }
    }

    fun resetAutoPrintPermanentQr() {
        viewModelScope.launch {
            val current = repository.settings.first()
            autoPrintServer.start(
                regenerateToken = true,
                shopNameOverride = current.autoPrintShopName
            )
            showMessage("Permanent QR code rotated — old printed QR posters are now revoked.")
        }
    }

    fun stopAutoPrintServer() {
        autoPrintServer.stop()
        showMessage("Auto Print local server stopped")
    }

    fun refreshAutoPrintServerIp() {
        autoPrintServer.refreshNetworkIp()
        val st = autoPrintServer.state.value
        if (st.isRunning && st.ipAddress.isNotBlank() && st.ipAddress != "127.0.0.1") {
            showMessage("Wi-Fi IP refreshed: ${st.ipAddress}:${st.port} (permanent QR token kept)")
        } else {
            showMessage("Connect Wi-Fi or turn on Hotspot so customers can reach Auto Print")
        }
    }

    fun selectAutoPrintPrinter(printerId: String) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(autoPrintPreferredPrinterId = printerId) }
        }
    }

    fun resolveAutoPrintTargetPrinter(overridePrinter: DiscoveredPrinter? = null): DiscoveredPrinter? {
        if (overridePrinter != null) return overridePrinter
        val printers = allPrinters.value
        val prefId = settings.value.autoPrintPreferredPrinterId
        return printers.firstOrNull { it.id == prefId }
            ?: activePrinter.value
            ?: printers.firstOrNull { it.status == PrinterStatus.CONNECTED }
            ?: printers.firstOrNull { it.status == PrinterStatus.AVAILABLE }
            ?: printers.firstOrNull()
    }

    fun printAutoPrintQrPoster(
        targetPrinter: DiscoveredPrinter?,
        onNavigateLivePrint: () -> Unit
    ) {
        val printer = resolveAutoPrintTargetPrinter(targetPrinter)
        if (printer == null) {
            showMessage("Connect or select a printer first to print your Permanent QR Poster.")
            return
        }
        val state = autoPrintServer.state.value
        val shopName = settings.value.autoPrintShopName.trim()
        if (!state.isRunning || state.qrUrl.isBlank()) {
            showMessage("Start the Auto Print server first to generate the QR Poster.")
            return
        }
        viewModelScope.launch {
            val outFile = File(repository.autoPrintOrdersDir, "AutoPrint_QR_Poster_${System.currentTimeMillis() % 10000}.pdf")
            val result = AutoPrintDocumentProcessor.generateQrPosterPdf(shopName, state.qrUrl, outFile)
            result.fold(
                onSuccess = { posterPdf ->
                    startDirectPrint(
                        printer = printer,
                        file = posterPdf,
                        documentName = "${shopName}_AutoPrint_QR_Poster.pdf",
                        mimeType = "application/pdf",
                        options = PrintJobOptions(paperSize = PaperSize.A4, copies = 1),
                        onNavigateLivePrint = onNavigateLivePrint
                    )
                },
                onFailure = { err ->
                    showMessage("Could not generate QR Poster: ${err.message}")
                }
            )
        }
    }

    fun confirmCounterPaymentAndPrintUsb(
        order: AutoPrintOrderEntity,
        onNavigateLivePrint: () -> Unit
    ) = confirmCounterPaymentAndPrint(order, null, onNavigateLivePrint)

    fun confirmCounterPaymentAndPrint(
        order: AutoPrintOrderEntity,
        selectedPrinter: DiscoveredPrinter? = null,
        onNavigateLivePrint: () -> Unit
    ) {
        viewModelScope.launch {
            // Also scan USB so freshly plugged OTG printers are picked up immediately
            val usbList = usbEngine.scanUsbPrinters()
            val targetPrinter = resolveAutoPrintTargetPrinter(selectedPrinter) ?: usbList.firstOrNull()

            if (targetPrinter == null) {
                repository.updateAutoPrintOrderState(
                    id = order.id,
                    paymentConfirmed = true,
                    status = "QUEUED_USB",
                    detail = "Counter payment confirmed — connect a USB, Wi-Fi, or Bluetooth printer and tap Print Now"
                )
                showMessage("Payment confirmed! Connect any printer (USB, Wi-Fi, or Bluetooth) to print ${order.orderCode}.")
                return@launch
            }

            if (targetPrinter.connectionType == ConnectionType.USB_OTG && !usbEngine.hasPermission(targetPrinter)) {
                usbEngine.requestUsbPermission(targetPrinter)
                repository.updateAutoPrintOrderState(
                    id = order.id,
                    paymentConfirmed = true,
                    status = "QUEUED_USB",
                    detail = "Approve Android USB Host permission dialog, then tap Print Now"
                )
                showMessage("Approve the Android USB permission dialog for ${targetPrinter.name}, then tap Print Now.")
                return@launch
            }

            repository.updateAutoPrintOrderState(
                id = order.id,
                paymentConfirmed = true,
                status = "QUEUED_USB",
                detail = "Preparing ${order.printType} document for ${targetPrinter.name} (${targetPrinter.connectionType.label})...",
                printerName = targetPrinter.name
            )

            val processedResult = AutoPrintDocumentProcessor.buildPrintReadyPdf(
                order = order,
                outputDir = repository.autoPrintOrdersDir
            )
            processedResult.fold(
                onSuccess = { pdfFile ->
                    repository.updateAutoPrintOrderState(
                        id = order.id,
                        paymentConfirmed = true,
                        status = "PRINTING",
                        detail = "Sending via ${targetPrinter.connectionType.label} to ${targetPrinter.name}...",
                        printerName = targetPrinter.name,
                        processedPdfPath = pdfFile.absolutePath
                    )
                    _activeAutoPrintOrderId.value = order.id
                    val opts = PrintJobOptions(
                        copies = order.copies.coerceIn(1, 50),
                        paperSize = PaperSize.A4,
                        quality = settings.value.defaultQuality,
                        colorMode = if (order.colorMode.equals("COLOR", ignoreCase = true)) ColorMode.COLOR else ColorMode.GRAYSCALE
                    )
                    val started = printEngine.startPrintJob(
                        printer = targetPrinter,
                        file = pdfFile,
                        documentName = "${order.orderCode}_${order.originalFileName}",
                        mimeType = "application/pdf",
                        options = opts,
                        timeoutSeconds = settings.value.wifiIppTimeoutSeconds
                    )
                    if (!started) {
                        showMessage("Another print job is currently active — wait for it to finish before retrying ${order.orderCode}.")
                    }
                    onNavigateLivePrint()
                },
                onFailure = { err ->
                    repository.updateAutoPrintOrderState(
                        id = order.id,
                        paymentConfirmed = true,
                        status = "FAILED",
                        detail = "Document preparation failed: ${err.message}",
                        printerName = targetPrinter.name,
                        completedAtMs = System.currentTimeMillis()
                    )
                    showMessage("Failed to prepare document: ${err.message}")
                }
            )
        }
    }

    fun rejectAutoPrintOrder(order: AutoPrintOrderEntity) {
        viewModelScope.launch {
            repository.updateAutoPrintOrderState(
                id = order.id,
                paymentConfirmed = order.paymentConfirmed,
                status = "REJECTED",
                detail = "Cancelled at counter by owner",
                printerName = order.printerName,
                processedPdfPath = order.processedPdfPath,
                completedAtMs = System.currentTimeMillis()
            )
            showMessage("Order ${order.orderCode} cancelled")
        }
    }

    fun deleteAutoPrintOrder(order: AutoPrintOrderEntity) {
        viewModelScope.launch {
            repository.deleteAutoPrintOrder(order.id)
        }
    }

    fun clearAutoPrintHistory() {
        viewModelScope.launch {
            repository.clearCompletedAutoPrintOrders()
            showMessage("Cleared completed Auto Print order history")
        }
    }

    // ==================== MULTI-DOC AUTO PRINT QUEUE METHODS ====================

    fun enqueueMultipleDocumentsFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val targetPrinter = activePrinter.value ?: allPrinters.value.firstOrNull()
        if (targetPrinter == null) {
            showMessage("Connect or select a printer first to queue documents.")
            return
        }
        viewModelScope.launch {
            val files = mutableListOf<File>()
            uris.forEach { uri ->
                repository.importUriToWorkspace(uri, "Documents", "queue_doc").onSuccess { files.add(it) }
            }
            if (files.isEmpty()) {
                showMessage("Could not import selected documents.")
                return@launch
            }
            val currentSettings = settings.value
            val opts = PrintJobOptions(
                copies = currentSettings.defaultCopies,
                paperSize = currentSettings.defaultPaperSize,
                quality = currentSettings.defaultQuality,
                colorMode = currentSettings.defaultColorMode,
                orientation = currentSettings.defaultOrientation
            )
            autoPrintQueueManager.enqueueDocuments(
                files = files,
                printer = targetPrinter,
                options = opts,
                mimeResolver = repository::guessMimeType
            ) { addedCount ->
                showMessage("Added $addedCount document(s) to Auto Print Queue (${targetPrinter.name})")
            }
            refreshFiles()
        }
    }

    fun togglePrintQueuePaused() {
        if (isPrintQueuePaused.value) {
            autoPrintQueueManager.resumeQueue()
            showMessage("Print queue resumed")
        } else {
            autoPrintQueueManager.pauseQueue()
            showMessage("Print queue paused — active page finishes safely")
        }
    }

    fun cancelQueuedDocument(itemId: Long) {
        autoPrintQueueManager.cancelItem(itemId)
        showMessage("Removed document from print queue")
    }

    fun retryQueuedDocument(itemId: Long) {
        autoPrintQueueManager.retryItem(itemId)
        showMessage("Re-queued document for printing")
    }

    fun clearFinishedQueueItems() {
        autoPrintQueueManager.clearFinished()
    }

    // ==================== SHOP INCOME, CUSTOMER & REPORT METHODS ====================

    fun addShopTransaction(
        type: String,
        category: String,
        colorMode: String,
        paymentMethod: String,
        amount: Double,
        customerName: String,
        customerPhone: String,
        pages: Int,
        notes: String
    ) {
        if (amount <= 0.0) {
            showMessage("Enter a valid amount greater than 0.")
            return
        }
        viewModelScope.launch {
            repository.insertShopTransaction(
                ShopTransactionEntity(
                    type = type,
                    category = category,
                    colorMode = colorMode,
                    paymentMethod = paymentMethod,
                    amount = amount,
                    customerName = customerName.trim(),
                    customerPhone = customerPhone.trim(),
                    pages = pages.coerceAtLeast(0),
                    notes = notes.trim()
                )
            )
            val label = if (type == "EXPENSE") "Expense" else "Income"
            showMessage("$label ₹${amount.toInt()} saved to Shop Ledger")
        }
    }

    fun deleteShopTransaction(id: Long) {
        viewModelScope.launch {
            repository.deleteShopTransaction(id)
            showMessage("Entry removed from ledger")
        }
    }

    fun saveCustomerRecord(name: String, phone: String, notes: String, existingId: Long = 0L) {
        val clean = name.trim()
        if (clean.isBlank()) {
            showMessage("Customer name is required.")
            return
        }
        viewModelScope.launch {
            if (existingId > 0L) {
                val cur = customerRecords.value.firstOrNull { it.id == existingId }
                repository.upsertCustomerRecord(
                    (cur ?: CustomerRecordEntity(name = clean)).copy(
                        name = clean,
                        phone = phone.trim(),
                        notes = notes.trim(),
                        lastVisitMs = System.currentTimeMillis()
                    )
                )
            } else {
                repository.upsertCustomerRecord(
                    CustomerRecordEntity(
                        name = clean,
                        phone = phone.trim(),
                        notes = notes.trim()
                    )
                )
            }
            showMessage("Customer '$clean' saved")
        }
    }

    fun deleteCustomerRecord(id: Long) {
        viewModelScope.launch {
            repository.deleteCustomerRecord(id)
            showMessage("Customer record removed")
        }
    }

    fun exportShopReportPdf(period: ShopReportPeriod, onExported: (File) -> Unit = {}) {
        viewModelScope.launch {
            val shopName = settings.value.autoPrintShopName.ifBlank { "Easy Print Shop" }
            val txList = shopTransactions.value
            val income = ShopAnalyticsEngine.computeIncomeSummary(txList, autoPrintOrders.value, period)
            val stats = printStatistics.value
            val startMs = ShopAnalyticsEngine.periodStartMillis(period)
            val periodTx = txList.filter { it.createdAtMs >= startMs }
            val outFile = File(
                File(repository.workspaceRoot, "Reports").apply { mkdirs() },
                "ShopReport_${period.name}_${System.currentTimeMillis() % 100000}.pdf"
            )
            ShopReportExporter.exportReportPdf(
                shopName = shopName,
                currencySymbol = settings.value.autoPrintCurrencySymbol,
                income = income,
                printStats = stats,
                transactions = periodTx,
                outputFile = outFile
            ).fold(
                onSuccess = { file ->
                    refreshFiles()
                    showMessage("Exported PDF report: EasyPrint/Reports/${file.name}")
                    onExported(file)
                },
                onFailure = { err ->
                    showMessage("PDF report export failed: ${err.message}")
                }
            )
        }
    }

    fun exportShopReportExcel(period: ShopReportPeriod, onExported: (File) -> Unit = {}) {
        viewModelScope.launch {
            val shopName = settings.value.autoPrintShopName.ifBlank { "Easy Print Shop" }
            val txList = shopTransactions.value
            val income = ShopAnalyticsEngine.computeIncomeSummary(txList, autoPrintOrders.value, period)
            val stats = printStatistics.value
            val startMs = ShopAnalyticsEngine.periodStartMillis(period)
            val periodTx = txList.filter { it.createdAtMs >= startMs }
            val outFile = File(
                File(repository.workspaceRoot, "Reports").apply { mkdirs() },
                "ShopReport_${period.name}_${System.currentTimeMillis() % 100000}.xls"
            )
            ShopReportExporter.exportReportExcel(
                shopName = shopName,
                currencySymbol = settings.value.autoPrintCurrencySymbol,
                income = income,
                printStats = stats,
                transactions = periodTx,
                customers = customerRecords.value,
                outputFile = outFile
            ).fold(
                onSuccess = { file ->
                    refreshFiles()
                    showMessage("Exported Excel workbook: EasyPrint/Reports/${file.name}")
                    onExported(file)
                },
                onFailure = { err ->
                    showMessage("Excel export failed: ${err.message}")
                }
            )
        }
    }

    fun exportLocalShopBackupToUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val tx = repository.getShopTransactionsSnapshot()
                    val customers = repository.getCustomerRecordsSnapshot()
                    val shopName = settings.value.autoPrintShopName.ifBlank { "Easy Print Shop" }
                    val payload = ShopReportExporter.buildBackupJson(shopName, tx, customers)
                    val app = getApplication<Application>()
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: error("Cannot write to selected backup file")
                    tx.size to customers.size
                }
            }
            res.fold(
                onSuccess = { (txCount, custCount) ->
                    showMessage("Local backup saved ($txCount entries, $custCount customers)")
                },
                onFailure = { err ->
                    showMessage("Backup failed: ${err.message}")
                }
            )
        }
    }

    fun restoreLocalShopBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val raw = app.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: error("Cannot read selected backup file")
                    val (txList, custList) = ShopReportExporter.parseBackupJson(raw).getOrThrow()
                    repository.restoreShopBackup(txList, custList)
                }
            }
            res.fold(
                onSuccess = { (txAdded, custAdded) ->
                    showMessage("Backup restored: +$txAdded ledger entries, +$custAdded customers")
                },
                onFailure = { err ->
                    showMessage("Restore failed: ${err.message}")
                }
            )
        }
    }
}
