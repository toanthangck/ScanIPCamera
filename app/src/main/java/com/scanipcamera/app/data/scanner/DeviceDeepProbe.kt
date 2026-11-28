package com.scanipcamera.app.data.scanner

import android.util.Log
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.DeviceCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.StringReader
import java.net.*
import java.util.UUID

object DeviceDeepProbe {

    private const val TAG = "DeviceDeepProbe"
    private const val TIMEOUT_MS = 250

    /**
     * Actively probes an IP using unicast UDP (Dahua, SADP) and HTTP/ONVIF to reliably extract
     * MAC address and Serial Number even when multicast/broadcast or ARP is blocked by Android/router.
     */
    suspend fun probeDevice(
        ip: String,
        knownPorts: List<Int> = emptyList()
    ): CameraDevice? = withContext(Dispatchers.IO) {
        if (ip.isBlank()) return@withContext null

        // 0. Try Dahua Official NetSDK Native Unicast Search
        val netSdkDevice = DahuaNetSdkManager.searchDeviceByIp(ip)
        if (netSdkDevice != null && netSdkDevice.macAddress.isNotBlank()) {
            return@withContext netSdkDevice
        }

        // 1. Try Dahua Unicast UDP (Port 37810) - Fastest & most accurate for Dahua/KBVISION/Imou/XVR
        val dahuaDevice = probeDahuaUdp(ip)
        if (dahuaDevice != null && dahuaDevice.macAddress.isNotBlank() && dahuaDevice.serialNumber.isNotBlank()) {
            return@withContext dahuaDevice
        }

        // 2. Try Hikvision SADP Unicast UDP (Port 37020)
        val hikDevice = probeHikvisionUdp(ip)
        if (hikDevice != null && hikDevice.macAddress.isNotBlank() && hikDevice.serialNumber.isNotBlank()) {
            return@withContext hikDevice
        }

        // 3. Try Dahua HTTP APIs (Port 80 or 8080)
        val dahuaHttpDevice = probeDahuaHttp(ip, knownPorts)
        if (dahuaHttpDevice != null && (dahuaHttpDevice.macAddress.isNotBlank() || dahuaHttpDevice.serialNumber.isNotBlank())) {
            // Merge with any UDP fields found
            return@withContext mergeDevices(dahuaDevice, dahuaHttpDevice)
        }

        // 4. Try Hikvision ISAPI (Port 80 or 8080)
        val hikHttpDevice = probeHikvisionHttp(ip, knownPorts)
        if (hikHttpDevice != null && (hikHttpDevice.macAddress.isNotBlank() || hikHttpDevice.serialNumber.isNotBlank())) {
            // Merge with any UDP fields found
            return@withContext mergeDevices(hikDevice, hikHttpDevice)
        }

        // 5. Try ONVIF SOAP GetDeviceInformation on open ports
        val testPorts = (knownPorts.filter { it in setOf(80, 8080, 8899, 5000) }.ifEmpty { listOf(80) }).distinct()
        for (port in testPorts) {
            val onvifDevice = probeOnvifSoap(ip, port)
            if (onvifDevice != null && (onvifDevice.macAddress.isNotBlank() || onvifDevice.serialNumber.isNotBlank())) {
                return@withContext onvifDevice
            }
        }

        // Return best effort device if any partial data was obtained
        dahuaDevice ?: hikDevice
    }

    /**
     * Unicast UDP probe to Dahua port 37810.
     */
    private fun probeDahuaUdp(ip: String): CameraDevice? {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                soTimeout = TIMEOUT_MS
            }
            val target = InetAddress.getByName(ip)

            // Send DHIP Binary + DHDiscover.search packet
            val dhipQuery = "{\"method\":\"DHDiscover.search\",\"params\":{\"mac\":\"\",\"uni\":1}}"
            val binaryPacket = DahuaDiscoveryScanner.buildDhipPacket(dhipQuery)
            socket.send(DatagramPacket(binaryPacket, binaryPacket.size, target, DahuaDiscoveryScanner.DAHUA_PORT))

