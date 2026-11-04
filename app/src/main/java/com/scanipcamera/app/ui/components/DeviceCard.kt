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
import com.scanipcamera.app.ui.theme.SuccessGreen
import com.scanipcamera.app.ui.theme.WarningAmber

/**
 * Thẻ hiển thị thiết bị chuẩn Material 3 theo phong cách thiết kế Now in Android (NiA).
 * Phân cấp thông tin rõ ràng: Đầu ghi (NVR/DVR) nổi bật với sắc thái Tertiary,
 * Camera IP hiển thị thanh thoát, không chồng hình, tương tác mở rộng mượt mà.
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

    val activeHttpPort = if (device.httpPort > 0) device.httpPort else 80
    var isExpanded by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    // Card Colors & Border theo triết lý M3 / Now in Android
    val containerColor = when {
        isIpConflict -> colorScheme.errorContainer.copy(alpha = 0.25f)
        isRecorder -> colorScheme.tertiaryContainer.copy(alpha = 0.18f)
        isExpanded -> colorScheme.surfaceVariant.copy(alpha = 0.45f)
        else -> colorScheme.surface
    }

    val borderColor = when {
        isIpConflict -> colorScheme.error
        !isSameSubnet -> WarningAmber.copy(alpha = 0.8f)
        isRecorder -> colorScheme.tertiary.copy(alpha = 0.6f)
        isExpanded -> colorScheme.primary.copy(alpha = 0.5f)
        else -> colorScheme.outlineVariant.copy(alpha = 0.6f)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { isExpanded = !isExpanded },
        shape = shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isRecorder) 1.5.dp else 0.5.dp),
        border = BorderStroke(width = if (isRecorder || isIpConflict) 1.2.dp else 0.8.dp, color = borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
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
                        modifier = Modifier.padding(end = 6.dp)
                    )
                }

                // 2. Huy hiệu Hãng (NiA Topic Tag Style)
                Surface(
                    shape = shapes.extraSmall,
                    color = device.brand.badgeColor
                ) {
                    Text(
                        text = device.brand.displayName.uppercase(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                // 3. Phân biệt NVR vs Camera thông thường
                if (isRecorder) {
                    // Badge NVR/DVR
                    Surface(
                        shape = shapes.extraSmall,
                        color = colorScheme.tertiary
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Dvr,
                                contentDescription = null,
                                tint = colorScheme.onTertiary,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = if (device.category == DeviceCategory.DVR) "DVR" else "NVR",
                                color = colorScheme.onTertiary,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // TÔ ĐẬM MÃ ĐẦU GHI (NỔI BẬT HOÀN TOÀN)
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
                    // Camera IP icon & model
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
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.5.dp)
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
                            fontSize = 8.sp,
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
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // 7. Chưa kích hoạt
                if (!device.isActivated) {
                    Surface(
                        onClick = onActivateClick,
                        color = colorScheme.error,
                        shape = shapes.extraSmall,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "ACTIVE",
                            color = colorScheme.onError,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // 8. ĐỊA CHỈ IP CAMERA (BẤM VÀO ĐỂ MỞ RỘNG / THU GỌN THẺ)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(shapes.small)
                        .background(if (isExpanded) colorScheme.primaryContainer.copy(alpha = 0.6f) else Color.Transparent)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isSameSubnet) SuccessGreen else WarningAmber)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = device.ipv4Address,
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if (isExpanded) colorScheme.primary else colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = "Mở rộng",
                        tint = colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }

            // ================= KHU VỰC CHI TIẾT MỞ RỘNG (TÁCH BIỆT RÕ RÀNG, CHUẨN NIA) =================
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HorizontalDivider(
                        color = colorScheme.outlineVariant.copy(alpha = 0.5f),
                        thickness = 0.8.dp
                    )

                    // TẦNG 1: HÀNG CÁC CỔNG DỊCH VỤ (WEB, RTSP, SDK) - RỘNG RÃI, THOÁNG ĐÃNG
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Web Port Chip
                        Surface(
                            onClick = {
                                val url = "http://${device.ipv4Address}:$activeHttpPort"
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }.onFailure {
                                    Toast.makeText(context, "Không mở được trình duyệt", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = shapes.small,
                            color = colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            border = BorderStroke(0.8.dp, colorScheme.secondary.copy(alpha = 0.35f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Language,
                                    contentDescription = null,
                                    tint = colorScheme.secondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Web: $activeHttpPort",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        // RTSP Port Chip
                        val rtspVal = if (device.rtspPort > 0) device.rtspPort else 554
                        Surface(
                            onClick = onLiveViewClick,
                            shape = shapes.small,
                            color = colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                            border = BorderStroke(0.8.dp, colorScheme.tertiary.copy(alpha = 0.35f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Stream,
                                    contentDescription = null,
                                    tint = colorScheme.tertiary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "RTSP: $rtspVal",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.onTertiaryContainer
                                )
                            }
                        }

                        // SDK Port Chip (RỘNG RÃI, ĐỘC LẬP - HOÀN TOÀN KHÔNG BỊ CHỒNG HÌNH)
                        val sdkVal = if (device.sdkPort > 0) device.sdkPort else (if (device.brand == DeviceBrand.HIKVISION) 8000 else 37777)
                        if (sdkVal > 0) {
                            Surface(
                                onClick = onDiagnosticClick,
                                shape = shapes.small,
                                color = colorScheme.primaryContainer.copy(alpha = 0.6f),
                                border = BorderStroke(0.8.dp, colorScheme.primary.copy(alpha = 0.35f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeveloperBoard,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "SDK: $sdkVal",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // TẦNG 2: THÔNG TIN PHẦN CỨNG (MAC, SERIAL NUMBER)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // MAC Address
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable {
                                if (device.macAddress.isNotBlank()) {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("MAC", device.macAddress))
                                    Toast.makeText(context, "Đã sao chép MAC: ${device.macAddress}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fingerprint,
                                contentDescription = null,
                                tint = colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "MAC: ${device.macAddress.ifEmpty { "Chưa có MAC" }}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = colorScheme.onSurfaceVariant
                            )
                        }

                        // Serial Number
                        if (device.serialNumber.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("Serial", device.serialNumber))
                                    Toast.makeText(context, "Đã sao chép S/N: ${device.serialNumber}", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text(
                                    text = "S/N: ${device.serialNumber}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = colorScheme.secondary,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // TẦNG 3: NÚT THAO TÁC THEO CHUẨN NOW IN ANDROID (NIA BUTTONS)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Nút 1: Xem trực tiếp (Primary Button NiA)
                        Button(
                            onClick = onLiveViewClick,
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(32.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Xem trực tiếp",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // Nút 2: Đổi IP (FilledTonalButton NiA)
                        FilledTonalButton(
                            onClick = onConfigureClick,
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(32.dp)
                        ) {
                            Icon(Icons.Default.SettingsEthernet, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = if (!isSameSubnet) "Đổi cùng lớp" else "Đổi IP",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Nút 3: Xem lại (Dành cho Đầu ghi hoặc Dahua/KBVision/Imou)
                        if (onPlaybackClick != null && (device.brand == DeviceBrand.DAHUA || isRecorder)) {
                            FilledTonalButton(
                                onClick = onPlaybackClick,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colorScheme.tertiaryContainer,
                                    contentColor = colorScheme.onTertiaryContainer
                                ),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(32.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = "Xem lại",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Nút 4: Menu Thao tác khác (IconButton NiA)
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Thao tác khác",
                                    modifier = Modifier.size(18.dp),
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
