package com.scanipcamera.app.data.ddns

import org.junit.Assert.assertEquals
import org.junit.Test

class DomainsLogicTest {
    private fun sub(id: Int, full: String, health: String?, name: String? = null, phone: String? = null,
                    expStatus: String? = null, days: Int? = null, exp: String? = null) =
        Subdomain(id, full.substringBefore('.'), full, healthStatus = health, customerName = name, customerPhone = phone,
            customerExpiryStatus = expStatus, customerDaysLeft = days, customerExpiresAt = exp)

    private val list = listOf(
        sub(1, "a.cameratuson.com", "online", "Anh Hùng", "0912"),
        sub(2, "b.cameratuson.com", "offline", "Chị Lan"),
        sub(3, "c.cameratrungthuc.com", "waiting"),
        sub(4, "d.cameratuson.com", "warning", expStatus = "expiring", days = 5),
        sub(5, "e.cameratuson.com", "online", expStatus = "expired")
    )

    @Test fun filter_waiting_and_query() {
        assertEquals(listOf(3), filterDomains(list, DomainFilter.WAITING, "").map { it.id })
        assertEquals(listOf(1), filterDomains(list, DomainFilter.ALL, "hùng").map { it.id })
        assertEquals(listOf(1), filterDomains(list, DomainFilter.ALL, "0912").map { it.id })
        assertEquals(listOf(1, 5), filterDomains(list, DomainFilter.ONLINE, "").map { it.id })
        assertEquals(listOf(2, 4), filterDomains(list, DomainFilter.OFFLINE, "").map { it.id })
    }

    @Test fun filter_expiring() {
        assertEquals(listOf(4, 5), filterDomains(list, DomainFilter.EXPIRING, "").map { it.id })
    }

    @Test fun format_server_time_to_vn() {
        assertEquals("21:39 09/12/2026", formatServerTime("2026-12-09T14:39:57"))
        assertEquals("21:39 09/12/2026", formatServerTime("2026-12-09T14:39:57.123456"))
        assertEquals(null, formatServerTime(null))
        assertEquals(null, formatServerTime("khong-phai-ngay"))
    }

    @Test fun expiry_text_none() {
        assertEquals("Không đặt hạn riêng (theo hạn gói)" to StatusTone.OK, customerExpiryText(sub(1, "a.x.com", "online")))
    }

    @Test fun expiry_text_expiring() {
        assertEquals("Còn 5 ngày · hết hạn 23:59 14/12/2026" to StatusTone.WARN,
            customerExpiryText(sub(4, "d.x.com", "online", expStatus = "expiring", days = 5, exp = "2026-12-14T16:59:59")))
        assertEquals("Đã hết hạn 23:59 01/12/2026" to StatusTone.BAD,
            customerExpiryText(sub(5, "e.x.com", "online", expStatus = "expired", exp = "2026-12-01T16:59:59")))
        assertEquals("Còn hạn · đến 23:59 09/01/2027" to StatusTone.OK,
            customerExpiryText(sub(6, "f.x.com", "online", expStatus = "active", days = 30, exp = "2027-01-09T16:59:59")))
    }
}
