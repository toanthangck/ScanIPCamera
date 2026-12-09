package com.scanipcamera.app.data.scanner

import android.util.Log
import com.company.NetSDK.CB_fSearchDevicesCB
import com.company.NetSDK.CtrlType
import com.company.NetSDK.DEVICE_IP_SEARCH_INFO
import com.company.NetSDK.DEVICE_NET_INFO_EX
import com.company.NetSDK.EM_LOGIN_SPAC_CAP_TYPE
import com.company.NetSDK.FinalVar
import com.company.NetSDK.INetSDK
import com.company.NetSDK.NET_DEVICEINFO_Ex
import com.company.NetSDK.NET_IN_INIT_DEVICE_ACCOUNT
import com.company.NetSDK.NET_IN_LOGIN_WITH_HIGHLEVEL_SECURITY
import com.company.NetSDK.NET_IN_SET_DEV_WIFI
import com.company.NetSDK.NET_OUT_INIT_DEVICE_ACCOUNT
import com.company.NetSDK.NET_OUT_SET_DEV_WIFI
import com.company.NetSDK.NET_IN_INIT_DEVICE_ACCESS
import com.company.NetSDK.NET_IN_INIT_DEVICE_SET_PROTOCOL_AGREE_INFO
import com.company.NetSDK.NET_OUT_INIT_DEVICE_ACCESS
import com.company.NetSDK.NET_OUT_INIT_DEVICE_SET_PROTOCOL_AGREE_INFO
import com.company.NetSDK.NET_OUT_LOGIN_WITH_HIGHLEVEL_SECURITY
import com.company.NetSDK.NET_PARAM
import com.company.NetSDK.NET_TIME
import com.company.NetSDK.SDK_HARDDISK_STATE
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.DeviceCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DevHddInfo(
    val index: Int,
    val totalGb: Double,
    val freeGb: Double,
    val status: Int,
    val statusText: String
)

/**
 * High-performance wrapper around Dahua's official NetSDK (libnetsdk.so / INetSDK.jar).
 * Provides native discovery, IP modification, and device capability detection.
 */
object DahuaNetSdkManager {
    private const val TAG = "DahuaNetSdkManager"
    private var isInitialized = false
    private var searchHandle: Long = 0

    @Synchronized
    fun init(): Boolean {
        if (isInitialized) return true
        return try {
            INetSDK.LoadLibrarys()
            val ok = INetSDK.Init { _, _, _ -> }
            if (ok) {
                INetSDK.SetGDPREnable(true)
                val netParam = NET_PARAM().apply {
                    nConnectTime = 5000
                    nWaittime = 5000
                    nSearchRecordTime = 10000
                }
                INetSDK.SetNetworkParam(netParam)
                isInitialized = true
                Log.d(TAG, "Dahua NetSDK initialized successfully.")
            } else {
                Log.e(TAG, "Dahua NetSDK INetSDK.Init() returned false")
            }
            ok
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize Dahua NetSDK", t)
            false
        }
    }

    private fun parseString(bytes: ByteArray): String {
        val len = bytes.indexOfFirst { it == 0.toByte() }.let { if (it >= 0) it else bytes.size }
        return String(bytes, 0, len, Charsets.UTF_8).trim()
    }

    /**
     * Trạng thái khởi tạo theo tài liệu NetSDK (byInitStatus / trường "Init" của DHDiscover):
     *   bit0~1: 0 = thiết bị đời cũ (không có chức năng khởi tạo → coi như đã kích hoạt)
     *           1 = CHƯA khởi tạo
     *           2 = ĐÃ khởi tạo
     *   các bit cao hơn mô tả tính năng khác (truy cập cloud, kết nối trực tiếp điện thoại...)
     *   và KHÔNG liên quan tới trạng thái kích hoạt.
     *
     * Lưu ý: dwUnLoginFuncMask KHÔNG phải cờ "chưa kích hoạt" (bit0 = hỗ trợ quét/cấu hình Wi-Fi
     * khi chưa đăng nhập). Camera IMOU Wi-Fi luôn bật bit này nên trước đây bị báo nhầm "chưa kích hoạt".
     */
    fun isActivatedFromInitStatus(initStatus: Int?): Boolean {
        if (initStatus == null) return true
        return (initStatus and 0x03) != 1
    }

    /** Chuẩn hoá MAC để làm khoá tra cứu: chữ thường, dấu ':' */
    fun macKey(mac: String): String = mac.trim().lowercase().replace("-", ":")

    /**
     * Lưu lại nguyên bản cấu trúc DEVICE_NET_INFO_EX mà SDK trả về khi tìm thấy thiết bị.
     * Các hàm ModifyDevice / InitDevAccount của NetSDK cần đúng dữ liệu gốc này
     * (MAC đúng định dạng, byPwdResetWay, byInitStatus, verifyData...), tự dựng struct mới sẽ bị từ chối.
     */
    private val rawInfoCache = java.util.concurrent.ConcurrentHashMap<String, DEVICE_NET_INFO_EX>()

    fun cachedRawInfo(mac: String): DEVICE_NET_INFO_EX? = rawInfoCache[macKey(mac)]

    private fun cacheRawInfo(mac: String, info: DEVICE_NET_INFO_EX) {
        if (mac.isNotBlank()) rawInfoCache[macKey(mac)] = info
    }

