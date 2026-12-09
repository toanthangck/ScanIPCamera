package com.scanipcamera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.RadioButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scanipcamera.app.data.ddns.DahuaDdnsSettings
import com.scanipcamera.app.data.ddns.DahuaNetworkJson
import com.scanipcamera.app.data.ddns.DvrNetwork
import com.scanipcamera.app.data.ddns.UpnpInfo
import com.scanipcamera.app.data.ddns.credsMatch
import com.scanipcamera.app.data.ddns.networkWarnings
import com.scanipcamera.app.data.ddns.DdnsHealth
import com.scanipcamera.app.data.ddns.DdnsNaming
import com.scanipcamera.app.data.ddns.DdnsProvider
import com.scanipcamera.app.data.ddns.ddnsProvider
import com.scanipcamera.app.data.ddns.DdnsProvisioner
import com.scanipcamera.app.data.ddns.slotConflict
import com.scanipcamera.app.data.ddns.healthText
import com.scanipcamera.app.data.ddns.InspectResult
import com.scanipcamera.app.data.ddns.ProvisionPlan
import com.scanipcamera.app.data.ddns.ProvisionStep
import com.scanipcamera.app.data.ddns.Stage
import com.scanipcamera.app.data.ddns.Subdomain
import com.scanipcamera.app.data.model.CameraDevice

private val OkGreen = Color(0xFF16A34A)

/**
 * Cài DDNS cho đầu ghi Dahua: (1) đăng nhập đầu ghi + đọc DDNS hiện tại, (2) đặt tên miền,
 * (3) tạo tên miền, ghi vào đầu ghi, chờ IP và kiểm tra port.
 */
