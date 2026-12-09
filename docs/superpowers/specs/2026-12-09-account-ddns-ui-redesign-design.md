# Làm lại hộp Tài khoản, hộp Cài DDNS, huy hiệu gói – Thiết kế

Ngày: 2026-12-09 · Nhánh: `feature/ddns-dahua` · Trạng thái: chờ chủ app duyệt

## 1. Mục đích

Chủ app chạy thử bản DDNS trên máy thật (09/12/2026) và thấy:
- Hộp "Tài khoản & Đồng bộ Google" rối: có hai thứ gọi là "tài khoản". "Tài khoản Google" chỉ chọn một email trên máy rồi lưu tên lại, không đăng nhập thật. Nút "Đồng bộ lên Google Drive" chỉ mở bảng Chia sẻ một file JSON. Tài khoản thật duy nhất là **CameraTuSon** (đăng nhập Google, dùng cho DDNS).
- Hộp "Cài DDNS" xấu, bố cục không rõ. Tên miền gốc là dòng chữ xanh phải bấm mới ra danh sách, và chỉ bấm được khi máy chủ trả từ 2 tên miền gốc trở lên. Ô mật khẩu đầu ghi không có nút hiện/ẩn. Giao diện xê dịch khi gõ: chữ ở ô Khách hàng lọt sang ô Tên miền.
- Các nút gợi ý mật khẩu thông dụng tốn chỗ.
- Bấm 🔍 thì ô tìm kiếm mở **dưới** hàng admin/mật khẩu, không hợp lý.
- Đăng nhập rồi nhưng không thấy mình đang dùng gói nào. Trang web có huy hiệu gói đẹp, có chuyển động.

Mục tiêu: ứng dụng trông chuyên nghiệp, chỉ còn **một tài khoản thật**, và thợ thấy ngay gói mình đang dùng.

## 2. Mục tiêu / Không làm / Không được xảy ra

**Mục tiêu**
1. Hộp Tài khoản chỉ còn tài khoản CameraTuSon (phương án A, chủ app đã chọn).
2. Bỏ toàn bộ nút gợi ý tài khoản và mật khẩu thông dụng.
3. Làm lại hộp Cài DDNS: chia bước rõ ràng, tên miền gốc dạng danh sách (**cameratuson.com đứng đầu và được chọn sẵn**), có nút hiện/ẩn mật khẩu, không còn xê dịch khi gõ.
4. Ô tìm kiếm mở ngay dưới thanh tiêu đề, phía trên hàng admin/mật khẩu.
5. Huy hiệu gói (Miễn phí, Đồng, Bạc, Vàng, Premium) giống trang web, **có hiệu ứng chuyển động**, kèm ngày hết hạn.

**Không làm**
- Không sao lưu tự động lên Google Drive (phương án B, chủ app không chọn).
- Không sửa máy chủ DDNS.
- Không đổi luồng xử lý DDNS (`DdnsProvisioner`) ngoài phần giao diện.
- Chưa build bản release (chủ app dặn: app còn nhiều lỗi).

**Không được xảy ra**
- Mất dữ liệu đang lưu: hồ sơ KTV, mật khẩu mặc định, các công trình.
- Màn hình chính giật, lag vì hiệu ứng huy hiệu.
- Hiện gói sai so với trang web.

## 3. Ràng buộc
- Kotlin, Jetpack Compose Material 3, minSdk 24. Không thêm thư viện cho hiệu ứng: vẽ bằng Compose (`rememberInfiniteTransition`, `Canvas`, `graphicsLayer`).
- Mọi chữ bằng tiếng Việt.
- Hồ sơ KTV và mật khẩu mặc định vẫn lưu ở `SharedPreferences` "google_sync_prefs" (giữ nguyên khoá cũ để không mất dữ liệu).
- Kiểm tra trên máy thật (Redmi M2103K19G, Wi-Fi debug) bằng bản debug.

## 4. Phương án đã cân nhắc (tài khoản)
- **A, đã chọn:** chỉ giữ tài khoản CameraTuSon. Sao lưu đổi thành "Xuất file sao lưu" (qua bảng Chia sẻ: Drive, Zalo…) và "Khôi phục từ file" (chọn file). Gọn, đúng bản chất, không cần quyền Google mới.
- B: như A, cộng thêm tự sao lưu lên Google Drive. Cần quyền Drive và Google duyệt ứng dụng (vài tuần). Chủ app không chọn.
- C: giữ hai tài khoản, chỉ làm đẹp. Không hết rối.

## 5. Thiết kế

