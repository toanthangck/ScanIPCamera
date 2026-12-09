# Cài DDNS cho đầu ghi Dahua trong app – Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Thợ bấm "Cài DDNS" trên thẻ thiết bị Dahua. App đăng nhập tài khoản cameratuson.com, tạo tên miền, ghi cấu hình DDNS vào đầu ghi qua NetSDK và kiểm tra IP/port từ internet.

**Architecture:** Gói mới `data/ddns/` gồm client REST (OkHttp + Gson) gọi `https://ddns.cameratuson.com`, phiên đăng nhập lưu mã hoá, và `DdnsProvisioner` điều phối các bước qua hai interface (API, đầu ghi) để test được bằng fake. `DahuaNetSdkManager` thêm đọc/ghi DDNS. Giao diện là một hộp thoại 3 bước mới cùng phần đăng nhập trong hộp thoại tài khoản hiện có. ViewModel nối chúng lại qua `busy { }`.

**Tech Stack:** Kotlin, Jetpack Compose M3, OkHttp 4.12, Gson 2.10.1, Dahua NetSDK (`INetSDK.jar`), AndroidX Credential Manager + Google ID, androidx.security-crypto, JUnit4 + OkHttp MockWebServer.

**Spec:** `docs/superpowers/specs/2026-11-28-ddns-dahua-provisioning-design.md`

## Global Constraints
- Địa chỉ máy chủ: `https://ddns.cameratuson.com`, đặt một chỗ duy nhất (`CamDdnsApi.BASE_URL`). Không dùng 192.168.1.50 trong code.
- Không sửa máy chủ DDNS.
- Đăng nhập **không bắt buộc**: chỉ hỏi khi bấm "Cài DDNS".
- Google: `serverClientId = "756419043785-fn4g9oabkq4vsm8514q162ldjuur1pus.apps.googleusercontent.com"`.
- Token, mật khẩu DDNS, mật khẩu đầu ghi không được ghi ra log hoặc lưu dạng chữ thường.
- Chỉ thiết bị `DeviceBrand.DAHUA` có nút "Cài DDNS".
- Mọi chữ trên giao diện và thông báo lỗi bằng tiếng Việt.
- Thao tác mạng/NetSDK chạy trên `Dispatchers.IO`; thao tác cấu hình trong ViewModel bọc `busy { }`.
- Build: `./gradlew.bat` (bash). Không commit `gradle.properties`, keystore và mật khẩu keystore.

## Review Focus
1. **Tên khách tiếng Việt có "đ/Đ", dấu, emoji hoặc rỗng**: tên miền gợi ý phải hợp lệ (`[a-z0-9-]`, 3–40 ký tự, không bắt đầu/kết thúc bằng "-"). Test ở Task 1.
2. **Sai mật khẩu đầu ghi / đầu ghi bị khoá (lỗi 104)**: báo rõ ở bước 1, **chưa tạo tên miền**. Test ở Task 6 (provisioner kiểm tra đăng nhập đầu ghi trước khi tạo).
3. **Tên miền đã có người dùng** (máy chủ trả 400/409 kèm `detail`): hiện nguyên văn `detail`, giữ ở bước 2. Test ở Task 3 và Task 6.
4. **Token hết hạn giữa chừng (401)**: xoá phiên, yêu cầu đăng nhập lại, không crash. Test ở Task 3 và Task 4.
5. **Không lấy được IP WAN** (mạng chặn): `initial_ip` để null; bước chờ IP so sánh với `current_ip` khác null thay vì so với IP WAN. Test ở Task 6.

---

