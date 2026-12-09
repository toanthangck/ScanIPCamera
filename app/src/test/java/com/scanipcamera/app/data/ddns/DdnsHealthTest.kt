package com.scanipcamera.app.data.ddns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DdnsHealthTest {
    private fun s(type: String, host: String, domain: String = "", enabled: Boolean = true) =
        DahuaDdnsSettings(enabled, type, host, 80, domain, "", "")
    private val roots = listOf("cameratuson.com", "cameratrungthuc.com")

    @Test fun provider_by_host() {
        assertEquals(DdnsProvider.CAMERATUSON, ddnsProvider(s("Dyndns DDNS", "ddnsvn.cameratuson.com", "toanthangts"), roots))
        assertEquals(DdnsProvider.CAMERATUSON, ddnsProvider(s("NO-IP DDNS", "cameratrungthuc.com", "a"), roots))
        assertEquals(DdnsProvider.NOIP, ddnsProvider(s("NO-IP DDNS", "dynupdate.no-ip.com", "abc.ddns.net"), roots))
        assertEquals(DdnsProvider.NOIP, ddnsProvider(s("NO-IP DDNS", "", "nha.hopto.org"), roots))
        assertEquals(DdnsProvider.DAHUA, ddnsProvider(s("Private DDNS", "www.dahuaddns.com"), roots))
        assertEquals(DdnsProvider.DAHUA, ddnsProvider(s("Private DDNS", ""), roots))
        assertEquals(DdnsProvider.OTHER, ddnsProvider(s("Dyndns DDNS", "members.dyndns.org", "x.dyndns.org"), roots))
    }

    @Test fun conflict_only_dyndns() {
        val noip = s("NO-IP DDNS", "dynupdate.no-ip.com", "k.ddns.net")
        assertNull(dyndnsConflict(listOf(noip), "a.cameratuson.com", "a"))
        val dyn = s("Dyndns DDNS", "ddnsvn.cameratuson.com", "toanthangts")
        assertEquals(dyn, dyndnsConflict(listOf(noip, dyn), "a.cameratuson.com", "a"))
        assertNull(dyndnsConflict(listOf(s("Dyndns DDNS", "ddnsvn.cameratuson.com", "a.cameratuson.com")), "a.cameratuson.com", "a"))
        assertNull(dyndnsConflict(listOf(s("Dyndns DDNS", "ddnsvn.cameratuson.com", "toanthangts", enabled = false)), "a.cameratuson.com", "a"))
    }

    @Test fun health_texts() {
        assertEquals("Online · cập nhật 2 phút trước", healthText(DdnsHealth.Online(2)))
        assertEquals("Offline · 1 ngày chưa cập nhật", healthText(DdnsHealth.Offline(1487)))
        assertEquals("Offline · 3 giờ chưa cập nhật", healthText(DdnsHealth.Offline(190)))
        assertEquals("Đang trỏ IP khác 1.2.3.4", healthText(DdnsHealth.PointsElsewhere("1.2.3.4")))
        assertEquals("Trỏ đúng IP hiện tại", healthText(DdnsHealth.PointsToWan))
        assertEquals("Không kiểm tra được", healthText(DdnsHealth.Unknown))
    }

    @Test fun conflict_for_selected_slot() {
        val noip = s("NO-IP DDNS", "dynupdate.no-ip.com", "k.ddns.net")
        val dyn = s("Dyndns DDNS", "ddnsvn.cameratuson.com", "toanthangts")
        assertEquals(noip, slotConflict(listOf(noip, dyn), "NO-IP DDNS", "a.cameratuson.com", "a"))
        assertEquals(dyn, slotConflict(listOf(noip, dyn), "Dyndns DDNS", "a.cameratuson.com", "a"))
        assertNull(slotConflict(listOf(dyn), "NO-IP DDNS", "a.cameratuson.com", "a"))
    }

    private fun sub(prefix: String, full: String, u: String?, p: String?) = Subdomain(1, prefix, full, ddnsUsername = u, ddnsPassword = p)

    @Test fun creds_match_and_mismatch() {
        val e = DahuaDdnsSettings(true, "Dyndns DDNS", "ddnsvn.cameratuson.com", 80, "a.cameratuson.com", "a", "pw")
        assertEquals(true, credsMatch(e, sub("a", "a.cameratuson.com", "a", "pw")))
        assertEquals(false, credsMatch(e, sub("a", "a.cameratuson.com", "a", "other")))
        assertEquals(null, credsMatch(e, sub("a", "a.cameratuson.com", null, null)))
    }

    @Test fun own_subdomain_by_fqdn_or_prefix() {
        val subs = listOf(sub("toanthangts", "toanthangts.cameratrungthuc.com", "toanthangts", "p"), sub("b", "b.cameratuson.com", "b", "p"))
        assertEquals("b.cameratuson.com", ownSubdomainFor(s("Dyndns DDNS", "x", "B.cameratuson.com"), subs)?.fullDomain)
        assertEquals("toanthangts.cameratrungthuc.com", ownSubdomainFor(s("Dyndns DDNS", "ddnsvn.cameratuson.com", "toanthangts"), subs)?.fullDomain)
        assertNull(ownSubdomainFor(s("NO-IP DDNS", "x", "k.ddns.net"), subs))
    }
}
