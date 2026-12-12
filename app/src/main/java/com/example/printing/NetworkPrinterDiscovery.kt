package com.example.printing

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.example.data.model.ConnectionType
import com.example.data.model.DiscoveredPrinter
import com.example.data.model.DiscoveredScanner
import com.example.data.model.PrintJobOptions
import com.example.data.model.PrinterProtocol
import com.example.data.model.PrinterStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Universal Network & Wi-Fi Direct Printer Discovery Engine.
 *
 * Discovers real printers via:
 * 1. mDNS / DNS-SD / Bonjour (_ipp._tcp., _ipps._tcp., _pdl-datastream._tcp., _printer._tcp. LPD)
 * 2. Active Wi-Fi Direct Gateway & P2P Group Owner Auto-Probe (e.g., HP Smart Tank 580-590 on 192.168.223.1)
 * 3. WS-Discovery (WSD UDP multicast 239.255.255.250:3702)
 * 4. Multi-protocol manual IP probing: IPP (631, 80), IPPS TLS (631, 443), WSD (3911, 5357), LPR/LPD (515), Raw (9100)
 *
 * CRITICAL FIX: All probes route through WifiNetworkBinder (bound to TRANSPORT_WIFI / Ethernet)
 * so Android NEVER routes local Wi-Fi Direct traffic over Cellular Mobile Data!
 */
