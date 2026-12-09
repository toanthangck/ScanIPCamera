package com.scanipcamera.app.data.scanner

import android.content.Context
import android.util.Log
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.DeviceCategory
import com.scanipcamera.app.data.network.NetworkUtils
import com.scanipcamera.app.data.network.WifiNetworkInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ScanMode {
    UDP_DISCOVERY, // SADP + Dahua + ONVIF + Smart Subnet Probe
    SUBNET_PING    // Pure TCP Port probe 1..254
}

class DeviceScannerManager(private val context: Context) {

    /** Dò sâu / kiểm tra cổng chạy ở nền, không giữ lượt quét: thanh "Đang quét" tắt khi các nguồn dò xong, thẻ tự cập nhật sau. */
    private val probeScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    val networkUtils = NetworkUtils(context)
    private val hikvisionScanner = HikvisionSADPScanner()
    private val onvifScanner = OnvifWsDiscoveryScanner()
    private val subnetScanner = SubnetIpScanner()

    private val discoveredMap = mutableMapOf<String, CameraDevice>()
    private val _devices = MutableStateFlow<List<CameraDevice>>(emptyList())
    val devices: Flow<List<CameraDevice>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: Flow<Boolean> = _isScanning.asStateFlow()

    private val _scanProgress = MutableStateFlow<Pair<Int, Int>?>(null) // (current, total)
    val scanProgress: Flow<Pair<Int, Int>?> = _scanProgress.asStateFlow()

    private val _wifiInfo = MutableStateFlow(WifiNetworkInfo())
    val wifiInfo: Flow<WifiNetworkInfo> = _wifiInfo.asStateFlow()

    fun refreshWifiInfo() {
        _wifiInfo.value = networkUtils.getCurrentWifiInfo()
    }

    /**
     * Authoritatively updates a device state (e.g. after activation or IP change)
     * and clears any old/stale entries keyed by old IP or MAC.
     */
    fun updateDeviceState(oldDevice: CameraDevice, updatedDevice: CameraDevice) {
        synchronized(discoveredMap) {
            if (oldDevice.ipv4Address.isNotBlank()) {
                discoveredMap.remove(oldDevice.ipv4Address)
            }
            if (oldDevice.macAddress.isNotBlank()) {
                discoveredMap.remove(oldDevice.macAddress)
            }
            if (oldDevice.id.isNotBlank()) {
                discoveredMap.remove(oldDevice.id)
            }
            val staleKeys = discoveredMap.entries.filter { (_, v) ->
                (updatedDevice.macAddress.isNotBlank() && v.macAddress.equals(updatedDevice.macAddress, ignoreCase = true)) ||
                (updatedDevice.ipv4Address.isNotBlank() && v.ipv4Address == updatedDevice.ipv4Address &&
                    !isDifferentMac(v.macAddress, updatedDevice.macAddress))
            }.map { it.key }
            staleKeys.forEach { discoveredMap.remove(it) }

            val key = if (updatedDevice.macAddress.isNotBlank()) updatedDevice.macAddress else updatedDevice.ipv4Address
            discoveredMap[key] = updatedDevice
            _devices.value = discoveredMap.values.filter {
                it.category == DeviceCategory.CAMERA || it.category == DeviceCategory.NVR || it.category == DeviceCategory.DVR
            }.toList()
        }
    }

