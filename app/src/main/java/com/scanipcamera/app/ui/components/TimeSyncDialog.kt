package com.scanipcamera.app.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scanipcamera.app.data.config.CameraConfigService
import com.scanipcamera.app.data.config.DeviceTimeInfo
import com.scanipcamera.app.data.model.CameraDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimeSyncDialog(
    device: CameraDevice,
    currentUsername: String = "admin",
    currentPassword: String = "",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val configService = remember { CameraConfigService() }

    var username by remember { mutableStateOf(currentUsername.ifBlank { "admin" }) }
    var password by remember { mutableStateOf(currentPassword) }
    var passwordVisible by remember { mutableStateOf(false) }

    var isCheckingTime by remember { mutableStateOf(false) }
    var isOperating by remember { mutableStateOf(false) }
    var operationStatus by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var successMessage by remember { mutableStateOf<String?>(null) }

    var timeInfo by remember { mutableStateOf<DeviceTimeInfo?>(null) }
    var phoneTimeStr by remember {
        mutableStateOf(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()))
    }
    var offsetSeconds by remember { mutableStateOf<Long?>(null) }

    var enableNtp by remember { mutableStateOf(true) }
    var selectedNtpServer by remember { mutableStateOf("vn.pool.ntp.org") }
    // Người dùng đã tự chỉnh NTP thì không ghi đè bằng cấu hình đọc từ thiết bị
    var userTouchedNtp by remember { mutableStateOf(false) }

    val popularNtpServers = remember {
        listOf(
            "vn.pool.ntp.org" to "Việt Nam (Khuyên dùng)",
            "time.google.com" to "Google NTP (Cực chuẩn)",
            "pool.ntp.org" to "NTP Toàn Cầu",
            "time.windows.com" to "Microsoft NTP",
            "time.cloudflare.com" to "Cloudflare NTP",
            "asia.pool.ntp.org" to "Châu Á NTP"
        )
    }

    // Function to read detailed device time, timezone, and NTP configuration
    fun checkDeviceTime() {
        if (password.isBlank()) {
            errorMessage = "Vui lòng nhập mật khẩu thiết bị để kiểm tra và đồng bộ giờ!"
            return
        }
        isCheckingTime = true
        errorMessage = null

        coroutineScope.launch {
            val phoneNow = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            phoneTimeStr = phoneNow

            val result = configService.getDetailedDeviceTimeInfo(device, username.trim(), password.trim())
            isCheckingTime = false

            if (result.isSuccess) {
                val info = result.getOrNull()
                timeInfo = info
                if (info != null && info.localTime.isNotBlank()) {
                    try {
                        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                        val devDate = sdf.parse(info.localTime)
                        val phoneDate = sdf.parse(phoneNow)
                        if (devDate != null && phoneDate != null) {
                            offsetSeconds = abs((phoneDate.time - devDate.time) / 1000)
                        }
                    } catch (e: Exception) {
                        offsetSeconds = null
                    }
                    // Chỉ điền sẵn máy chủ NTP; giữ enableNtp = true để nút "Kích hoạt NTP" đúng ý nghĩa
                    if (!userTouchedNtp && info.ntpServer.isNotBlank()) {
                        selectedNtpServer = info.ntpServer
                    }
                }
            } else {
                errorMessage = result.exceptionOrNull()?.message ?: "Không thể kết nối đọc giờ thiết bị!"
                timeInfo = null
                offsetSeconds = null
            }
        }
    }

    // Auto check time immediately on open
    LaunchedEffect(Unit) {
        checkDeviceTime()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                // 1. Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Đồng Bộ Giờ & Cấu Hình NTP",
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "${device.brand.displayName} • ${device.ipv4Address}:${if (device.httpPort > 0) device.httpPort else 80} (${device.model.ifEmpty { "Camera/Đầu ghi" }})",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 2. Authentication Bar
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Tài khoản kết nối thiết bị:",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                IconButton(
                                    onClick = { checkDeviceTime() },
                                    modifier = Modifier.size(28.dp),
                                    enabled = !isCheckingTime && !isOperating
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Kiểm tra lại", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Tài khoản", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                                )

                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Mật khẩu", fontSize = 10.sp) },
                                    singleLine = true,
                                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                            Icon(
                                                imageVector = if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    modifier = Modifier.weight(1.3f),
                                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                                )

                                Button(
                                    onClick = { checkDeviceTime() },
                                    modifier = Modifier.height(48.dp),
                                    enabled = !isCheckingTime && !isOperating && password.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    if (isCheckingTime) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                                    } else {
                                        Text("Đọc giờ", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // Loading State
                    if (isCheckingTime) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Đang truy vấn thời gian, múi giờ và cấu hình NTP từ thiết bị...", fontSize = 11.5.sp)
                            }
                        }
                    }

                    // Error Alert Banner
                    if (errorMessage != null && !isCheckingTime) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = errorMessage!!,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "💡 Lưu ý: Đảm bảo bạn đã điền đúng mật khẩu camera/đầu ghi ở ô trên rồi ấn \"Đọc giờ\".",
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }

                    // Success Alert Banner
                    if (successMessage != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF10B981).copy(alpha = 0.15f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF10B981))
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = successMessage!!,
                                    color = Color(0xFF047857),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // 3. Dual Clock Real-time Comparison Display
                    val localTime = timeInfo?.localTime
                    if (localTime != null && localTime.isNotBlank()) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "1. SO SÁNH GIỜ CAMERA & ĐIỆN THOẠI",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    val isAccurate = offsetSeconds != null && offsetSeconds!! <= 3
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isAccurate) Color(0xFF10B981).copy(alpha = 0.2f) else Color(0xFFEF4444).copy(alpha = 0.18f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, if (isAccurate) Color(0xFF059669) else Color(0xFFDC2626))
                                    ) {
                                        Text(
                                            text = if (isAccurate) "✓ Giờ chuẩn xác" else "⚠️ Đang bị lệch",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isAccurate) Color(0xFF047857) else Color(0xFFB91C1C),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Camera Clock Card
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Giờ Camera / Đầu ghi", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = localTime.substringAfter(" ", localTime),
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = localTime.substringBefore(" "),
                                                fontSize = 10.5.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    // Phone Clock Card
                                    Surface(
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Default.Smartphone, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(16.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Giờ Điện Thoại (GMT+7)", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = phoneTimeStr.substringAfter(" ", phoneTimeStr),
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontFamily = FontFamily.Monospace,
                                                color = Color(0xFF059669)
                                            )
                                            Text(
                                                text = phoneTimeStr.substringBefore(" "),
                                                fontSize = 10.5.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                // Offset Badge & Explanation
                                if (offsetSeconds != null) {
                                    val offset = offsetSeconds!!
                                    if (offset <= 3) {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color(0xFF10B981).copy(alpha = 0.12f),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.5f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Column {
                                                    Text(
                                                        text = "Khớp chuẩn với điện thoại (Lệch ${offset}s)",
                                                        color = Color(0xFF047857),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.5.sp
                                                    )
                                                    Text(
                                                        text = "Thời gian giữa thiết bị và điện thoại hoàn toàn khớp nhau!",
                                                        color = Color(0xFF065F46),
                                                        fontSize = 10.sp
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        val minutes = offset / 60
                                        val seconds = offset % 60
                                        val diffStr = if (minutes > 0) "$minutes phút $seconds giây" else "$seconds giây"

                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color(0xFFEF4444).copy(alpha = 0.12f),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.5f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(10.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Column {
                                                    Text(
                                                        text = "⚠️ Thiết bị đang lệch $diffStr so với điện thoại!",
                                                        color = Color(0xFFB91C1C),
                                                        fontWeight = FontWeight.Bold,
                                                        fontSize = 11.5.sp
                                                    )
                                                    Text(
                                                        text = "Cần đồng bộ lại để lưu trữ video và trích xuất sự kiện đúng mốc thời gian.",
                                                        color = Color(0xFF991B1B),
                                                        fontSize = 10.sp
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4. Timezone Inspection & GMT+7 Verification Card
                    timeInfo?.let { info ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "2. KIỂM TRA MÚI GIỜ (TIMEZONE)",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (info.isGmt7) Color(0xFF10B981).copy(alpha = 0.2f) else Color(0xFFF59E0B).copy(alpha = 0.2f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, if (info.isGmt7) Color(0xFF059669) else Color(0xFFD97706))
                                    ) {
                                        Text(
                                            text = if (info.isGmt7) "✓ GMT+7 Chuẩn" else "⚠️ Khác GMT+7",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (info.isGmt7) Color(0xFF047857) else Color(0xFFB45309),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                        )
                                    }
                                }

                                if (info.isGmt7) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFF10B981).copy(alpha = 0.12f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = "Múi giờ hiện tại: ${info.timezone}",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF047857)
                                                )
                                                Text(
                                                    text = "Thiết bị đang chạy đúng chuẩn múi giờ GMT+7 Việt Nam (Hà Nội, Băng Cốc).",
                                                    fontSize = 10.sp,
                                                    color = Color(0xFF065F46)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFFF59E0B).copy(alpha = 0.15f),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(20.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = "Múi giờ hiện tại: ${info.timezone} (Chưa chuẩn!)",
                                                    fontSize = 11.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFFB45309)
                                                )
                                                Text(
                                                    text = "Múi giờ khác GMT+7 sẽ làm giờ bị nhảy sai. Khi bạn bấm Đồng bộ, hệ thống sẽ TỰ ĐỘNG CHUYỂN VỀ GMT+7 (Hà Nội).",
                                                    fontSize = 10.sp,
                                                    color = Color(0xFF92400E)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 5. NTP Configuration & Selection Card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column {
                                        Text(
                                            text = "3. CẤU HÌNH MÁY CHỦ NTP & BẬT TỰ ĐỘNG",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "Tự động đồng bộ giờ chuẩn liên tục qua mạng Internet",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // NTP Enable Switch
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text(
                                            text = "Kích hoạt đồng bộ NTP tự động (Auto NTP)",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = if (enableNtp) "Bật: Thiết bị tự động lấy giờ chuẩn từ NTP Server" else "Tắt: Thiết bị chỉ chạy theo đồng hồ phần cứng nội bộ",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = enableNtp,
                                        onCheckedChange = {
                                            enableNtp = it
                                            userTouchedNtp = true
                                        },
                                        modifier = Modifier.height(24.dp)
                                    )
                                }
                            }

                            // Current NTP Status on device
                            timeInfo?.let { info ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Trạng thái trên máy: ${if (info.ntpEnabled) "ĐANG BẬT" else "ĐANG TẮT"} • Server hiện tại: ${info.ntpServer}",
                                            fontSize = 10.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // NTP Server Input
                            OutlinedTextField(
                                value = selectedNtpServer,
                                onValueChange = {
                                    selectedNtpServer = it
                                    userTouchedNtp = true
                                },
                                label = { Text("Địa chỉ Máy chủ NTP (NTP Server)") },
                                placeholder = { Text("vn.pool.ntp.org") },
                                singleLine = true,
                                enabled = enableNtp,
                                modifier = Modifier.fillMaxWidth(),
                                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp)
                            )

                            // List of popular NTP chips
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Chọn nhanh máy chủ NTP uy tín trong danh sách:",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    popularNtpServers.forEach { (host, label) ->
                                        FilterChip(
                                            selected = selectedNtpServer == host,
                                            onClick = {
                                                selectedNtpServer = host
                                                enableNtp = true
                                                userTouchedNtp = true
                                            },
                                            label = {
                                                Text(
                                                    text = "$host ($label)",
                                                    fontSize = 10.sp,
                                                    fontWeight = if (selectedNtpServer == host) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            modifier = Modifier.height(28.dp)
                                        )
                                    }
                                }
                            }

                            // Enforce GMT+7 note
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "✓ Khi lưu, hệ thống tự động thiết lập Múi giờ GMT+7 (Hà Nội, Băng Cốc) và chu kỳ cập nhật 60 phút.",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    // 6. Action Execution
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Primary Button: SYNC TIME + SET GMT+7 + ENABLE NTP
                            Button(
                                onClick = {
                                    if (password.isBlank()) {
                                        errorMessage = "Vui lòng nhập mật khẩu thiết bị trước khi đồng bộ!"
                                        return@Button
                                    }
                                    isOperating = true
                                    operationStatus = "Đang đồng bộ giờ theo điện thoại, chỉnh múi giờ GMT+7 và kích hoạt NTP..."
                                    errorMessage = null
                                    successMessage = null
                                    coroutineScope.launch {
                                        val res = configService.syncTimeAndConfigureNtp(
                                            device = device,
                                            user = username.trim(),
                                            pass = password.trim(),
                                            ntpServer = selectedNtpServer.trim(),
                                            enableNtp = enableNtp
                                        )
                                        isOperating = false
                                        operationStatus = ""
                                        if (res.isSuccess) {
                                            successMessage = res.getOrNull()
                                            Toast.makeText(context, "Đã đồng bộ giờ & cài đặt NTP GMT+7 thành công!", Toast.LENGTH_SHORT).show()
                                            delay(500)
                                            checkDeviceTime()
                                        } else {
                                            errorMessage = res.exceptionOrNull()?.message ?: "Lỗi đồng bộ giờ và cấu hình NTP!"
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                enabled = !isOperating && !isCheckingTime,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                if (isOperating) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(operationStatus.ifEmpty { "Đang xử lý..." }, fontSize = 11.5.sp)
                                } else {
                                    Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "ĐỒNG BỘ GIỜ & KÍCH HOẠT NTP GMT+7 NGAY",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp
                                    )
                                }
                            }

                            // Secondary Quick Sync Button: Phone RTC sync only
                            OutlinedButton(
                                onClick = {
                                    if (password.isBlank()) {
                                        errorMessage = "Vui lòng nhập mật khẩu thiết bị trước khi đồng bộ!"
                                        return@OutlinedButton
                                    }
                                    isOperating = true
                                    operationStatus = "Đang đẩy giờ điện thoại vào thiết bị..."
                                    errorMessage = null
                                    successMessage = null
                                    coroutineScope.launch {
                                        val res = configService.syncCameraTimeToPhone(
                                            device = device,
                                            user = username.trim(),
                                            pass = password.trim()
                                        )
                                        isOperating = false
                                        operationStatus = ""
                                        if (res.isSuccess) {
                                            successMessage = res.getOrNull()
                                            Toast.makeText(context, "Đã đẩy giờ điện thoại vào thiết bị!", Toast.LENGTH_SHORT).show()
                                            delay(500)
                                            checkDeviceTime()
                                        } else {
                                            errorMessage = res.exceptionOrNull()?.message ?: "Lỗi đồng bộ giờ điện thoại!"
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(38.dp),
                                enabled = !isOperating && !isCheckingTime,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Update, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Chỉ đẩy giờ điện thoại vào thiết bị (RTC Sync)", fontSize = 11.sp)
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )

                // 7. Footer Close Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text("Đóng")
                    }
                }
            }
        }
    }
}