### 5.1 Hộp "Tài khoản" (thay `GoogleSyncDialog`)
Mở từ nút avatar trên thanh tiêu đề. Bốn thẻ, từ trên xuống:

```
┌ TÀI KHOẢN CAMERATUSON ──────────────────────────┐
│ (avatar)  Van Trung Tran        [Huy hiệu: VÀNG] │
│           toanthangts@gmail.com                  │
│           Hết hạn: 31/12/2026                    │
│                                   [Đăng xuất]    │
│ (chưa đăng nhập: nút "Đăng nhập bằng Google"     │
│  và "Đăng nhập bằng tài khoản/mật khẩu")         │
├ HỒ SƠ KTV & ĐƠN VỊ ─────────────────────────────┤
│ Công ty · Họ tên KTV · SĐT                [Lưu]  │
├ MẬT KHẨU MẶC ĐỊNH THIẾT BỊ ─────────────────────┤
│ Tài khoản [admin]                                │
│ Camera   [••••••] 👁    Đầu ghi [••••••] 👁 [Lưu] │
├ SAO LƯU DỮ LIỆU ────────────────────────────────┤
│ 12 công trình · Sao lưu gần nhất: 20:15 09/12    │
│ [Xuất file sao lưu]   [Khôi phục từ file]        │
└──────────────────────────────────────────────────┘
```
- Bỏ "Tài khoản Google" giả: bỏ trình chọn email, ô nhập tay, các nút "Đổi tài khoản"/"Đăng xuất" cũ và dòng "Dữ liệu liên kết trực tiếp với tài khoản Google…".
- Thẻ CameraTuSon dùng lại luồng đăng nhập có sẵn (`CamDdnsLoginDialog`, `loginDdnsGoogle`, `loginDdnsPassword`, 2FA).
- Mật khẩu mặc định sửa ngay trong thẻ, không mở hộp thoại riêng. **Bỏ hết nút gợi ý.** `DefaultCredentialsDialog` bỏ phần gợi ý; nếu không còn chỗ nào dùng thì xoá file.
- "Khôi phục từ file" dùng trình chọn file của Android (`OpenDocument`, lọc JSON) thay cho ô dán chữ JSON. Trước khi ghi đè, hỏi xác nhận: "Khôi phục N công trình từ file? Dữ liệu hiện có sẽ được gộp/ghi đè theo bản sao lưu."
- Hồ sơ KTV: nếu "Họ tên KTV" đang trống hoặc còn giá trị mặc định "Kỹ thuật viên", thì sau khi đăng nhập tự điền `full_name` của tài khoản (chỉ gợi ý, vẫn sửa được).
- Những chỗ đang lấy `googleUser.email` (biên bản, chia sẻ, khoảng dòng 918–955 trong `ScannerScreen.kt`) chuyển sang lấy email tài khoản CameraTuSon. Chưa đăng nhập thì để trống.

### 5.2 Huy hiệu gói
- **Dữ liệu** (đã đọc mã máy chủ, xem §9): gọi `GET /api/user/account` (cần đăng nhập). Phản hồi có `tier`, `tier_name`, `badge_color`, `status` (`active` / `expiring` / `expired` / `parked`), `expires_at`, `days_left`, `used`, `limits.hostnames`. Lưu bản gần nhất vào phiên để mở app là hiện ngay. Gọi lại khi mở app, khi mở hộp Tài khoản và sau khi đăng nhập. Lỗi mạng thì giữ bản đã lưu; lỗi 401 thì xoá phiên như hiện nay.
- **Tên và màu gói lấy từ máy chủ**, vì admin sửa được (`tiers_json`): dùng `tier_name` và `badge_color` của phản hồi trên. Biểu tượng theo mã hạng (cố định trong `tier-badge.js`): `free` đồng hồ cát · `bronze` khiên · `silver` hai ngôi sao · `gold` vương miện · `premium` kim cương. Không có mạng và chưa lưu bản nào thì dùng mặc định: Miễn phí #94A3B8 · Đồng #B45309 · Bạc #9CA3AF · Vàng #D4A017 · Premium #1E1B4B. Mã lạ thì dùng biểu tượng Miễn phí.
- **Trạng thái gói** hiện cạnh ngày hết hạn: còn hạn (xanh) · sắp hết hạn, còn N ngày (cam) · đã hết hạn (đỏ) · tạm ngưng (đỏ, kèm "Gia hạn trên ddns.cameratuson.com"). Hiện thêm "Đã dùng X/Y tên miền".
- **Hiệu ứng** (theo `tier-badge.css` của web):
  - Mọi hạng: thẻ nổi lên xuống (4 giây), dải sáng kim loại quét ngang (3 giây), thỉnh thoảng lật 3D (6 giây).
  - Miễn phí: đồng hồ cát xoay chậm, không có dải sáng.
  - Đồng: đốm lửa bay lên.
  - Bạc: tia lấp lánh nhấp nháy.
  - Vàng: tia hào quang xoay phía sau, viền phát sáng.
  - Premium: ánh cực quang tím xanh đổi màu phía sau, kim cương lấp lánh.