@Composable
fun DdnsSetupDialog(
    device: CameraDevice,
    dvrUser: String,
    dvrPass: String,
    inspecting: Boolean,
    inspect: InspectResult?,
    steps: List<ProvisionStep>,
    running: Boolean,
    suggestedPrefix: String,
    suggestedCustomer: String,
    suggestedPhone: String,
    onReinspect: (user: String, pass: String) -> Unit,
    onFixDns: () -> Unit = {},
    /** Tên miền (chưa nhận IP) được chọn sẵn khi mở từ màn hình "Tên miền của tôi". */
    preselectDomainId: Int? = null,
    onStart: (ProvisionPlan) -> Unit,
    onRetryWrite: () -> Unit,
    onDismiss: () -> Unit
) {
    var user by remember(device.id) { mutableStateOf(dvrUser) }
    var pass by remember(device.id) { mutableStateOf(dvrPass) }
    var prefix by remember(device.id) { mutableStateOf(suggestedPrefix) }
    var customer by remember(device.id) { mutableStateOf(suggestedCustomer) }
    var phone by remember(device.id) { mutableStateOf(suggestedPhone) }
    var rootId by remember(device.id) { mutableStateOf<Int?>(null) }
    var pendingPlan by remember { mutableStateOf<ProvisionPlan?>(null) }
    var showPass by remember { mutableStateOf(false) }
    var slot by remember(device.id) { mutableStateOf(DdnsProvisioner.DAHUA_TYPE) }
    var keepAlive by remember(device.id) { mutableStateOf<Int?>(null) }
    var confirmDns by remember { mutableStateOf(false) }
    var waitingPick by remember(device.id, preselectDomainId) { mutableStateOf(preselectDomainId) }

    val roots = remember(inspect) { DdnsNaming.orderRoots(inspect?.rootDomains.orEmpty()) }
    LaunchedEffect(roots) { if (rootId == null || roots.none { it.id == rootId }) rootId = DdnsNaming.defaultRootId(roots) }
    val rootName = roots.firstOrNull { it.id == rootId }?.domain ?: ""
    val ready = inspect != null && inspect.dvrError == null && inspect.backendError == null
    val failed = steps.lastOrNull() as? ProvisionStep.Failed
    val showForm = ready && (steps.isEmpty() || (failed?.stage == Stage.CREATE)) && !running
    val ownRoots = remember(roots) { roots.map { it.domain } }
    val prefixError = prefix.isNotEmpty() && !DdnsNaming.isValidPrefix(prefix)
    val currentStep = when { steps.isNotEmpty() && failed?.stage != Stage.CREATE -> 3; ready -> 2; else -> 1 }
    val doneSteps = buildSet {
        if (ready) add(1)
        if (steps.any { it is ProvisionStep.Created }) add(2)
        if (steps.lastOrNull() is ProvisionStep.Done) add(3)
    }

    fun submit(plan: ProvisionPlan) {
        val target = plan.reuse?.fullDomain ?: "${plan.prefix}.$rootName"
        // Chỉ hỏi khi chính mục Dyndns đang dùng tên khác; NO-IP… của khách không bao giờ bị ghi
        if (slotConflict(inspect?.currentDdns.orEmpty(), plan.slot, target, plan.prefix) != null) pendingPlan = plan else onStart(plan)
    }

    Dialog(onDismissRequest = { if (!running) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.94f).imePadding(), shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Cài DDNS cho đầu ghi", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("${device.model} · ${device.ipv4Address}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss, enabled = !running) { Icon(Icons.Default.Close, contentDescription = "Đóng") }
                }
                Spacer(Modifier.height(10.dp))
                StepHeader(currentStep, doneSteps)
                Spacer(Modifier.height(10.dp))

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // ---------- Bước 1: đầu ghi
                    StepCard(1, "Đầu ghi", done = 1 in doneSteps) {
                        // Dùng tài khoản/mật khẩu đã nhập lúc quét; chỉ hỏi lại khi đăng nhập đầu ghi lỗi
                        if (inspect?.dvrError != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(user, { user = it }, Modifier.weight(1f), singleLine = true, label = { Text("Tài khoản") }, enabled = !running && !inspecting)
                            OutlinedTextField(pass, { pass = it }, Modifier.weight(1.2f), singleLine = true, label = { Text("Mật khẩu") },
                                visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                trailingIcon = {
                                    IconButton(onClick = { showPass = !showPass }) {
                                        Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (showPass) "Ẩn mật khẩu" else "Hiện mật khẩu")
                                    }
                                },
                                enabled = !running && !inspecting)
                        }
                        if (inspecting) Busy("Đang kiểm tra đầu ghi và tài khoản DDNS…")
                        inspect?.dvrError?.let { ErrorLine(it) }
                        inspect?.backendError?.let { ErrorLine(it) }
                        if (inspect != null && inspect.dvrError == null) {
                            DdnsEntriesTable(inspect.currentDdns, inspect.health, ownRoots, inspect.ownSubs)
                            NetworkSection(inspect.network, inspect.upnp, enabled = !inspecting && !running) { confirmDns = true }
                        }
                        if (ready && steps.isEmpty()) {
                            SlotPicker(slot, inspect?.currentDdns.orEmpty(), ownRoots) { slot = it }
                            val current = inspect?.currentDdns.orEmpty().firstOrNull { it.serverType.equals(slot, true) }?.keepAliveMin ?: 5
                            KeepAlivePicker(keepAlive ?: current) { keepAlive = it }
                        }
                        if (!inspecting && !running && steps.isEmpty()) {
                            OutlinedButton(onClick = { onReinspect(user, pass) }, modifier = Modifier.align(Alignment.End)) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                                Text(if (inspect == null || inspect.dvrError != null) "Kiểm tra" else "Làm mới")
                            }
                        }
                    }

                    // ---------- Tên miền đã tạo trước đó cho đầu ghi này
                    val existing = inspect?.existing
                    if (ready && existing != null && steps.isEmpty()) {
                        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("ĐẦU GHI NÀY ĐÃ CÓ TÊN MIỀN", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Text(existing.fullDomain, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                Button(onClick = { submit(ProvisionPlan(existing.prefix, rootId ?: 0, null, null, reuse = existing, slot = slot, keepAliveMin = keepAlive)) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Dùng lại & ghi vào đầu ghi")
                                }
                            }
                        }
                    }

                    // ---------- Tên miền tạo trước, chưa nhận IP: chọn để gắn vào thiết bị này
                    val waiting = inspect?.waiting.orEmpty()
                    if (showForm && waiting.isNotEmpty()) StepCard(2, "Gắn tên miền chưa nhận IP", done = false) {
                        Column(Modifier.selectableGroup()) {
                            waiting.forEach { w ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .selectable(selected = waitingPick == w.id, onClick = { waitingPick = w.id }, role = Role.RadioButton).padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = waitingPick == w.id, onClick = null)
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(w.fullDomain, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                                        Text(listOfNotNull(w.customerName, w.customerPhone).joinToString(" · ").ifBlank { "Chưa có tên khách" },
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        val pick = waiting.firstOrNull { it.id == waitingPick }
                        Button(
                            onClick = { pick?.let { submit(ProvisionPlan(it.prefix, rootId ?: 0, null, null, reuse = it, slot = slot, keepAliveMin = keepAlive)) } },
                            enabled = pick != null, modifier = Modifier.fillMaxWidth()
                        ) { Text("Gắn & cài vào đầu ghi", fontWeight = FontWeight.Bold) }
                    }

                    // ---------- Bước 2: tên miền
                    if (showForm) StepCard(2, if (existing != null) "Hoặc tạo tên miền mới" else "Tên miền mới", done = false) {
                        OutlinedTextField(
                            prefix, { v -> prefix = v.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '-' } },
                            Modifier.fillMaxWidth(), singleLine = true, label = { Text("Tên miền") }, isError = prefixError,
                            // Dòng hỗ trợ luôn có (kể cả khi hợp lệ) để giao diện không nhảy khi gõ
                            supportingText = { Text(if (prefixError) "Cần 3–40 ký tự, không bắt đầu/kết thúc bằng -" else "Chỉ dùng a-z, 0-9 và dấu gạch ngang") }
                        )
                        Text("Tên miền gốc", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (roots.isEmpty()) ErrorLine("Tài khoản chưa được cấp tên miền gốc nào")
                        Column(Modifier.selectableGroup()) {
                            roots.forEach { r ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .selectable(selected = r.id == rootId, onClick = { rootId = r.id }, role = Role.RadioButton)
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = r.id == rootId, onClick = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(r.domain, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                    if (r.isBrand) AssistChipLabel("Thương hiệu")
                                }
                            }
                        }
                        if (DdnsNaming.isValidPrefix(prefix) && rootName.isNotEmpty()) {
                            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                                Text("Xem trước: $prefix.$rootName", Modifier.padding(10.dp), fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(customer, { customer = it }, Modifier.weight(1f), singleLine = true, label = { Text("Khách hàng") },
                                supportingText = { Text("Không bắt buộc") })
                            OutlinedTextField(phone, { phone = it }, Modifier.weight(1f), singleLine = true, label = { Text("SĐT") },
                                supportingText = { Text("Không bắt buộc") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                        }
                        InfoRow("Model", device.model)
                        InfoRow("IP WAN", inspect?.wanIp ?: "không xác định")
                        Button(
                            onClick = { submit(ProvisionPlan(prefix, rootId ?: 0, customer, phone, slot = slot, keepAliveMin = keepAlive)) },
                            enabled = DdnsNaming.isValidPrefix(prefix) && rootId != null,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) { Text("Tạo & cài vào đầu ghi", fontWeight = FontWeight.Bold) }
                    }

                    // ---------- Bước 3: tiến độ
                    if (steps.isNotEmpty()) StepCard(3, "Cài đặt & kiểm tra", done = 3 in doneSteps) {
                        ProgressLines(steps, running, device, inspect?.upnp)
                        if (steps.lastOrNull() is ProvisionStep.Done) {
                            val created = steps.filterIsInstance<ProvisionStep.Created>().lastOrNull()?.sub?.fullDomain
                            inspect?.currentDdns.orEmpty()
                                .filter { it.enabled && it.domain.isNotBlank() && !it.serverType.equals(slot, true) && !it.domain.equals(created, true) }
                                .forEach { e ->
                                    val h = inspect?.health?.get(e.serverType) ?: DdnsHealth.Unknown
                                    StepLine(if (h is DdnsHealth.Online || h == DdnsHealth.PointsToWan) 1 else 2,
                                        "${slotName(e.serverType)} (${providerName(ddnsProvider(e, ownRoots))}): ${e.domain} · ${healthText(h)}")
                                }
                        }
                        if (failed != null && failed.stage == Stage.WRITE && failed.created != null) {
                            ManualCredentials(failed.created, failed.message)
                            Button(onClick = onRetryWrite, enabled = !running) { Text("Thử ghi lại") }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, enabled = !running) { Text(if (steps.lastOrNull() is ProvisionStep.Done) "Xong" else "Đóng") }
                }
            }
        }
    }

    if (confirmDns) {
        AlertDialog(
            onDismissRequest = { confirmDns = false },
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text("Đặt DNS cho đầu ghi?") },
            text = { Text("Đầu ghi sẽ dùng DNS 8.8.8.8 và 8.8.4.4. IP, gateway và các cài đặt mạng khác giữ nguyên.") },
            confirmButton = { Button(onClick = { confirmDns = false; onFixDns() }) { Text("Đặt DNS") } },
            dismissButton = { TextButton(onClick = { confirmDns = false }) { Text("Huỷ") } }
        )
    }

    pendingPlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { pendingPlan = null },
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text("Ghi đè mục ${slotName(plan.slot)}?") },
            text = {
                val c = slotConflict(inspect?.currentDdns.orEmpty(), plan.slot, plan.reuse?.fullDomain ?: "${plan.prefix}.$rootName", plan.prefix)
                val customers = c != null && ddnsProvider(c, ownRoots) != DdnsProvider.CAMERATUSON
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Mục ${slotName(plan.slot)} của đầu ghi đang dùng ${c?.domain} (${c?.serverHost}). Mục này sẽ được ghi đè bằng tên miền mới; " +
                        "các mục khác giữ nguyên.")
                    if (customers) Text("Đây là tên miền ${providerName(ddnsProvider(c!!, ownRoots))} của khách: ghi đè thì tên miền ${c.domain} sẽ ngừng cập nhật IP.",
                        color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            confirmButton = { Button(onClick = { pendingPlan = null; onStart(plan) }) { Text("Ghi đè") } },
            dismissButton = { TextButton(onClick = { pendingPlan = null }) { Text("Huỷ") } }
        )
    }
}


