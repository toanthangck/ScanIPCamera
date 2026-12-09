package com.scanipcamera.app.ui.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.scanipcamera.app.data.auth.GoogleAuthManager
import com.scanipcamera.app.data.config.portMap
import com.scanipcamera.app.data.auth.GoogleUser
import com.scanipcamera.app.data.config.CameraConfigService
import com.scanipcamera.app.data.config.DahuaConfigurator
import com.scanipcamera.app.data.config.HikvisionConfigurator
import com.scanipcamera.app.data.export.DeviceExportHelper
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.DeviceCategory
import com.scanipcamera.app.data.model.NetworkConfigPayload
import com.scanipcamera.app.data.model.SiteProject
import com.scanipcamera.app.data.network.WanInfo
import com.scanipcamera.app.data.network.WanNetworkUtils
import com.scanipcamera.app.data.network.WifiNetworkInfo
import com.scanipcamera.app.data.repository.SiteProjectRepository
import com.scanipcamera.app.data.scanner.DeviceScannerManager
import com.scanipcamera.app.data.scanner.ScanMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val scannerManager = DeviceScannerManager(application)
    private val hikvisionConfigurator = HikvisionConfigurator()
    private val dahuaConfigurator = DahuaConfigurator()
    private val cameraConfigService = CameraConfigService()
    private val siteProjectRepository = SiteProjectRepository(application)
    private val googleAuthManager = GoogleAuthManager(application)

    val googleUser: StateFlow<GoogleUser> = googleAuthManager.currentUser

    val isScanning = scannerManager.isScanning.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        false
    )

    val scanProgress = scannerManager.scanProgress.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        null
    )

    val wifiInfo: StateFlow<WifiNetworkInfo> = scannerManager.wifiInfo.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        WifiNetworkInfo()
    )

    private val _wanInfo = MutableStateFlow<WanInfo?>(null)
    val wanInfo: StateFlow<WanInfo?> = _wanInfo.asStateFlow()

    private val _selectedBrandFilter = MutableStateFlow<DeviceBrand?>(null)
    val selectedBrandFilter: StateFlow<DeviceBrand?> = _selectedBrandFilter

    private val _selectedCategoryFilter = MutableStateFlow<DeviceCategory?>(null)
    val selectedCategoryFilter: StateFlow<DeviceCategory?> = _selectedCategoryFilter

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private val _scanMode = MutableStateFlow(ScanMode.UDP_DISCOVERY)
    val scanMode: StateFlow<ScanMode> = _scanMode

    // Manual overrides for devices (e.g. user manually corrects brand or name)
    private val _deviceOverrides = MutableStateFlow<Map<String, CameraDevice>>(emptyMap())

    // Filter devices based on brand, category, and search query
    val devices: StateFlow<List<CameraDevice>> = combine(
        scannerManager.devices,
        _selectedBrandFilter,
        _selectedCategoryFilter,
        _searchQuery,
        _deviceOverrides
    ) { deviceList, brandFilter, catFilter, query, overrides ->
        val trimmed = query.trim().lowercase()
        deviceList.map { dev ->
            overrides[dev.id] ?: dev
        }.filter { device ->
            // Completely filter out any non-camera / non-recorder devices
            if (device.category == DeviceCategory.OTHER) return@filter false

            val matchBrand = (brandFilter == null || device.brand == brandFilter)
            val matchCategory = (catFilter == null || device.category == catFilter)
            val matchQuery = if (trimmed.isEmpty()) {
                true
            } else {
                device.ipv4Address.contains(trimmed) ||
                        device.macAddress.lowercase().contains(trimmed) ||
                        device.model.lowercase().contains(trimmed) ||
                        device.serialNumber.lowercase().contains(trimmed)
            }
            matchBrand && matchCategory && matchQuery
        }.sortedWith(
            compareBy<CameraDevice> { dev ->
                // Ưu tiên đầu ghi (NVR/DVR) lên trước camera
                if (dev.category == DeviceCategory.NVR || dev.category == DeviceCategory.DVR) 0 else 1
            }.thenBy { dev ->
                // Sắp xếp địa chỉ IP từ thấp đến cao (theo giá trị số thực tế)
                ipToLong(dev.ipv4Address)
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Detect conflicting IP addresses (more than 1 device with same IP in subnet)
    val conflictingIps: StateFlow<Set<String>> = scannerManager.devices.map { list ->
        list.groupBy { it.ipv4Address }
            .filter { (ip, devicesWithIp) ->
                ip.isNotBlank() && ip != "0.0.0.0" && devicesWithIp.size > 1
            }
            .keys
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // UI state for Dialogs
    private val _editingDevice = MutableStateFlow<CameraDevice?>(null)
    val editingDevice: StateFlow<CameraDevice?> = _editingDevice

    private val _settingsDevice = MutableStateFlow<CameraDevice?>(null)
    val settingsDevice: StateFlow<CameraDevice?> = _settingsDevice

    private val _activatingDevice = MutableStateFlow<CameraDevice?>(null)
    val activatingDevice: StateFlow<CameraDevice?> = _activatingDevice

    private val _rtspDevice = MutableStateFlow<CameraDevice?>(null)
    val rtspDevice: StateFlow<CameraDevice?> = _rtspDevice

    private val _liveViewDevice = MutableStateFlow<CameraDevice?>(null)
    val liveViewDevice: StateFlow<CameraDevice?> = _liveViewDevice

    private val _diagnosticDevice = MutableStateFlow<CameraDevice?>(null)
    val diagnosticDevice: StateFlow<CameraDevice?> = _diagnosticDevice

    private val _wanPortDevice = MutableStateFlow<CameraDevice?>(null)
    val wanPortDevice: StateFlow<CameraDevice?> = _wanPortDevice

    private val _rebootingDevice = MutableStateFlow<CameraDevice?>(null)
    val rebootingDevice: StateFlow<CameraDevice?> = _rebootingDevice

    private val _editingProject = MutableStateFlow<SiteProject?>(null)
    val editingProject: StateFlow<SiteProject?> = _editingProject

    private val _timeSyncDevice = MutableStateFlow<CameraDevice?>(null)
    val timeSyncDevice: StateFlow<CameraDevice?> = _timeSyncDevice

    private val _playbackDevice = MutableStateFlow<CameraDevice?>(null)
    val playbackDevice: StateFlow<CameraDevice?> = _playbackDevice

    private val _showDefaultCredentialsDialog = MutableStateFlow(false)
    val showDefaultCredentialsDialog: StateFlow<Boolean> = _showDefaultCredentialsDialog

    private val _showWifiCameraInitDialog = MutableStateFlow(false)
    val showWifiCameraInitDialog: StateFlow<Boolean> = _showWifiCameraInitDialog.asStateFlow()

    private val _showBatchActivationDialog = MutableStateFlow(false)
    val showBatchActivationDialog: StateFlow<Boolean> = _showBatchActivationDialog.asStateFlow()

    private val _userMessage = MutableStateFlow<String?>(null)
    val userMessage: StateFlow<String?> = _userMessage

    // Site Projects
    private val _siteProjects = MutableStateFlow<List<SiteProject>>(emptyList())
    val siteProjects: StateFlow<List<SiteProject>> = _siteProjects.asStateFlow()

    // ------------------------------------------------------------ Quét tự động

    /** Bật/tắt quét tự động (mặc định bật). */
    private val _autoScanEnabled = MutableStateFlow(true)
    val autoScanEnabled: StateFlow<Boolean> = _autoScanEnabled.asStateFlow()

    /** Ứng dụng đang hiển thị trên màn hình (không quét nền khi app bị ẩn). */
    @Volatile
    private var isAppVisible = true

    /** Số thao tác cấu hình đang chạy (kích hoạt, đổi IP...). Khi > 0 thì tạm dừng quét nền. */
    private val busyOperations = java.util.concurrent.atomic.AtomicInteger(0)

    private var autoScanJob: kotlinx.coroutines.Job? = null

    /**
     * Khoá tuần tự hoá giữa lượt quét do ViewModel khởi chạy và thao tác cấu hình.
     * Không lồng nhau: busy() và runScanLocked() chỉ được gọi ở mức ngoài cùng, nên không thể deadlock.
     */
    private val opMutex = Mutex()

    /** Sự kiện một lần: Intent chia sẻ file sao lưu để màn hình mở. */
    private val _shareIntent = MutableSharedFlow<Intent>(extraBufferCapacity = 1)
    val shareIntent: SharedFlow<Intent> = _shareIntent.asSharedFlow()

    private val _playbackChannel = MutableStateFlow(0)
    val playbackChannel: StateFlow<Int> = _playbackChannel.asStateFlow()

    init {
        scannerManager.refreshWifiInfo()
        fetchWanInfo()
        loadSiteProjects()
        startAutoScanLoop()
    }

    fun setAutoScanEnabled(enabled: Boolean) {
        _autoScanEnabled.value = enabled
        _userMessage.value = if (enabled) "Đã bật quét tự động" else "Đã tắt quét tự động"
    }

    /** Gọi từ Activity onStart/onStop. */
    fun setAppVisible(visible: Boolean) {
        val wasHidden = !isAppVisible
        isAppVisible = visible
        // Quay lại app: làm mới ngay (camera có thể đã đổi trạng thái khi app ẩn)
        if (visible && wasHidden && _autoScanEnabled.value) refreshInBackground(includeSubnetScan = true)
    }

    private fun isAnyBlockingDialogOpen(): Boolean =
        _activatingDevice.value != null ||
            _editingDevice.value != null ||
            _rebootingDevice.value != null ||
            _ddnsDevice.value != null ||
            _liveViewDevice.value != null ||
            _playbackDevice.value != null ||
            _showBatchActivationDialog.value ||
            _showWifiCameraInitDialog.value

    private fun startAutoScanLoop() {
        autoScanJob?.cancel()
        autoScanJob = viewModelScope.launch {
            var cycle = 0
            while (true) {
                kotlinx.coroutines.delay(AUTO_SCAN_INTERVAL_MS)
                val canRun = _autoScanEnabled.value &&
                    isAppVisible &&
                    busyOperations.get() == 0 &&
                    !isAnyBlockingDialogOpen() &&
                    !scannerManager.isScanRunning()
                if (!canRun || opMutex.isLocked) continue
                cycle++
                // Dò cổng toàn dải mỗi FULL_SCAN_EVERY lượt; các lượt khác chỉ quét giao thức (nhẹ, nhanh)
                opMutex.withLock {
                    if (busyOperations.get() == 0) {
                        scannerManager.startScan(
                            clearExisting = false,
                            quiet = true,
                            includeSubnetScan = cycle % FULL_SCAN_EVERY == 0
                        )
                    }
                }
            }
        }
    }

    private fun refreshInBackground(includeSubnetScan: Boolean = false) {
        viewModelScope.launch {
            runScanLocked {
                scannerManager.startScan(clearExisting = false, quiet = true, includeSubnetScan = includeSubnetScan)
            }
        }
    }

    /** Chờ lượt quét đang chạy (nếu có) kết thúc, tối đa ~15 giây. */
    private suspend fun waitForIdleScanner() {
        var waited = 0
        while (scannerManager.isScanRunning() && waited < 15_000) {
            kotlinx.coroutines.delay(200)
            waited += 200
        }
    }

    /** Chạy một thao tác cấu hình; tạm dừng quét nền trong lúc chạy. */
    private suspend fun <T> busy(block: suspend () -> T): T {
        busyOperations.incrementAndGet()
        try {
            // Chờ lượt quét do ViewModel chạy kết thúc hẳn (không giới hạn 15s) để kết quả quét cũ không ghi đè trạng thái mới
            return opMutex.withLock {
                waitForIdleScanner()
                block()
            }
        } finally {
            busyOperations.decrementAndGet()
        }
    }

    /** Chạy một lượt quét, tuần tự với các thao tác cấu hình (không gọi lồng trong busy). */
    private suspend fun runScanLocked(block: suspend () -> Unit) {
        opMutex.withLock {
            waitForIdleScanner()
            block()
        }
    }

    fun fetchWanInfo() {
        viewModelScope.launch {
            _wanInfo.value = WanNetworkUtils.getPublicWanInfo()
        }
    }

    /** Quét thủ công (nút Quét): quét đầy đủ, giữ danh sách và gỡ thiết bị không còn thấy. */
    fun startScanning() {
        viewModelScope.launch {
            fetchWanInfo()
            runScanLocked {
                if (_scanMode.value == ScanMode.UDP_DISCOVERY) {
                    // Không xoá trắng danh sách: thiết bị cũ giữ nguyên, quét xong gỡ cái không còn thấy
                    scannerManager.startScan(clearExisting = false)
                } else {
                    scannerManager.startSubnetScan()
                }
            }
        }
    }

    /** Làm mới sau khi cấu hình: giữ nguyên danh sách, chỉ cập nhật trạng thái. */
    private fun refreshAfterChange() {
        viewModelScope.launch {
            runScanLocked {
                scannerManager.startScan(clearExisting = false, quiet = false, includeSubnetScan = false)
            }
        }
    }

    fun startCustomSubnetScan(customSubnetIp: String) {
        viewModelScope.launch {
            fetchWanInfo()
            _scanMode.value = ScanMode.SUBNET_PING
            runScanLocked {
                scannerManager.startSubnetScan(customSubnetIp = customSubnetIp, clearExisting = false)
            }
        }
    }

    fun setScanMode(mode: ScanMode) {
        _scanMode.value = mode
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setBrandFilter(brand: DeviceBrand?) {
        _selectedBrandFilter.value = brand
    }

    fun setCategoryFilter(category: DeviceCategory?) {
        _selectedCategoryFilter.value = category
    }

    fun refreshWifi() {
        scannerManager.refreshWifiInfo()
        fetchWanInfo()
    }

    fun openConfigDialog(device: CameraDevice) {
        _editingDevice.value = device
    }

    fun closeConfigDialog() {
        _editingDevice.value = null
    }

    fun openSettingsDialog(device: CameraDevice) {
        _settingsDevice.value = device
    }

    fun closeSettingsDialog() {
        _settingsDevice.value = null
    }

    fun openActivationDialog(device: CameraDevice) {
        _activatingDevice.value = device
    }

    fun closeActivationDialog() {
        _activatingDevice.value = null
    }

    fun openRtspDialog(device: CameraDevice) {
        _rtspDevice.value = device
    }

    fun closeRtspDialog() {
        _rtspDevice.value = null
    }

    fun openLiveViewDialog(device: CameraDevice) {
        _liveViewDevice.value = device
    }

    fun closeLiveViewDialog() {
        _liveViewDevice.value = null
    }

    fun openPlaybackDialog(device: CameraDevice, channel: Int = 0) {
        _playbackChannel.value = channel.coerceAtLeast(0)
        _playbackDevice.value = device
    }

    fun closePlaybackDialog() {
        _playbackDevice.value = null
    }

    fun openDiagnosticDialog(device: CameraDevice) {
        _diagnosticDevice.value = device
    }

    fun closeDiagnosticDialog() {
        _diagnosticDevice.value = null
    }

    fun openWanPortDialog(device: CameraDevice? = null) {
        _wanPortDevice.value = device
    }

    fun closeWanPortDialog() {
        _wanPortDevice.value = null
    }


    // ------------------------------------------------------------ DDNS (cameratuson.com)

    private val ddnsSession by lazy { (getApplication<Application>() as com.scanipcamera.app.ScanCamApp).ddnsSession }
    private val ddnsProvisioner by lazy {
        com.scanipcamera.app.data.ddns.DdnsProvisioner(
            com.scanipcamera.app.data.ddns.SessionDdnsBackend(ddnsSession),
            com.scanipcamera.app.data.ddns.NetSdkDvrPort
        )
    }
    val ddnsAccount: StateFlow<com.scanipcamera.app.data.ddns.StoredSession?> get() = ddnsSession.account
    val ddnsAccountInfo: StateFlow<com.scanipcamera.app.data.ddns.AccountInfo?> get() = ddnsSession.accountInfo

    /** Làm mới gói tài khoản (lỗi mạng: giữ bản đã lưu; phiên hết hạn: phiên bị xoá, không báo lỗi). */
    fun refreshDdnsAccount() {
        viewModelScope.launch { runCatching { ddnsSession.refreshAccount() } }
    }

    private val _showDdnsLogin = MutableStateFlow(false)
    val showDdnsLogin: StateFlow<Boolean> = _showDdnsLogin.asStateFlow()
    private val _ddnsLoginBusy = MutableStateFlow(false)
    val ddnsLoginBusy: StateFlow<Boolean> = _ddnsLoginBusy.asStateFlow()
    private val _ddnsLoginError = MutableStateFlow<String?>(null)
    val ddnsLoginError: StateFlow<String?> = _ddnsLoginError.asStateFlow()
    private val _ddnsTwoFaTicket = MutableStateFlow<String?>(null)
    val ddnsNeedTwoFa: StateFlow<Boolean> = _ddnsTwoFaTicket.map { it != null }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private var ddnsPendingDevice: CameraDevice? = null

    private val _ddnsDevice = MutableStateFlow<CameraDevice?>(null)
    val ddnsDevice: StateFlow<CameraDevice?> = _ddnsDevice.asStateFlow()
    private val _ddnsInspecting = MutableStateFlow(false)
    val ddnsInspecting: StateFlow<Boolean> = _ddnsInspecting.asStateFlow()
    private val _ddnsInspect = MutableStateFlow<com.scanipcamera.app.data.ddns.InspectResult?>(null)
    val ddnsInspect: StateFlow<com.scanipcamera.app.data.ddns.InspectResult?> = _ddnsInspect.asStateFlow()
    private val _ddnsSteps = MutableStateFlow<List<com.scanipcamera.app.data.ddns.ProvisionStep>>(emptyList())
    val ddnsSteps: StateFlow<List<com.scanipcamera.app.data.ddns.ProvisionStep>> = _ddnsSteps.asStateFlow()
    private val _ddnsRunning = MutableStateFlow(false)
    val ddnsRunning: StateFlow<Boolean> = _ddnsRunning.asStateFlow()
    private var ddnsTarget: com.scanipcamera.app.data.ddns.DvrTarget? = null
    private var ddnsLastPlan: com.scanipcamera.app.data.ddns.ProvisionPlan? = null

    /** Tài khoản/mật khẩu đầu ghi mặc định: đầu ghi dùng mật khẩu NVR nếu có, còn lại dùng mật khẩu camera. */
    fun ddnsDefaultCredentials(d: CameraDevice): Pair<String, String> {
        val u = googleUser.value
        val isRecorder = d.category == com.scanipcamera.app.data.model.DeviceCategory.NVR || d.category == com.scanipcamera.app.data.model.DeviceCategory.DVR
        val pass = if (isRecorder && u.defaultNvrPassword.isNotBlank()) u.defaultNvrPassword else u.defaultCameraPassword
        return u.defaultUsername.ifBlank { "admin" } to pass
    }

    /** Dự án gần nhất có chứa thiết bị này (để gợi ý tên khách / SĐT / tên miền). */
    fun ddnsProjectFor(d: CameraDevice): SiteProject? = _siteProjects.value
        .filter { p -> p.devices.any { (d.macAddress.isNotBlank() && it.macAddress.equals(d.macAddress, true)) || it.ipv4Address == d.ipv4Address } }
        .maxByOrNull { it.createdAt }

    private val _ddnsPreselect = MutableStateFlow<Int?>(null)
    /** Tên miền (chưa nhận IP) chọn sẵn khi mở hộp Cài DDNS từ màn hình "Tên miền của tôi". */
    val ddnsPreselect: StateFlow<Int?> = _ddnsPreselect.asStateFlow()

    fun openDdnsSetup(d: CameraDevice, preselectDomainId: Int? = null) {
        _ddnsPreselect.value = preselectDomainId
        if (ddnsSession.account.value == null) {
            ddnsPendingDevice = d
            openDdnsLogin()
            return
        }
        _ddnsDevice.value = d
        _ddnsSteps.value = emptyList()
        _ddnsInspect.value = null
        val (u, p) = ddnsDefaultCredentials(d)
        inspectDdns(u, p)
    }

    fun closeDdnsSetup() {
        if (_ddnsRunning.value) return
        _ddnsDevice.value = null
        _ddnsInspect.value = null
        _ddnsSteps.value = emptyList()
        ddnsTarget = null
        ddnsLastPlan = null
    }

    fun inspectDdns(user: String, pass: String) {
        val d = _ddnsDevice.value ?: return
        val t = com.scanipcamera.app.data.ddns.DvrTarget(
            ip = d.ipv4Address, sdkPort = if (d.sdkPort > 0) d.sdkPort else 37777, httpPort = d.httpPort, rtspPort = d.rtspPort,
            user = user.trim(), pass = pass, model = d.model, serial = d.serialNumber, mac = d.macAddress
        )
        ddnsTarget = t
        viewModelScope.launch {
            _ddnsInspecting.value = true
            try {
                val r = busy { ddnsProvisioner.inspect(t) }
                _ddnsInspect.value = r
                if (ddnsSession.account.value == null) { // phiên hết hạn trong lúc kiểm tra
                    ddnsPendingDevice = d
                    openDdnsLogin()
                }
            } finally {
                _ddnsInspecting.value = false
            }
        }
    }

    // ---------------- Đổi cổng Web / SDK / RTSP ----------------
    private val portChanger by lazy { com.scanipcamera.app.data.config.PortChanger() }
    private val _portChangeBusy = MutableStateFlow(false)
    val portChangeBusy: StateFlow<Boolean> = _portChangeBusy.asStateFlow()
    private val _portChangeError = MutableStateFlow<String?>(null)
    val portChangeError: StateFlow<String?> = _portChangeError.asStateFlow()

    /** Cổng tương ứng của các thiết bị khác trong danh sách (để cảnh báo trùng khi NAT). */
    fun otherDevicePorts(d: CameraDevice): List<com.scanipcamera.app.data.config.OtherPorts> = devices.value
        .filter { it.ipv4Address != d.ipv4Address }
        .map { com.scanipcamera.app.data.config.OtherPorts(it.ipv4Address, it.portMap()) }

    fun clearPortChangeError() { _portChangeError.value = null }

    /** Ghi cổng mới (dùng tài khoản/mật khẩu đã nhập lúc quét), chờ cổng mới mở rồi cập nhật thẻ. Gọi [onDone] khi thành công. */
    fun changeDevicePort(d: CameraDevice, kind: com.scanipcamera.app.data.config.PortKind, newPort: Int, onDone: () -> Unit) {
        if (_portChangeBusy.value) return
        viewModelScope.launch {
            _portChangeBusy.value = true
            _portChangeError.value = null
            val (u, p) = ddnsDefaultCredentials(d)
            val r = try { busy { portChanger.changePort(d, kind, newPort, u, p) } } finally { _portChangeBusy.value = false }
            r.onSuccess {
                val updated = when (kind) {
                    com.scanipcamera.app.data.config.PortKind.WEB -> d.copy(httpPort = newPort)
                    com.scanipcamera.app.data.config.PortKind.SDK -> d.copy(sdkPort = newPort)
                    com.scanipcamera.app.data.config.PortKind.RTSP -> d.copy(rtspPort = newPort)
                }
                scannerManager.updateDeviceState(d, updated)
                _userMessage.value = "Đã đổi cổng ${kind.label} của ${d.ipv4Address} thành $newPort"
                onDone()
            }.onFailure { _portChangeError.value = it.message ?: "Đổi cổng thất bại" }
        }
    }

    /** Đặt DNS 8.8.8.8 / 8.8.4.4 cho đầu ghi (sau khi thợ xác nhận) rồi đọc lại toàn bộ. */
    fun fixDdnsDvrDns() {
        val t = ddnsTarget ?: return
        viewModelScope.launch {
            _ddnsInspecting.value = true
            val r = try {
                busy {
                    com.scanipcamera.app.data.ddns.NetSdkDvrPort.setDns(
                        t, com.scanipcamera.app.data.ddns.DahuaNetworkJson.DEFAULT_DNS1, com.scanipcamera.app.data.ddns.DahuaNetworkJson.DEFAULT_DNS2
                    )
                }
            } finally { _ddnsInspecting.value = false }
            _userMessage.value = r.fold({ "Đã đặt DNS 8.8.8.8 / 8.8.4.4 cho đầu ghi" }, { it.message ?: "Ghi DNS thất bại" })
            inspectDdns(t.user, t.pass)
        }
    }

    fun startDdnsProvision(plan: com.scanipcamera.app.data.ddns.ProvisionPlan) {
        val t = ddnsTarget ?: return
        if (_ddnsRunning.value) return
        ddnsLastPlan = plan
        viewModelScope.launch {
            _ddnsRunning.value = true
            _ddnsSteps.value = emptyList()
            try {
                busy {
                    ddnsProvisioner.provision(t, plan).collect { step -> _ddnsSteps.value = _ddnsSteps.value + step }
                }
            } finally {
                _ddnsRunning.value = false
            }
        }
    }

    fun retryDdnsWrite() {
        val failed = _ddnsSteps.value.lastOrNull() as? com.scanipcamera.app.data.ddns.ProvisionStep.Failed ?: return
        val created = failed.created ?: return
        val base = ddnsLastPlan ?: com.scanipcamera.app.data.ddns.ProvisionPlan(created.prefix, 0, null, null)
        startDdnsProvision(base.copy(reuse = created))
    }

    fun openDdnsLogin() {
        _ddnsLoginError.value = null
        _ddnsTwoFaTicket.value = null
        _showDdnsLogin.value = true
    }

    fun closeDdnsLogin() {
        _showDdnsLogin.value = false
        _ddnsTwoFaTicket.value = null
        ddnsPendingDevice = null
    }

    fun loginDdnsPassword(username: String, password: String) = ddnsLogin { ddnsSession.loginPassword(username, password) }

    fun loginDdnsTwoFa(code: String) {
        val ticket = _ddnsTwoFaTicket.value ?: return
        ddnsLogin { ddnsSession.loginTwoFa(ticket, code) }
    }

    fun loginDdnsGoogle(activity: android.app.Activity) {
        viewModelScope.launch {
            _ddnsLoginError.value = null
            val token = com.scanipcamera.app.data.ddns.GoogleIdTokenHelper.getIdToken(activity)
            token.onSuccess { idToken -> ddnsLogin { ddnsSession.loginGoogle(idToken) } }
                .onFailure { _ddnsLoginError.value = it.message }
        }
    }

    fun logoutDdns() {
        viewModelScope.launch {
            ddnsSession.logout()
            _userMessage.value = "Đã đăng xuất tài khoản CameraTuSon"
        }
    }

    private fun ddnsLogin(block: suspend () -> com.scanipcamera.app.data.ddns.LoginOutcome) {
        viewModelScope.launch {
            _ddnsLoginBusy.value = true
            _ddnsLoginError.value = null
            try {
                when (val r = block()) {
                    is com.scanipcamera.app.data.ddns.LoginOutcome.NeedTwoFa -> _ddnsTwoFaTicket.value = r.ticket
                    is com.scanipcamera.app.data.ddns.LoginOutcome.Success -> {
                        _showDdnsLogin.value = false
                        _ddnsTwoFaTicket.value = null
                        _userMessage.value = "Đã đăng nhập CameraTuSon: ${ddnsSession.account.value?.displayName ?: r.user.username}"
                        googleAuthManager.suggestTechnicianName(r.user.fullName.orEmpty())
                        refreshDdnsAccount()
                        ddnsPendingDevice?.let { ddnsPendingDevice = null; openDdnsSetup(it) }
                    }
                }
            } catch (e: Exception) {
                _ddnsLoginError.value = e.message ?: "Đăng nhập thất bại"
            } finally {
                _ddnsLoginBusy.value = false
            }
        }
    }

    fun openRebootDialog(device: CameraDevice) {
        _rebootingDevice.value = device
    }

    fun closeRebootDialog() {
        _rebootingDevice.value = null
    }

    fun openEditProjectDialog(project: SiteProject?) {
        _editingProject.value = project
    }

    fun closeEditProjectDialog() {
        _editingProject.value = null
    }

    fun openTimeSyncDialog(device: CameraDevice) {
        _timeSyncDevice.value = device
    }

    fun closeTimeSyncDialog() {
        _timeSyncDevice.value = null
    }

    fun openDefaultCredentialsDialog() {
        _showDefaultCredentialsDialog.value = true
    }

    fun closeDefaultCredentialsDialog() {
        _showDefaultCredentialsDialog.value = false
    }

    fun updateTechnicianProfile(name: String, phone: String, company: String = "") {
        googleAuthManager.updateTechnicianProfile(name, phone, company)
    }

    fun updateDefaultCredentials(user: String, camPass: String, nvrPass: String) {
        googleAuthManager.updateDefaultCredentials(user, camPass, nvrPass)
    }

    fun clearUserMessage() {
        _userMessage.value = null
    }

    /**
     * Finds the next clean/free sequential IP starting point in the current LAN subnet
     */
    fun getSuggestedFreeStartIp(): String {
        val baseIp = wifiInfo.value.ipAddress.ifEmpty { "192.168.1.100" }
        val parts = baseIp.split(".")
        if (parts.size != 4) return "192.168.1.200"
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}."

        val occupiedOctets = occupiedOctetsIn(prefix)

        // Check 200..240 first
        for (cand in 200..240) {
            if (!occupiedOctets.contains(cand)) {
                return "$prefix$cand"
            }
        }
        // Fallback to 100..199
        for (cand in 100..199) {
            if (!occupiedOctets.contains(cand)) {
                return "$prefix$cand"
            }
        }
        return "${prefix}200"
    }

    /** Octet cuối đã bị chiếm trong dải prefix: thiết bị đã quét, IP điện thoại và gateway. */
    private fun occupiedOctetsIn(prefix: String): Set<Int> {
        val ips = devices.value.map { it.ipv4Address } + wifiInfo.value.ipAddress + wifiInfo.value.gateway
        return ips.mapNotNull { ip ->
            val p = ip.trim().split(".")
            if (p.size == 4 && "${p[0]}.${p[1]}.${p[2]}." == prefix) p[3].toIntOrNull() else null
        }.toSet()
    }

    private suspend fun configureNetworkFor(device: CameraDevice, payload: NetworkConfigPayload): Result<String> =
        when (device.brand) {
            DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> hikvisionConfigurator.configureNetwork(device, payload)
            DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> dahuaConfigurator.configureNetwork(device, payload)
            else -> {
                val hikRes = hikvisionConfigurator.configureNetwork(device, payload)
                if (hikRes.isSuccess) hikRes else dahuaConfigurator.configureNetwork(device, payload)
            }
        }

    private suspend fun activateFor(device: CameraDevice, password: String, email: String): Result<String> =
        when (device.brand) {
            DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION ->
                dahuaConfigurator.activateDevice(device.macAddress, device.ipv4Address, password, email)
            else ->
                hikvisionConfigurator.activateDevice(device.macAddress, device.ipv4Address, password, device.httpPort)
        }

    private fun defaultSdkPort(device: CameraDevice): Int = when {
        device.sdkPort > 0 -> device.sdkPort
        device.brand == DeviceBrand.HIKVISION || device.brand == DeviceBrand.EZVIZ -> 8000
        else -> 37777
    }

    fun applyNetworkConfig(device: CameraDevice, payload: NetworkConfigPayload) {
        viewModelScope.launch {
            _userMessage.value = "Đang đổi IP ${device.ipv4Address} → ${if (payload.isDhcp) "DHCP" else payload.newIp}..."
            val result = busy { configureNetworkFor(device, payload) }
            result.onSuccess { msg ->
                _userMessage.value = msg
                closeConfigDialog()
                scannerManager.updateDeviceState(
                    device,
                    device.copy(
                        ipv4Address = if (payload.isDhcp) device.ipv4Address else payload.newIp,
                        ipv4SubnetMask = payload.newSubnetMask,
                        ipv4Gateway = payload.newGateway,
                        isDhcpEnabled = payload.isDhcp
                    )
                )
                refreshAfterChange()
            }.onFailure { err ->
                _userMessage.value = "Đổi IP thất bại: ${err.message}"
            }
        }
    }

    /**
     * Đổi IP hàng loạt, lần lượt từng thiết bị.
     */
    fun applyBatchNetworkConfig(payloads: List<Pair<CameraDevice, NetworkConfigPayload>>) {
        viewModelScope.launch {
            if (payloads.isEmpty()) return@launch
            val failed = mutableListOf<String>()
            var successCount = 0
            val total = payloads.size
            busy {
                for ((idx, pair) in payloads.withIndex()) {
                    val (device, payload) = pair
                    _userMessage.value = "Đổi IP ${idx + 1}/$total: ${device.ipv4Address} → ${payload.newIp}..."
                    val result = configureNetworkFor(device, payload)
                    if (result.isSuccess) {
                        successCount++
                        scannerManager.updateDeviceState(
                            device,
                            device.copy(
                                ipv4Address = if (payload.isDhcp) device.ipv4Address else payload.newIp,
                                ipv4SubnetMask = payload.newSubnetMask,
                                ipv4Gateway = payload.newGateway,
                                isDhcpEnabled = payload.isDhcp
                            )
                        )
                    } else {
                        failed.add("${device.ipv4Address}: ${result.exceptionOrNull()?.message}")
                    }
                }
            }
            _userMessage.value = buildString {
                append("Đổi IP hàng loạt: $successCount thành công, ${failed.size} thất bại")
                if (failed.isNotEmpty()) append("\n").append(failed.joinToString("\n"))
            }
            refreshAfterChange()
        }
    }

    /**
     * Quick Time Sync to Phone Clock
     */
    fun syncDeviceTime(device: CameraDevice, password: String = "admin123") {
        viewModelScope.launch {
            _userMessage.value = "Đang đồng bộ giờ cho ${device.ipv4Address}..."
            val res = cameraConfigService.syncCameraTimeToPhone(device, "admin", password)
            res.onSuccess { msg ->
                _userMessage.value = "Đồng bộ giờ thành công: $msg"
            }.onFailure { err ->
                _userMessage.value = "Đồng bộ giờ thất bại: ${err.message}"
            }
        }
    }

    fun openWifiCameraInitDialog() {
        _showWifiCameraInitDialog.value = true
    }

    fun closeWifiCameraInitDialog() {
        _showWifiCameraInitDialog.value = false
    }

    fun openBatchActivationDialog() {
        _showBatchActivationDialog.value = true
    }

    fun closeBatchActivationDialog() {
        _showBatchActivationDialog.value = false
    }

    fun activateDevice(device: CameraDevice, newPassword: String) {
        activateDeviceWithConfig(device, newPassword)
    }

    /**
     * Kích hoạt 1 thiết bị, sau đó (tuỳ chọn) đổi IP và đồng bộ giờ.
     * Chỉ đánh dấu "đã kích hoạt" khi thiết bị thực sự xác nhận.
     */
    fun activateDeviceWithConfig(
        device: CameraDevice,
        newPassword: String,
        email: String = "",
        shouldChangeIp: Boolean = false,
        newIp: String = "",
        isDhcp: Boolean = false,
        syncTime: Boolean = true,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            var reported = false
            _userMessage.value = "Đang kích hoạt ${device.model.ifEmpty { device.ipv4Address }}..."
            busy {
                val result = activateFor(device, newPassword, email)
                if (result.isFailure) {
                    val failMsg = result.exceptionOrNull()?.message ?: "Kích hoạt thất bại"
                    _userMessage.value = failMsg
                    reported = true
                    onResult?.invoke(false, failMsg)
                    return@busy
                }

                closeActivationDialog()
                var activeDevice = device.copy(isActivated = true)
                scannerManager.updateDeviceState(device, activeDevice)
                val notes = mutableListOf(result.getOrNull() ?: "Kích hoạt thành công!")

                if (shouldChangeIp && (newIp.isNotBlank() || isDhcp)) {
                    val targetIp = if (isDhcp) device.ipv4Address else newIp.trim()
                    _userMessage.value = "Kích hoạt xong, đang đổi IP sang ${if (isDhcp) "DHCP" else targetIp}..."
                    kotlinx.coroutines.delay(1000)
                    val payload = NetworkConfigPayload(
                        macAddress = device.macAddress,
                        newIp = targetIp,
                        newSubnetMask = wifiInfo.value.subnetMask.ifEmpty { "255.255.255.0" },
                        newGateway = wifiInfo.value.gateway.ifEmpty { "192.168.1.1" },
                        newPort = defaultSdkPort(device),
                        isDhcp = isDhcp,
                        currentPassword = newPassword
                    )
                    val configResult = configureNetworkFor(activeDevice, payload)
                    if (configResult.isSuccess) {
                        activeDevice = activeDevice.copy(
                            ipv4Address = targetIp,
                            ipv4SubnetMask = payload.newSubnetMask,
                            ipv4Gateway = payload.newGateway,
                            isDhcpEnabled = isDhcp
                        )
                        scannerManager.updateDeviceState(device, activeDevice)
                        notes.add("Đổi IP: ${configResult.getOrNull()}")
                    } else {
                        notes.add("Đổi IP thất bại: ${configResult.exceptionOrNull()?.message}")
                    }
                }

                if (syncTime) {
                    kotlinx.coroutines.delay(500)
                    val timeRes = cameraConfigService.syncCameraTimeToPhone(activeDevice, "admin", newPassword)
                    if (timeRes.isFailure) notes.add("Chưa đồng bộ được giờ: ${timeRes.exceptionOrNull()?.message}")
                }
                _userMessage.value = notes.joinToString("\n")
                reported = true
                onResult?.invoke(true, notes.joinToString("\n"))
            }
            if (!reported) onResult?.invoke(false, "Kích hoạt chưa hoàn tất, vui lòng thử lại")
            refreshAfterChange()
        }
    }

    fun applyBatchActivation(
        targets: List<CameraDevice>,
        password: String,
        email: String,
        startIp: String,
        isDhcp: Boolean
    ) {
        viewModelScope.launch {
            if (targets.isEmpty()) return@launch
            val total = targets.size
            var successCount = 0
            val failed = mutableListOf<String>()
            val ipFailed = mutableListOf<String>()

            val prefix = startIp.trim().substringBeforeLast(".", "192.168.1") + "."
            val baseNum = (startIp.trim().substringAfterLast(".", "201").toIntOrNull() ?: 201).coerceIn(1, 254)
            // Bỏ qua IP đã có thiết bị/điện thoại/gateway; không bao giờ vượt quá .254
            val occupied = occupiedOctetsIn(prefix).toMutableSet()
            var nextOctet = baseNum
            fun nextFreeIp(): String? {
                while (nextOctet <= 254 && nextOctet in occupied) nextOctet++
                if (nextOctet > 254) return null
                val octet = nextOctet++
                occupied.add(octet)
                return "$prefix$octet"
            }

            busy {
                for ((idx, dev) in targets.withIndex()) {
                    _userMessage.value = "Kích hoạt ${idx + 1}/$total: ${dev.ipv4Address}..."
                    val res = activateFor(dev, password, email)
                    if (res.isFailure) {
                        failed.add("${dev.ipv4Address}: ${res.exceptionOrNull()?.message}")
                        continue
                    }
                    successCount++
                    var currentDev = dev.copy(isActivated = true)
                    scannerManager.updateDeviceState(dev, currentDev)

                    // Đổi IP lần lượt để tránh trùng IP 192.168.1.108 / .64 mặc định
                    val targetIp = if (isDhcp) dev.ipv4Address else nextFreeIp()
                    if (targetIp == null) {
                        ipFailed.add("${dev.ipv4Address}: Hết IP trống trong dải (tối đa .254)")
                    } else if (isDhcp || dev.ipv4Address != targetIp) {
                        kotlinx.coroutines.delay(800)
                        val payload = NetworkConfigPayload(
                            macAddress = dev.macAddress,
                            newIp = targetIp,
                            newSubnetMask = wifiInfo.value.subnetMask.ifEmpty { "255.255.255.0" },
                            newGateway = wifiInfo.value.gateway.ifEmpty { "192.168.1.1" },
                            newPort = defaultSdkPort(dev),
                            isDhcp = isDhcp,
                            currentPassword = password
                        )
                        val cfg = configureNetworkFor(currentDev, payload)
                        if (cfg.isSuccess) {
                            currentDev = currentDev.copy(
                                ipv4Address = targetIp,
                                ipv4SubnetMask = payload.newSubnetMask,
                                ipv4Gateway = payload.newGateway,
                                isDhcpEnabled = isDhcp
                            )
                            scannerManager.updateDeviceState(dev, currentDev)
                        } else {
                            ipFailed.add("${dev.ipv4Address}: ${cfg.exceptionOrNull()?.message}")
                        }
                    }
                    cameraConfigService.syncCameraTimeToPhone(currentDev, "admin", password)
                }
            }

            _userMessage.value = buildString {
                append("Kích hoạt: $successCount/$total thành công")
                if (failed.isNotEmpty()) append("\nLỗi kích hoạt:\n").append(failed.joinToString("\n"))
                if (ipFailed.isNotEmpty()) append("\nLỗi đổi IP:\n").append(ipFailed.joinToString("\n"))
            }
            closeBatchActivationDialog()
            refreshAfterChange()
        }
    }

    fun rebootDevice(device: CameraDevice, password: String) {
        viewModelScope.launch {
            val result = busy {
                when (device.brand) {
                    DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> dahuaConfigurator.rebootDevice(device, password)
                    else -> hikvisionConfigurator.rebootDevice(device, password)
                }
            }
            result.onSuccess { msg ->
                _userMessage.value = msg
                closeRebootDialog()
            }.onFailure { err ->
                _userMessage.value = "Khởi động lại thất bại: ${err.message}"
            }
        }
    }

    // Site Projects management
    fun loadSiteProjects() {
        viewModelScope.launch {
            _siteProjects.value = siteProjectRepository.getAllProjects()
        }
    }

    fun saveSiteProject(project: SiteProject) {
        viewModelScope.launch {
            val result = siteProjectRepository.saveProject(project)
            loadSiteProjects()
            _userMessage.value = if (result.isSuccess) {
                "Đã lưu công trình: ${project.siteName}"
            } else {
                "Lưu công trình thất bại: ${result.exceptionOrNull()?.message}"
            }
        }
    }

    fun deleteSiteProject(projectId: String) {
        viewModelScope.launch {
            siteProjectRepository.deleteProject(projectId)
            loadSiteProjects()
            _userMessage.value = "Đã xóa công trình"
        }
    }

    // Sao lưu / khôi phục dữ liệu công trình (file JSON)

    /** Tạo file sao lưu ở luồng nền rồi phát Intent chia sẻ qua [shareIntent] (không chặn luồng UI). */
    fun syncAllToGoogleCloud(chooserTitle: String = "Sao lưu dự án lên Google Drive") {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val backupJson = siteProjectRepository.exportAllProjectsJson()
                    googleAuthManager.shareBackupToGoogleDrive(backupJson)
                }
            }
            result.onSuccess { intent ->
                googleAuthManager.markSynced()
                _shareIntent.tryEmit(Intent.createChooser(intent, chooserTitle))
                _userMessage.value = "Đã tạo bản sao lưu ${_siteProjects.value.size} dự án, chọn Google Drive để lưu"
            }.onFailure { err ->
                _userMessage.value = "Sao lưu thất bại: ${err.message}"
            }
        }
    }

    /** Đọc file sao lưu người dùng chọn rồi khôi phục (đọc ở luồng nền). */
    fun restoreBackupFromUri(uri: android.net.Uri) {
        viewModelScope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }
            }.getOrNull()
            if (text.isNullOrBlank()) _userMessage.value = "Không đọc được file sao lưu" else restoreBackupFromJson(text)
        }
    }

    fun restoreBackupFromJson(jsonStr: String) {
        viewModelScope.launch {
            val result = siteProjectRepository.importAllProjectsJson(jsonStr)
            result.onSuccess { count ->
                loadSiteProjects()
                googleAuthManager.markSynced()
                _userMessage.value = "Khôi phục thành công $count công trình từ bản sao lưu!"
            }.onFailure { err ->
                _userMessage.value = "Khôi phục thất bại: ${err.message}"
            }
        }
    }

    fun exportDeviceReport(asCsv: Boolean = false) {
        val currentList = devices.value
        if (currentList.isEmpty()) {
            _userMessage.value = "Chưa có thiết bị nào để xuất báo cáo!"
            return
        }
        val report = if (asCsv) {
            DeviceExportHelper.generateCsvReport(currentList)
        } else {
            DeviceExportHelper.generateTextReport(currentList)
        }
        DeviceExportHelper.shareReport(getApplication(), report)
    }

    companion object {
        /** Chu kỳ quét tự động */
        private const val AUTO_SCAN_INTERVAL_MS = 15_000L
        /** Cứ mỗi bao nhiêu lượt quét tự động thì dò cổng toàn dải 1 lần (~1 phút) */
        private const val FULL_SCAN_EVERY = 4

        fun ipToLong(ip: String): Long {
            val parts = ip.trim().split(".")
            if (parts.size != 4) return Long.MAX_VALUE
            return try {
                (parts[0].toLong() shl 24) or
                (parts[1].toLong() shl 16) or
                (parts[2].toLong() shl 8) or
                parts[3].toLong()
            } catch (_: Exception) {
                Long.MAX_VALUE
            }
        }
    }
}
