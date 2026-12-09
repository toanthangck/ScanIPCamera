# Làm lại Tài khoản, Cài DDNS, huy hiệu gói – Kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Chỉ còn một tài khoản (CameraTuSon) với huy hiệu gói có chuyển động. Hộp Cài DDNS rõ ràng, tên miền gốc dạng danh sách (cameratuson.com đứng đầu). Bỏ gợi ý mật khẩu. Ô tìm kiếm nằm trên hàng admin/mật khẩu.

**Architecture:** Thêm `AccountInfo` (từ `GET /api/user/account`) vào `CamDdnsApi` và `CamDdnsSession`, lưu mã hoá cùng phiên. Phần hiển thị gói tách thành `TierBadge.kt` (vẽ Compose, không thêm thư viện). `AccountDialog.kt` thay `GoogleSyncDialog.kt`. `DdnsSetupDialog.kt` viết lại phần giao diện, giữ nguyên tham số và luồng ViewModel.

**Tech Stack:** Kotlin, Jetpack Compose M3, OkHttp + Gson, JUnit4 + MockWebServer, `rememberInfiniteTransition`/`Canvas`/`graphicsLayer`.

**Spec:** `docs/superpowers/specs/2026-12-09-account-ddns-ui-redesign-design.md`

## Global Constraints
- Mọi chữ trên giao diện bằng tiếng Việt.
- Không sửa máy chủ DDNS. Không thêm thư viện.
- Giữ khoá `SharedPreferences` "google_sync_prefs" (`company_name, tech_name, tech_phone, def_user, def_cam_pass, def_nvr_pass, last_sync_time`) để không mất dữ liệu.
- Không ghi token, mật khẩu ra log.
- Kiểm tra bằng `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug` rồi cài lên máy thật. **Không build release.**
- Tên miền gốc: `cameratuson.com` đứng đầu và chọn sẵn, rồi `cameratrungthuc.com`, rồi theo thứ tự máy chủ.
- Màu mặc định khi chưa có dữ liệu: free #94A3B8, bronze #B45309, silver #9CA3AF, gold #D4A017, premium #1E1B4B.

## Review Focus
1. **`/api/user/account` lỗi mạng hoặc chưa đăng nhập:** huy hiệu không được làm hộp Tài khoản crash hoặc trắng. Giữ bản đã lưu, không có thì không hiện huy hiệu. Test ở Task 1 (`account_network_error_keeps_cached`).
2. **`badge_color` sai dạng hoặc `tier` lạ** (admin sửa cấu hình): dùng màu mặc định và biểu tượng Miễn phí. Test ở Task 1 (`tier_style_bad_color_and_unknown_code`).
3. **`expires_at` null** (admin, hoặc khách chưa có hạn): không hiện "Hết hạn", vẫn hiện trạng thái. Test ở Task 1 (`account_parse_null_expiry`).
4. **Danh sách tên miền gốc rỗng hoặc không có cameratuson.com:** nút Tạo tắt khi rỗng; chọn sẵn tên miền đầu khi thiếu cameratuson.com. Test ở Task 2.
5. **Khôi phục từ file không phải JSON sao lưu:** báo lỗi tiếng Việt, không xoá dữ liệu. Đã có ở `importAllProjectsJson` (trả `Result.failure`). Task 4 chỉ đọc file rồi gọi hàm cũ; kiểm tra tay bằng một file .txt.

---

### Task 1: Thông tin gói từ máy chủ

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/data/ddns/CamDdnsModels.kt` (thêm `AccountInfo`)
- Modify: `app/src/main/java/com/scanipcamera/app/data/ddns/CamDdnsApi.kt` (thêm `account()`)
- Modify: `app/src/main/java/com/scanipcamera/app/data/ddns/CamDdnsSession.kt` (lưu và làm mới gói)
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/TierStyle.kt`
- Test: `app/src/test/java/com/scanipcamera/app/data/ddns/CamDdnsApiTest.kt`, `CamDdnsSessionTest.kt`, Create `TierStyleTest.kt`