### Task 1: Hạ tầng test và các hàm đặt tên thuần Kotlin

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (thêm `testImplementation("junit:junit:4.13.2")`, `testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")`, `testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:<cùng phiên bản coroutines>")`)
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/DdnsNaming.kt`
- Test: `app/src/test/java/com/scanipcamera/app/data/ddns/DdnsNamingTest.kt`

**Interfaces:**
- Produces:
  - `object DdnsNaming`
  - `fun suggestPrefix(customerName: String?, siteName: String?, model: String, serial: String): String`
  - `fun isValidPrefix(prefix: String): Boolean`
  - `fun buildDeviceNote(serial: String, mac: String): String`, trả về đúng `"SN:<serial>; MAC:<mac viết thường, dấu :>; tạo từ app Scan IP"`
  - `fun noteMatchesDevice(note: String?, serial: String, mac: String): Boolean`

- [ ] **Step 1: Viết test (sẽ đỏ)**
```kotlin
@Test fun slug_vietnamese() = assertEquals("nhaanhhung", DdnsNaming.suggestPrefix("Nhà anh Hùng", null, "DHI-XVR4108", "3L00140PAZ334DC"))
@Test fun slug_d_stroke() = assertEquals("dangdinhdung", DdnsNaming.suggestPrefix("Đặng Đình Dũng", null, "", ""))
@Test fun slug_falls_back_to_site() = assertEquals("kho-ha-dong", DdnsNaming.suggestPrefix("  ", "Kho Hà Đông", "", ""))
@Test fun slug_falls_back_to_model_serial() = assertEquals("xvr4108-34dc", DdnsNaming.suggestPrefix(null, null, "DHI-XVR4108", "3L00140PAZ334DC"))
@Test fun slug_strips_emoji_and_symbols() = assertTrue(DdnsNaming.isValidPrefix(DdnsNaming.suggestPrefix("🏠 Cửa hàng #1!!", null, "", "")))
@Test fun slug_max_40() = assertTrue(DdnsNaming.suggestPrefix("a".repeat(80), null, "", "").length <= 40)
@Test fun invalid_prefixes() { listOf("", "ab", "-abc", "abc-", "ab_c", "ABC").forEach { assertFalse(it, DdnsNaming.isValidPrefix(it)) } }
@Test fun note_roundtrip() { val n = DdnsNaming.buildDeviceNote("3L00140PAZ334DC", "14-A7-8B-C4-B2-09"); assertTrue(DdnsNaming.noteMatchesDevice(n, "3L00140PAZ334DC", "")); assertTrue(DdnsNaming.noteMatchesDevice(n, "", "14:a7:8b:c4:b2:09")) }
@Test fun note_no_false_match() = assertFalse(DdnsNaming.noteMatchesDevice("SN:3L00140PAZ334DCX", "3L00140PAZ334DC", ""))
@Test fun note_null() = assertFalse(DdnsNaming.noteMatchesDevice(null, "X", "Y"))
```
Quy tắc: chữ thường; `đ→d`; bỏ dấu bằng `Normalizer.NFD` rồi bỏ ký tự kết hợp; các ký tự khác `[a-z0-9]` thành "-", gộp nhiều "-" liền nhau, cắt "-" ở hai đầu. Với tên khách thì **bỏ khoảng trắng** (không thay bằng "-"); với tên dự án thì thay bằng "-". Phương án cuối: hậu tố model sau dấu "-" cuối, viết thường + "-" + 4 ký tự cuối serial viết thường. Kết quả dưới 3 ký tự thì chuyển sang phương án tiếp theo; nếu vẫn hỏng thì trả `"daughi-" + 4 số ngẫu nhiên`.
- [ ] **Step 2:** `./gradlew.bat :app:testDebugUnitTest --tests "*DdnsNamingTest*"` → FAIL (chưa có lớp).
- [ ] **Step 3:** Viết `DdnsNaming` theo các signature trên.
- [ ] **Step 4:** Chạy lại → PASS. Chạy thêm `:app:compileDebugKotlin` → BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit `feat(ddns): add naming helpers and unit test setup`.

---

### Task 2: Thử nghiệm thật: đầu ghi XVR4108 và dạng JSON của API

Đây là bước thăm dò, chưa viết code chức năng. Kết quả của nó quyết định chi tiết cho Task 3 và Task 5.

**Files:**
- Modify: `docs/superpowers/specs/2026-11-28-ddns-dahua-provisioning-design.md` (thêm mục "Phụ lục A – Kết quả thử nghiệm")

- [ ] **Step 1: API:** cần **tài khoản thử từ chủ app** (hỏi nếu chưa có). Dùng `curl` gọi `POST /api/auth/login`, rồi `GET /api/auth/me`, `GET /api/user/domains`, `GET /api/user/subdomains`, `GET /api/user/my-ip`. Nếu tài khoản có sẵn tên miền thì gọi `GET /api/user/subdomains/{id}/configs` và `POST /api/user/check-ports-batch {host, ports:[37777,80]}`. Gửi `POST /api/user/subdomains` với prefix trùng để xem mã lỗi và `detail`. Gọi login sai mật khẩu để xem dạng lỗi. **Không tạo tên miền thật** khi chưa được chủ app đồng ý. Ghi vào phụ lục: tên trường token, kiểu token (`access_token`?), dạng phản hồi 2FA (`ticket`), dạng `configs` (lấy địa chỉ máy chủ cập nhật và kiểu DDNS gợi ý cho Dahua), dạng kết quả check-port, dạng lỗi.
- [ ] **Step 2: Đầu ghi:** viết hàm tạm (không commit) hoặc dùng test instrumentation tạm trên điện thoại (adb, cùng LAN) gọi:
  - `INetSDK.GetNewDevConfig(handle, "DDNS", -1, buf, buf.size, err, 5000)` → ghi JSON thô ra logcat.
  - `INetSDK.GetDevConfig(handle, FinalVar.SDK_DEV_MULTI_DDNS /*12*/, -1, arrayOf(SDKDEV_MULTI_DDNS_CFG()), ret, 5000)` → in danh sách `szServerType` / `szServerIp` / `dwServerPort` / `bEnable`.
  Ghi vào phụ lục: cách nào chạy được, các kiểu DDNS đầu ghi hỗ trợ, trường nào cho nhập máy chủ tuỳ chỉnh. Mật khẩu đầu ghi lấy từ ô mật khẩu trong app; **không ghi** mật khẩu vào phụ lục.
- [ ] **Step 3:** Chọn **kiểu DDNS** cho Dahua (vd "Dyndns DDNS" hoặc "NO-IP DDNS" với máy chủ = host cập nhật) sao cho đầu ghi gọi đúng `/nic/update` của máy chủ. Có thể kiểm chứng bằng cách ghi tay một cấu hình thử với tên miền thử (khi có sự đồng ý) rồi xem `current_ip`/`last_updated_at`. Ghi quyết định vào phụ lục.
- [ ] **Step 4:** Commit phụ lục `docs(spec): record DDNS API and Dahua probe findings`.

---

### Task 3: Client API `CamDdnsApi`

**Files:**
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/CamDdnsApi.kt`, `.../ddns/CamDdnsModels.kt`
- Test: `app/src/test/java/com/scanipcamera/app/data/ddns/CamDdnsApiTest.kt` (MockWebServer)