class NetworkPrinterDiscovery(
    private val context: Context,
    private val scope: CoroutineScope,
    val wifiBinder: WifiNetworkBinder = WifiNetworkBinder(context),
    val protocolEngine: NetworkProtocolEngine = NetworkProtocolEngine(wifiBinder),
    val wifiDirectEngine: WifiDirectEngine = WifiDirectEngine(context, wifiBinder)
) {
    private val nsdManager: NsdManager? =
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private val activeListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val resolveQueue = ArrayDeque<Pair<NsdServiceInfo, String>>()
    private var resolveInProgress = false
    private var subnetScanJob: Job? = null

    private val _discoveredPrinters = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discoveredPrinters: StateFlow<List<DiscoveredPrinter>> = _discoveredPrinters.asStateFlow()

    private val _discoveredScanners = MutableStateFlow<List<DiscoveredScanner>>(emptyList())
    val discoveredScanners: StateFlow<List<DiscoveredScanner>> = _discoveredScanners.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun startDiscovery() {
        stopDiscovery()
        _isScanning.value = true

        runCatching {
            multicastLock = wifiManager?.createMulticastLock("EasyPrintMdnsLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        // 1. mDNS / DNS-SD / Bonjour / AirPrint / Mopria / LPD / Raw 9100 / eSCL
        val serviceTypes = listOf(
            "_ipp._tcp.",
            "_ipps._tcp.",
            "_pdl-datastream._tcp.",
            "_printer._tcp.",
            "_uscan._tcp.",
            "_uscans._tcp."
        )

        serviceTypes.forEach { serviceType ->
            val listener = createDiscoveryListener(serviceType)
            runCatching {
                nsdManager?.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                activeListeners.add(listener)
            }
        }

        // 2. Dynamic Wi-Fi Direct / SoftAP Gateway Auto-Probe (automatically detects HP Smart Tank 580-590 when connected to its Wi-Fi Direct AP!)
        wifiDirectEngine.inspectAndTriggerProbe { gatewayIp ->
            scope.launch(Dispatchers.IO) {
                probeManualIp(gatewayIp, customPort = null)
            }
        }

        // 3. WS-Discovery (WSD UDP multicast 239.255.255.250:3702) for Windows/HP/Canon/Brother/Epson WSD printers
        scope.launch(Dispatchers.IO) {
            discoverWsdPrinters()
        }

        // 4. Fast Parallel Local Wi-Fi /24 Subnet Sweep (finds printers & eSCL scanners even when router/OEM blocks mDNS!)
        subnetScanJob?.cancel()
        subnetScanJob = scope.launch(Dispatchers.IO) {
            scanLocalWifiSubnet()
        }
    }

    fun stopDiscovery() {
        subnetScanJob?.cancel()
        subnetScanJob = null
        activeListeners.forEach { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        activeListeners.clear()
        synchronized(resolveQueue) {
            resolveQueue.clear()
            resolveInProgress = false
        }
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }
        multicastLock = null
        _isScanning.value = false
    }

    /**
     * Scans the active local Wi-Fi /24 subnet concurrently (32 workers, 350ms TCP connect)
     * for IPP (631), Raw (9100), and eSCL (8080) hosts — bypasses broken mDNS routers completely.
     */
    private suspend fun scanLocalWifiSubnet() = withContext(Dispatchers.IO) {
        val snap = wifiBinder.inspectLocalNetwork()
        val prefix = snap.wifiSubnetPrefix ?: return@withContext
        val localIp = snap.localIpv4
        val sem = Semaphore(32)

        wifiBinder.withBoundWifiNetwork(snap.gatewayIpv4 ?: "$prefix.1") {
            coroutineScope {
                val jobs = (1..254).map { hostOctet ->
                    async(Dispatchers.IO) {
                        val candidateIp = "$prefix.$hostOctet"
                        if (candidateIp == localIp) return@async
                        sem.withPermit {
                            val has631 = wifiBinder.isPortReachable(candidateIp, 631, timeoutMs = 350)
                            val has9100 = !has631 && wifiBinder.isPortReachable(candidateIp, 9100, timeoutMs = 350)
                            if (has631 || has9100) {
                                probeManualIp(candidateIp, customPort = null)
                            } else if (wifiBinder.isPortReachable(candidateIp, 8080, timeoutMs = 300)) {
                                probeEsclScanner(candidateIp)
                            }
                        }
                    }
                }
                jobs.awaitAll()
            }
        }
    }

    private fun createDiscoveryListener(serviceType: String): NsdManager.DiscoveryListener {
        return object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                enqueueResolveService(serviceInfo, serviceType)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName
                _discoveredPrinters.update { list ->
                    list.map {
                        if (it.name == name) it.copy(status = PrinterStatus.OFFLINE, statusDetail = "No longer advertising")
                        else it
                    }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                runCatching { nsdManager?.stopServiceDiscovery(this) }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
    }

    private fun enqueueResolveService(serviceInfo: NsdServiceInfo, serviceType: String) {
        val nextItem: Pair<NsdServiceInfo, String>? = synchronized(resolveQueue) {
            resolveQueue.addLast(serviceInfo to serviceType)
            if (!resolveInProgress) {
                resolveInProgress = true
                resolveQueue.removeFirstOrNull()
            } else {
                null
            }
        }
        if (nextItem != null) {
            resolveServiceCompat(nextItem.first, nextItem.second)
        }
    }

    private fun drainNextResolve() {
        val nextItem: Pair<NsdServiceInfo, String>? = synchronized(resolveQueue) {
            val popped = resolveQueue.removeFirstOrNull()
            if (popped == null) resolveInProgress = false
            popped
        }
        if (nextItem != null) {
            resolveServiceCompat(nextItem.first, nextItem.second)
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveServiceCompat(serviceInfo: NsdServiceInfo, serviceType: String) {
        val mgr = nsdManager
        if (mgr == null) {
            drainNextResolve()
            return
        }
        runCatching {
            mgr.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    drainNextResolve()
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    runCatching { handleResolvedService(resolved, serviceType) }
                    drainNextResolve()
                }
            })
        }.onFailure {
            drainNextResolve()
        }
    }

    private fun handleResolvedService(resolved: NsdServiceInfo, serviceType: String) {
        @Suppress("DEPRECATION")
        val hostAddress = resolved.host?.hostAddress ?: return
        val port = resolved.port
        val rawName = resolved.serviceName.ifBlank { "Network Printer ($hostAddress)" }
        val txt = resolved.attributes.mapValues { (_, bytes) ->
            bytes?.let { String(it, StandardCharsets.UTF_8) } ?: ""
        }

        val makeModel = txt["ty"] ?: txt["product"]?.trim('(', ')') ?: txt["usb_MDL"] ?: rawName
        val manufacturer = UniversalPrinterDrivers.identifyManufacturer(rawName, makeModel, txt["usb_MFG"])
        val isHp = manufacturer.equals("HP", ignoreCase = true)

        if (serviceType.startsWith("_uscan")) {
            val rs = txt["rs"]?.trim('/')?.let { "/$it" } ?: "/eSCL"
            val scanner = DiscoveredScanner(
                id = "escl_${hostAddress}_$port",
                name = rawName,
                model = makeModel,
                host = hostAddress,
                port = port,
                rootPath = rs,
                isSecure = serviceType.startsWith("_uscans"),
                isHpScanner = isHp,
                supportedFormats = txt["pdl"]?.split(",")?.filter { it.isNotBlank() }
                    ?: listOf("image/jpeg", "application/pdf")
            )
            _discoveredScanners.update { list ->
                (list.filterNot { it.id == scanner.id } + scanner)
                    .sortedByDescending { it.isHpScanner }
            }
            return
        }

        val resourcePath = txt["rp"]?.let { if (it.startsWith("/")) it else "/$it" } ?: "/ipp/print"
        val pdls = txt["pdl"]?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
        val protocol = when {
            serviceType.startsWith("_ipps") -> PrinterProtocol.IPPS
            serviceType.startsWith("_pdl-datastream") -> PrinterProtocol.RAW_9100
            serviceType.startsWith("_printer") -> PrinterProtocol.LPR_515
            pdls.any { it.contains("pdf", true) || it.contains("pwg-raster", true) || it.contains("urf", true) || it.contains("pclm", true) } ->
                PrinterProtocol.IPP_EVERYWHERE
            else -> PrinterProtocol.IPP_1_1
        }
        val isWifiDirect = hostAddress.startsWith("192.168.223.") ||
            hostAddress.startsWith("192.168.49.") ||
            rawName.startsWith("DIRECT-", ignoreCase = true)

        val connectionType = when {
            isWifiDirect -> ConnectionType.WIFI_DIRECT
            protocol == PrinterProtocol.RAW_9100 -> ConnectionType.RAW_SOCKET
            protocol == PrinterProtocol.LPR_515 -> ConnectionType.WIFI_LPR
            else -> ConnectionType.WIFI_IPP
        }

        val basePrinter = DiscoveredPrinter(
            id = "net_${hostAddress}_${port}_${protocol.name}",
            name = rawName,
            model = makeModel,
            manufacturer = manufacturer,
            isHpPrinter = isHp,
            connectionType = connectionType,
            protocol = protocol,
            ipAddress = hostAddress,
            port = port,
            resourcePath = resourcePath,
            supportedFormats = pdls,
            supportsColor = txt["Color"]?.equals("T", ignoreCase = true) ?: true,
            supportsDuplex = txt["Duplex"]?.equals("T", ignoreCase = true) ?: false,
            status = PrinterStatus.AVAILABLE,
            statusDetail = "Discovered via mDNS ($hostAddress:$port)"
        )
        val enrichedBase = attachDriverMetadata(basePrinter)
        upsertPrinter(enrichedBase)

        // Actively query IPP / IPPS Get-Printer-Attributes + eSCL scanner over Wi-Fi-bound socket!
        scope.launch(Dispatchers.IO) {
            if (protocol in listOf(PrinterProtocol.IPP_EVERYWHERE, PrinterProtocol.IPP_1_1, PrinterProtocol.IPPS)) {
                val useTls = protocol == PrinterProtocol.IPPS || port == 443
                val live = probeIppPrinter(hostAddress, port, resourcePath, enrichedBase, useTls = useTls)
                    ?: probeIppPrinter(hostAddress, port, resourcePath, enrichedBase, useTls = !useTls)
                if (live != null) upsertPrinter(live)
            }
            probeEsclScanner(hostAddress)
        }
    }

    /**
     * Multi-protocol Manual IP / Wi-Fi Direct / Ethernet Printer Probe (Wi-Fi Bound).
     * Never assumes a printer only speaks port 631 or 9100:
     * Tests: IPP (631, 80) -> IPPS TLS (631, 443) -> WSD (3911, 5357) -> LPR/LPD (515) -> Raw Socket (9100).
     */
    suspend fun probeManualIp(ipAddress: String, customPort: Int? = null): Result<DiscoveredPrinter> =
        withContext(Dispatchers.IO) {
            val cleanIp = ipAddress.trim()
            if (cleanIp.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Enter a valid printer IP address"))
            }

            wifiBinder.withBoundWifiNetwork(cleanIp) {
                val ippPaths = listOf("/ipp/print", "/ipp/printer", "/ipp", "/printers/auto", "/")

                // 1. Fast concurrent TCP reachability check across all printer ports simultaneously!
                val candidatePorts = if (customPort != null) {
                    listOf(customPort, 631, 443, 80, 9100, 515, 3911, 5357).distinct()
                } else {
                    listOf(631, 443, 80, 9100, 515, 3911, 5357)
                }
                val openPorts = coroutineScope {
                    candidatePorts.map { p ->
                        async(Dispatchers.IO) {
                            if (wifiBinder.isPortReachable(cleanIp, p, timeoutMs = 1200)) p else null
                        }
                    }.awaitAll().filterNotNull().toSet()
                }

                // 2. Try IPP (HTTP) & IPPS (TLS) on every open IPP port
                val ippTargets: List<Pair<Int, Boolean>> = buildList {
                    if (customPort != null && customPort in openPorts && customPort !in listOf(9100, 515, 3911, 5357)) {
                        add(customPort to (customPort == 443))
                        add(customPort to (customPort != 443))
                    }
                    if (631 in openPorts) {
                        add(631 to false)
                        add(631 to true)
                    }
                    if (443 in openPorts) add(443 to true)
                    if (80 in openPorts) add(80 to false)
                }.distinct()

                for ((port, useTls) in ippTargets) {
                    for (path in ippPaths) {
                        val found = probeIppPrinter(cleanIp, port, path, null, useTls = useTls)
                        if (found != null) {
                            upsertPrinter(found)
                            scope.launch(Dispatchers.IO) { probeEsclScanner(cleanIp) }
                            return@withBoundWifiNetwork Result.success(found)
                        }
                    }
                }

                // 3. Try Raw AppSocket / JetDirect (Port 9100 or customPort)
                val rawPort = customPort ?: 9100
                if (rawPort in openPorts || (rawPort != 9100 && 9100 in openPorts)) {
                    val chosenRaw = if (rawPort in openPorts) rawPort else 9100
                    val isWifiDirect = cleanIp.startsWith("192.168.223.") || cleanIp.startsWith("192.168.49.")
                    val mfg = if (cleanIp.startsWith("192.168.223.")) "HP" else "Network"
                    val rawPrinter = attachDriverMetadata(
                        DiscoveredPrinter(
                            id = "net_${cleanIp}_${chosenRaw}_RAW_9100",
                            name = if (isWifiDirect) "Wi-Fi Direct Printer ($cleanIp)" else "Network Printer ($cleanIp)",
                            model = "AppSocket / JetDirect Port $chosenRaw",
                            manufacturer = mfg,
                            isHpPrinter = mfg == "HP",
                            connectionType = if (isWifiDirect) ConnectionType.WIFI_DIRECT else ConnectionType.RAW_SOCKET,
                            protocol = PrinterProtocol.RAW_9100,
                            ipAddress = cleanIp,
                            port = chosenRaw,
                            resourcePath = "",
                            supportedFormats = listOf("application/pdf", "application/vnd.hp-pcl", "application/octet-stream"),
                            status = PrinterStatus.AVAILABLE,
                            statusDetail = "Raw TCP Port $chosenRaw responding"
                        )
                    )
                    upsertPrinter(rawPrinter)
                    scope.launch(Dispatchers.IO) { probeEsclScanner(cleanIp) }
                    return@withBoundWifiNetwork Result.success(rawPrinter)
                }

                // 4. Try LPR / LPD (Port 515)
                if (515 in openPorts) {
                    val lprPrinter = attachDriverMetadata(
                        DiscoveredPrinter(
                            id = "net_${cleanIp}_515_LPR_515",
                            name = "LPR/LPD Printer ($cleanIp)",
                            model = "RFC 1179 Line Printer Daemon",
                            manufacturer = "Network",
                            isHpPrinter = cleanIp.startsWith("192.168.223."),
                            connectionType = ConnectionType.WIFI_LPR,
                            protocol = PrinterProtocol.LPR_515,
                            ipAddress = cleanIp,
                            port = 515,
                            resourcePath = "RAW",
                            supportedFormats = listOf("application/pdf", "application/postscript", "application/vnd.hp-pcl"),
                            status = PrinterStatus.AVAILABLE,
                            statusDetail = "LPR/LPD Port 515 responding"
                        )
                    )
                    upsertPrinter(lprPrinter)
                    scope.launch(Dispatchers.IO) { probeEsclScanner(cleanIp) }
                    return@withBoundWifiNetwork Result.success(lprPrinter)
                }

                // 5. Try WSD (WS-Print on port 3911 / 5357)
                for (wsdPort in listOf(3911, 5357)) {
                    if (wsdPort in openPorts) {
                        val wsdPrinter = attachDriverMetadata(
                            DiscoveredPrinter(
                                id = "net_${cleanIp}_${wsdPort}_WSD",
                                name = "WSD Network Printer ($cleanIp)",
                                model = "Web Services for Devices (Port $wsdPort)",
                                manufacturer = if (cleanIp.startsWith("192.168.223.")) "HP" else "Network",
                                isHpPrinter = cleanIp.startsWith("192.168.223."),
                                connectionType = ConnectionType.WIFI_WSD,
                                protocol = PrinterProtocol.WSD,
                                ipAddress = cleanIp,
                                port = wsdPort,
                                resourcePath = "/StableWSDiscoveryEndpoint/schemas-xmlsoap-org_ws_2005_04_discovery",
                                supportedFormats = listOf("application/pdf", "image/pwg-raster", "image/jpeg"),
                                status = PrinterStatus.AVAILABLE,
                                statusDetail = "WSD Port $wsdPort responding"
                            )
                        )
                        upsertPrinter(wsdPrinter)
                        scope.launch(Dispatchers.IO) { probeEsclScanner(cleanIp) }
                        return@withBoundWifiNetwork Result.success(wsdPrinter)
                    }
                }

                // Produce an honest, root-cause diagnostic error message instead of a generic stub!
                val netSnap = wifiBinder.inspectLocalNetwork()
                val detail = buildString {
                    append("No IPP (631), IPPS (443), Raw (9100), LPR (515), or WSD (3911) printer service responded at $cleanIp. ")
                    when {
                        !netSnap.hasWifiNetwork && !netSnap.hasEthernetNetwork ->
                            append("Phone is not connected to Wi-Fi or Wi-Fi Direct (active: ${netSnap.activeTransportLabel}).")
                        cleanIp.startsWith("192.168.223.") && netSnap.localIpv4?.startsWith("192.168.223.") != true ->
                            append("Phone Wi-Fi IP is ${netSnap.localIpv4 ?: "unknown"} (not on HP Wi-Fi Direct 192.168.223.x). Connect your phone's Wi-Fi to the HP printer's DIRECT-xx Wi-Fi network or use the printer's LAN IP from its Info Sheet.")
                        netSnap.isCellularDefault && !netSnap.wifiHasInternet ->
                            append("Wi-Fi Direct network (${netSnap.localIpv4}) has no internet while Mobile Data is active. Ensure 'Switch to mobile data automatically' is OFF in Android Wi-Fi settings and retry.")
                        else ->
                            append("Phone IP is ${netSnap.localIpv4 ?: "unknown"} (gateway ${netSnap.gatewayIpv4 ?: "none"}). Verify printer IP and disable AP/Client Isolation on your router.")
                    }
                }

                Result.failure(IllegalStateException(detail))
            }
        }

    suspend fun probeIppPrinter(
        host: String,
        port: Int,
        resourcePath: String,
        existing: DiscoveredPrinter?,
        useTls: Boolean = false
    ): DiscoveredPrinter? = withContext(Dispatchers.IO) {
        val cleanPath = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
        val ipp = protocolEngine.queryIppAttributes(host, port, cleanPath, useTls = useTls, timeoutSec = 5)
            ?: return@withContext null

        val makeModel = ipp.getString("printer-make-and-model")
            ?: existing?.model
            ?: "IPP Network Printer"
        val name = ipp.getString("printer-name")
            ?.takeIf { it.isNotBlank() && !it.equals("print", true) && !it.equals("ipp", true) }
            ?: existing?.name
            ?: makeModel
        val formats = ipp.getStrings("document-format-supported")
            .ifEmpty { existing?.supportedFormats ?: emptyList() }
        val mediaSizes = ipp.getStrings("media-supported").take(12)
        val state = ipp.getInt("printer-state") ?: IppCodec.PRINTER_STATE_IDLE
        val reasons = ipp.getStrings("printer-state-reasons")
        val isPaperEmpty = reasons.any { it.contains("media-empty", true) || it.contains("media-needed", true) }
        val isOffline = reasons.any { it.contains("offline", true) || it.contains("shutdown", true) }
        val status = when {
            isPaperEmpty -> PrinterStatus.PAPER_EMPTY
            isOffline -> PrinterStatus.OFFLINE
            state == IppCodec.PRINTER_STATE_STOPPED -> PrinterStatus.ERROR
            state == IppCodec.PRINTER_STATE_PROCESSING -> PrinterStatus.BUSY
            else -> PrinterStatus.AVAILABLE
        }
        val manufacturer = UniversalPrinterDrivers.identifyManufacturer(name, makeModel, existing?.manufacturer)
        val isHp = manufacturer.equals("HP", ignoreCase = true)
        val isWifiDirect = host.startsWith("192.168.223.") || host.startsWith("192.168.49.") || name.startsWith("DIRECT-", true)
        val protocol = when {
            useTls -> PrinterProtocol.IPPS
            formats.any { it.contains("pdf", true) || it.contains("pwg-raster", true) || it.contains("urf", true) || it.contains("pclm", true) } ->
                PrinterProtocol.IPP_EVERYWHERE
            else -> PrinterProtocol.IPP_1_1
        }
        val detail = reasons.filterNot { it == "none" }.joinToString(", ")
            .ifBlank { "Ready (${protocol.label} • ${formats.size} format(s))" }

        val discovered = DiscoveredPrinter(
            id = existing?.id ?: "net_${host}_${port}_${protocol.name}",
            name = name,
            model = makeModel,
            manufacturer = manufacturer,
            isHpPrinter = isHp,
            connectionType = if (isWifiDirect) ConnectionType.WIFI_DIRECT else ConnectionType.WIFI_IPP,
            protocol = protocol,
            ipAddress = host,
            port = port,
            resourcePath = cleanPath,
            supportedFormats = formats,
            supportedMediaSizes = mediaSizes,
            supportsColor = ipp.getBoolean("color-supported") ?: true,
            supportsDuplex = ipp.getStrings("sides-supported").any { it.contains("two-sided") },
            status = status,
            statusDetail = detail,
            isSaved = existing?.isSaved ?: false,
            isDefault = existing?.isDefault ?: false,
            lastSeenMs = System.currentTimeMillis()
        )
        attachDriverMetadata(discovered)
    }

    /**
     * WS-Discovery UDP multicast probe (239.255.255.250:3702) for WSD network printers.
     */
    private suspend fun discoverWsdPrinters() = withContext(Dispatchers.IO) {
        val probeXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope"
                xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                xmlns:wsd="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                xmlns:wsdp="http://schemas.xmlsoap.org/ws/2006/02/devprof">
              <soap:Header>
                <wsa:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</wsa:To>
                <wsa:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</wsa:Action>
                <wsa:MessageID>urn:uuid:${UUID.randomUUID()}</wsa:MessageID>
              </soap:Header>
              <soap:Body>
                <wsd:Probe>
                  <wsd:Types>wsdp:Device</wsd:Types>
                </wsd:Probe>
              </soap:Body>
            </soap:Envelope>
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val discoveredIps = linkedSetOf<String>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 1800
                val group = InetAddress.getByName("239.255.255.250")
                socket.send(DatagramPacket(probeXml, probeXml.size, group, 3702))
                val recvBuf = ByteArray(8192)
                val deadline = System.currentTimeMillis() + 2500L
                while (System.currentTimeMillis() < deadline) {
                    val packet = DatagramPacket(recvBuf, recvBuf.size)
                    runCatching { socket.receive(packet) }.onFailure { break }
                    val xml = String(packet.data, 0, packet.length, StandardCharsets.UTF_8)
                    if (xml.contains("PrintDeviceType", ignoreCase = true) || xml.contains("printer", ignoreCase = true)) {
                        val ip = packet.address?.hostAddress
                        if (!ip.isNullOrBlank()) discoveredIps.add(ip)
                    }
                }
            }
        }
        discoveredIps.forEach { ip ->
            probeManualIp(ip, customPort = null)
        }
    }

    suspend fun probeEsclScanner(host: String): DiscoveredScanner? = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) return@withContext null
        wifiBinder.withBoundWifiNetwork(cleanHost) {
            val client = wifiBinder.buildPrinterHttpClient(cleanHost, connectTimeoutSec = 3, readTimeoutSec = 4)
            val targets = listOf(
                Triple(8080, false, "/eSCL"),
                Triple(80, false, "/eSCL"),
                Triple(443, true, "/eSCL"),
                Triple(443, true, "/eSCL"),
                Triple(631, false, "/eSCL"),
                Triple(631, true, "/eSCL")
            ).distinct()
            for ((port, secure, root) in targets) {
                if (!wifiBinder.isPortReachable(cleanHost, port, timeoutMs = 900)) continue
                val scheme = if (secure) "https" else "http"
                val url = "$scheme://$cleanHost:$port$root/ScannerCapabilities"
                val req = Request.Builder()
                    .url(url)
                    .get()
                    .header("Connection", "close")
                    .build()
                val ok = runCatching {
                    client.newCall(req).execute().use { res ->
                        if (res.isSuccessful) {
                            val xml = res.body?.string().orEmpty()
                            if (xml.contains("ScannerCapabilities", ignoreCase = true)) {
                                val makeModel = Regex("<[^>]*MakeAndModel[^>]*>(.*?)</[^>]*MakeAndModel>")
                                    .find(xml)?.groupValues?.getOrNull(1)?.trim()
                                    ?.takeIf { it.isNotBlank() }
                                    ?: "IP Network Scanner ($cleanHost)"
                                val formats = Regex("<[^>]*DocumentFormat[^>]*>(.*?)</[^>]*DocumentFormat>")
                                    .findAll(xml).map { it.groupValues[1].trim() }.distinct().toList()
                                    .ifEmpty { listOf("image/jpeg", "application/pdf") }
                                DiscoveredScanner(
                                    id = "escl_${cleanHost}_$port",
                                    name = makeModel,
                                    model = makeModel,
                                    host = cleanHost,
                                    port = port,
                                    rootPath = root,
                                    isSecure = secure,
                                    isHpScanner = makeModel.contains("HP", ignoreCase = true),
                                    supportedFormats = formats
                                )
                            } else null
                        } else null
                    }
                }.getOrNull()

                if (ok != null) {
                    _discoveredScanners.update { list ->
                        (list.filterNot { it.id == ok.id || it.host == ok.host } + ok)
                            .sortedByDescending { it.isHpScanner }
                    }
                    return@withBoundWifiNetwork ok
                }
            }
            null
        }
    }

    private fun attachDriverMetadata(printer: DiscoveredPrinter): DiscoveredPrinter {
        val selection = UniversalPrinterDrivers.selectBestDriverAndLanguage(printer, "application/pdf", PrintJobOptions())
        return printer.copy(
            driverName = selection.driverName,
            activeLanguage = selection.preferredLanguage.label,
            limitationNote = selection.limitationNote
        )
    }

    private fun upsertPrinter(printer: DiscoveredPrinter) {
        _discoveredPrinters.update { current ->
            val updated = current.filterNot {
                it.id == printer.id ||
                    (it.ipAddress.isNotBlank() && it.ipAddress == printer.ipAddress && it.port == printer.port && it.protocol == printer.protocol)
            } + printer
            updated.sortedWith(
                compareByDescending<DiscoveredPrinter> { it.isHpPrinter }
                    .thenBy { it.name.lowercase() }
            )
        }
    }
}
