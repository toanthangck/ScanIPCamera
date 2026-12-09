package com.scanipcamera.app.data.ddns

import org.junit.Assert.assertEquals
import org.junit.Test

class TierStyleTest {
    private fun info(tier: String, color: String? = null, status: String = "active", days: Int? = null, name: String = tier) =
        AccountInfo(tier, name, color, status, null, days, 0, 3)

    @Test fun default_colors_and_icons() {
        val expected = listOf(
            "free" to (0xFF94A3B8L to TierIcon.HOURGLASS),
            "bronze" to (0xFFB45309L to TierIcon.SHIELD),
            "silver" to (0xFF9CA3AFL to TierIcon.STARS),
            "gold" to (0xFFD4A017L to TierIcon.CROWN),
            "premium" to (0xFF1E1B4BL to TierIcon.DIAMOND)
        )
        expected.forEach { (code, ci) ->
            val s = tierStyle(info(code))
            assertEquals(code, ci.first, s.color)
            assertEquals(code, ci.second, s.icon)
        }
    }

    @Test fun server_color_wins() {
        assertEquals(0xFFFF0000L, tierStyle(info("gold", "#FF0000")).color)
    }

    @Test fun tier_style_bad_color_and_unknown_code() {
        val s = tierStyle(info("vip", "red", name = ""))
        assertEquals(TierIcon.HOURGLASS, s.icon)
        assertEquals(0xFF94A3B8L, s.color)
        assertEquals("vip", s.name)
        assertEquals("Vàng", tierStyle(info("gold", name = "Vàng")).name)
    }

    @Test fun status_texts() {
        assertEquals("Còn hạn" to StatusTone.OK, accountStatusText(info("gold", status = "active")))
        assertEquals("Sắp hết hạn · còn 5 ngày" to StatusTone.WARN, accountStatusText(info("gold", status = "expiring", days = 5)))
        assertEquals("Đã hết hạn" to StatusTone.BAD, accountStatusText(info("gold", status = "expired")))
        assertEquals("Tạm ngưng · gia hạn trên ddns.cameratuson.com" to StatusTone.BAD, accountStatusText(info("gold", status = "parked")))
        assertEquals("abc" to StatusTone.WARN, accountStatusText(info("gold", status = "abc")))
    }
}