- **Hai cỡ:**
  - Lớn, đủ hiệu ứng, trong thẻ tài khoản.
  - Nhỏ trên thanh tiêu đề: viền avatar có vòng sáng màu gói chạy quanh, chữ cái đầu tên tài khoản ở giữa. Chưa đăng nhập: biểu tượng người, không có vòng.
- Hệ thống tắt hoạt ảnh (Cài đặt → Hỗ trợ tiếp cận → tắt/giảm hoạt ảnh) thì huy hiệu đứng yên.
- Hiệu ứng chỉ chạy khi huy hiệu đang hiện trên màn hình, không làm chậm danh sách thiết bị.

### 5.3 Hộp "Cài DDNS" (làm lại `DdnsSetupDialog`)
```
 Cài DDNS cho đầu ghi                              ✕
 DHI-XVR4108C-S2 · 192.168.1.252
 ①──────②──────③
 Đầu ghi  Tên miền  Cài đặt
┌ ① ĐẦU GHI ───────────────────────── ✓ Đã kết nối ┐
│ Tài khoản [admin]   Mật khẩu [•••••••] 👁          │
│ DDNS đang dùng: toanthangts · ddnsvn.cameratuson.com│
│                                    [Kiểm tra lại] │
└───────────────────────────────────────────────────┘
┌ ĐÃ CÓ TÊN MIỀN ──────────────────────────────────┐
│ xvr4108test.cameratrungthuc.com                    │
│ [Dùng lại & ghi vào đầu ghi]                       │
└───────────────────────────────────────────────────┘
┌ ② TÊN MIỀN MỚI ──────────────────────────────────┐
│ Tên miền [xvr4108test        ]                     │
│ Tên miền gốc:                                      │
│  (●) cameratuson.com          ← đứng đầu, chọn sẵn │
│  ( ) cameratrungthuc.com                           │
│ Xem trước: xvr4108test.cameratuson.com             │
│ Khách hàng [        ]   SĐT [        ]  (không bắt buộc)
│ Model DHI-XVR4108C-S2 · IP WAN 14.171.31.105       │
│              [ Tạo & cài vào đầu ghi ]             │
└───────────────────────────────────────────────────┘
```
- Thanh bước ①②③ ở đầu: bước xong có dấu ✓, bước đang làm được tô màu. Khi chạy (bước ③), danh sách các bước ✓/⏳/✗ hiện như hiện nay, trong một thẻ riêng.
- Ô mật khẩu đầu ghi có nút 👁 hiện/ẩn.
- **Tên miền gốc:** danh sách nút chọn (radio), luôn hiện kể cả khi chỉ có một tên miền. Danh sách là những tên miền máy chủ cho phép (`/api/user/domains`, gồm cả tên miền thương hiệu riêng nếu có). Sắp xếp: `cameratuson.com` đầu tiên, sau đó `cameratrungthuc.com`, rồi các tên miền khác theo thứ tự máy chủ trả về. Chọn sẵn `cameratuson.com` nếu có, không thì lấy tên miền đầu danh sách. Tên miền thương hiệu riêng của người dùng có nhãn "Thương hiệu".
- Dòng "Xem trước" hiện tên đầy đủ sẽ tạo.
- Sửa lỗi chữ nhảy ô: mỗi ô có trạng thái riêng ổn định (key theo ô), hộp thoại không dựng lại bố cục khi bàn phím mở/đóng. Giữ cuộn được khi bàn phím che.
- Các thông báo lỗi (sai mật khẩu đầu ghi, tên trùng…) hiện ngay trong thẻ của bước bị lỗi.

### 5.4 Ô tìm kiếm
Bấm 🔍 thì ô tìm kiếm mở ngay dưới thanh tiêu đề, **phía trên** hàng admin/mật khẩu và các nút Khởi tạo/Đổi IP loạt. Hành vi còn lại giữ nguyên.

