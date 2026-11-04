package com.scanipcamera.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.RtspHelper
import com.scanipcamera.app.data.model.RtspStreamInfo
import com.scanipcamera.app.data.player.DahuaLivePlayerManager
import com.scanipcamera.app.ui.theme.SuccessGreen
import kotlinx.coroutines.launch

/**
 * Trình phát trực tiếp mặc định sử dụng thư viện SDK lõi (NetSDK / PlaySDK).
 * Đã loại bỏ hoàn toàn ExoPlayer / RTSP stream engine nội bộ để tối ưu hóa hiệu năng,
 * giảm dung lượng APK tối đa và khai thác trực tiếp luồng giải mã phần cứng từ SDK lõi.
 */
@Composable
fun UniversalLivePlayerDialog(
    device: CameraDevice,
    defaultUser: String = "admin",
    defaultPassword: String = "",
    onOpenPlayback: ((channel: Int) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var username by remember { mutableStateOf(defaultUser) }
    var password by remember { mutableStateOf(defaultPassword) }
    var passwordVisible by remember { mutableStateOf(false) }

    val isDahuaHardware = remember(device) {
        device.brand == DeviceBrand.DAHUA ||
        device.brand == DeviceBrand.KBVISION ||
        device.brand == DeviceBrand.IMOU ||
        device.sdkPort == 37777
    }

    var selectedChannel by remember { mutableIntStateOf(0) }
    var totalChannels by remember { mutableIntStateOf(if (device.channelCount > 0) device.channelCount else 1) }

    // 0: Luồng phụ (Mượt mà), 1: Luồng chính (Full HD) - Mặc định luồng phụ để tốc độ mở tức thì
    var isSubStream by remember { mutableStateOf(true) }

    val streams = remember(device, username, password, selectedChannel) {
        RtspHelper.generateStreams(device, username, password, channel = selectedChannel + 1)
    }
    val currentStream: RtspStreamInfo? = streams.firstOrNull()

    var isPlaying by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }

    val dahuaPlayer = remember { DahuaLivePlayerManager() }
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }

    fun playSdkStream(channel: Int, subStream: Boolean) {
        val sv = surfaceViewRef ?: return
        isConnecting = true
        errorMessage = null

        coroutineScope.launch {
            val port = if (device.sdkPort > 0) device.sdkPort else 37777
            val loggedIn = if (!dahuaPlayer.isLoggedIn) {
                val loginRes = dahuaPlayer.login(device.ipv4Address, port, username, password)
                if (loginRes.isSuccess) {
                    val chCount = loginRes.getOrDefault(1)
                    if (chCount > totalChannels) totalChannels = chCount
                    true
                } else {
                    isConnecting = false
                    isPlaying = false
                    errorMessage = loginRes.exceptionOrNull()?.message ?: "Đăng nhập SDK lõi thất bại"
                    false
                }
            } else true

            if (loggedIn) {
                val started = dahuaPlayer.startPlay(channel, subStream, sv)
                isConnecting = false
                isPlaying = started
                if (!started) {
                    errorMessage = "Không thể phát kênh ${channel + 1} qua SDK lõi. Vui lòng kiểm tra mật khẩu hoặc thử luồng phụ."
                }
            }
        }
    }

    // Tự động kích hoạt phát khi thay đổi kênh, luồng hoặc nhấn thử lại
    LaunchedEffect(selectedChannel, isSubStream, retryTrigger) {
        surfaceViewRef?.let {
            playSdkStream(selectedChannel, isSubStream)
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    Dialog(
        onDismissRequest = {
            try {
                dahuaPlayer.stopPlay()
                dahuaPlayer.logout()
            } catch (_: Exception) {}
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .clip(shapes.large),
            shape = shapes.large,
            color = colorScheme.surface,
            tonalElevation = 4.dp,
            border = BorderStroke(1.dp, colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                // 1. TOP HEADER BAR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colorScheme.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = shapes.extraSmall,
                            color = device.brand.badgeColor
                        ) {
                            Text(
                                text = device.brand.displayName.uppercase(),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = device.model.ifBlank { "Camera ${device.brand.displayName}" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${device.ipv4Address} • SDK Port: ${if (device.sdkPort > 0) device.sdkPort else 37777}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            try {
                                dahuaPlayer.stopPlay()
                                dahuaPlayer.logout()
                            } catch (_: Exception) {}
                            onDismiss()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng",
                            modifier = Modifier.size(18.dp),
                            tint = colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 2. VIDEO DISPLAY CONTAINER (16:9 Aspect Ratio) - SDK LÕI
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                surfaceViewRef = this
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(h: SurfaceHolder) {
                                        playSdkStream(selectedChannel, isSubStream)
                                    }
                                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, h1: Int) {}
                                    override fun surfaceDestroyed(h: SurfaceHolder) {
                                        dahuaPlayer.stopPlay()
                                    }
                                })
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Loading State Overlay
                    if (isConnecting) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Đang kết nối thư viện SDK lõi...",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    // Error Message Overlay
                    errorMessage?.let { err ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.85f))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = colorScheme.error, modifier = Modifier.size(28.dp))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = err,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { retryTrigger++ },
                                        shape = shapes.small,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Thử lại", style = MaterialTheme.typography.labelSmall)
                                    }

                                    currentStream?.let { st ->
                                        FilledTonalButton(
                                            onClick = {
                                                RtspHelper.openInExternalPlayer(
                                                    context = context,
                                                    rtspUrl = st.rtspUrl,
                                                    title = "${device.brand.displayName} - ${st.title}"
                                                )
                                            },
                                            shape = shapes.small,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(12.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Mở VLC ngoài", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Watermark / Mode Tag
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                        shape = shapes.extraSmall,
                        color = Color.Black.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = "NetSDK • PlaySDK (Lõi SDK)",
                            color = SuccessGreen,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.5.dp)
                        )
                    }
                }

                // 3. CONTROLS & STREAM SELECTION (Scrollable body)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {

                    // STREAM TYPE SELECTION CHIPS (Luồng phụ vs Luồng chính)
                    Text(
                        text = "Chọn luồng truyền hình ảnh (SDK lõi):",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = isSubStream,
                            onClick = {
                                isSubStream = true
                                retryTrigger++
                            },
                            shape = shapes.small,
                            label = {
                                Text(
                                    text = "Luồng phụ (Mượt mà, nhanh)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSubStream) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(13.dp))
                            },
                            modifier = Modifier.weight(1f)
                        )

                        FilterChip(
                            selected = !isSubStream,
                            onClick = {
                                isSubStream = false
                                retryTrigger++
                            },
                            shape = shapes.small,
                            label = {
                                Text(
                                    text = "Luồng chính (Full HD)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (!isSubStream) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.HighQuality, contentDescription = null, modifier = Modifier.size(13.dp))
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // NVR CHANNEL SELECTION (If Multi-channel recorder)
                    if (totalChannels > 1) {
                        Text(
                            text = "Kênh đầu ghi (${selectedChannel + 1}/$totalChannels):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            (0 until totalChannels).forEach { ch ->
                                val isChSelected = (selectedChannel == ch)
                                FilterChip(
                                    selected = isChSelected,
                                    onClick = {
                                        selectedChannel = ch
                                        retryTrigger++
                                    },
                                    shape = shapes.small,
                                    label = { Text("CH ${ch + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = if (isChSelected) FontWeight.Bold else FontWeight.Normal) }
                                )
                            }
                        }
                    }

                    // CREDENTIALS INPUT ROW
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
                        shape = shapes.medium,
                        border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Tài khoản", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Mật khẩu", style = MaterialTheme.typography.labelSmall) },
                                    singleLine = true,
                                    shape = shapes.small,
                                    visualTransformation = if (!passwordVisible) PasswordVisualTransformation() else VisualTransformation.None,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                            Icon(
                                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        retryTrigger++
                                    },
                                    modifier = Modifier.height(48.dp),
                                    shape = shapes.small,
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Tải lại", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    // ACTION BUTTON TOOLBAR
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Button 1: Copy RTSP URL
                        OutlinedButton(
                            onClick = {
                                currentStream?.rtspUrl?.let { url ->
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("RTSP URL", url))
                                    Toast.makeText(context, "Đã sao chép link RTSP", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.weight(1f).height(34.dp),
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Sao chép link", style = MaterialTheme.typography.labelSmall)
                        }

                        // Button 2: Open External Player (VLC / MX Player)
                        FilledTonalButton(
                            onClick = {
                                currentStream?.rtspUrl?.let { url ->
                                    RtspHelper.openInExternalPlayer(
                                        context = context,
                                        rtspUrl = url,
                                        title = "${device.brand.displayName} - ${device.model}"
                                    )
                                }
                            },
                            modifier = Modifier.weight(1.1f).height(34.dp),
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Mở VLC ngoài", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }

                        // Button 3: Playback (if Dahua or recorder and callback available)
                        if (onOpenPlayback != null && isDahuaHardware) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onOpenPlayback(selectedChannel)
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colorScheme.tertiary,
                                    contentColor = colorScheme.onTertiary
                                ),
                                modifier = Modifier.weight(1f).height(34.dp),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Xem lại", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