**Interfaces:**
- Consumes: các dạng JSON trong Phụ lục A (Task 2).
- Produces:
  - `class CamDdnsApi(baseUrl: String = BASE_URL, client: OkHttpClient = default, tokenProvider: () -> String?)`, với `companion const val BASE_URL = "https://ddns.cameratuson.com"`
  - `sealed interface LoginOutcome { data class Success(val token: String, val user: DdnsUser) ; data class NeedTwoFa(val ticket: String) }`
  - `suspend fun loginPassword(username: String, password: String): LoginOutcome`
  - `suspend fun loginTwoFa(ticket: String, code: String): LoginOutcome.Success`
  - `suspend fun loginGoogle(idToken: String): LoginOutcome`
  - `suspend fun me(): DdnsUser`, `suspend fun logout()`
  - `suspend fun rootDomains(): List<RootDomain>` (`id, domain, isPrimary`)
  - `suspend fun myIp(): String?`
  - `suspend fun listSubdomains(): List<Subdomain>`
  - `suspend fun createSubdomain(req: SubdomainCreate): Subdomain`
  - `suspend fun routerConfigs(subdomainId: Int): RouterConfigs` (dạng theo Phụ lục A)
  - `suspend fun checkPorts(host: String, ports: List<Int>): Map<Int, Boolean>`
  - `Subdomain(id, prefix, fullDomain, currentIp: String?, status, ddnsUsername: String?, ddnsPassword: String?, notes: String?, lastUpdatedAt: String?)`; `SubdomainCreate` theo đúng tên trường snake_case của spec (`@SerializedName`).
  - Lỗi: `class DdnsAuthException : Exception` (401), `class DdnsApiException(val httpCode: Int, message: String)` với message = `detail` của FastAPI (chuỗi, hoặc `msg` đầu tiên nếu `detail` là mảng); lỗi mạng thì message = `"Không kết nối được máy chủ DDNS"`.

