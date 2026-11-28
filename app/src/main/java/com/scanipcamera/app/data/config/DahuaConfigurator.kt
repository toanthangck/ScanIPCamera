package com.scanipcamera.app.data.config

import android.util.Log
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.NetworkConfigPayload
import com.scanipcamera.app.data.scanner.DahuaNetSdkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Cấu hình thiết bị Dahua / IMOU / KBVISION.
 *
 * Nguyên tắc: chỉ báo "thành công" khi thiết bị thực sự xác nhận.
 * (Bản cũ gửi gói UDP tự chế rồi báo thành công kể cả khi không có phản hồi.)
 */
class DahuaConfigurator(
    private val configService: CameraConfigService = CameraConfigService()
) {

    companion object {
        private const val TAG = "DahuaConfigurator"
    }

    /** Đổi IP / Subnet / Gateway / DHCP. Ưu tiên NetSDK (đi được cả khi khác dải IP), sau đó HTTP CGI. */
    suspend fun configureNetwork(
        device: CameraDevice,
        payload: NetworkConfigPayload
    ): Result<String> = withContext(Dispatchers.IO) {
        val effectiveGateway = payload.newGateway.trim().ifBlank {
            val parts = payload.newIp.split(".")
            if (parts.size == 4) "${parts[0]}.${parts[1]}.${parts[2]}.1" else "192.168.1.1"
        }
        val safePayload = payload.copy(newGateway = effectiveGateway)
        val mac = payload.macAddress.ifBlank { device.macAddress }

        // 1. NetSDK ModifyDevice (giống ConfigTool chính hãng)
        val sdkResult = DahuaNetSdkManager.modifyDevice(
            currentIp = device.ipv4Address,
            macAddress = mac,
            newIp = safePayload.newIp,
            newMask = safePayload.newSubnetMask,
            newGateway = safePayload.newGateway,
            isDhcp = safePayload.isDhcp,
            username = "admin",
            password = safePayload.currentPassword
        )
        if (sdkResult.isSuccess) return@withContext sdkResult
        val sdkError = sdkResult.exceptionOrNull()?.message ?: "NetSDK lỗi"
        Log.w(TAG, "NetSDK modify failed: $sdkError")

        // Sai mật khẩu / tài khoản bị khoá thì không thử tiếp (tránh khoá tài khoản)
        if (sdkError.contains("Sai mật khẩu") || sdkError.contains("bị khoá")) {
            return@withContext sdkResult
        }

        // 2. HTTP CGI — chỉ dùng được khi điện thoại truy cập được IP hiện tại của camera
        if (device.ipv4Address.isNotBlank()) {
            val httpResult = configService.configureDahuaNetworkViaHttp(device, safePayload)
            if (httpResult.isSuccess) return@withContext httpResult
            val httpError = httpResult.exceptionOrNull()?.message ?: "HTTP lỗi"
            return@withContext Result.failure(Exception("$sdkError | HTTP: $httpError"))
        }

        sdkResult
    }

    /** Kích hoạt thiết bị mới (khởi tạo mật khẩu admin). */
    suspend fun activateDevice(
        macAddress: String,
        targetIp: String,
        newPassword: String,
        email: String = "",
        phone: String = ""
    ): Result<String> = DahuaNetSdkManager.initDeviceAccount(
        mac = macAddress,
        targetIp = targetIp,
        username = "admin",
        password = newPassword,
        email = email,
        cellphone = phone
    )

    /** Khởi động lại từ xa qua NetSDK. */
    suspend fun rebootDevice(
        device: CameraDevice,
        password: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val sdkPort = if (device.sdkPort > 0) device.sdkPort else 37777
        DahuaNetSdkManager.rebootDevice(
            ip = device.ipv4Address,
            port = sdkPort,
            user = "admin",
            pass = password
        )
    }
}
