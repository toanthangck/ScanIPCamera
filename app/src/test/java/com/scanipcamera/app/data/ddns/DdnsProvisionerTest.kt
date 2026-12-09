package com.scanipcamera.app.data.ddns

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DdnsProvisionerTest {
    private val target = DvrTarget("192.168.1.252", 37777, 80, 554, "admin", "pw", "DHI-XVR4108", "3L00140PAZ334DC", "14:a7:8b:c4:b2:09")
    private val created = Subdomain(5, "nhaanhhung", "nhaanhhung.cameratuson.com", "0.0.0.0", "active", "nhaanhhung", "p1", DdnsNaming.buildDeviceNote(target.serial, target.mac), null)
    private val cfg = RouterConfigs("nhaanhhung.cameratuson.com", "nhaanhhung", "nhaanhhung", "p1", "cameratrungthuc.com", "nhaanhhung")
    private val plan = ProvisionPlan("nhaanhhung", 2, "Anh Hùng", "0912", reuse = null)

    private class FakeBackend(
        var subs: MutableList<Subdomain> = mutableListOf(),
        var createError: Exception? = null,
        var wan: String? = "113.186.180.52",
        var authFail: Boolean = false
    ) : DdnsBackend {
        var createCalls = 0
        var lastCreate: SubdomainCreate? = null
        var listCalls = 0
        /** Sau bao nhiêu lần listSubdomains thì đầu ghi "báo về" (đổi last_updated_at). */
        var checkinAfterLists = 2
        var checkedPorts: List<Int>? = null
        override suspend fun rootDomains() = listOf(RootDomain(1, "cameratrungthuc.com", true), RootDomain(2, "cameratuson.com", false))
        override suspend fun myIp() = wan
        var lookups = mutableMapOf<String, LookupResult>()
        var aRecords = mutableMapOf<String, List<String>>()
        val lookedUp = mutableListOf<String>()
        override suspend fun publicLookup(fqdn: String): LookupResult? { lookedUp += fqdn; return lookups[fqdn] }
        override suspend fun resolveA(host: String): List<String> = aRecords[host] ?: emptyList()
        var notesUpdate: Pair<Int, String>? = null
        override suspend fun updateNotes(id: Int, notes: String) { notesUpdate = id to notes }
        override suspend fun listSubdomains(): List<Subdomain> {
            if (authFail) throw DdnsAuthException()
            listCalls++
            if (listCalls > checkinAfterLists) subs = subs.map { it.copy(currentIp = "113.186.180.52", lastUpdatedAt = "2026-11-28T15:00:00") }.toMutableList()
            return subs
        }
        override suspend fun createSubdomain(req: SubdomainCreate): Subdomain {
            createCalls++; lastCreate = req
            createError?.let { throw it }
            val s = Subdomain(5, req.subdomainPrefix, req.subdomainPrefix + ".cameratuson.com", req.initialIp ?: "0.0.0.0", "active", req.subdomainPrefix, "p1", req.notes, null)
            subs.add(s); return s
        }
        override suspend fun routerConfigs(subdomainId: Int) = RouterConfigs("nhaanhhung.cameratuson.com", "nhaanhhung", "nhaanhhung", "p1", "cameratrungthuc.com", "nhaanhhung")
        var checkedHost: String? = null
        override suspend fun checkPorts(host: String, ports: List<Int>): Map<Int, Boolean> { checkedHost = host; checkedPorts = ports; return ports.associateWith { it != 80 } }
    }

    private class FakeDvr(var loginError: String? = null, var writeError: String? = null) : DvrDdnsPort {
        var written: DahuaDdnsSettings? = null
        var current = listOf(DahuaDdnsSettings(true, "Dyndns DDNS", "cameratrungthuc.com", 80, "backhoahuong", "backhoahuong", "x"))
        override suspend fun checkLogin(t: DvrTarget) = loginError?.let { Result.failure<Unit>(Exception(it)) } ?: Result.success(Unit)
        override suspend fun getDdnsConfig(t: DvrTarget) = Result.success(current)
        var network: DvrNetwork? = DvrNetwork("192.168.1.252", "255.255.255.0", "192.168.1.1", listOf("8.8.8.8"), false)
        var upnp: UpnpInfo? = UpnpInfo(true, listOf(PortMap("TCP", 37777, 37777, false)))
        var dnsSet: Pair<String, String>? = null
        override suspend fun getNetworkInfo(t: DvrTarget) = Result.success(network to upnp)
        override suspend fun setDns(t: DvrTarget, dns1: String, dns2: String): Result<Unit> { dnsSet = dns1 to dns2; return Result.success(Unit) }
        override suspend fun setDdnsConfig(t: DvrTarget, s: DahuaDdnsSettings): Result<Unit> {
            writeError?.let { return Result.failure(Exception(it)) }
            written = s; return Result.success(Unit)
        }
    }

    private fun prov(b: DdnsBackend, d: DvrDdnsPort) = DdnsProvisioner(b, d, pollIntervalMs = 5_000, pollTimeoutMs = 120_000)

    @Test fun inspect_wrong_dvr_password_creates_nothing() = runTest {
        val b = FakeBackend()
        val r = prov(b, FakeDvr(loginError = "Đăng nhập đầu ghi thất bại: Sai mật khẩu")).inspect(target)
        assertEquals("Đăng nhập đầu ghi thất bại: Sai mật khẩu", r.dvrError)
        assertEquals(0, b.createCalls); assertEquals(0, b.listCalls)
    }

    @Test fun inspect_finds_existing_by_serial() = runTest {
        val b = FakeBackend(subs = mutableListOf(created.copy(id = 9)), )
        val r = prov(b, FakeDvr()).inspect(target)
        assertEquals(9, r.existing?.id)
        assertEquals(2, r.rootDomains.size)
        assertEquals("113.186.180.52", r.wanIp)
        assertEquals("backhoahuong", r.currentDdns.single().domain)
    }

    @Test fun inspect_auth_expired_reports_relogin() = runTest {
        val r = prov(FakeBackend(authFail = true), FakeDvr()).inspect(target)
        assertTrue(r.backendError!!.contains("đăng nhập lại"))
    }

    @Test fun provision_happy_path() = runTest {
        val b = FakeBackend(); val d = FakeDvr()
        val steps = prov(b, d).provision(target, plan).toList()
        val kinds = steps.map { it::class.simpleName }.distinct()
        assertEquals(listOf("Creating", "Created", "Writing", "Written", "WaitingIp", "IpOk", "PortsChecked", "Done"), kinds)
        assertEquals(DahuaDdnsSettings(true, "Dyndns DDNS", "cameratrungthuc.com", 80, "nhaanhhung.cameratuson.com", "nhaanhhung", "p1"), d.written)
        val req = b.lastCreate!!
        assertEquals("SN:3L00140PAZ334DC; MAC:14:a7:8b:c4:b2:09; tạo từ app Scan IP", req.notes)
        assertEquals("37777,80,554", req.checkPorts)
        assertEquals("DHI-XVR4108", req.deviceModel)
        assertEquals("113.186.180.52", req.initialIp)
        assertEquals(listOf(37777, 80, 554), b.checkedPorts)
        assertEquals(mapOf(37777 to true, 80 to false, 554 to true), (steps.first { it is ProvisionStep.PortsChecked } as ProvisionStep.PortsChecked).ports)
    }

    @Test fun provision_reuse_skips_create() = runTest {
        val b = FakeBackend(subs = mutableListOf(created)); val d = FakeDvr()
        val steps = prov(b, d).provision(target, plan.copy(reuse = created)).toList()
        assertEquals(0, b.createCalls)
        assertTrue(steps.none { it is ProvisionStep.Creating })
        assertNotNull(d.written)
        assertTrue(steps.last() is ProvisionStep.Done)
    }

    @Test fun provision_name_taken_fails_at_create_with_detail() = runTest {
        val b = FakeBackend(createError = DdnsApiException(400, "Tên miền 'nhaanhhung.cameratuson.com' đã được đăng ký bởi người khác"))
        val d = FakeDvr()
        val last = prov(b, d).provision(target, plan).toList().last()
        assertEquals(ProvisionStep.Failed(Stage.CREATE, "Tên miền 'nhaanhhung.cameratuson.com' đã được đăng ký bởi người khác", null), last)
        assertNull(d.written)
    }

    @Test fun provision_write_fail_keeps_created() = runTest {
        val last = prov(FakeBackend(), FakeDvr(writeError = "Ghi cấu hình DDNS thất bại")).provision(target, plan).toList().last() as ProvisionStep.Failed
        assertEquals(Stage.WRITE, last.stage)
        assertEquals("nhaanhhung.cameratuson.com", last.created?.fullDomain)
        assertEquals("Ghi cấu hình DDNS thất bại", last.message)
    }

    @Test fun provision_checks_ports_on_confirmed_ip_not_domain() = runTest {
        // DNS (cả DNS của máy chủ) có thể còn nhớ 0.0.0.0 ngay sau khi tạo; kiểm tra bằng IP đầu ghi vừa báo về
        val b = FakeBackend()
        prov(b, FakeDvr()).provision(target, plan).toList()
        assertEquals("113.186.180.52", b.checkedHost)
    }

    @Test fun provision_ip_timeout_still_checks_ports() = runTest {
        val b = FakeBackend().apply { checkinAfterLists = Int.MAX_VALUE }
        val steps = prov(b, FakeDvr()).provision(target, plan).toList()
        assertEquals("nhaanhhung.cameratuson.com", b.checkedHost)
        assertTrue(steps.any { it is ProvisionStep.IpTimeout })
        assertTrue(steps.none { it is ProvisionStep.IpOk })
        assertTrue(steps.any { it is ProvisionStep.PortsChecked })
        assertTrue(steps.last() is ProvisionStep.Done)
    }

    @Test fun provision_ip_ok_requires_device_checkin_not_initial_ip() = runTest {
        // Máy chủ đặt sẵn current_ip = IP WAN khi tạo; chưa được coi là OK cho tới khi last_updated_at đổi
        val b = FakeBackend().apply { checkinAfterLists = 3 }
        val steps = prov(b, FakeDvr()).provision(target, plan).toList()
        val waits = steps.filterIsInstance<ProvisionStep.WaitingIp>()
        assertTrue(waits.size >= 3)
        assertTrue(steps.any { it is ProvisionStep.IpOk })
    }

    @Test fun provision_without_wan_ip_sends_null_initial_ip() = runTest {
        val b = FakeBackend(wan = null)
        val steps = prov(b, FakeDvr()).provision(target, plan).toList()
        assertNull(b.lastCreate!!.initialIp)
        assertEquals("113.186.180.52", (steps.first { it is ProvisionStep.IpOk } as ProvisionStep.IpOk).ip)
    }

    @Test fun provision_auth_expired_fails_with_relogin_message() = runTest {
        val b = FakeBackend(createError = DdnsAuthException())
        val last = prov(b, FakeDvr()).provision(target, plan).toList().last() as ProvisionStep.Failed
        assertTrue(last.message.contains("đăng nhập lại"))
    }

    @Test fun ports_skip_zero_and_duplicates() = runTest {
        val b = FakeBackend()
        prov(b, FakeDvr()).provision(target.copy(httpPort = 0, rtspPort = 37777), plan).toList()
        assertEquals(listOf(37777), b.checkedPorts)
        assertEquals("37777", b.lastCreate!!.checkPorts)
    }

    @Test fun inspect_health_for_enabled_entries() = runTest {
        val b = FakeBackend().apply {
            lookups["toanthangts.cameratrungthuc.com"] = LookupResult("toanthangts.cameratrungthuc.com", "online", 2)
            aRecords["k.ddns.net"] = listOf("113.186.180.52")
        }
        val d = FakeDvr().apply {
            current = listOf(
                DahuaDdnsSettings(false, "Private DDNS", "www.dahuaddns.com", 12366, "x.dahuaddns.com", "", ""),
                DahuaDdnsSettings(true, "Dyndns DDNS", "ddnsvn.cameratuson.com", 80, "toanthangts", "toanthangts", "p"),
                DahuaDdnsSettings(true, "NO-IP DDNS", "dynupdate.no-ip.com", 80, "k.ddns.net", "k", "p")
            )
        }
        val r = prov(b, d).inspect(target)
        assertEquals(DdnsHealth.Online(2), r.health["Dyndns DDNS"])
        assertEquals(DdnsHealth.PointsToWan, r.health["NO-IP DDNS"])
        assertEquals(null, r.health["Private DDNS"])
        assertEquals(listOf("toanthangts.cameratrungthuc.com"), b.lookedUp.filter { it.endsWith("cameratrungthuc.com") })
    }

    @Test fun provision_writes_selected_slot() = runTest {
        val d = FakeDvr()
        prov(FakeBackend(), d).provision(target, plan.copy(slot = DdnsProvisioner.NOIP_TYPE)).toList()
        assertEquals("NO-IP DDNS", d.written?.serverType)
        assertEquals("nhaanhhung.cameratuson.com", d.written?.domain)
    }

    @Test fun inspect_reports_network_and_own_subs() = runTest {
        val b = FakeBackend(subs = mutableListOf(Subdomain(7, "backhoahuong", "backhoahuong.cameratuson.com", ddnsUsername = "backhoahuong", ddnsPassword = "x")))
        val d = FakeDvr()
        val r = prov(b, d).inspect(target)
        assertEquals(d.network, r.network)
        assertEquals(d.upnp, r.upnp)
        assertEquals(7, r.ownSubs["Dyndns DDNS"]?.id)
    }

    @Test fun provision_sets_keepalive() = runTest {
        val d = FakeDvr()
        prov(FakeBackend(), d).provision(target, plan.copy(keepAliveMin = 10)).toList()
        assertEquals(10, d.written?.keepAliveMin)
    }

    @Test fun inspect_lists_waiting_domains() = runTest {
        val w = Subdomain(21, "kho-a", "kho-a.cameratuson.com", healthStatus = "waiting")
        val b = FakeBackend(subs = mutableListOf(w, Subdomain(22, "x", "x.cameratuson.com", healthStatus = "online")))
        assertEquals(listOf(21), prov(b, FakeDvr()).inspect(target).waiting.map { it.id })
    }

    @Test fun provision_reuse_updates_notes() = runTest {
        val w = Subdomain(21, "kho-a", "kho-a.cameratuson.com", notes = "SN:KHAC", healthStatus = "waiting")
        val b = FakeBackend(subs = mutableListOf(w))
        prov(b, FakeDvr()).provision(target, plan.copy(reuse = w)).toList()
        assertEquals(21 to DdnsNaming.buildDeviceNote(target.serial, target.mac), b.notesUpdate)
    }

    @Test fun provision_reuse_keeps_matching_notes() = runTest {
        val w = Subdomain(21, "kho-a", "kho-a.cameratuson.com", notes = DdnsNaming.buildDeviceNote(target.serial, target.mac))
        val b = FakeBackend(subs = mutableListOf(w))
        prov(b, FakeDvr()).provision(target, plan.copy(reuse = w)).toList()
        assertEquals(null, b.notesUpdate)
    }
}
