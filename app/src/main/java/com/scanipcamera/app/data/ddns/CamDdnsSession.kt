package com.scanipcamera.app.data.ddns

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StoredSession(val token: String, val displayName: String, val email: String?) {
    override fun toString(): String = "StoredSession(displayName=$displayName, email=$email)"
}

interface TokenStore {
    fun read(): StoredSession?
    fun write(s: StoredSession?)
}

/** Lưu phiên DDNS trong EncryptedSharedPreferences (khoá trong Android Keystore). */
class EncryptedTokenStore(context: Context) : TokenStore {
    private val prefs: SharedPreferences? = try {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "camddns_session", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (t: Throwable) {
        Log.w("CamDdnsSession", "Không mở được kho mã hoá: ${t.javaClass.simpleName}")
        null // không lưu được thì chỉ giữ phiên trong bộ nhớ, không lưu dạng chữ thường
    }

    override fun read(): StoredSession? {
        val p = prefs ?: return null
        val token = p.getString("token", null) ?: return null
        return StoredSession(token, p.getString("name", "") ?: "", p.getString("email", null))
    }

    override fun write(s: StoredSession?) {
        val p = prefs ?: return
        if (s == null) p.edit().clear().apply()
        else p.edit().putString("token", s.token).putString("name", s.displayName).putString("email", s.email).apply()
    }
}

/** Phiên đăng nhập tài khoản cameratuson.com dùng cho tính năng DDNS (không bắt buộc với phần còn lại của app). */
class CamDdnsSession(
    private val store: TokenStore,
    apiFactory: (() -> String?) -> CamDdnsApi
) {
    private val _account = MutableStateFlow(store.read())
    val account: StateFlow<StoredSession?> = _account.asStateFlow()

    val api: CamDdnsApi = apiFactory { _account.value?.token }

    suspend fun loginPassword(username: String, password: String): LoginOutcome = remember(api.loginPassword(username, password))

    suspend fun loginTwoFa(ticket: String, code: String): LoginOutcome = remember(api.loginTwoFa(ticket, code))

    suspend fun loginGoogle(idToken: String): LoginOutcome = remember(api.loginGoogle(idToken))

    suspend fun logout() {
        try { api.logout() } catch (_: Exception) { }
        clear()
    }

    /** Gọi API cần đăng nhập; phiên hết hạn (401) thì xoá phiên rồi ném lại [DdnsAuthException]. */
    suspend fun <T> call(block: suspend CamDdnsApi.() -> T): T =
        try { api.block() } catch (e: DdnsAuthException) { clear(); throw e }

    private fun remember(outcome: LoginOutcome): LoginOutcome {
        if (outcome is LoginOutcome.Success) {
            val name = outcome.user.fullName?.takeIf { it.isNotBlank() } ?: outcome.user.username
            val s = StoredSession(outcome.token, name, outcome.user.email.takeIf { it.isNotBlank() })
            store.write(s)
            _account.value = s
        }
        return outcome
    }

    private fun clear() {
        store.write(null)
        _account.value = null
    }
}
