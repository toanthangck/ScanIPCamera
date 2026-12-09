package com.scanipcamera.app.data.ddns

/** Ai đứng sau một mục DDNS trên đầu ghi (đoán theo địa chỉ máy chủ / tên miền). */
enum class DdnsProvider { CAMERATUSON, NOIP, DAHUA, OTHER }

/** Tình trạng chạy thật của một mục DDNS đang bật. */
sealed interface DdnsHealth {
    data class Online(val minutes: Int?) : DdnsHealth
    data class Offline(val minutes: Int?) : DdnsHealth
    object PointsToWan : DdnsHealth
    data class PointsElsewhere(val ip: String) : DdnsHealth
    object Unknown : DdnsHealth
}

/** Kết quả `GET /api/public/lookup` của máy chủ CameraTuSon. */
data class LookupResult(val domain: String, val status: String, val minutesSinceUpdate: Int?)

val CAMERATUSON_ROOTS = listOf("cameratuson.com", "cameratrungthuc.com")
private val NOIP_SUFFIXES = listOf(
    "no-ip.com", "noip.com", "no-ip.org", "no-ip.biz", "no-ip.info", "ddns.net", "hopto.org", "zapto.org", "sytes.net",
    "servebeer.com", "serveftp.com", "servehttp.com", "myftp.biz", "myftp.org", "redirectme.net", "ddnsking.com", "3utilities.com"
)

private fun String.isUnder(root: String): Boolean {
    val h = trim().trimEnd('.').lowercase(); val r = root.lowercase()
    return h == r || h.endsWith(".$r")
}

fun ddnsProvider(s: DahuaDdnsSettings, ownRoots: Collection<String>): DdnsProvider {
    val roots = (CAMERATUSON_ROOTS + ownRoots).distinct()
    val names = listOf(s.serverHost, s.domain).filter { it.isNotBlank() }
    return when {
        s.serverType.equals("Private DDNS", true) || names.any { it.isUnder("dahuaddns.com") } -> DdnsProvider.DAHUA
        names.any { n -> roots.any { n.isUnder(it) } } -> DdnsProvider.CAMERATUSON
        names.any { n -> NOIP_SUFFIXES.any { n.isUnder(it) } } -> DdnsProvider.NOIP
        else -> DdnsProvider.OTHER
    }
}

/** Mục [slot] đang bật với tên miền khác tên sắp cài (cần hỏi ghi đè); các mục khác (NO-IP của khách…) không tính. */
fun slotConflict(current: List<DahuaDdnsSettings>, slot: String, targetFqdn: String, prefix: String): DahuaDdnsSettings? =
    current.firstOrNull {
        it.enabled && it.serverType.equals(slot, true) && it.domain.isNotBlank() &&
            !it.domain.equals(targetFqdn, true) && !it.domain.equals(prefix, true)
    }

fun dyndnsConflict(current: List<DahuaDdnsSettings>, targetFqdn: String, prefix: String): DahuaDdnsSettings? =
    slotConflict(current, DdnsProvisioner.DAHUA_TYPE, targetFqdn, prefix)

/** Tên miền của tài khoản đang đăng nhập mà mục [e] đang trỏ tới (khớp tên đầy đủ, hoặc prefix không có dấu chấm). */
fun ownSubdomainFor(e: DahuaDdnsSettings, subs: List<Subdomain>): Subdomain? {
    val d = e.domain.trim().trimEnd('.')
    if (d.isBlank()) return null
    return subs.firstOrNull { it.fullDomain.equals(d, true) } ?: if (!d.contains('.')) subs.firstOrNull { it.prefix.equals(d, true) } else null
}

/** Tài khoản/mật khẩu DDNS trên đầu ghi có khớp máy chủ không; null nếu máy chủ không trả thông tin. */
fun credsMatch(e: DahuaDdnsSettings, sub: Subdomain): Boolean? {
    val u = sub.ddnsUsername ?: return null
    val p = sub.ddnsPassword ?: return null
    val userOk = e.username.equals(u, true) || e.username.equals(sub.prefix, true) || e.username.equals(sub.fullDomain, true)
    return userOk && e.password == p
}

fun healthText(h: DdnsHealth): String = when (h) {
    is DdnsHealth.Online -> if (h.minutes != null) "Online · cập nhật ${ago(h.minutes)} trước" else "Online"
    is DdnsHealth.Offline -> if (h.minutes != null) "Offline · ${ago(h.minutes)} chưa cập nhật" else "Offline"
    DdnsHealth.PointsToWan -> "Trỏ đúng IP hiện tại"
    is DdnsHealth.PointsElsewhere -> "Đang trỏ IP khác ${h.ip}"
    DdnsHealth.Unknown -> "Không kiểm tra được"
}

private fun ago(minutes: Int): String = when {
    minutes < 60 -> "$minutes phút"
    minutes < 60 * 24 -> "${minutes / 60} giờ"
    else -> "${minutes / (60 * 24)} ngày"
}