**Interfaces:**
- Produces:
  - `data class AccountInfo(tier: String, tierName: String, badgeColor: String?, status: String, expiresAt: String?, daysLeft: Int?, used: Int, hostnameLimit: Int?)` (Gson: `tier, tier_name, badge_color, status, expires_at, days_left, used`, `limits.hostnames`).
  - `suspend fun CamDdnsApi.account(): AccountInfo` gọi `GET /api/user/account` (cần đăng nhập).
  - `CamDdnsSession.accountInfo: StateFlow<AccountInfo?>`; `suspend fun CamDdnsSession.refreshAccount(): AccountInfo?` (lỗi mạng: giữ giá trị cũ và trả nó; 401: xoá phiên như `call`). Đăng nhập thành công thì tự gọi `refreshAccount()`. Đăng xuất thì đặt null.
  - `TokenStore` thêm `fun readAccount(): AccountInfo?` và `fun writeAccount(a: AccountInfo?)`. `EncryptedTokenStore` lưu JSON ở khoá `"account"`; `write(null)` xoá cả khoá này.
  - `enum class TierIcon { HOURGLASS, SHIELD, STARS, CROWN, DIAMOND }`; `data class TierStyle(code: String, name: String, color: Long /*ARGB*/, icon: TierIcon)`; `fun tierStyle(info: AccountInfo): TierStyle`.
  - `fun accountStatusText(info: AccountInfo): Pair<String, StatusTone>`, `enum class StatusTone { OK, WARN, BAD }`: `active` → "Còn hạn" OK; `expiring` → "Sắp hết hạn · còn N ngày" WARN; `expired` → "Đã hết hạn" BAD; `parked` → "Tạm ngưng · gia hạn trên ddns.cameratuson.com" BAD; khác → giữ nguyên chuỗi, WARN.

- [ ] **Step 1: Viết test (đỏ)**
  - `CamDdnsApiTest.account_parse`: phản hồi `{"tier":"premium","tier_name":"Premium","badge_color":"#1E1B4B","status":"active","expires_at":"2033-12-01T16:59:59","days_left":2548,"used":2,"limits":{"hostnames":300,"brand_domains":3}}` → `AccountInfo("premium","Premium","#1E1B4B","active","2033-12-01T16:59:59",2548,2,300)`, đường dẫn `/api/user/account`, header `Authorization: Bearer t`.
  - `CamDdnsApiTest.account_parse_null_expiry`: `expires_at:null, days_left:null` → `expiresAt == null`, `daysLeft == null`.
  - `CamDdnsSessionTest.login_then_refresh_stores_account`: đăng nhập thành công rồi `/account` → `accountInfo.value?.tier == "premium"`, `store.readAccount()` khác null.
  - `CamDdnsSessionTest.account_network_error_keeps_cached`: store có sẵn gold, server tắt → `refreshAccount()` trả gold, phiên vẫn còn.
  - `CamDdnsSessionTest.account_401_clears_session`: 401 → `account.value == null`, `accountInfo.value == null`.
  - `TierStyleTest.default_colors_and_icons`: 5 mã với `badgeColor=null` → đúng 5 màu mặc định ở Global Constraints và icon `HOURGLASS, SHIELD, STARS, CROWN, DIAMOND`.
  - `TierStyleTest.server_color_wins`: gold với `#FF0000` → `color == 0xFFFF0000`.
  - `TierStyleTest.tier_style_bad_color_and_unknown_code`: `tier="vip", badgeColor="red"` → icon `HOURGLASS`, color `0xFF94A3B8`, name = `tierName` hoặc "vip" nếu `tierName` trống.
  - `TierStyleTest.status_texts`: 4 trạng thái ra đúng chuỗi và tone ở trên (`expiring` với `daysLeft=5` → "Sắp hết hạn · còn 5 ngày").
