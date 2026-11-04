package com.scanipcamera.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.SurfaceView
import android.widget.Toast
import androidx.annotation.OptIn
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
import com.scanipcamera.app.ui.theme.SuccessGreen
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

    // Mặc định Dahua NetSDK cho thiết bị Dahua, ExoPlayer RTSP cho camera khác
    var playerMode by remember {
        mutableStateOf(if (isDahuaHardware) LivePlayerMode.DAHUA_NETSDK else LivePlayerMode.EXOPLAYER_RTSP)
    }

    var selectedChannel by remember { mutableIntStateOf(0) }
    var totalChannels by remember { mutableIntStateOf(if (device.channelCount > 0) device.channelCount else 1) }

    val streams = remember(device, username, password, selectedChannel) {
        RtspHelper.generateStreams(device, username, password, channel = selectedChannel + 1)
    }

    var selectedStreamIndex by remember { mutableIntStateOf(if (streams.size > 1) 1 else 0) }
    val currentStream: RtspStreamInfo? = streams.getOrNull(selectedStreamIndex) ?: streams.firstOrNull()

    var isPlaying by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }

    val dahuaPlayer = remember { DahuaLivePlayerManager() }
    var dahuaSurfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }

    val exoPlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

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

    fun playDahuaNetSdk(channel: Int, subStream: Boolean) {
        val sv = dahuaSurfaceViewRef ?: return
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
                    errorMessage = loginRes.exceptionOrNull()?.message ?: "Đăng nhập NetSDK thất bại"
                    false
                }
            } else true

            if (loggedIn) {
                val started = dahuaPlayer.startPlay(channel, subStream, sv)
                isConnecting = false
                isPlaying = started
                if (!started) {
                    errorMessage = "Không thể mở luồng phát NetSDK (CH ${channel + 1}). Thử đổi sang chế độ RTSP."
                }
            }
        }
    }

    // Kích hoạt phát video khi thay đổi stream, channel hoặc retry
    LaunchedEffect(playerMode, selectedChannel, selectedStreamIndex, retryTrigger) {
        if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
            exoPlayer.stop()
            dahuaSurfaceViewRef?.let {
                playDahuaNetSdk(selectedChannel, subStream = (selectedStreamIndex != 0))
            }
        } else {
            dahuaPlayer.stopPlay()
            val stream = currentStream
            if (stream == null) {
                errorMessage = "Không có đường dẫn RTSP phù hợp"
                isConnecting = false
            } else {
                isConnecting = true
                errorMessage = null
                try {
                    val mediaItem = MediaItem.fromUri(stream.rtspUrl)
                    val mediaSource = RtspMediaSource.Factory()
                        .setForceUseRtpTcp(true)
                        .setTimeoutMs(8000)
                        .createMediaSource(mediaItem)

                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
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

    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    Dialog(
        onDismissRequest = onDismiss,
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
                                text = "${device.ipv4Address} • RTSP:${device.rtspPort.takeIf { it > 0 } ?: 554}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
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

                // 2. VIDEO DISPLAY CONTAINER (16:9 Aspect Ratio)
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
                        // Google ExoPlayer PlayerView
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
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "Đang kết nối NetSDK..." else "Đang mở luồng ExoPlayer H.265/H.264...",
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
                                            Text("Mở VLC", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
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
                            text = if (playerMode == LivePlayerMode.DAHUA_NETSDK) "NetSDK • PlaySDK" else "ExoPlayer • RTSP/H.265",
                            color = SuccessGreen,
                            style = MaterialTheme.typography.labelSmall,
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
                                    exoPlayer.stop()
                                    retryTrigger++
                                },
                                shape = shapes.small,
                                label = { Text("Dahua NetSDK (Lõi SDK)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) },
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
                                shape = shapes.small,
                                label = { Text("ExoPlayer RTSP (Google)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.Stream, contentDescription = null, modifier = Modifier.size(13.dp))
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // STREAM TYPE SELECTION CHIPS
                    Text(
                        text = "Chọn luồng truyền hình ảnh:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurfaceVariant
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
                                    }
                                },
                                shape = shapes.small,
                                label = {
                                    Text(
                                        text = if (idx == 0) "Luồng chính (Full HD)" else if (idx == 1) "Luồng phụ (Mượt mà)" else st.title,
                                        style = MaterialTheme.typography.labelSmall,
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
                                        if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                            playDahuaNetSdk(ch, subStream = (selectedStreamIndex != 0))
                                        }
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
                                        if (playerMode == LivePlayerMode.DAHUA_NETSDK && isDahuaHardware) {
                                            playDahuaNetSdk(selectedChannel, subStream = (selectedStreamIndex != 0))
                                        }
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
                            modifier = Modifier.weight(1f).height(32.dp),
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(13.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Sao chép", style = MaterialTheme.typography.labelSmall)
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
                            modifier = Modifier.weight(1.1f).height(32.dp),
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Mở bằng VLC", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }

                        // Button 3: Playback (if Dahua and callback available)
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
                                modifier = Modifier.weight(1f).height(32.dp),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Xem lại", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // RTSP URL Display snippet
                    currentStream?.let { st ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = shapes.extraSmall,
                            color = colorScheme.surfaceContainerHigh,
                            border = BorderStroke(0.6.dp, colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = st.rtspUrl,
                                    style = MaterialTheme.typography.labelSmall,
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
