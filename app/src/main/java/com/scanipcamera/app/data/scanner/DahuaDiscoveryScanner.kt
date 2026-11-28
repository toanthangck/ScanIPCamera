package com.scanipcamera.app.data.scanner

import android.util.Log
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DahuaDiscoveryScanner(private val networkInterface: NetworkInterface? = null) {

    companion object {
        private const val TAG = "DahuaDiscoveryScanner"
        const val DAHUA_PORT = 37810
        const val DAHUA_MULTICAST_GROUP = "239.255.255.251"
        private const val BUFFER_SIZE = 8192

        /**
         * Construct the proprietary 32-byte binary DHIP header prepended to JSON queries.
         */
        fun buildDhipPacket(jsonString: String): ByteArray {
            val jsonBytes = jsonString.toByteArray(Charsets.UTF_8)
            val jsonLen = jsonBytes.size
            val header = ByteBuffer.allocate(32).apply {
                order(ByteOrder.LITTLE_ENDIAN)
                putInt(0x20) // Header length: 32 bytes (0x20)
                order(ByteOrder.BIG_ENDIAN)
                put("DHIP".toByteArray(Charsets.US_ASCII)) // Protocol Magic
                order(ByteOrder.LITTLE_ENDIAN)
                putLong(0L) // Session ID (4 bytes) + Request ID (4 bytes)
                putInt(jsonLen) // Total length
                putInt(0) // Fragment index
                putInt(jsonLen) // Message length
                putInt(0) // Data length
            }.array()

            val packet = ByteArray(header.size + jsonBytes.size)
            System.arraycopy(header, 0, packet, 0, header.size)
            System.arraycopy(jsonBytes, 0, packet, header.size, jsonBytes.size)
            return packet
        }

        /**
         * Giải mã payload của gói tin Dahua: bỏ qua header nhị phân DHIP 32 byte nếu có
         * (header chứa các trường độ dài có thể trùng byte '{' làm lệch vị trí JSON).
         */
        fun decodePacketPayload(data: ByteArray, offset: Int, length: Int): String {
            val hasDhipHeader = length > 32 &&
                data[offset + 4] == 'D'.code.toByte() && data[offset + 5] == 'H'.code.toByte() &&
                data[offset + 6] == 'I'.code.toByte() && data[offset + 7] == 'P'.code.toByte()
            val skip = if (hasDhipHeader) 32 else 0
            return String(data, offset + skip, length - skip, Charsets.UTF_8)
        }

        /**
         * Recursively searches for the first non-blank value matching any of the given keys in a JSONObject.
         */
        fun findValueInJson(obj: Any?, vararg keys: String): String {
            if (obj == null) return ""
            if (obj is JSONObject) {
                for (key in keys) {
                    if (obj.has(key)) {
                        val v = obj.optString(key)
                        if (v.isNotBlank() && v != "null") return v.trim()
                    }
                }
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    for (key in keys) {
                        if (k.equals(key, ignoreCase = true)) {
                            val v = obj.optString(k)
                            if (v.isNotBlank() && v != "null") return v.trim()
                        }
                    }
                    val child = obj.opt(k)
                    val res = findValueInJson(child, *keys)
                    if (res.isNotBlank()) return res
                }
            } else if (obj is JSONArray) {
                for (i in 0 until obj.length()) {
                    val res = findValueInJson(obj.opt(i), *keys)
                    if (res.isNotBlank()) return res
                }
            }
            return ""
        }

        /**
         * Extract port from modern Dahua "services" array: [{"name":"HTTP","port":88},{"name":"TCP","port":37777},{"name":"RTSP","port":554}]
         */
        fun extractServicePort(obj: Any?, vararg serviceNames: String): Int? {
            if (obj == null) return null
            if (obj is JSONObject) {
                val it = obj.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    if (k.equals("services", ignoreCase = true) || k.equals("service", ignoreCase = true) || k.equals("ports", ignoreCase = true)) {
                        val arr = obj.optJSONArray(k)
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                val name = item.optString("name", item.optString("Name", item.optString("type", "")))
                                if (serviceNames.any { it.equals(name, ignoreCase = true) }) {
                                    val port = item.optInt("port", item.optInt("Port", item.optInt("value", 0)))
                                    if (port > 0) return port
                                }
                            }
                        }
                    }
                    val child = obj.opt(k)
                    val res = extractServicePort(child, *serviceNames)
                    if (res != null) return res
                }
            } else if (obj is JSONArray) {
                for (i in 0 until obj.length()) {
                    val res = extractServicePort(obj.opt(i), *serviceNames)
                    if (res != null) return res
                }
            }
            return null
        }
    }

    suspend fun scan(
        timeoutMs: Int = 3500,
        broadcastAddresses: List<InetAddress>,
        onDeviceFound: (CameraDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = try {
                MulticastSocket(DAHUA_PORT).apply {
                    reuseAddress = true
                    broadcast = true
                    soTimeout = 350
                    if (networkInterface != null) {
                        try {
                            setNetworkInterface(networkInterface)
                            joinGroup(InetSocketAddress(InetAddress.getByName(DAHUA_MULTICAST_GROUP), DAHUA_PORT), networkInterface)
                        } catch (e: Exception) {
                            Log.v(TAG, "Join multicast with interface failed: ${e.message}")
                            try { joinGroup(InetAddress.getByName(DAHUA_MULTICAST_GROUP)) } catch (ignored: Exception) {}
                        }
                    } else {
                        try { joinGroup(InetAddress.getByName(DAHUA_MULTICAST_GROUP)) } catch (ignored: Exception) {}
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Port $DAHUA_PORT busy or restricted, using ephemeral socket: ${e.message}")
                DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 350
                }
            }

            val localPort = socket.localPort

            // Payloads:
            // 1. Binary DHIP Header + DHDiscover.search (The official ConfigTool protocol)
            val dhipQuery = "{\"method\":\"DHDiscover.search\",\"params\":{\"mac\":\"\",\"uni\":1}}"
            val dhipBinaryPacket = buildDhipPacket(dhipQuery)

            // 2. Plain JSON DHDiscover.search
            val plainDhipPacket = dhipQuery.toByteArray(Charsets.UTF_8)

            // 3. Plain JSON client.search with ephemeral local port for unicast response
            val clientSearchWithPort = "{\"method\":\"client.search\",\"params\":{\"mac\":\"\",\"uniPort\":$localPort}}"
            val clientSearchWithPortBytes = clientSearchWithPort.toByteArray(Charsets.UTF_8)

            // 4. Plain JSON client.search
            val clientSearchBytes = "{\"method\":\"client.search\",\"params\":{\"mac\":\"\"}}".toByteArray(Charsets.UTF_8)

            val packetsToSend = listOf(
                dhipBinaryPacket,
                plainDhipPacket,
                clientSearchWithPortBytes,
                clientSearchBytes
            )

            // Multicast destination
            try {
                val group = InetAddress.getByName(DAHUA_MULTICAST_GROUP)
                for (bytes in packetsToSend) {
                    socket.send(DatagramPacket(bytes, bytes.size, group, DAHUA_PORT))
                }
            } catch (e: Exception) {
                Log.w(TAG, "Dahua multicast send error: ${e.message}")
            }

            // Broadcast destinations (Global 255.255.255.255 and Subnet Broadcasts)
            val targets = (broadcastAddresses + InetAddress.getByName("255.255.255.255")).distinct()
            for (broadcastAddr in targets) {
                for (bytes in packetsToSend) {
                    try {
                        socket.send(DatagramPacket(bytes, bytes.size, broadcastAddr, DAHUA_PORT))
                    } catch (e: Exception) {
                        Log.v(TAG, "Dahua broadcast send error to ${broadcastAddr.hostAddress}: ${e.message}")
                    }
                }
            }

            // Listen for responses
            val startTime = System.currentTimeMillis()
            val receiveBuffer = ByteArray(BUFFER_SIZE)

            while (System.currentTimeMillis() - startTime < timeoutMs) {
                val packet = DatagramPacket(receiveBuffer, receiveBuffer.size)
                try {
                    socket.receive(packet)
                    val responseStr = decodePacketPayload(packet.data, packet.offset, packet.length)
                    val hostIp = packet.address?.hostAddress ?: ""
                    val device = parseDahuaPacket(responseStr, hostIp)
                    if (device != null) {
                        onDeviceFound(device)
                    }
                } catch (e: SocketTimeoutException) {
                    // Normal timeout per read cycle
                } catch (e: Exception) {
                    Log.v(TAG, "Dahua receive error: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Dahua discovery scan failed", e)
        } finally {
            socket?.close()
        }
    }

    /**
     * Parses a Dahua discovery packet (both binary framed and plain JSON) to extract device details.
     */
    fun parseDahuaPacket(response: String, fallbackIp: String): CameraDevice? {
        try {
            val jsonStartIndex = response.indexOf('{')
            if (jsonStartIndex == -1) return null
            val jsonStr = response.substring(jsonStartIndex)
            val root = JSONObject(jsonStr)

            // CRITICAL FIX: Ignore outgoing search queries reflected back (broadcast loopback / echo)
            val method = root.optString("method")
            if (method.equals("client.search", ignoreCase = true) ||
                method.equals("DHDiscover.search", ignoreCase = true) ||
                method.startsWith("client.search") ||
                method.startsWith("DHDiscover.search")
            ) {
                return null
            }

            // Recursive extraction guarantees fields are found in any firmware format
            val hostIp = findValueInJson(root, "HostIP", "IPAddress", "ip", "HostIp").ifBlank { fallbackIp }
            if (hostIp.isBlank()) return null

            var mac = findValueInJson(root, "MACAddress", "MacAddress", "MAC", "mac", "macAddress", "Mac")
                .uppercase().replace("-", ":")

            val serialNo = findValueInJson(root, "SerialNo", "serialNo", "SN", "sn", "serialNumber", "deviceSN")
            val machineName = findValueInJson(root, "DeviceType", "deviceType", "MachineName", "machineName", "model", "Model")
                .ifBlank { "Dahua Device" }

            // CRITICAL FIX: Must have real hardware identity (MAC address or Serial number)
            // Empty queries reflected back do NOT have real MAC or Serial
            if (mac.isBlank() && serialNo.isBlank()) {
                return null
            }

            val gateway = findValueInJson(root, "GateWay", "Gateway", "gateway")
            val subnetMask = findValueInJson(root, "SubnetMask", "subnetMask").ifBlank { "255.255.255.0" }

            // Extract real ports from services array or top-level keys (handles custom web port)
            val serviceHttpPort = extractServicePort(root, "HTTP", "WEB")
            val serviceSdkPort = extractServicePort(root, "TCP", "SDK")
            val serviceRtspPort = extractServicePort(root, "RTSP")

            val httpPortStr = findValueInJson(root, "HttpPort", "httpPort", "HTTPPort", "httpport", "webPort", "WebPort", "web_port", "RemoteHttpPort")
            val httpPort = serviceHttpPort ?: httpPortStr.toIntOrNull() ?: 80

            val sdkPortStr = findValueInJson(root, "Port", "TCPPort", "tcpPort", "TCP_Port", "tcp_port", "sdkPort")
            val sdkPort = serviceSdkPort ?: sdkPortStr.toIntOrNull() ?: 37777

            val rtspPortStr = findValueInJson(root, "RtspPort", "rtspPort", "RTSPPort", "rtsp_port")
            val rtspPort = serviceRtspPort ?: rtspPortStr.toIntOrNull() ?: 554

            val version = findValueInJson(root, "Version", "version", "SoftwareVersion")
            val dhcpVal = findValueInJson(root, "dhcp", "DHCP")
            val isDhcp = (dhcpVal.equals("true", ignoreCase = true) || dhcpVal == "1")

            // Trạng thái kích hoạt: chỉ dựa vào 2 bit thấp của trường Init/InitStatus
            // (1 = chưa khởi tạo, 2 = đã khởi tạo, 0 = đời cũ). Xem DahuaNetSdkManager.isActivatedFromInitStatus.
            // KHÔNG dùng UnLoginFuncMask: bit0 của nó là "hỗ trợ cấu hình Wi-Fi khi chưa đăng nhập",
            // camera IMOU Wi-Fi luôn bật bit này → trước đây bị báo nhầm "chưa kích hoạt".
            val initStatusStr = findValueInJson(root, "InitStatus", "byInitStatus", "initStatus")
            val initStr = findValueInJson(root, "Init", "init")
            val isActivated = when {
                initStatusStr.equals("false", ignoreCase = true) -> false
                initStatusStr.equals("true", ignoreCase = true) -> true
                initStatusStr.toIntOrNull() != null ->
                    DahuaNetSdkManager.isActivatedFromInitStatus(initStatusStr.toInt())
                initStr.toIntOrNull() != null ->
                    DahuaNetSdkManager.isActivatedFromInitStatus(initStr.toInt())
                else -> true
            }

            var brand = DeviceBrand.fromModelOrVendor("$machineName $serialNo $mac")
            if (brand == DeviceBrand.UNKNOWN || brand == DeviceBrand.ONVIF) {
                val macBrand = DeviceBrand.fromMacAddress(mac)
                brand = if (macBrand != DeviceBrand.UNKNOWN) macBrand else DeviceBrand.DAHUA
            }
            val (category, channels) = CameraDevice.detectCategoryAndChannels(machineName, serialNo)

            return CameraDevice(
                id = if (mac.isNotBlank()) mac else (if (serialNo.isNotBlank()) serialNo else hostIp),
                brand = brand,
                category = category,
                channelCount = channels,
                model = machineName,
                serialNumber = serialNo,
                macAddress = mac,
                ipv4Address = hostIp,
                ipv4SubnetMask = subnetMask,
                ipv4Gateway = gateway,
                isDhcpEnabled = isDhcp,
                isActivated = isActivated,
                httpPort = httpPort,
                sdkPort = sdkPort,
                rtspPort = rtspPort,
                firmwareVersion = version,
                rawProtocol = "DHIP"
            )
        } catch (e: Exception) {
            Log.v(TAG, "Error parsing Dahua JSON: ${e.message}")
            return null
        }
    }
}
