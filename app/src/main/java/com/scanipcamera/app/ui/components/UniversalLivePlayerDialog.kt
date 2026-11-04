package com.scanipcamera.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.SurfaceView
import android.widget.Toast
import androidx.annotation.OptIn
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
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.RtspHelper
import com.scanipcamera.app.data.model.RtspStreamInfo
import com.scanipcamera.app.data.player.DahuaLivePlayerManager
import kotlinx.coroutines.launch

enum class LivePlayerMode {
    DAHUA_NETSDK,
    EXOPLAYER_RTSP
}

@OptIn(UnstableApi::class)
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

    // Default player mode: Dahua NetSDK for Dahua hardware, ExoPlayer RTSP for all other cameras
    var playerMode by remember {
        mutableStateOf(if (isDahuaHardware) LivePlayerMode.DAHUA_NETSDK else LivePlayerMode.EXOPLAYER_RTSP)
    }

    var selectedChannel by remember { mutableIntStateOf(0) }
    var totalChannels by remember { mutableIntStateOf(if (device.channelCount > 0) device.channelCount else 1) }

    val streams = remember(device, username, password, selectedChannel) {
        RtspHelper.generateStreams(device, username, password, channel = selectedChannel + 1)
    }

    // Default to Sub-stream (index 1) for mobile smoothness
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

    // Google ExoPlayer Media3 instance with H.264/H.265 RTSP over TCP
    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    // Listen to ExoPlayer lifecycle & events
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        isConnecting = true
                        errorMessage = null
                    }
                    Player.STATE_READY -> {
                        isConnecting = false
                        isPlaying = true
                        errorMessage = null
                    }
                    Player.STATE_ENDED -> {
                        isPlaying = false
                        isConnecting = false
                    }
                    Player.STATE_IDLE -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isConnecting = false
                isPlaying = false
                errorMessage = "Không thể phát luồng RTSP (${error.errorCodeName}). Vui lòng kiểm tra tài khoản/mật khẩu hoặc thử luồng phụ."
            }
        }
        exoPlayer.addListener(listener)

        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.release()
            try {
                dahuaPlayer.logout()
            } catch (_: Exception) {}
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

    // Auto-update ExoPlayer stream when RTSP URL or trigger changes
    LaunchedEffect(currentStream?.rtspUrl, retryTrigger, playerMode) {
        if (playerMode == LivePlayerMode.EXOPLAYER_RTSP) {
            val url = currentStream?.rtspUrl
            if (!url.isNullOrBlank()) {
                isConnecting = true
                errorMessage = null
                isPlaying = false

                try {
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()

                    val mediaSource = RtspMediaSource.Factory()
                        .setForceUseRtpTcp(true) // Force TCP for reliable streaming without UDP packet loss
                        .setTimeoutMs(10000)
                        .createMediaSource(MediaItem.fromUri(url))

                    exoPlayer.setMediaSource(mediaSource)
                    exoPlayer.prepare()
                    exoPlayer.play()
                } catch (e: Exception) {
                    isConnecting = false
                    isPlaying = false
                    errorMessage = "Lỗi khởi tạo ExoPlayer: ${e.message}"
                }
            }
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
                .clip(RoundedCornerShape(12.dp)),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {

                // 1. TOP HEADER BAR
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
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
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.5.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = device.model.ifBlank { "Camera ${device.brand.displayName}" },
                                fontWeight = FontWeight.Black,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${device.ipv4Address} • Cổng RTSP:${device.rtspPort.takeIf { it > 0 } ?: 554}",
                                fontSize = 10.sp,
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
                        // Google ExoPlayer PlayerView (H.264 & H.265 RTSP)
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = exoPlayer
                                    useController = false
                                }
                            },
                            update = { pv ->
                                pv.player = exoPlayer
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Loading State Overlay
                    if (isConnecting) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.50f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                                Spacer(modifier = Modifier.height(5.dp))
                                Text(
                                    text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "Đang kết nối NetSDK..." else "Đang mở luồng ExoPlayer H.265/H.264...",
                                    color = Color.White,
                                    fontSize = 11.sp,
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
                                .background(Color.Black.copy(alpha = 0.82f))
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(28.dp))
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = err,
                                    color = Color.White,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Normal,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { retryTrigger++ },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(12.dp))
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text("Thử lại", fontSize = 10.sp)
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
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(12.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text("Mở VLC", fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
                            text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "NetSDK • PlaySDK" else "ExoPlayer • RTSP/H.265",
                            color = Color(0xFF10B981),
                            fontSize = 8.sp,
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
                        .padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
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
                                    exoPlayer.stop()
                                    retryTrigger++
                                },
                                label = { Text("Dahua NetSDK (Lõi SDK)", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.DeveloperBoard, contentDescription = null, modifier = Modifier.size(13.dp))
                                },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = playerMode == LivePlayerMode.EXOPLAYER_RTSP,
                                onClick = {
                                    playerMode = LivePlayerMode.EXOPLAYER_RTSP
                                    dahuaPlayer.stopPlay()
                                    retryTrigger++
                                },
                                label = { Text("ExoPlayer RTSP (Google)", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) },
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
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                                    }
                                },
                                label = {
                                    Text(
                                        text = if (idx == 0) "Luồng chính (Full HD)" else if (idx == 1) "Luồng phụ (Mượt mà)" else st.title,
                                        fontSize = 10.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (idx == 0) Icons.Default.HighQuality else Icons.Default.Speed,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            )
                        }
                    }

                    // NVR CHANNEL SELECTION (If Multi-channel recorder)
                    if (totalChannels > 1) {
                        Text(
                            text = "Kênh đầu ghi (${selectedChannel + 1}/$totalChannels):",
                            fontSize = 11.sp,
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
                                    label = { Text("CH ${ch + 1}", fontSize = 10.sp, fontWeight = if (isChSelected) FontWeight.Bold else FontWeight.Normal) }
                                )
                            }
                        }
                    }

                    // CREDENTIALS INPUT ROW
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f)),
                        shape = RoundedCornerShape(7.dp)
                    ) {
                        Column(modifier = Modifier.padding(7.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = { username = it },
                                    label = { Text("Tài khoản", fontSize = 9.5.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text("Mật khẩu", fontSize = 9.5.sp) },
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
                                        }
                                    },
                                    modifier = Modifier.height(42.dp),
                                    shape = RoundedCornerShape(6.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Tải lại", modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    }

                    // ACTION BUTTON TOOLBAR
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                            modifier = Modifier.weight(1f).height(32.dp),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(12.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Sao chép link", fontSize = 10.sp)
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
                            modifier = Modifier.weight(1.1f).height(32.dp),
                            shape = RoundedCornerShape(6.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Mở bằng VLC", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }

                        // Button 3: Playback (if Dahua and callback available)
                        if (onOpenPlayback != null && isDahuaHardware) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onOpenPlayback(selectedChannel)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6366F1)),
                                modifier = Modifier.weight(1f).height(32.dp),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Xem lại", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // RTSP URL Display snippet
                    currentStream?.let { st ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(5.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = st.rtspUrl,
                                    fontSize = 9.sp,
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
