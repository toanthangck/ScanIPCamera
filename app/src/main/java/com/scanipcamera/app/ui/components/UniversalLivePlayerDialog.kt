package com.scanipcamera.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.SurfaceView
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import com.scanipcamera.app.data.model.RtspHelper
import com.scanipcamera.app.data.model.RtspStreamInfo
import com.scanipcamera.app.data.player.DahuaLivePlayerManager
import kotlinx.coroutines.launch

enum class LivePlayerMode {
    DAHUA_NETSDK,
    RTSP_STREAM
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

    var selectedChannel by remember { mutableIntStateOf(0) }
    var totalChannels by remember { mutableIntStateOf(if (device.channelCount > 0) device.channelCount else 1) }

    val streams = remember(device, username, password, selectedChannel) {
        RtspHelper.generateStreams(device, username, password, channel = selectedChannel + 1)
    }

    // Default to Sub-stream (index 1) for mobile bandwidth
    var selectedStreamIndex by remember { mutableIntStateOf(if (streams.size > 1) 1 else 0) }
    val currentStream: RtspStreamInfo? = streams.getOrNull(selectedStreamIndex) ?: streams.firstOrNull()

    // Player states
    var isPlaying by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }

    // Dahua NetSDK components
    val dahuaPlayer = remember { DahuaLivePlayerManager() }
    var dahuaSurfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }

    // Native VideoView ref for RTSP
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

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

    // Auto update RTSP VideoView when stream URL or retryTrigger changes
    LaunchedEffect(currentStream?.rtspUrl, retryTrigger, playerMode) {
        if (playerMode == LivePlayerMode.RTSP_STREAM) {
            val url = currentStream?.rtspUrl
            val vv = videoViewRef
            if (vv != null && !url.isNullOrBlank()) {
                isConnecting = true
                errorMessage = null
                isPlaying = false
                try {
                    vv.stopPlayback()
                    vv.setVideoURI(Uri.parse(url))
                    vv.start()
                } catch (e: Exception) {
                    isConnecting = false
                    isPlaying = false
                    errorMessage = "Lỗi khởi tạo RTSP: ${e.message}"
                }
            }
        }
    }

    // Clean up when dialog dismissed
    DisposableEffect(Unit) {
        onDispose {
            try {
                videoViewRef?.stopPlayback()
            } catch (_: Exception) {}
            try {
                dahuaPlayer.logout()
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
                .fillMaxHeight(0.94f)
                .clip(RoundedCornerShape(14.dp)),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                // 1. TOP HEADER BAR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = device.model.ifBlank { "Camera ${device.brand.displayName}" },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${device.ipv4Address} • Cổng RTSP:${device.rtspPort.takeIf { it > 0 } ?: 554}",
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng", modifier = Modifier.size(18.dp))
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
                                            playDahuaNetSdk(selectedChannel, subStream = (selectedStreamIndex != 0))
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
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    videoViewRef = this
                                    setOnPreparedListener { mp ->
                                        isConnecting = false
                                        isPlaying = true
                                        errorMessage = null
                                        mp.start()
                                    }
                                    setOnErrorListener { _, what, extra ->
                                        isConnecting = false
                                        isPlaying = false
                                        errorMessage = "Bộ giải mã gốc Android không hỗ trợ định dạng này (Lỗi $what, $extra).\n(Do camera nén H.265/Smart Codec). Hãy bấm nút 'Mở bằng VLC' bên dưới để xem mượt mà."
                                        true
                                    }
                                    currentStream?.rtspUrl?.let { url ->
                                        try {
                                            setVideoURI(Uri.parse(url))
                                            start()
                                        } catch (_: Exception) {}
                                    }
                                }
                            },
                            update = { vv ->
                                videoViewRef = vv
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Loading State Overlay
                    if (isConnecting) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "Đang kết nối NetSDK..." else "Đang mở luồng RTSP...",
                                    color = Color.White,
                                    fontSize = 11.5.sp,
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
                                .background(Color.Black.copy(alpha = 0.80f))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(30.dp))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = err,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Normal,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            retryTrigger++
                                            if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                                playDahuaNetSdk(selectedChannel, subStream = (selectedStreamIndex != 0))
                                            } else {
                                                currentStream?.rtspUrl?.let { url ->
                                                    videoViewRef?.let { vv ->
                                                        try {
                                                            vv.stopPlayback()
                                                            vv.setVideoURI(Uri.parse(url))
                                                            vv.start()
                                                        } catch (_: Exception) {}
                                                    }
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Thử lại", fontSize = 10.5.sp)
                                    }

                                    currentStream?.let { st ->
                                        Button(
                                            onClick = {
                                                RtspHelper.openInExternalPlayer(
                                                    context = context,
                                                    rtspUrl = st.rtspUrl,
                                                    title = "${device.brand.displayName} - ${st.title}"
                                                )
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEA580C)),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.height(30.dp)
                                        ) {
                                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Mở bằng VLC", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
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
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Black.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "NetSDK • H.265/PlaySDK" else "RTSP • Live Stream",
                            color = Color(0xFF10B981),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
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

                    // MODE SWITCHER (For Dahua devices: Choose between NetSDK vs RTSP)
                    if (isDahuaHardware) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = playerMode == LivePlayerMode.DAHUA_NETSDK,
                                onClick = {
                                    playerMode = LivePlayerMode.DAHUA_NETSDK
                                    videoViewRef?.stopPlayback()
                                    retryTrigger++
                                },
                                label = { Text("Dahua NetSDK (Lõi SDK)", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.DeveloperBoard, contentDescription = null, modifier = Modifier.size(13.dp))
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
                                label = { Text("Luồng RTSP Chuẩn", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.Stream, contentDescription = null, modifier = Modifier.size(13.dp))
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // STREAM TYPE SELECTION CHIPS (Main Stream vs Sub Stream)
                    Text(
                        text = "Chọn luồng truyền hình ảnh:",
                        fontSize = 11.5.sp,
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
                                        playDahuaNetSdk(selectedChannel, subStream = (idx != 0))
                                    } else {
                                        videoViewRef?.let { vv ->
                                            try {
                                                isConnecting = true
                                                errorMessage = null
                                                vv.stopPlayback()
                                                vv.setVideoURI(Uri.parse(st.rtspUrl))
                                                vv.start()
                                            } catch (_: Exception) {}
                                        }
                                    }
                                },
                                label = {
                                    Text(
                                        text = if (idx == 0) "Luồng chính (Full HD)" else if (idx == 1) "Luồng phụ (Mượt mà)" else st.title,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (idx == 0) Icons.Default.HighQuality else Icons.Default.Speed,
                                        contentDescription = null,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            )
                        }
                    }

                    // NVR CHANNEL SELECTION (If Multi-channel recorder)
                    if (totalChannels > 1) {
                        Text(
                            text = "Kênh đầu ghi (${selectedChannel + 1}/$totalChannels):",
                            fontSize = 11.5.sp,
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
                                            playDahuaNetSdk(ch, subStream = (selectedStreamIndex != 0))
                                        }
                                    },
                                    label = { Text("CH ${ch + 1}", fontSize = 10.5.sp, fontWeight = if (isChSelected) FontWeight.Bold else FontWeight.Normal) }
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
                        Column(modifier = Modifier.padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Tài khoản", fontSize = 10.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Mật khẩu", fontSize = 10.sp) },
                                    singleLine = true,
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
                                        if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                            playDahuaNetSdk(selectedChannel, subStream = (selectedStreamIndex != 0))
                                        } else {
                                            currentStream?.rtspUrl?.let { url ->
                                                videoViewRef?.let { vv ->
                                                    try {
                                                        isConnecting = true
                                                        errorMessage = null
                                                        vv.stopPlayback()
                                                        vv.setVideoURI(Uri.parse(url))
                                                        vv.start()
                                                    } catch (_: Exception) {}
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.height(44.dp),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Tải lại", modifier = Modifier.size(15.dp))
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
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Sao chép link", fontSize = 10.5.sp)
                        }

                        // Button 2: Open External Player (VLC / MX Player)
                        Button(
                            onClick = {
                                currentStream?.rtspUrl?.let { url ->
                                    RtspHelper.openInExternalPlayer(
                                        context = context,
                                        rtspUrl = url,
                                        title = "${device.brand.displayName} - ${device.model}"
                                    )
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF97316)),
                            modifier = Modifier.weight(1.1f).height(34.dp),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Mở bằng VLC", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }

                        // Button 3: Playback (if Dahua and callback available)
                        if (onOpenPlayback != null && isDahuaHardware) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onOpenPlayback(selectedChannel)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6366F1)),
                                modifier = Modifier.weight(1f).height(34.dp),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Xem lại", fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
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
                                    .padding(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = st.rtspUrl,
                                    fontSize = 9.5.sp,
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