    private fun addOrUpdateDevice(device: CameraDevice, scope: CoroutineScope? = null) {
        // CRITICAL FILTER: Never add the phone's own IP address or loopback address to the CCTV camera list
        val currentPhoneIp = _wifiInfo.value.ipAddress.trim()
        val localIp = networkUtils.getLocalIpAddress()?.trim() ?: ""
        if (device.ipv4Address.isBlank() ||
            device.ipv4Address == "127.0.0.1" ||
            device.ipv4Address == "0.0.0.0" ||
            (currentPhoneIp.isNotBlank() && device.ipv4Address == currentPhoneIp) ||
            (localIp.isNotBlank() && device.ipv4Address == localIp)
        ) {
            Log.d(TAG, "Excluding phone's own host IP from camera list: ${device.ipv4Address}")
            return
        }

        // STRICT CCTV FILTER: Completely exclude any non-camera / non-recorder device
        if (device.category == DeviceCategory.OTHER) {
            Log.d(TAG, "Excluding non-CCTV device: ${device.ipv4Address} (${device.model})")
            return
        }
        if (device.brand == DeviceBrand.UNKNOWN && device.rtspPort == 0 && device.sdkPort == 0 && device.rawProtocol == "PING/PORT") {
            Log.d(TAG, "Excluding unverified unknown device: ${device.ipv4Address}")
            return
        }

        var needsDeepProbe = false
        var targetIp = ""

        synchronized(discoveredMap) {
            if (device.macAddress.isNotBlank()) seenThisScan.add(device.macAddress.lowercase())
            if (device.ipv4Address.isNotBlank()) seenThisScan.add(device.ipv4Address)
            // Find existing device matching either MAC address or IPv4 address
            // Khi cả hai đều có MAC: chỉ so khớp theo MAC (nhiều camera reset cùng IP mặc định .64/.108
            // là các thiết bị KHÁC nhau). Chỉ so theo IP khi một bên chưa có MAC.
            val existingEntry = if (device.macAddress.isNotBlank()) {
                discoveredMap.entries.firstOrNull { (_, dev) -> dev.macAddress.equals(device.macAddress, ignoreCase = true) }
                    ?: discoveredMap.entries.firstOrNull { (_, dev) ->
                        dev.macAddress.isBlank() && dev.ipv4Address.isNotBlank() && dev.ipv4Address == device.ipv4Address
                    }
            } else {
                discoveredMap.entries.firstOrNull { (_, dev) ->
                    dev.ipv4Address.isNotBlank() && dev.ipv4Address == device.ipv4Address
                }
            }

            val finalKey = if (device.macAddress.isNotBlank()) device.macAddress else (existingEntry?.value?.macAddress?.takeIf { it.isNotBlank() } ?: device.ipv4Address)

            if (existingEntry != null && existingEntry.key != finalKey) {
                discoveredMap.remove(existingEntry.key)
            }
            if (device.macAddress.isNotBlank()) {
                val staleKeys = discoveredMap.entries.filter { (k, v) ->
                    k != finalKey && (v.macAddress.equals(device.macAddress, ignoreCase = true) ||
                        (device.ipv4Address.isNotBlank() && v.ipv4Address == device.ipv4Address && v.macAddress.isBlank()))
                }.map { it.key }
                staleKeys.forEach { discoveredMap.remove(it) }
            }

            if (existingEntry == null) {
                // Sanitize new entry ports
                val initialBrand = device.brand
                val safeWeb = if (device.httpPort !in PortScannerUtils.NON_WEB_PORTS && device.httpPort > 0) device.httpPort else 80
                val isAuthoritative = device.rawProtocol in AUTHORITATIVE_PROTOCOLS
                val safeSdk = resolveSdkPort(
                    brand = initialBrand,
                    incomingPort = device.sdkPort,
                    isIncomingAuthoritative = isAuthoritative
                )
                val sanitizedDevice = device.copy(
                    httpPort = safeWeb,
                    sdkPort = safeSdk
                )

                discoveredMap[finalKey] = sanitizedDevice
                if (sanitizedDevice.macAddress.isBlank() || sanitizedDevice.serialNumber.isBlank()) {
                    needsDeepProbe = true
                    targetIp = sanitizedDevice.ipv4Address
                }
            } else {
                val existing = existingEntry.value
                val existingKey = existingEntry.key

                val isIncomingAuthoritative = device.rawProtocol in AUTHORITATIVE_PROTOCOLS
                // Giao thức phần cứng (SADP/DHIP/NetSDK) luôn thắng MAC/Serial suy đoán từ ONVIF/HTTP
                val mergedMac = when {
                    isIncomingAuthoritative && device.macAddress.isNotBlank() -> device.macAddress
                    existing.macAddress.isNotBlank() -> existing.macAddress
                    else -> device.macAddress
                }
                val mergedSerial = when {
                    isIncomingAuthoritative && device.serialNumber.isNotBlank() -> device.serialNumber
                    existing.serialNumber.isNotBlank() -> existing.serialNumber
                    else -> device.serialNumber
                }
                val mergedBrand = when {
                    device.brand == DeviceBrand.IMOU || device.brand == DeviceBrand.KBVISION || device.brand == DeviceBrand.EZVIZ -> device.brand
                    device.brand == DeviceBrand.HIKVISION -> DeviceBrand.HIKVISION
                    existing.brand != DeviceBrand.ONVIF && existing.brand != DeviceBrand.UNKNOWN -> existing.brand
                    else -> device.brand
                }
                val mergedModel = when {
                    device.model.contains("IMOU", ignoreCase = true) || device.model.contains("Camera IMOU", ignoreCase = true) -> device.model
                    existing.model != "ONVIF Camera" && existing.model != "Dahua Device" && existing.model.isNotBlank() -> existing.model
                    else -> device.model
                }
                val mergedCategory = if (existing.category != DeviceCategory.CAMERA) existing.category else device.category
                val mergedChannels = if (existing.channelCount > 0) existing.channelCount else device.channelCount
                val isAuthoritativeDevice = device.rawProtocol in AUTHORITATIVE_PROTOCOLS
                val isAuthoritativeExisting = existing.rawProtocol in AUTHORITATIVE_PROTOCOLS

                val mergedProtocol = when {
                    isAuthoritativeDevice -> device.rawProtocol
                    isAuthoritativeExisting -> existing.rawProtocol
                    else -> existing.rawProtocol
                }

                val mergedActivated = when {
                    // Authoritative hardware protocol carries active hardware state
                    isAuthoritativeDevice -> device.isActivated
                    // Protect authoritative state from generic ping/http overwrite
                    isAuthoritativeExisting -> existing.isActivated
                    // Both generic: if either flagged unactivated, keep unactivated
                    !device.isActivated || !existing.isActivated -> false
                    else -> true
                }

                // If device came from authoritative protocol, its IPv4 is the active IP on the camera
                val mergedIp = when {
                    device.rawProtocol in setOf("SADP", "DHIP", "DHIP/NETSDK") && device.ipv4Address.isNotBlank() -> device.ipv4Address
                    existing.rawProtocol in setOf("SADP", "DHIP", "DHIP/NETSDK") && existing.ipv4Address.isNotBlank() -> existing.ipv4Address
                    else -> existing.ipv4Address
                }

                // Strict isolation: Web port must NEVER be an SDK port
                val mergedWebPort = when {
                    device.httpPort !in PortScannerUtils.NON_WEB_PORTS && device.httpPort > 0 -> device.httpPort
                    existing.httpPort !in PortScannerUtils.NON_WEB_PORTS && existing.httpPort > 0 -> existing.httpPort
                    else -> 80
                }

                val mergedSdkPort = resolveSdkPort(
                    brand = mergedBrand,
                    incomingPort = device.sdkPort,
                    existingPort = existing.sdkPort,
                    isIncomingAuthoritative = isAuthoritativeDevice,
                    isExistingAuthoritative = isAuthoritativeExisting
                )

                val merged = existing.copy(
                    id = if (mergedMac.isNotBlank()) mergedMac else (if (mergedSerial.isNotBlank()) mergedSerial else mergedIp),
                    ipv4Address = mergedIp,
                    macAddress = mergedMac,
                    serialNumber = mergedSerial,
                    brand = mergedBrand,
                    model = mergedModel,
                    category = mergedCategory,
                    channelCount = mergedChannels,
                    rawProtocol = mergedProtocol,
                    httpPort = mergedWebPort,
                    sdkPort = mergedSdkPort,
                    verifiedOpenPorts = existing.verifiedOpenPorts + device.verifiedOpenPorts,
                    isActivated = mergedActivated
                )

                if (existingKey != finalKey) {
                    discoveredMap.remove(existingKey)
                }
                discoveredMap[finalKey] = merged

                if (merged.macAddress.isBlank() || merged.serialNumber.isBlank()) {
                    needsDeepProbe = true
                    targetIp = merged.ipv4Address
                }
            }
            _devices.value = discoveredMap.values.filter {
                it.category == DeviceCategory.CAMERA || it.category == DeviceCategory.NVR || it.category == DeviceCategory.DVR
            }.toList()
        }

        // Asynchronously probe devices that are missing MAC or Serial Number
        // Mỗi IP chỉ chạy một lượt dò sâu tại một thời điểm (nhiều nguồn quét báo cùng thiết bị)
        if (needsDeepProbe && targetIp.isNotBlank() && scope != null && deepProbeInFlight.add(targetIp)) {
            probeScope.launch {
                try {
                    val probed = DeviceDeepProbe.probeDevice(targetIp)
                    if (probed != null && (probed.macAddress.isNotBlank() || probed.serialNumber.isNotBlank())) {
                        addOrUpdateDevice(probed, null)
                    }
                } catch (ignored: Exception) {
                } finally {
                    deepProbeInFlight.remove(targetIp)
                }
            }
        }

        // Tự động kiểm tra nhanh các cổng CCTV mở và tìm chính xác port web (thực hiện song song cực nhanh trong ~120-150ms)
        val isRecorder = (device.category == DeviceCategory.NVR || device.category == DeviceCategory.DVR)
        val needsPortCheck = isRecorder || device.rawProtocol == "PING/PORT" || device.rawProtocol == "ONVIF" || device.brand == DeviceBrand.HIKVISION || device.brand == DeviceBrand.EZVIZ || device.sdkPort == 0
        if (needsPortCheck && device.ipv4Address.isNotBlank() && scope != null && portCheckInFlight.add(device.ipv4Address)) {
            val checkIp = device.ipv4Address
            val checkMac = device.macAddress
            probeScope.launch {
                val (detectedWeb, open) = try {
                    PortScannerUtils.detectWebAndOpenPorts(
                        ip = checkIp,
                        candidatePort = device.httpPort,
                        extraPorts = device.verifiedOpenPorts
                    )
                } finally {
                    portCheckInFlight.remove(checkIp)
                }
                if (open.isNotEmpty()) {
                    synchronized(discoveredMap) {
                        val currentEntry = (if (checkMac.isNotBlank()) discoveredMap.entries.firstOrNull { (_, dev) ->
                            dev.macAddress.equals(checkMac, ignoreCase = true)
                        } else null) ?: discoveredMap.entries.firstOrNull { (_, dev) -> dev.ipv4Address == checkIp }
                        if (currentEntry != null) {
                            val current = currentEntry.value
                            val updatedRtspPort = if (open.contains(554)) 554 else if (open.contains(8554)) 8554 else current.rtspPort
                            val portDerivedSdk = when {
                                open.contains(37777) -> 37777
                                open.contains(8000) -> 8000
                                open.contains(34567) -> 34567
                                else -> 0
                            }
                            val updatedSdkPort = resolveSdkPort(
                                brand = current.brand,
                                incomingPort = portDerivedSdk,
                                existingPort = current.sdkPort,
                                isIncomingAuthoritative = portDerivedSdk > 0,
                                isExistingAuthoritative = current.rawProtocol in AUTHORITATIVE_PROTOCOLS
                            )

                            val safeWeb = if (detectedWeb in PortScannerUtils.NON_WEB_PORTS) {
                                if (open.contains(80)) 80
                                else if (open.contains(443)) 443
                                else if (current.httpPort !in PortScannerUtils.NON_WEB_PORTS && current.httpPort > 0) current.httpPort
                                else 80
                            } else {
                                detectedWeb
                            }

                            val updated = current.copy(
                                httpPort = safeWeb,
                                rtspPort = updatedRtspPort,
                                sdkPort = updatedSdkPort,
                                verifiedOpenPorts = current.verifiedOpenPorts + open
                            )
                            discoveredMap[currentEntry.key] = updated
                            _devices.value = discoveredMap.values.filter {
                                it.category == DeviceCategory.CAMERA || it.category == DeviceCategory.NVR || it.category == DeviceCategory.DVR
                            }.toList()
                        }
                    }
                }
            }
        }
    }

