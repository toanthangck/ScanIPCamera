package com.scanipcamera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.scanipcamera.app.data.ddns.DdnsNaming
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

    val roots = inspect?.rootDomains.orEmpty()
    LaunchedEffect(roots) { if (rootId == null) rootId = (roots.firstOrNull { it.isPrimary } ?: roots.firstOrNull())?.id }
    val rootName = roots.firstOrNull { it.id == rootId }?.domain ?: ""
    val ready = inspect != null && inspect.dvrError == null && inspect.backendError == null
    val failed = steps.lastOrNull() as? ProvisionStep.Failed
    val showForm = ready && (steps.isEmpty() || (failed?.stage == Stage.CREATE)) && !running
    val activeOther = inspect?.currentDdns.orEmpty().filter { it.enabled && it.serverType != "Private DDNS" }

    fun submit(plan: ProvisionPlan) {
        val target = plan.reuse?.fullDomain ?: "${plan.prefix}.$rootName"
        val others = activeOther.filterNot { it.domain.equals(target, true) || it.domain.equals(plan.prefix, true) }
        if (others.isNotEmpty()) pendingPlan = plan else onStart(plan)
    }

    Dialog(onDismissRequest = { if (!running) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.92f), shape = RoundedCornerShape(16.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(16.dp)) {
                Text("Cài DDNS cho đầu ghi", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("${device.model} · ${device.ipv4Address}", style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // ---------- Bước 1: đầu ghi
                    SectionTitle("1. Đăng nhập đầu ghi")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(user, { user = it }, Modifier.weight(1f), singleLine = true, label = { Text("Tài khoản") }, enabled = !running && !inspecting)
                        OutlinedTextField(pass, { pass = it }, Modifier.weight(1f), singleLine = true, label = { Text("Mật khẩu") },
                            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            enabled = !running && !inspecting)
                    }
                    if (inspecting) Busy("Đang kiểm tra đầu ghi và tài khoản DDNS…")
                    inspect?.dvrError?.let { ErrorLine(it) }
                    inspect?.backendError?.let { ErrorLine(it) }
                    if (!inspecting && !running && steps.isEmpty()) OutlinedButton(onClick = { onReinspect(user, pass) }) { Text("Kiểm tra lại") }
                    if (inspect != null && inspect.dvrError == null) {
                        Text(
                            if (activeOther.isEmpty()) "DDNS hiện tại: Tắt"
                            else "DDNS hiện tại: " + activeOther.joinToString("; ") { "${it.domain} (${it.serverHost})" },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    // ---------- Tên miền đã tạo trước đó cho đầu ghi này
                    val existing = inspect?.existing
                    if (ready && existing != null && steps.isEmpty()) {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                            Column(Modifier.padding(10.dp)) {
                                Text("Đầu ghi này đã có tên miền ${existing.fullDomain}", fontWeight = FontWeight.Bold)
                                Spacer(Modifier.size(6.dp))
                                Button(onClick = { submit(ProvisionPlan(existing.prefix, rootId ?: 0, null, null, reuse = existing)) }) {
                                    Text("Dùng lại & ghi vào đầu ghi")
                                }
                            }
                        }
                    }

                    // ---------- Bước 2: tên miền
                    if (showForm) {
                        SectionTitle("2. Tên miền mới")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(prefix, { prefix = it.lowercase().trim() }, Modifier.weight(1f), singleLine = true,
                                label = { Text("Tên miền") }, isError = prefix.isNotEmpty() && !DdnsNaming.isValidPrefix(prefix))
                            Spacer(Modifier.width(4.dp))
                            RootPicker(rootName, roots.map { it.id to it.domain }) { rootId = it }
                        }
                        if (prefix.isNotEmpty() && !DdnsNaming.isValidPrefix(prefix)) {
                            Text("3–40 ký tự a-z, 0-9, dấu gạch ngang; không bắt đầu/kết thúc bằng gạch ngang", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(customer, { customer = it }, Modifier.weight(1f), singleLine = true, label = { Text("Khách hàng") })
                            OutlinedTextField(phone, { phone = it }, Modifier.weight(1f), singleLine = true, label = { Text("SĐT") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                        }
                        Text("Model: ${device.model} · IP WAN: ${inspect?.wanIp ?: "không xác định"}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(
                            onClick = { submit(ProvisionPlan(prefix, rootId ?: 0, customer, phone)) },
                            enabled = DdnsNaming.isValidPrefix(prefix) && rootId != null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Tạo & cài vào đầu ghi") }
                    }

                    // ---------- Bước 3: tiến độ
                    if (steps.isNotEmpty()) {
                        SectionTitle("3. Cài đặt & kiểm tra")
                        ProgressLines(steps, running, device)
                        if (failed != null && failed.stage == Stage.WRITE && failed.created != null) {
                            ManualCredentials(failed.created, failed.message)
                            Button(onClick = onRetryWrite, enabled = !running) { Text("Thử ghi lại") }
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss, enabled = !running) { Text(if (steps.lastOrNull() is ProvisionStep.Done) "Xong" else "Đóng") }
                }
            }
        }
    }

    pendingPlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { pendingPlan = null },
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text("Đầu ghi đang dùng DDNS khác") },
            text = {
                Text("Đầu ghi đang dùng DDNS " + activeOther.joinToString(", ") { "${it.domain} (${it.serverHost})" } +
                    ". Mục Dyndns sẽ được ghi đè bằng tên miền mới; các mục khác giữ nguyên. Ghi đè?")
            },
            confirmButton = { Button(onClick = { pendingPlan = null; onStart(plan) }) { Text("Ghi đè") } },
            dismissButton = { TextButton(onClick = { pendingPlan = null }) { Text("Huỷ") } }
        )
    }
}

@Composable
private fun SectionTitle(t: String) = Text(t, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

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
private fun ProgressLines(steps: List<ProvisionStep>, running: Boolean, device: CameraDevice) {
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
            Text("Cổng ${closed.joinToString(", ")} chưa mở: vào modem/router, mở NAT (Port Forwarding) các cổng này tới ${device.ipv4Address}.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
private fun RootPicker(current: String, options: List<Pair<Int, String>>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, enabled = options.size > 1) { Text(".$current") }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        options.forEach { (id, name) -> DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onPick(id) }) }
    }
}