## 6. Kiểm thử
- Unit test: sắp xếp và chọn sẵn tên miền gốc (có/không có cameratuson.com, thứ tự lạ); đọc `plan_code`/`plan_expires_at` từ `/me`; ánh xạ mã gói sang hạng (kể cả mã lạ, null); tự điền tên KTV.
- Trên máy thật (bản debug): mở hộp Tài khoản khi chưa và đã đăng nhập; xem huy hiệu (đổi tạm mã gói trong bản debug để xem đủ 5 hạng, quay video gửi chủ app); hộp Cài DDNS (danh sách tên miền gốc, nút 👁, gõ ô Khách hàng không nhảy ô); ô tìm kiếm; xuất và khôi phục file sao lưu.
- Kiểm tra dữ liệu cũ còn nguyên sau khi cài đè: hồ sơ KTV, mật khẩu mặc định, các công trình.

## 7. Phần để người làm tự quyết
- Tên lớp và file mới (vd. đổi `GoogleSyncDialog` thành `AccountDialog`), cách chia composable.
- Thông số hiệu ứng chi tiết (độ cong, độ mờ), miễn là giống tinh thần trang web và mượt.
- Có giữ lớp `GoogleAuthManager` (đổi tên cho đúng nghĩa) hay tách phần hồ sơ/mật khẩu ra lớp mới, miễn là giữ khoá `SharedPreferences` cũ.

## 8. Rủi ro cần kiểm khi làm
- Lần chạy thử, mục Dyndns của đầu ghi dùng Address `ddnsvn.cameratuson.com` (lấy từ `configs.server_address`) cho cả tên miền thuộc cameratrungthuc.com, và vẫn cập nhật đúng. Không đổi.

## 9. Đọc mã máy chủ (2026-12-09, chỉ đọc, container `ddns_server` trên 192.168.1.50)
- `GET /api/user/domains` gọi `domains.creatable_roots`: tên miền thương hiệu riêng của người dùng trước, rồi tên miền hệ thống đang bật mà người dùng được phép (`allowed_domains` rỗng hoặc `*` là được hết). Thứ tự: `is_primary` giảm dần, `sort_order`, `id`.
- Tên miền gốc hệ thống hiện có: `cameratrungthuc.com` (id 1, chính) và `cameratuson.com` (id 2). Tài khoản toanthangts (`role=agency`, `allowed_domains=*`) dùng được cả hai. Gói `premium`, hết hạn 2033-12-01.
- Gói (`tiers.py`): 5 mã cố định `free, bronze, silver, gold, premium`. Tên, giá, màu, hạn mức do admin sửa (`system_settings.tiers_json`). Trạng thái tính bởi `account_status`: `active`, `expiring` (còn ≤ 7 ngày), `expired` (quá hạn ≤ 30 ngày), `parked`. `role=admin` luôn `active`.
- `GET /api/user/account` trả gói hiện tại (`tier, tier_name, badge_color, status, expires_at, days_left, used, limits, features…`). `GET /api/public/packages` trả danh sách gói công khai.
- Hiệu ứng web: `static/tier-badge.css` (keyframes `tb-float 4s`, `tb-foil 3s`, `tb-flip 6s`, `tb-aura 2.6s`, `tb-aurora 6s`, `tb-ember 2.2s`, `tb-twinkle 1.9s`, `tb-spin 3s/9s`), mẫu `templates/_tier_badge.html`.

## 10. Bổ sung (chủ app duyệt 2026-12-09): đọc và hiện đủ thông số DDNS của đầu ghi
**Vì sao:** thợ lắp xong muốn đảm bảo cho khách. Khách thường đã có tên miền No-IP của họ (mục NO-IP trên đầu ghi); thợ cài thêm tên miền hệ thống CameraTuSon vào mục Dyndns. Hai nhà cung cấp độc lập nên là dự phòng thật. **Ứng dụng chỉ cài Dyndns; mục NO-IP và các mục khác của khách chỉ đọc, không bao giờ ghi.**

