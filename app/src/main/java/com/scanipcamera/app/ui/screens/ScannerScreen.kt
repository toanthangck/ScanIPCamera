package com.scanipcamera.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scanipcamera.app.ui.components.*
import com.scanipcamera.app.ui.theme.SuccessGreen
import com.scanipcamera.app.ui.theme.WarningAmber
import com.scanipcamera.app.ui.viewmodel.ScannerViewModel

/**
 * Màn hình quét và quản lý Camera IP / NVR chuẩn Material 3
 * theo triết lý thiết kế Now in Android (NiA).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    viewModel: ScannerViewModel,
    modifier: Modifier = Modifier
) {
    val devices by viewModel.devices.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val scanProgress by viewModel.scanProgress.collectAsState()
    val wifiInfo by viewModel.wifiInfo.collectAsState()
    val wanInfo by viewModel.wanInfo.collectAsState()
    val scanMode by viewModel.scanMode.collectAsState()
    val autoScanEnabled by viewModel.autoScanEnabled.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()

    val editingDevice by viewModel.editingDevice.collectAsState()
    val settingsDevice by viewModel.settingsDevice.collectAsState()
    val activatingDevice by viewModel.activatingDevice.collectAsState()
    val rtspDevice by viewModel.rtspDevice.collectAsState()
    val liveViewDevice by viewModel.liveViewDevice.collectAsState()
    val playbackDevice by viewModel.playbackDevice.collectAsState()
    val diagnosticDevice by viewModel.diagnosticDevice.collectAsState()
    val wanPortDevice by viewModel.wanPortDevice.collectAsState()
    val rebootingDevice by viewModel.rebootingDevice.collectAsState()
    val ddnsAccount by viewModel.ddnsAccount.collectAsState()
    val ddnsAccountInfo by viewModel.ddnsAccountInfo.collectAsState()
    LaunchedEffect(ddnsAccount?.token) { if (ddnsAccount != null) viewModel.refreshDdnsAccount() }
    val showDdnsLogin by viewModel.showDdnsLogin.collectAsState()
    val ddnsLoginBusy by viewModel.ddnsLoginBusy.collectAsState()
    val ddnsLoginError by viewModel.ddnsLoginError.collectAsState()
    val ddnsNeedTwoFa by viewModel.ddnsNeedTwoFa.collectAsState()
    val ddnsDevice by viewModel.ddnsDevice.collectAsState()
    val ddnsInspecting by viewModel.ddnsInspecting.collectAsState()
    val ddnsInspect by viewModel.ddnsInspect.collectAsState()
    val ddnsSteps by viewModel.ddnsSteps.collectAsState()
    val ddnsRunning by viewModel.ddnsRunning.collectAsState()
    val userMessage by viewModel.userMessage.collectAsState()
    val conflictingIps by viewModel.conflictingIps.collectAsState()
    val siteProjects by viewModel.siteProjects.collectAsState()
    val googleUser by viewModel.googleUser.collectAsState()
    val editingProject by viewModel.editingProject.collectAsState()
    val timeSyncDevice by viewModel.timeSyncDevice.collectAsState()
    val showDefaultCredentialsDialog by viewModel.showDefaultCredentialsDialog.collectAsState()
    val showWifiCameraInitDialog by viewModel.showWifiCameraInitDialog.collectAsState()
    val showBatchActivationDialog by viewModel.showBatchActivationDialog.collectAsState()

    var defaultUser by remember { mutableStateOf(googleUser.defaultUsername) }
    var defaultPassword by remember { mutableStateOf(googleUser.defaultCameraPassword) }
    // Chỉ đồng bộ lại khi giá trị lưu thay đổi từ nơi khác (vd. hộp thoại mật khẩu mặc định),
    // không ghi đè khi đang gõ (giá trị lưu đã được trim)
    LaunchedEffect(googleUser.defaultUsername) {
        if (defaultUser.trim() != googleUser.defaultUsername) defaultUser = googleUser.defaultUsername
    }
    LaunchedEffect(googleUser.defaultCameraPassword) {
        if (defaultPassword.trim() != googleUser.defaultCameraPassword) defaultPassword = googleUser.defaultCameraPassword
    }
    val playbackChannel by viewModel.playbackChannel.collectAsState()
    val screenContext = LocalContext.current
    LaunchedEffect(Unit) {
        viewModel.shareIntent.collect { intent ->
            runCatching { screenContext.startActivity(intent) }
        }
    }

    var showWanDialogDirect by remember { mutableStateOf(false) }
    var showNetworkCard by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showAuthorDialog by remember { mutableStateOf(false) }
    var showBatchDialog by remember { mutableStateOf(false) }
    var showHandoverDialog by remember { mutableStateOf(false) }
    var showSiteProjectsDialog by remember { mutableStateOf(false) }
    var showGoogleSyncDialog by remember { mutableStateOf(false) }
    // Giữ khi xoay máy (dựng lại Activity), nếu không màn hình tên miền tự đóng
    var showDomains by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var assignDomain by remember { mutableStateOf<com.scanipcamera.app.data.ddns.Subdomain?>(null) }
    val ddnsPreselect by viewModel.ddnsPreselect.collectAsState()
    var portEdit by remember { mutableStateOf<Pair<com.scanipcamera.app.data.model.CameraDevice, com.scanipcamera.app.data.config.PortKind>?>(null) }
    val portChangeBusy by viewModel.portChangeBusy.collectAsState()
    val portChangeError by viewModel.portChangeError.collectAsState()
    var customSubnetInput by remember { mutableStateOf("") }

    val snackbarHostState = remember { SnackbarHostState() }
    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    LaunchedEffect(userMessage) {
        userMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearUserMessage()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Scan IP Camera & NVR",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "SADP, Dahua & Port Forwarding Tool",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        // 1. Toggle Search Bar
                        IconButton(onClick = { showSearchBar = !showSearchBar }) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Tìm kiếm",
                                tint = if (showSearchBar || searchQuery.isNotEmpty()) colorScheme.primary else colorScheme.onSurfaceVariant
                            )
                        }

                        // 2. Toggle Network (Wi-Fi + WAN) Dashboard
                        IconButton(onClick = { showNetworkCard = !showNetworkCard }) {
                            Icon(
                                imageVector = if (showNetworkCard) Icons.Default.WifiTethering else Icons.Default.Wifi,
                                contentDescription = "Mạng Wi-Fi & WAN",
                                tint = if (showNetworkCard) colorScheme.primary else colorScheme.onSurfaceVariant
                            )
                        }

                        // 3. Author & Ownership Info (Verified Badge)
                        IconButton(onClick = { showAuthorDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = "Thông tin tác giả",
                                tint = colorScheme.secondary
                            )
                        }

                        // 4. Export / Share Report button
                        IconButton(
                            onClick = { viewModel.exportDeviceReport() },
                            enabled = devices.isNotEmpty()
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Xuất báo cáo",
                                tint = if (devices.isNotEmpty()) colorScheme.onSurfaceVariant else colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        }

                        // 5. Tài khoản CameraTuSon (vòng sáng màu gói)
                        IconButton(onClick = { showGoogleSyncDialog = true }) {
                            TierAvatar(
                                initial = ddnsAccount?.displayName,
                                style = ddnsAccountInfo?.let { com.scanipcamera.app.data.ddns.tierStyle(it) }
                            )
                        }

                        // 6. Refresh button
                        IconButton(
                            onClick = { viewModel.startScanning() },
                            enabled = !isScanning
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colorScheme.primary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Quét lại",
                                    tint = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colorScheme.surface
                    )
                )
            },
            floatingActionButtonPosition = FabPosition.Center,
            floatingActionButton = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ExtendedFloatingActionButton(
                        onClick = { viewModel.startScanning() },
                        containerColor = colorScheme.primary,
                        contentColor = colorScheme.onPrimary,
                        shape = shapes.large,
                        modifier = Modifier.height(48.dp)
                    ) {
                        if (isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Đang quét...",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Radar,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "QUÉT MẠNG",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    // Badge đếm số lượng thiết bị + công tắc quét tự động
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
                            shape = shapes.small,
                            shadowElevation = 1.dp
                        ) {
                            Text(
                                text = "${devices.size} Thiết bị đã phát hiện",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                        Surface(
                            color = if (autoScanEnabled) colorScheme.primaryContainer else colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
                            shape = shapes.small,
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .clip(shapes.small)
                                .clickable { viewModel.setAutoScanEnabled(!autoScanEnabled) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Autorenew,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = if (autoScanEnabled) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (autoScanEnabled) "Tự động: BẬT" else "Tự động: TẮT",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (autoScanEnabled) colorScheme.onPrimaryContainer else colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                // ================= THANH TÌM KIẾM THIẾT BỊ (SEARCH BAR) =================
                AnimatedVisibility(visible = showSearchBar || searchQuery.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                            .height(38.dp),
                        shape = shapes.small,
                        color = colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp), tint = colorScheme.primary)
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Tìm theo IP, MAC, Model, Serial...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { viewModel.setSearchQuery(it) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(color = colorScheme.onSurface),
                                    cursorBrush = SolidColor(colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setSearchQuery("") }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = "Xóa", modifier = Modifier.size(14.dp), tint = colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(
                                onClick = {
                                    showSearchBar = false
                                    viewModel.setSearchQuery("")
                                },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Ẩn tìm kiếm", modifier = Modifier.size(16.dp), tint = colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                // ================= BĂNG THÔNG TIN ĐĂNG NHẬP MẶC ĐỊNH =================
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactCredentialField(
                        value = defaultUser,
                        onValueChange = {
                            defaultUser = it
                            viewModel.updateDefaultCredentials(it, defaultPassword, googleUser.defaultNvrPassword)
                        },
                        placeholder = "Tài khoản",
                        leadingIcon = Icons.Default.Person,
                        modifier = Modifier.weight(1f)
                    )
                    CompactCredentialField(
                        value = defaultPassword,
                        onValueChange = {
                            defaultPassword = it
                            viewModel.updateDefaultCredentials(defaultUser, it, googleUser.defaultNvrPassword)
                        },
                        placeholder = "Mật khẩu",
                        leadingIcon = Icons.Default.Lock,
                        isPassword = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(
                        onClick = { viewModel.openDefaultCredentialsDialog() },
                        shape = shapes.small,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Key,
                            contentDescription = "Cấu hình mật khẩu mặc định",
                            tint = colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                // ================= THANH CÔNG CỤ KỸ THUẬT (NIA ACTION CHIPS ROW) =================
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // 1. Khởi tạo Thiết bị (Có dây & Không dây)
                    SuggestionChip(
                        onClick = { viewModel.openWifiCameraInitDialog() },
                        label = { Text("Khởi tạo (Dây/Wi-Fi)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) },
                        icon = { Icon(Icons.Default.SettingsInputAntenna, contentDescription = null, modifier = Modifier.size(14.dp), tint = colorScheme.secondary) },
                        shape = shapes.small,
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            labelColor = colorScheme.onSecondaryContainer
                        ),
                        border = BorderStroke(0.8.dp, colorScheme.secondary.copy(alpha = 0.35f))
                    )

                    // 2. Đổi IP loạt
                    SuggestionChip(
                        onClick = { showBatchDialog = true },
                        label = { Text("Đổi IP loạt", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) },
                        icon = { Icon(Icons.Default.FlashOn, contentDescription = null, modifier = Modifier.size(14.dp), tint = colorScheme.primary) },
                        shape = shapes.small,
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = colorScheme.primaryContainer.copy(alpha = 0.5f),
                            labelColor = colorScheme.onPrimaryContainer
                        ),
                        border = BorderStroke(0.8.dp, colorScheme.primary.copy(alpha = 0.35f))
                    )

                    // 3. Biên bản giao
                    SuggestionChip(
                        onClick = { showHandoverDialog = true },
                        label = { Text("Biên bản giao", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) },
                        icon = { Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(14.dp), tint = SuccessGreen) },
                        shape = shapes.small,
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = SuccessGreen.copy(alpha = 0.12f),
                            labelColor = colorScheme.onSurface
                        ),
                        border = BorderStroke(0.8.dp, SuccessGreen.copy(alpha = 0.35f))
                    )

                    // 4. Dự án
                    SuggestionChip(
                        onClick = { showSiteProjectsDialog = true },
                        label = { Text("Dự án (${siteProjects.size})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) },
                        icon = { Icon(Icons.Default.FolderSpecial, contentDescription = null, modifier = Modifier.size(14.dp), tint = colorScheme.tertiary) },
                        shape = shapes.small,
                        colors = SuggestionChipDefaults.suggestionChipColors(
                            containerColor = colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                            labelColor = colorScheme.onTertiaryContainer
                        ),
                        border = BorderStroke(0.8.dp, colorScheme.tertiary.copy(alpha = 0.35f))
                    )
                }

                // ================= CẢNH BÁO THIẾT BỊ CHƯA KÍCH HOẠT =================
                val unactivatedList = remember(devices) { devices.filter { !it.isActivated } }
                AnimatedVisibility(visible = unactivatedList.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        shape = shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = WarningAmber.copy(alpha = 0.12f)),
                        border = BorderStroke(1.dp, WarningAmber)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.LockOpen,
                                    contentDescription = null,
                                    tint = WarningAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "Có ${unactivatedList.size} thiết bị chưa kích hoạt!",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = WarningAmber
                                    )
                                    Text(
                                        text = "Đặt mật khẩu quản trị và gán dải IP mới.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    if (unactivatedList.size == 1) {
                                        viewModel.openActivationDialog(unactivatedList.first())
                                    } else {
                                        viewModel.openBatchActivationDialog()
                                    }
                                },
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text(
                                    text = if (unactivatedList.size > 1) "Kích hoạt loạt" else "Kích hoạt",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // ================= CẢNH BÁO XUNG ĐỘT IP =================
                AnimatedVisibility(visible = conflictingIps.isNotEmpty()) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        shape = shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = colorScheme.errorContainer.copy(alpha = 0.5f)),
                        border = BorderStroke(1.dp, colorScheme.error)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "Xung đột IP: ${conflictingIps.joinToString(", ")}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.error
                                    )
                                    Text(
                                        text = "Trùng địa chỉ IP khiến camera chập chờn!",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = { showBatchDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = colorScheme.error),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("Sửa ngay", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // ================= DASHBOARD MẠNG CHI TIẾT (LAN, WAN, SCAN SUBNET) =================
                AnimatedVisibility(visible = showNetworkCard) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        shape = shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
                        border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            // Hàng 1: LAN Wi-Fi info
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Wifi,
                                        contentDescription = null,
                                        tint = if (wifiInfo.isConnected) colorScheme.primary else colorScheme.outline,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = wifiInfo.ssid,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "IP máy bạn: ${wifiInfo.ipAddress.ifEmpty { "N/A" }} | Gateway: ${wifiInfo.gateway.ifEmpty { "N/A" }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                IconButton(
                                    onClick = { viewModel.refreshWifi() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Sync, contentDescription = "Làm mới", modifier = Modifier.size(16.dp))
                                }
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                            // Hàng 2: WAN Public IP & Kiểm tra Port WAN
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Public,
                                        contentDescription = null,
                                        tint = colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "WAN IP: ${wanInfo?.ip ?: "Đang lấy..."}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            color = colorScheme.onSurface
                                        )
                                        if (!wanInfo?.isp.isNullOrBlank()) {
                                            Text(
                                                text = "${wanInfo?.isp} (${wanInfo?.country})",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                FilledTonalButton(
                                    onClick = { showWanDialogDirect = true },
                                    shape = shapes.small,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(text = "Test Port WAN", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = colorScheme.outlineVariant.copy(alpha = 0.5f))

                            // Hàng 3: Quét dải IP khác (Multi-VLAN)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedTextField(
                                    value = customSubnetInput,
                                    onValueChange = { customSubnetInput = it },
                                    placeholder = { Text("Quét dải IP khác (VD: 192.168.2.1)", style = MaterialTheme.typography.bodySmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                )
                                FilledTonalButton(
                                    onClick = {
                                        if (customSubnetInput.isNotBlank()) {
                                            viewModel.startCustomSubnetScan(customSubnetInput)
                                        }
                                    },
                                    enabled = customSubnetInput.isNotBlank() && !isScanning,
                                    shape = shapes.small,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier.height(44.dp)
                                ) {
                                    Icon(imageVector = Icons.Default.Search, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Quét dải", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // ================= TIẾN TRÌNH QUÉT CỔNG MẠNG (PROGRESS BAR) =================
                AnimatedVisibility(visible = isScanning) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                    ) {
                        val progressRatio = scanProgress?.let { (cur, total) ->
                            if (total > 0) (cur.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
                        }
                        if (progressRatio != null) {
                            LinearProgressIndicator(
                                progress = { progressRatio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(shapes.extraSmall),
                                color = colorScheme.primary,
                                trackColor = colorScheme.primaryContainer.copy(alpha = 0.5f)
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(shapes.extraSmall),
                                color = colorScheme.primary
                            )
                        }

                        val currentCount = scanProgress?.first ?: 0
                        val totalCount = scanProgress?.second ?: 254
                        val basePrefix = wifiInfo.ipAddress.substringBeforeLast(".", "192.168.1")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Đang quét cổng: $basePrefix.1 ➔ .$totalCount",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colorScheme.primary
                            )
                            Text(
                                text = "$currentCount/$totalCount IP (${if (totalCount > 0) (currentCount * 100 / totalCount) else 0}%)",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.primary
                            )
                        }
                    }
                }

                // ================= FOOTER BẢN QUYỀN TÁC GIẢ =================
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 1.dp)
                        .clickable { showAuthorDialog = true },
                    color = Color.Transparent
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Verified,
                            contentDescription = null,
                            tint = colorScheme.secondary,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Bản quyền: toanhangts@gmail.com • Hotline/Zalo: 0965.620.086",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // ================= DANH SÁCH THIẾT BỊ / EMPTY STATE =================
                if (devices.isEmpty() && !isScanning) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.VideocamOff,
                                contentDescription = null,
                                modifier = Modifier.size(56.dp),
                                tint = colorScheme.outline
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = if (searchQuery.isNotEmpty()) "Không tìm thấy thiết bị phù hợp" else "Chưa tìm thấy camera hay đầu ghi nào",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (searchQuery.isNotEmpty()) {
                                    "Hãy thử tìm với IP hoặc từ khóa khác."
                                } else {
                                    "1. Hãy đảm bảo điện thoại đang kết nối cùng Wi-Fi với Camera / Đầu ghi.\n2. Bấm nút bên dưới để bắt đầu quét dò thiết bị."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { viewModel.startScanning() },
                                shape = shapes.small
                            ) {
                                Icon(imageVector = Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Bắt đầu quét ngay", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        itemsIndexed(devices, key = { _, device -> device.id }) { index, device ->
                            DeviceCard(
                                device = device,
                                itemIndex = index + 1,
                                phoneIp = wifiInfo.ipAddress,
                                phoneMask = wifiInfo.subnetMask,
                                isIpConflict = conflictingIps.contains(device.ipv4Address),
                                onLiveViewClick = { viewModel.openLiveViewDialog(device) },
                                onConfigureClick = { viewModel.openConfigDialog(device) },
                                onPlaybackClick = { viewModel.openPlaybackDialog(device) },
                                onSettingsClick = { viewModel.openSettingsDialog(device) },
                                onActivateClick = { viewModel.openActivationDialog(device) },
                                onDiagnosticClick = { viewModel.openDiagnosticDialog(device) },
                                onWanPortClick = { viewModel.openWanPortDialog(device) },
                                onRebootClick = { viewModel.openRebootDialog(device) },
                                onTimeSyncClick = { viewModel.openTimeSyncDialog(device) },
                                onDdnsClick = if (device.brand == com.scanipcamera.app.data.model.DeviceBrand.DAHUA) {
                                    { viewModel.openDdnsSetup(device) }
                                } else null,
                                onEditPort = if (com.scanipcamera.app.data.config.portChangeSupported(device.brand)) {
                                    { kind -> viewModel.clearPortChangeError(); portEdit = device to kind }
                                } else null
                            )
                        }
                    }
                }
            }
        }

        // ================= DIALOGS =================
        assignDomain?.let { sub ->
            val candidates = devices.filter { it.brand == com.scanipcamera.app.data.model.DeviceBrand.DAHUA }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { assignDomain = null },
                title = { Text("Gắn ${sub.fullDomain}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Chọn đầu ghi/camera Dahua trong mạng:", style = MaterialTheme.typography.bodySmall)
                        if (candidates.isEmpty()) Text("Chưa quét thấy thiết bị Dahua nào. Bấm QUÉT MẠNG rồi thử lại.", color = colorScheme.error)
                        candidates.forEach { d ->
                            androidx.compose.material3.OutlinedButton(
                                onClick = { assignDomain = null; viewModel.openDdnsSetup(d, sub.id) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("${d.model} · ${d.ipv4Address}", maxLines = 1) }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { androidx.compose.material3.TextButton(onClick = { assignDomain = null }) { Text("Huỷ") } }
            )
        }
        if (showDomains) {
            DomainsScreen(
                vm = androidx.lifecycle.viewmodel.compose.viewModel<com.scanipcamera.app.ui.viewmodel.DomainsViewModel>(),
                onAssign = { sub -> showDomains = false; assignDomain = sub },
                onDismiss = { showDomains = false }
            )
        }
        portEdit?.let { (dev, kind) ->
            ChangePortDialog(
                device = dev, kind = kind, others = remember(dev.id) { viewModel.otherDevicePorts(dev) },
                busy = portChangeBusy, error = portChangeError,
                onConfirm = { port -> viewModel.changeDevicePort(dev, kind, port) { portEdit = null } },
                onDismiss = { if (!portChangeBusy) portEdit = null }
            )
        }
        // Config Dialog
        editingDevice?.let { device ->
            ConfigDialog(
                device = device,
                phoneIp = wifiInfo.ipAddress,
                phoneSubnetMask = wifiInfo.subnetMask,
                phoneGateway = wifiInfo.gateway,
                defaultPassword = defaultPassword,
                usedIps = devices.filter { it.id != device.id }.map { it.ipv4Address }.toSet(),
                onDismiss = { viewModel.closeConfigDialog() },
                onSave = { payload -> viewModel.applyNetworkConfig(device, payload) }
            )
        }

        // Activation Dialog
        activatingDevice?.let { device ->
            ActivationDialog(
                device = device,
                defaultPassword = defaultPassword,
                defaultEmail = ddnsAccount?.email.orEmpty(),
                suggestedNewIp = viewModel.getSuggestedFreeStartIp(),
                phoneSubnetMask = wifiInfo.subnetMask,
                phoneGateway = wifiInfo.gateway,
                onDismiss = { viewModel.closeActivationDialog() },
                onActivateWithConfig = { pwd, mail, shouldChangeIp, newIp, isDhcp, syncTime ->
                    viewModel.activateDeviceWithConfig(device, pwd, mail, shouldChangeIp, newIp, isDhcp, syncTime)
                }
            )
        }

        // Batch Activation Dialog
        if (showBatchActivationDialog) {
            val unactivatedList = devices.filter { !it.isActivated }
            BatchActivationDialog(
                unactivatedDevices = unactivatedList,
                defaultPassword = defaultPassword,
                defaultEmail = ddnsAccount?.email.orEmpty(),
                suggestedStartIp = viewModel.getSuggestedFreeStartIp(),
                phoneGateway = wifiInfo.gateway,
                phoneSubnetMask = wifiInfo.subnetMask,
                onDismiss = { viewModel.closeBatchActivationDialog() },
                onApplyBatch = { targets, pwd, mail, startIp, isDhcp ->
                    viewModel.applyBatchActivation(targets, pwd, mail, startIp, isDhcp)
                }
            )
        }

        // Wi-Fi & Wired Camera Initialization Dialog (Có dây & Không dây)
        if (showWifiCameraInitDialog) {
            WifiCameraInitDialog(
                currentWifiSsid = wifiInfo.ssid,
                defaultCameraPassword = defaultPassword,
                unactivatedDevices = devices.filter { !it.isActivated },
                suggestedStartIp = viewModel.getSuggestedFreeStartIp(),
                phoneGateway = wifiInfo.gateway,
                phoneSubnetMask = wifiInfo.subnetMask,
                defaultEmail = ddnsAccount?.email.orEmpty(),
                onDismiss = { viewModel.closeWifiCameraInitDialog() },
                onActivateWired = { targetDev, pwd, mail, changeIp, newIp, dhcp, syncTime, onResult ->
                    viewModel.activateDeviceWithConfig(targetDev, pwd, mail, changeIp, newIp, dhcp, syncTime, onResult)
                },
                onRefreshScan = { viewModel.startScanning() },
                onSuccessFinish = {
                    viewModel.closeWifiCameraInitDialog()
                    viewModel.startScanning()
                }
            )
        }

        // RTSP Dialog
        rtspDevice?.let { device ->
            RtspDialog(
                device = device,
                defaultUser = defaultUser,
                defaultPassword = defaultPassword,
                onOpenLiveView = { dev -> viewModel.openLiveViewDialog(dev) },
                onDismiss = { viewModel.closeRtspDialog() }
            )
        }

        // Universal Live Player Dialog
        liveViewDevice?.let { device ->
            UniversalLivePlayerDialog(
                device = device,
                defaultUser = defaultUser,
                defaultPassword = defaultPassword,
                onOpenPlayback = { channel ->
                    viewModel.closeLiveViewDialog()
                    viewModel.openPlaybackDialog(device, channel)
                },
                onDismiss = { viewModel.closeLiveViewDialog() }
            )
        }

        // Dahua Playback Dialog
        playbackDevice?.let { device ->
            DahuaPlaybackDialog(
                device = device,
                defaultUser = defaultUser,
                defaultPassword = defaultPassword,
                initialChannel = playbackChannel,
                onDismiss = { viewModel.closePlaybackDialog() }
            )
        }

        // Diagnostic Ping & Port Dialog
        diagnosticDevice?.let { device ->
            DiagnosticDialog(
                device = device,
                defaultUser = defaultUser,
                defaultPassword = defaultPassword,
                onDismiss = { viewModel.closeDiagnosticDialog() }
            )
        }

        // WAN Port Dialog
        if (showWanDialogDirect || wanPortDevice != null) {
            val initialPort = wanPortDevice?.let { dev ->
                if (dev.sdkPort > 0) dev.sdkPort else dev.httpPort
            } ?: 80
            WanPortDialog(
                wanInfo = wanInfo,
                initialPort = initialPort,
                onDismiss = {
                    showWanDialogDirect = false
                    viewModel.closeWanPortDialog()
                }
            )
        }

        // Reboot Dialog
        rebootingDevice?.let { device ->
            RebootDialog(
                device = device,
                defaultPassword = defaultPassword,
                onDismiss = { viewModel.closeRebootDialog() },
                onConfirmReboot = { password -> viewModel.rebootDevice(device, password) }
            )
        }

        // Author Dialog
        if (showAuthorDialog) {
            AuthorInfoDialog(onDismiss = { showAuthorDialog = false })
        }

        // Camera Settings Dialog
        settingsDevice?.let { dev ->
            CameraSettingsDialog(
                device = dev,
                currentUsername = defaultUser,
                currentPassword = defaultPassword,
                onDismiss = { viewModel.closeSettingsDialog() }
            )
        }

        // Batch Config Dialog
        if (showBatchDialog) {
            BatchConfigDialog(
                devices = devices,
                phoneGateway = wifiInfo.gateway,
                phoneSubnetMask = wifiInfo.subnetMask,
                suggestedFreeStartIp = viewModel.getSuggestedFreeStartIp(),
                defaultPassword = defaultPassword,
                onDismiss = { showBatchDialog = false },
                onApplyBatch = { payloads ->
                    viewModel.applyBatchNetworkConfig(payloads)
                    showBatchDialog = false
                }
            )
        }

        // Handover Report Dialog
        if (showHandoverDialog || editingProject != null) {
            HandoverReportDialog(
                devices = devices,
                wanIp = wanInfo?.ip ?: "",
                wifiSsid = wifiInfo.ssid,
                initialProject = editingProject,
                defaultCompanyName = googleUser.companyName,
                defaultTechnicianName = googleUser.technicianName,
                defaultTechnicianPhone = googleUser.technicianPhone,
                defaultHandoverUser = googleUser.defaultUsername,
                defaultHandoverPassword = googleUser.defaultCameraPassword,
                onDismiss = {
                    showHandoverDialog = false
                    viewModel.closeEditProjectDialog()
                },
                onSaveProject = { project ->
                    viewModel.saveSiteProject(project)
                    showHandoverDialog = false
                    viewModel.closeEditProjectDialog()
                }
            )
        }

        // Site Projects Dialog
        if (showSiteProjectsDialog) {
            SiteProjectsDialog(
                projects = siteProjects,
                onDismiss = { showSiteProjectsDialog = false },
                onAddNewProject = {
                    showSiteProjectsDialog = false
                    viewModel.closeEditProjectDialog()
                    showHandoverDialog = true
                },
                onEditProject = { project ->
                    showSiteProjectsDialog = false
                    viewModel.openEditProjectDialog(project)
                },
                onDeleteProject = { id -> viewModel.deleteSiteProject(id) },
                onOpenGoogleSync = {
                    showSiteProjectsDialog = false
                    showGoogleSyncDialog = true
                }
            )
        }

        // Hộp Tài khoản
        if (showGoogleSyncDialog) {
            LaunchedEffect(Unit) { viewModel.refreshDdnsAccount() }
            AccountDialog(
                account = ddnsAccount,
                info = ddnsAccountInfo,
                profile = googleUser,
                projectCount = siteProjects.size,
                onLogin = { viewModel.openDdnsLogin() },
                onLogout = { viewModel.logoutDdns() },
                onSaveProfile = { name, phone, company -> viewModel.updateTechnicianProfile(name, phone, company) },
                onSaveCredentials = { u, camP, nvrP -> viewModel.updateDefaultCredentials(u, camP, nvrP) },
                onExportBackup = { viewModel.syncAllToGoogleCloud("Lưu file sao lưu") },
                onRestoreFile = { uri -> viewModel.restoreBackupFromUri(uri) },
                onOpenDomains = { showGoogleSyncDialog = false; showDomains = true },
                onDismiss = { showGoogleSyncDialog = false }
            )
        }

        // DDNS: đăng nhập tài khoản CameraTuSon
        if (showDdnsLogin) {
            val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
            CamDdnsLoginDialog(
                busy = ddnsLoginBusy,
                error = ddnsLoginError,
                needTwoFa = ddnsNeedTwoFa,
                onGoogle = { activity?.let { viewModel.loginDdnsGoogle(it) } },
                onPassword = { u, p -> viewModel.loginDdnsPassword(u, p) },
                onTwoFa = { code -> viewModel.loginDdnsTwoFa(code) },
                onDismiss = { viewModel.closeDdnsLogin() }
            )
        }

        // DDNS: cài DDNS cho đầu ghi Dahua
        ddnsDevice?.let { dev ->
            val creds = remember(dev.id) { viewModel.ddnsDefaultCredentials(dev) }
            val project = remember(dev.id) { viewModel.ddnsProjectFor(dev) }
            DdnsSetupDialog(
                device = dev,
                dvrUser = creds.first,
                dvrPass = creds.second,
                inspecting = ddnsInspecting,
                inspect = ddnsInspect,
                steps = ddnsSteps,
                running = ddnsRunning,
                suggestedPrefix = remember(dev.id) {
                    com.scanipcamera.app.data.ddns.DdnsNaming.suggestPrefix(project?.customerName, project?.siteName, dev.model, dev.serialNumber)
                },
                suggestedCustomer = project?.customerName.orEmpty(),
                suggestedPhone = project?.customerPhone.orEmpty(),
                onReinspect = { u, p -> viewModel.inspectDdns(u, p) },
                onFixDns = { viewModel.fixDdnsDvrDns() },
                preselectDomainId = ddnsPreselect,
                onStart = { plan -> viewModel.startDdnsProvision(plan) },
                onRetryWrite = { viewModel.retryDdnsWrite() },
                onDismiss = { viewModel.closeDdnsSetup() }
            )
        }

        // Time Sync Dialog
        timeSyncDevice?.let { dev ->
            TimeSyncDialog(
                device = dev,
                currentUsername = defaultUser,
                currentPassword = defaultPassword,
                onDismiss = { viewModel.closeTimeSyncDialog() }
            )
        }

        // Default Credentials Dialog
        if (showDefaultCredentialsDialog) {
            DefaultCredentialsDialog(
                currentUsername = googleUser.defaultUsername,
                currentCameraPassword = googleUser.defaultCameraPassword,
                currentNvrPassword = googleUser.defaultNvrPassword,
                onDismiss = { viewModel.closeDefaultCredentialsDialog() },
                onSave = { u, camP, nvrP ->
                    viewModel.updateDefaultCredentials(u, camP, nvrP)
                }
            )
        }
    }
}

@Composable
private fun CompactCredentialField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector,
    isPassword: Boolean = false,
    modifier: Modifier = Modifier
) {
    var passwordVisible by remember { mutableStateOf(!isPassword) }
    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    Surface(
        modifier = modifier.height(34.dp),
        shape = shapes.small,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = colorScheme.primary
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        color = colorScheme.onSurface
                    ),
                    visualTransformation = if (!passwordVisible)
                        PasswordVisualTransformation()
                    else VisualTransformation.None,
                    cursorBrush = SolidColor(colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (isPassword && value.isNotEmpty()) {
                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier.size(22.dp)
                ) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
