package com.scanipcamera.app.data.ddns

/** Biểu tượng từng hạng, giống `static/tier-badge.js` của trang web. */
enum class TierIcon { HOURGLASS, SHIELD, STARS, CROWN, DIAMOND }

enum class StatusTone { OK, WARN, BAD }

/** Cách vẽ huy hiệu một hạng: [color] dạng ARGB. */
data class TierStyle(val code: String, val name: String, val color: Long, val icon: TierIcon)

private val DEFAULTS = mapOf(
    "free" to (0xFF94A3B8L to TierIcon.HOURGLASS),
    "bronze" to (0xFFB45309L to TierIcon.SHIELD),
    "silver" to (0xFF9CA3AFL to TierIcon.STARS),
    "gold" to (0xFFD4A017L to TierIcon.CROWN),
    "premium" to (0xFF1E1B4BL to TierIcon.DIAMOND)
)
private val HEX = Regex("^#[0-9A-Fa-f]{6}$")

/** Màu lấy từ máy chủ nếu đúng dạng #RRGGBB, không thì màu mặc định; mã lạ dùng kiểu Miễn phí. */
fun tierStyle(info: AccountInfo): TierStyle {
    val (defColor, icon) = DEFAULTS[info.tier] ?: DEFAULTS.getValue("free")
    val color = info.badgeColor?.takeIf { HEX.matches(it) }?.let { 0xFF000000L or it.substring(1).toLong(16) } ?: defColor
    return TierStyle(info.tier, info.tierName.ifBlank { info.tier }, color, icon)
}

fun accountStatusText(info: AccountInfo): Pair<String, StatusTone> = when (info.status) {
    "active" -> "Còn hạn" to StatusTone.OK
    "expiring" -> (if (info.daysLeft != null) "Sắp hết hạn · còn ${info.daysLeft} ngày" else "Sắp hết hạn") to StatusTone.WARN
    "expired" -> "Đã hết hạn" to StatusTone.BAD
    "parked" -> "Tạm ngưng · gia hạn trên ddns.cameratuson.com" to StatusTone.BAD
    else -> info.status to StatusTone.WARN
}