- [ ] **Step 2:** `./gradlew.bat :app:testDebugUnitTest --tests "*ddns*"` → FAIL (chưa có lớp).
- [ ] **Step 3:** Cài đặt theo Interfaces. `FakeTokenStore` trong test thêm hai hàm mới.
- [ ] **Step 4:** Chạy lại → PASS toàn bộ test ddns.
- [ ] **Step 5:** Commit `feat(ddns): load account tier from server`.

---

### Task 2: Sắp xếp tên miền gốc

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/data/ddns/CamDdnsModels.kt` (`RootDomain` thêm `@SerializedName("owner_user_id") val ownerUserId: Int? = null`)
- Modify: `app/src/main/java/com/scanipcamera/app/data/ddns/DdnsNaming.kt`
- Test: `app/src/test/java/com/scanipcamera/app/data/ddns/DdnsNamingTest.kt`

**Interfaces:**
- Produces: `fun DdnsNaming.orderRoots(roots: List<RootDomain>): List<RootDomain>` (cameratuson.com, rồi cameratrungthuc.com, rồi các tên còn lại giữ thứ tự gốc; so sánh không phân biệt hoa thường); `fun DdnsNaming.defaultRootId(roots: List<RootDomain>): Int?` (id của phần tử đầu sau `orderRoots`, null nếu rỗng). `RootDomain.isBrand: Boolean get() = ownerUserId != null`.

- [ ] **Step 1: Test (đỏ):**
  - `order_puts_cameratuson_first`: vào `[cameratrungthuc(1, primary), cameratuson(2), abc.vn(3)]` → id `[2,1,3]`.
  - `order_keeps_brand_and_unknown_order`: `[brand x.vn(9, owner 4), y.vn(8), cameratuson(2)]` → `[2, 9, 8]`.
  - `default_root_when_no_cameratuson`: `[cameratrungthuc(1)]` → 1; rỗng → null.
  - `order_case_insensitive`: `CameraTuSon.com` vẫn đứng đầu.
- [ ] **Step 2:** Chạy `--tests "*DdnsNamingTest*"` → FAIL.
- [ ] **Step 3:** Cài đặt.
- [ ] **Step 4:** Chạy → PASS.
- [ ] **Step 5:** Commit `feat(ddns): order root domains with cameratuson.com first`.

---

### Task 3: Huy hiệu gói có chuyển động

**Files:**
- Create: `app/src/main/java/com/scanipcamera/app/ui/components/TierBadge.kt`

**Interfaces:**
- Consumes: `TierStyle`, `TierIcon`, `tierStyle()` (Task 1).
- Produces:
  - `@Composable fun TierBadge(style: TierStyle, modifier: Modifier = Modifier)`: thẻ ~120×44dp, nền gradient từ `style.color`, biểu tượng vẽ bằng `Canvas`/`Path` (đúng hình trong `tier-badge.js`: đồng hồ cát, khiên, 2 sao, vương miện, kim cương 6 mặt), chữ tên gói (chữ tối nếu màu sáng: `0.299R+0.587G+0.114B > 150`).
  - `@Composable fun TierAvatar(initial: String?, style: TierStyle?, size: Dp = 28.dp, modifier: Modifier = Modifier)`: vòng tròn chữ cái đầu; khi có `style` thì có vòng sáng màu gói quay quanh (sweep gradient xoay 3 giây). `initial == null`: biểu tượng người, không vòng.
  - `@Composable fun rememberReduceMotion(): Boolean`: `Settings.Global.ANIMATOR_DURATION_SCALE == 0f`.
- Hiệu ứng (theo spec §5.2, thời gian từ §9): nổi ±2dp 4s; dải sáng chéo quét 3s (trừ free); lật `rotationY` 0→360° mất 0,8s, lặp lại mỗi 6s; free: đồng hồ cát xoay 9s; bronze: 4 đốm lửa bay lên 2,2s lệch pha; silver: 4 tia lấp lánh 1,9s; gold: tia hào quang xoay 9s phía sau + viền sáng nhấp nháy 2,6s; premium: cực quang (gradient tím–xanh chạy) 6s + 3 tia lấp lánh. `rememberReduceMotion()` true thì vẽ khung tĩnh.

- [ ] **Step 1:** Cài đặt `TierBadge.kt`. Thêm một `@Preview` cho 5 hạng.
- [ ] **Step 2:** `./gradlew.bat :app:compileDebugKotlin` → BUILD SUCCESSFUL.
- [ ] **Step 3:** Commit `feat(ui): animated tier badge and avatar`. (Kiểm tra mắt ở Task 6.)

---

### Task 4: Hộp Tài khoản mới, bỏ gợi ý mật khẩu

**Files:**
- Create: `app/src/main/java/com/scanipcamera/app/ui/components/AccountDialog.kt`
- Delete: `app/src/main/java/com/scanipcamera/app/ui/components/GoogleSyncDialog.kt`
- Modify: `app/src/main/java/com/scanipcamera/app/ui/components/DefaultCredentialsDialog.kt` (bỏ `userPresets`, `camPassPresets`, `nvrPassPresets` và các chip; giữ dialog vì nút 🔑 màn hình chính vẫn mở nó)
- Modify: `app/src/main/java/com/scanipcamera/app/data/auth/GoogleAuthManager.kt` (bỏ `signIn`, `signOut`, các trường `email/displayName/photoUrl/isLoggedIn`; thêm `fun suggestTechnicianName(fullName: String)`: chỉ ghi khi `technicianName` trống hoặc bằng "Kỹ thuật viên")
- Modify: `app/src/main/java/com/scanipcamera/app/ui/viewmodel/ScannerViewModel.kt` (bỏ `signInGoogle`, `signOutGoogle`; thêm `ddnsAccountInfo`, `refreshDdnsAccount()`, `restoreBackupFromUri(uri: Uri)`; sau đăng nhập gọi `suggestTechnicianName`; gọi `refreshDdnsAccount()` trong `init` nếu có phiên)
- Modify: `app/src/main/java/com/scanipcamera/app/ui/screens/ScannerScreen.kt` (avatar dùng `TierAvatar`; `defaultEmail` lấy `ddnsAccount?.email.orEmpty()`; thay `GoogleSyncDialog` bằng `AccountDialog`)
- Test: Create `app/src/test/java/com/scanipcamera/app/data/auth/TechnicianNameTest.kt`

**Interfaces:**
- Consumes: `CamDdnsSession.accountInfo`, `refreshAccount()` (Task 1); `TierBadge`, `TierAvatar`, `tierStyle`, `accountStatusText` (Task 1, 3).
- Produces: `@Composable fun AccountDialog(account: StoredSession?, info: AccountInfo?, profile: GoogleUser, projectCount: Int, onLogin: () -> Unit, onLogout: () -> Unit, onSaveProfile: (name: String, phone: String, company: String) -> Unit, onSaveCredentials: (user: String, camPass: String, nvrPass: String) -> Unit, onExportBackup: () -> Unit, onRestoreFile: (Uri) -> Unit, onDismiss: () -> Unit)`.
- Bố cục: 4 thẻ như spec §5.1. Ngày hết hạn dạng `dd/MM/yyyy` (parse ISO, lỗi thì ẩn). "Đã dùng X/Y tên miền" (Y ≥ 1 000 000 thì "không giới hạn"). Mật khẩu có 👁. "Khôi phục từ file" mở `ActivityResultContracts.OpenDocument` với `arrayOf("application/json", "text/plain", "*/*")`, xác nhận trước khi gọi `onRestoreFile`.
- Logic tên KTV là hàm thuần để test được: `fun shouldSuggestTechName(current: String): Boolean = current.isBlank() || current == "Kỹ thuật viên"`, đặt trong `GoogleAuthManager.kt` (top-level).

- [ ] **Step 1: Test (đỏ):** `TechnicianNameTest`: `shouldSuggestTechName("")`, `("Kỹ thuật viên")` → true; `("Trung")` → false.
- [ ] **Step 2:** Chạy `--tests "*TechnicianNameTest*"` → FAIL.
- [ ] **Step 3:** Cài đặt các file trên. Xoá `GoogleSyncDialog.kt`.
- [ ] **Step 4:** `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug` → PASS, BUILD SUCCESSFUL.
- [ ] **Step 5:** Commit `feat(account): single CameraTuSon account dialog with tier badge`.

---

### Task 5: Hộp Cài DDNS mới và ô tìm kiếm

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/ui/components/DdnsSetupDialog.kt` (giữ nguyên chữ ký hàm `DdnsSetupDialog(...)`)
- Modify: `app/src/main/java/com/scanipcamera/app/ui/screens/ScannerScreen.kt` (chuyển khối "THANH TÌM KIẾM THIẾT BỊ" ở dòng ~735–788 lên ngay đầu `Column` nội dung, trước khối "BĂNG THÔNG TIN ĐĂNG NHẬP MẶC ĐỊNH" ở dòng ~322)

