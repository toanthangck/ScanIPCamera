package com.scanipcamera.app.data.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.UUID

data class BleCameraDevice(
    val name: String,
    val address: String,
    val rssi: Int,
    val brand: String,
    val bluetoothDevice: BluetoothDevice
) {
    val signalDescription: String
        get() = when {
            rssi >= -60 -> "Rất mạnh (cạnh máy)"
            rssi >= -75 -> "Tốt (trong phòng)"
            else -> "Yếu"
        }
}

object BleCameraManager {

    private const val TAG = "BleCameraManager"

    private val _isScanning = MutableStateFlow(false)
    val isScanning = _isScanning.asStateFlow()

    private val _discoveredCameras = MutableStateFlow<List<BleCameraDevice>>(emptyList())
    val discoveredCameras = _discoveredCameras.asStateFlow()

    private val _provisionStatus = MutableStateFlow<String?>(null)
    val provisionStatus = _provisionStatus.asStateFlow()

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var bleScanner: BluetoothLeScanner? = null

    fun getRequiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
    }

    fun hasPermissions(context: Context): Boolean {
        return getRequiredPermissions().all { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun init(context: Context) {
        val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        bluetoothAdapter = bluetoothManager?.adapter
    }

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    @SuppressLint("MissingPermission")
    fun startScan(context: Context) {
        if (_isScanning.value) return
        init(context)

        if (!hasPermissions(context)) {
            _isScanning.value = false
            _provisionStatus.value = "Chưa được cấp quyền 'Thiết bị lân cận' (Bluetooth). Vui lòng cấp quyền!"
            return
        }

        if (bluetoothAdapter == null) {
            _provisionStatus.value = "Điện thoại không hỗ trợ Bluetooth"
            _isScanning.value = false
            return
        }

        if (!bluetoothAdapter!!.isEnabled) {
            _provisionStatus.value = "Bluetooth trên điện thoại đang tắt. Vui lòng bật Bluetooth!"
            _isScanning.value = false
            return
        }

        bleScanner = bluetoothAdapter?.bluetoothLeScanner
        if (bleScanner == null) {
            _provisionStatus.value = "Điện thoại không hỗ trợ quét Bluetooth LE"
            _isScanning.value = false
            return
        }

        _discoveredCameras.value = emptyList()
        _isScanning.value = true
        _provisionStatus.value = "Đang quét tìm camera Bluetooth gần bạn (3-5 mét)..."

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            bleScanner?.startScan(null, settings, scanCallback)
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException starting BLE scan: ${e.message}")
            _isScanning.value = false
            _provisionStatus.value = "Lỗi quyền Bluetooth: Cần cấp quyền 'Thiết bị lân cận' trong Cài đặt."
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start BLE scan: ${e.message}")
            _isScanning.value = false
            _provisionStatus.value = "Lỗi khởi động Bluetooth: ${e.message}"
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        try {
            bleScanner?.stopScan(scanCallback)
        } catch (_: Exception) {}
        _isScanning.value = false
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            result ?: return
            val device = result.device ?: return
            val name = (result.scanRecord?.deviceName ?: device.name ?: "").trim()
            val addr = device.address ?: ""
            val rssi = result.rssi

            // Check if this device looks like a CCTV Camera
            val isCamera = isLikelyCameraDevice(name, result)
            if (isCamera) {
                val brand = identifyCameraBrand(name)
                val displayName = if (name.isNotBlank()) name else "Camera $brand ($addr)"

                val existing = _discoveredCameras.value
                val existingIdx = existing.indexOfFirst { it.address == addr }
                if (existingIdx >= 0) {
                    val updated = existing.toMutableList()
                    updated[existingIdx] = updated[existingIdx].copy(rssi = rssi, name = displayName)
                    _discoveredCameras.value = updated
                } else {
                    val newCam = BleCameraDevice(
                        name = displayName,
                        address = addr,
                        rssi = rssi,
                        brand = brand,
                        bluetoothDevice = device
                    )
                    _discoveredCameras.value = existing + newCam
                    _provisionStatus.value = "Tìm thấy ${_discoveredCameras.value.size} camera Bluetooth xung quanh!"
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "BLE Scan failed: $errorCode")
            _isScanning.value = false
            _provisionStatus.value = "Quét Bluetooth thất bại (Mã lỗi: $errorCode)"
        }
    }

    private fun isLikelyCameraDevice(name: String, result: ScanResult): Boolean {
        val upper = name.uppercase()
        val cameraPrefixes = listOf(
            "IPC", "DAP", "IMOU", "EZVIZ", "CS-", "KB", "TAPO",
            "CAM", "C3W", "C6N", "C8C", "H3C", "H8C", "HERO", "TUYA", "SMART"
        )
        if (cameraPrefixes.any { upper.contains(it) }) return true

        // Check advertised service UUIDs
        val uuids = result.scanRecord?.serviceUuids
        if (uuids != null && uuids.isNotEmpty()) {
            return true
        }

        return false
    }

    private fun identifyCameraBrand(name: String): String {
        val upper = name.uppercase()
        return when {
            upper.contains("IMOU") -> "IMOU"
            upper.contains("IPC") || upper.contains("DAP") || upper.contains("HERO") -> "Dahua / IMOU"
            upper.contains("EZVIZ") || upper.contains("CS-") || upper.contains("C6N") || upper.contains("H3C") || upper.contains("C8C") -> "EZVIZ"
            upper.contains("KB") -> "KBVision"
            upper.contains("TAPO") -> "TP-Link Tapo"
            else -> "Camera IP"
        }
    }

    /**
     * Send Wi-Fi credentials to Camera over Bluetooth LE GATT
     */
    @SuppressLint("MissingPermission")
    fun provisionWifi(
        context: Context,
        cam: BleCameraDevice,
        ssid: String,
        wifiPass: String,
        adminPass: String,
        onProgress: (String) -> Unit,
        onComplete: (Boolean, String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                onComplete(false, "Thiếu quyền kết nối Bluetooth (BLUETOOTH_CONNECT)!")
                return
            }
        }

        stopScan()
        onProgress("Đang kết nối Bluetooth tới ${cam.name}...")

        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var gattRef: BluetoothGatt? = null
        fun finish(ok: Boolean, msg: String) {
            if (done.compareAndSet(false, true)) {
                mainHandler.removeCallbacksAndMessages(null)
                mainHandler.post { onComplete(ok, msg) }
            }
        }
        fun progress(msg: String) {
            mainHandler.post { if (!done.get()) onProgress(msg) }
        }

        try {
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt?, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                        progress("Đã kết nối Bluetooth! Đang đọc dịch vụ camera...")
                        gatt?.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                        gatt?.close()
                        finish(false, "Mất kết nối Bluetooth với camera (mã: $status)")
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt?, status: Int) {
                    if (status != BluetoothGatt.GATT_SUCCESS || gatt == null) {
                        finish(false, "Không thể đọc cấu hình dịch vụ camera qua Bluetooth")
                        gatt?.disconnect()
                        return
                    }

                    progress("Đang truyền tên Wi-Fi [$ssid] và mật khẩu...")

                    // Prepare Wi-Fi JSON payload standard
                    val payload = JSONObject().apply {
                        put("ssid", ssid)
                        put("password", wifiPass)
                        if (adminPass.isNotBlank()) put("adminPassword", adminPass)
                    }.toString().toByteArray(Charsets.UTF_8)

                    // Find writable characteristic (bỏ qua Generic Access 0x1800 / Generic Attribute 0x1801)
                    val genericAccess = UUID.fromString("00001800-0000-1000-8000-00805f9b34fb")
                    val genericAttribute = UUID.fromString("00001801-0000-1000-8000-00805f9b34fb")
                    var targetChar: BluetoothGattCharacteristic? = null
                    for (srv in gatt.services) {
                        if (srv.uuid == genericAccess || srv.uuid == genericAttribute) continue
                        for (ch in srv.characteristics) {
                            val props = ch.properties
                            if ((props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                                (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                            ) {
                                targetChar = ch
                                break
                            }
                        }
                        if (targetChar != null) break
                    }

                    val writeChar = targetChar
                    if (writeChar == null) {
                        finish(false, "Không tìm thấy kênh ghi cấu hình Wi-Fi trên camera qua Bluetooth")
                        gatt.disconnect()
                        return
                    }

                    val writeType = if ((writeChar.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0)
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    else
                        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE

                    val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(writeChar, payload, writeType) == BluetoothStatusCodes.SUCCESS
                    } else {
                        writeChar.writeType = writeType
                        @Suppress("DEPRECATION")
                        writeChar.value = payload
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(writeChar)
                    }
                    if (!started) {
                        finish(false, "Không thể gửi thông tin Wi-Fi tới camera qua Bluetooth")
                        gatt.disconnect()
                    }
                }

                override fun onCharacteristicWrite(
                    gatt: BluetoothGatt?,
                    characteristic: BluetoothGattCharacteristic?,
                    status: Int
                ) {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        finish(true, "Camera đã nhận tên Wi-Fi và mật khẩu thành công!")
                    } else {
                        finish(false, "Camera từ chối ghi cấu hình Wi-Fi (mã: $status)")
                    }
                    gatt?.disconnect()
                }
            }

            gattRef = cam.bluetoothDevice.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)

            // Timeout tránh treo giao diện nếu camera không phản hồi
            mainHandler.postDelayed({
                if (!done.get()) {
                    try {
                        gattRef?.disconnect()
                        gattRef?.close()
                    } catch (_: Exception) {}
                    finish(false, "Hết thời gian chờ phản hồi Bluetooth từ camera")
                }
            }, 20_000)
        } catch (e: Exception) {
            Log.e(TAG, "connectGatt failed: ${e.message}")
            finish(false, "Lỗi kết nối Bluetooth: ${e.message}")
        }
    }
}
