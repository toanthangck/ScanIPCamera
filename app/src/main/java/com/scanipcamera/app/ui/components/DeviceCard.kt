package com.scanipcamera.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.DeviceCategory
import com.scanipcamera.app.data.network.NetworkUtils
import com.scanipcamera.app.data.scanner.PortScannerUtils
import com.scanipcamera.app.ui.theme.SuccessGreen
import com.scanipcamera.app.ui.theme.WarningAmber

/**
 * Thẻ hiển thị thiết bị siêu tinh gọn theo chuẩn Now in Android (NiA) Material 3.
 * Tối ưu hóa khoảng cách hiển thị từ trên xuống dưới, bố trí các cổng kết nối (Web, SDK, RTSP)
 * và địa chỉ MAC/Serial liền kề với các nút thao tác mà không chiếm diện tích thừa.
 */
@Composable
fun DeviceCard(
    device: CameraDevice,
    itemIndex: Int = 0,
    phoneIp: String = "",
    phoneMask: String = "255.255.255.0",
    isIpConflict: Boolean = false,
    onLiveViewClick: () -> Unit,
    onConfigureClick: () -> Unit,
    onPlaybackClick: (() -> Unit)? = null,
    onSettingsClick: () -> Unit,
    onActivateClick: () -> Unit,
    onDiagnosticClick: () -> Unit,
    onWanPortClick: () -> Unit,
    onRebootClick: () -> Unit,
    onTimeSyncClick: () -> Unit,
    onDdnsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val isSameSubnet = remember(device.ipv4Address, phoneIp, phoneMask) {
        if (phoneIp.isBlank()) true else NetworkUtils.isSameSubnet(device.ipv4Address, phoneIp, phoneMask)
    }

    // Nhận diện Đầu ghi hình (NVR / DVR / XVR)
    val isRecorder = remember(device) {
        device.category == DeviceCategory.NVR ||
        device.category == DeviceCategory.DVR ||
        device.channelCount > 1 ||
        device.model.contains("NVR", ignoreCase = true) ||
        device.model.contains("DVR", ignoreCase = true) ||
        device.model.contains("XVR", ignoreCase = true) ||
        device.model.startsWith("DS-7", ignoreCase = true) ||
        device.model.startsWith("DS-8", ignoreCase = true) ||
        device.model.startsWith("TC-R", ignoreCase = true)
    }

    val activeHttpPort = when {
        device.httpPort !in PortScannerUtils.NON_WEB_PORTS && device.httpPort > 0 -> device.httpPort
        device.verifiedOpenPorts.contains(80) -> 80
        device.verifiedOpenPorts.contains(443) -> 443
        else -> 80
    }
    var isExpanded by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    val containerColor = when {
        isIpConflict -> colorScheme.errorContainer.copy(alpha = 0.25f)
        !device.isActivated -> colorScheme.surfaceVariant.copy(alpha = 0.55f) // Màu xám chờ kích hoạt
        isRecorder -> colorScheme.tertiaryContainer.copy(alpha = 0.16f)
        isExpanded -> colorScheme.surfaceVariant.copy(alpha = 0.40f)
        else -> colorScheme.surface
    }

    val borderColor = when {
        isIpConflict -> colorScheme.error
        !device.isActivated -> WarningAmber.copy(alpha = 0.85f) // Viền vàng cam nổi bật
        !isSameSubnet -> WarningAmber.copy(alpha = 0.75f)
        isRecorder -> colorScheme.tertiary.copy(alpha = 0.55f)
        isExpanded -> colorScheme.primary.copy(alpha = 0.45f)
        else -> colorScheme.outlineVariant.copy(alpha = 0.55f)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { isExpanded = !isExpanded },
        shape = shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isRecorder) 1.dp else 0.dp),
        border = BorderStroke(width = if (isRecorder || isIpConflict) 1.dp else 0.7.dp, color = borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            // ================= HÀNG HEADER CHÍNH (GỌN GÀNG, PHÂN CẤP RÕ RÀNG) =================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Số thứ tự (Monospace nhỏ gọn)
                if (itemIndex > 0) {
                    Text(
                        text = String.format("%02d", itemIndex),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (isRecorder) colorScheme.tertiary else colorScheme.primary,
                        modifier = Modifier.padding(end = 5.dp)
                    )
                }

                // 2. Huy hiệu Hãng (NiA Topic Tag)
                Surface(
                    shape = shapes.extraSmall,
                    color = device.brand.badgeColor
                ) {
                    Text(
                        text = device.brand.displayName.uppercase(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                // 3. Phân biệt NVR vs Camera thông thường
                if (isRecorder) {
                    Surface(
                        shape = shapes.extraSmall,
                        color = colorScheme.tertiary
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Dvr,
                                contentDescription = null,
                                tint = colorScheme.onTertiary,
                                modifier = Modifier.size(10.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = if (device.category == DeviceCategory.DVR) "DVR" else "NVR",
                                color = colorScheme.onTertiary,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Text(
                        text = device.model.ifEmpty { "Đầu ghi ${device.brand.displayName}" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = null,
                        tint = colorScheme.secondary,
                        modifier = Modifier
                            .size(13.dp)
                            .padding(end = 2.dp)
                    )

                    Text(
                        text = device.model.ifEmpty { "Camera IP ${device.brand.displayName}" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 4. Số kênh đầu ghi
                if (device.channelCount > 0) {
                    Surface(
                        color = colorScheme.tertiaryContainer,
                        shape = shapes.extraSmall,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "${device.channelCount} CH",
                            color = colorScheme.onTertiaryContainer,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                        )
                    }
                }

                // 5. Cảnh báo lệch Subnet
                if (!isSameSubnet && phoneIp.isNotBlank()) {
                    Surface(
                        color = WarningAmber.copy(alpha = 0.2f),
                        shape = shapes.extraSmall,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "Khác lớp ⚠️",
                            color = WarningAmber,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // 6. Trùng IP
                if (isIpConflict) {
                    Surface(
                        color = colorScheme.error,
                        shape = shapes.extraSmall,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "TRÙNG IP!",
                            color = colorScheme.onError,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // 7. Huy hiệu Chờ kích hoạt (Rõ ràng, đẹp mắt)
                if (!device.isActivated) {
                    Surface(
                        onClick = onActivateClick,
                        color = WarningAmber,
                        shape = shapes.extraSmall,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockReset,
                                contentDescription = null,
                                tint = Color.Black,
                                modifier = Modifier.size(9.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = "CHỜ KÍCH HOẠT",
                                color = Color.Black,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 7.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }

                // 8. ĐỊA CHỈ IP CAMERA (BẤM VÀO ĐỂ MỞ RỘNG / THU GỌN THẺ)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(shapes.small)
                        .background(if (isExpanded) colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent)
                        .padding(horizontal = 4.dp, vertical = 1.5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(if (isSameSubnet) SuccessGreen else WarningAmber)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = if (activeHttpPort != 80 && activeHttpPort != 443) "${device.ipv4Address}:$activeHttpPort" else device.ipv4Address,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isExpanded) colorScheme.primary else colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(1.dp))
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = "Mở rộng",
                        tint = colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // ================= KHU VỰC CHI TIẾT MỞ RỘNG (GỌN GÀNG, LIỀN KỀ, TIẾT KIỆM KHÔNG GIAN) =================
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 1.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HorizontalDivider(
                        color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                        thickness = 0.6.dp
                    )

                    // DÒNG 1: CÁC CỔNG DỊCH VỤ (Web, SDK, RTSP)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Web Port
                        Surface(
                            onClick = {
                                val scheme = if (activeHttpPort == 443 || activeHttpPort == 8443) "https" else "http"
                                val url = "$scheme://${device.ipv4Address}:$activeHttpPort"
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }.onFailure {
                                    Toast.makeText(context, "Không mở được trình duyệt", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = shapes.extraSmall,
                            color = colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            border = BorderStroke(0.6.dp, colorScheme.secondary.copy(alpha = 0.3f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Language,
                                    contentDescription = null,
                                    tint = colorScheme.secondary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Web:$activeHttpPort",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    color = colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        // SDK Port
                        val sdkVal = when {
                            device.sdkPort > 0 -> device.sdkPort
                            device.verifiedOpenPorts.contains(8000) -> 8000
                            device.verifiedOpenPorts.contains(37777) -> 37777
                            device.verifiedOpenPorts.contains(34567) -> 34567
                            device.brand == DeviceBrand.HIKVISION || device.brand == DeviceBrand.EZVIZ -> 8000
                            device.brand == DeviceBrand.DAHUA || device.brand == DeviceBrand.KBVISION || device.brand == DeviceBrand.IMOU -> 37777
                            device.brand == DeviceBrand.XIONGMAI -> 34567
                            else -> 0
                        }
                        if (sdkVal > 0) {
                            Surface(
                                onClick = onDiagnosticClick,
                                shape = shapes.extraSmall,
                                color = colorScheme.primaryContainer.copy(alpha = 0.5f),
                                border = BorderStroke(0.6.dp, colorScheme.primary.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeveloperBoard,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = "SDK:$sdkVal",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                        color = colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }

                        // RTSP Port
                        val rtspVal = if (device.rtspPort > 0) device.rtspPort else 554
                        Surface(
                            shape = shapes.extraSmall,
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.6.dp, colorScheme.outlineVariant.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "RTSP:$rtspVal",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 8.5.sp,
                                color = colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                        }
                    }

                    // DÒNG 2: THÔNG TIN PHẦN CỨNG (ĐỊA CHỈ MAC VÀ SỐ SERIAL S/N)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Bên trái: Địa chỉ MAC
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable {
                                if (device.macAddress.isNotBlank()) {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("MAC Address", device.macAddress))
                                    Toast.makeText(context, "Đã sao chép MAC: ${device.macAddress}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = null,
                                tint = colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "MAC: ${device.macAddress.ifEmpty { "Chưa rõ" }}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = colorScheme.onSurfaceVariant
                            )
                        }

                        // Bên phải: Số Serial (S/N)
                        if (device.serialNumber.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("Serial Number", device.serialNumber))
                                    Toast.makeText(context, "Đã sao chép S/N: ${device.serialNumber}", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tag,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = "S/N: ${device.serialNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 9.sp,
                                    color = colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // DÒNG 2: THANH NÚT THAO TÁC RỘNG RÃI, THẤP GỌN (HEIGHT 28DP)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 1.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Nút 1: Nếu chưa kích hoạt thì ưu tiên nút Kích hoạt, nếu đã kích hoạt thì Xem trực tiếp
                        if (!device.isActivated) {
                            Button(
                                onClick = onActivateClick,
                                shape = shapes.small,
                                colors = ButtonDefaults.buttonColors(containerColor = WarningAmber, contentColor = Color.Black),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(28.dp)
                            ) {
                                Icon(Icons.Default.LockReset, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Kích hoạt thiết bị",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.5.sp
                                )
                            }
                        } else {
                            Button(
                                onClick = onLiveViewClick,
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1.3f)
                                    .height(28.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Xem trực tiếp",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.5.sp
                            )
                        }
                    }

                        // Nút 2: Đổi IP (FilledTonalButton M3)
                        FilledTonalButton(
                            onClick = onConfigureClick,
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                        ) {
                            Icon(Icons.Default.SettingsEthernet, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = if (!isSameSubnet) "Đổi cùng lớp" else "Đổi IP",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp
                            )
                        }

                        // Nút 3: Xem lại (Dành cho Đầu ghi hoặc Dahua)
                        if (onPlaybackClick != null && (device.brand == DeviceBrand.DAHUA || isRecorder)) {
                            FilledTonalButton(
                                onClick = onPlaybackClick,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colorScheme.tertiaryContainer,
                                    contentColor = colorScheme.onTertiaryContainer
                                ),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = "Xem lại",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        // Nút 4: Menu Thao tác khác (IconButton)
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Thao tác khác",
                                    modifier = Modifier.size(17.dp),
                                    tint = colorScheme.onSurfaceVariant
                                )
                            }

                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Đo độ trễ & Cổng (Ping)", style = MaterialTheme.typography.bodyMedium) },
                                    leadingIcon = { Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onDiagnosticClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Cài đặt hình ảnh/thời gian", style = MaterialTheme.typography.bodyMedium) },
                                    leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onSettingsClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Đồng bộ giờ (NTP)", style = MaterialTheme.typography.bodyMedium) },
                                    leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onTimeSyncClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Kiểm tra mở cổng WAN", style = MaterialTheme.typography.bodyMedium) },
                                    leadingIcon = { Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onWanPortClick()
                                    }
                                )
                                if (onDdnsClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("Cài DDNS (CameraTuSon)", style = MaterialTheme.typography.bodyMedium) },
                                        leadingIcon = { Icon(Icons.Default.Dns, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                        onClick = {
                                            showMenu = false
                                            onDdnsClick()
                                        }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Khởi động lại (Reboot)", style = MaterialTheme.typography.bodyMedium, color = colorScheme.error) },
                                    leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null, tint = colorScheme.error, modifier = Modifier.size(16.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onRebootClick()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
