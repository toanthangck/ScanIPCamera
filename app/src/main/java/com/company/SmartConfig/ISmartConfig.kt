package com.company.SmartConfig

import android.util.Log

/**
 * JNI wrapper liên kết trực tiếp với thư viện chính hãng Dahua libjnismartconfig.so
 * Hỗ trợ phát sóng cấu hình SmartConfig không dây cho Camera IPC Dahua / IMOU.
 */
object ISmartConfig {

    private const val TAG = "ISmartConfig"
    private var isLoaded = false

    init {
        try {
            System.loadLibrary("jnismartconfig")
            isLoaded = true
            Log.d(TAG, "libjnismartconfig.so loaded successfully.")
        } catch (t: Throwable) {
            Log.w(TAG, "Could not load libjnismartconfig.so: ${t.message}")
        }
    }

    val isAvailable: Boolean get() = isLoaded

    @JvmStatic
    external fun StartSearchIPCWifi(deviceSN: String, ssid: String, password: String): Int

    @JvmStatic
    external fun StopSearchIPCWifi(): Int

    @JvmStatic
    external fun ConfigIPCWifi(deviceSN: String, ssid: String, password: String, timeoutSec: Int): Int
}