    /** IP đang được dò sâu / kiểm tra cổng — tránh chạy trùng cho cùng một thiết bị. */
    private val deepProbeInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val portCheckInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Đang có một lượt quét (thủ công hoặc nền) chạy hay không. */
    private val scanRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Địa chỉ (MAC chữ thường / IP) đã thấy trong lượt quét hiện tại — dùng để loại thiết bị đã mất. */
    private val seenThisScan = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Số lượt quét nền liên tiếp không thấy thiết bị (theo khoá trong discoveredMap). */
    private val missCount = mutableMapOf<String, Int>()

    /** Mạng Wi-Fi của lượt quét trước, để phát hiện người dùng chuyển mạng. */
    private var lastNetworkSignature = ""

    fun isScanRunning(): Boolean = scanRunning.get()

    /**
     * Quét thiết bị.
     *
     * @param clearExisting xoá danh sách trước khi quét (quét thủ công).
     * @param quiet quét nền: không hiện thanh tiến trình, không xoá danh sách; thiết bị không còn
     *              phản hồi sau [MISSES_BEFORE_REMOVE] lượt liên tiếp sẽ bị gỡ khỏi danh sách.
     * @param includeSubnetScan có dò cổng toàn dải 1..254 hay không (nặng hơn, quét nền chỉ chạy thỉnh thoảng).
     */
    suspend fun startScan(
        timeoutMs: Int = 1500,
        clearExisting: Boolean = true,
        quiet: Boolean = false,
        includeSubnetScan: Boolean = true
    ) {
        if (!scanRunning.compareAndSet(false, true)) return

        refreshWifiInfo()
        val wifi = _wifiInfo.value
        val signature = "${wifi.ssid}|${wifi.ipAddress.substringBeforeLast('.')}"
        val networkChanged = lastNetworkSignature.isNotEmpty() && signature != lastNetworkSignature
        lastNetworkSignature = signature
        val shouldClear = clearExisting || networkChanged

        if (!quiet) {
            _isScanning.value = true
            _scanProgress.value = null
        }
        seenThisScan.clear()
        if (shouldClear) {
            synchronized(discoveredMap) {
                discoveredMap.clear()
                missCount.clear()
            }
            _devices.value = emptyList()
        }

        val t0 = android.os.SystemClock.elapsedRealtime()
        fun mark(what: String) = Log.d(TAG, "scan-timing $what +${android.os.SystemClock.elapsedRealtime() - t0}ms devices=${discoveredMap.size}")
        try {
            networkUtils.acquireMulticastLock()
            val broadcastAddresses = networkUtils.getBroadcastAddresses()
            val wifiInterface = networkUtils.getWifiNetworkInterface()
            val dahuaScanner = DahuaDiscoveryScanner(wifiInterface)

            coroutineScope {
                val scope = this

                // 0. Dahua NetSDK chính hãng (libnetsdk.so)
                launch {
                    DahuaNetSdkManager.startSearch { device ->
                        addOrUpdateDevice(device, scope)
                    }
                }

                // 1. Dahua DHIP multicast + broadcast
                launch {
                    dahuaScanner.scan(timeoutMs, broadcastAddresses) { device ->
                        addOrUpdateDevice(device, scope)
                    }
                    mark("dhip-done")
                }

                // 2. Hikvision SADP
                launch {
                    hikvisionScanner.scan(timeoutMs, broadcastAddresses) { device ->
                        addOrUpdateDevice(device, scope)
                    }
                }

                // 3. ONVIF WS-Discovery
                launch {
                    onvifScanner.scan(timeoutMs, broadcastAddresses) { device ->
                        addOrUpdateDevice(device, scope)
                    }
                }

                // 4. Dò cổng toàn dải (tìm cả thiết bị sau router chặn multicast/broadcast)
                if (includeSubnetScan || shouldClear) {
                    launch {
                        val currentIp = wifi.ipAddress.ifBlank { networkUtils.getLocalIpAddress() ?: "" }
                        if (currentIp.isNotBlank()) {
                            subnetScanner.scanSubnet(
                                localIp = currentIp,
                                onProgress = { current, total ->
                                    if (!quiet) _scanProgress.value = Pair(current, total)
                                },
                                onDeviceFound = { device ->
                                    addOrUpdateDevice(device, scope)
                                }
                            )
                            mark("subnet-done")
                        }
                    }
                } else {
                    // Quét nền nhẹ: chờ thêm chút để NetSDK kịp trả kết quả
                    launch { kotlinx.coroutines.delay(timeoutMs.toLong()) }
                }
            }

            mark("all-done")
            Log.d(TAG, "scan-timing found=" + synchronized(discoveredMap) { discoveredMap.values.map { it.ipv4Address + "/" + it.rawProtocol }.sorted().joinToString(",") })
            // Gỡ thiết bị đã mất: chỉ xét ở lượt quét nền ĐẦY ĐỦ (có dò cổng), vì lượt nhẹ không thấy thiết bị chỉ trả lời ping/port
            // Quét nền: gỡ sau 2 lượt không thấy; quét thủ công đầy đủ: gỡ ngay
            if (!shouldClear && includeSubnetScan) removeMissingDevices(if (quiet) MISSES_BEFORE_REMOVE else 1)
        } catch (e: Exception) {
            Log.e(TAG, "Scan orchestration error", e)
        } finally {
            DahuaNetSdkManager.stopSearch()
            networkUtils.releaseMulticastLock()
            if (!quiet) {
                _scanProgress.value = null
                _isScanning.value = false
            }
            scanRunning.set(false)
        }
    }

