package com.scanipcamera.app.data.ddns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DdnsNamingTest {
    @Test fun slug_vietnamese() = assertEquals("nhaanhhung", DdnsNaming.suggestPrefix("Nhà anh Hùng", null, "DHI-XVR4108", "3L00140PAZ334DC"))
    @Test fun slug_d_stroke() = assertEquals("dangdinhdung", DdnsNaming.suggestPrefix("Đặng Đình Dũng", null, "", ""))
    @Test fun slug_falls_back_to_site() = assertEquals("kho-ha-dong", DdnsNaming.suggestPrefix("  ", "Kho Hà Đông", "", ""))
    @Test fun slug_falls_back_to_model_serial() = assertEquals("xvr4108-34dc", DdnsNaming.suggestPrefix(null, null, "DHI-XVR4108", "3L00140PAZ334DC"))
    @Test fun slug_strips_emoji_and_symbols() = assertTrue(DdnsNaming.isValidPrefix(DdnsNaming.suggestPrefix("🏠 Cửa hàng #1!!", null, "", "")))
    @Test fun slug_max_40() = assertTrue(DdnsNaming.suggestPrefix("a".repeat(80), null, "", "").length <= 40)
    @Test fun slug_last_resort_is_valid() = assertTrue(DdnsNaming.isValidPrefix(DdnsNaming.suggestPrefix(null, null, "", "")))
    @Test fun invalid_prefixes() { listOf("", "ab", "-abc", "abc-", "ab_c", "ABC", "a".repeat(41)).forEach { assertFalse(it, DdnsNaming.isValidPrefix(it)) } }
    @Test fun valid_prefix() = assertTrue(DdnsNaming.isValidPrefix("kho-ha-dong"))
    @Test fun note_format() = assertEquals("SN:3L00140PAZ334DC; MAC:14:a7:8b:c4:b2:09; tạo từ app Scan IP", DdnsNaming.buildDeviceNote("3L00140PAZ334DC", "14-A7-8B-C4-B2-09"))
    @Test fun note_roundtrip() {
        val n = DdnsNaming.buildDeviceNote("3L00140PAZ334DC", "14-A7-8B-C4-B2-09")
        assertTrue(DdnsNaming.noteMatchesDevice(n, "3L00140PAZ334DC", ""))
        assertTrue(DdnsNaming.noteMatchesDevice(n, "", "14:a7:8b:c4:b2:09"))
    }
    @Test fun note_no_false_match() = assertFalse(DdnsNaming.noteMatchesDevice("SN:3L00140PAZ334DCX", "3L00140PAZ334DC", ""))
    @Test fun note_null() = assertFalse(DdnsNaming.noteMatchesDevice(null, "X", "Y"))
    @Test fun note_blank_ids_never_match() = assertFalse(DdnsNaming.noteMatchesDevice("SN:; MAC:", "", ""))

    private fun r(id: Int, d: String, primary: Boolean = false, owner: Int? = null) = RootDomain(id, d, primary, owner)

    @Test fun order_puts_cameratuson_first() {
        val out = DdnsNaming.orderRoots(listOf(r(1, "cameratrungthuc.com", true), r(2, "cameratuson.com"), r(3, "abc.vn")))
        assertEquals(listOf(2, 1, 3), out.map { it.id })
    }

    @Test fun order_keeps_brand_and_unknown_order() {
        val out = DdnsNaming.orderRoots(listOf(r(9, "x.vn", owner = 4), r(8, "y.vn"), r(2, "cameratuson.com")))
        assertEquals(listOf(2, 9, 8), out.map { it.id })
        assertTrue(out[1].isBrand); assertFalse(out[2].isBrand)
    }

    @Test fun default_root_when_no_cameratuson() {
        assertEquals(1, DdnsNaming.defaultRootId(listOf(r(1, "cameratrungthuc.com"))))
        assertEquals(null, DdnsNaming.defaultRootId(emptyList()))
    }

    @Test fun order_case_insensitive() {
        val out = DdnsNaming.orderRoots(listOf(r(1, "cameratrungthuc.com"), r(2, "CameraTuSon.com")))
        assertEquals(listOf(2, 1), out.map { it.id })
    }
}
