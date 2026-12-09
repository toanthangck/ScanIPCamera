package com.scanipcamera.app.data.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PortChangerTest {
    private val hikXml = """<?xml version="1.0" encoding="UTF-8"?>
<AdminAccessProtocolList version="2.0" xmlns="http://www.hikvision.com/ver20/XMLSchema">
<AdminAccessProtocol><id>1</id><enabled>true</enabled><protocol>HTTP</protocol><portNo>80</portNo></AdminAccessProtocol>
<AdminAccessProtocol><id>2</id><enabled>true</enabled><protocol>HTTPS</protocol><portNo>443</portNo></AdminAccessProtocol>
<AdminAccessProtocol><id>3</id><enabled>true</enabled><protocol>DEV_MANAGE</protocol><portNo>8000</portNo></AdminAccessProtocol>
<AdminAccessProtocol><id>4</id><enabled>true</enabled><protocol>RTSP</protocol><portNo>554</portNo></AdminAccessProtocol>
</AdminAccessProtocolList>"""

    @Test fun dahua_query_per_kind() {
        assertEquals("action=setConfig&Web.Port=8090", dahuaSetPortQuery(PortKind.WEB, 8090))
        assertEquals("action=setConfig&DVRIP.TCPPort=37778", dahuaSetPortQuery(PortKind.SDK, 37778))
        assertEquals("action=setConfig&RTSP.Port=555", dahuaSetPortQuery(PortKind.RTSP, 555))
    }

    @Test fun dahua_read_port_from_config() {
        assertEquals(8089, dahuaReadPort(PortKind.WEB, "table.Web.Enable=true\r\ntable.Web.Port=8089\r\n"))
        assertEquals(37777, dahuaReadPort(PortKind.SDK, "table.DVRIP.MCASTPort=36666\ntable.DVRIP.TCPPort=37777\ntable.DVRIP.UDPPort=37778\n"))
        assertEquals(554, dahuaReadPort(PortKind.RTSP, "table.RTSP.Port=554\ntable.RTSP.RTP.EndPort=40000\n"))
    }

    @Test fun hik_read_ports() {
        assertEquals(mapOf(PortKind.WEB to 80, PortKind.SDK to 8000, PortKind.RTSP to 554), hikReadPorts(hikXml))
    }

    @Test fun hik_apply_only_target_protocol() {
        val out = hikApplyPort(hikXml, PortKind.SDK, 8001)
        assertEquals(mapOf(PortKind.WEB to 80, PortKind.SDK to 8001, PortKind.RTSP to 554), hikReadPorts(out))
        assertTrue(out.contains("<protocol>HTTPS</protocol><portNo>443</portNo>"))
    }

    @Test fun validate_range() {
        assertEquals("Cổng phải từ 1 đến 65535", validatePort(PortKind.WEB, 0, emptyMap()))
        assertEquals("Cổng phải từ 1 đến 65535", validatePort(PortKind.WEB, 70000, emptyMap()))
        assertNull(validatePort(PortKind.WEB, 8090, mapOf(PortKind.WEB to 80, PortKind.SDK to 37777)))
    }

    @Test fun validate_rejects_duplicate_own_port() {
        assertEquals("Cổng 37777 đang dùng cho SDK của chính thiết bị này",
            validatePort(PortKind.WEB, 37777, mapOf(PortKind.WEB to 80, PortKind.SDK to 37777, PortKind.RTSP to 554)))
    }

    @Test fun conflict_warning_other_device() {
        val others = listOf(OtherPorts("192.168.1.181", mapOf(PortKind.WEB to 8090, PortKind.SDK to 37777)))
        assertEquals("Thiết bị 192.168.1.181 cũng dùng cổng Web 8090: nếu NAT qua cùng modem sẽ bị trùng",
            portConflictWarning(PortKind.WEB, 8090, others))
        assertNull(portConflictWarning(PortKind.WEB, 8091, others))
    }
}
