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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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

    Card(
        modifier = modifier
            .fillMaxWidth()
            .clickable { isExpanded = !isExpanded },
        shape = RoundedCornerShape(9.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                isRecorder -> Color(0xFF4F46E5).copy(alpha = 0.05f)
                isExpanded -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                else -> MaterialTheme.colorScheme.surface
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isRecorder) 2.dp else 1.dp),
        border = androidx.compose.foundation.BorderStroke(
            width = if (isRecorder) 1.5.dp else if (isExpanded) 1.dp else 0.7.dp,
            color = when {
                isIpConflict -> Color(0xFFEF4444)
                !isSameSubnet -> Color(0xFFF59E0B).copy(alpha = 0.7f)
                isRecorder -> Color(0xFF6366F1).copy(alpha = 0.9f)
                isExpanded -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // ================= THANH TIÊU ĐỀ CHÍNH (LUÔN HIỂN THỊ - SIÊU GỌN) =================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // STT
                if (itemIndex > 0) {
                    Text(
                        text = String.format("%02d", itemIndex),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace,
                        color = if (isRecorder) Color(0xFF4F46E5) else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }

                // Brand Badge
                Surface(
                    shape = RoundedCornerShape(3.5.dp),
                    color = device.brand.badgeColor
                ) {
                    Text(
                        text = device.brand.displayName.uppercase(),
                        color = Color.White,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Huy hiệu Đầu ghi vs Camera
                if (isRecorder) {
                    Surface(
                        shape = RoundedCornerShape(3.5.dp),
                        color = Color(0xFF4F46E5)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        ) {
                            Icon(Icons.Default.Dvr, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = if (device.category == DeviceCategory.DVR) "DVR" else "NVR",
                                color = Color.White,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // TÔ ĐẬM MÃ ĐẦU GHI (NỔI BẬT HOÀN TOÀN)
                    Text(
                        text = device.model.ifEmpty { "Đầu ghi ${device.brand.displayName}" },
                        fontWeight = FontWeight.Black,
                        fontSize = 12.5.sp,
                        color = Color(0xFF312E81),
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 2.dp)
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = null, tint = Color(0xFF0284C7), modifier = Modifier.size(12.dp))
                    }

                    Text(
                        text = device.model.ifEmpty { "Camera IP ${device.brand.displayName}" },
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Kênh đầu ghi
                if (device.channelCount > 0) {
                    Surface(
                        color = Color(0xFF4F46E5).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "${device.channelCount} CH",
                            color = Color(0xFF4338CA),
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // Cảnh báo lệch IP
                if (!isSameSubnet && phoneIp.isNotBlank()) {
                    Surface(
                        color = Color(0xFFF59E0B).copy(alpha = 0.18f),
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "Lệch IP ⚠️",
                            color = Color(0xFFB45309),
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // Trùng IP
                if (isIpConflict) {
                    Surface(
                        color = Color(0xFFDC2626),
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "TRÙNG IP!",
                            color = Color.White,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // Chưa kích hoạt
                if (!device.isActivated) {
                    Surface(
                        onClick = onActivateClick,
                        color = Color(0xFFEA580C),
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.padding(horizontal = 2.dp)
                    ) {
                        Text(
                            text = "ACTIVE",
                            color = Color.White,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }

                // ĐỊA CHỈ IP (BẤM VÀO ĐỂ MỞ RỘNG / THU GỌN THẺ)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isExpanded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(if (isSameSubnet) Color(0xFF10B981) else Color(0xFFF59E0B))
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = device.ipv4Address,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (isExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = "Mở rộng",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // ================= KHU VỰC CHI TIẾT & BẢNG ĐIỀU KHIỂN (CHỈ HIỂN THỊ KHI NHẤN VÀO) =================
            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        thickness = 0.6.dp
                    )

                    // HÀNG 1: THÔNG SỐ CỔNG & MAC
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // MAC & SN
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "MAC: ${device.macAddress.ifEmpty { "N/A" }}",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (device.serialNumber.isNotBlank()) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "SN: ${device.serialNumber}",
                                    fontSize = 9.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = Color(0xFF0284C7),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // CHIP CỔNG (Web, RTSP, SDK)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            // Web
                            Surface(
                                onClick = {
                                    val url = "http://${device.ipv4Address}:$activeHttpPort"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }.onFailure {
                                        Toast.makeText(context, "Không mở được trình duyệt", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(3.dp),
                                color = Color(0xFF2563EB).copy(alpha = 0.10f),
                                border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFF2563EB).copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "Web:$activeHttpPort",
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1D4ED8),
                                    modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                                )
                            }

                            // RTSP
                            val rtspVal = if (device.rtspPort > 0) device.rtspPort else 554
                            Surface(
                                onClick = onLiveViewClick,
                                shape = RoundedCornerShape(3.dp),
                                color = Color(0xFF8B5CF6).copy(alpha = 0.10f),
                                border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFF8B5CF6).copy(alpha = 0.35f))
                            ) {
                                Text(
                                    text = "RTSP:$rtspVal",
                                    fontSize = 8.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF6D28D9),
                                    modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                                )
                            }

                            // SDK
                            val sdkVal = if (device.sdkPort > 0) device.sdkPort else (if (device.brand == DeviceBrand.HIKVISION) 8000 else 37777)
                            if (sdkVal > 0) {
                                Surface(
                                    onClick = onDiagnosticClick,
                                    shape = RoundedCornerShape(3.dp),
                                    color = Color(0xFFEA580C).copy(alpha = 0.10f),
                                    border = androidx.compose.foundation.BorderStroke(0.6.dp, Color(0xFFEA580C).copy(alpha = 0.35f))
                                ) {
                                    Text(
                                        text = "SDK:$sdkVal",
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFC2410C),
                                        modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }

                    // HÀNG 2: THANH NÚT THAO TÁC (TINH GỌN, CHUẨN XÁC)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // NÚT 1: XEM TRỰC TIẾP (NỔI BẬT NHẤT)
                        Button(
                            onClick = onLiveViewClick,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0D9488),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier
                                .weight(1.2f)
                                .height(28.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Xem trực tiếp", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }

                        // NÚT 2: ĐỔI IP
                        FilledTonalButton(
                            onClick = onConfigureClick,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (!isSameSubnet) Color(0xFFF59E0B).copy(alpha = 0.18f) else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                contentColor = if (!isSameSubnet) Color(0xFFB45309) else MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp),
                            modifier = Modifier
                                .weight(0.9f)
                                .height(28.dp)
                        ) {
                            Icon(Icons.Default.SettingsEthernet, contentDescription = null, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text(
                                text = if (!isSameSubnet) "Đổi cùng lớp" else "Đổi IP",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // NÚT 3: XEM LẠI (CHO ĐẦU GHI HOẶC DAHUA)
                        if (onPlaybackClick != null && (device.brand == DeviceBrand.DAHUA || isRecorder)) {
                            FilledTonalButton(
                                onClick = onPlaybackClick,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color(0xFF4F46E5).copy(alpha = 0.12f),
                                    contentColor = Color(0xFF4338CA)
                                ),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .weight(0.9f)
                                    .height(28.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("Xem lại", fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // NÚT 4: MENU THAO TÁC KHÁC
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Thao tác khác", modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Đo độ trễ & Cổng (Ping)", fontSize = 11.5.sp) },
                                    leadingIcon = { Icon(Icons.Default.NetworkCheck, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onDiagnosticClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Cài đặt hình ảnh/thời gian", fontSize = 11.5.sp) },
                                    leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onSettingsClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Đồng bộ giờ (NTP)", fontSize = 11.5.sp) },
                                    leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onTimeSyncClick()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Kiểm tra mở cổng WAN", fontSize = 11.5.sp) },
                                    leadingIcon = { Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                    onClick = {
                                        showMenu = false
                                        onWanPortClick()
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Khởi động lại (Reboot)", fontSize = 11.5.sp, color = Color(0xFFDC2626)) },
                                    leadingIcon = { Icon(Icons.Default.RestartAlt, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(15.dp)) },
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
