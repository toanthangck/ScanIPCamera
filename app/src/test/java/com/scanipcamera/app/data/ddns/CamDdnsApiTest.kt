package com.scanipcamera.app.data.ddns

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class CamDdnsApiTest {
    private lateinit var server: MockWebServer
    private var token: String? = "t"
    private lateinit var api: CamDdnsApi

    private val meJson = """{"id":7,"username":"trung","email":"trung@x.vn","full_name":"Trung","role":"user","is_active":true,"api_token":"zz","created_at":"2026-01-01T00:00:00"}"""

    @Before fun setUp() {
        server = MockWebServer(); server.start()
        api = CamDdnsApi(baseUrl = server.url("/").toString().trimEnd('/'), tokenProvider = { token })
    }
    @After fun tearDown() = server.shutdown()

    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test fun login_success_returns_token() = runTest {
        server.enqueue(json(200, """{"access_token":"abc","token_type":"bearer","role":"user","username":"trung"}"""))
        server.enqueue(json(200, meJson))
        val r = api.loginPassword("trung", "pw") as LoginOutcome.Success
        assertEquals("abc", r.token)
        assertEquals("trung@x.vn", r.user.email)
        val loginReq = server.takeRequest()
        assertEquals("/api/auth/login", loginReq.path)
        assertTrue(loginReq.body.readUtf8().contains("\"remember_me\":true"))
        assertEquals("Bearer abc", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun login_twofa_returns_ticket() = runTest {
        server.enqueue(json(200, """{"need_2fa":true,"ticket":"tk","username":"trung"}"""))
        val r = api.loginPassword("trung", "pw")
        assertEquals(LoginOutcome.NeedTwoFa("tk"), r)
    }

    @Test fun google_login_sends_credential() = runTest {
        server.enqueue(json(200, """{"access_token":"g","token_type":"bearer","role":"user","username":"trung"}"""))
        server.enqueue(json(200, meJson))
        val r = api.loginGoogle("idtok") as LoginOutcome.Success
        assertEquals("g", r.token)
        val req = server.takeRequest()
        assertEquals("/api/auth/google-login", req.path)
        assertTrue(req.body.readUtf8().contains("\"credential\":\"idtok\""))
    }

    @Test fun create_sends_snake_case_body() = runTest {
        server.enqueue(json(200, """{"id":5,"subdomain_prefix":"nhaanhhung","full_domain":"nhaanhhung.cameratuson.com","current_ip":"0.0.0.0","status":"active","ddns_username":"nhaanhhung","ddns_password":"p1","notes":"SN:X","root_domain":{"id":2,"domain":"cameratuson.com","is_active":true}}"""))
        val sub = api.createSubdomain(SubdomainCreate(subdomainPrefix = "nhaanhhung", rootDomainId = 2, initialIp = null, customerName = "Anh Hùng", customerPhone = null, deviceModel = "DHI-XVR4108", notes = "SN:X", checkPorts = "37777,80"))
        assertEquals("nhaanhhung.cameratuson.com", sub.fullDomain)
        assertEquals("p1", sub.ddnsPassword)
        val req = server.takeRequest()
        assertEquals("Bearer t", req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("\"subdomain_prefix\":\"nhaanhhung\""))
        assertTrue(body, body.contains("\"root_domain_id\":2"))
        assertTrue(body, body.contains("\"check_ports\":\"37777,80\""))
    }

    @Test fun create_conflict_maps_detail() = runTest {
        server.enqueue(json(400, """{"detail":"Tên miền 'a.b' đã được đăng ký bởi người khác"}"""))
        try { api.createSubdomain(SubdomainCreate("abc", 1)); fail() }
        catch (e: DdnsApiException) { assertEquals(400, e.httpCode); assertEquals("Tên miền 'a.b' đã được đăng ký bởi người khác", e.message) }
    }

    @Test fun validation_error_array_detail() = runTest {
        server.enqueue(json(422, """{"detail":[{"type":"missing","loc":["body","x"],"msg":"Field required"}]}"""))
        try { api.rootDomains(); fail() } catch (e: DdnsApiException) { assertEquals("Field required", e.message) }
    }

    @Test fun unauthorized_throws_auth() = runTest {
        server.enqueue(json(401, """{"detail":"Chưa đăng nhập hoặc phiên làm việc đã hết hạn"}"""))
        try { api.listSubdomains(); fail() } catch (e: DdnsAuthException) { }
    }

    @Test fun login_wrong_password_is_api_error_not_auth() = runTest {
        server.enqueue(json(401, """{"detail":"Tên đăng nhập hoặc mật khẩu không chính xác"}"""))
        try { api.loginPassword("a", "b"); fail() } catch (e: DdnsApiException) { assertEquals("Tên đăng nhập hoặc mật khẩu không chính xác", e.message) }
    }

    @Test fun root_domains_parse() = runTest {
        server.enqueue(json(200, """[{"id":1,"domain":"cameratrungthuc.com","is_active":true,"is_primary":true},{"id":2,"domain":"cameratuson.com","is_active":true,"is_primary":false}]"""))
        val d = api.rootDomains()
        assertEquals(listOf(RootDomain(1, "cameratrungthuc.com", true), RootDomain(2, "cameratuson.com", false)), d)
    }

    @Test fun router_configs_parse() = runTest {
        server.enqueue(json(200, """{"subdomain_id":5,"hostname":"nhaanhhung","subdomain_prefix":"nhaanhhung","full_domain":"nhaanhhung.cameratuson.com","username":"nhaanhhung","token":"p1","server_address":"cameratrungthuc.com","ddns_type":"DynDNS hoặc No-IP"}"""))
        val c = api.routerConfigs(5)
        assertEquals(RouterConfigs("nhaanhhung.cameratuson.com", "nhaanhhung", "nhaanhhung", "p1", "cameratrungthuc.com"), c)
        assertEquals("/api/user/subdomains/5/configs", server.takeRequest().path)
    }

    @Test fun check_ports_parses_map() = runTest {
        server.enqueue(json(200, """{"host":"h","target_ip":"1.2.3.4","results":[{"port":37777,"is_open":true},{"port":80,"is_open":false}]}"""))
        assertEquals(mapOf(37777 to true, 80 to false), api.checkPorts("h", listOf(37777, 80)))
    }

    @Test fun my_ip_parse() = runTest {
        server.enqueue(json(200, """{"ip":"113.186.180.52","isp":"VNPT"}"""))
        assertEquals("113.186.180.52", api.myIp())
    }

    @Test fun my_ip_falls_back_to_ipv4_lookup_when_server_sees_ipv6() = runTest {
        server.enqueue(json(200, """{"ip":null,"ipv6":"2001:ee0::1","needs_client_v4":true}"""))
        server.enqueue(json(200, """{"ip":"14.171.31.105"}"""))
        val v4api = CamDdnsApi(baseUrl = server.url("/").toString().trimEnd('/'), ipv4LookupUrl = server.url("/v4").toString(), tokenProvider = { token })
        assertEquals("14.171.31.105", v4api.myIp())
        assertEquals("/api/user/my-ip", server.takeRequest().path)
        assertEquals("/v4", server.takeRequest().path)
    }

    @Test fun my_ip_ipv4_lookup_rejects_non_ipv4() = runTest {
        server.enqueue(json(200, """{"ip":null,"needs_client_v4":true}"""))
        server.enqueue(json(200, """{"ip":"2001:ee0::1"}"""))
        val v4api = CamDdnsApi(baseUrl = server.url("/").toString().trimEnd('/'), ipv4LookupUrl = server.url("/v4").toString(), tokenProvider = { token })
        assertEquals(null, v4api.myIp())
    }

    @Test fun account_parse() = runTest {
        server.enqueue(json(200, """{"tier":"premium","tier_name":"Premium","badge_color":"#1E1B4B","status":"active","expires_at":"2033-12-01T16:59:59","days_left":2548,"used":2,"limits":{"hostnames":300,"brand_domains":3}}"""))
        assertEquals(AccountInfo("premium", "Premium", "#1E1B4B", "active", "2033-12-01T16:59:59", 2548, 2, 300), api.account())
        val req = server.takeRequest()
        assertEquals("/api/user/account", req.path)
        assertEquals("Bearer t", req.getHeader("Authorization"))
    }

    @Test fun account_parse_null_expiry() = runTest {
        server.enqueue(json(200, """{"tier":"free","tier_name":"Miễn phí","badge_color":"#94A3B8","status":"parked","expires_at":null,"days_left":null,"used":0,"limits":{"hostnames":3}}"""))
        val a = api.account()
        assertNull(a.expiresAt); assertNull(a.daysLeft); assertEquals(3, a.hostnameLimit)
    }

    @Test fun public_lookup_parse() = runTest {
        server.enqueue(json(200, """{"domain":"a.cameratuson.com","status":"online","minutes_since_update":3}"""))
        assertEquals(LookupResult("a.cameratuson.com", "online", 3), api.publicLookup("a.cameratuson.com"))
        assertEquals("/api/public/lookup?domain=a.cameratuson.com", server.takeRequest().path)
    }

    @Test fun public_lookup_404_null() = runTest {
        server.enqueue(json(404, """{"detail":"Không tìm thấy tên miền này trên hệ thống"}"""))
        assertNull(api.publicLookup("x.cameratuson.com"))
    }

    @Test fun resolve_a_parse() = runTest {
        server.enqueue(json(200, """{"Status":0,"Answer":[{"type":5,"data":"x."},{"type":1,"data":"1.2.3.4"}]}"""))
        val a = CamDdnsApi(baseUrl = server.url("/").toString().trimEnd('/'), dohUrl = server.url("/resolve").toString(), tokenProvider = { token })
        assertEquals(listOf("1.2.3.4"), a.resolveA("k.ddns.net"))
        assertEquals("/resolve?name=k.ddns.net&type=A", server.takeRequest().path)
    }

    @Test fun list_parses_extended_fields() = runTest {
        server.enqueue(json(200, """[{"id":13,"subdomain_prefix":"xvr4108test","full_domain":"xvr4108test.cameratrungthuc.com","current_ip":"14.171.31.105",
            "status":"active","health_status":"waiting","health_message":"Chờ camera kết nối","customer_name":"Anh Hùng","customer_phone":"0912",
            "customer_email":"a@b.vn","device_model":"XVR","check_ports":"37777,80","created_at":"2026-12-09T12:49:00","previous_ip":"0.0.0.0",
            "notify_owner_email":true,"notify_owner_tg":false,"notify_cust_email":false,"notify_cust_tg":true,
            "customer_expires_at":"2027-01-09T16:59:59","customer_expiry_status":"active","customer_days_left":30,
            "root_domain":{"id":1,"domain":"cameratrungthuc.com","is_active":true}}]"""))
        val s = api.listSubdomains().single()
        assertEquals("waiting", s.healthStatus); assertTrue(s.isWaiting)
        assertEquals("Anh Hùng", s.customerName); assertEquals("a@b.vn", s.customerEmail)
        assertEquals(false, s.notifyOwnerTg); assertEquals(true, s.notifyCustTg)
        assertEquals(30, s.customerDaysLeft); assertEquals("cameratrungthuc.com", s.rootDomain?.domain)
    }

    @Test fun update_info_body() = runTest {
        server.enqueue(json(200, """{"id":13,"subdomain_prefix":"a","full_domain":"a.cameratuson.com","status":"active"}"""))
        api.updateInfo(13, SubdomainInfoUpdate(customerEmail = "a@b.vn", notifyCustEmail = true))
        val req = server.takeRequest()
        assertEquals("PUT", req.method); assertEquals("/api/user/subdomain/13/info", req.path)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"customer_email\":\"a@b.vn\"")); assertTrue(body.contains("\"notify_cust_email\":true"))
        assertTrue(!body.contains("customer_name"))
    }

    @Test fun set_expiry_months_body() = runTest {
        server.enqueue(json(200, """{"customer_expires_at":"2027-03-09T16:59:59","customer_expiry_status":"active","customer_days_left":89,"capped":false}"""))
        api.setCustomerExpiry(13, months = 3)
        val req = server.takeRequest()
        assertEquals("/api/user/subdomain/13/customer-expiry", req.path)
        assertTrue(req.body.readUtf8().contains("\"months\":3"))
    }

    @Test fun set_expiry_error_detail() = runTest {
        server.enqueue(json(400, """{"detail":"Hạn dùng của khách không được vượt hạn gói (01/12/2033)"}"""))
        try { api.setCustomerExpiry(13, date = "2040-01-01"); fail() } catch (e: DdnsApiException) {
            assertEquals("Hạn dùng của khách không được vượt hạn gói (01/12/2033)", e.message)
        }
    }

    @Test fun outages_parse() = runTest {
        server.enqueue(json(200, """{"tracked":true,"days":7,"count":2,"total_s":5400,"total":"1 giờ 30 phút","longest":{"duration":"1 giờ","start":"2026-12-08T01:00:00"},
            "items":[{"start":"2026-12-08T01:00:00","end":"2026-12-08T02:00:00","ongoing":false,"duration":"1 giờ"}]}"""))
        val o = api.outages(13, 7)
        assertTrue(o.tracked); assertEquals(2, o.count); assertEquals("1 giờ 30 phút", o.total); assertEquals("1 giờ", o.longest?.duration)
        assertEquals(1, o.items.size); assertEquals("/api/user/subdomain/13/outages?days=7", server.takeRequest().path)
    }

    @Test fun outages_untracked() = runTest {
        server.enqueue(json(200, """{"tracked":false,"days":7,"message":"Đầu ghi chỉ báo khi đổi IP nên không theo dõi được mất kết nối."}"""))
        val o = api.outages(13, 7)
        assertTrue(!o.tracked); assertEquals("Đầu ghi chỉ báo khi đổi IP nên không theo dõi được mất kết nối.", o.message)
    }

    @Test fun recent_parse() = runTest {
        server.enqueue(json(200, """{"tracked":true,"items":[{"kind":"ongoing","start":"2026-12-09T10:00:00","duration":"5 phút"},{"kind":"ip","at":"2026-12-08T10:00:00","old":"1.1.1.1","new":"2.2.2.2"}]}"""))
        val r = api.recent(13, 10)
        assertEquals(listOf("ongoing", "ip"), r.map { it.kind }); assertEquals("2.2.2.2", r[1].new)
    }

    @Test fun logs_parse() = runTest {
        server.enqueue(json(200, """[{"id":9,"subdomain_id":13,"old_ip":"0.0.0.0","new_ip":"14.171.31.105","client_ip":"14.171.31.105","user_agent":"dhdev","status":"success","message":"good","created_at":"2026-12-09T14:39:57"}]"""))
        val l = api.ipLogs().single()
        assertEquals(13, l.subdomainId); assertEquals("14.171.31.105", l.newIp); assertEquals("success", l.status)
    }

    @Test fun delete_path() = runTest {
        server.enqueue(json(200, """{"status":"ok"}"""))
        api.deleteSubdomain(13)
        val req = server.takeRequest(); assertEquals("DELETE", req.method); assertEquals("/api/user/subdomains/13", req.path)
    }

    @Test fun network_error_message() = runTest {
        server.shutdown()
        try { api.rootDomains(); fail() } catch (e: DdnsApiException) { assertEquals("Không kết nối được máy chủ DDNS", e.message) }
    }
}
