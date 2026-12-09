package com.scanipcamera.app.data.config

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

// Data models for Camera Settings
data class CameraImageSettings(
    val brightness: Int = 50, // 0..100
    val contrast: Int = 50,   // 0..100
    val saturation: Int = 50, // 0..100
    val sharpness: Int = 50,  // 0..100
    val wdrMode: String = "Off", // "Off", "WDR", "BLC", "HLC"
    val wdrLevel: Int = 50,      // 0..100
    val dayNightMode: String = "Auto", // "Auto", "Color", "Night"
    val mirror: Boolean = false,
    val flip: Boolean = false
)

data class CameraVideoSettings(
    val resolution: String = "1920x1080", // "2560x1440", "1920x1080", "1280x720"
    val fps: Int = 25,
    val codec: String = "H.265", // "H.265", "H.264", "H.265+"
    val bitrateKbps: Int = 2048
)

data class CameraTimeSettings(
    val ntpEnabled: Boolean = true,
    val ntpServer: String = "pool.ntp.org",
    val ntpPort: Int = 123,
    val timezone: String = "GMT+7",
    val cameraTime: String = ""
)

data class DeviceTimeInfo(
    val localTime: String = "",
    val timezone: String = "GMT+7",
    val isGmt7: Boolean = true,
    val ntpEnabled: Boolean = false,
    val ntpServer: String = "vn.pool.ntp.org"
)

data class CameraFullSettings(
    val image: CameraImageSettings = CameraImageSettings(),
    val video: CameraVideoSettings = CameraVideoSettings(),
    val time: CameraTimeSettings = CameraTimeSettings(),
    val cameraName: String = ""
)

class CameraConfigService {

    companion object {
        private const val TAG = "CameraConfigService"
        private const val TIMEOUT_MS = 4000
    }

