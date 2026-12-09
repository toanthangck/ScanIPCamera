package com.scanipcamera.app.data.scanner

import com.scanipcamera.app.data.model.DeviceBrand

/**
 * Máy dò được qua quét cổng có phải camera/đầu ghi không.
 * Máy chủ (SSH 22 mở mà không có RTSP 554) không tính là camera, kể cả khi có cổng 8000/80
 * (vd máy chủ VPS 192.168.1.50 bị nhận nhầm là Hikvision vì cổng 8000).
 */
fun isLikelyCctv(openPorts: Set<Int>, brand: DeviceBrand, modelName: String): Boolean {
    val isServer = 22 in openPorts && 554 !in openPorts && 37777 !in openPorts
    val explicitServer = modelName.contains("Server", ignoreCase = true) || modelName.contains("Máy chủ", ignoreCase = true)
    if (isServer || explicitServer) return false
    return 554 in openPorts || 37777 in openPorts || 34567 in openPorts || 8899 in openPorts || 8000 in openPorts ||
        (brand != DeviceBrand.UNKNOWN && (80 in openPorts || 443 in openPorts || 8080 in openPorts))
}
