package com.scanipcamera.app.data.scanner

import android.os.SystemClock
import android.util.Log
import com.company.SmartConfig.ISmartConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object SmartConfigHelper {

    private const val TAG = "SmartConfigHelper"
    private const val DURATION_MS = 60_000L
    @Volatile
    private var job: Job? = null

    private val _isBroadcasting = MutableStateFlow(false)
    val isBroadcasting = _isBroadcasting.asStateFlow()

    private val _countdownSec = MutableStateFlow(60)
    val countdownSec = _countdownSec.asStateFlow()

    fun startSmartConfig(
        ssid: String,
        password: String,
        scope: CoroutineScope,
        onComplete: () -> Unit
    ) {
        stopSmartConfig()
        _isBroadcasting.value = true
        _countdownSec.value = 60

        // Gọi native trên luồng IO (ConfigIPCWifi có tham số timeout → có thể chặn luồng gọi)
        val myJob = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val thisJob = coroutineContext[Job]
            var socket: DatagramSocket? = null
            var success = false
            try {
                // Kích hoạt đồng thời thư viện native Dahua SmartConfig nếu khả dụng
                if (ISmartConfig.isAvailable) {
                    try {
                        ISmartConfig.ConfigIPCWifi("", ssid, password, 60)
                        Log.d(TAG, "Dahua Native ISmartConfig.ConfigIPCWifi started.")
                    } catch (t: Throwable) {
                        Log.w(TAG, "Dahua ISmartConfig native error: ${t.message}")
                    }
                }

                socket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 100
                }

                val broadcastAddr = InetAddress.getByName("255.255.255.255")
                val targetPort = 35932 // Standard SmartConfig broadcast port

                // Encode SSID and password lengths and payload into varying packet lengths
                val ssidBytes = ssid.toByteArray(Charsets.UTF_8)
                val passBytes = password.toByteArray(Charsets.UTF_8)

                // Đếm ngược theo thời gian thực (mỗi vòng phát chỉ mất ~0.4-0.6s)
                val endAt = SystemClock.elapsedRealtime() + DURATION_MS
                while (isActive && SystemClock.elapsedRealtime() < endAt) {
                    _countdownSec.value = ((endAt - SystemClock.elapsedRealtime() + 999) / 1000).toInt()

                    // 1. Send sync lead sequence
                    for (len in listOf(1, 2, 3, 4, 5)) {
                        val buf = ByteArray(len) { 0x55.toByte() }
                        socket.send(DatagramPacket(buf, buf.size, broadcastAddr, targetPort))
                        delay(5)
                    }

                    // 2. Send SSID bytes
                    for (b in ssidBytes) {
                        val len = (b.toInt() and 0xFF) + 40
                        val buf = ByteArray(len) { 0xAA.toByte() }
                        socket.send(DatagramPacket(buf, buf.size, broadcastAddr, targetPort))
                        delay(6)
                    }

                    // 3. Send Password bytes
                    for (b in passBytes) {
                        val len = (b.toInt() and 0xFF) + 40
                        val buf = ByteArray(len) { 0xCC.toByte() }
                        socket.send(DatagramPacket(buf, buf.size, broadcastAddr, targetPort))
                        delay(6)
                    }

                    delay(250)
                }
                success = isActive
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "SmartConfig error: ${e.message}")
            } finally {
                socket?.close()
                // Chỉ dọn dẹp nếu job này vẫn là job hiện hành — tránh tắt nhầm lượt phát mới đã bắt đầu
                val stillCurrent = synchronized(this@SmartConfigHelper) { job === thisJob }
                if (stillCurrent) {
                    if (ISmartConfig.isAvailable) {
                        try {
                            ISmartConfig.StopSearchIPCWifi()
                        } catch (_: Throwable) {}
                    }
                    _isBroadcasting.value = false
                    _countdownSec.value = 0
                }
                if (success && stillCurrent) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        onComplete()
                    }
                }
            }
        }
        synchronized(this) { job = myJob }
        myJob.start()
    }

    fun stopSmartConfig() {
        val old = synchronized(this) { job.also { job = null } }
        old?.cancel()
        if (ISmartConfig.isAvailable) {
            try {
                ISmartConfig.StopSearchIPCWifi()
            } catch (_: Throwable) {}
        }
        _isBroadcasting.value = false
        _countdownSec.value = 0
    }
}