**Interfaces:**
- Consumes: `DdnsNaming.orderRoots`, `defaultRootId`, `RootDomain.isBrand` (Task 2).
- Bố cục theo spec §5.3:
  - `StepHeader(current: Int, done: Set<Int>)`: ① Đầu ghi ② Tên miền ③ Cài đặt.
  - Mỗi bước là một `Card`.
  - Mật khẩu có nút 👁.
  - Tên miền gốc là danh sách `RadioButton` theo `orderRoots`, nhãn "Thương hiệu" khi `isBrand`, chọn sẵn `defaultRootId`.
  - Dòng "Xem trước: <prefix>.<root>".
  - Khách hàng/SĐT ghi "(không bắt buộc)".
  - Bỏ `RootPicker`.
- Chống nhảy bố cục: lỗi tên miền dùng `supportingText` của `OutlinedTextField`, luôn có (rỗng khi hợp lệ), không chèn `Text` riêng dưới ô. Ô "Tên miền" bỏ ký tự không hợp lệ ngay khi gõ (`filter { it in 'a'..'z' || it in '0'..'9' || it == '-' }`).

- [ ] **Step 1:** Cài đặt.
- [ ] **Step 2:** `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug` → PASS, BUILD SUCCESSFUL.
- [ ] **Step 3:** Commit `feat(ddns): clearer setup dialog with root domain list; move search bar up`.

