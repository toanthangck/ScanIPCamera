package com.scanipcamera.app.ui.components

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.bluetooth.BluetoothAdapter
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Dvr
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scanipcamera.app.data.bluetooth.BleCameraDevice
import com.scanipcamera.app.data.bluetooth.BleCameraManager
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.DeviceCategory
import com.scanipcamera.app.data.scanner.DahuaNetSdkManager
import com.scanipcamera.app.data.scanner.SmartConfigHelper
import com.scanipcamera.app.ui.theme.SuccessGreen
import com.scanipcamera.app.ui.theme.WarningAmber
import kotlinx.coroutines.launch

/**
 * Hộp thoại Khởi tạo & Kích hoạt Thiết bị toàn diện (Chuẩn Now in Android M3):
 * Hỗ trợ đồng thời cả:
 * 1. Chế độ CÓ DÂY: Kích hoạt thiết bị qua mạng cáp LAN / PoE Switch bằng NetSDK & SADP.
 * 2. Chế độ KHÔNG DÂY: Cài đặt camera Wi-Fi / IMOU qua Bluetooth BLE, SmartConfig và SoftAP (DAP-...).
 */
@Composable
fun WifiCameraInitDialog(
    currentWifiSsid: String = "",
    defaultCameraPassword: String = "",
    unactivatedDevices: List<CameraDevice> = emptyList(),
    suggestedStartIp: String = "",
    phoneGateway: String = "192.168.1.1",
    phoneSubnetMask: String = "255.255.255.0",
    defaultEmail: String = "",
    onDismiss: () -> Unit,
    onActivateWired: (device: CameraDevice, password: String, email: String, shouldChangeIp: Boolean, newIp: String, isDhcp: Boolean, syncTime: Boolean, onResult: (Boolean, String) -> Unit) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onRefreshScan: () -> Unit = {},
    onSuccessFinish: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    // 0 = CÓ DÂY (LAN / PoE), 1 = KHÔNG DÂY (Wi-Fi / Imou)
    var parentTab by remember { mutableIntStateOf(if (unactivatedDevices.isNotEmpty()) 0 else 1) }

    // ================= STATE CHO CẢ 2 CHẾ ĐỘ =================
    var adminPassword by remember { mutableStateOf(defaultCameraPassword.ifEmpty { "Admin@123" }) }
    var adminPasswordConfirm by remember { mutableStateOf(defaultCameraPassword.ifEmpty { "Admin@123" }) }
    var adminPasswordVisible by remember { mutableStateOf(false) }
    var recoveryEmail by remember { mutableStateOf(defaultEmail) }

    // ================= STATE CHO CHẾ ĐỘ CÓ DÂY (LAN) =================
    var selectedWiredDevice by remember { mutableStateOf(unactivatedDevices.firstOrNull()) }
    var isManualWiredTarget by remember { mutableStateOf(unactivatedDevices.isEmpty()) }
    var manualIp by remember { mutableStateOf("192.168.1.108") }
    var manualMac by remember { mutableStateOf("") }
    var shouldChangeIp by remember { mutableStateOf(true) }
    var targetNewIp by remember { mutableStateOf(suggestedStartIp.ifEmpty { "192.168.1.201" }) }
    var isDhcp by remember { mutableStateOf(false) }
    var syncTime by remember { mutableStateOf(true) }
    var wiredStatusMsg by remember { mutableStateOf<String?>(null) }
    var isWiredActivating by remember { mutableStateOf(false) }

    // ================= STATE CHO CHẾ ĐỘ KHÔNG DÂY (WI-FI) =================
    // 0 = Bluetooth BLE, 1 = SmartConfig, 2 = SoftAP (DAP-...)
    var wirelessSubTab by remember { mutableIntStateOf(0) }
    var wifiSsid by remember { mutableStateOf(currentWifiSsid.ifEmpty { "Wi-Fi 2.4GHz" }) }
    var wifiPassword by remember { mutableStateOf("") }
    var wifiPasswordVisible by remember { mutableStateOf(false) }

    // BLE states
    val isBleScanning by BleCameraManager.isScanning.collectAsState()
    val bleCameras by BleCameraManager.discoveredCameras.collectAsState()
    val bleStatusMsg by BleCameraManager.provisionStatus.collectAsState()
    var selectedBleCam by remember { mutableStateOf<BleCameraDevice?>(null) }
    var isBleProvisioning by remember { mutableStateOf(false) }
    var bleResultMsg by remember { mutableStateOf<String?>(null) }

    // SmartConfig states
    val isBroadcasting by SmartConfigHelper.isBroadcasting.collectAsState()
    val countdownSec by SmartConfigHelper.countdownSec.collectAsState()

    // SoftAP states
    var apCameraIp by remember { mutableStateOf("192.168.1.1") }
    var apStatusMsg by remember { mutableStateOf<String?>(null) }
    var isApProvisioning by remember { mutableStateOf(false) }

    var hasBlePermission by remember {
        mutableStateOf(BleCameraManager.hasPermissions(context))
    }
    var isBtEnabled by remember {
        mutableStateOf(BleCameraManager.isBluetoothEnabled())
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val granted = BleCameraManager.hasPermissions(context)
        hasBlePermission = granted
        if (granted && parentTab == 1 && wirelessSubTab == 0) {
            BleCameraManager.startScan(context)
        }
    }

    val enableBtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        isBtEnabled = BleCameraManager.isBluetoothEnabled()
        if (isBtEnabled && hasBlePermission && parentTab == 1 && wirelessSubTab == 0) {
            BleCameraManager.startScan(context)
        }
    }

    // Tự động kiểm tra quyền và quét BLE nếu đang ở tab Không dây / BLE
    LaunchedEffect(parentTab, wirelessSubTab) {
        if (parentTab == 1 && wirelessSubTab == 0) {
            hasBlePermission = BleCameraManager.hasPermissions(context)
            isBtEnabled = BleCameraManager.isBluetoothEnabled()
            if (!hasBlePermission) {
                blePermissionLauncher.launch(BleCameraManager.getRequiredPermissions())
            } else if (isBtEnabled) {
                BleCameraManager.startScan(context)
            }
        }
    }

    // Dừng quét BLE / SmartConfig khi hộp thoại bị gỡ khỏi màn hình (đổi tab đã tự dừng trong onClick)
    DisposableEffect(Unit) {
        onDispose {
            BleCameraManager.stopScan()
            SmartConfigHelper.stopSmartConfig()
        }
    }

    AlertDialog(
        onDismissRequest = {
            BleCameraManager.stopScan()
            SmartConfigHelper.stopSmartConfig()
            onDismiss()
        },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (parentTab == 0) Icons.Default.Cable else Icons.Default.SettingsInputAntenna,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Khởi tạo & Kích hoạt Thiết bị",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (parentTab == 0) "Chế độ Có dây (Mạng LAN / PoE Switch)" else "Chế độ Không dây (Wi-Fi / Imou / Dahua)",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = {
                        BleCameraManager.stopScan()
                        SmartConfigHelper.stopSmartConfig()
                        onDismiss()
                    },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Đóng", modifier = Modifier.size(18.dp))
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ================= PARENT TAB SELECTOR (CÓ DÂY vs KHÔNG DÂY) =================
                TabRow(
                    selectedTabIndex = parentTab,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.small)
                ) {
                    Tab(
                        selected = parentTab == 0,
                        onClick = {
                            parentTab = 0
                            BleCameraManager.stopScan()
                            SmartConfigHelper.stopSmartConfig()
                        },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Cable, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "🔌 Có dây (LAN)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (parentTab == 0) FontWeight.Bold else FontWeight.Normal
                                )
                                if (unactivatedDevices.isNotEmpty()) {
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Surface(
                                        color = colorScheme.error,
                                        shape = CircleShape,
                                        modifier = Modifier.size(16.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "${unactivatedDevices.size}",
                                                color = Color.White,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    )
                    Tab(
                        selected = parentTab == 1,
                        onClick = {
                            // Quyền & quét BLE được xử lý trong LaunchedEffect(parentTab, wirelessSubTab)
                            parentTab = 1
                        },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "📡 Không dây (Wi-Fi)",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (parentTab == 1) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    )
                }

                // ================= TAB 0: CHẾ ĐỘ CÓ DÂY (LAN / POE SWITCH) =================
                if (parentTab == 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Banner hướng dẫn
                        Surface(
                            shape = shapes.small,
                            color = colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            border = BorderStroke(0.8.dp, colorScheme.secondary.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = colorScheme.secondary, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Kích hoạt thiết bị cắm dây mạng LAN/PoE chưa đặt mật khẩu (mặc định 192.168.1.108 với Dahua/IMOU hoặc 192.168.1.64 với Hikvision).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        // Danh sách thiết bị chưa kích hoạt phát hiện trong mạng
                        if (unactivatedDevices.isNotEmpty()) {
                            Text(
                                text = "Thiết bị chưa kích hoạt trong mạng (${unactivatedDevices.size}):",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurfaceVariant
                            )

                            unactivatedDevices.forEach { dev ->
                                val isSelected = !isManualWiredTarget && selectedWiredDevice?.id == dev.id
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedWiredDevice = dev
                                            isManualWiredTarget = false
                                        },
                                    shape = shapes.small,
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isSelected) colorScheme.primaryContainer.copy(alpha = 0.55f) else colorScheme.surfaceContainer
                                    ),
                                    border = BorderStroke(
                                        width = if (isSelected) 1.2.dp else 0.8.dp,
                                        color = if (isSelected) colorScheme.primary else colorScheme.outlineVariant
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                            Surface(
                                                shape = shapes.extraSmall,
                                                color = dev.brand.badgeColor
                                            ) {
                                                Text(
                                                    text = dev.brand.displayName.uppercase(),
                                                    color = Color.White,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Column {
                                                Text(
                                                    text = dev.model.ifBlank { "Thiết bị ${dev.brand.displayName}" },
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = "IP: ${dev.ipv4Address} • MAC: ${dev.macAddress}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }

                                        RadioButton(
                                            selected = isSelected,
                                            onClick = {
                                                selectedWiredDevice = dev
                                                isManualWiredTarget = false
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            // Không có thiết bị trong danh sách
                            Surface(
                                shape = shapes.small,
                                color = WarningAmber.copy(alpha = 0.1f),
                                border = BorderStroke(0.8.dp, WarningAmber.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "Chưa phát hiện thiết bị chưa active nào trong mạng LAN.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilledTonalButton(
                                            onClick = { onRefreshScan() },
                                            modifier = Modifier.height(30.dp),
                                            shape = shapes.small,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Quét lại mạng", style = MaterialTheme.typography.labelSmall)
                                        }
                                        OutlinedButton(
                                            onClick = { isManualWiredTarget = true },
                                            modifier = Modifier.height(30.dp),
                                            shape = shapes.small,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                        ) {
                                            Text("Nhập IP thủ công", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }

                        // Nhập IP thủ công nếu chọn
                        if (isManualWiredTarget) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = shapes.small,
                                colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
                                border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Nhập thông tin camera cần kích hoạt trực tiếp:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = manualIp,
                                            onValueChange = { manualIp = it },
                                            label = { Text("IP Thiết bị (ví dụ 192.168.1.108)", style = MaterialTheme.typography.labelSmall) },
                                            singleLine = true,
                                            shape = shapes.small,
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = manualMac,
                                            onValueChange = { manualMac = it },
                                            label = { Text("Địa chỉ MAC (nếu có)", style = MaterialTheme.typography.labelSmall) },
                                            singleLine = true,
                                            shape = shapes.small,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        // KHỐI THIẾT LẬP MẬT KHẨU QUẢN TRỊ MỚI
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
                            border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Thiết lập mật khẩu quản trị (Admin Password):",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.primary
                                )

                                OutlinedTextField(
                                    value = adminPassword,
                                    onValueChange = { adminPassword = it },
                                    label = { Text("Mật khẩu mới (Tối thiểu 8 ký tự, gồm chữ & số)", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    visualTransformation = if (!adminPasswordVisible) PasswordVisualTransformation() else VisualTransformation.None,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        IconButton(onClick = { adminPasswordVisible = !adminPasswordVisible }) {
                                            Icon(
                                                imageVector = if (adminPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = adminPasswordConfirm,
                                    onValueChange = { adminPasswordConfirm = it },
                                    label = { Text("Xác nhận mật khẩu", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    visualTransformation = if (!adminPasswordVisible) PasswordVisualTransformation() else VisualTransformation.None,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                OutlinedTextField(
                                    value = recoveryEmail,
                                    onValueChange = { recoveryEmail = it },
                                    label = { Text("Email khôi phục mật khẩu (Khuyên dùng)", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        // KHỐI TÙY CHỌN MẠNG
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
                            border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Tùy chọn cấu hình mạng & thời gian:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Đổi IP sang dải mạng mới", style = MaterialTheme.typography.bodySmall)
                                    Switch(
                                        checked = shouldChangeIp,
                                        onCheckedChange = { shouldChangeIp = it },
                                        modifier = Modifier.height(24.dp)
                                    )
                                }

                                if (shouldChangeIp) {
                                    OutlinedTextField(
                                        value = targetNewIp,
                                        onValueChange = { targetNewIp = it },
                                        label = { Text("IP mới của thiết bị", style = MaterialTheme.typography.labelSmall) },
                                        singleLine = true,
                                        shape = shapes.small,
                                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Tự động nhận IP từ Router (DHCP)", style = MaterialTheme.typography.bodySmall)
                                    Checkbox(
                                        checked = isDhcp,
                                        onCheckedChange = { isDhcp = it }
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Đồng bộ giờ điện thoại vào thiết bị", style = MaterialTheme.typography.bodySmall)
                                    Checkbox(
                                        checked = syncTime,
                                        onCheckedChange = { syncTime = it }
                                    )
                                }
                            }
                        }

                        // NÚT KÍCH HOẠT CÓ DÂY
                        Button(
                            onClick = {
                                if (adminPassword.length < 8) {
                                    Toast.makeText(context, "Mật khẩu phải từ 8 ký tự trở lên", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }
                                if (adminPassword != adminPasswordConfirm) {
                                    Toast.makeText(context, "Mật khẩu xác nhận không khớp!", Toast.LENGTH_SHORT).show()
                                    return@Button
                                }

                                val targetDev = if (!isManualWiredTarget && selectedWiredDevice != null) {
                                    selectedWiredDevice!!
                                } else {
                                    CameraDevice(
                                        id = manualMac.ifBlank { manualIp },
                                        brand = DeviceBrand.DAHUA,
                                        category = DeviceCategory.CAMERA,
                                        model = "Dahua / IMOU Camera",
                                        macAddress = manualMac,
                                        ipv4Address = manualIp,
                                        isActivated = false
                                    )
                                }

                                isWiredActivating = true
                                wiredStatusMsg = "Đang gửi lệnh kích hoạt NetSDK / SADP..."
                                onActivateWired(targetDev, adminPassword, recoveryEmail, shouldChangeIp, targetNewIp, isDhcp, syncTime) { ok, msg ->
                                    isWiredActivating = false
                                    wiredStatusMsg = (if (ok) "✅ " else "⚠️ ") + msg
                                }
                            },
                            enabled = !isWiredActivating && adminPassword.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                            shape = shapes.small
                        ) {
                            if (isWiredActivating) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                            }
                            Text("Kích hoạt thiết bị qua NetSDK / SADP", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }

                        wiredStatusMsg?.let { msg ->
                            Surface(
                                shape = shapes.small,
                                color = colorScheme.primaryContainer.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    }
                }

                // ================= TAB 1: CHẾ ĐỘ KHÔNG DÂY (WI-FI / IMOU) =================
                if (parentTab == 1) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {

                        // THÔNG TIN WI-FI 2.4GHz ĐÍCH (Dùng chung cho cả 3 chế độ không dây)
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = shapes.medium,
                            colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
                            border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = "Thông tin Wi-Fi nhà khách hàng (chỉ hỗ trợ 2.4GHz):",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.primary
                                )
                                OutlinedTextField(
                                    value = wifiSsid,
                                    onValueChange = { wifiSsid = it },
                                    label = { Text("Tên Wi-Fi (SSID)", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = wifiPassword,
                                    onValueChange = { wifiPassword = it },
                                    label = { Text("Mật khẩu Wi-Fi", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    trailingIcon = {
                                        IconButton(onClick = { wifiPasswordVisible = !wifiPasswordVisible }) {
                                            Icon(
                                                imageVector = if (wifiPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    visualTransformation = if (!wifiPasswordVisible) PasswordVisualTransformation() else VisualTransformation.None,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        // SUB-TAB ROW: 3 PHƯƠNG THỨC KẾT NỐI KHÔNG DÂY
                        TabRow(
                            selectedTabIndex = wirelessSubTab,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shapes.small)
                        ) {
                            Tab(
                                selected = wirelessSubTab == 0,
                                onClick = {
                                    // Quyền & quét BLE được xử lý trong LaunchedEffect(parentTab, wirelessSubTab)
                                    wirelessSubTab = 0
                                    SmartConfigHelper.stopSmartConfig()
                                },
                                text = { Text("Bluetooth BLE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                            )
                            Tab(
                                selected = wirelessSubTab == 1,
                                onClick = {
                                    wirelessSubTab = 1
                                    BleCameraManager.stopScan()
                                },
                                text = { Text("SmartConfig", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                            )
                            Tab(
                                selected = wirelessSubTab == 2,
                                onClick = {
                                    wirelessSubTab = 2
                                    BleCameraManager.stopScan()
                                    SmartConfigHelper.stopSmartConfig()
                                },
                                text = { Text("SoftAP (DAP-...)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) }
                            )
                        }

                        // SUB-TAB 0: BLUETOOTH BLE
                        if (wirelessSubTab == 0) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (isBleScanning) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = "Camera phát sóng Bluetooth (${bleCameras.size}):",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            hasBlePermission = BleCameraManager.hasPermissions(context)
                                            isBtEnabled = BleCameraManager.isBluetoothEnabled()
                                            if (!hasBlePermission) {
                                                blePermissionLauncher.launch(BleCameraManager.getRequiredPermissions())
                                            } else if (!isBtEnabled) {
                                                try {
                                                    enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                                } catch (_: Exception) {}
                                            } else {
                                                BleCameraManager.startScan(context)
                                            }
                                        },
                                        enabled = !isBleScanning
                                    ) {
                                        Text("Quét lại", style = MaterialTheme.typography.labelSmall)
                                    }
                                }

                                if (!hasBlePermission) {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(
                                            containerColor = colorScheme.errorContainer.copy(alpha = 0.4f)
                                        ),
                                        border = BorderStroke(1.dp, colorScheme.error.copy(alpha = 0.5f)),
                                        shape = shapes.small
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Security, contentDescription = null, tint = colorScheme.error, modifier = Modifier.size(20.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    "Cần cấp quyền Thiết bị lân cận (Bluetooth)",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colorScheme.error
                                                )
                                            }
                                            Text(
                                                "Android yêu cầu cấp quyền 'Thiết bị lân cận' để tìm kiếm và truyền thông tin Wi-Fi tới camera.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(
                                                    onClick = {
                                                        blePermissionLauncher.launch(BleCameraManager.getRequiredPermissions())
                                                    },
                                                    shape = shapes.small,
                                                    colors = ButtonDefaults.buttonColors(containerColor = colorScheme.error)
                                                ) {
                                                    Text("Cấp quyền ngay", style = MaterialTheme.typography.labelSmall)
                                                }
                                                OutlinedButton(
                                                    onClick = {
                                                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                            data = Uri.fromParts("package", context.packageName, null)
                                                        }
                                                        context.startActivity(intent)
                                                    },
                                                    shape = shapes.small
                                                ) {
                                                    Text("Cài đặt máy", style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                } else if (!isBtEnabled) {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = CardDefaults.cardColors(
                                            containerColor = colorScheme.tertiaryContainer.copy(alpha = 0.4f)
                                        ),
                                        border = BorderStroke(1.dp, colorScheme.tertiary.copy(alpha = 0.5f)),
                                        shape = shapes.small
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.BluetoothDisabled, contentDescription = null, tint = colorScheme.tertiary, modifier = Modifier.size(20.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    "Bluetooth đang tắt",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = colorScheme.onTertiaryContainer
                                                )
                                            }
                                            Text(
                                                "Vui lòng bật Bluetooth để điện thoại có thể quét tìm camera ở gần bạn.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                            Button(
                                                onClick = {
                                                    try {
                                                        enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                                    } catch (_: Exception) {}
                                                },
                                                shape = shapes.small
                                            ) {
                                                Text("Bật Bluetooth", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                } else if (bleCameras.isEmpty()) {
                                    Surface(
                                        shape = shapes.small,
                                        color = colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Icon(Icons.Default.BluetoothSearching, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(28.dp))
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = bleStatusMsg ?: "Đang dò tìm camera Bluetooth...",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = "💡 Lưu ý: Hãy cắm nguồn camera và đứng cách 1-3m. Model hỗ trợ: Imou Cruiser 2, Ranger RC, Rex 2D, Dahua Hero...",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(top = 4.dp)
                                            )
                                        }
                                    }
                                } else {
                                    bleCameras.forEach { cam ->
                                        val isSelected = selectedBleCam?.address == cam.address
                                        Card(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { selectedBleCam = cam },
                                            shape = shapes.small,
                                            colors = CardDefaults.cardColors(
                                                containerColor = if (isSelected) colorScheme.primaryContainer.copy(alpha = 0.5f) else colorScheme.surfaceContainer
                                            ),
                                            border = BorderStroke(
                                                width = if (isSelected) 1.2.dp else 0.8.dp,
                                                color = if (isSelected) colorScheme.primary else colorScheme.outlineVariant
                                            )
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                    Icon(Icons.Default.Videocam, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(18.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Column {
                                                        Text(cam.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                                                        Text("MAC: ${cam.address} • Sóng: ${cam.rssi} dBm", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                                    }
                                                }
                                                RadioButton(selected = isSelected, onClick = { selectedBleCam = cam })
                                            }
                                        }
                                    }

                                    if (selectedBleCam != null) {
                                        Button(
                                            onClick = {
                                                isBleProvisioning = true
                                                bleResultMsg = null
                                                BleCameraManager.provisionWifi(
                                                    context = context,
                                                    cam = selectedBleCam!!,
                                                    ssid = wifiSsid,
                                                    wifiPass = wifiPassword,
                                                    adminPass = adminPassword,
                                                    onProgress = { bleResultMsg = it },
                                                    onComplete = { success, msg ->
                                                        isBleProvisioning = false
                                                        bleResultMsg = msg
                                                        if (success) onSuccessFinish()
                                                    }
                                                )
                                            },
                                            enabled = !isBleProvisioning && wifiSsid.isNotBlank(),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(44.dp),
                                            shape = shapes.small
                                        ) {
                                            if (isBleProvisioning) {
                                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                                Spacer(modifier = Modifier.width(8.dp))
                                            } else {
                                                Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                            }
                                            Text("Kết nối Bluetooth & Cài đặt Wi-Fi", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    bleResultMsg?.let { msg ->
                                        Surface(
                                            shape = shapes.small,
                                            color = colorScheme.primaryContainer.copy(alpha = 0.5f),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(text = msg, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = colorScheme.primary, modifier = Modifier.padding(8.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // SUB-TAB 1: SMARTCONFIG (PHÁT SÓNG 2.4GHz)
                        if (wirelessSubTab == 1) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    shape = shapes.small,
                                    color = colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                    border = BorderStroke(0.8.dp, colorScheme.secondary.copy(alpha = 0.3f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = "Hướng dẫn SmartConfig (Lõi Native Dahua):",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colorScheme.secondary
                                        )
                                        Text(
                                            text = "1. Bấm giữ nút Reset trên camera đến khi kêu tiếng bíp (đèn nháy xanh lá).\n2. Điền chính xác mật khẩu Wi-Fi 2.4GHz ở trên.\n3. Bấm nút phát sóng bên dưới. Điện thoại sẽ phát gói tin cấu hình Dahua SmartConfig trong 60 giây để camera tự nhận Wi-Fi.",
                                            style = MaterialTheme.typography.bodySmall,
                                            lineHeight = 15.sp,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }

                                if (isBroadcasting) {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = shapes.small,
                                        colors = CardDefaults.cardColors(containerColor = SuccessGreen.copy(alpha = 0.12f))
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp, color = SuccessGreen)
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = "Đang phát sóng SmartConfig: còn $countdownSec giây...",
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = SuccessGreen
                                            )
                                            Text(
                                                text = "Hãy để điện thoại gần camera. Camera sẽ kêu bíp khi nhận được Wi-Fi.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = { SmartConfigHelper.stopSmartConfig() },
                                        colors = ButtonDefaults.buttonColors(containerColor = colorScheme.error),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp),
                                        shape = shapes.small
                                    ) {
                                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Dừng phát sóng")
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            SmartConfigHelper.startSmartConfig(
                                                ssid = wifiSsid,
                                                password = wifiPassword,
                                                scope = coroutineScope,
                                                onComplete = { onSuccessFinish() }
                                            )
                                        },
                                        enabled = wifiSsid.isNotBlank() && wifiPassword.isNotBlank(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(44.dp),
                                        shape = shapes.small
                                    ) {
                                        Icon(Icons.Default.WifiTethering, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Bắt đầu phát sóng SmartConfig (60s)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // SUB-TAB 2: SOFTAP (ĐIỂM PHÁT SÓNG DAP-...)
                        if (wirelessSubTab == 2) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(
                                    shape = shapes.small,
                                    color = colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                                    border = BorderStroke(0.8.dp, colorScheme.tertiary.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "Hướng dẫn kết nối qua Điểm phát sóng SoftAP:",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colorScheme.tertiary
                                        )
                                        Text(
                                            text = "1. Bấm nút Reset 2 lần trên camera (đèn nháy xanh lá chậm) để camera phát ra Wi-Fi tên 'DAP-XXXXXXXXX' hoặc 'Camera-...'.\n2. Mở Cài đặt Wi-Fi điện thoại, kết nối vào Wi-Fi của camera (Mật khẩu là Safety Code in dưới đáy camera).\n3. Quay lại ứng dụng này và bấm nút 'Gửi Wi-Fi & Kích hoạt qua NetSDK'.",
                                            style = MaterialTheme.typography.bodySmall,
                                            lineHeight = 15.sp,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = {
                                            try {
                                                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                                            } catch (_: Exception) {}
                                        },
                                        modifier = Modifier.weight(1f).height(36.dp),
                                        shape = shapes.small,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Mở Cài đặt Wi-Fi", style = MaterialTheme.typography.labelSmall)
                                    }

                                    OutlinedTextField(
                                        value = apCameraIp,
                                        onValueChange = { apCameraIp = it },
                                        label = { Text("IP Camera (SoftAP)", style = MaterialTheme.typography.labelSmall) },
                                        singleLine = true,
                                        shape = shapes.small,
                                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
                                        modifier = Modifier.weight(1.1f)
                                    )
                                }

                                Button(
                                    onClick = {
                                        if (wifiSsid.isBlank() || wifiPassword.isBlank()) {
                                            Toast.makeText(context, "Vui lòng nhập tên và mật khẩu Wi-Fi nhà ở trên!", Toast.LENGTH_SHORT).show()
                                            return@Button
                                        }

                                        isApProvisioning = true
                                        apStatusMsg = "Đang gửi cấu hình Wi-Fi xuống Camera qua NetSDK..."

                                        coroutineScope.launch {
                                            // 1. Kích hoạt tài khoản TRƯỚC (khi đã gửi Wi-Fi, camera sẽ rời điểm phát SoftAP)
                                            if (adminPassword.isNotBlank()) {
                                                apStatusMsg = "Đang kích hoạt tài khoản admin qua NetSDK..."
                                                val initRes = DahuaNetSdkManager.initDeviceAccount(
                                                    mac = "",
                                                    targetIp = apCameraIp.trim(),
                                                    password = adminPassword.trim(),
                                                    email = recoveryEmail.trim()
                                                )
                                                val alreadyActive = initRes.exceptionOrNull()?.message?.contains("đã được kích hoạt") == true
                                                if (initRes.isFailure && !alreadyActive) {
                                                    isApProvisioning = false
                                                    apStatusMsg = "⚠️ Kích hoạt tài khoản thất bại: " + (initRes.exceptionOrNull()?.message ?: "Lỗi không xác định")
                                                    return@launch
                                                }
                                            }

                                            // 2. Gửi cấu hình Wi-Fi qua NetSDK (không trim mật khẩu Wi-Fi: khoảng trắng là ký tự hợp lệ)
                                            apStatusMsg = "Đang gửi cấu hình Wi-Fi xuống Camera qua NetSDK..."
                                            val wifiRes = DahuaNetSdkManager.setDeviceWifi(
                                                ip = apCameraIp.trim(),
                                                ssid = wifiSsid.trim(),
                                                password = wifiPassword
                                            )

                                            isApProvisioning = false
                                            if (wifiRes.isSuccess) {
                                                apStatusMsg = "✅ Đã gửi thông tin Wi-Fi thành công! Camera đang khởi động lại và kết nối vào Wi-Fi nhà."
                                                Toast.makeText(context, "Cài đặt Wi-Fi thành công! Camera đang kết nối.", Toast.LENGTH_LONG).show()
                                                onSuccessFinish()
                                            } else {
                                                apStatusMsg = "⚠️ " + (wifiRes.exceptionOrNull()?.message ?: "Lỗi gửi cấu hình. Hãy chắc chắn điện thoại đã kết nối vào Wi-Fi DAP-...")
                                            }
                                        }
                                    },
                                    enabled = !isApProvisioning && wifiSsid.isNotBlank() && wifiPassword.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp),
                                    shape = shapes.small
                                ) {
                                    if (isApProvisioning) {
                                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(8.dp))
                                    } else {
                                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text("Gửi Wi-Fi & Kích hoạt qua NetSDK", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                }

                                apStatusMsg?.let { msg ->
                                    Surface(
                                        shape = shapes.small,
                                        color = colorScheme.primaryContainer.copy(alpha = 0.5f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(text = msg, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = colorScheme.primary, modifier = Modifier.padding(8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    BleCameraManager.stopScan()
                    SmartConfigHelper.stopSmartConfig()
                    onDismiss()
                }
            ) {
                Text("Đóng")
            }
        }
    )
}
