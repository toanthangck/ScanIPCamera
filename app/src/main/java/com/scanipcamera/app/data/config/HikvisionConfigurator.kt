package com.scanipcamera.app.data.config

import android.util.Base64
import android.util.Log
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.NetworkConfigPayload
import com.scanipcamera.app.data.scanner.HikvisionSADPScanner
import com.scanipcamera.app.data.scanner.findDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Cấu hình thiết bị Hikvision / EZVIZ / HiLook.
 *
 * Nguyên tắc: chỉ báo "thành công" khi thiết bị thực sự xác nhận
 * (bản cũ luôn báo thành công dù camera không phản hồi).
 */
class HikvisionConfigurator(
    private val configService: CameraConfigService = CameraConfigService()
) {

    companion object {
        private const val TAG = "HikvisionConfigurator"
        private const val HTTP_TIMEOUT = 4000
    }

    private val sadp = HikvisionSADPScanner()

    // ---------------------------------------------------------------- Đổi IP

    suspend fun configureNetwork(
        device: CameraDevice,
        payload: NetworkConfigPayload
    ): Result<String> = withContext(Dispatchers.IO) {
        val effectiveGateway = payload.newGateway.trim().ifBlank {
            val parts = payload.newIp.split(".")
            if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.1" else "192.168.1.1"
        }
        val safePayload = payload.copy(newGateway = effectiveGateway)

        // 1. ISAPI (cần điện thoại truy cập được IP hiện tại của camera)
        var httpError = ""
        if (device.ipv4Address.isNotBlank()) {
            val httpResult = configService.configureHikvisionNetworkViaHttp(device, safePayload)
            if (httpResult.isSuccess) return@withContext httpResult
            httpError = httpResult.exceptionOrNull()?.message ?: ""
            if (httpError.contains("Sai mật khẩu") || httpError.contains("401")) {
                return@withContext Result.failure(Exception("Sai mật khẩu thiết bị"))
            }
        }

        // 2. SADP (đi được khi khác dải IP; chỉ một số firmware chấp nhận mật khẩu dạng thường)
        sendSadp(buildSadpModifyXml(device, safePayload), device.ipv4Address)
        delay(3000)
        val after = sadp.findDevice(device.macAddress, timeoutMs = 3000)
        when {
            after != null && (safePayload.isDhcp || after.ipv4Address == safePayload.newIp) ->
                Result.success("Đã đổi IP thành công: ${after.ipv4Address}")
            after != null ->
                Result.failure(Exception(
                    "Camera không nhận lệnh đổi IP (IP vẫn là ${after.ipv4Address}). " +
                        "Hãy đặt điện thoại cùng dải IP với camera rồi thử lại." +
                        (if (httpError.isNotBlank()) " Chi tiết: $httpError" else "")
                ))
            else -> Result.failure(Exception("Không xác nhận được kết quả: camera không phản hồi SADP sau khi gửi lệnh"))
        }
    }

    private fun buildSadpModifyXml(device: CameraDevice, payload: NetworkConfigPayload): String {
        val dashMac = payload.macAddress.ifBlank { device.macAddress }.replace(":", "-").lowercase()
        val sdkP = if (payload.newPort > 0 && payload.newPort != 80) payload.newPort else (if (device.sdkPort > 0) device.sdkPort else 8000)
        val httpP = if (device.httpPort > 0 && device.httpPort != 8000) device.httpPort else 80
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?><Probe>" +
            "<Uuid>${UUID.randomUUID().toString().uppercase()}</Uuid>" +
            "<Types>modify</Types>" +
            "<MAC>$dashMac</MAC>" +
            "<IPv4Address>${payload.newIp}</IPv4Address>" +
            "<IPv4SubnetMask>${payload.newSubnetMask}</IPv4SubnetMask>" +
            "<IPv4Gateway>${payload.newGateway}</IPv4Gateway>" +
            "<CommandPort>$sdkP</CommandPort>" +
            "<HttpPort>$httpP</HttpPort>" +
            "<DHCP>${payload.isDhcp}</DHCP>" +
            "<Password>${xmlEscape(payload.currentPassword)}</Password>" +
            "</Probe>"
    }

    // ---------------------------------------------------------------- Kích hoạt

    /**
     * Kích hoạt camera Hikvision/EZVIZ mới.
     *
     * Firmware hiện đại bắt buộc mã hoá mật khẩu:
     *   1. Sinh cặp khoá RSA-1024, gửi public key tới POST /ISAPI/Security/challenge
     *   2. Giải mã chuỗi ngẫu nhiên camera trả về → dùng làm khoá AES-ECB
     *   3. Mã hoá (16 ký tự đầu của chuỗi ngẫu nhiên + mật khẩu), gửi PUT /ISAPI/System/activate
     * Gửi mật khẩu dạng thường (cách cũ) sẽ bị camera bỏ qua.
     *
     * Yêu cầu: điện thoại truy cập được IP hiện tại của camera (cùng dải IP).
     */
    suspend fun activateDevice(
        macAddress: String,
        targetIp: String,
        newAdminPassword: String,
        httpPort: Int = 80
    ): Result<String> = withContext(Dispatchers.IO) {
        val ip = targetIp.trim()
        val port = if (httpPort > 0) httpPort else 80
        var isapiError = ""

        if (ip.isNotBlank() && ip != "0.0.0.0") {
            when (readActivateStatus(ip, port)) {
                true -> return@withContext Result.failure(Exception("Thiết bị đã được kích hoạt rồi"))
                else -> {}
            }
            val res = isapiActivate(ip, port, newAdminPassword)
            if (res.isSuccess) {
                delay(800)
                val status = readActivateStatus(ip, port)
                return@withContext if (status == false) {
                    Result.failure(Exception("Camera báo OK nhưng vẫn chưa kích hoạt"))
                } else {
                    Result.success("Kích hoạt thành công!")
                }
            }
            isapiError = res.exceptionOrNull()?.message ?: ""
            // Lỗi do mật khẩu yếu thì báo luôn, không thử cách khác
            if (isapiError.contains("mật khẩu", ignoreCase = true)) {
                return@withContext res
            }
        }

        // Dự phòng: SADP activate (firmware đời cũ), sau đó kiểm tra lại bằng SADP
        val xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><Probe>" +
            "<Uuid>${UUID.randomUUID().toString().uppercase()}</Uuid>" +
            "<Types>activate</Types>" +
            "<MAC>${macAddress.replace(":", "-").lowercase()}</MAC>" +
            "<Password>${xmlEscape(newAdminPassword)}</Password>" +
            "</Probe>"
        sendSadp(xml, ip)
        delay(1500)
        val after = sadp.findDevice(macAddress, ip, 2500)
        when {
            after?.isActivated == true -> Result.success("Kích hoạt thành công!")
            ip.isBlank() || isapiError.contains("connect", ignoreCase = true) || isapiError.contains("timeout", ignoreCase = true) ->
                Result.failure(Exception(
                    "Không kết nối được tới camera $ip. Kích hoạt Hikvision cần điện thoại cùng dải IP với camera " +
                        "(ví dụ camera 192.168.1.64 thì điện thoại phải là 192.168.1.x)."
                ))
            else -> Result.failure(Exception("Kích hoạt thất bại: ${isapiError.ifBlank { "camera không chấp nhận lệnh" }}"))
        }
    }

    /** true = đã kích hoạt, false = chưa, null = không đọc được */
    private fun readActivateStatus(ip: String, port: Int): Boolean? = try {
        val body = httpCall("http://$ip:$port/SDK/activateStatus", "GET", null).second
        when (Regex("<Activated>\\s*(\\w+)\\s*</Activated>").find(body)?.groupValues?.get(1)?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }
    } catch (e: Exception) {
        null
    }

    private fun isapiActivate(ip: String, port: Int, password: String): Result<String> {
        return try {
            // 1. RSA key
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(1024)
            val kp = kpg.generateKeyPair()
            var modulus = (kp.public as RSAPublicKey).modulus.toByteArray()
            if (modulus.size > 128 && modulus[0] == 0.toByte()) modulus = modulus.copyOfRange(1, modulus.size)
            val pubKeyB64 = Base64.encodeToString(toHex(modulus).toByteArray(Charsets.US_ASCII), Base64.NO_WRAP)

            // 2. Challenge
            val challengeXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><PublicKey><key>$pubKeyB64</key></PublicKey>"
            val (code, body) = httpCall("http://$ip:$port/ISAPI/Security/challenge", "POST", challengeXml)
            if (code !in 200..299) return Result.failure(Exception("Camera từ chối yêu cầu mã hoá (HTTP $code)"))
            val keyB64 = Regex("<key>\\s*([^<]+)\\s*</key>").find(body)?.groupValues?.get(1)?.trim()
                ?: return Result.failure(Exception("Phản hồi challenge không hợp lệ"))
            val encHex = String(Base64.decode(keyB64, Base64.DEFAULT), Charsets.US_ASCII).trim()
            val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            rsa.init(Cipher.DECRYPT_MODE, kp.private)
            val randomText = String(rsa.doFinal(fromHex(encHex)), Charsets.UTF_8).trim()
            if (randomText.length < 32) return Result.failure(Exception("Khoá ngẫu nhiên từ camera không hợp lệ"))

            // 3. AES-ECB
            val aes = Cipher.getInstance("AES/ECB/NoPadding")
            aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(fromHex(randomText), "AES"))
            val block1 = aes.doFinal(randomText.substring(0, 16).toByteArray(Charsets.UTF_8))
            val pw = password.toByteArray(Charsets.UTF_8)
            val padLen = maxOf(16, ((pw.size + 15) / 16) * 16)
            val block2 = aes.doFinal(pw.copyOf(padLen))
            val encPassword = Base64.encodeToString(toHex(block1 + block2).toByteArray(Charsets.US_ASCII), Base64.NO_WRAP)

            // 4. Activate
            val activateXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><ActivateInfo><password>$encPassword</password></ActivateInfo>"
            val (actCode, actBody) = httpCall("http://$ip:$port/ISAPI/System/activate", "PUT", activateXml)
            if (actCode in 200..299) {
                Result.success("OK")
            } else {
                val sub = Regex("<subStatusCode>([^<]+)</subStatusCode>").find(actBody)?.groupValues?.get(1) ?: ""
                val msg = when {
                    sub.contains("weak", true) || sub.contains("risk", true) ->
                        "Mật khẩu quá yếu (8-16 ký tự, gồm ít nhất 2 loại: chữ thường, chữ hoa, số, ký tự đặc biệt)"
                    sub.contains("activated", true) -> "Thiết bị đã được kích hoạt rồi"
                    else -> "Camera trả lỗi HTTP $actCode ${sub.ifBlank { "" }}".trim()
                }
                Result.failure(Exception(msg))
            }
        } catch (e: java.net.SocketTimeoutException) {
            Result.failure(Exception("connect timeout tới $ip"))
        } catch (e: java.net.ConnectException) {
            Result.failure(Exception("connect failed tới $ip"))
        } catch (e: Exception) {
            Log.e(TAG, "ISAPI activate failed", e)
            Result.failure(Exception("Lỗi kích hoạt ISAPI: ${e.message}"))
        }
    }

    // ---------------------------------------------------------------- Khởi động lại

    suspend fun rebootDevice(
        device: CameraDevice,
        adminPassword: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val port = if (device.httpPort > 0) device.httpPort else 80
        val res = configService.sendHttpRequest(
            "http://${device.ipv4Address}:$port/ISAPI/System/reboot", "PUT", "", "admin", adminPassword
        )
        if (res.isSuccess) {
            Result.success("Đã khởi động lại thiết bị Hikvision")
        } else {
            val err = res.exceptionOrNull()?.message ?: ""
            Result.failure(Exception(if (err.contains("401")) "Sai mật khẩu thiết bị" else "Khởi động lại thất bại: $err"))
        }
    }

    // ---------------------------------------------------------------- Tiện ích

    private fun sendSadp(xml: String, ip: String) {
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val bytes = xml.toByteArray(Charsets.UTF_8)
                val targets = mutableListOf<InetAddress>()
                if (ip.isNotBlank()) runCatching { targets.add(InetAddress.getByName(ip)) }
                runCatching { targets.add(InetAddress.getByName(HikvisionSADPScanner.SADP_MULTICAST_GROUP)) }
                runCatching { targets.add(InetAddress.getByName("255.255.255.255")) }
                for (t in targets) {
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, t, HikvisionSADPScanner.SADP_PORT)) }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "SADP send failed: ${e.message}")
        }
    }

    /** Gọi HTTP không xác thực, trả về (mã HTTP, nội dung). */
    private fun httpCall(url: String, method: String, body: String?): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = HTTP_TIMEOUT
            readTimeout = HTTP_TIMEOUT
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/xml; charset=UTF-8")
            }
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun fromHex(hex: String): ByteArray {
        val clean = hex.trim()
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    private fun xmlEscape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
}
