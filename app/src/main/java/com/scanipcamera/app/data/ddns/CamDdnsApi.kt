package com.scanipcamera.app.data.ddns

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Client REST cho máy chủ DDNS cameratuson.com (không ghi log nội dung). */
class CamDdnsApi(
    private val baseUrl: String = BASE_URL,
    private val client: OkHttpClient = defaultClient(),
    private val tokenProvider: () -> String?
) {
    companion object {
        const val BASE_URL = "https://ddns.cameratuson.com"
        private const val NETWORK_ERROR = "Không kết nối được máy chủ DDNS"
        private val JSON = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val gson = Gson()

    suspend fun loginPassword(username: String, password: String): LoginOutcome =
        loginWith("/api/auth/login", mapOf("username" to username.trim(), "password" to password, "remember_me" to true))

    suspend fun loginTwoFa(ticket: String, code: String): LoginOutcome.Success =
        loginWith("/api/auth/login/2fa", mapOf("ticket" to ticket, "code" to code.trim())) as? LoginOutcome.Success
            ?: throw DdnsApiException(500, "Máy chủ trả về dữ liệu không hợp lệ")

    suspend fun loginGoogle(idToken: String): LoginOutcome =
        loginWith("/api/auth/google-login", mapOf("credential" to idToken))

    suspend fun me(): DdnsUser = meWith(tokenProvider())

    suspend fun logout() {
        call("POST", "/api/auth/logout", emptyMap<String, Any>(), tokenProvider(), authRequired = true)
    }

    suspend fun rootDomains(): List<RootDomain> =
        parse(call("GET", "/api/user/domains", null, tokenProvider(), authRequired = true), object : TypeToken<List<RootDomain>>() {})

    suspend fun myIp(): String? {
        val o = call("GET", "/api/user/my-ip", null, tokenProvider(), authRequired = false).asJsonObject
        return o.get("ip")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
    }

    suspend fun listSubdomains(): List<Subdomain> =
        parse(call("GET", "/api/user/subdomains", null, tokenProvider(), authRequired = true), object : TypeToken<List<Subdomain>>() {})

    suspend fun createSubdomain(req: SubdomainCreate): Subdomain =
        parse(call("POST", "/api/user/subdomains", req, tokenProvider(), authRequired = true), object : TypeToken<Subdomain>() {})

    suspend fun routerConfigs(subdomainId: Int): RouterConfigs =
        parse(call("GET", "/api/user/subdomains/$subdomainId/configs", null, tokenProvider(), authRequired = true), object : TypeToken<RouterConfigs>() {})

    suspend fun checkPorts(host: String, ports: List<Int>): Map<Int, Boolean> {
        val o = call("POST", "/api/user/check-ports-batch", mapOf("host" to host, "ports" to ports), tokenProvider(), authRequired = true).asJsonObject
        return o.getAsJsonArray("results").associate { r -> r.asJsonObject.let { it.get("port").asInt to it.get("is_open").asBoolean } }
    }

    private suspend fun loginWith(path: String, body: Map<String, Any>): LoginOutcome {
        val o = call("POST", path, body, token = null, authRequired = false).asJsonObject
        if (o.get("need_2fa")?.asBoolean == true) return LoginOutcome.NeedTwoFa(o.get("ticket").asString)
        val token = o.get("access_token")?.asString ?: throw DdnsApiException(500, "Máy chủ trả về dữ liệu không hợp lệ")
        return LoginOutcome.Success(token, meWith(token))
    }

    private suspend fun meWith(token: String?): DdnsUser =
        parse(call("GET", "/api/auth/me", null, token, authRequired = true), object : TypeToken<DdnsUser>() {})

    private fun <T> parse(e: JsonElement, type: TypeToken<T>): T =
        try { gson.fromJson(e, type.type) } catch (t: Exception) { throw DdnsApiException(500, "Máy chủ trả về dữ liệu không hợp lệ") }

    private suspend fun call(method: String, path: String, body: Any?, token: String?, authRequired: Boolean): JsonElement =
        withContext(Dispatchers.IO) {
            val rb = Request.Builder().url(baseUrl + path)
            if (token != null) rb.header("Authorization", "Bearer $token")
            when (method) {
                "GET" -> rb.get()
                else -> rb.method(method, gson.toJson(body ?: emptyMap<String, Any>()).toRequestBody(JSON))
            }
            val resp = try { client.newCall(rb.build()).execute() } catch (e: IOException) { throw DdnsApiException(0, NETWORK_ERROR) }
            resp.use {
                val text = it.body?.string().orEmpty()
                if (it.code == 401 && authRequired) throw DdnsAuthException()
                if (!it.isSuccessful) throw DdnsApiException(it.code, detailOf(text) ?: "Lỗi máy chủ DDNS (HTTP ${it.code})")
                try { JsonParser.parseString(text.ifBlank { "{}" }) } catch (e: Exception) { throw DdnsApiException(it.code, "Máy chủ trả về dữ liệu không hợp lệ") }
            }
        }

    private fun detailOf(text: String): String? = try {
        val d = (JsonParser.parseString(text) as? JsonObject)?.get("detail")
        when {
            d == null || d.isJsonNull -> null
            d.isJsonPrimitive -> d.asString
            d.isJsonArray -> d.asJsonArray.firstOrNull()?.asJsonObject?.get("msg")?.asString
            else -> null
        }
    } catch (e: Exception) { null }
}