    /**
     * Compute HTTP Digest Authorization header (RFC 2617)
     */
    private fun computeDigestHeader(
        method: String,
        uri: String,
        authHeader: String,
        user: String,
        pass: String
    ): String {
        fun md5(s: String): String {
            val md = MessageDigest.getInstance("MD5")
            val digest = md.digest(s.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun extractParam(key: String): String {
            val quoted = Regex("""$key\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(authHeader)?.groups?.get(1)?.value
            if (quoted != null) return quoted.trim()
            val unquoted = Regex("""$key\s*=\s*([^,\s]+)""", RegexOption.IGNORE_CASE).find(authHeader)?.groups?.get(1)?.value
            return (unquoted ?: "").trim()
        }

        val realm = extractParam("realm")
        val nonce = extractParam("nonce")
        val qop = extractParam("qop")
        val opaque = extractParam("opaque")
        val algorithm = extractParam("algorithm").ifEmpty { "MD5" }

        val ha1 = md5("$user:$realm:$pass")
        val ha2 = md5("$method:$uri")
        val cnonce = UUID.randomUUID().toString().replace("-", "").take(16)
        val nc = "00000001"

        val hasQop = qop.isNotEmpty() && qop.contains("auth", ignoreCase = true)
        val response = if (hasQop) {
            md5("$ha1:$nonce:$nc:$cnonce:auth:$ha2")
        } else {
            md5("$ha1:$nonce:$ha2")
        }

        val sb = StringBuilder("Digest ")
        sb.append("username=\"$user\", ")
        sb.append("realm=\"$realm\", ")
        sb.append("nonce=\"$nonce\", ")
        sb.append("uri=\"$uri\", ")
        if (hasQop) {
            sb.append("cnonce=\"$cnonce\", ")
            sb.append("nc=$nc, ")
            sb.append("qop=auth, ")
        }
        sb.append("response=\"$response\"")
        if (opaque.isNotEmpty()) {
            sb.append(", opaque=\"$opaque\"")
        }
        if (algorithm.isNotEmpty() && !algorithm.equals("MD5", ignoreCase = true)) {
            sb.append(", algorithm=$algorithm")
        }
        return sb.toString()
    }

    /**
     * Send HTTP request with Basic/Digest authentication support
     */
    internal fun sendHttpRequest(
        urlString: String,
        method: String = "GET",
        payload: String? = null,
        user: String = "admin",
        pass: String = "admin123"
    ): Result<String> {
        return try {
            val url = URL(urlString)
            val uriPath = url.file.ifEmpty { "/" }

            // 1. Send clean probe first
            var conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                setRequestProperty("Accept", "*/*")
                if (payload != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                }
            }

            if (payload != null) {
                conn.outputStream.use { os ->
                    os.write(payload.toByteArray(Charsets.UTF_8))
                    os.flush()
                }
            }

            var responseCode = conn.responseCode

            // 2. If 401, handle challenge
            if (responseCode == 401) {
                // Thiết bị có thể gửi nhiều challenge (Basic + Digest): chọn đúng challenge Digest,
                // không gộp chung (gộp lại sẽ lấy nhầm realm của Basic → luôn 401)
                val challenges = conn.headerFields.entries
                    .filter { it.key?.equals("WWW-Authenticate", ignoreCase = true) == true }
                    .flatMap { it.value ?: emptyList() }
                val authHeader = challenges.firstOrNull { it.trimStart().startsWith("Digest", ignoreCase = true) }
                    ?: challenges.firstOrNull()
                    ?: conn.getHeaderField("WWW-Authenticate") ?: ""

                try { conn.errorStream?.readBytes(); conn.errorStream?.close() } catch (ignored: Exception) {}
                conn.disconnect()

                if (authHeader.contains("Digest", ignoreCase = true)) {
                    val digestHeader = computeDigestHeader(method, uriPath, authHeader, user, pass)
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = method
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                        setRequestProperty("Accept", "*/*")
                        setRequestProperty("Authorization", digestHeader)
                        if (payload != null) {
                            doOutput = true
                            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                        }
                    }
                    if (payload != null) {
                        conn.outputStream.use { os ->
                            os.write(payload.toByteArray(Charsets.UTF_8))
                            os.flush()
                        }
                    }
                    responseCode = conn.responseCode
                } else {
                    val basicAuth = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = method
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                        setRequestProperty("Accept", "*/*")
                        setRequestProperty("Authorization", "Basic $basicAuth")
                        if (payload != null) {
                            doOutput = true
                            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                        }
                    }
                    if (payload != null) {
                        conn.outputStream.use { os ->
                            os.write(payload.toByteArray(Charsets.UTF_8))
                            os.flush()
                        }
                    }
                    responseCode = conn.responseCode
                }
            }

            val isSuccess = responseCode in 200..299
            val stream = if (isSuccess) conn.inputStream else conn.errorStream ?: conn.inputStream
            val response = BufferedReader(InputStreamReader(stream)).use { it.readText() }

            if (isSuccess) {
                Result.success(response)
            } else {
                Result.failure(Exception("HTTP $responseCode: $response"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Read full HTTP or raw binary response from a raw TCP socket.
     * Automatically handles missing HTTP status lines (HTTP 0.9 or direct JPEG streams like Dahua JFIF)
     * and stops reading as soon as the complete JPEG frame (EOI: 0xFF, 0xD9) or Content-Length is reached.
     */
    private fun readSocketResponse(inputStream: java.io.InputStream): ByteArray {
        val buffer = ByteArrayOutputStream()
        val temp = ByteArray(8192)
        var contentLength = -1
        var headerEnded = false
        var headerEndIndex = -1

        try {
            while (true) {
                val bytesRead = inputStream.read(temp)
                if (bytesRead == -1) break
                buffer.write(temp, 0, bytesRead)
                val currentBytes = buffer.toByteArray()

                if (!headerEnded) {
                    // Check if stream is raw JPEG without any HTTP headers (starts with SOI 0xFF, 0xD8)
                    if (currentBytes.size >= 2 && (currentBytes[0].toInt() and 0xFF) == 0xFF && (currentBytes[1].toInt() and 0xFF) == 0xD8) {
                        headerEnded = true
                    } else {
                        // Look for \r\n\r\n
                        val idx = findSubArray(currentBytes, byteArrayOf(13, 10, 13, 10))
                        if (idx != -1) {
                            headerEnded = true
                            headerEndIndex = idx + 4
                            val headerText = String(currentBytes, 0, idx, Charsets.ISO_8859_1)
                            for (line in headerText.lineSequence()) {
                                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: -1
                                }
                            }
                        }
                    }
                }

                if (headerEnded) {
                    // 1. If content-length was specified and we have received it all
                    if (contentLength > 0 && headerEndIndex > 0) {
                        if (currentBytes.size >= headerEndIndex + contentLength) {
                            return currentBytes
                        }
                    }
                    // 2. If this is a JPEG payload and we hit EOI (0xFF, 0xD9)
                    if (currentBytes.size > 200) {
                        val lastCheckStart = maxOf(0, currentBytes.size - 512)
                        for (i in (currentBytes.size - 2) downTo lastCheckStart) {
                            if ((currentBytes[i].toInt() and 0xFF) == 0xFF && (currentBytes[i + 1].toInt() and 0xFF) == 0xD9) {
                                return currentBytes.copyOfRange(0, i + 2)
                            }
                        }
                    }
                }
            }
        } catch (ignored: Exception) {
            // Socket timeout or closed, return accumulated bytes
        }
        return buffer.toByteArray()
    }

    private fun findSubArray(source: ByteArray, target: ByteArray): Int {
        if (target.isEmpty() || source.size < target.size) return -1
        for (i in 0..source.size - target.size) {
            var match = true
            for (j in target.indices) {
                if (source[i + j] != target[j]) {
                    match = false
                    break
                }
            }
            if (match) return i
        }
        return -1
    }

    /**
     * Extract JPEG frame from raw byte stream (handles multipart MJPEG or padded headers)
     */
    private fun extractJpegBytes(data: ByteArray): ByteArray {
        var start = -1
        for (i in 0 until data.size - 1) {
            if ((data[i].toInt() and 0xFF) == 0xFF && (data[i + 1].toInt() and 0xFF) == 0xD8) {
                start = i
                break
            }
        }
        if (start < 0) return data
        var end = data.size
        for (i in (data.size - 2) downTo start) {
            if ((data[i].toInt() and 0xFF) == 0xFF && (data[i + 1].toInt() and 0xFF) == 0xD9) {
                end = i + 2
                break
            }
        }
        return if (start == 0 && end == data.size) data else data.copyOfRange(start, end)
    }

    /**
     * Fetch raw image bytes from camera with Basic/Digest authentication using direct Socket.
     * Completely avoids OkHttp/HttpURLConnection ProtocolException when camera streams raw JPEG (JFIF).
     */
    private fun fetchImageBytes(
        urlString: String,
        user: String,
        pass: String
    ): Result<ByteArray> {
        return try {
            val url = URL(urlString)
            val host = url.host
            val port = if (url.port > 0) url.port else 80
            val uriPath = if (url.query != null) "${url.path}?${url.query}" else url.path.ifEmpty { "/" }

            // 1. Probe Socket connection without credentials
            val req1 = "GET $uriPath HTTP/1.1\r\n" +
                    "Host: $host:$port\r\n" +
                    "User-Agent: Mozilla/5.0 (Linux; Android 14)\r\n" +
                    "Accept: image/jpeg,image/*,*/*\r\n" +
                    "Connection: close\r\n\r\n"
            val res1Bytes = Socket().use { socket1 ->
                socket1.connect(InetSocketAddress(host, port), 3500)
                socket1.soTimeout = 4000
                socket1.getOutputStream().apply {
                    write(req1.toByteArray(Charsets.UTF_8))
                    flush()
                }
                readSocketResponse(socket1.getInputStream())
            }

            // If 200 OK or directly JPEG without auth
            val cleanJpeg1 = extractJpegBytes(res1Bytes)
            if (cleanJpeg1.size > 200 && (cleanJpeg1[0].toInt() and 0xFF) == 0xFF && (cleanJpeg1[1].toInt() and 0xFF) == 0xD8) {
                return Result.success(cleanJpeg1)
            }

            // Check if 401 Unauthorized Challenge
            val headerText1 = String(res1Bytes, 0, minOf(res1Bytes.size, 2048), Charsets.ISO_8859_1)
            if (headerText1.contains("401")) {
                if (user.isBlank() && pass.isBlank()) {
                    return Result.failure(Exception("Thiết bị yêu cầu mật khẩu (HTTP 401)"))
                }

                val challenges = headerText1.lineSequence()
                    .filter { it.startsWith("WWW-Authenticate:", ignoreCase = true) }
                    .map { it.substringAfter(":").trim() }
                    .toList()
                val authHeader = challenges.firstOrNull { it.startsWith("Digest", ignoreCase = true) }
                    ?: challenges.firstOrNull() ?: ""

                val authLine = if (authHeader.contains("Digest", ignoreCase = true)) {
                    val digestHeader = computeDigestHeader("GET", uriPath, authHeader, user, pass)
                    "Authorization: $digestHeader\r\n"
                } else {
                    val basicAuth = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    "Authorization: Basic $basicAuth\r\n"
                }

                // 2. Authenticated Socket request
                val req2 = "GET $uriPath HTTP/1.1\r\n" +
                        "Host: $host:$port\r\n" +
                        "User-Agent: Mozilla/5.0 (Linux; Android 14)\r\n" +
                        "Accept: image/jpeg,image/*,*/*\r\n" +
                        authLine +
                        "Connection: close\r\n\r\n"
                val res2Bytes = Socket().use { socket2 ->
                    socket2.connect(InetSocketAddress(host, port), 4000)
                    socket2.soTimeout = 5000
                    socket2.getOutputStream().apply {
                        write(req2.toByteArray(Charsets.UTF_8))
                        flush()
                    }
                    readSocketResponse(socket2.getInputStream())
                }

                val cleanJpeg2 = extractJpegBytes(res2Bytes)
                if (cleanJpeg2.size > 200 && (cleanJpeg2[0].toInt() and 0xFF) == 0xFF && (cleanJpeg2[1].toInt() and 0xFF) == 0xD8) {
                    return Result.success(cleanJpeg2)
                }

                val headerText2 = String(res2Bytes, 0, minOf(res2Bytes.size, 512), Charsets.ISO_8859_1)
                if (headerText2.contains("401")) {
                    return Result.failure(Exception("Sai mật khẩu hoặc tài khoản thiết bị (HTTP 401)"))
                }
                return Result.failure(Exception("Không nhận được dữ liệu ảnh JPEG từ camera"))
            }

            Result.failure(Exception("Phản hồi không hợp lệ từ camera"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Fetch Live Real-Time Snapshot from Camera (Dahua, Hikvision, EZVIZ, IMOU, KBVISION, ONVIF)
     */
    suspend fun fetchCameraSnapshot(
        device: CameraDevice,
        user: String,
        pass: String,
        channel: Int = 1
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        val port = if (device.httpPort > 0) device.httpPort else 80
        val base = "http://${device.ipv4Address}:$port"
        val altBase = if (port == 80) "http://${device.ipv4Address}:8080" else null

        val urls = mutableListOf<String>()

        when (device.brand) {
            DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                urls.add("$base/cgi-bin/snapshot.cgi?channel=$channel")
                urls.add("$base/cgi-bin/snapshot.cgi")
                if (channel == 1) urls.add("$base/cgi-bin/snapshot.cgi?channel=0")
                urls.add("$base/cgi-bin/snapshot.cgi?channel=$channel&type=0")
                for (ch in listOf(1, 2, 3, 4)) {
                    if (ch != channel) {
                        urls.add("$base/cgi-bin/snapshot.cgi?channel=$ch")
                    }
                }
                urls.add("$base/onvif-http/snapshot?channel=$channel")
                urls.add("$base/onvif/snapshot")
            }
            DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                urls.add("$base/ISAPI/Streaming/channels/${channel}01/picture")
                urls.add("$base/ISAPI/Streaming/channels/$channel/picture")
                urls.add("$base/Streaming/channels/${channel}01/picture")
                urls.add("$base/Streaming/channels/$channel/picture")
                urls.add("$base/onvif-http/snapshot?channel=$channel")
                urls.add("$base/onvif/snapshot")
            }
            else -> {
                urls.add("$base/cgi-bin/snapshot.cgi?channel=$channel")
                urls.add("$base/cgi-bin/snapshot.cgi")
                urls.add("$base/ISAPI/Streaming/channels/${channel}01/picture")
                urls.add("$base/ISAPI/Streaming/channels/$channel/picture")
                urls.add("$base/onvif-http/snapshot?channel=$channel")
                urls.add("$base/images/snapshot.jpg")
                urls.add("$base/snapshot.jpg")
                urls.add("$base/webcapture.jpg?command=snap&channel=$channel")
            }
        }

        if (altBase != null) {
            urls.add("$altBase/cgi-bin/snapshot.cgi?channel=$channel")
            urls.add("$altBase/ISAPI/Streaming/channels/${channel}01/picture")
        }

        var lastError = ""
        for (url in urls) {
            val res = fetchImageBytes(url, user, pass)
            if (res.isSuccess) {
                val rawBytes = res.getOrNull()
                if (rawBytes != null && rawBytes.size > 100) {
                    val cleanBytes = extractJpegBytes(rawBytes)
                    val bmp = BitmapFactory.decodeByteArray(cleanBytes, 0, cleanBytes.size)
                    if (bmp != null) {
                        return@withContext Result.success(bmp)
                    }
                }
            } else {
                val err = res.exceptionOrNull()?.message ?: ""
                if (err.contains("401")) {
                    // Password rejected by device! Stop immediately to prevent Dahua account lockout!
                    return@withContext Result.failure(Exception("Sai tài khoản hoặc mật khẩu (HTTP 401). Vui lòng thử mật khẩu khác."))
                }
                if (lastError.isBlank() || lastError.contains("kết nối")) {
                    lastError = err
                }
            }
        }

        val finalMsg = if (lastError.isNotBlank()) {
            "Không thể tải ảnh: $lastError"
        } else {
            "Không thể tải ảnh từ camera. Vui lòng kiểm tra lại mật khẩu hoặc địa chỉ IP."
        }
        Result.failure(Exception(finalMsg))
    }

    /**
     * Read detailed clock, timezone, and NTP configuration status from device
     */
        /**
     * Map Dahua integer timezone index from official NetSDK table to Display String and GMT+7 flag
     */
    fun mapDahuaTimezone(index: Int): Pair<String, Boolean> {
        return when (index) {
            12 -> "GMT+7 (Hà Nội, Băng Cốc)" to true
            13 -> "GMT+8 (Bắc Kinh, Singapore, Đài Bắc)" to false
            0 -> "GMT+0 (Greenwich, London)" to false
            1 -> "GMT+1 (Paris, Berlin, Rome)" to false
            2 -> "GMT+2 (Athens, Cairo, Helsinki)" to false
            3 -> "GMT+3 (Moscow, Baghdad, Riyadh)" to false
            4 -> "GMT+3:30 (Tehran)" to false
            5 -> "GMT+4 (Abu Dhabi, Baku, Tbilisi)" to false
            6 -> "GMT+4:30 (Kabul)" to false
            7 -> "GMT+5 (Islamabad, Karachi, Tashkent)" to false
            8 -> "GMT+5:30 (New Delhi, Mumbai, Colombo)" to false
            9 -> "GMT+5:45 (Kathmandu)" to false
            10 -> "GMT+6 (Dhaka, Almaty, Novosibirsk)" to false
            11 -> "GMT+6:30 (Yangon)" to false
            14 -> "GMT+9 (Tokyo, Seoul)" to false
            15 -> "GMT+9:30 (Adelaide, Darwin)" to false
            16 -> "GMT+10 (Sydney, Melbourne, Guam)" to false
            17 -> "GMT+11 (Solomon Islands, Magadan)" to false
            18 -> "GMT+12 (Auckland, Wellington, Fiji)" to false
            19 -> "GMT+13 (Nuku'alofa)" to false
            20 -> "GMT-1 (Azores, Cape Verde)" to false
            21 -> "GMT-2 (Mid-Atlantic)" to false
            22 -> "GMT-3 (Buenos Aires, Sao Paulo)" to false
            23 -> "GMT-3:30 (Newfoundland)" to false
            24 -> "GMT-4 (Atlantic, Santiago)" to false
            25 -> "GMT-5 (New York, Miami, Toronto)" to false
            26 -> "GMT-6 (Chicago, Dallas, Mexico)" to false
            27 -> "GMT-7 (Denver, Phoenix, Calgary)" to false
            28 -> "GMT-8 (Los Angeles, San Francisco, Vancouver)" to false
            29 -> "GMT-9 (Alaska)" to false
            30 -> "GMT-10 (Hawaii, Honolulu)" to false
            31 -> "GMT-11 (Midway Island, Samoa)" to false
            32 -> "GMT-12 (Eniwetok, Kwajalein)" to false
            else -> "GMT (Mã múi giờ: $index)" to (index == 12)
        }
    }

    /**
     * Read detailed clock, timezone, and NTP configuration status from device
     */
    suspend fun getDetailedDeviceTimeInfo(
        device: CameraDevice,
        user: String,
        pass: String
    ): Result<DeviceTimeInfo> = withContext(Dispatchers.IO) {
        try {
            val httpPort = if (device.httpPort > 0) device.httpPort else 80
            val sdkPort = if (device.sdkPort > 0) device.sdkPort else 37777
            var timeStr = ""
            var tzStr = "GMT+7 (Hà Nội, Băng Cốc)"
            var isGmt7 = true
            var ntpEnabled = false
            var ntpServer = "vn.pool.ntp.org"

            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    // 1. Get Time: First try NetSDK
                    val netSdkRes = com.scanipcamera.app.data.scanner.DahuaNetSdkManager.queryDeviceTime(device.ipv4Address, sdkPort, user, pass)
                    if (netSdkRes.isSuccess) {
                        timeStr = netSdkRes.getOrNull() ?: ""
                    }

                    if (timeStr.isBlank()) {
                        val urlTime = "http://${device.ipv4Address}:$httpPort/cgi-bin/global.cgi?action=getCurrentTime"
                        val resTime = sendHttpRequest(urlTime, "GET", null, user, pass)
                        if (resTime.isSuccess) {
                            val body = resTime.getOrNull() ?: ""
                            val match = Regex("result=(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2})").find(body)
                            if (match != null) timeStr = match.groups[1]!!.value
                        } else if (resTime.exceptionOrNull()?.message?.contains("401") == true) {
                            return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                        }
                    }

                    if (timeStr.isBlank()) {
                        val urlGeneral = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=getConfig&name=General.LocalTime"
                        val resGen = sendHttpRequest(urlGeneral, "GET", null, user, pass)
                        if (resGen.isSuccess) {
                            val body = resGen.getOrNull() ?: ""
                            val match = Regex("table\\.General\\.LocalTime=(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2})").find(body)
                            if (match != null) timeStr = match.groups[1]!!.value
                        } else if (resGen.exceptionOrNull()?.message?.contains("401") == true) {
                            return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                        }
                    }


                    // 3. Get NTP & Timezone config via CGI
                    val urlNtp = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=getConfig&name=NTP"
                    val resNtp = sendHttpRequest(urlNtp, "GET", null, user, pass)
                    if (resNtp.isSuccess) {
                        val body = resNtp.getOrNull() ?: ""
                        ntpEnabled = body.contains("table.NTP.Enable=true", ignoreCase = true)
                        val srvMatch = Regex("table\\.NTP\\.Address=([^\\r\\n]+)").find(body)
                        if (srvMatch != null) {
                            val srv = srvMatch.groups[1]!!.value.trim()
                            if (srv.isNotBlank()) ntpServer = srv
                        }

                        // Check TimeZone Index in NTP
                        val tzMatch = Regex("table\\.NTP\\.TimeZone=(\\d+)").find(body)
                        val tzIndex = tzMatch?.groups?.get(1)?.value?.toIntOrNull()

                        if (body.contains("Bangkok", ignoreCase = true) ||
                            body.contains("Hanoi", ignoreCase = true) ||
                            body.contains("Jakarta", ignoreCase = true) ||
                            body.contains("ICT", ignoreCase = true) ||
                            body.contains("+07:00") ||
                            tzIndex == 12
                        ) {
                            tzStr = "GMT+7 (Hà Nội, Băng Cốc)"
                            isGmt7 = true
                        } else if (tzIndex == 13 || body.contains("Beijing", ignoreCase = true) || body.contains("+08:00") || body.contains("CST", ignoreCase = true)) {
                            tzStr = "GMT+8 (Bắc Kinh, Singapore, Đài Bắc)"
                            isGmt7 = false
                        } else if (tzIndex != null) {
                            val (mappedName, mappedOk) = mapDahuaTimezone(tzIndex)
                            tzStr = mappedName
                            isGmt7 = mappedOk
                        }
                    }

                    // Also check Locales and Locality if timezone not confirmed
                    if (isGmt7) {
                        val urlLocales = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=getConfig&name=Locales"
                        val resLoc = sendHttpRequest(urlLocales, "GET", null, user, pass)
                        if (resLoc.isSuccess) {
                            val locBody = resLoc.getOrNull() ?: ""
                            val locTzMatch = Regex("table\\.Locales\\.TimeZone=(\\d+)").find(locBody)
                            val locTzIndex = locTzMatch?.groups?.get(1)?.value?.toIntOrNull()
                            if (locTzIndex != null) {
                                val (mappedName, mappedOk) = mapDahuaTimezone(locTzIndex)
                                tzStr = mappedName
                                isGmt7 = mappedOk
                            }
                        }
                    }

                    if (timeStr.isNotBlank()) {
                        return@withContext Result.success(DeviceTimeInfo(timeStr, tzStr, isGmt7, ntpEnabled, ntpServer))
                    } else if (resNtp.isFailure && resNtp.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    // 1. Get Time & TimeZone via ISAPI
                    val url = "http://${device.ipv4Address}:$httpPort/ISAPI/System/time"
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    if (res.isSuccess) {
                        val body = res.getOrNull() ?: ""
                        val match = Regex("<localTime>([^<]+)</localTime>").find(body)
                        if (match != null) {
                            val raw = match.groups[1]!!.value.replace("T", " ")
                            timeStr = if (raw.contains("+")) raw.substringBefore("+") else raw
                        }
                        val modeMatch = Regex("<timeMode>([^<]+)</timeMode>").find(body)
                        val timeMode = modeMatch?.groups?.get(1)?.value?.trim() ?: ""
                        ntpEnabled = timeMode.equals("NTP", ignoreCase = true)

                        val tzMatch = Regex("<timeZone>([^<]+)</timeZone>").find(body)
                        val rawTz = tzMatch?.groups?.get(1)?.value?.trim() ?: ""
                        if (rawTz.contains("-07:") || rawTz.contains("-7:") || rawTz.contains("+07:00") || rawTz.contains("GMT+7") || rawTz.contains("Bangkok", ignoreCase = true) || rawTz.contains("Hanoi", ignoreCase = true)) {
                            tzStr = "GMT+7 (Hà Nội, Băng Cốc)"
                            isGmt7 = true
                        } else if (rawTz.contains("-08:") || rawTz.contains("-8:") || rawTz.contains("+08:00") || rawTz.contains("GMT+8") || rawTz.contains("Beijing", ignoreCase = true) || rawTz.contains("CST-8")) {
                            tzStr = "GMT+8 (Bắc Kinh, Trung Quốc)"
                            isGmt7 = false
                        } else if (rawTz.isNotBlank()) {
                            tzStr = rawTz
                            isGmt7 = false
                        }
                    }

                    // 2. Get NTP Server
                    val urlNtp = "http://${device.ipv4Address}:$httpPort/ISAPI/System/time/ntpServers/1"
                    val resNtp = sendHttpRequest(urlNtp, "GET", null, user, pass)
                    if (resNtp.isSuccess) {
                        val ntpBody = resNtp.getOrNull() ?: ""
                        val hostMatch = Regex("<hostName>([^<]+)</hostName>").find(ntpBody)
                        if (hostMatch != null && hostMatch.groups[1]!!.value.isNotBlank()) {
                            ntpServer = hostMatch.groups[1]!!.value.trim()
                        }
                        if (ntpBody.contains("<enabled>true</enabled>")) {
                            ntpEnabled = true
                        }
                    }

                    if (timeStr.isNotBlank()) {
                        return@withContext Result.success(DeviceTimeInfo(timeStr.trim(), tzStr, isGmt7, ntpEnabled, ntpServer))
                    } else if (res.isFailure && res.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }
                }
                else -> {
                    // Try Dahua first, then Hikvision
                    val dUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/global.cgi?action=getCurrentTime"
                    val dRes = sendHttpRequest(dUrl, "GET", null, user, pass)
                    if (dRes.isSuccess) {
                        val body = dRes.getOrNull() ?: ""
                        val match = Regex("result=(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2})").find(body)
                        if (match != null) {
                            return@withContext Result.success(DeviceTimeInfo(match.groups[1]!!.value, "GMT+7 (Hà Nội)", true, true, "vn.pool.ntp.org"))
                        }
                    }
                    val hUrl = "http://${device.ipv4Address}:$httpPort/ISAPI/System/time"
                    val hRes = sendHttpRequest(hUrl, "GET", null, user, pass)
                    if (hRes.isSuccess) {
                        val body = hRes.getOrNull() ?: ""
                        val match = Regex("<localTime>([^<]+)</localTime>").find(body)
                        if (match != null) {
                            val raw = match.groups[1]!!.value.replace("T", " ")
                            val cleanTime = if (raw.contains("+")) raw.substringBefore("+") else raw
                            return@withContext Result.success(DeviceTimeInfo(cleanTime.trim(), "GMT+7 (Hà Nội)", true, true, "vn.pool.ntp.org"))
                        }
                    }
                }
            }
            Result.failure(Exception("Không thể đọc giờ từ thiết bị. Vui lòng kiểm tra lại mật khẩu hoặc địa chỉ IP."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Unified Time Synchronization and NTP + GMT+7 Configuration
     */
    suspend fun syncTimeAndConfigureNtp(
        device: CameraDevice,
        user: String,
        pass: String,
        ntpServer: String = "vn.pool.ntp.org",
        enableNtp: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        val now = Date()
        val dahuaFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(now)
        val hikFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(now)
        val httpPort = if (device.httpPort > 0) device.httpPort else 80
        val sdkPort = if (device.sdkPort > 0) device.sdkPort else 37777

        try {
            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    // 1. Configure NTP and enforce GMT+7 (In Dahua, Index 12 is GMT+7 Bangkok/Hanoi/Jakarta)
                    val ntpUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=setConfig" +
                            "&NTP.Address=$ntpServer&NTP.Port=123&NTP.Enable=$enableNtp&NTP.TimeZone=12&NTP.TimeZoneDesc=Bangkok,+Hanoi,+Jakarta&NTP.UpdatePeriod=60"
                    val ntpRes = sendHttpRequest(ntpUrl, "GET", null, user, pass)
                    // Sai mật khẩu thì dừng ngay: mỗi lệnh tiếp theo đều bị tính là 1 lần nhập sai → camera Dahua khoá tài khoản sau 5 lần
                    if (ntpRes.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }

                    // Also set Locales.TimeZone = 12 (Used by newer Dahua IPC & Imou firmwares)
                    val localesUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=setConfig&Locales.TimeZone=12"
                    sendHttpRequest(localesUrl, "GET", null, user, pass)

                    // Also set Locality.TimeZone = 12
                    val localityUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=setConfig&Locality.TimeZone=12"
                    sendHttpRequest(localityUrl, "GET", null, user, pass)

                    // Also set Time.TimeZone = 12
                    val timeTzUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=setConfig&Time.TimeZone=12"
                    sendHttpRequest(timeTzUrl, "GET", null, user, pass)

                    // 2. Synchronize current phone time directly via NetSDK SetupDeviceTime
                    val netSdkRes = com.scanipcamera.app.data.scanner.DahuaNetSdkManager.syncDeviceTime(device.ipv4Address, sdkPort, user, pass, now)

                    // 3. Configure via Dahua NetSDK SetDevConfig (SDK_DEV_NTP_CFG) with tzIndex = 12
                    //    Chỉ đăng nhập lại khi lần đăng nhập NetSDK trước thành công (tránh thêm lần nhập sai)
                    if (netSdkRes.isSuccess) {
                        com.scanipcamera.app.data.scanner.DahuaNetSdkManager.configureNtpAndTimeZone(
                            ip = device.ipv4Address,
                            port = sdkPort,
                            user = user,
                            pass = pass,
                            ntpServer = ntpServer,
                            enableNtp = enableNtp,
                            tzIndex = 12 // 12 = GMT+7
                        )
                    }

                    // 4. Also send CGI General.LocalTime for firmwares that rely on web config
                    val encodedTime = java.net.URLEncoder.encode(dahuaFormat, "UTF-8")
                    val timeUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=setConfig&General.LocalTime=$encodedTime"
                    val timeRes = sendHttpRequest(timeUrl, "GET", null, user, pass)

                    // Chỉ báo thành công khi giờ thực sự được đặt (NetSDK OK hoặc CGI trả "OK")
                    val timeSet = netSdkRes.isSuccess || timeRes.getOrNull()?.contains("OK") == true
                    if (timeSet) {
                        return@withContext Result.success("Đã đồng bộ giờ ($dahuaFormat), chuyển múi giờ sang GMT+7 (Hà Nội) và ${if (enableNtp) "kích hoạt NTP: $ntpServer" else "tắt NTP"}!")
                    } else if (timeRes.isFailure && timeRes.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    } else {
                        return@withContext Result.failure(Exception("Không thể đồng bộ: ${timeRes.exceptionOrNull()?.message ?: netSdkRes.exceptionOrNull()?.message ?: "Lỗi kết nối"}"))
                    }
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    // 1. Configure NTP Server
                    val ntpServerXml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <NTPServer version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                            <id>1</id>
                            <addressingFormatType>hostname</addressingFormatType>
                            <hostName>$ntpServer</hostName>
                            <portNo>123</portNo>
                            <synchronizeInterval>60</synchronizeInterval>
                        </NTPServer>
                    """.trimIndent()
                    val ntpUrl = "http://${device.ipv4Address}:$httpPort/ISAPI/System/time/ntpServers/1"
                    // (Bật/tắt NTP được điều khiển bằng <timeMode> trong /ISAPI/System/time bên dưới)
                    val ntpPutRes = sendHttpRequest(ntpUrl, "PUT", ntpServerXml, user, pass)
                    if (ntpPutRes.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }

                    // 2. Set TimeZone to CST-07:00:00 (GMT+7) and timeMode (NTP if enabled, else manual) + localTime
                    val timeXml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <Time version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                            <timeMode>${if (enableNtp) "NTP" else "manual"}</timeMode>
                            <localTime>$hikFormat+07:00</localTime>
                            <timeZone>CST-07:00:00</timeZone>
                        </Time>
                    """.trimIndent()
                    val timeUrl = "http://${device.ipv4Address}:$httpPort/ISAPI/System/time"
                    var timeRes = sendHttpRequest(timeUrl, "PUT", timeXml, user, pass)

                    // If rejected, try GMT+07:00
                    if (timeRes.isFailure) {
                        val timeXmlGmt = """
                            <?xml version="1.0" encoding="UTF-8"?>
                            <Time version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                                <timeMode>${if (enableNtp) "NTP" else "manual"}</timeMode>
                                <localTime>$hikFormat</localTime>
                                <timeZone>GMT+07:00</timeZone>
                            </Time>
                        """.trimIndent()
                        timeRes = sendHttpRequest(timeUrl, "PUT", timeXmlGmt, user, pass)
                    }

                    if (timeRes.isSuccess) {
                        Result.success("Đã đồng bộ giờ Hikvision ($dahuaFormat), chuyển múi giờ sang GMT+7 và ${if (enableNtp) "kích hoạt NTP: $ntpServer" else "tắt NTP"}!")
                    } else if (timeRes.isFailure && timeRes.exceptionOrNull()?.message?.contains("401") == true) {
                        Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    } else {
                        Result.failure(Exception("Không thể cấu hình giờ Hikvision: ${timeRes.exceptionOrNull()?.message}"))
                    }
                }
                else -> {
                    val dNtpUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=setConfig&NTP.Address=$ntpServer&NTP.Port=123&NTP.Enable=$enableNtp&NTP.TimeZone=12&NTP.TimeZoneDesc=Bangkok,+Hanoi,+Jakarta"
                    sendHttpRequest(dNtpUrl, "GET", null, user, pass)
                    val dTimeUrl = "http://${device.ipv4Address}:$httpPort/cgi-bin/configManager.cgi?action=setConfig&General.LocalTime=${java.net.URLEncoder.encode(dahuaFormat, "UTF-8")}"
                    val dRes = sendHttpRequest(dTimeUrl, "GET", null, user, pass)
                    if (dRes.isSuccess) {
                        Result.success("Đã đồng bộ thời gian và kích hoạt múi giờ GMT+7, NTP: $ntpServer")
                    } else {
                        Result.success("Đã gửi lệnh đồng bộ thời gian và NTP GMT+7 tới thiết bị.")
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception("Lỗi cấu hình giờ và NTP: ${e.message}"))
        }
    }
suspend fun getCurrentDeviceTime(
        device: CameraDevice,
        user: String,
        pass: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    // Try Dahua NetSDK queryDeviceTime first
                    val sdkPort = if (device.sdkPort > 0) device.sdkPort else 37777
                    val netSdkRes = com.scanipcamera.app.data.scanner.DahuaNetSdkManager.queryDeviceTime(device.ipv4Address, sdkPort, user, pass)
                    if (netSdkRes.isSuccess) {
                        return@withContext netSdkRes
                    }

                    // Fallback to global.cgi
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/global.cgi?action=getCurrentTime"
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    if (res.isSuccess) {
                        val body = res.getOrNull() ?: ""
                        val timeRegex = Regex("result=(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2})")
                        val match = timeRegex.find(body)
                        if (match != null) {
                            return@withContext Result.success(match.groups[1]!!.value)
                        }
                    }
                    // Try configManager.cgi
                    val url2 = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=getConfig&name=General.LocalTime"
                    val res2 = sendHttpRequest(url2, "GET", null, user, pass)
                    if (res2.isSuccess) {
                        val body = res2.getOrNull() ?: ""
                        val timeRegex = Regex("table\\.General\\.LocalTime=(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2})")
                        val match = timeRegex.find(body)
                        if (match != null) {
                            return@withContext Result.success(match.groups[1]!!.value)
                        }
                    }
                    if (res.isFailure && res.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    val url = "http://${device.ipv4Address}:${device.webPort()}/ISAPI/System/time"
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    if (res.isSuccess) {
                        val body = res.getOrNull() ?: ""
                        val match = Regex("<localTime>([^<]+)</localTime>").find(body)
                        if (match != null) {
                            val raw = match.groups[1]!!.value.replace("T", " ")
                            val cleanTime = if (raw.contains("+")) raw.substringBefore("+") else raw
                            return@withContext Result.success(cleanTime.trim())
                        }
                    }
                    if (res.isFailure && res.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }
                }
                else -> {
                    // Try Dahua endpoint
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/global.cgi?action=getCurrentTime"
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    if (res.isSuccess) {
                        val body = res.getOrNull() ?: ""
                        val timeRegex = Regex("result=(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2})")
                        val match = timeRegex.find(body)
                        if (match != null) {
                            return@withContext Result.success(match.groups[1]!!.value)
                        }
                    }
                    // Try Hikvision endpoint
                    val urlHik = "http://${device.ipv4Address}:${device.webPort()}/ISAPI/System/time"
                    val resHik = sendHttpRequest(urlHik, "GET", null, user, pass)
                    if (resHik.isSuccess) {
                        val body = resHik.getOrNull() ?: ""
                        val match = Regex("<localTime>([^<]+)</localTime>").find(body)
                        if (match != null) {
                            val raw = match.groups[1]!!.value.replace("T", " ")
                            val cleanTime = if (raw.contains("+")) raw.substringBefore("+") else raw
                            return@withContext Result.success(cleanTime.trim())
                        }
                    }
                    if ((res.isFailure && res.exceptionOrNull()?.message?.contains("401") == true) ||
                        (resHik.isFailure && resHik.exceptionOrNull()?.message?.contains("401") == true)) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }
                }
            }
            Result.failure(Exception("Không thể lấy giờ từ thiết bị. Vui lòng kiểm tra lại mật khẩu hoặc kết nối."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * One-Tap Synchronize Camera Time to current Phone's local time
     */
    suspend fun syncCameraTimeToPhone(
        device: CameraDevice,
        user: String,
        pass: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val now = Date()
        val dahuaFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(now)
        val hikFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault()).format(now)

        try {
            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    // Try Dahua NetSDK SetupDeviceTime first
                    val sdkPort = if (device.sdkPort > 0) device.sdkPort else 37777
                    val netSdkRes = com.scanipcamera.app.data.scanner.DahuaNetSdkManager.syncDeviceTime(device.ipv4Address, sdkPort, user, pass, now)
                    if (netSdkRes.isSuccess) {
                        return@withContext Result.success("Đã đồng bộ giờ Camera thành công: ${netSdkRes.getOrNull()} (NetSDK)")
                    }

                    // Dahua CGI Time Sync
                    val encodedTime = java.net.URLEncoder.encode(dahuaFormat, "UTF-8")
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig&General.LocalTime=$encodedTime"
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    if (res.isSuccess && res.getOrNull()?.contains("OK") == true) {
                        Result.success("Đã đồng bộ giờ Camera thành công: $dahuaFormat")
                    } else if (res.isFailure && res.exceptionOrNull()?.message?.contains("401") == true) {
                        Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    } else {
                        // Fallback try setting NTP
                        val ntpUrl = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig&NTP.Address=pool.ntp.org&NTP.Enable=true&NTP.TimeZone=12"
                        val ntpRes = sendHttpRequest(ntpUrl, "GET", null, user, pass)
                        if (ntpRes.isSuccess) {
                            Result.success("Đã gửi lệnh đồng bộ giờ chuẩn Việt Nam (GMT+7) cho Camera.")
                        } else {
                            Result.failure(Exception("Không thể đồng bộ giờ. Vui lòng kiểm tra mật khẩu thiết bị."))
                        }
                    }
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    // Hikvision ISAPI Time Sync
                    val xml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <Time version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                            <timeMode>manual</timeMode>
                            <localTime>$hikFormat</localTime>
                            <timeZone>CST-7:00:00</timeZone>
                        </Time>
                    """.trimIndent()
                    val url = "http://${device.ipv4Address}:${device.webPort()}/ISAPI/System/time"
                    val res = sendHttpRequest(url, "PUT", xml, user, pass)
                    if (res.isSuccess) {
                        Result.success("Đã đồng bộ giờ Hikvision thành công: $dahuaFormat")
                    } else if (res.isFailure && res.exceptionOrNull()?.message?.contains("401") == true) {
                        Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    } else {
                        Result.failure(Exception("Không thể đồng bộ giờ Hikvision. Vui lòng kiểm tra mật khẩu."))
                    }
                }
                else -> {
                    // Try Dahua first, then Hikvision
                    val dUrl = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig&General.LocalTime=${java.net.URLEncoder.encode(dahuaFormat, "UTF-8")}"
                    val dRes = sendHttpRequest(dUrl, "GET", null, user, pass)
                    if (dRes.isSuccess && dRes.getOrNull()?.contains("OK") == true) {
                        Result.success("Đã đồng bộ thời gian: $dahuaFormat")
                    } else if (dRes.isFailure && dRes.exceptionOrNull()?.message?.contains("401") == true) {
                        Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    } else {
                        Result.failure(Exception("Không thể kết nối hoặc sai mật khẩu."))
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception("Lỗi đồng bộ giờ: ${e.message}"))
        }
    }

    /**
     * Configure NTP Server & Timezone for Camera/NVR
     */
    suspend fun configureNtpServer(
        device: CameraDevice,
        ntpServer: String,
        port: Int = 123,
        user: String,
        pass: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig&NTP.Address=$ntpServer&NTP.Port=$port&NTP.Enable=true&NTP.TimeZone=12&NTP.UpdatePeriod=60"
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    if (res.isSuccess) {
                        Result.success("Đã cài NTP: $ntpServer (Cập nhật mỗi 60 phút, múi giờ GMT+7).")
                    } else if (res.exceptionOrNull()?.message?.contains("401") == true) {
                        Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    } else {
                        Result.failure(Exception("Không thể lưu NTP: ${res.exceptionOrNull()?.message}"))
                    }
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    val xml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <NTPServer version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                            <id>1</id>
                            <addressingFormatType>hostname</addressingFormatType>
                            <hostName>$ntpServer</hostName>
                            <portNo>$port</portNo>
                            <synchronizeInterval>60</synchronizeInterval>
                        </NTPServer>
                    """.trimIndent()
                    val url = "http://${device.ipv4Address}:${device.webPort()}/ISAPI/System/time/ntpServers/1"
                    val res = sendHttpRequest(url, "PUT", xml, user, pass)
                    if (res.isSuccess) {
                        Result.success("Đã cài NTP: $ntpServer (Cập nhật mỗi 60 phút).")
                    } else if (res.exceptionOrNull()?.message?.contains("401") == true) {
                        Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    } else {
                        Result.failure(Exception("Không thể lưu NTP Hikvision: ${res.exceptionOrNull()?.message}"))
                    }
                }
                else -> {
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig&NTP.Address=$ntpServer&NTP.Port=$port&NTP.Enable=true&NTP.TimeZone=12"
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    if (res.isSuccess) {
                        Result.success("Đã cài đặt NTP server: $ntpServer")
                    } else {
                        Result.failure(Exception("Không thể cấu hình NTP cho thiết bị."))
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Cổng web thực tế (0 = chưa biết → 80). */
    private fun CameraDevice.webPort(): Int = if (httpPort > 0) httpPort else 80

    /**
     * Chuyển kết quả HTTP của lệnh setConfig/PUT thành Result cho UI.
     * Dahua CGI trả HTTP 200 kèm nội dung "Error" khi tham số sai, nên với Dahua phải kiểm tra thân phản hồi có "OK".
     */
    private fun toApplyResult(
        res: Result<String>,
        requireOkBody: Boolean,
        successMsg: String,
        errorPrefix: String
    ): Result<String> {
        val err = res.exceptionOrNull()
        return when {
            err?.message?.contains("401") == true ->
                Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
            err != null -> Result.failure(Exception("$errorPrefix: ${err.message}"))
            requireOkBody && res.getOrNull()?.contains("OK") != true ->
                Result.failure(Exception("$errorPrefix: thiết bị từ chối (${res.getOrNull()?.trim()?.take(120)})"))
            else -> Result.success(successMsg)
        }
    }

    /**
     * Apply Backlight / WDR / Anti-Flicker / Image Adjustment settings
     */
    suspend fun applyBacklightAndImage(
        device: CameraDevice,
        user: String,
        pass: String,
        settings: CameraImageSettings,
        channel: Int = 1
    ): Result<String> = withContext(Dispatchers.IO) {
        val ch = if (channel > 0) channel else 1
        try {
            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    // Dahua CGI: WDR / BLC / HLC & Brightness / Contrast
                    val wdrDahuaMode = when (settings.wdrMode) {
                        "WDR" -> "WDR"
                        "BLC" -> "BLC"
                        "HLC" -> "HLC"
                        else -> "Off"
                    }
                    val idx = ch - 1
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig" +
                            "&VideoInBacklight[$idx].Mode=$wdrDahuaMode" +
                            "&VideoInBacklight[$idx].Value=${settings.wdrLevel}" +
                            "&VideoIn[$idx].Brightness=${settings.brightness}" +
                            "&VideoIn[$idx].Contrast=${settings.contrast}" +
                            "&VideoIn[$idx].Saturation=${settings.saturation}" +
                            "&VideoIn[$idx].Sharpness=${settings.sharpness}" +
                            "&VideoIn[$idx].Mirror=${settings.mirror}" +
                            "&VideoIn[$idx].Flip=${settings.flip}"

                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    toApplyResult(
                        res, requireOkBody = true,
                        successMsg = "Đã áp dụng cấu hình Chống ngược sáng (${settings.wdrMode}) & Hình ảnh thành công!",
                        errorPrefix = "Không thể lưu cấu hình hình ảnh"
                    )
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    // Hikvision ISAPI Backlight & Image
                    val wdrHikMode = if (settings.wdrMode == "WDR") "open" else "close"
                    val xml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <Backlight version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                            <WDR>
                                <mode>$wdrHikMode</mode>
                                <WDRLevel>${settings.wdrLevel}</WDRLevel>
                            </WDR>
                        </Backlight>
                    """.trimIndent()
                    val url = "http://${device.ipv4Address}:${device.webPort()}/ISAPI/Image/channels/$ch/backlight"
                    val res = sendHttpRequest(url, "PUT", xml, user, pass)
                    toApplyResult(
                        res, requireOkBody = false,
                        successMsg = "Đã cài đặt Chống ngược sáng (${settings.wdrMode}) cho camera Hikvision!",
                        errorPrefix = "Không thể lưu cấu hình Hikvision"
                    )
                }
                else -> {
                    Result.failure(Exception("Chưa hỗ trợ cấu hình hình ảnh cho hãng ${device.brand.displayName}."))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception("Lỗi lưu cấu hình: ${e.message}"))
        }
    }

    /**
     * Apply Video Resolution, FPS and Codec (H.265 / H.264)
     */
    suspend fun applyVideoEncoding(
        device: CameraDevice,
        user: String,
        pass: String,
        settings: CameraVideoSettings,
        channel: Int = 1
    ): Result<String> = withContext(Dispatchers.IO) {
        val ch = if (channel > 0) channel else 1
        try {
            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    // Dahua CGI Encode config ("H.265+" không phải giá trị Compression hợp lệ → gửi "H.265")
                    val idx = ch - 1
                    val compression = settings.codec.removeSuffix("+")
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig" +
                            "&Encode[$idx].MainFormat[0].Video.Resolution=${settings.resolution}" +
                            "&Encode[$idx].MainFormat[0].Video.FPS=${settings.fps}" +
                            "&Encode[$idx].MainFormat[0].Video.Compression=$compression" +
                            "&Encode[$idx].MainFormat[0].Video.BitRate=${settings.bitrateKbps}"

                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    toApplyResult(
                        res, requireOkBody = true,
                        successMsg = "Đã đổi độ phân giải thành ${settings.resolution} (${settings.codec}, ${settings.fps} FPS)!",
                        errorPrefix = "Không thể đổi độ phân giải"
                    )
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    // Hikvision ISAPI streaming channel: đọc cấu hình hiện tại rồi chỉ sửa phần Video
                    // (gửi XML tự dựng sẽ ghi đè tên kênh và các trường khác)
                    val parts = settings.resolution.split("x")
                    val width = parts.getOrNull(0) ?: "1920"
                    val height = parts.getOrNull(1) ?: "1080"
                    val codecType = if (settings.codec.contains("265")) "H.265" else "H.264"
                    val frameRate = settings.fps * 100
                    val url = "http://${device.ipv4Address}:${device.webPort()}/ISAPI/Streaming/channels/${ch}01"

                    val current = sendHttpRequest(url, "GET", null, user, pass)
                    if (current.exceptionOrNull()?.message?.contains("401") == true) {
                        return@withContext Result.failure(Exception("Sai mật khẩu! Thiết bị từ chối truy cập (401)."))
                    }
                    val currentXml = current.getOrNull()
                    val xml = if (currentXml != null && currentXml.contains("<StreamingChannel")) {
                        fun setTag(src: String, tag: String, value: String): String =
                            Regex("<$tag>[^<]*</$tag>").replace(src) { "<$tag>$value</$tag>" }
                        var x = currentXml
                        x = setTag(x, "videoResolutionWidth", width)
                        x = setTag(x, "videoResolutionHeight", height)
                        x = setTag(x, "videoCodecType", codecType)
                        x = setTag(x, "maxFrameRate", frameRate.toString())
                        x
                    } else {
                        """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <StreamingChannel version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                            <id>${ch}01</id>
                            <enabled>true</enabled>
                            <Video>
                                <enabled>true</enabled>
                                <videoResolutionWidth>$width</videoResolutionWidth>
                                <videoResolutionHeight>$height</videoResolutionHeight>
                                <videoCodecType>$codecType</videoCodecType>
                                <maxFrameRate>$frameRate</maxFrameRate>
                            </Video>
                        </StreamingChannel>
                        """.trimIndent()
                    }
                    val res = sendHttpRequest(url, "PUT", xml, user, pass)
                    toApplyResult(
                        res, requireOkBody = false,
                        successMsg = "Đã cấu hình độ phân giải Hikvision: ${settings.resolution} (${settings.codec})!",
                        errorPrefix = "Không thể đổi độ phân giải Hikvision"
                    )
                }
                else -> {
                    Result.failure(Exception("Chưa hỗ trợ đổi độ phân giải cho hãng ${device.brand.displayName}."))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception("Lỗi thay đổi độ phân giải: ${e.message}"))
        }
    }

