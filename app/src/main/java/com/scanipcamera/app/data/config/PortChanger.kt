package com.scanipcamera.app.data.config

import com.scanipcamera.app.data.model.CameraDevice
import com.scanipcamera.app.data.model.DeviceBrand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/** Ba loại cổng đổi được trên thẻ thiết bị. */
enum class PortKind(val label: String) { WEB("Web"), SDK("SDK"), RTSP("RTSP") }

/** Cổng của một thiết bị khác trong danh sách (để cảnh báo trùng khi NAT). */
data class OtherPorts(val ip: String, val ports: Map<PortKind, Int>)

fun portChangeSupported(brand: DeviceBrand): Boolean = brand in setOf(
    DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION, DeviceBrand.HIKVISION, DeviceBrand.EZVIZ
)

private fun isHikFamily(brand: DeviceBrand) = brand == DeviceBrand.HIKVISION || brand == DeviceBrand.EZVIZ

// ---------------- Dahua (configManager.cgi) ----------------
private fun dahuaKey(kind: PortKind) = when (kind) {
    PortKind.WEB -> "Web.Port"; PortKind.SDK -> "DVRIP.TCPPort"; PortKind.RTSP -> "RTSP.Port"
}
private fun dahuaConfigName(kind: PortKind) = dahuaKey(kind).substringBefore('.')

fun dahuaSetPortQuery(kind: PortKind, port: Int): String = "action=setConfig&${dahuaKey(kind)}=$port"

fun dahuaReadPort(kind: PortKind, body: String): Int? {
    val key = "table.${dahuaKey(kind)}="
    return body.lineSequence().map { it.trim() }.firstOrNull { it.startsWith(key) }?.removePrefix(key)?.trim()?.toIntOrNull()
}

// ---------------- Hikvision (ISAPI /Security/adminAccesses) ----------------
private fun hikProtocol(kind: PortKind) = when (kind) {
    PortKind.WEB -> "HTTP"; PortKind.SDK -> "DEV_MANAGE"; PortKind.RTSP -> "RTSP"
}
private val HIK_BLOCK = Regex("<AdminAccessProtocol>.*?</AdminAccessProtocol>", RegexOption.DOT_MATCHES_ALL)

fun hikReadPorts(xml: String): Map<PortKind, Int> = HIK_BLOCK.findAll(xml).mapNotNull { m ->
    val proto = Regex("""<protocol>\s*([^<]+?)\s*</protocol>""").find(m.value)?.groupValues?.get(1) ?: return@mapNotNull null
    val port = Regex("""<portNo>\s*(\d+)\s*</portNo>""").find(m.value)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
    PortKind.values().firstOrNull { hikProtocol(it).equals(proto, true) }?.let { it to port }
}.toMap()

/** Đổi `portNo` của đúng giao thức, giữ nguyên phần còn lại của XML. */
fun hikApplyPort(xml: String, kind: PortKind, port: Int): String = HIK_BLOCK.replace(xml) { m ->
    val proto = Regex("""<protocol>\s*([^<]+?)\s*</protocol>""").find(m.value)?.groupValues?.get(1)
    if (proto.equals(hikProtocol(kind), true)) m.value.replace(Regex("""<portNo>\s*\d+\s*</portNo>"""), "<portNo>$port</portNo>") else m.value
}

// ---------------- Kiểm tra ----------------
fun validatePort(kind: PortKind, newPort: Int, own: Map<PortKind, Int>): String? {
    if (newPort !in 1..65535) return "Cổng phải từ 1 đến 65535"
    own.entries.firstOrNull { it.key != kind && it.value == newPort }?.let {
        return "Cổng $newPort đang dùng cho ${it.key.label} của chính thiết bị này"
    }
    return null
}

fun portConflictWarning(kind: PortKind, newPort: Int, others: List<OtherPorts>): String? =
    others.firstOrNull { it.ports[kind] == newPort }?.let {
        "Thiết bị ${it.ip} cũng dùng cổng ${kind.label} $newPort: nếu NAT qua cùng modem sẽ bị trùng"
    }

fun portChangeNote(kind: PortKind, ip: String, newPort: Int): String = when (kind) {
    PortKind.WEB -> "Sau khi đổi, vào web thiết bị bằng $ip:$newPort; nhớ sửa NAT trên modem nếu đã mở cổng cũ."
    PortKind.SDK -> "Phần mềm CMS, app iDMSS/SmartPSS/iVMS và NAT trên modem phải sửa theo cổng $newPort."
    PortKind.RTSP -> "Các đường link RTSP xem camera sẽ đổi sang cổng $newPort."
}

/** Các cổng hiện tại của thiết bị (0 = chưa biết). */
fun CameraDevice.portMap(): Map<PortKind, Int> =
    mapOf(PortKind.WEB to httpPort, PortKind.SDK to sdkPort, PortKind.RTSP to rtspPort).filterValues { it > 0 }

/** Ghi cổng mới vào thiết bị rồi chờ cổng mới mở (tối đa ~45 giây). */
class PortChanger(private val http: CameraConfigService = CameraConfigService()) {

    suspend fun changePort(device: CameraDevice, kind: PortKind, newPort: Int, user: String, pass: String): Result<Unit> = withContext(Dispatchers.IO) {
        val ip = device.ipv4Address
        val web = if (device.httpPort > 0) device.httpPort else 80
        val sent = if (isHikFamily(device.brand)) {
            val url = "http://$ip:$web/ISAPI/Security/adminAccesses"
            http.sendHttpRequest(url, "GET", null, user, pass).mapCatching { xml ->
                if (hikReadPorts(xml)[kind] == null) throw Exception("Thiết bị không có mục cổng ${kind.label}")
                http.sendHttpRequest(url, "PUT", hikApplyPort(xml, kind, newPort), user, pass).getOrThrow()
            }
        } else {
            http.sendHttpRequest("http://$ip:$web/cgi-bin/configManager.cgi?" + dahuaSetPortQuery(kind, newPort), "GET", null, user, pass)
                .mapCatching { body -> if (!body.contains("OK", true)) throw Exception("Thiết bị không nhận lệnh: ${body.take(80)}") }
        }
        sent.exceptionOrNull()?.let { e ->
            val msg = e.message.orEmpty()
            return@withContext Result.failure(Exception(if (msg.contains("401")) "Sai tài khoản/mật khẩu thiết bị" else "Đổi cổng thất bại: $msg"))
        }
        if (waitPortOpen(ip, newPort)) Result.success(Unit)
        else Result.failure(Exception("Đã gửi lệnh nhưng cổng $newPort chưa mở sau 45 giây: thiết bị có thể đang khởi động lại, kiểm tra lại sau"))
    }

    private suspend fun waitPortOpen(ip: String, port: Int, timeoutMs: Long = 45_000, stepMs: Long = 3_000): Boolean {
        var waited = 0L
        while (waited <= timeoutMs) {
            val ok = runCatching { Socket().use { it.connect(InetSocketAddress(ip, port), 1500); true } }.getOrDefault(false)
            if (ok) return true
            delay(stepMs); waited += stepMs
        }
        return false
    }
}
