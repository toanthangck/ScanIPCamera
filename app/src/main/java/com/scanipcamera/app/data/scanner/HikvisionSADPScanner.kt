package com.scanipcamera.app.data.scanner

import android.util.Log
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.DeviceCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.UUID

class HikvisionSADPScanner {

    companion object {
        private const val TAG = "HikvisionSADPScanner"
        const val SADP_PORT = 37020
        const val SADP_MULTICAST_GROUP = "239.255.255.250"
        private const val BUFFER_SIZE = 4096
    }

    suspend fun scan(
        timeoutMs: Int = 3000,
        broadcastAddresses: List<InetAddress>,
        onDeviceFound: (CameraDevice) -> Unit
    ) = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 400 // Short read timeout per cycle
            }

            // SADP Probe XML message
            val uuid = UUID.randomUUID().toString()
            val probeXml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
                    "<Probe>" +
                    "<Uuid>$uuid</Uuid>" +
                    "<Types>inquiry</Types>" +
                    "</Probe>"
            val probeBytes = probeXml.toByteArray(Charsets.UTF_8)

            // 1. Send to SADP Multicast group
            try {
                val multicastGroup = InetAddress.getByName(SADP_MULTICAST_GROUP)
                val multicastPacket = DatagramPacket(probeBytes, probeBytes.size, multicastGroup, SADP_PORT)
                socket.send(multicastPacket)
            } catch (e: Exception) {
                Log.w(TAG, "Failed sending to multicast group: ${e.message}")
            }

            // 2. Also send to all local broadcast addresses
            val targets = (broadcastAddresses + InetAddress.getByName("255.255.255.255")).distinct()
            for (broadcastAddr in targets) {
                try {
                    val broadcastPacket = DatagramPacket(probeBytes, probeBytes.size, broadcastAddr, SADP_PORT)
                    socket.send(broadcastPacket)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed sending to broadcast ${broadcastAddr.hostAddress}: ${e.message}")
                }
            }

            // Listen for responses until total timeout expires
            val startTime = System.currentTimeMillis()
            val receiveBuffer = ByteArray(BUFFER_SIZE)

            while (System.currentTimeMillis() - startTime < timeoutMs) {
                val packet = DatagramPacket(receiveBuffer, receiveBuffer.size)
                try {
                    socket.receive(packet)
                    val responseStr = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val device = parseSadpResponse(responseStr, packet.address.hostAddress ?: "", uuid)
                    if (device != null) {
                        onDeviceFound(device)
                    }
                } catch (e: SocketTimeoutException) {
                    // Timeout hit for this receive call, loop continues until overall timeout
                } catch (e: Exception) {
                    Log.e(TAG, "Error receiving SADP packet: ${e.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "SADP Scan failed", e)
        } finally {
            socket?.close()
        }
    }

    private fun parseSadpResponse(xml: String, fallbackIp: String, probeUuid: String = ""): CameraDevice? {
        // Bỏ qua gói Probe của chính mình bị phản hồi lại (loopback multicast/broadcast)
        if (xml.contains("<Probe>") && !xml.contains("<ProbeMatch")) return null
        if (probeUuid.isNotBlank() && !xml.contains("<ProbeMatch") && xml.contains(probeUuid)) return null
        if (!xml.contains("<ProbeMatch") && !xml.contains("<Types>inquiry</Types>")) {
            return null
        }

        try {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = false
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var eventType = parser.eventType
            var currentTag = ""

            var deviceDescription = ""
            var deviceType = ""
            var deviceSn = ""
            var ipv4Address = ""
            var ipv4SubnetMask = "255.255.255.0"
            var ipv4Gateway = ""
            var commandPort = 8000
            var httpPort = 80
            var rtspPort = 554
            var mac = ""
            var softwareVersion = ""
            var isActivated = true
            var isDhcp = false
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
                                "devicetype" -> deviceType = text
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
                                "rtspport", "rtsp" -> {
                                    val p = text.toIntOrNull()
                                    if (p != null && p > 0) rtspPort = p
                                }
                                "mac" -> mac = text.uppercase().replace("-", ":")
                                "softwareversion" -> softwareVersion = text
                                "activated" -> isActivated = text.equals("true", ignoreCase = true)
                                "dhcp" -> isDhcp = text.equals("true", ignoreCase = true)
                                "digitalchannelnum" -> digitalChannels = text.toIntOrNull() ?: 0
                                "analogchannelnum" -> analogChannels = text.toIntOrNull() ?: 0
                            }
                        }
                    }
                }
                eventType = parser.next()
            }

            val finalIp = if (ipv4Address.isNotBlank()) ipv4Address else fallbackIp
            val modelName = when {
                deviceDescription.isNotBlank() -> deviceDescription
                deviceType.isNotBlank() -> deviceType
                else -> "Hikvision Camera"
            }

            val detectedBrand = DeviceBrand.fromModelOrVendor(modelName + " " + deviceSn)
            val brand = when {
                detectedBrand != DeviceBrand.UNKNOWN -> detectedBrand
                modelName.contains("EZVIZ", ignoreCase = true) || deviceSn.contains("EZVIZ", ignoreCase = true) -> DeviceBrand.EZVIZ
                else -> DeviceBrand.HIKVISION
            }

            var (category, channels) = CameraDevice.detectCategoryAndChannels(modelName, deviceDescription)
            val totalSadpChannels = digitalChannels + analogChannels
            if (totalSadpChannels > 0) {
                channels = totalSadpChannels
                if (channels > 1 && category == DeviceCategory.CAMERA) {
                    category = if (analogChannels > 0) DeviceCategory.DVR else DeviceCategory.NVR
                }
            }

            // CRITICAL: Ensure web port and SDK port are distinct and correct!
            // In Hikvision:
            // SDK port is CommandPort (standard default 8000).
            // Web port is HttpPort (standard default 80).
            // Web port is NEVER 8000 (which is the SDK CommandPort).
            val finalSdkPort = if (commandPort > 0) commandPort else 8000
            val finalHttpPort = if (httpPort > 0 && httpPort != finalSdkPort && httpPort != 37777 && httpPort != 34567) httpPort else 80

            return CameraDevice(
                id = if (mac.isNotBlank()) mac else UUID.randomUUID().toString(),
                brand = brand,
                category = category,
                channelCount = channels,
                model = modelName,
                serialNumber = deviceSn,
                macAddress = mac,
                ipv4Address = finalIp,
                ipv4SubnetMask = ipv4SubnetMask,
                ipv4Gateway = ipv4Gateway,
                isDhcpEnabled = isDhcp,
                isActivated = isActivated,
                httpPort = finalHttpPort,
                sdkPort = finalSdkPort,
                rtspPort = rtspPort,
                firmwareVersion = softwareVersion,
                rawProtocol = "SADP",
                verifiedOpenPorts = setOfNotNull(finalHttpPort, finalSdkPort, rtspPort)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing SADP response XML", e)
            return null
        }
    }
}

/**
 * Tìm lại một thiết bị Hikvision/EZVIZ theo MAC (hoặc IP) bằng SADP để kiểm tra trạng thái thật
 * sau khi kích hoạt / đổi IP.
 */
suspend fun HikvisionSADPScanner.findDevice(mac: String, ip: String = "", timeoutMs: Int = 2500): CameraDevice? {
    val wantMac = mac.trim().lowercase().replace("-", ":")
    var found: CameraDevice? = null
    scan(timeoutMs, emptyList()) { dev ->
        val devMac = dev.macAddress.trim().lowercase().replace("-", ":")
        if ((wantMac.isNotBlank() && devMac == wantMac) || (wantMac.isBlank() && ip.isNotBlank() && dev.ipv4Address == ip)) {
            found = dev
        }
    }
    return found
}