    private fun removeMissingDevices(threshold: Int = MISSES_BEFORE_REMOVE) {
        synchronized(discoveredMap) {
            val toRemove = mutableListOf<String>()
            for ((key, dev) in discoveredMap) {
                val seen = (dev.macAddress.isNotBlank() && seenThisScan.contains(dev.macAddress.lowercase())) ||
                    (dev.ipv4Address.isNotBlank() && seenThisScan.contains(dev.ipv4Address))
                if (seen) {
                    missCount.remove(key)
                } else {
                    val misses = (missCount[key] ?: 0) + 1
                    missCount[key] = misses
                    if (misses >= threshold) toRemove.add(key)
                }
            }
            if (toRemove.isNotEmpty()) {
                toRemove.forEach { discoveredMap.remove(it); missCount.remove(it) }
                _devices.value = discoveredMap.values.filter {
                    it.category == DeviceCategory.CAMERA || it.category == DeviceCategory.NVR || it.category == DeviceCategory.DVR
                }.toList()
            }
        }
    }

    suspend fun startSubnetScan(customSubnetIp: String? = null, clearExisting: Boolean = false) {
        if (!scanRunning.compareAndSet(false, true)) return

        val targetIp = if (!customSubnetIp.isNullOrBlank()) {
            customSubnetIp.trim()
        } else {
            refreshWifiInfo()
            _wifiInfo.value.ipAddress.ifBlank { networkUtils.getLocalIpAddress() ?: "" }
        }

        if (targetIp.isBlank()) {
            Log.w(TAG, "Cannot start subnet scan: No local IP or custom subnet found")
            scanRunning.set(false)
            return
        }

        _isScanning.value = true
        if (clearExisting) {
            synchronized(discoveredMap) {
                discoveredMap.clear()
            }
            _devices.value = emptyList()
        }

        try {
            coroutineScope {
                val scope = this
                subnetScanner.scanSubnet(
                    localIp = targetIp,
                    onProgress = { current, total ->
                        _scanProgress.value = Pair(current, total)
                    },
                    onDeviceFound = { device ->
                        addOrUpdateDevice(device, scope)
                    }
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Subnet scan error", e)
        } finally {
            _scanProgress.value = null
            _isScanning.value = false
            scanRunning.set(false)
        }
    }

    companion object {
        private const val TAG = "DeviceScannerManager"
        /** Thiết bị không phản hồi liên tiếp bao nhiêu lượt quét nền thì gỡ khỏi danh sách */
        private const val MISSES_BEFORE_REMOVE = 2
        private val AUTHORITATIVE_PROTOCOLS = setOf("SADP", "DHIP", "DHIP/NETSDK")

        /** Hai MAC đều có giá trị và khác nhau → chắc chắn là hai thiết bị khác nhau. */
        private fun isDifferentMac(a: String, b: String): Boolean =
            a.isNotBlank() && b.isNotBlank() && !a.equals(b, ignoreCase = true)

        private fun defaultSdkPortForBrand(brand: DeviceBrand): Int = when (brand) {
            DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> 8000
            DeviceBrand.DAHUA, DeviceBrand.KBVISION, DeviceBrand.IMOU -> 37777
            DeviceBrand.XIONGMAI -> 34567
            else -> 0
        }

        private fun resolveSdkPort(
            brand: DeviceBrand,
            incomingPort: Int = 0,
            existingPort: Int = 0,
            isIncomingAuthoritative: Boolean = false,
            isExistingAuthoritative: Boolean = false
        ): Int {
            val brandDefault = defaultSdkPortForBrand(brand)
            if (isIncomingAuthoritative && incomingPort > 0) return incomingPort
            if (isExistingAuthoritative && existingPort > 0) return existingPort
            if (brandDefault > 0) {
                if (brand in setOf(DeviceBrand.DAHUA, DeviceBrand.KBVISION, DeviceBrand.IMOU)) {
                    if (existingPort > 0 && existingPort != 8000) return existingPort
                    if (incomingPort > 0 && incomingPort != 8000) return incomingPort
                    return brandDefault
                }
                return existingPort.takeIf { it > 0 } ?: incomingPort.takeIf { it > 0 } ?: brandDefault
            }
            return existingPort.takeIf { it > 0 } ?: incomingPort.takeIf { it > 0 } ?: 0
        }
    }
}