            // Also send plain JSON query
            val plainBytes = dhipQuery.toByteArray(Charsets.UTF_8)
            socket.send(DatagramPacket(plainBytes, plainBytes.size, target, DahuaDiscoveryScanner.DAHUA_PORT))

            val buf = ByteArray(8192)
            val packet = DatagramPacket(buf, buf.size)
            socket.receive(packet)

            val resp = DahuaDiscoveryScanner.decodePacketPayload(packet.data, packet.offset, packet.length)
            val scanner = DahuaDiscoveryScanner()
            return scanner.parseDahuaPacket(resp, ip)
        } catch (ignored: Exception) {
            return null
        } finally {
            try { socket?.close() } catch (ignored: Exception) {}
        }
    }

    /**
     * Unicast UDP probe to Hikvision SADP port 37020.
     */
    private fun probeHikvisionUdp(ip: String): CameraDevice? {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                soTimeout = TIMEOUT_MS
            }
            val target = InetAddress.getByName(ip)

            val uuid = UUID.randomUUID().toString()
            val probeXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><Probe><Uuid>$uuid</Uuid><Types>inquiry</Types></Probe>"
            val bytes = probeXml.toByteArray(Charsets.UTF_8)
            socket.send(DatagramPacket(bytes, bytes.size, target, HikvisionSADPScanner.SADP_PORT))

            val buf = ByteArray(4096)
            val packet = DatagramPacket(buf, buf.size)
            socket.receive(packet)

            val resp = String(packet.data, 0, packet.length, Charsets.UTF_8)
            return parseSadpXml(resp, ip)
        } catch (ignored: Exception) {
            return null
        } finally {
            try { socket?.close() } catch (ignored: Exception) {}
        }
    }

    /**
     * Query Dahua HTTP magicBox & netApp endpoints.
     */
    private fun probeDahuaHttp(ip: String, candidatePorts: List<Int> = emptyList()): CameraDevice? {
        val ports = (candidatePorts.filter { it != 8000 && it != 37777 && it != 34567 && it != 554 } + listOf(80, 81, 88, 8080, 8081, 8888)).distinct()
        for (port in ports) {
            var conn: HttpURLConnection? = null
            try {
                // 1. Get System Info (Model & Serial)
                val sysInfoUrl = URL("http://$ip:$port/cgi-bin/magicBox.cgi?action=getSystemInfo")
                conn = (sysInfoUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    requestMethod = "GET"
                }

                var serial = ""
                var model = ""

                // Extract realm serial from WWW-Authenticate on 401 or any code
                val authHeader = conn.getHeaderField("WWW-Authenticate") ?: ""
                if (authHeader.isNotBlank()) {
                    val realmMatch = Regex("realm=[\"']Login to ([A-Za-z0-9]+)[\"']", RegexOption.IGNORE_CASE).find(authHeader)
                    if (realmMatch != null) {
                        serial = realmMatch.groupValues[1].trim()
                    }
                }

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    for (line in body.lines()) {
                        if (line.contains("serialNumber=")) {
                            serial = line.substringAfter("serialNumber=").trim()
                        }
                        if (line.contains("deviceType=")) {
                            model = line.substringAfter("deviceType=").trim()
                        }
                    }
                }

                // 2. Get Net Interface (MAC)
                var mac = ""
                var netConn: HttpURLConnection? = null
                try {
                    val netUrl = URL("http://$ip:$port/cgi-bin/netApp.cgi?action=getNetInterface")
                    netConn = (netUrl.openConnection() as HttpURLConnection).apply {
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        requestMethod = "GET"
                    }
                    if (netConn.responseCode == 200) {
                        val body = netConn.inputStream.bufferedReader().use { it.readText() }
                        val macRegex = "([0-9A-Fa-f]{2}[:-]){5}([0-9A-Fa-f]{2})".toRegex()
                        mac = macRegex.find(body)?.value?.uppercase()?.replace("-", ":") ?: ""
                    }
                } catch (_: Exception) {
                } finally {
                    closeQuietly(netConn)
                }

                if (mac.isBlank()) {
                    mac = SubnetIpScanner.getMacFromArp(ip)
                }

                // Chỉ nhận là Dahua khi chính endpoint Dahua trả về serial/model;
                // MAC lấy từ ARP không chứng minh được thiết bị là Dahua.
                if (serial.isNotBlank() || model.isNotBlank()) {
                    var brand = DeviceBrand.fromModelOrVendor("$model $serial $mac")
                    if (brand == DeviceBrand.UNKNOWN) {
                        brand = DeviceBrand.fromMacAddress(mac)
                        if (brand == DeviceBrand.UNKNOWN) brand = DeviceBrand.DAHUA
                    }
                    val (cat, ch) = CameraDevice.detectCategoryAndChannels(model, "$brand $serial")
                    val defaultModel = if (brand == DeviceBrand.IMOU) "Camera IMOU" else "Dahua IPC"
                    val finalModel = when {
                        model.isNotBlank() -> model
                        serial.isNotBlank() -> "$defaultModel ($serial)"
                        else -> defaultModel
                    }
                    return CameraDevice(
                        id = if (mac.isNotBlank()) mac else (if (serial.isNotBlank()) serial else ip),
                        brand = brand,
                        category = cat,
                        channelCount = ch,
                        model = finalModel,
                        serialNumber = serial,
                        macAddress = mac,
                        ipv4Address = ip,
                        httpPort = port,
                        sdkPort = 37777,
                        rawProtocol = "DHIP/HTTP"
                    )
                }
            } catch (ignored: Exception) {
            } finally {
                closeQuietly(conn)
            }
        }
        return null
    }

    /**
     * Query Hikvision ISAPI deviceInfo endpoint.
     */
    private fun probeHikvisionHttp(ip: String, candidatePorts: List<Int> = emptyList()): CameraDevice? {
        val ports = (candidatePorts.filter { it != 8000 && it != 37777 && it != 34567 && it != 554 } + listOf(80, 81, 88, 8080, 8081, 8888)).distinct()
        for (port in ports) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL("http://$ip:$port/ISAPI/System/deviceInfo")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    requestMethod = "GET"
                }

                if (conn.responseCode == 200) {
                    val xml = conn.inputStream.bufferedReader().use { it.readText() }
                    val snRegex = "<[^>]*serialNumber[^>]*>([^<]+)</[^>]*serialNumber>".toRegex()
                    val macRegex = "<[^>]*macAddress[^>]*>([^<]+)</[^>]*macAddress>".toRegex()
                    val modelRegex = "<[^>]*model[^>]*>([^<]+)</[^>]*model>".toRegex()

                    val serial = snRegex.find(xml)?.groups?.get(1)?.value?.trim() ?: ""
                    val mac = (macRegex.find(xml)?.groups?.get(1)?.value?.trim() ?: "").uppercase().replace("-", ":")
                    val model = modelRegex.find(xml)?.groups?.get(1)?.value?.trim() ?: "Hikvision Device"

                    if (serial.isNotBlank() || mac.isNotBlank()) {
                        val (cat, ch) = CameraDevice.detectCategoryAndChannels(model, serial)
                        return CameraDevice(
                            id = if (mac.isNotBlank()) mac else (if (serial.isNotBlank()) serial else ip),
                            brand = DeviceBrand.HIKVISION,
                            category = cat,
                            channelCount = ch,
                            model = model,
                            serialNumber = serial,
                            macAddress = mac,
                            ipv4Address = ip,
                            httpPort = port,
                            sdkPort = 8000,
                            rawProtocol = "ISAPI"
                        )
                    }
                }
            } catch (ignored: Exception) {
            } finally {
                closeQuietly(conn)
            }
        }
        return null
    }

    /**
     * Query ONVIF SOAP GetDeviceInformation.
     */
    private fun probeOnvifSoap(ip: String, port: Int): CameraDevice? {
        var conn: HttpURLConnection? = null
        try {
            val url = URL("http://$ip:$port/onvif/device_service")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/soap+xml; charset=utf-8")
            }

            val soapReq = """
                <?xml version="1.0" encoding="utf-8"?>
                <soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:tds="http://www.onvif.org/ver10/device/wsdl">
                    <soap:Body>
                        <tds:GetDeviceInformation/>
                    </soap:Body>
                </soap:Envelope>
            """.trimIndent()

            OutputStreamWriter(conn.outputStream).use { it.write(soapReq) }

            if (conn.responseCode == 200) {
                val resp = conn.inputStream.bufferedReader().use { it.readText() }
                val snRegex = "<[^>]*SerialNumber[^>]*>([^<]+)</[^>]*SerialNumber>".toRegex()
                val modelRegex = "<[^>]*Model[^>]*>([^<]+)</[^>]*Model>".toRegex()
                val hwIdRegex = "<[^>]*HardwareId[^>]*>([^<]+)</[^>]*HardwareId>".toRegex()

                val serial = snRegex.find(resp)?.groups?.get(1)?.value?.trim() ?: ""
                val model = modelRegex.find(resp)?.groups?.get(1)?.value?.trim() ?: "ONVIF Device"
                val hwId = hwIdRegex.find(resp)?.groups?.get(1)?.value?.trim() ?: ""

                var mac = ""
                val macRegex = "([0-9A-Fa-f]{2}[:-]){5}([0-9A-Fa-f]{2})".toRegex()
                val macMatch = macRegex.find(hwId) ?: macRegex.find(resp)
                if (macMatch != null) {
                    mac = macMatch.value.uppercase().replace("-", ":")
                }

                if (serial.isNotBlank() || mac.isNotBlank()) {
                    val brand = DeviceBrand.fromModelOrVendor("$model $serial")
                    val (cat, ch) = CameraDevice.detectCategoryAndChannels(model, serial)
                    val sdkP = when {
                        brand == DeviceBrand.HIKVISION || brand == DeviceBrand.EZVIZ -> 8000
                        brand == DeviceBrand.DAHUA || brand == DeviceBrand.IMOU || brand == DeviceBrand.KBVISION -> 37777
                        brand == DeviceBrand.XIONGMAI -> 34567
                        else -> 0
                    }
                    return CameraDevice(
                        id = if (mac.isNotBlank()) mac else (if (serial.isNotBlank()) serial else ip),
                        brand = brand,
                        category = cat,
                        channelCount = ch,
                        model = model,
                        serialNumber = serial,
                        macAddress = mac,
                        ipv4Address = ip,
                        httpPort = port,
                        sdkPort = sdkP,
                        rawProtocol = "ONVIF/SOAP"
                    )
                }
            }
        } catch (ignored: Exception) {
        } finally {
            closeQuietly(conn)
        }
        return null
    }

    private fun closeQuietly(conn: HttpURLConnection?) {
        if (conn == null) return
        try { conn.errorStream?.close() } catch (_: Exception) {}
        try { conn.disconnect() } catch (_: Exception) {}
    }

    private fun parseSadpXml(xml: String, fallbackIp: String): CameraDevice? {
        try {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = false
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType
            var currentTag = ""
            var deviceDescription = ""
            var deviceSn = ""
            var ipv4Address = fallbackIp
            var ipv4SubnetMask = "255.255.255.0"
            var ipv4Gateway = ""
            var commandPort = 8000
            var httpPort = 80
            var mac = ""
            var softwareVersion = ""
            var isActivated = true
            var digitalChannels = 0
            var analogChannels = 0

            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> currentTag = parser.name
                    XmlPullParser.TEXT -> {
                        val text = parser.text.trim()
                        if (text.isNotEmpty()) {
                            when (currentTag.lowercase()) {
                                "devicedescription" -> deviceDescription = text
                                "devicesn" -> deviceSn = text
                                "ipv4address" -> ipv4Address = text
                                "ipv4subnetmask" -> ipv4SubnetMask = text
                                "ipv4gateway" -> ipv4Gateway = text
                                "commandport", "ipv4port", "sdkport", "port" -> {
                                    val p = text.toIntOrNull()
                                    if (p != null && p > 0) commandPort = p
                                }
                                "httpport", "webport", "web" -> {
                                    val p = text.toIntOrNull()
                                    if (p != null && p > 0) httpPort = p
                                }
                                "mac" -> mac = text.uppercase().replace("-", ":")
                                "softwareversion" -> softwareVersion = text
                                "activated" -> isActivated = text.equals("true", ignoreCase = true)
                                "digitalchannelnum" -> digitalChannels = text.toIntOrNull() ?: 0
                                "analogchannelnum" -> analogChannels = text.toIntOrNull() ?: 0
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            if (deviceSn.isBlank() && mac.isBlank()) return null

            val detectedBrand = DeviceBrand.fromModelOrVendor("$deviceDescription $deviceSn")
            val brand = when {
                detectedBrand != DeviceBrand.UNKNOWN -> detectedBrand
                deviceDescription.contains("EZVIZ", ignoreCase = true) || deviceSn.contains("EZVIZ", ignoreCase = true) -> DeviceBrand.EZVIZ
                else -> DeviceBrand.HIKVISION
            }

            var (category, channels) = CameraDevice.detectCategoryAndChannels(deviceDescription, deviceSn)
            val totalChannels = digitalChannels + analogChannels
            if (totalChannels > 0) {
                channels = totalChannels
                if (channels > 1 && category == DeviceCategory.CAMERA) {
                    category = if (analogChannels > 0) DeviceCategory.DVR else DeviceCategory.NVR
                }
            }

            val finalSdkPort = if (commandPort > 0) commandPort else 8000
            val finalHttpPort = if (httpPort > 0 && httpPort != finalSdkPort && httpPort != 37777 && httpPort != 34567) httpPort else 80

            return CameraDevice(
                id = if (mac.isNotBlank()) mac else (if (deviceSn.isNotBlank()) deviceSn else ipv4Address),
                brand = brand,
                category = category,
                channelCount = channels,
                model = if (deviceDescription.isNotBlank()) deviceDescription else "Hikvision Device",
                serialNumber = deviceSn,
                macAddress = mac,
                ipv4Address = ipv4Address,
                ipv4SubnetMask = ipv4SubnetMask,
                ipv4Gateway = ipv4Gateway,
                httpPort = finalHttpPort,
                sdkPort = finalSdkPort,
                firmwareVersion = softwareVersion,
                rawProtocol = "SADP",
                isActivated = isActivated,
                verifiedOpenPorts = setOfNotNull(finalHttpPort, finalSdkPort, 554)
            )
        } catch (e: Exception) {
            return null
        }
    }

    private fun mergeDevices(primary: CameraDevice?, secondary: CameraDevice?): CameraDevice? {
        if (primary == null) return secondary
        if (secondary == null) return primary

        val mac = if (primary.macAddress.isNotBlank()) primary.macAddress else secondary.macAddress
        val serial = if (primary.serialNumber.isNotBlank()) primary.serialNumber else secondary.serialNumber
        val model = if (primary.model != "Dahua Device" && primary.model.isNotBlank()) primary.model else secondary.model

        val isAuthoritativePrimary = primary.rawProtocol in setOf("SADP", "DHIP", "DHIP/NETSDK")
        val isAuthoritativeSecondary = secondary.rawProtocol in setOf("SADP", "DHIP", "DHIP/NETSDK")
        val mergedActivated = when {
            isAuthoritativePrimary && isAuthoritativeSecondary -> primary.isActivated && secondary.isActivated
            isAuthoritativePrimary && !isAuthoritativeSecondary -> primary.isActivated
            !isAuthoritativePrimary && isAuthoritativeSecondary -> secondary.isActivated
            !primary.isActivated || !secondary.isActivated -> false
            else -> true
        }
        return primary.copy(
            id = if (mac.isNotBlank()) mac else (if (serial.isNotBlank()) serial else primary.ipv4Address),
            macAddress = mac,
            serialNumber = serial,
            model = model,
            isActivated = mergedActivated
        )
    }
}
