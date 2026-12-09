package com.scanipcamera.app.data.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tên KTV mặc định khi chưa nhập. */
const val DEFAULT_TECH_NAME = "Kỹ thuật viên"

/** Chỉ tự điền tên KTV từ tài khoản khi người dùng chưa nhập tên riêng. */
fun shouldSuggestTechName(current: String): Boolean = current.isBlank() || current == DEFAULT_TECH_NAME

/**
 * Hồ sơ KTV/đơn vị, mật khẩu mặc định thiết bị và mốc sao lưu (lưu trong máy).
 * Tên lớp giữ nguyên để không đổi khoá lưu trữ cũ; tài khoản thật là CameraTuSon (xem CamDdnsSession).
 */
data class GoogleUser(
    val companyName: String = "ĐƠN VỊ THI CÔNG CAMERA",
    val technicianName: String = "Kỹ thuật viên",
    val technicianPhone: String = "",
    val defaultUsername: String = "admin",
    val defaultCameraPassword: String = "",
    val defaultNvrPassword: String = "",
    val lastSyncTimestamp: Long = 0L,
    val autoSyncEnabled: Boolean = true
)

class GoogleAuthManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("google_sync_prefs", Context.MODE_PRIVATE)

    private val _currentUser = MutableStateFlow(loadUser())
    val currentUser: StateFlow<GoogleUser> = _currentUser.asStateFlow()

    private fun loadUser(): GoogleUser {
        val compName = prefs.getString("company_name", "ĐƠN VỊ THI CÔNG CAMERA") ?: "ĐƠN VỊ THI CÔNG CAMERA"
        val techName = prefs.getString("tech_name", DEFAULT_TECH_NAME) ?: DEFAULT_TECH_NAME
        val techPhone = prefs.getString("tech_phone", "") ?: ""
        val defUser = prefs.getString("def_user", "admin") ?: "admin"
        val defCamPass = prefs.getString("def_cam_pass", "") ?: ""
        val defNvrPass = prefs.getString("def_nvr_pass", "") ?: ""
        val lastSync = prefs.getLong("last_sync_time", 0L)
        val autoSync = prefs.getBoolean("auto_sync", true)

        return GoogleUser(
            companyName = compName,
            technicianName = techName,
            technicianPhone = techPhone,
            defaultUsername = defUser,
            defaultCameraPassword = defCamPass,
            defaultNvrPassword = defNvrPass,
            lastSyncTimestamp = lastSync,
            autoSyncEnabled = autoSync
        )
    }

    fun updateTechnicianProfile(name: String, phone: String, company: String = "") {
        val comp = if (company.isNotBlank()) company.trim() else _currentUser.value.companyName
        prefs.edit()
            .putString("tech_name", name.trim())
            .putString("tech_phone", phone.trim())
            .putString("company_name", comp)
            .apply()

        _currentUser.value = _currentUser.value.copy(
            technicianName = name.trim(),
            technicianPhone = phone.trim(),
            companyName = comp
        )
    }

    fun updateDefaultCredentials(user: String, camPass: String, nvrPass: String) {
        prefs.edit()
            .putString("def_user", user.trim())
            .putString("def_cam_pass", camPass.trim())
            .putString("def_nvr_pass", nvrPass.trim())
            .apply()

        _currentUser.value = _currentUser.value.copy(
            defaultUsername = user.trim(),
            defaultCameraPassword = camPass.trim(),
            defaultNvrPassword = nvrPass.trim()
        )
    }

    /** Sau khi đăng nhập CameraTuSon: điền tên KTV bằng họ tên tài khoản nếu chưa có tên riêng. */
    fun suggestTechnicianName(fullName: String) {
        val cur = _currentUser.value
        if (fullName.isBlank() || !shouldSuggestTechName(cur.technicianName)) return
        updateTechnicianProfile(fullName, cur.technicianPhone, cur.companyName)
    }

    fun setAutoSync(enabled: Boolean) {
        prefs.edit().putBoolean("auto_sync", enabled).apply()
        _currentUser.value = _currentUser.value.copy(autoSyncEnabled = enabled)
    }

    fun markSynced() {
        val now = System.currentTimeMillis()
        prefs.edit().putLong("last_sync_time", now).apply()
        _currentUser.value = _currentUser.value.copy(lastSyncTimestamp = now)
    }

    /**
     * Share/Save JSON Backup to Google Drive via Android Share Sheet
     */
    fun shareBackupToGoogleDrive(jsonBackup: String): Intent {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val fileName = "ScanIP_Backup_$timeStamp.json"
        val cacheDir = File(context.cacheDir, "backups").apply { if (!exists()) mkdirs() }
        val backupFile = File(cacheDir, fileName)
        backupFile.writeText(jsonBackup, Charsets.UTF_8)

        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            backupFile
        )

        return Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Sao lưu dữ liệu công trình ScanIP Camera ($timeStamp)")
            putExtra(Intent.EXTRA_TEXT, "File sao lưu dữ liệu các công trình và camera an ninh từ ứng dụng Scan IP Camera.")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