- [ ] **Step 1: Test (đỏ):** `login_success_returns_token`, `login_twofa_returns_ticket`, `create_sends_snake_case_body` (kiểm tra body có `"subdomain_prefix"`, `"root_domain_id"`, header `Authorization: Bearer t`), `create_conflict_maps_detail` (409 `{"detail":"Tên đã tồn tại"}` → `DdnsApiException.message == "Tên đã tồn tại"`), `validation_error_array_detail` (422 → message là `msg` đầu), `unauthorized_throws_auth` (401 → `DdnsAuthException`), `check_ports_parses_map`, `network_error_message` (server tắt → message tiếng Việt ở trên). Phản hồi giả lấy đúng mẫu ở Phụ lục A.
- [ ] **Step 2:** Chạy `--tests "*CamDdnsApiTest*"` → FAIL.
- [ ] **Step 3:** Cài đặt bằng OkHttp (`withContext(Dispatchers.IO)`, timeout 15 giây) + Gson. Không log body.
- [ ] **Step 4:** Chạy → PASS.
- [ ] **Step 5:** Commit `feat(ddns): add CamDdns REST client`.

---

### Task 4: Phiên đăng nhập `CamDdnsSession` (lưu mã hoá)

**Files:**
- Modify: `app/build.gradle.kts` (`implementation("androidx.security:security-crypto:1.1.0-alpha06")`)
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/CamDdnsSession.kt`
- Test: `app/src/test/java/com/scanipcamera/app/data/ddns/CamDdnsSessionTest.kt`

**Interfaces:**
- Consumes: `CamDdnsApi`, `LoginOutcome`, `DdnsAuthException`.
- Produces:
  - `interface TokenStore { fun read(): StoredSession?; fun write(s: StoredSession?) }`, với `data class StoredSession(token: String, displayName: String, email: String?)`
  - `class EncryptedTokenStore(context: Context) : TokenStore` (EncryptedSharedPreferences, file `camddns_session`)
  - `class CamDdnsSession(store: TokenStore, apiFactory: (() -> String?) -> CamDdnsApi)` với: `val account: StateFlow<StoredSession?>`, `val api: CamDdnsApi`, `suspend fun loginPassword(u, p): LoginOutcome`, `suspend fun loginTwoFa(ticket, code)`, `suspend fun loginGoogle(idToken): LoginOutcome`, `suspend fun logout()`, `suspend fun <T> call(block: suspend CamDdnsApi.() -> T): T` (bắt `DdnsAuthException` → xoá phiên rồi ném lại).
  - Một instance dùng chung: `ScanCamApp.ddnsSession` (lazy).

- [ ] **Step 1: Test (đỏ)** với `FakeTokenStore` + MockWebServer: `login_persists_session`, `twofa_does_not_persist_until_code`, `call_401_clears_session` (account trở về null), `logout_clears_even_if_server_fails`, `restores_from_store_on_init`.
- [ ] **Step 2:** Chạy → FAIL. **Step 3:** Cài đặt. **Step 4:** Chạy → PASS.
- [ ] **Step 5:** Commit `feat(ddns): add encrypted login session`.

---

### Task 5: Đọc/ghi DDNS trên đầu ghi Dahua

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/data/scanner/DahuaNetSdkManager.kt`
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/DahuaDdnsJson.kt` (xử lý JSON thuần, test được)
- Test: `app/src/test/java/com/scanipcamera/app/data/ddns/DahuaDdnsJsonTest.kt`

**Interfaces:**
- Consumes: Phụ lục A (cách nào chạy, kiểu DDNS đã chọn, mẫu JSON thật của "DDNS").
- Produces:
  - `data class DahuaDdnsSettings(val enabled: Boolean, val serverType: String, val serverHost: String, val serverPort: Int, val domain: String, val username: String, val password: String)`; `toString()` che `password`.
  - `object DahuaDdnsJson { fun read(json: String): List<DahuaDdnsSettings>; fun apply(json: String, s: DahuaDdnsSettings): String }`: `apply` bật mục khớp `serverType` (hoặc mục đầu), tắt các mục DDNS khác, giữ nguyên các trường không biết.
  - Trong `DahuaNetSdkManager`:
    - `suspend fun getDdnsConfig(ip: String, port: Int, user: String, pass: String): Result<List<DahuaDdnsSettings>>`
    - `suspend fun setDdnsConfig(ip: String, port: Int, user: String, pass: String, s: DahuaDdnsSettings): Result<Unit>`
    - Thứ tự: thử `GetNewDevConfig/SetNewDevConfig("DDNS")` + `DahuaDdnsJson`; nếu lỗi thì dùng `GetDevConfig/SetDevConfig(SDK_DEV_MULTI_DDNS = 12, SDKDEV_MULTI_DDNS_CFG)`. Lỗi đăng nhập: `Result.failure` với message `describeError(code)`; nếu `isLockedError` thì message có chữ "bị khoá".
    - `suspend fun checkLogin(ip, port, user, pass): Result<Unit>` (đăng nhập rồi đăng xuất ngay).

- [ ] **Step 1: Test JSON (đỏ):** dùng **mẫu JSON thật** từ Phụ lục A làm fixture `app/src/test/resources/dahua_ddns_sample.json`: `read_parses_entries`, `apply_enables_target_disables_others`, `apply_preserves_unknown_fields`, `password_not_in_toString`.
- [ ] **Step 2:** Chạy → FAIL. **Step 3:** Cài đặt `DahuaDdnsJson` (Gson `JsonParser`) và các hàm NetSDK. **Step 4:** Chạy → PASS; `compileDebugKotlin` → SUCCESS.
- [ ] **Step 5: Kiểm tra thật:** trên điện thoại (cùng LAN), gọi `getDdnsConfig` với 192.168.1.252 → in danh sách (che mật khẩu). Chạy `setDdnsConfig` với cấu hình **đang có** (ghi lại y nguyên), đọc lại thấy không đổi.
- [ ] **Step 6:** Commit `feat(dahua): read/write DDNS config via NetSDK`.

---

### Task 6: Điều phối `DdnsProvisioner`

**Files:**
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/DdnsProvisioner.kt`
- Test: `app/src/test/java/com/scanipcamera/app/data/ddns/DdnsProvisionerTest.kt` (fake + `runTest`, thời gian ảo)