    /** Sao chép sâu struct (lớp SDK implements Serializable) để chỉnh sửa mà không làm hỏng bản cache. */
    private fun deepCopy(info: DEVICE_NET_INFO_EX): DEVICE_NET_INFO_EX {
        val bos = java.io.ByteArrayOutputStream()
        java.io.ObjectOutputStream(bos).use { it.writeObject(info) }
        return java.io.ObjectInputStream(java.io.ByteArrayInputStream(bos.toByteArray())).use {
            it.readObject() as DEVICE_NET_INFO_EX
        }
    }

    private fun putString(target: ByteArray, value: String) {
        java.util.Arrays.fill(target, 0.toByte())
        val bytes = value.toByteArray(Charsets.UTF_8)
        System.arraycopy(bytes, 0, target, 0, minOf(bytes.size, target.size - 1))
    }

    /** Diễn giải mã lỗi NetSDK hay gặp khi kích hoạt / đổi IP. */
    fun describeError(code: Int): String {
        // Mã lỗi NetSDK có dạng 0x80000000 | n
        return when (code and 0x7FFFFFFF) {
            0 -> "Thiết bị không phản hồi"
            100 -> "Sai mật khẩu"
            101 -> "Tài khoản không tồn tại"
            102 -> "Hết thời gian chờ đăng nhập"
            103 -> "Tài khoản đang đăng nhập ở nơi khác"
            104 -> "Tài khoản bị khoá do nhập sai nhiều lần"
            2178 -> "Thiết bị đã được kích hoạt trước đó"
            1868 -> "Thiết bị chưa được khởi tạo (cần kích hoạt trước)"
            1104 -> "Mật khẩu không hợp lệ"
            1103 -> "Mật khẩu không đủ mạnh (8-32 ký tự, có ít nhất 2 loại: chữ, số, ký tự đặc biệt)"
            else -> "Mã lỗi NetSDK ${code and 0x7FFFFFFF}"
        }
    }

    /** Mã lỗi gần nhất của NetSDK (đã bỏ bit 0x80000000). */
    fun lastErrorCode(): Int = try { INetSDK.GetLastError() and 0x7FFFFFFF } catch (t: Throwable) { -1 }

    /** Lỗi xác thực (sai mật khẩu / không có tài khoản / bị khoá): không được thử đăng nhập lại để tránh khoá tài khoản. */
    fun isAuthError(code: Int): Boolean = (code and 0x7FFFFFFF) in setOf(100, 101, 104)

    /** Tài khoản đang bị khoá do nhập sai nhiều lần. */
    fun isLockedError(code: Int): Boolean = (code and 0x7FFFFFFF) == 104

    fun parseDeviceNetInfo(info: DEVICE_NET_INFO_EX): CameraDevice? {
        val ip = parseString(info.szIP)
        if (ip.isBlank() || ip.contains("/")) return null

        val serialNo = parseString(info.szSerialNo)
        val rawMac = parseString(info.szMac)
        val mac = when {
            rawMac.contains(":") || rawMac.contains("-") -> rawMac.uppercase().replace("-", ":")
            info.szMac.size >= 6 && info.szMac.take(6).any { it != 0.toByte() } -> {
                info.szMac.take(6).joinToString(":") { "%02X".format(it) }
            }
            else -> rawMac
        }

        val detailType = parseString(info.szDetailType)
        val devType = parseString(info.szDeviceType)
        val vendor = parseString(info.szVendor)
        val model = when {
            detailType.isNotBlank() -> detailType
            devType.isNotBlank() -> devType
            else -> "Dahua Device"
        }

        val softVer = parseString(info.szDevSoftVersion)
        val submask = parseString(info.szSubmask)
        val gateway = parseString(info.szGateway)

        val httpPort = if (info.nHttpPort > 0) info.nHttpPort else 80
        val sdkPort = if (info.nPort > 0) info.nPort else 37777
        val channels = if (info.wVideoInputCh > 0) info.wVideoInputCh else 0

        val (category, detectedChannels) = CameraDevice.detectCategoryAndChannels(model, "$vendor $serialNo")
        val finalChannels = if (channels > 0) channels else detectedChannels
        val brand = DeviceBrand.fromModelOrVendor("$vendor $model $serialNo $mac").let {
            if (it == DeviceBrand.UNKNOWN || it == DeviceBrand.ONVIF) {
                val macBrand = DeviceBrand.fromMacAddress(mac)
                if (macBrand != DeviceBrand.UNKNOWN) macBrand else DeviceBrand.DAHUA
            } else it
        }

        val rawInit = info.byInitStatus.toInt() and 0xFF
        val isActivated = isActivatedFromInitStatus(rawInit)
        cacheRawInfo(mac, info)

        return CameraDevice(
            id = if (mac.isNotBlank()) mac else (if (serialNo.isNotBlank()) serialNo else ip),
            brand = brand,
            category = category,
            channelCount = finalChannels,
            model = model,
            serialNumber = serialNo,
            macAddress = mac,
            ipv4Address = ip,
            ipv4SubnetMask = if (submask.isNotBlank()) submask else "255.255.255.0",
            ipv4Gateway = if (gateway.isNotBlank()) gateway else "192.168.1.1",
            isDhcpEnabled = info.bDhcpEn,
            isActivated = isActivated,
            httpPort = httpPort,
            sdkPort = sdkPort,
            rtspPort = 554,
            firmwareVersion = softVer,
            rawProtocol = "DHIP/NETSDK",
            verifiedOpenPorts = setOfNotNull(httpPort, sdkPort, 554)
        )
    }

