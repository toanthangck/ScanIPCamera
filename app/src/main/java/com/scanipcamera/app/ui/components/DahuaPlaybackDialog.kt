package com.scanipcamera.app.ui.components

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.company.NetSDK.NET_TIME
import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.player.DahuaPlaybackManager
import com.scanipcamera.app.ui.theme.SuccessGreen
import com.scanipcamera.app.ui.theme.WarningAmber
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
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun DahuaPlaybackDialog(
    device: CameraDevice,
    defaultUser: String = "admin",
    defaultPassword: String = "",
    initialChannel: Int = 0,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val playbackManager = remember { DahuaPlaybackManager() }

    var username by remember { mutableStateOf(defaultUser) }
    var password by remember { mutableStateOf(defaultPassword) }

    var totalChannels by remember { mutableIntStateOf(if (device.channelCount > 0) device.channelCount else 1) }
    var selectedChannel by remember { mutableIntStateOf(initialChannel) }

    // Date state (default today)
    val now = Calendar.getInstance()
    var selectedYear by remember { mutableIntStateOf(now.get(Calendar.YEAR)) }
    var selectedMonth by remember { mutableIntStateOf(now.get(Calendar.MONTH) + 1) }
    var selectedDay by remember { mutableIntStateOf(now.get(Calendar.DAY_OF_MONTH)) }

    // Recorded days calendar state
    var recordedDays by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var isLoadingCalendar by remember { mutableStateOf(false) }
    var showCalendar by remember { mutableStateOf(true) }

    // Current seek time in seconds of day (0..86399)
    var currentSecOfDay by remember { mutableIntStateOf(now.get(Calendar.HOUR_OF_DAY) * 3600 + now.get(Calendar.MINUTE) * 60) }
    var isDraggingSlider by remember { mutableStateOf(false) }

    var isConnecting by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var currentSpeedText by remember { mutableStateOf("1x") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }

    // Download state
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var downloadStatusText by remember { mutableStateOf<String?>(null) }

    fun formatTime(sec: Int): String {
        val s = sec.coerceIn(0, 86399)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sc = s % 60
        return "%02d:%02d:%02d".format(h, m, sc)
    }

    fun makeNetTime(hour: Int, min: Int, sec: Int): NET_TIME {
        return NET_TIME().apply {
            setTime(
                selectedYear.toLong(),
                selectedMonth.toLong(),
                selectedDay.toLong(),
                hour.toLong(),
                min.toLong(),
                sec.toLong()
            )
        }
    }

    // Chỉ một thao tác đăng nhập/phát SDK tại một thời điểm (tránh rò rỉ handle khi gọi chồng chéo)
    val sdkMutex = remember { Mutex() }
    val playJobState = remember { mutableStateOf<Job?>(null) }

    fun startPlaybackFromCurrentTime() {
        val sv = surfaceViewRef ?: return
        isConnecting = true
        errorMessage = null
        isPaused = false
        currentSpeedText = "1x"

        playJobState.value?.cancel()
        playJobState.value = coroutineScope.launch {
          sdkMutex.withLock {
            val port = if (device.sdkPort > 0) device.sdkPort else 37777
            val loggedIn = if (!playbackManager.isLoggedIn) {
                val loginRes = playbackManager.login(device.ipv4Address, port, username, password)
                if (loginRes.isSuccess) {
                    totalChannels = maxOf(loginRes.getOrDefault(1), totalChannels)
                    true
                } else {
                    isConnecting = false
                    isPlaying = false
                    errorMessage = loginRes.exceptionOrNull()?.message ?: "Đăng nhập thất bại"
                    false
                }
            } else true

            if (loggedIn) {
                val startH = currentSecOfDay / 3600
                val startM = (currentSecOfDay % 3600) / 60
                val startS = currentSecOfDay % 60

                val startTime = makeNetTime(startH, startM, startS)
                val endTime = makeNetTime(23, 59, 59)

                val ok = withContext(NonCancellable) {
                    playbackManager.startPlayback(selectedChannel, startTime, endTime, sv)
                }
                if (!isActive) {
                    // Bị huỷ (tua / đổi ngày / surface bị huỷ) trong lúc đang mở: dừng phiên vừa mở
                    if (ok) withContext(NonCancellable) { playbackManager.stopPlayback() }
                    return@withLock
                }
                isConnecting = false
                isPlaying = ok
                if (!ok) {
                    errorMessage = "Không có video ngày %02d/%02d/%04d lúc %s (CH %d)".format(
                        selectedDay, selectedMonth, selectedYear, formatTime(currentSecOfDay), selectedChannel + 1
                    )
                }
            }
          }
        }
    }

    // Đăng xuất SDK khi dialog rời khỏi composition - chạy nền, không chặn UI
    DisposableEffect(Unit) {
        onDispose {
            playJobState.value?.cancel()
            CoroutineScope(Dispatchers.IO).launch {
                sdkMutex.withLock { playbackManager.logoutSync() }
            }
        }
    }

    // Auto query calendar on month or channel change.
    // Chạy trực tiếp trong LaunchedEffect để truy vấn cũ bị huỷ khi đổi tháng/kênh (tránh kết quả về sai thứ tự)
    LaunchedEffect(selectedYear, selectedMonth, selectedChannel) {
        isLoadingCalendar = true
        val port = if (device.sdkPort > 0) device.sdkPort else 37777
        val days = playbackManager.queryRecordedDaysInMonth(
            ip = device.ipv4Address,
            port = port,
            username = username,
            password = password,
            channel = selectedChannel,
            year = selectedYear,
            month = selectedMonth
        )
        recordedDays = days
        isLoadingCalendar = false
    }

    // Keep updating currentSecOfDay while playing (theo thời gian OSD thực của luồng để đúng khi tua nhanh/chậm)
    LaunchedEffect(isPlaying, isPaused, isDraggingSlider) {
        while (isPlaying && !isPaused && !isDraggingSlider) {
            delay(1000)
            val osd = playbackManager.getOsdTime()
            val osdSec = osd?.takeIf { it.dwYear > 0 }?.let { (it.dwHour * 3600 + it.dwMinute * 60 + it.dwSecond).toInt() }
            currentSecOfDay = if (osdSec != null && osdSec in 0..86399) {
                osdSec
            } else {
                (currentSecOfDay + 1).coerceAtMost(86399)
            }
        }
    }

    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    Dialog(
        onDismissRequest = {
            // Dừng phát / đăng xuất được xử lý trong DisposableEffect (chạy nền)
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
                            color = colorScheme.tertiary
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = colorScheme.onTertiary,
                                modifier = Modifier
                                    .padding(4.dp)
                                    .size(14.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "Xem lại ghi hình: ${device.ipv4Address}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                text = "Ngày: %02d/%02d/%04d • Đang phát: %s".format(
                                    selectedDay, selectedMonth, selectedYear, formatTime(currentSecOfDay)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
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

                // 2. VIDEO DISPLAY CONTAINER (Fixed Video Box, Height 150dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) {
                                        surfaceViewRef = this@apply
                                        startPlaybackFromCurrentTime()
                                    }

                                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

                                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                                        if (surfaceViewRef === this@apply) surfaceViewRef = null
                                        playJobState.value?.cancel()
                                        // Nếu đang mở phiên phát, job bị huỷ sẽ tự dừng sau khi startPlayback trả về
                                        if (sdkMutex.tryLock()) {
                                            try { playbackManager.stopPlaybackSync() } finally { sdkMutex.unlock() }
                                        }
                                    }
                                })
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Overlay when connecting or error
                    if (isConnecting) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Đang tải dữ liệu ghi hình...",
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else if (errorMessage != null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Text(
                                text = errorMessage ?: "",
                                color = Color.White,
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Button(
                                onClick = { startPlaybackFromCurrentTime() },
                                shape = shapes.small,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Thử lại", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                // 3. SCROLLABLE CONTROLS & CALENDAR
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Timeline Seekbar (Thu gọn, tinh tế theo chuẩn NiA)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Schedule, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = formatTime(currentSecOfDay),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = colorScheme.primary
                                )
                            }
                            Text(
                                text = "23:59:59 (24h)",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = colorScheme.onSurfaceVariant
                            )
                        }

                        Slider(
                            value = currentSecOfDay.toFloat(),
                            onValueChange = {
                                isDraggingSlider = true
                                currentSecOfDay = it.toInt()
                            },
                            onValueChangeFinished = {
                                isDraggingSlider = false
                                startPlaybackFromCurrentTime()
                            },
                            valueRange = 0f..86399f,
                            colors = SliderDefaults.colors(
                                thumbColor = colorScheme.primary,
                                activeTrackColor = colorScheme.primary,
                                inactiveTrackColor = colorScheme.outlineVariant.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp)
                        )
                    }

                    // Playback Control Buttons (Pause/Play, Fast, Slow, Snapshot, Download)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Play / Pause
                        FilledTonalIconButton(
                            onClick = {
                                if (isPlaying) {
                                    val nextPause = !isPaused
                                    isPaused = nextPause
                                    coroutineScope.launch {
                                        playbackManager.pause(nextPause)
                                    }
                                } else {
                                    startPlaybackFromCurrentTime()
                                }
                            },
                            shape = shapes.small,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = if (isPaused || !isPlaying) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (isPaused) "Phát" else "Tạm dừng",
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Slow 1/2x
                        FilledTonalButton(
                            onClick = {
                                coroutineScope.launch {
                                    if (playbackManager.slowMotion()) {
                                        currentSpeedText = "1/2x"
                                    }
                                }
                            },
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text("1/2x", style = MaterialTheme.typography.labelSmall)
                        }

                        // Normal 1x
                        FilledTonalButton(
                            onClick = {
                                surfaceViewRef?.let { sv ->
                                    coroutineScope.launch {
                                        if (playbackManager.normalSpeed(sv)) {
                                            currentSpeedText = "1x"
                                        }
                                    }
                                }
                            },
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Text(currentSpeedText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }

                        // Fast 2x/4x
                        FilledTonalButton(
                            onClick = {
                                coroutineScope.launch {
                                    if (playbackManager.fastForward()) {
                                        currentSpeedText = if (currentSpeedText == "2x") "4x" else "2x"
                                    }
                                }
                            },
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.height(28.dp)
                        ) {
                            Icon(Icons.Default.FastForward, contentDescription = "Tua nhanh", modifier = Modifier.size(13.dp))
                        }

                        // Snapshot
                        FilledTonalIconButton(
                            onClick = {
                                coroutineScope.launch {
                                    val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                    val storageDir = mediaOutputDir(context, Environment.DIRECTORY_PICTURES)
                                    val picFile = File(storageDir, "Playback_${device.ipv4Address}_${timeStamp}.jpg")
                                    val ok = playbackManager.captureSnapshot(picFile)
                                    if (ok) {
                                        MediaScannerConnection.scanFile(context, arrayOf(picFile.absolutePath), arrayOf("image/jpeg"), null)
                                        Toast.makeText(context, "Đã lưu ảnh xem lại: ${picFile.name}", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Chụp ảnh xem lại thất bại", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            shape = shapes.small,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = "Chụp ảnh", modifier = Modifier.size(16.dp))
                        }

                        // Download Segment
                        FilledTonalButton(
                            onClick = {
                                if (isDownloading) {
                                    playbackManager.stopDownload()
                                    isDownloading = false
                                    downloadStatusText = "Đã hủy tải video"
                                } else {
                                    isDownloading = true
                                    downloadProgress = 0
                                    downloadStatusText = "Đang tải đoạn video..."

                                    val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                    val moviesDir = mediaOutputDir(context, Environment.DIRECTORY_MOVIES)
                                    val recFile = File(moviesDir, "Record_CH${selectedChannel + 1}_${timeStamp}.dav")

                                    val startH = currentSecOfDay / 3600
                                    val startM = (currentSecOfDay % 3600) / 60
                                    val startS = currentSecOfDay % 60
                                    val endSec = minOf(currentSecOfDay + 300, 86399)
                                    val endH = endSec / 3600
                                    val endM = (endSec % 3600) / 60
                                    val endS = endSec % 60

                                    val sTime = makeNetTime(startH, startM, startS)
                                    val eTime = makeNetTime(endH, endM, endS)

                                    playbackManager.startDownload(
                                        channel = selectedChannel,
                                        startTime = sTime,
                                        endTime = eTime,
                                        outputFile = recFile,
                                        onProgress = { pct -> downloadProgress = pct },
                                        onFinished = { success, msg ->
                                            isDownloading = false
                                            downloadStatusText = msg
                                            if (success) {
                                                MediaScannerConnection.scanFile(context, arrayOf(recFile.absolutePath), null, null)
                                                Toast.makeText(context, "Đã tải video: ${recFile.name}", Toast.LENGTH_LONG).show()
                                            } else {
                                                Toast.makeText(context, msg ?: "Lỗi tải video", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                }
                            },
                            shape = shapes.small,
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            modifier = Modifier.height(28.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (isDownloading) colorScheme.errorContainer else colorScheme.primaryContainer,
                                contentColor = if (isDownloading) colorScheme.onErrorContainer else colorScheme.onPrimaryContainer
                            )
                        ) {
                            Icon(
                                imageVector = if (isDownloading) Icons.Default.Close else Icons.Default.Download,
                                contentDescription = null,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = if (isDownloading) "$downloadProgress%" else "Tải 5p",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Download Progress Indicator
                    if (isDownloading) {
                        LinearProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(shapes.extraSmall),
                            color = colorScheme.primary
                        )
                    }

                    // Channel selector if NVR
                    if (totalChannels > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Kênh:",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = colorScheme.onSurfaceVariant
                            )
                            (0 until totalChannels).forEach { ch ->
                                val isChSelected = (selectedChannel == ch)
                                FilterChip(
                                    selected = isChSelected,
                                    onClick = {
                                        selectedChannel = ch
                                        startPlaybackFromCurrentTime()
                                    },
                                    shape = shapes.small,
                                    label = { Text("CH ${ch + 1}", style = MaterialTheme.typography.labelSmall, fontWeight = if (isChSelected) FontWeight.Bold else FontWeight.Normal) }
                                )
                            }
                        }
                    }

                    // Calendar Section Card (NiA Topic / Section Style)
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = colorScheme.surfaceContainer),
                        border = BorderStroke(0.8.dp, colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(6.dp)) {
                            // Header Toggle
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showCalendar = !showCalendar }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarMonth,
                                        contentDescription = null,
                                        tint = colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Lịch ghi hình tháng %02d/%04d".format(selectedMonth, selectedYear),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    if (recordedDays.isNotEmpty()) {
                                        Surface(
                                            color = SuccessGreen,
                                            shape = shapes.extraSmall
                                        ) {
                                            Text(
                                                text = "${recordedDays.size} ngày có video",
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (isLoadingCalendar) {
                                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    Icon(
                                        imageVector = if (showCalendar) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            AnimatedVisibility(visible = showCalendar) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MonthRecordCalendar(
                                        year = selectedYear,
                                        month = selectedMonth,
                                        selectedDay = selectedDay,
                                        recordedDays = recordedDays,
                                        isLoading = isLoadingCalendar,
                                        onPreviousMonth = {
                                            if (selectedMonth == 1) {
                                                selectedMonth = 12
                                                selectedYear -= 1
                                            } else {
                                                selectedMonth -= 1
                                            }
                                            selectedDay = selectedDay.coerceAtMost(daysInMonth(selectedYear, selectedMonth))
                                        },
                                        onNextMonth = {
                                            if (selectedMonth == 12) {
                                                selectedMonth = 1
                                                selectedYear += 1
                                            } else {
                                                selectedMonth += 1
                                            }
                                            selectedDay = selectedDay.coerceAtMost(daysInMonth(selectedYear, selectedMonth))
                                        },
                                        onSelectDay = { day ->
                                            selectedDay = day
                                            currentSecOfDay = 0
                                            startPlaybackFromCurrentTime()
                                        }
                                    )

                                    // Visual Legend
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(11.dp)
                                                    .clip(shapes.extraSmall)
                                                    .background(colorScheme.primaryContainer)
                                                    .border(1.dp, colorScheme.primary, shapes.extraSmall)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Có video",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = colorScheme.primary
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(11.dp)
                                                    .clip(shapes.extraSmall)
                                                    .background(colorScheme.primary)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Đang chọn",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = colorScheme.primary
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(SuccessGreen)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Chấm xanh: File ghi",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SuccessGreen
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Số ngày trong tháng (month: 1..12) */
private fun daysInMonth(year: Int, month: Int): Int =
    Calendar.getInstance().apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, 1)
    }.getActualMaximum(Calendar.DAY_OF_MONTH)

@Composable
private fun MonthRecordCalendar(
    year: Int,
    month: Int,
    selectedDay: Int,
    recordedDays: Set<Int>,
    isLoading: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDay: (day: Int) -> Unit
) {
    val cal = remember(year, month) {
        Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
        }
    }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDayOfWeek = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val totalSlots = firstDayOfWeek + daysInMonth
    val totalRows = (totalSlots + 6) / 7

    val colorScheme = MaterialTheme.colorScheme
    val shapes = MaterialTheme.shapes

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = shapes.small,
        colors = CardDefaults.cardColors(containerColor = colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp)
        ) {
            // Month Header & Navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onPreviousMonth,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Tháng trước", modifier = Modifier.size(18.dp))
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Tháng %02d / %04d".format(month, year),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (isLoading) {
                        Spacer(modifier = Modifier.width(6.dp))
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                    } else if (recordedDays.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = SuccessGreen,
                            shape = shapes.extraSmall
                        ) {
                            Text(
                                text = "${recordedDays.size} ngày có video",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 8.5.sp,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onNextMonth,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Tháng sau", modifier = Modifier.size(18.dp))
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Weekday Headers (T2 -> CN)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN").forEach { dayLabel ->
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Calendar Grid
            for (row in 0 until totalRows) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    for (col in 0 until 7) {
                        val slotIndex = row * 7 + col
                        val dayNum = slotIndex - firstDayOfWeek + 1
                        if (dayNum in 1..daysInMonth) {
                            val hasRecord = recordedDays.contains(dayNum)
                            val isSelected = (dayNum == selectedDay)

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 1.5.dp, vertical = 2.dp)
                                    .clip(shapes.small)
                                    .background(
                                        when {
                                            isSelected && hasRecord -> colorScheme.primary
                                            isSelected && !hasRecord -> colorScheme.primary.copy(alpha = 0.8f)
                                            hasRecord -> colorScheme.primaryContainer.copy(alpha = 0.7f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .then(
                                        when {
                                            hasRecord && !isSelected -> Modifier.border(
                                                width = 1.5.dp,
                                                color = colorScheme.primary,
                                                shape = shapes.small
                                            )
                                            isSelected && hasRecord -> Modifier.border(
                                                width = 1.5.dp,
                                                color = WarningAmber,
                                                shape = shapes.small
                                            )
                                            else -> Modifier
                                        }
                                    )
                                    .clickable { onSelectDay(dayNum) }
                                    .padding(vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "$dayNum",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (hasRecord) FontWeight.ExtraBold else if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = when {
                                            isSelected -> colorScheme.onPrimary
                                            hasRecord -> colorScheme.onPrimaryContainer
                                            else -> colorScheme.onSurface.copy(alpha = 0.35f)
                                        }
                                    )
                                    if (hasRecord) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 10.dp, height = 3.dp)
                                                .clip(shapes.extraSmall)
                                                .background(if (isSelected) WarningAmber else SuccessGreen)
                                        )
                                    } else {
                                        Spacer(modifier = Modifier.height(3.dp))
                                    }
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