**Interfaces:**
- Consumes: `CamDdnsSession.call`, các hàm API ở Task 3, `DahuaNetSdkManager` ở Task 5, `DdnsNaming`.
- Produces:
  - `interface DdnsBackend` (`rootDomains, myIp, listSubdomains, createSubdomain, routerConfigs, checkPorts`) và `interface DvrDdnsPort` (`checkLogin, getDdnsConfig, setDdnsConfig`), cùng adapter thật bọc session/NetSDK.
  - `data class DvrTarget(ip: String, sdkPort: Int, httpPort: Int, rtspPort: Int, user: String, pass: String, model: String, serial: String, mac: String)`
  - `class DdnsProvisioner(backend: DdnsBackend, dvr: DvrDdnsPort, pollIntervalMs: Long = 5_000, pollTimeoutMs: Long = 120_000)`
  - `suspend fun inspect(t: DvrTarget): InspectResult`: gồm kiểm tra đăng nhập đầu ghi, DDNS hiện tại, `existing: Subdomain?` (tìm bằng `DdnsNaming.noteMatchesDevice`), `rootDomains`, `wanIp`.
  - `fun provision(t: DvrTarget, plan: ProvisionPlan): Flow<ProvisionStep>`, với `ProvisionPlan(prefix, rootDomainId, customerName, customerPhone, reuse: Subdomain?)` và `sealed ProvisionStep`: `Creating, Created(sub), Writing, Written, WaitingIp(elapsedSec), IpOk(ip), IpTimeout, PortsChecked(Map<Int,Boolean>), Failed(stage: Stage, message: String, created: Subdomain?), Done`.
  - Giá trị cố định: `notes = DdnsNaming.buildDeviceNote(serial, mac)`; `check_ports = "$sdkPort,$httpPort,$rtspPort"` (bỏ cổng 0); `device_model = model`; `initial_ip = wanIp` (có thể null). Cấu hình ghi vào đầu ghi = `enabled=true`, kiểu và host lấy từ Phụ lục A/`routerConfigs`, `domain = fullDomain`, user/pass = `ddnsUsername/ddnsPassword`.

- [ ] **Step 1: Test (đỏ):**
  - `inspect_wrong_dvr_password_creates_nothing`: `checkLogin` lỗi → `InspectResult.dvrError != null`, `backend.createCalls == 0`.
  - `inspect_finds_existing_by_serial`.
  - `provision_happy_path`: các bước theo đúng thứ tự Creating → Created → Writing → Written → WaitingIp → IpOk → PortsChecked → Done.
  - `provision_reuse_skips_create`.
  - `provision_name_taken_fails_at_create_with_detail`: `Failed(stage=CREATE, message="Tên đã tồn tại", created=null)`.
  - `provision_write_fail_keeps_created`: `Failed(stage=WRITE, created=sub)`, không gọi xoá.
  - `provision_ip_timeout_still_checks_ports`: hết 120 giây → `IpTimeout` rồi vẫn `PortsChecked`.
  - `provision_without_wan_ip_accepts_any_nonnull_current_ip`.
  - `provision_auth_expired_fails_with_relogin_message`: `DdnsAuthException` → `Failed(message chứa "đăng nhập lại")`.