---

### Task 6: Kiểm tra trên máy thật

- [ ] **Step 1:** `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Mở app, xác nhận hồ sơ KTV, mật khẩu mặc định và công trình còn nguyên.
- [ ] **Step 2:** Avatar thanh tiêu đề có vòng sáng màu Premium. Mở hộp Tài khoản: huy hiệu Premium chuyển động, "Hết hạn: 01/12/2033", "Còn hạn", "Đã dùng X/300 tên miền". Quay màn hình (`adb shell screenrecord --time-limit 8`) gửi chủ app.
- [ ] **Step 3:** Xem đủ 5 hạng: bản debug tạm thời có `@Preview`, hoặc chụp màn hình Preview từ Android Studio nếu có. Nếu không, gửi video Premium và mô tả 4 hạng còn lại.
- [ ] **Step 4:** Hộp Cài DDNS trên XVR4108: danh sách tên miền gốc `cameratuson.com` (chọn sẵn) rồi `cameratrungthuc.com`; nút 👁 hoạt động; gõ ô Tên miền có ký tự sai thì không nhảy bố cục. **Không bấm Tạo.**
- [ ] **Step 5:** Ô tìm kiếm mở phía trên hàng admin/mật khẩu.
- [ ] **Step 6:** Xuất file sao lưu (bảng Chia sẻ mở được); khôi phục một file .txt sai → báo lỗi, dữ liệu còn nguyên.
- [ ] **Step 7:** Báo cáo chủ app bằng tiếng Việt, kèm ảnh/video.

---

### Task 7: Nhận biết nhà cung cấp và tình trạng DDNS (spec §10)

**Files:**
- Create: `app/src/main/java/com/scanipcamera/app/data/ddns/DdnsHealth.kt`
- Modify: `CamDdnsApi.kt` (`publicLookup`, `resolveA`), `DdnsProvisioner.kt` (`DdnsBackend` thêm 2 hàm; `InspectResult.health`; `inspect` tính tình trạng), `SessionDdnsBackend`
- Test: Create `DdnsHealthTest.kt`; thêm vào `CamDdnsApiTest.kt`, `DdnsProvisionerTest.kt`

**Interfaces:**
- Produces:
  - `enum class DdnsProvider { CAMERATUSON, NOIP, DAHUA, OTHER }`; `fun ddnsProvider(s: DahuaDdnsSettings, ownRoots: Collection<String>): DdnsProvider`.
  - `sealed interface DdnsHealth { data class Online(val minutes: Int?); data class Offline(val minutes: Int?); object PointsToWan; data class PointsElsewhere(val ip: String); object Unknown }`; `fun healthText(h: DdnsHealth): String`.
  - `fun dyndnsConflict(current: List<DahuaDdnsSettings>, targetFqdn: String, prefix: String): DahuaDdnsSettings?` (mục Dyndns đang bật với tên miền khác, null nếu không).
  - `data class LookupResult(val domain: String, val status: String, val minutesSinceUpdate: Int?)`; `suspend fun CamDdnsApi.publicLookup(fqdn: String): LookupResult?` (404 → null); `suspend fun CamDdnsApi.resolveA(host: String): List<String>`.
  - `InspectResult.health: Map<String /*serverType*/, DdnsHealth>`.
- [ ] Step 1 test đỏ:
  - `provider_by_host`: ddnsvn.cameratuson.com → CAMERATUSON; abc.ddns.net (domain) với host dynupdate.no-ip.com → NOIP; www.dahuaddns.com → DAHUA; members.dyndns.org → OTHER; serverType "Private DDNS" → DAHUA.
  - `conflict_only_dyndns`: NO-IP bật khác tên → null; Dyndns bật `toanthangts` vs target `a.cameratuson.com` → mục đó; Dyndns bật đúng target → null; Dyndns tắt → null.
  - `health_texts`: Online(2) → "Online · cập nhật 2 phút trước"; Offline(1487) → "Offline · 1 ngày chưa cập nhật"; PointsElsewhere("1.2.3.4") → "Đang trỏ IP khác 1.2.3.4"; PointsToWan → "Trỏ đúng IP hiện tại"; Unknown → "Không kiểm tra được".
  - API: `public_lookup_parse`, `public_lookup_404_null`, `resolve_a_parse` (MockWebServer, JSON `{"Answer":[{"type":1,"data":"1.2.3.4"},{"type":5,"data":"x."}]}` → `["1.2.3.4"]`).
  - Provisioner: `inspect_health_for_enabled_entries` (Dyndns prefix `toanthangts` thử `toanthangts.cameratuson.com` không có rồi `toanthangts.cameratrungthuc.com` online; NO-IP `k.ddns.net` resolve ra WAN → PointsToWan; mục tắt không có trong map).
- [ ] Step 2 chạy đỏ, Step 3 cài, Step 4 xanh, Step 5 commit `feat(ddns): read DDNS entries health and provider`.

### Task 8: Bảng 4 mục DDNS trong hộp Cài DDNS (spec §10)

**Files:** Modify `DdnsSetupDialog.kt`, `ScannerScreen.kt` (nếu cần nút Làm mới dùng `onReinspect`)
- Bảng 4 mục, nhãn nhà cung cấp, tình trạng (màu xanh/đỏ/xám), không hiện mật khẩu; nút "Làm mới" gọi `onReinspect(user, pass)`.
- `submit` dùng `dyndnsConflict` thay cho `activeOther`.
- Kết quả cuối: dòng tóm tắt các mục khác đang bật kèm `healthText`.
- [ ] `:app:testDebugUnitTest :app:assembleDebug` xanh; cài máy thật, mở Cài DDNS trên 192.168.1.252 (chỉ đọc, không bấm Tạo/Dùng lại) chụp bảng. Commit `feat(ddns): show all DVR DDNS entries with live status`.

---

### Task 10: Đọc/ghi KeepAlive, mạng, UPnP (dữ liệu thuần) – spec §11
**Files:** `DahuaDdnsJson.kt` (thêm `keepAliveMin: Int? = null`, `defaultHostName: String? = null` vào `DahuaDdnsSettings`; `read` đọc `KeepAlive`, `DefaultHostName.HostName`; `apply` ghi `KeepAlive` khi khác null), Create `DahuaNetworkJson.kt` (`data class DvrNetwork(ip, mask, gateway, dns: List<String>, dhcp: Boolean)`, `data class PortMap(service, inner, outer, enabled)`, `data class UpnpInfo(enabled, maps)`, `object DahuaNetworkJson { readNetwork(json): DvrNetwork?; applyDns(json, dns1, dns2): String; readUpnp(json): UpnpInfo? }`, `fun networkWarnings(n): List<String>`), `DdnsHealth.kt` (`fun credsMatch(e: DahuaDdnsSettings, sub: Subdomain): Boolean?`, `fun ownSubdomainFor(e, subs, roots): Subdomain?`).
Tests: `DahuaDdnsJsonTest` (`read_parses_keepalive_and_default_host`, `apply_sets_keepalive_when_given`, `apply_keeps_keepalive_when_null`), Create `DahuaNetworkJsonTest` (`read_network_eth0`, `apply_dns_keeps_other_fields`, `read_upnp_maps`, `warnings_empty_dns`, `warnings_gateway_other_subnet`, `no_warnings_ok`), `DdnsHealthTest` (`creds_match_and_mismatch`, `own_subdomain_by_fqdn_or_prefix`).
Commit `feat(ddns): parse keepalive, network and UPnP config`.

### Task 11: NetSDK + Provisioner – spec §11
**Files:** `DahuaNetSdkManager.kt` (`getNetworkInfo(...)`: Result<Pair<DvrNetwork?, UpnpInfo?>>; `setDns(..., dns1, dns2)`: Result<Unit> đọc lại xác nhận; struct DDNS map `dwAlivePeriod` giây↔phút), `DdnsProvisioner.kt` (`DvrDdnsPort.getNetworkInfo`, `setDns`; `InspectResult.network`, `upnp`, `ownSubs: Map<String, Subdomain>`; `ProvisionPlan.keepAliveMin: Int? = null` truyền vào settings).
Tests `DdnsProvisionerTest`: `inspect_reports_network_and_own_subs`, `provision_sets_keepalive`.
Commit `feat(ddns): inspect DVR network/UPnP and own-domain credentials`.

### Task 12: Giao diện – spec §11
**Files:** `DdnsSetupDialog.kt`, `ScannerScreen.kt`, `ScannerViewModel.kt` (`fixDdnsDvrDns()`).
Ẩn ô tài khoản/mật khẩu trừ khi `dvrError`; bảng mục DDNS đủ thông số + so khớp máy chủ; thẻ "Mạng đầu ghi" (cảnh báo + nút đặt DNS có xác nhận); UPnP; chọn chu kỳ 1/5/10/30; gợi ý NAT theo bảng cổng.
Verify: `:app:testDebugUnitTest :app:assembleDebug`; máy thật chỉ đọc. Commit `feat(ddns): full DDNS details, DVR network and UPnP`.
