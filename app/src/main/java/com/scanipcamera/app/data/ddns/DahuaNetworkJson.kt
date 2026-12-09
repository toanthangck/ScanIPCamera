package com.scanipcamera.app.data.ddns

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Mạng của đầu ghi (cấu hình "Network", card mặc định). */
data class DvrNetwork(val ip: String, val mask: String, val gateway: String, val dns: List<String>, val dhcp: Boolean)

/** Một dòng ánh xạ cổng UPnP: dịch vụ, cổng trong đầu ghi → cổng ngoài modem. */
data class PortMap(val service: String, val inner: Int, val outer: Int, val enabled: Boolean)

data class UpnpInfo(val enabled: Boolean, val maps: List<PortMap>)

/** Đọc/sửa cấu hình "Network" và "UPnP" dạng JSON của NetSDK. */
object DahuaNetworkJson {
    const val DEFAULT_DNS1 = "8.8.8.8"
    const val DEFAULT_DNS2 = "8.8.4.4"

    fun readNetwork(json: String): DvrNetwork? = runCatching {
        val eth = iface(table(JsonParser.parseString(json)))
        DvrNetwork(
            ip = eth.str("IPAddress"), mask = eth.str("SubnetMask"), gateway = eth.str("DefaultGateway"),
            dns = eth.get("DnsServers")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asString }.orEmpty(),
            dhcp = eth.get("DhcpEnable")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
        )
    }.getOrNull()

    /** Trả "table" đã đổi DNS của card mặc định (đầu vào SetNewDevConfig), giữ nguyên mọi trường khác. */
    fun applyDns(json: String, dns1: String, dns2: String): String {
        val t = table(JsonParser.parseString(json)).deepCopy()
        iface(t).add("DnsServers", JsonArray().apply { add(dns1); add(dns2) })
        return t.toString()
    }

    fun readUpnp(json: String): UpnpInfo? = runCatching {
        val t = table(JsonParser.parseString(json))
        UpnpInfo(
            enabled = t.get("Enable")?.asBoolean ?: false,
            maps = t.get("MapTable")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asJsonObject }?.map {
                PortMap(it.str("ServiceName"), it.get("InnerPort")?.asInt ?: 0, it.get("OuterPort")?.asInt ?: 0, it.get("Enable")?.asBoolean ?: false)
            }.orEmpty()
        )
    }.getOrNull()

    private fun table(root: JsonElement): JsonObject {
        val o = root.asJsonObject
        return when {
            o.has("params") -> o.getAsJsonObject("params").getAsJsonObject("table")
            o.has("table") -> o.getAsJsonObject("table")
            else -> o
        }
    }

    private fun iface(t: JsonObject): JsonObject {
        val name = t.get("DefaultInterface")?.takeIf { it.isJsonPrimitive }?.asString ?: "eth0"
        return t.getAsJsonObject(name) ?: t.getAsJsonObject("eth0") ?: throw IllegalArgumentException("Không thấy card mạng $name")
    }

    private fun JsonObject.str(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString ?: ""
}

private fun ipToLong(ip: String): Long? = ip.split(".").takeIf { it.size == 4 }
    ?.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return null }
    ?.fold(0L) { acc, n -> (acc shl 8) or n.toLong() }

/** Những lỗi mạng hay làm DDNS bật mà không cập nhật được. */
fun networkWarnings(n: DvrNetwork): List<String> {
    val out = mutableListOf<String>()
    if (n.dns.none { it.isNotBlank() && it != "0.0.0.0" }) {
        out += "Đầu ghi chưa có DNS: không phân giải được tên máy chủ DDNS, nên đặt DNS ${DahuaNetworkJson.DEFAULT_DNS1} / ${DahuaNetworkJson.DEFAULT_DNS2}"
    }
    val ip = ipToLong(n.ip); val mask = ipToLong(n.mask); val gw = ipToLong(n.gateway)
    if (n.gateway.isBlank() || n.gateway == "0.0.0.0") {
        out += "Đầu ghi chưa có gateway: không ra được internet"
    } else if (ip != null && mask != null && gw != null && (ip and mask) != (gw and mask)) {
        out += "Gateway ${n.gateway} khác lớp mạng với IP ${n.ip}: đầu ghi không ra được internet"
    }
    return out
}
