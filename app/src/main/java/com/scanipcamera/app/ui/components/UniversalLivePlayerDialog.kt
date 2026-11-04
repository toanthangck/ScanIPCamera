package com.scanipcamera.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.view.SurfaceView
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import com.scanipcamera.app.data.model.DeviceCategory
import com.scanipcamera.app.data.model.RtspHelper
import com.scanipcamera.app.data.model.RtspStreamInfo
import com.scanipcamera.app.data.player.DahuaLivePlayerManager
import kotlinx.coroutines.launch

enum class LivePlayerMode {
    RTSP_STREAM,
    DAHUA_NETSDK
}

@OptIn(ExperimentalMaterial3Api::class)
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

    var playerMode by remember {
        mutableStateOf(if (isDahuaHardware) LivePlayerMode.DAHUA_NETSDK else LivePlayerMode.RTSP_STREAM)
    }

    val streams = remember(device, username, password) {
        RtspHelper.generateStreams(device, username, password)
    }

    var selectedStreamIndex by remember { mutableIntStateOf(if (streams.size > 1) 1 else 0) } // Default to Sub-stream for mobile smoothness
    val currentStream: RtspStreamInfo? = streams.getOrNull(selectedStreamIndex) ?: streams.firstOrNull()

    // Player state
    var isPlaying by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }

    // Dahua NetSDK components
    val dahuaPlayer = remember { DahuaLivePlayerManager() }
    var dahuaSurfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }
    var totalChannels by remember { mutableIntStateOf(if (device.channelCount > 0) device.channelCount else 1) }
    var selectedChannel by remember { mutableIntStateOf(0) }

    // Native VideoView ref for RTSP
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

    // Function to trigger RTSP stream play
    fun playRtspStream(url: String) {
        val vv = videoViewRef ?: return
        isConnecting = true
        errorMessage = null
        isPlaying = false

        try {
            vv.stopPlayback()
            val uri = Uri.parse(url)
            vv.setVideoURI(uri)
            vv.setOnPreparedListener { mp ->
                isConnecting = false
                isPlaying = true
                errorMessage = null
                mp.start()
            }
            vv.setOnErrorListener { _, what, extra ->
                isConnecting = false
                isPlaying = false
                errorMessage = "Không thể phát luồng RTSP (Lỗi: $what, $extra). Hãy thử luồng phụ hoặc mở bằng VLC."
                true
            }
            vv.start()
        } catch (e: Exception) {
            isConnecting = false
            isPlaying = false
            errorMessage = "Lỗi phát RTSP: ${e.message}"
        }
    }

    // Function to trigger Dahua NetSDK play
    fun playDahuaNetSdk(ch: Int, subStream: Boolean) {
        val sv = dahuaSurfaceViewRef ?: return
        isConnecting = true
        errorMessage = null

        coroutineScope.launch {
            val port = if (device.sdkPort > 0) device.sdkPort else 37777
            val loginResult = dahuaPlayer.login(
                ip = device.ipv4Address,
                port = port,
                username = username,
                password = password
            )
            if (loginResult.isSuccess) {
                totalChannels = maxOf(loginResult.getOrDefault(1), totalChannels)
                val ok = dahuaPlayer.startPlay(channel = ch, isSubStream = subStream, surfaceView = sv)
                isConnecting = false
                isPlaying = ok
                if (!ok) {
                    errorMessage = "NetSDK không mở được luồng kênh ${ch + 1}"
                }
            } else {
                isConnecting = false
                isPlaying = false
                errorMessage = loginResult.exceptionOrNull()?.message ?: "Đăng nhập NetSDK thất bại"
            }
        }
    }

    // Clean up on dismiss
    DisposableEffect(Unit) {
        onDispose {
            try {
                videoViewRef?.stopPlayback()
            } catch (_: Exception) {}
            try {
                dahuaPlayer.release()
            } catch (_: Exception) {}
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.96f)
                .fillMaxHeight(0.92f)
                .clip(RoundedCornerShape(14.dp)),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                // 1. TOP HEADER BAR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = device.brand.badgeColor
                        ) {
                            Text(
                                text = device.brand.displayName.uppercase(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = device.model.ifBlank { "Camera ${device.brand.displayName}" },
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${device.ipv4Address} • RTSP:${device.rtspPort.takeIf { it > 0 } ?: 554}",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                // 2. VIDEO DISPLAY AREA (16:9 Aspect Ratio)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                        // Dahua NetSDK SurfaceView
                        AndroidView(
                            factory = { ctx ->
                                SurfaceView(ctx).apply {
                                    dahuaSurfaceViewRef = this
                                    holder.addCallback(object : android.view.SurfaceHolder.Callback {
                                        override fun surfaceCreated(h: android.view.SurfaceHolder) {
                                            playDahuaNetSdk(selectedChannel, isSubStream = (selectedStreamIndex != 0))
                                        }
                                        override fun surfaceChanged(h: android.view.SurfaceHolder, f: Int, w: Int, h1: Int) {}
                                        override fun surfaceDestroyed(h: android.view.SurfaceHolder) {
                                            dahuaPlayer.stopPlay()
                                        }
                                    })
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        // Universal RTSP VideoView
                        key(retryTrigger, currentStream?.rtspUrl) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        videoViewRef = this
                                        currentStream?.rtspUrl?.let { url ->
                                            playRtspStream(url)
                                        }
                                    }
                                },
                                update = { vv ->
                                    videoViewRef = vv
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    // Loading State Overlay
                    if (isConnecting) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "Đang kết nối NetSDK..." else "Đang mở luồng RTSP...",
                                    color = Color.White,
                                    fontSize = 12.sp,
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
                                .background(Color.Black.copy(alpha = 0.75f))
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(36.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = err,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            retryTrigger++
                                            if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                                playDahuaNetSdk(selectedChannel, isSubStream = (selectedStreamIndex != 0))
                                            } else {
                                                currentStream?.rtspUrl?.let { playRtspStream(it) }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Thử lại", fontSize = 11.sp)
                                    }

                                    currentStream?.let { st ->
                                        OutlinedButton(
                                            onClick = {
                                                try {
                                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                                        setDataAndType(Uri.parse(st.rtspUrl), "video/*")
                                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                    }
                                                    context.startActivity(intent)
                                                } catch (e: Exception) {
                                                    Toast.makeText(context, "Chưa cài VLC hoặc trình phát video ngoài", Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Mở bằng VLC", fontSize = 11.sp)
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
                            .padding(8.dp),
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Black.copy(alpha = 0.6f)
                    ) {
                        Text(
                            text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "NetSDK • H.265/PTZ" else "RTSP • Live Stream",
                            color = Color(0xFF10B981),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                // 3. CONTROLS & STREAM SELECTION (Scrollable body)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {

                    // MODE SWITCHER (For Dahua devices: Choose between NetSDK vs RTSP)
                    if (isDahuaHardware) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = playerMode == LivePlayerMode.DAHUA_NETSDK,
                                onClick = {
                                    playerMode = LivePlayerMode.DAHUA_NETSDK
                                    videoViewRef?.stopPlayback()
                                    retryTrigger++
                                },
                                label = { Text("Dahua NetSDK (Lõi SDK)", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.DeveloperBoard, contentDescription = null, modifier = Modifier.size(14.dp))
                                },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = playerMode == LivePlayerMode.RTSP_STREAM,
                                onClick = {
                                    playerMode = LivePlayerMode.RTSP_STREAM
                                    dahuaPlayer.stopPlay()
                                    retryTrigger++
                                },
                                label = { Text("Luồng RTSP Chuẩn", fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.Stream, contentDescription = null, modifier = Modifier.size(14.dp))
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // STREAM TYPE SELECTION CHIPS (Main Stream vs Sub Stream)
                    Text(
                        text = "Chọn luồng truyền hình ảnh:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        streams.forEachIndexed { idx, st ->
                            val isSelected = (selectedStreamIndex == idx)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedStreamIndex = idx
                                    retryTrigger++
                                    if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                        playDahuaNetSdk(selectedChannel, isSubStream = (idx != 0))
                                    } else {
                                        playRtspStream(st.rtspUrl)
                                    }
                                },
                                label = {
                                    Text(
                                        text = if (idx == 0) "Luồng chính (Full HD)" else if (idx == 1) "Luồng phụ (Mượt mà)" else st.title,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (idx == 0) Icons.Default.HighQuality else Icons.Default.Speed,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            )
                        }
                    }

                    // NVR CHANNEL SELECTION (If Multi-channel recorder)
                    if (totalChannels > 1) {
                        Text(
                            text = "Kênh đầu ghi (${selectedChannel + 1}/$totalChannels):",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            (0 until totalChannels).forEach { ch ->
                                val isChSelected = (selectedChannel == ch)
                                FilterChip(
                                    selected = isChSelected,
                                    onClick = {
                                        selectedChannel = ch
                                        retryTrigger++
                                        if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                            playDahuaNetSdk(ch, isSubStream = (selectedStreamIndex != 0))
                                        }
                                    },
                                    label = { Text("CH ${ch + 1}", fontSize = 11.sp, fontWeight = if (isChSelected) FontWeight.Bold else FontWeight.Normal) }
                                )
                            }
                        }
                    }

                    // CREDENTIALS INPUT ROW
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Tài khoản", fontSize = 11.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Mật khẩu", fontSize = 11.sp) },
                                    singleLine = true,
                                    visualTransformation = if (!passwordVisible) PasswordVisualTransformation() else VisualTransformation.None,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    trailingIcon = {
                                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                            Icon(
                                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        retryTrigger++
                                        if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                            playDahuaNetSdk(selectedChannel, isSubStream = (selectedStreamIndex != 0))
                                        } else {
                                            currentStream?.rtspUrl?.let { playRtspStream(it) }
                                        }
                                    },
                                    modifier = Modifier.height(48.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Tải lại", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    // ACTION BUTTON TOOLBAR
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            modifier = Modifier.weight(1f).height(38.dp),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Sao chép link", fontSize = 11.sp)
                        }

                        // Button 2: Open External Player (VLC / MX Player)
                        Button(
                            onClick = {
                                currentStream?.rtspUrl?.let { url ->
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(Uri.parse(url), "video/*")
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        }
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Vui lòng cài đặt VLC hoặc MX Player trên máy", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF97316)),
                            modifier = Modifier.weight(1f).height(38.dp),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Mở bằng VLC", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        // Button 3: Playback (if Dahua and callback available)
                        if (onOpenPlayback != null && isDahuaHardware) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onOpenPlayback(selectedChannel)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6366F1)),
                                modifier = Modifier.weight(1f).height(38.dp),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Xem lại", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // RTSP URL Display snippet
                    currentStream?.let { st ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = st.rtspUrl,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
