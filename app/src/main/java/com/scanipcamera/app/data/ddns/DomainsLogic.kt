package com.scanipcamera.app.data.ddns

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

enum class DomainFilter(val label: String) { ALL("Tất cả"), ONLINE("Online"), OFFLINE("Offline"), WAITING("Chưa nhận IP"), EXPIRING("Sắp/đã hết hạn") }

/** Lọc danh sách tên miền theo trạng thái và từ khoá (tên miền, tên khách, SĐT, ghi chú). */
fun filterDomains(list: List<Subdomain>, filter: DomainFilter, query: String): List<Subdomain> {
    val q = query.trim().lowercase()
    return list.filter { s ->
        val okFilter = when (filter) {
            DomainFilter.ALL -> true
            DomainFilter.ONLINE -> s.healthStatus == "online"
            DomainFilter.OFFLINE -> s.healthStatus == "offline" || s.healthStatus == "warning"
            DomainFilter.WAITING -> s.isWaiting
            DomainFilter.EXPIRING -> s.customerExpiryStatus == "expiring" || s.customerExpiryStatus == "expired"
        }
        okFilter && (q.isEmpty() || listOfNotNull(s.fullDomain, s.customerName, s.customerPhone, s.notes, s.deviceModel)
            .any { it.lowercase().contains(q) })
    }
}

private val VN: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

/** Giờ máy chủ (UTC, ISO không múi giờ) → "HH:mm dd/MM/yyyy" giờ Việt Nam; sai định dạng thì null. */
fun formatServerTime(iso: String?): String? {
    if (iso.isNullOrBlank() || iso.length < 19) return null
    return runCatching {
        val p = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }
        val d = p.parse(iso.take(19)) ?: return null
        SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.US).apply { timeZone = VN }.format(d)
    }.getOrNull()
}

/** Hạn dùng riêng của khách trên tên miền. */
fun customerExpiryText(s: Subdomain): Pair<String, StatusTone> {
    val at = formatServerTime(s.customerExpiresAt)
    return when (s.customerExpiryStatus) {
        null, "none" -> if (at == null) "Không đặt hạn riêng (theo hạn gói)" to StatusTone.OK else "Hạn đến $at" to StatusTone.OK
        "expiring" -> "Còn ${s.customerDaysLeft ?: "?"} ngày · hết hạn ${at ?: "?"}" to StatusTone.WARN
        "expired" -> "Đã hết hạn ${at ?: ""}".trim() to StatusTone.BAD
        else -> "Còn hạn · đến ${at ?: "?"}" to StatusTone.OK
    }
}

/** Màu theo trạng thái máy chủ. */
fun healthTone(s: Subdomain): StatusTone = when (s.healthStatus) {
    "online" -> StatusTone.OK
    "offline" -> StatusTone.BAD
    else -> StatusTone.WARN
}

fun healthLabel(s: Subdomain): String = when (s.healthStatus) {
    "online" -> "Online"; "warning" -> "Cảnh báo"; "offline" -> "Offline"; "waiting" -> "Chưa nhận IP"; "untracked" -> "Không theo dõi"
    else -> s.healthStatus ?: "?"
}