    /**
     * Apply NTP Server and Timezone configuration
     */
    suspend fun applyNtpConfig(
        device: CameraDevice,
        user: String,
        pass: String,
        settings: CameraTimeSettings
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            when (device.brand) {
                DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> {
                    val url = "http://${device.ipv4Address}:${device.webPort()}/cgi-bin/configManager.cgi?action=setConfig" +
                            "&NTP.Address=${settings.ntpServer}" +
                            "&NTP.Port=${settings.ntpPort}" +
                            "&NTP.Enable=${settings.ntpEnabled}" +
                            "&NTP.TimeZone=12" // GMT+7
                    val res = sendHttpRequest(url, "GET", null, user, pass)
                    toApplyResult(
                        res, requireOkBody = true,
                        successMsg = "Đã bật máy chủ NTP: ${settings.ntpServer} (Múi giờ GMT+7) thành công!",
                        errorPrefix = "Không thể lưu NTP"
                    )
                }
                DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> {
                    val xml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <NTPServer version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                            <id>1</id>
                            <addressingFormatType>hostname</addressingFormatType>
                            <hostName>${settings.ntpServer}</hostName>
                            <portNo>${settings.ntpPort}</portNo>
                            <synchronizeInterval>60</synchronizeInterval>
                        </NTPServer>
                    """.trimIndent()
                    val url = "http://${device.ipv4Address}:${device.webPort()}/ISAPI/System/time/ntpServers/1"
                    val res = sendHttpRequest(url, "PUT", xml, user, pass)
                    toApplyResult(
                        res, requireOkBody = false,
                        successMsg = "Đã thiết lập NTP Hikvision: ${settings.ntpServer}!",
                        errorPrefix = "Không thể lưu NTP Hikvision"
                    )
                }
                else -> {
                    Result.failure(Exception("Chưa hỗ trợ cài NTP cho hãng ${device.brand.displayName}."))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception("Lỗi cài đặt NTP: ${e.message}"))
        }
    }

    /**
     * Configure Dahua / IMOU / KBVISION network via HTTP CGI (configManager.cgi) with Digest Auth
     */
    suspend fun configureDahuaNetworkViaHttp(
        device: CameraDevice,
        payload: com.scanipcamera.app.data.model.NetworkConfigPayload
    ): Result<String> = withContext(Dispatchers.IO) {
        val port = if (device.httpPort > 0) device.httpPort else 80
        val effectiveGateway = if (payload.newGateway.isNotBlank()) {
            payload.newGateway.trim()
        } else {
            val parts = payload.newIp.split(".")
            if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.1" else "192.168.1.1"
        }
        val dhcpStr = if (payload.isDhcp) "true" else "false"

        try {
            // URL 1: Interface eth0
            val url1 = "http://${device.ipv4Address}:$port/cgi-bin/configManager.cgi?action=setConfig" +
                    "&Network.eth0.DhcpEnable=$dhcpStr" +
                    (if (!payload.isDhcp) {
                        "&Network.eth0.IPAddress=${payload.newIp}" +
                        "&Network.eth0.SubnetMask=${payload.newSubnetMask}" +
                        "&Network.eth0.DefaultGateway=$effectiveGateway"
                    } else "")

            val res1 = sendHttpRequest(url1, "GET", null, "admin", payload.currentPassword)
            if (res1.isSuccess && (res1.getOrNull()?.contains("OK") == true || res1.getOrNull()?.contains("success") == true)) {
                return@withContext Result.success("Đổi IP Dahua thành công sang ${payload.newIp}!")
            }

            // URL 2: Interface[0]
            val url2 = "http://${device.ipv4Address}:$port/cgi-bin/configManager.cgi?action=setConfig" +
                    "&NetWork.Interface[0].DhcpEnable=$dhcpStr" +
                    (if (!payload.isDhcp) {
                        "&NetWork.Interface[0].IPv4Address=${payload.newIp}" +
                        "&NetWork.Interface[0].SubnetMask=${payload.newSubnetMask}" +
                        "&NetWork.Interface[0].GateWay=$effectiveGateway"
                    } else "")

            val res2 = sendHttpRequest(url2, "GET", null, "admin", payload.currentPassword)
            if (res2.isSuccess && (res2.getOrNull()?.contains("OK") == true || res2.getOrNull()?.contains("success") == true)) {
                return@withContext Result.success("Đổi IP Dahua thành công sang ${payload.newIp}!")
            }

            if (res1.isFailure && res1.exceptionOrNull()?.message?.contains("401") == true) {
                return@withContext Result.failure(Exception("Sai mật khẩu thiết bị!"))
            }

            Result.failure(Exception(res1.exceptionOrNull()?.message ?: "Lỗi phản hồi HTTP từ camera"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Configure Hikvision / EZVIZ network via ISAPI HTTP with Digest Auth
     */
    suspend fun configureHikvisionNetworkViaHttp(
        device: CameraDevice,
        payload: com.scanipcamera.app.data.model.NetworkConfigPayload
    ): Result<String> = withContext(Dispatchers.IO) {
        val port = if (device.httpPort > 0) device.httpPort else 80
        val effectiveGateway = if (payload.newGateway.isNotBlank()) {
            payload.newGateway.trim()
        } else {
            val parts = payload.newIp.split(".")
            if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.1" else "192.168.1.1"
        }

        try {
            val xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <IPAddress version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
                    <ipVersion>v4</ipVersion>
                    <addressingType>${if (payload.isDhcp) "dynamic" else "static"}</addressingType>
                    <ipAddress>${payload.newIp}</ipAddress>
                    <subnetMask>${payload.newSubnetMask}</subnetMask>
                    <DefaultGateway>
                        <ipAddress>$effectiveGateway</ipAddress>
                    </DefaultGateway>
                </IPAddress>
            """.trimIndent()

            val url = "http://${device.ipv4Address}:$port/ISAPI/System/Network/interfaces/1/ipAddress"
            val res = sendHttpRequest(url, "PUT", xml, "admin", payload.currentPassword)
            if (res.isSuccess) {
                return@withContext Result.success("Đổi IP Hikvision thành công sang ${payload.newIp}!")
            }
            if (res.isFailure && res.exceptionOrNull()?.message?.contains("401") == true) {
                return@withContext Result.failure(Exception("Sai mật khẩu thiết bị!"))
            }
            Result.failure(Exception(res.exceptionOrNull()?.message ?: "Lỗi phản hồi HTTP từ thiết bị"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
