package com.scanipcamera.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.scanipcamera.app.data.ddns.StoredSession

/** Khối "Tài khoản CameraTuSon" trong hộp thoại tài khoản. */
@Composable
fun CamDdnsAccountCard(account: StoredSession?, onLogin: () -> Unit, onLogout: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f))
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Tài khoản CameraTuSon (DDNS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (account == null) "Chưa đăng nhập · chỉ cần khi cài DDNS cho đầu ghi"
                    else listOfNotNull(account.displayName, account.email).distinct().joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (account == null) Button(onClick = onLogin) { Text("Đăng nhập") }
            else TextButton(onClick = onLogout) { Text("Đăng xuất", color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** Đăng nhập tài khoản cameratuson.com: Google, hoặc tên đăng nhập + mật khẩu (kèm mã 2FA nếu có). */
@Composable
fun CamDdnsLoginDialog(
    busy: Boolean,
    error: String?,
    needTwoFa: Boolean,
    onGoogle: () -> Unit,
    onPassword: (username: String, password: String) -> Unit,
    onTwoFa: (code: String) -> Unit,
    onDismiss: () -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
        title = { Text(if (needTwoFa) "Nhập mã xác thực 2 lớp" else "Đăng nhập CameraTuSon") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (needTwoFa) {
                    Text("Mở ứng dụng xác thực và nhập mã 6 số (hoặc mã dự phòng).", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = code, onValueChange = { code = it.trim() }, singleLine = true, enabled = !busy,
                        label = { Text("Mã xác thực") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Text("Dùng chung tài khoản với trang ddns.cameratuson.com.", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = onGoogle, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Đăng nhập bằng Google") }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    OutlinedTextField(
                        value = username, onValueChange = { username = it }, singleLine = true, enabled = !busy,
                        label = { Text("Tên đăng nhập hoặc email") }, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password, onValueChange = { password = it }, singleLine = true, enabled = !busy,
                        label = { Text("Mật khẩu") }, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Đang đăng nhập…")
                }
                if (!error.isNullOrBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            if (needTwoFa) Button(onClick = { onTwoFa(code) }, enabled = !busy && code.length >= 6) { Text("Xác nhận") }
            else OutlinedButton(onClick = { onPassword(username, password) }, enabled = !busy && username.isNotBlank() && password.isNotEmpty()) { Text("Đăng nhập") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Đóng") } }
    )
}
