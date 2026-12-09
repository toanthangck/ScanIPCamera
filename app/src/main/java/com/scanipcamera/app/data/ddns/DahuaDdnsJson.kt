package com.scanipcamera.app.data.ddns

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Một mục DDNS của đầu ghi Dahua (`Protocol` = loại: "Dyndns DDNS", "NO-IP DDNS", "CN99 DDNS", "Private DDNS"). */
data class DahuaDdnsSettings(
    val enabled: Boolean,
    val serverType: String,
    val serverHost: String,
    val serverPort: Int,
    val domain: String,
    val username: String,
    val password: String,
    /** Chu kỳ đầu ghi gửi cập nhật IP (phút); null = không rõ / giữ nguyên khi ghi. */
    val keepAliveMin: Int? = null,
    /** Tên miền mặc định Dahua (mục Private DDNS), null nếu không có. */
    val defaultHostName: String? = null
) {
    override fun toString(): String =
        "DahuaDdnsSettings(enabled=$enabled, serverType=$serverType, serverHost=$serverHost, serverPort=$serverPort, domain=$domain, username=$username, password=***, keepAliveMin=$keepAliveMin)"
}

/** Đọc/sửa cấu hình "DDNS" dạng JSON của NetSDK (GetNewDevConfig/SetNewDevConfig). */
object DahuaDdnsJson {
    const val PRIVATE_TYPE = "Private DDNS"

    fun read(json: String): List<DahuaDdnsSettings> = table(JsonParser.parseString(json)).map { e ->
        val o = e.asJsonObject
        DahuaDdnsSettings(
            enabled = o.bool("Enable"),
            serverType = o.str("Protocol").ifEmpty { o.str("Name") },
            serverHost = o.str("Address"),
            serverPort = o.get("Port")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
            domain = o.str("HostName"),
            username = o.str("UserName"),
            password = o.str("Password"),
            keepAliveMin = o.get("KeepAlive")?.takeIf { it.isJsonPrimitive }?.asInt,
            defaultHostName = o.get("DefaultHostName")?.takeIf { it.isJsonObject }?.asJsonObject?.str("HostName")?.takeIf { it.isNotBlank() }
        )
    }

    /** Trả về mảng "table" đã sửa (đầu vào cho SetNewDevConfig); chỉ đổi mục đích, giữ nguyên các mục khác. */
    fun apply(json: String, s: DahuaDdnsSettings): String {
        val arr = table(JsonParser.parseString(json)).deepCopy()
        val entries = arr.map { it.asJsonObject }
        val target = entries.firstOrNull { it.str("Protocol") == s.serverType || it.str("Name") == s.serverType }
            ?: entries.firstOrNull { it.str("Protocol") != PRIVATE_TYPE }
            ?: throw IllegalArgumentException("Đầu ghi không có mục DDNS cho phép nhập máy chủ riêng")
        target.addProperty("Enable", s.enabled)
        target.addProperty("Address", s.serverHost)
        target.addProperty("Port", s.serverPort)
        target.addProperty("HostName", s.domain)
        target.addProperty("UserName", s.username)
        target.addProperty("Password", s.password)
        s.keepAliveMin?.let { target.addProperty("KeepAlive", it) }
        return arr.toString()
    }

    private fun table(root: JsonElement): JsonArray = when {
        root.isJsonArray -> root.asJsonArray
        root.isJsonObject && root.asJsonObject.has("params") -> root.asJsonObject.getAsJsonObject("params").getAsJsonArray("table")
        root.isJsonObject && root.asJsonObject.has("table") -> root.asJsonObject.getAsJsonArray("table")
        else -> throw IllegalArgumentException("Không đọc được cấu hình DDNS của đầu ghi")
    }

    private fun JsonObject.str(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString ?: ""
    private fun JsonObject.bool(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
}
