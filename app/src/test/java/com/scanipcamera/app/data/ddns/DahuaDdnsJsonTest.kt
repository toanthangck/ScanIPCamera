package com.scanipcamera.app.data.ddns

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DahuaDdnsJsonTest {
    private val sample = javaClass.classLoader!!.getResource("dahua_ddns_sample.json")!!.readText()
    private val target = DahuaDdnsSettings(true, "Dyndns DDNS", "cameratrungthuc.com", 80, "nhaanhhung.cameratuson.com", "nhaanhhung", "secretpw")

    @Test fun read_parses_entries() {
        val list = DahuaDdnsJson.read(sample)
        assertEquals(4, list.size)
        assertEquals(DahuaDdnsSettings(true, "Dyndns DDNS", "cameratrungthuc.com", 80, "backhoahuong", "backhoahuong", "x2", keepAliveMin = 5), list[1])
        assertEquals("Private DDNS", list[0].serverType)
    }

    @Test fun read_accepts_bare_table_array() {
        val table = JsonParser.parseString(sample).asJsonObject.getAsJsonObject("params").getAsJsonArray("table").toString()
        assertEquals(4, DahuaDdnsJson.read(table).size)
    }

    @Test fun apply_sets_target_entry() {
        val out = DahuaDdnsJson.read(DahuaDdnsJson.apply(sample, target))
        assertEquals(target.copy(keepAliveMin = 5), out[1])
    }

    @Test fun apply_leaves_other_entries_untouched() {
        val before = DahuaDdnsJson.read(sample)
        val out = DahuaDdnsJson.read(DahuaDdnsJson.apply(sample, target))
        assertEquals(before[0], out[0]); assertEquals(before[2], out[2]); assertEquals(before[3], out[3])
    }

    @Test fun apply_returns_table_array_and_preserves_unknown_fields() {
        val arr = JsonParser.parseString(DahuaDdnsJson.apply(sample, target)).asJsonArray
        val e = arr[1].asJsonObject
        assertEquals(5, e.get("KeepAlive").asInt)
        assertEquals("Dyndns DDNS", e.get("Name").asString)
        assertTrue(e.has("DefaultHostName"))
    }

    @Test fun apply_missing_type_uses_first_custom_entry() {
        val out = DahuaDdnsJson.read(DahuaDdnsJson.apply(sample, target.copy(serverType = "Không có")))
        assertEquals("nhaanhhung.cameratuson.com", out[1].domain)
        assertEquals("Dyndns DDNS", out[1].serverType)
    }

    @Test fun password_not_in_toString() = assertFalse(target.toString().contains("secretpw"))

    @Test fun read_parses_keepalive_and_default_host() {
        val list = DahuaDdnsJson.read(sample)
        assertEquals(5, list[0].keepAliveMin)
        assertEquals("14A78BC4B209.dahuaddns.com", list[0].defaultHostName)
        assertEquals(null, list[1].defaultHostName)
    }

    @Test fun apply_sets_keepalive_when_given() {
        val arr = JsonParser.parseString(DahuaDdnsJson.apply(sample, target.copy(keepAliveMin = 10))).asJsonArray
        assertEquals(10, arr[1].asJsonObject.get("KeepAlive").asInt)
    }

    @Test fun apply_keeps_keepalive_when_null() {
        val arr = JsonParser.parseString(DahuaDdnsJson.apply(sample, target)).asJsonArray
        assertEquals(5, arr[1].asJsonObject.get("KeepAlive").asInt)
    }
}
