package com.scanipcamera.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scanipcamera.app.data.ddns.DdnsNaming
import com.scanipcamera.app.data.ddns.DomainFilter
import com.scanipcamera.app.data.ddns.OutageSummary
import com.scanipcamera.app.data.ddns.StatusTone
import com.scanipcamera.app.data.ddns.Subdomain
import com.scanipcamera.app.data.ddns.SubdomainInfoUpdate
import com.scanipcamera.app.data.ddns.customerExpiryText
import com.scanipcamera.app.data.ddns.filterDomains
import com.scanipcamera.app.data.ddns.formatServerTime
import com.scanipcamera.app.data.ddns.healthLabel
import com.scanipcamera.app.data.ddns.healthTone
import com.scanipcamera.app.ui.viewmodel.DomainsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val Green = Color(0xFF16A34A)
private val Amber = Color(0xFFD97706)

@Composable
private fun toneColor(t: StatusTone) = when (t) { StatusTone.OK -> Green; StatusTone.WARN -> Amber; StatusTone.BAD -> MaterialTheme.colorScheme.error }

/** Màn hình "Tên miền của tôi" (toàn màn hình). [onAssign] mở luồng gắn tên miền chưa nhận IP vào một thiết bị. */
@Composable
fun DomainsScreen(vm: DomainsViewModel, onAssign: (Subdomain) -> Unit, onDismiss: () -> Unit) {
    val domains by vm.domains.collectAsState()
    val loading by vm.loading.collectAsState()
    val busy by vm.busy.collectAsState()
    val message by vm.message.collectAsState()
    val selectedId by vm.selectedId.collectAsState()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.refresh() }
    LaunchedEffect(message) { message?.let { snack.showSnackbar(it); vm.clearMessage() } }
    val selected = domains.firstOrNull { it.id == selectedId }

    Dialog(onDismissRequest = { if (selectedId != null) vm.select(null) else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize().imePadding(), color = MaterialTheme.colorScheme.background) {
            Box {
                if (selected == null) DomainList(vm, domains, loading, onDismiss)
                else DomainDetailView(vm, selected, busy, onAssign = { onAssign(selected) }, onBack = { vm.select(null) })
                SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

// ---------------------------------------------------------------- Danh sách

@Composable
private fun DomainList(vm: DomainsViewModel, domains: List<Subdomain>, loading: Boolean, onClose: () -> Unit) {
    var filter by remember { mutableStateOf(DomainFilter.ALL) }
    var query by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    val shown = remember(domains, filter, query) { filterDomains(domains, filter, query) }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Đóng") }
            Text("Tên miền của tôi (${domains.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else IconButton(onClick = { vm.refresh() }) { Icon(Icons.Default.Refresh, contentDescription = "Làm mới") }
            Button(onClick = { creating = true }) { Icon(Icons.Default.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Tạo") }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
            placeholder = { Text("Tìm tên miền, khách, SĐT…") })
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DomainFilter.values().forEach { f ->
                val n = filterDomains(domains, f, "").size
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text("${f.label} ($n)") })
            }
        }
        if (shown.isEmpty() && !loading) Text(if (domains.isEmpty()) "Chưa có tên miền nào" else "Không có tên miền phù hợp",
            Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            items(shown, key = { it.id }) { s -> DomainRow(s) { vm.select(s.id) } }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
    if (creating) CreateDomainDialog(vm, onDismiss = { creating = false })
}

@Composable
private fun DomainRow(s: Subdomain, onClick: () -> Unit) {
    val tone = toneColor(healthTone(s))
    val (expText, expTone) = customerExpiryText(s)
    Card(onClick = onClick, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(tone))
                Spacer(Modifier.width(8.dp))
                Text(s.fullDomain, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(healthLabel(s), color = tone, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            val ip = s.currentIp?.takeIf { it.isNotBlank() && it != "0.0.0.0" }
            Text(listOfNotNull(ip, formatServerTime(s.lastUpdatedAt)?.let { "cập nhật $it" }).joinToString(" · ").ifBlank { "Chưa nhận IP" },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row {
                Text(listOfNotNull(s.customerName, s.customerPhone).joinToString(" · ").ifBlank { "Chưa có tên khách" },
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.customerExpiryStatus != null) Text(expText, style = MaterialTheme.typography.labelSmall, color = toneColor(expTone))
            }
        }
    }
}

@Composable
private fun CreateDomainDialog(vm: DomainsViewModel, onDismiss: () -> Unit) {
    val roots by vm.roots.collectAsState()
    val ordered = remember(roots) { DdnsNaming.orderRoots(roots) }
    var prefix by remember { mutableStateOf("") }
    var rootId by remember(ordered) { mutableStateOf(DdnsNaming.defaultRootId(ordered)) }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    val valid = DdnsNaming.isValidPrefix(prefix) && rootId != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tạo tên miền") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Tạo trước, sau đó gắn vào đầu ghi/camera ở công trình.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(prefix, { v -> prefix = v.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '-' } },
                    label = { Text("Tên miền") }, singleLine = true, isError = prefix.isNotEmpty() && !DdnsNaming.isValidPrefix(prefix),
                    supportingText = { Text("3–40 ký tự a-z, 0-9, dấu gạch ngang") })
                ordered.forEach { r ->
                    Row(Modifier.fillMaxWidth().selectable(r.id == rootId, onClick = { rootId = r.id }, role = Role.RadioButton),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(r.id == rootId, null); Spacer(Modifier.width(6.dp)); Text(r.domain)
                    }
                }
                if (valid) Text("$prefix.${ordered.first { it.id == rootId }.domain}", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                OutlinedTextField(name, { name = it }, label = { Text("Tên khách (không bắt buộc)") }, singleLine = true)
                OutlinedTextField(phone, { phone = it }, label = { Text("SĐT (không bắt buộc)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            }
        },
        confirmButton = { Button(onClick = { vm.create(prefix, rootId!!, name, phone); onDismiss() }, enabled = valid) { Text("Tạo") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } }
    )
}

// ---------------------------------------------------------------- Chi tiết

@Composable
private fun DomainDetailView(vm: DomainsViewModel, s: Subdomain, busy: Boolean, onAssign: () -> Unit, onBack: () -> Unit) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, end = 12.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại") }
            Column(Modifier.weight(1f)) {
                Text(s.fullDomain, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.healthMessage ?: healthLabel(s), style = MaterialTheme.typography.bodySmall, color = toneColor(healthTone(s)))
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        TabRow(selectedTabIndex = tab) {
            listOf("Tổng quan", "Khách", "Thông báo", "Nhật ký").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t, maxLines = 1) })
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (tab) {
                0 -> OverviewTab(vm, s, busy, onAssign)
                1 -> CustomerTab(vm, s, busy)
                2 -> NotifyTab(vm, s, busy)
                else -> LogTab(vm)
            }
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun KV(k: String, v: String?) = Row {
    Text("$k: ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(v ?: "–", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

@Composable
private fun OverviewTab(vm: DomainsViewModel, s: Subdomain, busy: Boolean, onAssign: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    Section("Trạng thái") {
        // Thông điệp máy chủ đã bắt đầu bằng nhãn (vd "Online · liên tục…") thì không lặp lại nhãn
        KV("Trạng thái", s.healthMessage?.takeIf { it.isNotBlank() }?.let { m -> if (m.startsWith(healthLabel(s), true)) m else "${healthLabel(s)} · $m" } ?: healthLabel(s))
        KV("IP hiện tại", s.currentIp?.takeIf { it.isNotBlank() && it != "0.0.0.0" } ?: "Chưa nhận IP")
        KV("IP trước", s.previousIp?.takeIf { it.isNotBlank() && it != "0.0.0.0" })
        KV("Cập nhật lần cuối", formatServerTime(s.lastUpdatedAt))
        KV("Đổi IP lúc", formatServerTime(s.ipChangedAt))
        KV("Tạo lúc", formatServerTime(s.createdAt))
    }
    Section("Cổng theo dõi") {
        KV("Cổng", s.checkPorts?.ifBlank { null } ?: "Chưa đặt")
        OutlinedButton(onClick = { vm.checkPorts(s.id) }, enabled = !busy && !s.checkPorts.isNullOrBlank()) { Text("Kiểm tra cổng ngay") }
    }
    if (s.isWaiting) Section("Gắn vào thiết bị") {
        Text("Tên miền chưa nhận IP: chọn một đầu ghi/camera Dahua trong mạng để cài.", style = MaterialTheme.typography.bodySmall)
        Button(onClick = onAssign, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Link, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Gắn vào thiết bị")
        }
    }
    OutlinedButton(onClick = { confirmDelete = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Delete, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error); Spacer(Modifier.width(6.dp))
        Text("Xoá tên miền", color = MaterialTheme.colorScheme.error)
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Xoá ${s.fullDomain}?") },
        text = { Text("Tên miền sẽ bị xoá khỏi hệ thống và không khôi phục được. Đầu ghi đang dùng tên miền này sẽ không vào được từ xa.") },
        confirmButton = { Button(onClick = { confirmDelete = false; vm.delete(s.id) }) { Text("Xoá") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Huỷ") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomerTab(vm: DomainsViewModel, s: Subdomain, busy: Boolean) {
    val detail by vm.detail.collectAsState()
    var name by remember(s.id, s.customerName) { mutableStateOf(s.customerName.orEmpty()) }
    var phone by remember(s.id, s.customerPhone) { mutableStateOf(s.customerPhone.orEmpty()) }
    var email by remember(s.id, s.customerEmail) { mutableStateOf(s.customerEmail.orEmpty()) }
    var model by remember(s.id, s.deviceModel) { mutableStateOf(s.deviceModel.orEmpty()) }
    var notes by remember(s.id, s.notes) { mutableStateOf(s.notes.orEmpty()) }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var picking by remember { mutableStateOf(false) }

    Section("Khách hàng") {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Tên khách") }, singleLine = true)
        OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), label = { Text("SĐT") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        OutlinedTextField(email, { email = it }, Modifier.fillMaxWidth(), label = { Text("Email khách (nhận thông báo)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Dòng đầu ghi") }, singleLine = true)
        OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Ghi chú") })
        Button(onClick = { vm.saveInfo(s.id, SubdomainInfoUpdate(customerName = name, customerPhone = phone, customerEmail = email, deviceModel = model, notes = notes)) },
            enabled = !busy, modifier = Modifier.align(Alignment.End)) { Text("Lưu") }
    }
    Section("Hạn sử dụng của khách") {
        val (t, tone) = customerExpiryText(s)
        Text(t, color = toneColor(tone), fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(1, 3, 6, 12).forEach { m ->
                OutlinedButton(onClick = { confirm = "Gia hạn thêm $m tháng cho ${s.fullDomain}?" to { vm.extend(s.id, m) } },
                    enabled = !busy, modifier = Modifier.weight(1f)) { Text("+$m th") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { picking = true }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Chọn ngày") }
            if (s.customerExpiresAt != null) OutlinedButton(onClick = { confirm = "Bỏ hạn riêng của khách (chỉ theo hạn gói)?" to { vm.clearExpiry(s.id) } },
                enabled = !busy, modifier = Modifier.weight(1f)) { Text("Bỏ hạn") }
        }
        if (detail.history.isNotEmpty()) {
            HorizontalDivider()
            Text("Lịch sử gia hạn", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            detail.history.forEach { h ->
                Text("${formatServerTime(h.at) ?: ""} · ${h.by ?: ""}: ${h.detail ?: ""}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    confirm?.let { (q, act) ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Xác nhận") }, text = { Text(q) },
            confirmButton = { Button(onClick = { confirm = null; act() }) { Text("Đồng ý") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Huỷ") } })
    }
    if (picking) {
        val state = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis() + 30L * 86_400_000L)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    picking = false
                    state.selectedDateMillis?.let { ms ->
                        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
                        val show = SimpleDateFormat("dd/MM/yyyy", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))
                        confirm = "Đặt hạn dùng của khách đến hết ngày $show?" to { vm.setExpiryDate(s.id, d) }
                    }
                }) { Text("Chọn") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Huỷ") } }
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun NotifyTab(vm: DomainsViewModel, s: Subdomain, busy: Boolean) {
    Section("Báo khi mất kết nối / có lại / đổi IP") {
        NotifyRow("Email cho tôi (chủ tên miền)", s.notifyOwnerEmail, busy) { vm.saveInfo(s.id, SubdomainInfoUpdate(notifyOwnerEmail = it)) }
        NotifyRow("Telegram cho tôi", s.notifyOwnerTg, busy) { vm.saveInfo(s.id, SubdomainInfoUpdate(notifyOwnerTg = it)) }
        HorizontalDivider()
        NotifyRow("Email cho khách" + (s.customerEmail?.let { " ($it)" } ?: " (chưa có email)"), s.notifyCustEmail, busy) {
            vm.saveInfo(s.id, SubdomainInfoUpdate(notifyCustEmail = it))
        }
        NotifyRow("Telegram cho khách", s.notifyCustTg, busy) { vm.saveInfo(s.id, SubdomainInfoUpdate(notifyCustTg = it)) }
        Text("Email khách nhập ở thẻ \"Khách & hạn\". Liên kết Telegram làm trên web ddns.cameratuson.com.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NotifyRow(label: String, on: Boolean, busy: Boolean, onChange: (Boolean) -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = on, onCheckedChange = onChange, enabled = !busy)
    }

@Composable
private fun LogTab(vm: DomainsViewModel) {
    val d by vm.detail.collectAsState()
    var days30 by remember { mutableStateOf(false) }
    if (d.loading) Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Đang tải nhật ký…")
    }
    Section("Mất kết nối") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = !days30, onClick = { days30 = false }, label = { Text("7 ngày") })
            FilterChip(selected = days30, onClick = { days30 = true }, label = { Text("30 ngày") })
        }
        OutageView(if (days30) d.outages30 else d.outages7)
    }
    Section("Gần đây") {
        if (d.recent.isEmpty()) Text("Chưa có sự kiện", style = MaterialTheme.typography.bodySmall)
        d.recent.forEach { e ->
            val (text, color) = when (e.kind) {
                "ongoing" -> "Đang mất kết nối từ ${formatServerTime(e.start) ?: "?"} (${e.duration ?: ""})" to MaterialTheme.colorScheme.error
                "outage" -> "Mất ${e.duration ?: ""}: ${formatServerTime(e.start) ?: "?"} → ${formatServerTime(e.end) ?: "?"}" to Amber
                else -> "Đổi IP ${e.old ?: "?"} → ${e.new ?: "?"} lúc ${formatServerTime(e.at) ?: "?"}" to MaterialTheme.colorScheme.onSurface
            }
            Text("• $text", style = MaterialTheme.typography.bodySmall, color = color)
        }
    }
    Section("Nhật ký cập nhật IP") {
        if (d.logs.isEmpty()) Text("Chưa có lần cập nhật nào (trong 50 dòng gần nhất của tài khoản)", style = MaterialTheme.typography.bodySmall)
        d.logs.forEach { l ->
            Text("${formatServerTime(l.createdAt) ?: ""} · ${l.status} · ${l.oldIp ?: "-"} → ${l.newIp ?: "-"}" + (l.message?.let { " · $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                color = if (l.status == "success") MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun OutageView(o: OutageSummary?) {
    when {
        o == null -> Text("Không tải được", style = MaterialTheme.typography.bodySmall)
        !o.tracked -> Text(o.message ?: "Không theo dõi được mất kết nối", style = MaterialTheme.typography.bodySmall)
        o.count == 0 -> Text("Không mất kết nối lần nào trong ${o.days} ngày ✓", color = Green, style = MaterialTheme.typography.bodyMedium)
        else -> {
            Text("${o.count} lần · tổng ${o.total ?: ""}" + (o.longest?.let { " · lâu nhất ${it.duration}" } ?: ""),
                fontWeight = FontWeight.SemiBold, color = Amber)
            o.items.take(20).forEach { p ->
                Text("• ${formatServerTime(p.start) ?: "?"} → ${if (p.ongoing) "đang mất" else formatServerTime(p.end) ?: "?"} (${p.duration ?: ""})",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