    @Synchronized
    fun startSearch(onDeviceFound: (CameraDevice) -> Unit): Boolean {
        if (!init()) return false
        stopSearch()

        val callback = CB_fSearchDevicesCB { info ->
            if (info != null) {
                parseDeviceNetInfo(info)?.let { device ->
                    onDeviceFound(device)
                }
            }
        }

        searchHandle = INetSDK.StartSearchDevices(callback)
        Log.d(TAG, "Started Dahua NetSDK device search, handle=$searchHandle")
        return searchHandle != 0L
    }

    @Synchronized
    fun stopSearch() {
        if (searchHandle != 0L) {
            try {
                INetSDK.StopSearchDevices(searchHandle)
            } catch (t: Throwable) {
                Log.w(TAG, "Error stopping search: ${t.message}")
            }
            searchHandle = 0L
        }
    }

    suspend fun searchDeviceByIp(ip: String): CameraDevice? = withContext(Dispatchers.IO) {
        if (!init() || ip.isBlank()) return@withContext null
        val foundDevice = java.util.concurrent.atomic.AtomicReference<CameraDevice?>(null)
        val info = DEVICE_IP_SEARCH_INFO().apply {
            nIpNum = 1
            val ipBytes = ip.toByteArray(Charsets.UTF_8)
            System.arraycopy(ipBytes, 0, szIP[0], 0, minOf(ipBytes.size, 63))
        }
        val callback = CB_fSearchDevicesCB { netInfo ->
            if (netInfo != null) {
                val dev = parseDeviceNetInfo(netInfo)
                if (dev != null && dev.ipv4Address == ip) {
                    foundDevice.set(dev)
                }
            }
        }
        val ok = INetSDK.SearchDevicesByIPs(info, callback, 1500)
        if (ok) foundDevice.get() else null
    }

    /**
     * Tìm lại một thiết bị cụ thể (theo MAC, kèm IP nếu biết) để lấy struct gốc mới nhất và trạng thái thật.
     * Dùng cả tìm kiếm unicast theo IP lẫn tìm kiếm broadcast/multicast của SDK.
     */
    suspend fun findDevice(mac: String, ip: String = "", timeoutMs: Long = 3500): CameraDevice? =
        withContext(Dispatchers.IO) {
            if (!init()) return@withContext null
            val wantMac = macKey(mac)
            val found = java.util.concurrent.atomic.AtomicReference<CameraDevice?>(null)
            val matches: (CameraDevice) -> Boolean = { dev ->
                (wantMac.isNotBlank() && macKey(dev.macAddress) == wantMac) ||
                    (wantMac.isBlank() && ip.isNotBlank() && dev.ipv4Address == ip)
            }

            // 1. Unicast theo IP (nhanh, đi được cả khi router chặn broadcast)
            if (ip.isNotBlank()) {
                try {
                    val info = DEVICE_IP_SEARCH_INFO().apply {
                        nIpNum = 1
                        val ipBytes = ip.trim().toByteArray(Charsets.UTF_8)
                        System.arraycopy(ipBytes, 0, szIP[0], 0, minOf(ipBytes.size, szIP[0].size - 1))
                    }
                    INetSDK.SearchDevicesByIPs(info, CB_fSearchDevicesCB { netInfo ->
                        if (netInfo != null) parseDeviceNetInfo(netInfo)?.let { if (matches(it)) found.set(it) }
                    }, 1500)
                } catch (t: Throwable) {
                    Log.w(TAG, "SearchDevicesByIPs error: ${t.message}")
                }
            }
            found.get()?.let { return@withContext it }

            // 2. Broadcast/multicast, chờ tới khi thấy đúng MAC
            var handle = 0L
            try {
                handle = INetSDK.StartSearchDevices(CB_fSearchDevicesCB { netInfo ->
                    if (netInfo != null) parseDeviceNetInfo(netInfo)?.let { if (matches(it)) found.set(it) }
                })
                val deadline = System.currentTimeMillis() + timeoutMs
                while (found.get() == null && System.currentTimeMillis() < deadline) {
                    kotlinx.coroutines.delay(150)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "findDevice search error: ${t.message}")
            } finally {
                if (handle != 0L) try { INetSDK.StopSearchDevices(handle) } catch (_: Throwable) {}
            }
            found.get()
        }

