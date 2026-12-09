package com.scanipcamera.app.data.ddns

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DahuaNetworkJsonTest {
    private val network = """{"params":{"table":{"DefaultInterface":"eth0","Domain":"dahua","Hostname":"XVR",
        "eth0":{"DefaultGateway":"192.168.1.1","DhcpEnable":false,"DnsServers":["8.8.8.8","8.8.4.4"],"IPAddress":"192.168.1.252",
        "MTU":1500,"PhysicalAddress":"14:a7:8b:c4:b2:09","SubnetMask":"255.255.255.0"}}}}"""
    private val upnp = """{"params":{"table":{"Enable":true,"MapTable":[
        {"Enable":false,"InnerPort":8089,"OuterPort":80,"Protocol":"TCP","ServiceName":"HTTP"},
        {"Enable":true,"InnerPort":37777,"OuterPort":37777,"Protocol":"TCP","ServiceName":"TCP"}]}}}"""

    @Test fun read_network_eth0() {
        assertEquals(DvrNetwork("192.168.1.252", "255.255.255.0", "192.168.1.1", listOf("8.8.8.8", "8.8.4.4"), false),
            DahuaNetworkJson.readNetwork(network))
    }

    @Test fun apply_dns_keeps_other_fields() {
        val out = JsonParser.parseString(DahuaNetworkJson.applyDns(network, "1.1.1.1", "8.8.8.8")).asJsonObject
        val eth = out.getAsJsonObject("eth0")
        assertEquals("1.1.1.1", eth.getAsJsonArray("DnsServers")[0].asString)
        assertEquals("8.8.8.8", eth.getAsJsonArray("DnsServers")[1].asString)
        assertEquals(1500, eth.get("MTU").asInt)
        assertEquals("XVR", out.get("Hostname").asString)
    }

    @Test fun read_upnp_maps() {
        val u = DahuaNetworkJson.readUpnp(upnp)!!
        assertTrue(u.enabled)
        assertEquals(PortMap("HTTP", 8089, 80, false), u.maps[0])
        assertEquals(PortMap("TCP", 37777, 37777, true), u.maps[1])
    }

    @Test fun warnings_empty_dns() {
        val w = networkWarnings(DvrNetwork("192.168.1.252", "255.255.255.0", "192.168.1.1", listOf("0.0.0.0", ""), false))
        assertEquals(listOf("Đầu ghi chưa có DNS: không phân giải được tên máy chủ DDNS, nên đặt DNS 8.8.8.8 / 8.8.4.4"), w)
    }

    @Test fun warnings_gateway_other_subnet() {
        val w = networkWarnings(DvrNetwork("192.168.1.252", "255.255.255.0", "192.168.0.1", listOf("8.8.8.8"), false))
        assertEquals(listOf("Gateway 192.168.0.1 khác lớp mạng với IP 192.168.1.252: đầu ghi không ra được internet"), w)
    }

    @Test fun no_warnings_ok() {
        assertEquals(emptyList<String>(), networkWarnings(DvrNetwork("192.168.1.252", "255.255.255.0", "192.168.1.1", listOf("8.8.8.8"), false)))
    }
}