1. **Bước ① hiện bảng 4 mục** (Dahua/Private, Dyndns, NO-IP, CN99) đọc từ đầu ghi: Bật/Tắt, máy chủ:cổng, tên miền, tài khoản (không hiện mật khẩu), nhãn nhà cung cấp và tình trạng chạy thật. Có nút Làm mới.
2. **Nhà cung cấp** theo địa chỉ máy chủ: CameraTuSon (`cameratuson.com`, `cameratrungthuc.com` và tên miền con của chúng như `ddnsvn.cameratuson.com`, cùng các tên miền gốc tài khoản được dùng); No-IP (`noip.com`, `no-ip.com`, `ddns.net`, `no-ip.org`, `hopto.org`, `zapto.org`, `sytes.net`, `servebeer.com`…); Dahua (`dahuaddns.com`, mục Private DDNS); còn lại là Khác.
3. **Tình trạng chạy thật** (chỉ cho mục đang bật và có tên miền):
   - CameraTuSon: `GET /api/public/lookup?domain=<fqdn>` → "Online · cập nhật N phút trước" hoặc "Offline · N phút/giờ/ngày". Nếu tên miền trong mục chỉ là prefix (không có dấu chấm) thì thử lần lượt `<prefix>.<gốc>` với các tên miền gốc, lấy kết quả đầu tiên tìm thấy.
   - Nhà cung cấp khác: tra bản ghi A qua DNS công cộng (DoH `https://dns.google/resolve?name=<host>&type=A`) và so với IP WAN: "Trỏ đúng IP hiện tại" / "Đang trỏ IP khác x.x.x.x" / "Không kiểm tra được" (lỗi mạng hoặc chưa biết IP WAN).
4. **Hỏi ghi đè** chỉ khi mục **Dyndns** đang bật với tên miền khác tên sẽ cài. Mục NO-IP hay mục khác đang bật thì không hỏi.
5. **Kết quả cuối** thêm dòng tóm tắt các đường DDNS khác đang chạy (vd "NO-IP (khách): nhakhach.ddns.net · Trỏ đúng IP hiện tại").
6. **Chọn mục để ghi** (chủ app yêu cầu thêm, 2026-12-09): "Ghi tên miền CameraTuSon vào mục" Dyndns (mặc định) hoặc NO-IP. Mỗi lựa chọn hiện mục đó đang tắt / đang dùng tên miền CameraTuSon / đang chạy tên miền của khách (chữ đỏ). Ghi đè mục đang chạy tên miền của khách phải xác nhận, kèm cảnh báo đỏ "tên miền … sẽ ngừng cập nhật IP".
   - **Thử thật trên XVR4108 (192.168.1.252):** ghi `xvr4108test.cameratrungthuc.com` vào mục NO-IP (Address `ddnsvn.cameratuson.com`, cổng 80). Khoảng 10 giây sau, tên miền chuyển online. Nhật ký máy chủ: `GET /nic/update host=dynupdate.no-ip.com ua=dhdev Update Client Linux/2.6 dahuatech.com -> 200`. Sau đó đã trả mục NO-IP về như cũ, so khớp từng dòng với bản sao lưu.

## 11. Bổ sung (chủ app duyệt 2026-12-09): đủ thông số DDNS, mạng đầu ghi, sửa chu kỳ và DNS
1. **Bỏ ô tài khoản/mật khẩu đầu ghi** trong hộp Cài DDNS: dùng tài khoản/mật khẩu đã nhập lúc quét. Chỉ khi đăng nhập đầu ghi lỗi mới hiện ô nhập lại (kèm nút Thử lại).
2. **Mỗi mục DDNS hiện đủ:** Bật/Tắt, loại, máy chủ:cổng, tên miền, tài khoản, mật khẩu (che, có 👁), **chu kỳ cập nhật** (`KeepAlive`, phút; struct `dwAlivePeriod` là giây), tên miền mặc định Dahua (mục Private), tình trạng trên máy chủ.
3. **So khớp tài khoản DDNS với máy chủ:** với mục trỏ tới tên miền thuộc tài khoản đang đăng nhập, hiện tài khoản/mật khẩu bên máy chủ (che, 👁, 📋 sao chép) và kết luận "Khớp" hoặc "Sai tài khoản/mật khẩu – đầu ghi sẽ bị từ chối (badauth)".
4. **Mạng của đầu ghi** (cấu hình `Network`): IP, mặt nạ, gateway, DNS1/DNS2, DHCP. Cảnh báo: DNS trống/0.0.0.0; gateway trống hoặc khác lớp mạng với IP. Nút **"Đặt DNS 8.8.8.8 / 8.8.4.4"** (hỏi xác nhận) ghi vào đầu ghi rồi đọc lại.
5. **UPnP** (cấu hình `UPnP`): bật/tắt và bảng cổng (dịch vụ, cổng trong → ngoài, bật/tắt). Cổng đóng khi kiểm tra port thì gợi ý mở NAT đúng cổng ngoài → IP:cổng trong.
6. **Chu kỳ cập nhật** của mục được ghi: chọn 1 / 5 / 10 / 30 phút ở bước ②, mặc định giữ nguyên giá trị đang có trên đầu ghi (không có thì 5).