    /**
     * Đổi IP thiết bị Dahua/IMOU/KBVISION bằng NetSDK ModifyDevice.
     * Bắt buộc dùng lại struct gốc mà SDK trả về khi tìm thấy thiết bị (dựng struct mới sẽ bị thiết bị bỏ qua).
     */
    suspend fun modifyDevice(
        currentIp: String,
        macAddress: String,
        newIp: String,
        newMask: String,
        newGateway: String,
        isDhcp: Boolean = false,
        username: String = "admin",
        password: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!init()) return@withContext Result.failure(Exception("Không khởi tạo được NetSDK Dahua"))
        try {
            // Luôn tìm lại để có struct mới nhất (IP/MAC có thể vừa thay đổi)
            val current = findDevice(macAddress, currentIp, 3000)
            val raw = cachedRawInfo(current?.macAddress ?: macAddress) ?: cachedRawInfo(macAddress)
                ?: return@withContext Result.failure(
                    Exception("Không tìm thấy thiết bị ${macAddress.ifBlank { currentIp }} qua NetSDK. Kiểm tra điện thoại và camera cùng mạng LAN.")
                )

            val netInfo = deepCopy(raw).apply {
                iIPVersion = 4
                putString(szIP, newIp.trim())
                putString(szSubmask, newMask.trim())
                putString(szGateway, newGateway.trim())
                bDhcpEn = isDhcp
                putString(szUserName, username.trim())
                putString(szPassWord, password)
                if (bNewWordLen) putString(szNewPassWord, password)
                if (bNewUserName) putString(szNewUserName, username.trim())
            }
            val ok = INetSDK.ModifyDevice(netInfo, 5000)
            Log.d(TAG, "INetSDK.ModifyDevice returned $ok for ${parseString(raw.szMac)} -> $newIp")
            if (!ok) {
                val err = lastErrorCode()
                return@withContext Result.failure(Exception("Đổi IP thất bại: ${describeError(err)}"))
            }

            // Xác minh: tìm lại thiết bị ở IP mới
            kotlinx.coroutines.delay(2500)
            val after = findDevice(current?.macAddress ?: macAddress, if (isDhcp) "" else newIp, 5000)
            when {
                after != null && (isDhcp || after.ipv4Address == newIp.trim()) ->
                    Result.success("Đã đổi IP thành công: ${after.ipv4Address}")
                after != null ->
                    Result.failure(Exception("Thiết bị nhận lệnh nhưng IP hiện tại vẫn là ${after.ipv4Address}"))
                else ->
                    Result.success("Thiết bị đã nhận lệnh đổi IP sang $newIp (đang khởi động lại mạng, quét lại sau vài giây để kiểm tra)")
            }
        } catch (t: Throwable) {
            Log.e(TAG, "ModifyDevice failed", t)
            Result.failure(Exception("Lỗi NetSDK khi đổi IP: ${t.message}"))
        }
    }

    fun login(ip: String, port: Int = 37777, username: String = "admin", password: String = ""): Long {
        if (!init()) return 0L
        try {
            val stuIn = NET_IN_LOGIN_WITH_HIGHLEVEL_SECURITY().apply {
                val ipBytes = ip.trim().toByteArray(Charsets.UTF_8)
                System.arraycopy(ipBytes, 0, szIP, 0, minOf(ipBytes.size, szIP.size))
                nPort = port
                val userBytes = username.trim().toByteArray(Charsets.UTF_8)
                System.arraycopy(userBytes, 0, szUserName, 0, minOf(userBytes.size, szUserName.size))
                // Không trim mật khẩu: mật khẩu có thể chứa khoảng trắng ở đầu/cuối
                val pwdBytes = password.toByteArray(Charsets.UTF_8)
                System.arraycopy(pwdBytes, 0, szPassword, 0, minOf(pwdBytes.size, szPassword.size - 1))
                emSpecCap = EM_LOGIN_SPAC_CAP_TYPE.EM_LOGIN_SPEC_CAP_TCP
            }
            val stuOut = NET_OUT_LOGIN_WITH_HIGHLEVEL_SECURITY()
            val handle = INetSDK.LoginWithHighLevelSecurity(stuIn, stuOut)
            if (handle != 0L) return handle

            // Sai mật khẩu / tài khoản bị khoá: KHÔNG thử lại bằng LoginEx2 (mỗi lần thử bị tính là 1 lần sai → nhanh bị khoá)
            if (isAuthError(lastErrorCode())) return 0L

            val devInfo = NET_DEVICEINFO_Ex()
            return INetSDK.LoginEx2(ip.trim(), port, username.trim(), password, 0, null, devInfo, 0)
        } catch (t: Throwable) {
            Log.e(TAG, "Login failed for $ip", t)
            return 0L
        }
    }

    fun logout(handle: Long) {
        if (handle != 0L) {
            try {
                INetSDK.Logout(handle)
            } catch (t: Throwable) {
                Log.w(TAG, "Logout error: ${t.message}")
            }
        }
    }

    suspend fun queryDeviceTime(
        ip: String,
        port: Int = 37777,
        user: String = "admin",
        pass: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val handle = login(ip, port, user, pass)
        if (handle == 0L) {
            return@withContext Result.failure(Exception("Đăng nhập thất bại: ${describeError(INetSDK.GetLastError())}"))
        }
        try {
            val netTime = NET_TIME()
            val ok = INetSDK.QueryDeviceTime(handle, netTime, 3000)
            if (ok) {
                val formatted = String.format(
                    Locale.US,
                    "%04d-%02d-%02d %02d:%02d:%02d",
                    netTime.dwYear, netTime.dwMonth, netTime.dwDay,
                    netTime.dwHour, netTime.dwMinute, netTime.dwSecond
                )
                Result.success(formatted)
            } else {
                Result.failure(Exception("Không đọc được giờ (Mã lỗi: ${INetSDK.GetLastError()})"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            logout(handle)
        }
    }

    suspend fun syncDeviceTime(
        ip: String,
        port: Int = 37777,
        user: String = "admin",
        pass: String = "",
        targetDate: Date = Date()
    ): Result<String> = withContext(Dispatchers.IO) {
        val handle = login(ip, port, user, pass)
        if (handle == 0L) {
            return@withContext Result.failure(Exception("Đăng nhập thất bại: ${describeError(INetSDK.GetLastError())}"))
        }
        try {
            val cal = Calendar.getInstance().apply { time = targetDate }
            val netTime = NET_TIME().apply {
                setTime(
                    cal.get(Calendar.YEAR).toLong(),
                    (cal.get(Calendar.MONTH) + 1).toLong(),
                    cal.get(Calendar.DAY_OF_MONTH).toLong(),
                    cal.get(Calendar.HOUR_OF_DAY).toLong(),
                    cal.get(Calendar.MINUTE).toLong(),
                    cal.get(Calendar.SECOND).toLong()
                )
            }
            val ok = INetSDK.SetupDeviceTime(handle, netTime)
            if (ok) {
                val formatted = String.format(
                    Locale.US,
                    "%04d-%02d-%02d %02d:%02d:%02d",
                    netTime.dwYear, netTime.dwMonth, netTime.dwDay,
                    netTime.dwHour, netTime.dwMinute, netTime.dwSecond
                )
                Result.success(formatted)
            } else {
                Result.failure(Exception("Không thể đồng bộ giờ (Mã lỗi: ${INetSDK.GetLastError()})"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            logout(handle)
        }
    }

    suspend fun configureNtpAndTimeZone(
        ip: String,
        port: Int = 37777,
        user: String = "admin",
        pass: String = "",
        ntpServer: String = "vn.pool.ntp.org",
        enableNtp: Boolean = true,
        tzIndex: Int = 12 // 12 = GMT+7 (Bangkok, Hanoi, Jakarta)
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val handle = login(ip, port, user, pass)
        if (handle == 0L) {
            return@withContext Result.failure(Exception("Đăng nhập thất bại: ${describeError(INetSDK.GetLastError())}"))
        }
        try {
            val cfg = com.company.NetSDK.SDKDEV_NTP_CFG().apply {
                bEnable = enableNtp
                nHostPort = 123
                nUpdateInterval = 60
                nTimeZone = tzIndex
                val bytes = ntpServer.toByteArray(Charsets.UTF_8)
                System.arraycopy(bytes, 0, szDomainName, 0, Math.min(bytes.size, szDomainName.size))
            }
            val ok = INetSDK.SetDevConfig(handle, FinalVar.SDK_DEV_NTP_CFG, -1, arrayOf(cfg), 3000)
            if (ok) {
                Result.success(true)
            } else {
                Result.failure(Exception("SetDevConfig NTP thất bại (Mã lỗi: ${INetSDK.GetLastError()})"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            logout(handle)
        }
    }

    // ------------------------------------------------------------------ DDNS

    private fun loginFailure(): Exception =
        Exception("Đăng nhập đầu ghi thất bại: ${describeError(lastErrorCode())}")

    /** Đăng nhập thử rồi đăng xuất ngay (kiểm tra tài khoản/mật khẩu đầu ghi). */
    suspend fun checkLogin(ip: String, port: Int, user: String, pass: String): Result<Unit> = withContext(Dispatchers.IO) {
        val h = login(ip, port, user, pass)
        if (h == 0L) Result.failure(loginFailure()) else { logout(h); Result.success(Unit) }
    }

    /** Đọc các mục DDNS của đầu ghi (ưu tiên cấu hình JSON, lỗi thì dùng struct SDK_DEV_MULTI_DDNS). */
    suspend fun getDdnsConfig(ip: String, port: Int, user: String, pass: String): Result<List<com.scanipcamera.app.data.ddns.DahuaDdnsSettings>> =
        withContext(Dispatchers.IO) {
            val h = login(ip, port, user, pass)
            if (h == 0L) return@withContext Result.failure(loginFailure())
            try {
                val list = readDdnsJson(h)?.let { com.scanipcamera.app.data.ddns.DahuaDdnsJson.read(it) }
                    ?: readDdnsStruct(h)?.let { cfg -> structEntries(cfg).map { toSettings(it) } }
                    ?: return@withContext Result.failure(Exception("Đầu ghi không trả về cấu hình DDNS (mã lỗi ${lastErrorCode()})"))
                Result.success(list)
            } catch (t: Throwable) {
                Result.failure(Exception("Lỗi đọc DDNS: ${t.message}"))
            } finally { logout(h) }
        }

    /** Ghi một mục DDNS (theo [s].serverType) rồi đọc lại để xác nhận; các mục khác giữ nguyên. */
    suspend fun setDdnsConfig(ip: String, port: Int, user: String, pass: String, s: com.scanipcamera.app.data.ddns.DahuaDdnsSettings): Result<Unit> =
        withContext(Dispatchers.IO) {
            val h = login(ip, port, user, pass)
            if (h == 0L) return@withContext Result.failure(loginFailure())
            try {
                fun applied(list: List<com.scanipcamera.app.data.ddns.DahuaDdnsSettings>) = list.any {
                    it.enabled && it.serverHost.equals(s.serverHost, true) && it.domain.equals(s.domain, true) && it.username == s.username
                }
                // 1) JSON
                val json = readDdnsJson(h)
                if (json != null) {
                    val table = com.scanipcamera.app.data.ddns.DahuaDdnsJson.apply(json, s).toCharArray()
                    val err: Int? = 0
                    val restart: Int? = 0
                    val ok = INetSDK.SetNewDevConfig(h, "DDNS", -1, table, table.size.toLong(), err, restart, 5000)
                    if (ok && readDdnsJson(h)?.let { applied(com.scanipcamera.app.data.ddns.DahuaDdnsJson.read(it)) } == true) {
                        return@withContext Result.success(Unit)
                    }
                    Log.w(TAG, "SetNewDevConfig DDNS ok=$ok err=${lastErrorCode()}, thử struct")
                }
                // 2) Struct
                val cfg = readDdnsStruct(h) ?: return@withContext Result.failure(Exception("Đầu ghi không hỗ trợ đọc cấu hình DDNS (mã lỗi ${lastErrorCode()})"))
                val entries = structEntries(cfg)
                val target = entries.firstOrNull { b(it.szServerType) == s.serverType }
                    ?: entries.firstOrNull { b(it.szServerType) != com.scanipcamera.app.data.ddns.DahuaDdnsJson.PRIVATE_TYPE }
                    ?: return@withContext Result.failure(Exception("Đầu ghi này không cho nhập máy chủ DDNS riêng"))
                target.bEnable = s.enabled
                putString(target.szServerIp, s.serverHost)
                target.dwServerPort = s.serverPort
                putString(target.szDomainName, s.domain)
                putString(target.szUserName, s.username)
                putString(target.szUserPsw, s.password)
                s.keepAliveMin?.let { target.dwAlivePeriod = it * 60 }
                val ok2 = INetSDK.SetDevConfig(h, FinalVar.SDK_DEV_MULTI_DDNS, -1, arrayOf<Any>(cfg), 5000)
                if (!ok2) return@withContext Result.failure(Exception("Ghi cấu hình DDNS thất bại (mã lỗi ${lastErrorCode()})"))
                val verify = readDdnsStruct(h)?.let { c -> structEntries(c).map { toSettings(it) } }.orEmpty()
                if (applied(verify)) Result.success(Unit)
                else Result.failure(Exception("Đầu ghi nhận lệnh nhưng cấu hình DDNS không thay đổi"))
            } catch (t: Throwable) {
                Result.failure(Exception("Lỗi ghi DDNS: ${t.message}"))
            } finally { logout(h) }
        }

    private fun readDdnsJson(h: Long): String? = readConfigJson(h, "DDNS")

    /** Đọc một nhóm cấu hình dạng JSON (GetNewDevConfig), null nếu đầu ghi không hỗ trợ. */
    private fun readConfigJson(h: Long, name: String): String? = try {
        val buf = CharArray(64 * 1024)
        val err: Int? = 0
        if (INetSDK.GetNewDevConfig(h, name, -1, buf, buf.size, err, 5000)) String(buf).trimEnd(Char(0)).takeIf { it.contains("table") } else null
    } catch (t: Throwable) { null }

    /** Mạng (IP, gateway, DNS) và UPnP của đầu ghi; mỗi phần null nếu đầu ghi không trả. */
    suspend fun getNetworkInfo(ip: String, port: Int, user: String, pass: String):
        Result<Pair<com.scanipcamera.app.data.ddns.DvrNetwork?, com.scanipcamera.app.data.ddns.UpnpInfo?>> = withContext(Dispatchers.IO) {
        val h = login(ip, port, user, pass)
        if (h == 0L) return@withContext Result.failure(loginFailure())
        try {
            val net = readConfigJson(h, "Network")?.let { com.scanipcamera.app.data.ddns.DahuaNetworkJson.readNetwork(it) }
            val upnp = readConfigJson(h, "UPnP")?.let { com.scanipcamera.app.data.ddns.DahuaNetworkJson.readUpnp(it) }
            Result.success(net to upnp)
        } catch (t: Throwable) {
            Result.failure(Exception("Lỗi đọc cấu hình mạng: ${t.message}"))
        } finally { logout(h) }
    }

    /** Đặt DNS cho card mạng mặc định rồi đọc lại để xác nhận. */
    suspend fun setDns(ip: String, port: Int, user: String, pass: String, dns1: String, dns2: String): Result<Unit> = withContext(Dispatchers.IO) {
        val h = login(ip, port, user, pass)
        if (h == 0L) return@withContext Result.failure(loginFailure())
        try {
            val json = readConfigJson(h, "Network") ?: return@withContext Result.failure(Exception("Đầu ghi không cho đọc cấu hình mạng (mã lỗi ${lastErrorCode()})"))
            val table = com.scanipcamera.app.data.ddns.DahuaNetworkJson.applyDns(json, dns1, dns2).toCharArray()
            val err: Int? = 0
            val restart: Int? = 0
            val ok = INetSDK.SetNewDevConfig(h, "Network", -1, table, table.size.toLong(), err, restart, 5000)
            val after = readConfigJson(h, "Network")?.let { com.scanipcamera.app.data.ddns.DahuaNetworkJson.readNetwork(it) }
            if (ok && after?.dns?.take(2) == listOf(dns1, dns2)) Result.success(Unit)
            else Result.failure(Exception("Ghi DNS thất bại (mã lỗi ${lastErrorCode()})"))
        } catch (t: Throwable) {
            Result.failure(Exception("Lỗi ghi DNS: ${t.message}"))
        } finally { logout(h) }
    }

    private fun readDdnsStruct(h: Long): com.company.NetSDK.SDKDEV_MULTI_DDNS_CFG? = try {
        val cfg = com.company.NetSDK.SDKDEV_MULTI_DDNS_CFG()
        val ret: Int? = 0
        if (INetSDK.GetDevConfig(h, FinalVar.SDK_DEV_MULTI_DDNS, -1, arrayOf<Any>(cfg), ret, 5000)) cfg else null
    } catch (t: Throwable) { null }

    private fun structEntries(cfg: com.company.NetSDK.SDKDEV_MULTI_DDNS_CFG) =
        (0 until cfg.dwDdnsServerNum.coerceAtMost(cfg.struDdnsServer?.size ?: 0)).map { cfg.struDdnsServer[it] }

    private fun b(x: ByteArray?): String = x?.let { String(it, Charsets.UTF_8).substringBefore(Char(0)) } ?: ""

    private fun toSettings(d: com.company.NetSDK.SDK_DDNS_SERVER_CFG) = com.scanipcamera.app.data.ddns.DahuaDdnsSettings(
        enabled = d.bEnable, serverType = b(d.szServerType), serverHost = b(d.szServerIp), serverPort = d.dwServerPort,
        domain = b(d.szDomainName), username = b(d.szUserName), password = b(d.szUserPsw),
        keepAliveMin = d.dwAlivePeriod.takeIf { it > 0 }?.let { it / 60 }
    )

    suspend fun rebootDevice(
        ip: String,
        port: Int = 37777,
        user: String = "admin",
        pass: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val handle = login(ip, port, user, pass)
        if (handle == 0L) {
            return@withContext Result.failure(Exception("Đăng nhập thất bại: ${describeError(INetSDK.GetLastError())}"))
        }
        try {
            val ok = INetSDK.ControlDevice(handle, CtrlType.SDK_CTRL_REBOOT, null, 3000)
            if (ok) {
                Result.success("Khởi động lại thiết bị Dahua thành công qua NetSDK!")
            } else {
                Result.failure(Exception("Lệnh khởi động lại thất bại (Mã lỗi: ${INetSDK.GetLastError()})"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            logout(handle)
        }
    }

    fun ptzControl(
        loginHandle: Long,
        channel: Int,
        command: Int,
        param1: Byte = 4,
        param2: Byte = 4,
        bStop: Boolean = false
    ): Boolean {
        if (loginHandle == 0L) return false
        return try {
            INetSDK.SDKPTZControl(loginHandle, channel, command, param1, param2, 0.toByte(), bStop)
        } catch (t: Throwable) {
            Log.e(TAG, "ptzControl failed", t)
            false
        }
    }

    /**
     * Kích hoạt (khởi tạo mật khẩu admin) thiết bị Dahua/IMOU/KBVISION còn mới.
     *
     * Theo đúng quy trình demo NetSDK:
     *  - Lấy struct gốc của thiết bị từ kết quả tìm kiếm (MAC đúng nguyên dạng, byInitStatus, byPwdResetWay).
     *  - byPwdResetWay: bit0 = khôi phục qua SĐT, bit1 = khôi phục qua email (trước đây bị đảo ngược).
     *  - InitDevAccountByIP(in, out, wait, szLocalIp, szDeviceIP): IP thiết bị là tham số CUỐI
     *    (trước đây truyền nhầm IP thiết bị vào vị trí IP cục bộ nên lệnh luôn thất bại).
     *  - Sau đó tìm lại thiết bị để xác nhận trạng thái thật trước khi báo thành công.
     */
    suspend fun initDeviceAccount(
        mac: String,
        targetIp: String = "",
        username: String = "admin",
        password: String,
        email: String = "",
        cellphone: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!init()) return@withContext Result.failure(Exception("Không khởi tạo được NetSDK Dahua"))
        try {
            val cleanTargetIp = targetIp.trim()
            val before = findDevice(mac, cleanTargetIp, 3000)
            val raw = cachedRawInfo(before?.macAddress ?: mac) ?: cachedRawInfo(mac)
            val effectiveMac = before?.macAddress?.takeIf { it.isNotBlank() } ?: mac
            if (before != null && before.isActivated) {
                return@withContext Result.failure(Exception("Thiết bị đã được kích hoạt rồi, không cần kích hoạt lại"))
            }

            val resetWay = (raw?.byPwdResetWay?.toInt() ?: 0) and 0xFF
            val needsPhone = (resetWay and 0x01) != 0
            val needsMail = (resetWay and 0x02) != 0

            val stuIn = NET_IN_INIT_DEVICE_ACCOUNT().apply {
                if (raw != null) {
                    System.arraycopy(raw.szMac, 0, szMac, 0, minOf(raw.szMac.size, szMac.size))
                    byInitStatus = raw.byInitStatus
                } else {
                    putString(szMac, macKey(effectiveMac))
                }
                putString(szUserName, username.trim())
                putString(szPwd, password)
                byPwdResetWay = resetWay.toByte()
                if (email.isNotBlank()) putString(szMail, email.trim())
                if (cellphone.isNotBlank()) putString(szCellPhone, cellphone.trim())
            }
            val stuOut = NET_OUT_INIT_DEVICE_ACCOUNT()

            var ok = false
            var err = 0
            if (cleanTargetIp.isNotBlank()) {
                Log.d(TAG, "InitDevAccountByIP dev=$cleanTargetIp mac=$mac resetWay=$resetWay")
                ok = INetSDK.InitDevAccountByIP(stuIn, stuOut, 5000, null, cleanTargetIp)
                if (!ok) err = lastErrorCode()
            }
            if (!ok) {
                // Broadcast theo MAC: dùng được cả khi camera khác dải IP với điện thoại
                Log.d(TAG, "InitDevAccount broadcast mac=$mac")
                ok = INetSDK.InitDevAccount(stuIn, stuOut, 5000, null)
                if (!ok) err = lastErrorCode()
            }

            if (!ok) {
                var msg = describeError(err)
                if (needsMail && email.isBlank()) msg += ". Thiết bị này yêu cầu nhập email khôi phục mật khẩu."
                else if (needsPhone && cellphone.isBlank()) msg += ". Thiết bị này yêu cầu số điện thoại khôi phục mật khẩu."
                return@withContext Result.failure(Exception("Kích hoạt thất bại: $msg"))
            }

            // Bước phụ (không bắt buộc): đồng ý điều khoản & bật truy cập cloud để web/app không hỏi lại
            try {
                val agreeIn = NET_IN_INIT_DEVICE_SET_PROTOCOL_AGREE_INFO().apply {
                    System.arraycopy(stuIn.szMac, 0, szMac, 0, minOf(stuIn.szMac.size, szMac.size))
                    bProtocolEnable = true
                }
                INetSDK.InitDevSetProtocolAgree(agreeIn, NET_OUT_INIT_DEVICE_SET_PROTOCOL_AGREE_INFO(), 3000, null)
            } catch (t: Throwable) {
                Log.w(TAG, "InitDevSetProtocolAgree error: ${t.message}")
            }
            try {
                val accessIn = NET_IN_INIT_DEVICE_ACCESS().apply {
                    System.arraycopy(stuIn.szMac, 0, szMac, 0, minOf(stuIn.szMac.size, szMac.size))
                    putString(szUserName, username.trim())
                    putString(szPwd, password)
                    byNetAccess = 1.toByte()
                    byUpgradeCheck = 1.toByte()
                }
                val accessOut = NET_OUT_INIT_DEVICE_ACCESS()
                if (cleanTargetIp.isNotBlank()) {
                    INetSDK.InitDevAccessByIp(accessIn, accessOut, 3000, null, cleanTargetIp)
                } else {
                    INetSDK.InitDevAccess(accessIn, accessOut, 3000, null)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "InitDevAccess error: ${t.message}")
            }

            // Xác minh lại trạng thái thật
            kotlinx.coroutines.delay(1500)
            val after = findDevice(effectiveMac, cleanTargetIp, 4000)
            when {
                after == null -> Result.success("Thiết bị đã nhận lệnh kích hoạt (chưa xác nhận lại được, hãy quét lại để kiểm tra)")
                after.isActivated -> Result.success("Kích hoạt thành công!")
                else -> Result.failure(Exception("Thiết bị phản hồi OK nhưng vẫn ở trạng thái chưa kích hoạt"))
            }
        } catch (t: Throwable) {
            Log.e(TAG, "initDeviceAccount failed", t)
            Result.failure(Exception("Lỗi NetSDK khi kích hoạt: ${t.message}"))
        }
    }

    suspend fun setDeviceWifi(
        ip: String,
        port: Int = 37777,
        mac: String = "",
        ssid: String,
        password: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!init()) return@withContext Result.failure(Exception("NetSDK chưa được khởi tạo"))
        try {
            val stuIn = NET_IN_SET_DEV_WIFI().apply {
                nPort = port
                nEnable = 1
                val ipBytes = ip.trim().toByteArray(Charsets.UTF_8)
                System.arraycopy(ipBytes, 0, szDevIP, 0, minOf(ipBytes.size, szDevIP.size))

                if (mac.isNotBlank()) {
                    val macBytes = mac.trim().toByteArray(Charsets.UTF_8)
                    System.arraycopy(macBytes, 0, szMacAddr, 0, minOf(macBytes.size, szMacAddr.size))
                }

                val ssidBytes = ssid.trim().toByteArray(Charsets.UTF_8)
                System.arraycopy(ssidBytes, 0, szSSID, 0, minOf(ssidBytes.size, szSSID.size))

                // Không trim mật khẩu Wi-Fi (WPA key có thể chứa khoảng trắng)
                val passBytes = password.toByteArray(Charsets.UTF_8)
                System.arraycopy(passBytes, 0, szWPAKeys, 0, minOf(passBytes.size, szWPAKeys.size - 1))
            }
            val stuOut = NET_OUT_SET_DEV_WIFI()
            val ok = INetSDK.SetDevWifiInfo(stuIn, stuOut, 5000)
            if (ok) {
                Result.success("Đã gửi cấu hình Wi-Fi xuống thiết bị thành công!")
            } else {
                val err = INetSDK.GetLastError()
                Result.failure(Exception("Lỗi SetDevWifiInfo: mã lỗi $err"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun queryHddState(
        ip: String,
        port: Int = 37777,
        user: String = "admin",
        pass: String = ""
    ): Result<List<DevHddInfo>> = withContext(Dispatchers.IO) {
        val handle = login(ip, port, user, pass)
        if (handle == 0L) {
            return@withContext Result.failure(Exception("Đăng nhập thất bại: ${describeError(INetSDK.GetLastError())}"))
        }
        try {
            val hardDiskState = SDK_HARDDISK_STATE()
            val ok = INetSDK.QueryDevState(handle, FinalVar.SDK_DEVSTATE_DISK, hardDiskState, 3000)
            if (ok) {
                val list = mutableListOf<DevHddInfo>()
                val count = hardDiskState.dwDiskNum
                if (count > 0 && hardDiskState.stDisks != null) {
                    for (i in 0 until minOf(count, hardDiskState.stDisks.size)) {
                        val disk = hardDiskState.stDisks[i]
                        val totalGb = disk.dwVolume.toDouble() / 1024.0
                        val freeGb = disk.dwFreeSpace.toDouble() / 1024.0
                        val statusText = when (disk.dwStatus.toInt()) {
                            0 -> "Hoạt động tốt"
                            1 -> "Ngủ / Tạm dừng"
                            2 -> "Lỗi / Cần format"
                            else -> "Trạng thái (${disk.dwStatus})"
                        }
                        list.add(
                            DevHddInfo(
                                index = i + 1,
                                totalGb = totalGb,
                                freeGb = freeGb,
                                status = disk.dwStatus.toInt(),
                                statusText = statusText
                            )
                        )
                    }
                }
                Result.success(list)
            } else {
                Result.failure(Exception("Không truy vấn được thông tin ổ cứng (Mã lỗi: ${INetSDK.GetLastError()})"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            logout(handle)
        }
    }
}
