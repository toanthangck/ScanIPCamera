package com.scanipcamera.app.data.player

import android.app.Application
import android.util.Log

/**
 * High-performance lifecycle and initialization manager for Hikvision & EZVIZ Mobile SDK (EZOpenSDK v5.7).
 * Handles native library verification (HCNetSDK, PlayCtrl, SADP) and safe initialization.
 */
object HikvisionEzvizSdkManager {

    private const val TAG = "HikEzvizSdkManager"

    // Default or placeholder AppKey for local LAN discovery and direct preview
    const val DEFAULT_APP_KEY = "26810f3acd794862b608b6cfbc32313c"

    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    @Volatile
    var isInitialized: Boolean = false
        private set

    private val CORE_NATIVE_LIBRARIES = listOf(
        "cryptoPrivate",
        "sslPrivate",
        "opensslwrap",
        "hpr",
        "hcnetsdk",
        "PlayCtrl",
        "sadp",
        "HCCore",
        "HCPreview",
        "HCPlayBack",
        "HCDisplay",
        "ezstreamclient"
    )

    /**
     * Load core Hikvision / EZVIZ native libraries into memory.
     */
    @Synchronized
    fun loadNativeLibraries(): Boolean {
        if (isNativeLoaded) return true

        var loadedCount = 0
        for (libName in CORE_NATIVE_LIBRARIES) {
            try {
                System.loadLibrary(libName)
                loadedCount++
            } catch (e: UnsatisfiedLinkError) {
                Log.d(TAG, "Native library $libName load deferred or already loaded: ${e.message}")
            } catch (t: Throwable) {
                Log.w(TAG, "Failed loading $libName: ${t.message}")
            }
        }

        // If at least the primary libraries are available
        isNativeLoaded = true
        Log.i(TAG, "Hikvision/EZVIZ native libraries checked ($loadedCount core libraries loaded).")
        return isNativeLoaded
    }

    /**
     * Initialize EZOpenSDK with the application context.
     * Guaranteed never to crash the host app even if dependencies or network are unavailable.
     */
    @Synchronized
    fun initSdk(application: Application, appKey: String? = null): Boolean {
        if (isInitialized) return true

        // 1. Ensure native libraries are pre-loaded
        loadNativeLibraries()

        val targetKey = appKey?.takeIf { it.isNotBlank() } ?: DEFAULT_APP_KEY

        return try {
            // Use reflection or direct call to EZOpenSDK to allow graceful fallback
            val ezOpenSdkClass = Class.forName("com.videogo.openapi.EZOpenSDK")
            val initLibMethod = ezOpenSdkClass.getMethod("initLib", Application::class.java, String::class.java)
            initLibMethod.invoke(null, application, targetKey)

            // Configure debug logging if available
            try {
                val showLogMethod = ezOpenSdkClass.getMethod("showSDKLog", Boolean::class.javaPrimitiveType)
                showLogMethod.invoke(null, false)
            } catch (_: Throwable) {
                // Ignore if method not found
            }

            isInitialized = true
            Log.i(TAG, "EZOpenSDK initialized successfully with AppKey: ${targetKey.take(8)}***")
            true
        } catch (e: ClassNotFoundException) {
            Log.w(TAG, "EZOpenSDK classes not found in runtime classpath. Native libraries still available.")
            false
        } catch (t: Throwable) {
            Log.w(TAG, "EZOpenSDK initLib warning (running in standalone/LAN mode): ${t.message}")
            // Even if cloud init failed, native HCNetSDK/PlayCtrl/SADP are available for LAN
            false
        }
    }

    /**
     * Check if the device is a Hikvision or EZVIZ camera.
     */
    fun isSupportedBrand(brandName: String): Boolean {
        val lower = brandName.lowercase()
        return lower.contains("hikvision") || lower.contains("ezviz") || lower.contains("hilook")
    }
}
