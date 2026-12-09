package com.scanipcamera.app.data.scanner

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Collections

object PortScannerUtils {

    /** Kết nối socket chặn luồng: dùng nhóm luồng riêng (256) thay vì chung 64 luồng của Dispatchers.IO, để quét cả dải không phải xếp hàng. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val SOCKET_IO = kotlinx.coroutines.Dispatchers.IO.limitedParallelism(256)

    val COMMON_CCTV_PORTS = intArrayOf(
        80, 8080, 8089, 81, 88, 8000, 8081, 8088, 8888, 82, 83, 85, 89,
        8008, 8082, 8085, 8090, 8686, 9000, 554, 8554, 37777, 34567, 8899, 443, 8443
    )

    // Non-HTTP ports that must NEVER be treated as Web management ports
    val NON_WEB_PORTS = setOf(
        22,              // SSH (chỉ dò để nhận ra máy chủ)
        554, 8554,       // RTSP Video Streaming
        8000, 8200,      // Hikvision SDK / CommandPort
        37777, 37778,    // Dahua NetSDK
        34567,           // Xiongmai NetSDK
        37020, 37810,    // SADP / Dahua UDP Discovery
        3702             // ONVIF WS-Discovery
    )

    fun isHttpPort(ip: String, port: Int, timeoutMs: Int = 350): Boolean {
        if (port in NON_WEB_PORTS) return false
        var socket: Socket? = null
        try {
            socket = Socket()
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            val req = "GET / HTTP/1.1\r\nHost: $ip\r\nUser-Agent: Mozilla/5.0\r\nConnection: close\r\n\r\n"
            out.write(req.toByteArray(Charsets.US_ASCII))
            out.flush()

            val buf = ByteArray(1024)
            val read = socket.getInputStream().read(buf)
            if (read > 0) {
                val resp = String(buf, 0, read, Charsets.US_ASCII)
                return resp.startsWith("HTTP/", ignoreCase = true) ||
                        resp.contains("<html", ignoreCase = true) ||
                        resp.contains("<title", ignoreCase = true) ||
                        resp.contains("Server:", ignoreCase = true) ||
                        resp.contains("WWW-Authenticate:", ignoreCase = true)
            }
        } catch (_: Exception) {
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
        return false
    }

    /**
     * Ultra-fast parallel detection of open CCTV ports and exact HTTP web port.
     * Completes in ~120-180ms total by checking all priority CCTV ports concurrently.
     */
    suspend fun detectWebAndOpenPorts(
        ip: String,
        candidatePort: Int = 80,
        extraPorts: Collection<Int> = emptyList(),
        timeoutMs: Int = 150
    ): Pair<Int, Set<Int>> = withContext(SOCKET_IO) {
        val open = Collections.synchronizedSet(mutableSetOf<Int>())
        val targets = (listOf(candidatePort) + extraPorts + COMMON_CCTV_PORTS.toList())
            .filter { it in 1..65535 }
            .distinct()

        coroutineScope {
            targets.map { port ->
                launch {
                    var s: Socket? = null
                    try {
                        s = Socket()
                        s.connect(InetSocketAddress(ip, port), timeoutMs)
                        open.add(port)
                    } catch (_: Exception) {
                    } finally {
                        try { s?.close() } catch (_: Exception) {}
                    }
                }
            }.joinAll()
        }

        val openSnapshot = open.toSet()

        // Filter out purely video/SDK streaming ports to find genuine web candidates
        val webCandidates = openSnapshot.filter { it !in NON_WEB_PORTS }

        // Sanitize candidatePort so it is never a proprietary SDK port
        val safeCandidate = if (candidatePort in NON_WEB_PORTS) 80 else candidatePort

        // Find exact HTTP response
        val detectedWeb = when {
            safeCandidate in webCandidates && isHttpPort(ip, safeCandidate, 350) -> safeCandidate
            80 in webCandidates -> 80
            else -> {
                val httpConfirmed = webCandidates.firstOrNull { isHttpPort(ip, it, 350) }
                if (httpConfirmed != null) {
                    httpConfirmed
                } else {
                    // Preference order for standard CCTV Web / HTTPS ports
                    webCandidates.firstOrNull { it == 80 }
                        ?: webCandidates.firstOrNull { it in listOf(8080, 8081, 8088, 8888, 81, 82, 88, 8008, 443, 8443) }
                        ?: (if (safeCandidate in webCandidates) safeCandidate else (webCandidates.firstOrNull() ?: 80))
                }
            }
        }

        val finalWeb = if (detectedWeb !in NON_WEB_PORTS && detectedWeb > 0) detectedWeb else 80
        Pair(finalWeb, openSnapshot)
    }

    suspend fun scanPortsRange(
        ip: String,
        minPort: Int = 80,
        maxPort: Int = 9000,
        timeoutMs: Int = 100,
        concurrency: Int = 100
    ): List<Int> = withContext(Dispatchers.IO) {
        val open = Collections.synchronizedList(mutableListOf<Int>())
        val semaphore = Semaphore(concurrency)

        // 1. Quét ưu tiên các cổng CCTV thông dụng trước (Phát hiện ngay trong ~60ms)
        val prioritySet = (COMMON_CCTV_PORTS.filter { it in minPort..maxPort } + listOf(37777, 34567, 554, 8000)).toSet()
        val priorityJobs = prioritySet.map { port ->
            launch {
                semaphore.withPermit {
                    var s: Socket? = null
                    try {
                        s = Socket()
                        s.connect(InetSocketAddress(ip, port), timeoutMs)
                        open.add(port)
                    } catch (_: Exception) {
                    } finally {
                        try { s?.close() } catch (_: Exception) {}
                    }
                }
            }
        }
        priorityJobs.joinAll()

        // 2. Quét các cổng còn lại nếu cần
        val remaining = (minPort..maxPort).filter { it !in prioritySet }
        val remainingJobs = remaining.map { port ->
            launch {
                semaphore.withPermit {
                    var s: Socket? = null
                    try {
                        s = Socket()
                        s.connect(InetSocketAddress(ip, port), timeoutMs)
                        open.add(port)
                    } catch (_: Exception) {
                    } finally {
                        try { s?.close() } catch (_: Exception) {}
                    }
                }
            }
        }
        remainingJobs.joinAll()

        open.distinct().sorted()
    }
}