@Composable
private fun Busy(t: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text(t, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ErrorLine(t: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
    Spacer(Modifier.width(6.dp)); Text(t, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun StepLine(state: Int, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    // state: 0 = đang chạy, 1 = xong, 2 = lỗi/cảnh báo
    when (state) {
        0 -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        1 -> Icon(Icons.Default.CheckCircle, null, tint = OkGreen, modifier = Modifier.size(16.dp))
        else -> Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
    }
    Spacer(Modifier.width(8.dp)); Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ProgressLines(steps: List<ProvisionStep>, running: Boolean, device: CameraDevice, upnp: UpnpInfo? = null) {
    val created = steps.filterIsInstance<ProvisionStep.Created>().lastOrNull()
    if (steps.any { it is ProvisionStep.Creating } || created != null) {
        StepLine(if (created != null) 1 else if (running) 0 else 2, if (created != null) "Tạo tên miền: ${created.sub.fullDomain}" else "Tạo tên miền")
    }
    if (steps.any { it is ProvisionStep.Writing }) {
        val ok = steps.any { it is ProvisionStep.Written }
        StepLine(if (ok) 1 else if (running) 0 else 2, "Ghi cấu hình DDNS vào đầu ghi")
    }
    val wait = steps.filterIsInstance<ProvisionStep.WaitingIp>().lastOrNull()
    val ipOk = steps.filterIsInstance<ProvisionStep.IpOk>().firstOrNull()
    val ipTimeout = steps.any { it is ProvisionStep.IpTimeout }
    when {
        ipOk != null -> StepLine(1, "Đầu ghi đã cập nhật IP: ${ipOk.ip}")
        ipTimeout -> StepLine(2, "Đầu ghi chưa báo IP sau 2 phút (kiểm tra đầu ghi có ra được internet, DNS/Gateway đúng chưa)")
        wait != null -> StepLine(if (running) 0 else 2, "Chờ đầu ghi cập nhật IP… ${wait.elapsedSec} giây")
    }
    steps.filterIsInstance<ProvisionStep.PortsChecked>().firstOrNull()?.let { pc ->
        pc.ports.forEach { (port, open) -> StepLine(if (open) 1 else 2, "Cổng $port từ internet: " + if (open) "MỞ" else "ĐÓNG") }
        val closed = pc.ports.filterValues { !it }.keys
        if (closed.isNotEmpty()) {
            Text("Cổng chưa mở từ internet. Vào modem/router, mở NAT (Port Forwarding):", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            closed.forEach { p ->
                val outer = upnp?.maps?.firstOrNull { it.inner == p }?.outer ?: p
                Text("• Cổng ngoài $outer → ${device.ipv4Address}:$p", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
    (steps.lastOrNull() as? ProvisionStep.Failed)?.let { f ->
        if (f.stage != Stage.WRITE || f.created == null) ErrorLine(f.message)
    }
    if (steps.lastOrNull() is ProvisionStep.Done) {
        created?.let { Text("Hoàn tất: ${it.sub.fullDomain}", fontWeight = FontWeight.Bold, color = OkGreen) }
    }
}

@Composable
private fun ManualCredentials(sub: Subdomain, reason: String) {
    val clip = LocalClipboardManager.current
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Đã tạo ${sub.fullDomain} nhưng chưa cài được vào đầu ghi: $reason", fontWeight = FontWeight.Bold)
            Text("Có thể cài tay (mục Dyndns trên đầu ghi hoặc modem):", style = MaterialTheme.typography.bodySmall)
            listOf("Tên miền" to sub.fullDomain, "Tài khoản" to (sub.ddnsUsername ?: sub.prefix), "Mật khẩu" to (sub.ddnsPassword ?: "")).forEach { (k, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$k: ", style = MaterialTheme.typography.bodySmall)
                    Text(v, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { clip.setText(AnnotatedString(v)) }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Sao chép $k", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}


@Composable
private fun StepHeader(current: Int, done: Set<Int>) {
    val labels = listOf("Đầu ghi", "Tên miền", "Cài đặt")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, label ->
            val n = i + 1
            val isDone = n in done
            val active = n == current
            val color = when { isDone -> OkGreen; active -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.outline }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(28.dp).clip(CircleShape).background(if (isDone || active) color else Color.Transparent)
                    .border(2.dp, color, CircleShape), contentAlignment = Alignment.Center) {
                    if (isDone) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    else Text("$n", color = if (active) Color.White else color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                }
                Text(label, style = MaterialTheme.typography.labelSmall, color = color, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
            }
            if (n < labels.size) HorizontalDivider(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 0.dp).padding(bottom = 14.dp),
                thickness = 2.dp, color = if (n in done) OkGreen else MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun StepCard(n: Int, title: String, done: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$n", Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).wrapContentSize(),
                    color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(8.dp))
                Text(title.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                if (done) Icon(Icons.Default.CheckCircle, contentDescription = "Xong", tint = OkGreen, modifier = Modifier.size(18.dp))
            }
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) = Row {
    Text("$label: ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
}

@Composable
private fun AssistChipLabel(text: String) = Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
    Text(text, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSecondaryContainer)
}

private fun slotName(serverType: String) = when {
    serverType.equals("Private DDNS", true) -> "Dahua DDNS"
    else -> serverType.removeSuffix(" DDNS")
}

private fun providerName(p: DdnsProvider) = when (p) {
    DdnsProvider.CAMERATUSON -> "CameraTuSon"
    DdnsProvider.NOIP -> "No-IP"
    DdnsProvider.DAHUA -> "Dahua"
    DdnsProvider.OTHER -> "Khác"
}

/** Bảng các mục DDNS đọc từ đầu ghi: bật/tắt, nhà cung cấp, máy chủ, tên miền, tài khoản, tình trạng (không hiện mật khẩu). */
@Composable
private fun DdnsEntriesTable(entries: List<DahuaDdnsSettings>, health: Map<String, DdnsHealth>, ownRoots: List<String>, ownSubs: Map<String, Subdomain>) {
    Text("DDNS TRÊN ĐẦU GHI", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (entries.isEmpty()) { Text("Không đọc được mục DDNS nào", style = MaterialTheme.typography.bodySmall); return }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        entries.forEach { e ->
            val provider = ddnsProvider(e, ownRoots)
            val h = health[e.serverType]
            val tone = when {
                !e.enabled -> MaterialTheme.colorScheme.outline
                h is DdnsHealth.Online || h == DdnsHealth.PointsToWan -> OkGreen
                h is DdnsHealth.Offline || h is DdnsHealth.PointsElsewhere -> MaterialTheme.colorScheme.error
                else -> Color(0xFFD97706)
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (e.enabled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                border = androidx.compose.foundation.BorderStroke(1.dp, if (e.enabled) tone.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(tone))
                        Spacer(Modifier.width(8.dp))
                        Text(slotName(e.serverType), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(6.dp))
                        Text(if (e.enabled) "Bật" else "Tắt", style = MaterialTheme.typography.labelMedium, color = tone, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        if (e.enabled || e.domain.isNotBlank()) AssistChipLabel(providerName(provider))
                    }
                    if (e.domain.isNotBlank()) Text(e.domain, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
                    val server = listOf(e.serverHost.takeIf { it.isNotBlank() }?.let { "$it:${e.serverPort}" }, e.username.takeIf { it.isNotBlank() }?.let { "TK: $it" })
                        .filterNotNull().joinToString(" · ")
                    if (server.isNotBlank()) Text(server, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (e.password.isNotEmpty()) SecretRow("Mật khẩu", e.password)
                    e.keepAliveMin?.let { Text("Cập nhật mỗi $it phút", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    e.defaultHostName?.takeIf { !it.equals(e.domain, true) }?.let {
                        Text("Tên mặc định Dahua: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (e.enabled && h != null) Text(healthText(h), style = MaterialTheme.typography.bodySmall, color = tone, fontWeight = FontWeight.SemiBold)
                    ownSubs[e.serverType]?.let { sub -> ServerCreds(e, sub) }
                }
            }
        }
    }
}

/** Chọn mục DDNS trên đầu ghi sẽ ghi tên miền CameraTuSon vào (mặc định Dyndns). */
@Composable
private fun SlotPicker(slot: String, entries: List<DahuaDdnsSettings>, ownRoots: List<String>, onPick: (String) -> Unit) {
    Text("GHI TÊN MIỀN CAMERATUSON VÀO MỤC", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.selectableGroup()) {
        listOf(DdnsProvisioner.DAHUA_TYPE, DdnsProvisioner.NOIP_TYPE).forEach { type ->
            val e = entries.firstOrNull { it.serverType.equals(type, true) }
            val note = when {
                e == null || !e.enabled || e.domain.isBlank() -> "đang tắt"
                ddnsProvider(e, ownRoots) == DdnsProvider.CAMERATUSON -> "đang dùng ${e.domain} (CameraTuSon)"
                else -> "đang chạy ${e.domain} của khách (${providerName(ddnsProvider(e, ownRoots))})"
            }
            val warn = e != null && e.enabled && e.domain.isNotBlank() && ddnsProvider(e, ownRoots) != DdnsProvider.CAMERATUSON
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .selectable(selected = slot == type, onClick = { onPick(type) }, role = Role.RadioButton).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = slot == type, onClick = null)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(slotName(type) + if (type == DdnsProvisioner.DAHUA_TYPE) " (mặc định)" else "", style = MaterialTheme.typography.bodyLarge)
                    Text(note, style = MaterialTheme.typography.bodySmall,
                        color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Một dòng bí mật: che mặc định, có nút hiện/ẩn và (tuỳ chọn) sao chép. */
@Composable
private fun SecretRow(label: String, value: String, copyable: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label: ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(if (show) value else "••••••", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
        IconButton(onClick = { show = !show }, modifier = Modifier.size(28.dp)) {
            Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (show) "Ẩn $label" else "Hiện $label", modifier = Modifier.size(16.dp))
        }
        if (copyable) IconButton(onClick = { clip.setText(AnnotatedString(value)) }, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Default.ContentCopy, contentDescription = "Sao chép $label", modifier = Modifier.size(16.dp))
        }
    }
}

/** Tài khoản/mật khẩu DDNS bên máy chủ CameraTuSon và kết luận có khớp với đầu ghi không. */
@Composable
private fun ServerCreds(e: DahuaDdnsSettings, sub: Subdomain) {
    val match = credsMatch(e, sub)
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
    Text("Trên máy chủ (${sub.fullDomain})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    sub.ddnsUsername?.let { Text("Tài khoản: $it", style = MaterialTheme.typography.bodySmall) }
    sub.ddnsPassword?.let { SecretRow("Mật khẩu", it, copyable = true) }
    when (match) {
        true -> Text("✓ Tài khoản/mật khẩu trên đầu ghi khớp máy chủ", style = MaterialTheme.typography.bodySmall, color = OkGreen, fontWeight = FontWeight.SemiBold)
        false -> Text("✗ Sai tài khoản/mật khẩu: máy chủ sẽ từ chối đầu ghi (badauth)", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
        null -> {}
    }
}

/** Mạng của đầu ghi + UPnP: những thứ hay làm DDNS bật mà không cập nhật được. */
@Composable
private fun NetworkSection(net: DvrNetwork?, upnp: UpnpInfo?, enabled: Boolean, onFixDns: () -> Unit) {
    Text("MẠNG CỦA ĐẦU GHI", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (net == null) { Text("Đầu ghi không trả cấu hình mạng", style = MaterialTheme.typography.bodySmall); return }
    val warnings = networkWarnings(net)
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth(),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (warnings.isEmpty()) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.error)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            InfoRow("IP", "${net.ip} / ${net.mask}" + if (net.dhcp) " (DHCP)" else " (tĩnh)")
            InfoRow("Gateway", net.gateway.ifBlank { "trống" })
            InfoRow("DNS", net.dns.filter { it.isNotBlank() }.joinToString(" / ").ifBlank { "trống" })
            warnings.forEach { ErrorLine(it) }
            OutlinedButton(onClick = onFixDns, enabled = enabled, modifier = Modifier.align(Alignment.End)) {
                Text("Đặt DNS ${DahuaNetworkJson.DEFAULT_DNS1} / ${DahuaNetworkJson.DEFAULT_DNS2}")
            }
        }
    }
    if (upnp != null) {
        Text("UPnP: " + if (upnp.enabled) "Bật" else "Tắt", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        upnp.maps.forEach { m ->
            Text("${m.service}: cổng trong ${m.inner} → ngoài ${m.outer}" + if (m.enabled) " · đang ánh xạ" else " · tắt",
                style = MaterialTheme.typography.bodySmall, color = if (m.enabled) OkGreen else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Chu kỳ đầu ghi gửi IP về máy chủ cho mục sẽ ghi. */
@Composable
private fun KeepAlivePicker(value: Int, onPick: (Int) -> Unit) {
    Text("CHU KỲ CẬP NHẬT IP", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(1, 5, 10, 30) + value).distinct().sorted().forEach { m ->
            val sel = m == value
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.selectable(selected = sel, onClick = { onPick(m) }, role = Role.RadioButton)
            ) {
                Text("$m phút", Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
