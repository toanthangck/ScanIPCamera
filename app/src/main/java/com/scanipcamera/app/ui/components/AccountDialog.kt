package com.scanipcamera.app.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.scanipcamera.app.data.auth.GoogleUser
import com.scanipcamera.app.data.ddns.AccountInfo
import com.scanipcamera.app.data.ddns.StatusTone
import com.scanipcamera.app.data.ddns.StoredSession
import com.scanipcamera.app.data.ddns.accountStatusText
import com.scanipcamera.app.data.ddns.tierStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hộp Tài khoản: tài khoản CameraTuSon (kèm huy hiệu gói), hồ sơ KTV & đơn vị, mật khẩu mặc định thiết bị, sao lưu dữ liệu.
 */
@Composable
fun AccountDialog(
    account: StoredSession?,
    info: AccountInfo?,
    profile: GoogleUser,
    projectCount: Int,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onSaveProfile: (name: String, phone: String, company: String) -> Unit,
    onSaveCredentials: (user: String, camPass: String, nvrPass: String) -> Unit,
    onExportBackup: () -> Unit,
    onRestoreFile: (Uri) -> Unit,
    onOpenDomains: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var pendingRestore by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) pendingRestore = uri }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.94f), shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Tài khoản", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "Đóng") }
                }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccountCard(account, info, onLogin, onLogout, onOpenDomains)
                    ProfileCard(profile, onSaveProfile)
                    CredentialsCard(profile, onSaveCredentials)
                    BackupCard(projectCount, profile.lastSyncTimestamp, onExportBackup) {
                        picker.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                }
            }
        }
    }

    pendingRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            icon = { Icon(Icons.Default.Restore, contentDescription = null) },
            title = { Text("Khôi phục từ file?") },
            text = { Text("Các công trình trong file sao lưu sẽ được gộp vào dữ liệu hiện có; công trình trùng sẽ được ghi đè theo bản sao lưu.") },
            confirmButton = { Button(onClick = { pendingRestore = null; onRestoreFile(uri) }) { Text("Khôi phục") } },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Huỷ") } }
        )
    }
}

@Composable
private fun Section(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title.uppercase(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
}

private fun formatDate(iso: String?): String? = iso?.let {
    runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(it.take(10)) }.getOrNull()
        ?.let { d -> SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(d) }
}

@Composable
private fun AccountCard(account: StoredSession?, info: AccountInfo?, onLogin: () -> Unit, onLogout: () -> Unit, onOpenDomains: () -> Unit) =
    Section("Tài khoản CameraTuSon", Icons.Default.VerifiedUser) {
        if (account == null) {
            Text("Đăng nhập để cài DDNS cho đầu ghi và xem gói đang dùng. Dùng chung tài khoản với ddns.cameratuson.com.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onLogin, modifier = Modifier.fillMaxWidth()) { Text("Đăng nhập") }
            return@Section
        }
        val style = info?.let { tierStyle(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TierAvatar(account.displayName, style, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(account.displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                account.email?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (info != null && style != null) {
            TierBadge(style)
            val (statusText, tone) = accountStatusText(info)
            val toneColor = when (tone) {
                StatusTone.OK -> Color(0xFF16A34A); StatusTone.WARN -> Color(0xFFD97706); StatusTone.BAD -> MaterialTheme.colorScheme.error
            }
            Text(statusText, color = toneColor, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            formatDate(info.expiresAt)?.let { Text("Hết hạn: $it", style = MaterialTheme.typography.bodyMedium) }
            val limit = info.hostnameLimit
            Text(
                "Đã dùng ${info.used}/" + (if (limit == null || limit >= 1_000_000) "không giới hạn" else "$limit") + " tên miền",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(onClick = onOpenDomains, modifier = Modifier.fillMaxWidth()) { Text("Tên miền của tôi") }
        OutlinedButton(onClick = onLogout, modifier = Modifier.align(Alignment.End)) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp)); Text("Đăng xuất")
        }
    }

@Composable
private fun ProfileCard(profile: GoogleUser, onSave: (String, String, String) -> Unit) =
    Section("Hồ sơ KTV & đơn vị", Icons.Default.Badge) {
        var company by remember(profile.companyName) { mutableStateOf(profile.companyName) }
        var name by remember(profile.technicianName) { mutableStateOf(profile.technicianName) }
        var phone by remember(profile.technicianPhone) { mutableStateOf(profile.technicianPhone) }
        OutlinedTextField(company, { company = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Công ty / đơn vị thi công") })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.weight(1.2f), singleLine = true, label = { Text("Họ tên KTV") })
            OutlinedTextField(phone, { phone = it }, Modifier.weight(1f), singleLine = true, label = { Text("SĐT") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
        }
        Button(onClick = { onSave(name, phone, company) }, modifier = Modifier.align(Alignment.End)) { Text("Lưu") }
    }

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier, singleLine = true, label = { Text(label) },
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (show) "Ẩn mật khẩu" else "Hiện mật khẩu")
            }
        }
    )
}

@Composable
private fun CredentialsCard(profile: GoogleUser, onSave: (String, String, String) -> Unit) =
    Section("Mật khẩu mặc định thiết bị", Icons.Default.Key) {
        var user by remember(profile.defaultUsername) { mutableStateOf(profile.defaultUsername) }
        var cam by remember(profile.defaultCameraPassword) { mutableStateOf(profile.defaultCameraPassword) }
        var nvr by remember(profile.defaultNvrPassword) { mutableStateOf(profile.defaultNvrPassword) }
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Tài khoản") })
        PasswordField(cam, { cam = it }, "Mật khẩu camera", Modifier.fillMaxWidth())
        PasswordField(nvr, { nvr = it }, "Mật khẩu đầu ghi", Modifier.fillMaxWidth())
        Button(onClick = { onSave(user, cam, nvr) }, modifier = Modifier.align(Alignment.End)) { Text("Lưu") }
    }

@Composable
private fun BackupCard(projectCount: Int, lastSync: Long, onExport: () -> Unit, onPickFile: () -> Unit) =
    Section("Sao lưu dữ liệu", Icons.Default.Backup) {
        val last = if (lastSync > 0) SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.getDefault()).format(Date(lastSync)) else "chưa có"
        Text("$projectCount công trình · Sao lưu gần nhất: $last", style = MaterialTheme.typography.bodyMedium)
        Text("Xuất file rồi lưu vào Google Drive, Zalo… để chuyển sang máy khác.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onExport, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Xuất file")
            }
            OutlinedButton(onClick = onPickFile, modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Khôi phục")
            }
        }
    }
