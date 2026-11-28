package com.scanipcamera.app

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.util.Log

class ScanCamApp : Application() {

    /** Phiên tài khoản cameratuson.com cho tính năng DDNS (lazy: chỉ mở kho mã hoá khi cần). */
    val ddnsSession: com.scanipcamera.app.data.ddns.CamDdnsSession by lazy {
        com.scanipcamera.app.data.ddns.CamDdnsSession(com.scanipcamera.app.data.ddns.EncryptedTokenStore(this)) { tp ->
            com.scanipcamera.app.data.ddns.CamDdnsApi(tokenProvider = tp)
        }
    }

    override fun onCreate() {
        super.onCreate()
        installOemCrashGuardian()

        // Initialize Dahua NetSDK
        try {
            com.scanipcamera.app.data.scanner.DahuaNetSdkManager.init()
        } catch (t: Throwable) {
            Log.w(TAG, "Dahua NetSDK init deferred: ${t.message}")
        }

        // Initialize Hikvision & EZVIZ Mobile SDK
        try {
            com.scanipcamera.app.data.player.HikvisionEzvizSdkManager.initSdk(this)
        } catch (t: Throwable) {
            Log.w(TAG, "Hikvision/EZVIZ SDK init deferred: ${t.message}")
        }

        Log.i(TAG, "ScanCamApp initialized with OEM crash guardian and camera SDKs")
    }

    /**
     * Prevents OEM vendor framework bugs (e.g. MediaTek boostfwk Choreographer NullPointer)
     * from terminating the application process.
     */
    private fun installOemCrashGuardian() {
        // 1. Thread Default Handler
        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (isOemVendorCrash(throwable)) {
                Log.w(TAG, "Suppressed OEM vendor crash in Thread [${thread.name}]: ${throwable.message}")
            } else {
                originalHandler?.uncaughtException(thread, throwable)
            }
        }

        // 2. Main Looper Watchdog (Cockroach Pattern)
        // Keeps the Main Looper alive if a vendor OEM framework bug (like MediaTek boostfwk Choreographer NullPointer)
        // throws an exception on the main looper during frame rendering or dialog Vsync.
        Handler(Looper.getMainLooper()).post {
            while (true) {
                try {
                    Looper.loop()
                } catch (t: Throwable) {
                    if (isOemVendorCrash(t)) {
                        Log.w(TAG, "Main looper caught and suppressed OEM vendor crash: ${t.message}")
                    } else {
                        val handler = Thread.getDefaultUncaughtExceptionHandler()
                        if (handler != null) {
                            handler.uncaughtException(Thread.currentThread(), t)
                        } else {
                            throw t
                        }
                    }
                }
            }
        }
    }

    private fun isOemVendorCrash(t: Throwable): Boolean {
        var current: Throwable? = t
        while (current != null) {
            val trace = current.stackTrace
            if (trace.any { elem ->
                    // Chỉ khớp lớp của framework OEM. KHÔNG khớp Choreographer/ViewRootImpl:
                    // mọi lần recompose/vẽ/chạm của app đều đi qua chúng nên sẽ nuốt mất lỗi thật.
                    val cls = elem.className.lowercase()
                    cls.contains("mediatek") ||
                    cls.contains("boostfwk") ||
                    cls.contains("boostmodule") ||
                    cls.contains("smartclip")
                }) {
                return true
            }
            current = current.cause
        }
        return false
    }

    companion object {
        private const val TAG = "ScanCamApp"
    }
}
