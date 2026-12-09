package com.scanipcamera.app.data.ddns

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class CamDdnsSessionTest {
    private class FakeTokenStore(var saved: StoredSession? = null, var savedAccount: AccountInfo? = null) : TokenStore {
        override fun read() = saved
        override fun write(s: StoredSession?) { saved = s; if (s == null) savedAccount = null }
        override fun readAccount() = savedAccount
        override fun writeAccount(a: AccountInfo?) { savedAccount = a }
    }
    private val accountJson = """{"tier":"premium","tier_name":"Premium","badge_color":"#1E1B4B","status":"active","expires_at":"2033-12-01T16:59:59","days_left":2548,"used":2,"limits":{"hostnames":300,"brand_domains":3}}"""
    private val gold = AccountInfo("gold", "Vàng", "#D4A017", "active", null, null, 1, 100)

    @Test fun login_then_refresh_stores_account() = runTest {
        val store = FakeTokenStore()
        val s = session(store)
        server.enqueue(json(200, """{"access_token":"abc"}""")); server.enqueue(json(200, me))
        s.loginPassword("trung", "pw")
        server.enqueue(json(200, accountJson))
        s.refreshAccount()
        assertEquals("premium", s.accountInfo.value?.tier)
        assertEquals("premium", store.savedAccount?.tier)
    }

    @Test fun account_network_error_keeps_cached() = runTest {
        val store = FakeTokenStore(StoredSession("old", "Trung", null), gold)
        val s = session(store)
        assertEquals(gold, s.accountInfo.value)
        server.shutdown()
        assertEquals(gold, s.refreshAccount())
        assertEquals("old", s.account.value?.token)
    }

    @Test fun account_401_clears_session() = runTest {
        val store = FakeTokenStore(StoredSession("old", "Trung", null), gold)
        val s = session(store)
        server.enqueue(json(401, """{"detail":"Token không hợp lệ"}"""))
        try { s.refreshAccount(); fail() } catch (e: DdnsAuthException) { }
        assertNull(s.account.value); assertNull(s.accountInfo.value); assertNull(store.savedAccount)
    }

    private lateinit var server: MockWebServer
    private val me = """{"id":7,"username":"trung","email":"trung@x.vn","full_name":"Trung","role":"user"}"""
    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
    private fun session(store: TokenStore) = CamDdnsSession(store) { tp -> CamDdnsApi(server.url("/").toString().trimEnd('/'), tokenProvider = tp) }

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() = server.shutdown()

    @Test fun login_persists_session() = runTest {
        val store = FakeTokenStore()
        val s = session(store)
        server.enqueue(json(200, """{"access_token":"abc","username":"trung"}""")); server.enqueue(json(200, me))
        s.loginPassword("trung", "pw")
        assertEquals(StoredSession("abc", "Trung", "trung@x.vn"), store.saved)
        assertEquals("abc", s.account.value?.token)
    }

    @Test fun twofa_does_not_persist_until_code() = runTest {
        val store = FakeTokenStore()
        val s = session(store)
        server.enqueue(json(200, """{"need_2fa":true,"ticket":"tk"}"""))
        assertEquals(LoginOutcome.NeedTwoFa("tk"), s.loginPassword("trung", "pw"))
        assertNull(store.saved)
        server.enqueue(json(200, """{"access_token":"abc"}""")); server.enqueue(json(200, me))
        s.loginTwoFa("tk", "123456")
        assertEquals("abc", store.saved?.token)
    }

    @Test fun call_401_clears_session() = runTest {
        val store = FakeTokenStore(StoredSession("old", "Trung", null))
        val s = session(store)
        server.enqueue(json(401, """{"detail":"Token không hợp lệ"}"""))
        try { s.call { listSubdomains() }; fail() } catch (e: DdnsAuthException) { }
        assertNull(s.account.value); assertNull(store.saved)
    }

    @Test fun call_uses_stored_token() = runTest {
        val s = session(FakeTokenStore(StoredSession("old", "Trung", null)))
        server.enqueue(json(200, "[]"))
        s.call { listSubdomains() }
        assertEquals("Bearer old", server.takeRequest().getHeader("Authorization"))
    }

    @Test fun logout_clears_even_if_server_fails() = runTest {
        val store = FakeTokenStore(StoredSession("old", "Trung", null))
        val s = session(store)
        server.enqueue(json(500, "{}"))
        s.logout()
        assertNull(s.account.value); assertNull(store.saved)
    }

    @Test fun restores_from_store_on_init() {
        val s = session(FakeTokenStore(StoredSession("old", "Trung", "t@x")))
        assertEquals("Trung", s.account.value?.displayName)
    }
}