- [ ] **Step 2:** Chạy → FAIL. **Step 3:** Cài đặt. **Step 4:** Chạy → PASS.
- [ ] **Step 5:** Commit `feat(ddns): add provisioning orchestrator`.

---

### Task 7: Đăng nhập Google và khoá ký release

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (`androidx.credentials:credentials:1.3.0`, `androidx.credentials:credentials-play-services-auth:1.3.0`, `com.google.android.libraries.identity.googleid:googleid:1.1.1`; thêm `signingConfigs.release` đọc `RELEASE_STORE_FILE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD` từ `local.properties`, nếu thiếu thì lùi về debug)
- Modify: `app/proguard-rules.pro` (giữ lớp model Gson của `data/ddns`, giữ `com.company.NetSDK.**` nếu chưa có)
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/GoogleIdTokenHelper.kt`

**Interfaces:**
- Produces: `object GoogleIdTokenHelper { const val SERVER_CLIENT_ID = "756419043785-fn4g9oabkq4vsm8514q162ldjuur1pus.apps.googleusercontent.com"; suspend fun getIdToken(activity: Activity): Result<String> }` (`GetGoogleIdOption(filterByAuthorizedAccounts=false, serverClientId=SERVER_CLIENT_ID)`; người dùng huỷ → `failure` với message `"Đã huỷ đăng nhập Google"`).

- [ ] **Step 1:** Tạo keystore release **ngoài repo** (`C:\Users\AdminPC\keystores\scanip-release.jks`, `keytool -genkeypair -alias scanip -keyalg RSA -keysize 2048 -validity 10000`), ghi các biến vào `local.properties` (đã bị gitignore, cần kiểm tra lại). Kiểm tra `git status` không có file keystore.
- [ ] **Step 2:** Lấy SHA-1: `./gradlew.bat :app:signingReport` → ghi SHA-1 của debug và release vào Phụ lục A, kèm hướng dẫn tạo OAuth client Android cho chủ app.
- [ ] **Step 3:** Cài đặt `GoogleIdTokenHelper`. `:app:assembleDebug` và `:app:assembleRelease` → BUILD SUCCESSFUL (R8 không làm hỏng Gson: kiểm tra ở Task 8 bằng đăng nhập thật).
- [ ] **Step 4:** Commit `feat(ddns): Google ID token helper and release signing config` (không kèm keystore và local.properties).

---

### Task 8: Giao diện: đăng nhập tài khoản, hộp thoại "Cài DDNS", nối ViewModel

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/ui/components/GoogleSyncDialog.kt` (thêm khối **"Tài khoản CameraTuSon"** lên đầu; giữ phần Google Drive cũ)
- Create: `app/src/main/java/com/scanipcamera/app/ui/components/CamDdnsLoginDialog.kt` (Google / tài khoản + mật khẩu / mã 2FA)
- Create: `app/src/main/java/com/scanipcamera/app/ui/components/DdnsSetupDialog.kt` (3 bước như sơ đồ trong spec §5.2)
- Modify: `app/src/main/java/com/scanipcamera/app/ui/components/DeviceCard.kt` (menu ⋮: "Cài DDNS", chỉ với `DeviceBrand.DAHUA`)
- Modify: `app/src/main/java/com/scanipcamera/app/ui/viewmodel/ScannerViewModel.kt`, `app/src/main/java/com/scanipcamera/app/ui/screens/ScannerScreen.kt`
- Modify: `app/src/main/java/com/scanipcamera/app/ScanCamApp.kt` (`ddnsSession`)

