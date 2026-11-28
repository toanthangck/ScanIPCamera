package com.scanipcamera.app.ui.components

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import com.scanipcamera.app.data.model.RtspHelper
import com.scanipcamera.app.data.model.RtspStreamInfo
import com.scanipcamera.app.data.player.DahuaLivePlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Trình phát trực tiếp camera sử dụng thư viện SDK lõi (NetSDK / PlaySDK).
 * Hỗ trợ chế độ xem toàn màn hình (Fullscreen) tự động xoay ngang, ẩn thanh điều hướng,
 * nút chuyển đổi luồng HD/SD siêu nhanh và hiển thị đầy đủ số Serial (SN).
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
        device.brand != DeviceBrand.HIKVISION &&
        device.brand != DeviceBrand.EZVIZ &&
        (device.brand == DeviceBrand.DAHUA ||
         device.brand == DeviceBrand.KBVISION ||
         device.brand == DeviceBrand.IMOU ||
         device.sdkPort == 37777)
    }

    var selectedChannel by remember { mutableIntStateOf(0) }
    var totalChannels by remember { mutableIntStateOf(if (device.channelCount > 0) device.channelCount else 1) }

    // Mặc định ban đầu dùng luồng phụ (SD: Sub-stream) để mở tức thì; có nút bấm chuyển sang luồng chính (HD: Main-stream)
    var isSubStream by remember { mutableStateOf(true) }

    val streams = remember(device, username, password, selectedChannel, isSubStream) {
        RtspHelper.generateStreams(device, username, password, channel = selectedChannel + 1)
    }
    val currentStream: RtspStreamInfo? = if (isSubStream && streams.size > 1) streams[1] else streams.firstOrNull()

    var isPlaying by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }

    val dahuaPlayer = remember { DahuaLivePlayerManager() }
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }

    // Trạng thái toàn màn hình (Fullscreen)
    var isFullscreen by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }

    // Chỉ một phiên đăng nhập/phát SDK tại một thời điểm (tránh rò rỉ login handle khi gọi chồng chéo)
    val sdkMutex = remember { Mutex() }
    val playJobState = remember { mutableStateOf<Job?>(null) }

    fun playSdkStream(channel: Int, subStream: Boolean) {
        val sv = surfaceViewRef ?: return
        isConnecting = true
        errorMessage = null

        playJobState.value?.cancel()
        playJobState.value = coroutineScope.launch {
          sdkMutex.withLock {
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
                val started = withContext(NonCancellable) { dahuaPlayer.startPlay(channel, subStream, sv) }
                if (!isActive) {
                    // Bị huỷ (đổi kênh / surface bị huỷ) trong lúc đang mở luồng: dừng luồng vừa mở
                    if (started) withContext(NonCancellable + Dispatchers.IO) { dahuaPlayer.stopPlay() }
                    return@withLock
                }
                isConnecting = false
                isPlaying = started
                if (!started) {
                    errorMessage = "Không thể phát kênh ${channel + 1} qua SDK lõi. Vui lòng kiểm tra mật khẩu hoặc thử mở bằng VLC."
                }
            }
          }
        }
    }

    // Đăng xuất SDK khi dialog rời khỏi composition (đóng, chuyển sang Xem lại, ...) - chạy nền, không chặn UI
    DisposableEffect(Unit) {
        onDispose {
            playJobState.value?.cancel()
            CoroutineScope(Dispatchers.IO).launch {
                sdkMutex.withLock { dahuaPlayer.logout() }
            }
        }
    }

    fun takeSnapshot() {
        coroutineScope.launch {
            try {
                val appDir = mediaOutputDir(context, Environment.DIRECTORY_PICTURES)
                if (!appDir.exists()) appDir.mkdirs()
                val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                val file = File(appDir, "LIVE_${device.ipv4Address.replace('.', '_')}_CH${selectedChannel + 1}_$timeStamp.jpg")
                val success = withContext(Dispatchers.IO) { dahuaPlayer.captureSnapshot(file) }
                if (success) {
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/jpeg"), null)
                    Toast.makeText(context, "Đã lưu ảnh: ${file.name}", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Không thể chụp ảnh từ SDK", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi chụp ảnh: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Tự động kích hoạt phát khi thay đổi kênh, chế độ HD/SD hoặc nhấn thử lại
    LaunchedEffect(selectedChannel, isSubStream, retryTrigger) {
        surfaceViewRef?.let {
            playSdkStream(selectedChannel, isSubStream)
        }
    }

    // Tự động ẩn thanh công cụ sau 4s khi đang ở chế độ toàn màn hình
    LaunchedEffect(isFullscreen, showControls, isPlaying) {
        if (isFullscreen && showControls && isPlaying) {
            delay(4000)
            showControls = false
        }
    }

    // Xử lý xoay màn hình và ẩn thanh hệ thống khi bật/tắt toàn màn hình
    val activity = remember(context) { context.findActivity() }
    val view = LocalView.current

    DisposableEffect(isFullscreen) {
        val window = activity?.window
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window

        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            window?.let { win ->
                val controller = WindowCompat.getInsetsController(win, win.decorView)
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            dialogWindow?.let { win ->
                val controller = WindowCompat.getInsetsController(win, view)
                controller.hide(WindowInsetsCompat.Type.systemBars())
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window?.let { win ->
                val controller = WindowCompat.getInsetsController(win, win.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
            dialogWindow?.let { win ->
                val controller = WindowCompat.getInsetsController(win, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }

        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window?.let { win ->
                val controller = WindowCompat.getInsetsController(win, win.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
            dialogWindow?.let { win ->
                val controller = WindowCompat.getInsetsController(win, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Nhấn phím Back khi đang ở Fullscreen sẽ thoát Fullscreen về dialog dọc thay vì đóng dialog
    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    Dialog(
        onDismissRequest = {
            // Việc dừng phát / đăng xuất SDK được xử lý trong DisposableEffect (chạy nền)
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = !isFullscreen
        )
    ) {
        Surface(
            modifier = if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxWidth(0.96f)
                    .fillMaxHeight(0.92f)
                    .clip(shapes.large)
            },
            shape = if (isFullscreen) RectangleShape else shapes.large,
            color = if (isFullscreen) Color.Black else colorScheme.surface,
            tonalElevation = if (isFullscreen) 0.dp else 4.dp,
            border = if (isFullscreen) null else BorderStroke(1.dp, colorScheme.outlineVariant)
        ) {
            if (isFullscreen) {
                // ==================== BỐ CỤC TOÀN MÀN HÌNH (FULLSCREEN) ====================
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            showControls = !showControls
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(h: SurfaceHolder) {
                                        surfaceViewRef = this@apply
                                        playSdkStream(selectedChannel, isSubStream)
                                    }
                                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, h1: Int) {}
                                    override fun surfaceDestroyed(h: SurfaceHolder) {
                                        // Chỉ dừng khi surface bị huỷ là surface đang phát (tránh dừng nhầm khi chuyển Fullscreen)
                                        if (surfaceViewRef === this@apply) {
                                            surfaceViewRef = null
                                            playJobState.value?.cancel()
                                            // Nếu đang mở luồng, job bị huỷ sẽ tự dừng luồng sau khi startPlay trả về
                                            if (sdkMutex.tryLock()) {
                                                try { dahuaPlayer.stopPlay() } finally { sdkMutex.unlock() }
                                            }
                                        }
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
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(32.dp))
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = if (!isSubStream) "Đang tải luồng chính HD..." else "Đang tải luồng trực tiếp...",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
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
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = colorScheme.error, modifier = Modifier.size(36.dp))
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = err,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = { retryTrigger++ },
                                        shape = shapes.small,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Thử lại", style = MaterialTheme.typography.labelMedium)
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
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Mở VLC", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Floating Controls Overlay (Top bar & Quick action buttons)
                    AnimatedVisibility(
                        visible = showControls,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Top Bar Overlay
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent)
                                        )
                                    )
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    IconButton(
                                        onClick = { isFullscreen = false },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Thoát toàn màn hình",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Surface(
                                        shape = shapes.extraSmall,
                                        color = device.brand.badgeColor
                                    ) {
                                        Text(
                                            text = device.brand.displayName.uppercase(),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${device.model.ifBlank { "Camera" }} • ${device.ipv4Address}${if (device.serialNumber.isNotBlank()) " • SN: ${device.serialNumber}" else ""}",
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                // Right Controls in Top Bar: Channel Selector + HD/SD Switcher + Snapshot + Reload + Exit Fullscreen
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (totalChannels > 1) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            (0 until totalChannels).forEach { ch ->
                                                val isSelected = selectedChannel == ch
                                                Surface(
                                                    shape = shapes.small,
                                                    color = if (isSelected) colorScheme.primary else Color.Black.copy(alpha = 0.6f),
                                                    border = BorderStroke(1.dp, if (isSelected) colorScheme.primary else Color.White.copy(alpha = 0.4f)),
                                                    modifier = Modifier.clickable {
                                                        selectedChannel = ch
                                                        retryTrigger++
                                                    }
                                                ) {
                                                    Text(
                                                        text = "CH ${ch + 1}",
                                                        color = Color.White,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Nút chuyển đổi SD / HD trong chế độ toàn màn hình
                                    Surface(
                                        onClick = {
                                            isSubStream = !isSubStream
                                            retryTrigger++
                                            Toast.makeText(
                                                context,
                                                if (!isSubStream) "Đã chuyển sang luồng chính HD" else "Đã chuyển sang luồng phụ SD",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        shape = shapes.small,
                                        color = if (!isSubStream) colorScheme.primary else Color.Black.copy(alpha = 0.6f),
                                        border = BorderStroke(1.dp, if (!isSubStream) colorScheme.primary else Color.White.copy(alpha = 0.5f))
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (!isSubStream) Icons.Default.HighQuality else Icons.Default.Sd,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(
                                                text = if (!isSubStream) "HD" else "SD",
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }

                                    // Snapshot button
                                    IconButton(
                                        onClick = { takeSnapshot() },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CameraAlt,
                                            contentDescription = "Chụp ảnh",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }

                                    // Refresh button
                                    IconButton(
                                        onClick = { retryTrigger++ },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = "Tải lại",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }

                                    // Exit Fullscreen button
                                    IconButton(
                                        onClick = { isFullscreen = false },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FullscreenExit,
                                            contentDescription = "Thu nhỏ",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            // Bottom Hint Overlay
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(16.dp),
                                shape = shapes.small,
                                color = Color.Black.copy(alpha = 0.6f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.TouchApp,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Chạm màn hình để ẩn/hiện công cụ",
                                        color = Color.White.copy(alpha = 0.8f),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // ==================== BỐ CỤC DẠNG CỬA SỔ (WINDOWED DIALOG) ====================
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
                                    text = "${device.ipv4Address} • SDK: ${if (device.sdkPort > 0) device.sdkPort else (if (device.brand == DeviceBrand.HIKVISION || device.brand == DeviceBrand.EZVIZ) 8000 else 37777)}${if (device.serialNumber.isNotBlank()) " • SN: ${device.serialNumber}" else ""}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        IconButton(
                            onClick = {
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
                                    holder.addCallback(object : SurfaceHolder.Callback {
                                        override fun surfaceCreated(h: SurfaceHolder) {
                                            surfaceViewRef = this@apply
                                            playSdkStream(selectedChannel, isSubStream)
                                        }
                                        override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, h1: Int) {}
                                        override fun surfaceDestroyed(h: SurfaceHolder) {
                                            // Chỉ dừng khi surface bị huỷ là surface đang phát (tránh dừng nhầm khi chuyển Fullscreen)
                                            if (surfaceViewRef === this@apply) {
                                                surfaceViewRef = null
                                                playJobState.value?.cancel()
                                                // Nếu đang mở luồng, job bị huỷ sẽ tự dừng luồng sau khi startPlay trả về
                                                if (sdkMutex.tryLock()) {
                                                    try { dahuaPlayer.stopPlay() } finally { sdkMutex.unlock() }
                                                }
                                            }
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
                                        text = if (!isSubStream) "Đang kết nối luồng chính HD..." else "Đang kết nối SDK lõi...",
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

                        // Overlay điều khiển ở góc dưới bên phải màn hình video: Nút SD/HD + Nút Toàn màn hình
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Nút chuyển đổi SD / HD
                            Surface(
                                onClick = {
                                    isSubStream = !isSubStream
                                    retryTrigger++
                                    Toast.makeText(
                                        context,
                                        if (!isSubStream) "Chuyển sang luồng chính (HD)" else "Chuyển sang luồng phụ (SD)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                shape = shapes.small,
                                color = if (!isSubStream) colorScheme.primary else Color.Black.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, if (!isSubStream) colorScheme.primary else Color.White.copy(alpha = 0.5f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (!isSubStream) Icons.Default.HighQuality else Icons.Default.Sd,
                                        contentDescription = "Chất lượng hình ảnh",
                                        tint = Color.White,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text(
                                        text = if (!isSubStream) "HD" else "SD",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 10.sp
                                    )
                                }
                            }

                            // Nút Toàn màn hình nhanh
                            IconButton(
                                onClick = { isFullscreen = true },
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fullscreen,
                                    contentDescription = "Toàn màn hình",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // 3. CONTROLS (Thân cuộn nội dung)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {

                        // KÊNH ĐẦU GHI (NVR CHANNEL SELECTION - Nếu là đầu ghi nhiều kênh)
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

                        // KHỐI NHẬP TÀI KHOẢN & MẬT KHẨU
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

                        // THANH NÚT THAO TÁC (ACTION TOOLBAR)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Nút 1: Toàn màn hình
                            Button(
                                onClick = { isFullscreen = true },
                                modifier = Modifier.weight(1.1f).height(34.dp),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.Fullscreen, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("Toàn màn hình", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }

                            // Nút 2: Chuyển đổi HD / SD
                            FilledTonalButton(
                                onClick = {
                                    isSubStream = !isSubStream
                                    retryTrigger++
                                    Toast.makeText(
                                        context,
                                        if (!isSubStream) "Chuyển sang luồng chính (HD)" else "Chuyển sang luồng phụ (SD)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                colors = if (!isSubStream) {
                                    ButtonDefaults.filledTonalButtonColors(
                                        containerColor = colorScheme.primary,
                                        contentColor = colorScheme.onPrimary
                                    )
                                } else ButtonDefaults.filledTonalButtonColors(),
                                modifier = Modifier.weight(0.95f).height(34.dp),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = if (!isSubStream) Icons.Default.HighQuality else Icons.Default.Sd,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Text(
                                    text = if (!isSubStream) "Chuẩn HD" else "Chuyển HD",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Nút 3: Mở VLC ngoài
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
                                modifier = Modifier.weight(0.9f).height(34.dp),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.PlayCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("Mở VLC", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }

                            // Nút 4: Xem lại (Nếu thiết bị là Dahua/KBVision/Imou và có hàm gọi)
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
                                    modifier = Modifier.weight(0.9f).height(34.dp),
                                    shape = shapes.small,
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(modifier = Modifier.width(2.dp))
                                    Text("Xem lại", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                }
                            }

                            // Nút 5: Sao chép link RTSP
                            OutlinedButton(
                                onClick = {
                                    currentStream?.rtspUrl?.let { url ->
                                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cb.setPrimaryClip(ClipData.newPlainText("RTSP URL", url))
                                        Toast.makeText(context, "Đã sao chép link RTSP", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.height(34.dp),
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Sao chép link", modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Thư mục lưu ảnh/video. Android 11+ (R) cho phép ghi trực tiếp vào thư mục công khai;
 * các bản cũ hơn (không có quyền ghi bộ nhớ ngoài / scoped storage API 29) dùng thư mục riêng của ứng dụng.
 */
internal fun mediaOutputDir(context: Context, type: String): File {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        File(Environment.getExternalStoragePublicDirectory(type), "ScanIPCamera")
    } else {
        File(context.getExternalFilesDir(type) ?: context.filesDir, "ScanIPCamera")
    }
}

/**
 * Helper tìm Activity từ Context một cách an toàn
 */
private fun Context.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
