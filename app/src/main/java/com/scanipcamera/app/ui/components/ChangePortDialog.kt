package com.scanipcamera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.scanipcamera.app.data.config.OtherPorts
import com.scanipcamera.app.data.config.PortKind
import com.scanipcamera.app.data.config.portChangeNote
import com.scanipcamera.app.data.config.portConflictWarning
import com.scanipcamera.app.data.config.portMap
import com.scanipcamera.app.data.config.validatePort
import com.scanipcamera.app.data.model.CameraDevice

/** Đổi một cổng (Web / SDK / RTSP) của thiết bị: kiểm tra trước khi ghi, cảnh báo hệ quả, chờ thiết bị mở cổng mới. */
@Composable
fun ChangePortDialog(
    device: CameraDevice,
    kind: PortKind,
    others: List<OtherPorts>,
    busy: Boolean,
    error: String?,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val current = device.portMap()[kind]
    var text by remember(device.id, kind) { mutableStateOf(current?.toString().orEmpty()) }
    val port = text.toIntOrNull() ?: 0
    val invalid = if (text.isBlank()) null else validatePort(kind, port, device.portMap())
    val conflict = if (invalid == null && port > 0) portConflictWarning(kind, port, others) else null
    val changed = port > 0 && port != current

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Default.Edit, contentDescription = null) },
        title = { Text("Đổi cổng ${kind.label}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${device.model} · ${device.ipv4Address}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Text("Cổng hiện tại: ${current ?: "chưa biết"}", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text, onValueChange = { v -> text = v.filter { it.isDigit() }.take(5) },
                    label = { Text("Cổng mới") }, singleLine = true, enabled = !busy, isError = invalid != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = { Text(invalid ?: "1 – 65535") }, modifier = Modifier.fillMaxWidth()
                )
                conflict?.let { WarnLine(it, Color(0xFFD97706)) }
                if (changed && invalid == null) WarnLine(portChangeNote(kind, device.ipv4Address, port), MaterialTheme.colorScheme.onSurfaceVariant)
                if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Đang ghi và chờ thiết bị mở cổng mới (tối đa 45 giây)…", style = MaterialTheme.typography.bodySmall)
                }
                error?.let { WarnLine(it, MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(port) }, enabled = !busy && changed && invalid == null) { Text("Đổi cổng") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Huỷ") } }
    )
}

@Composable
private fun WarnLine(text: String, color: Color) = Row(verticalAlignment = Alignment.Top) {
    Icon(Icons.Default.Warning, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
    Spacer(Modifier.width(6.dp))
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)
}