**Interfaces:**
- Consumes: `CamDdnsSession` (Task 4), `GoogleIdTokenHelper` (Task 7), `DdnsProvisioner` + `ProvisionStep` + `InspectResult` (Task 6), `DdnsNaming.suggestPrefix` (Task 1).
- Produces (ViewModel): `val ddnsAccount: StateFlow<StoredSession?>`, `val ddnsDevice: StateFlow<CameraDevice?>`, `val ddnsInspect: StateFlow<InspectResult?>`, `val ddnsSteps: StateFlow<List<ProvisionStep>>`, `fun openDdnsSetup(d: CameraDevice)` (chưa đăng nhập → mở login, xong thì tự quay lại), `fun closeDdnsSetup()`, `fun startDdnsProvision(plan: ProvisionPlan)`, `fun retryDdnsWrite()`, `fun loginDdnsPassword(u,p)`, `fun loginDdnsTwoFa(code)`, `fun loginDdnsGoogle(activity)`, `fun logoutDdns()`. Provision chạy trong `busy { }`; thêm `_ddnsDevice` vào `isAnyBlockingDialogOpen()`.

Nội dung giao diện bắt buộc (theo spec):
- Bước 1: model, IP, ô user/pass đầu ghi (mặc định lấy từ ô mật khẩu chung), "DDNS hiện tại: …". Nếu đang bật DDNS khác thì hiện hộp xác nhận **"Đầu ghi đang dùng DDNS <host/domain>. Ghi đè?"**. Nếu có `existing` thì hiện "Đầu ghi này đã có tên miền <full_domain>" + nút **[Dùng lại & ghi vào đầu ghi]**.
- Bước 2: ô tên miền (gợi ý sẵn) + chọn tên miền gốc (mặc định `isPrimary`); khách và SĐT lấy từ dự án đang mở; model, IP WAN chỉ hiển thị. Nút **[Tạo & cài ›]** tắt khi `!isValidPrefix`.
- Bước 3: danh sách bước với ✓ / ⏳ / ✗; port ✓/✗; port đóng thì hiện gợi ý mở NAT. Khi `Failed(WRITE, created)`: dòng "Đã tạo <domain> nhưng chưa cài được vào đầu ghi: <lý do>", nút **[Thử ghi lại]**, và hiện tài khoản/mật khẩu DDNS (có nút sao chép) để cài tay.
- Khi Task 2/5 xác định đầu ghi **không có kiểu DDNS cho nhập máy chủ riêng**: hiện "Đầu ghi này không cho nhập máy chủ DDNS riêng" cùng tên miền và tài khoản/mật khẩu DDNS để cài lên modem bằng tay.

- [ ] **Step 1:** Cài đặt phần tài khoản + dialog đăng nhập; `compileDebugKotlin` → SUCCESS.
- [ ] **Step 2:** Cài đặt `DdnsSetupDialog` + menu + ViewModel; `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug` → toàn bộ test PASS, BUILD SUCCESSFUL.
- [ ] **Step 3: Kiểm tra trên máy thật** (`adb install -r`, chụp màn hình):
  - Chưa đăng nhập: app quét bình thường, không bị hỏi đăng nhập.
  - Đăng nhập bằng mật khẩu (tài khoản thử) → tên hiện trong hộp thoại tài khoản → đăng xuất được.
  - Bấm "Cài DDNS" trên XVR4108 với **mật khẩu sai** → báo lỗi ở bước 1, không tạo tên miền.
  - Thiết bị không phải Dahua không có mục "Cài DDNS".
- [ ] **Step 4:** Commit `feat(ddns): account login and DDNS setup dialog`.

---

### Task 9: Chạy thật từ đầu đến cuối và bàn giao

- [ ] **Step 1:** **Hỏi chủ app trước** khi tạo tên miền thật và khi ghi đè DDNS của đầu ghi 192.168.1.252 (đầu ghi đang dùng thật). Ghi lại cấu hình DDNS cũ để khôi phục được.
- [ ] **Step 2:** Chạy trọn luồng trên XVR4108: tạo → ghi → IP ✓ trong 2 phút → port. Chụp màn hình từng bước. Kiểm tra tên miền xuất hiện trên web cameratuson.com (cùng tài khoản), ghi chú có `SN:`.
- [ ] **Step 3:** Mở lại "Cài DDNS" trên cùng đầu ghi → app nhận ra tên miền cũ, có nút dùng lại, không tạo thêm.
- [ ] **Step 4:** Đăng nhập Google (sau khi chủ app tạo OAuth client Android) trên bản debug → thành công. Nếu chưa tạo thì ghi rõ trong báo cáo là chưa kiểm được.
- [ ] **Step 5:** `./gradlew.bat :app:testDebugUnitTest :app:assembleRelease` → PASS; báo cáo kết quả cho chủ app bằng tiếng Việt.
