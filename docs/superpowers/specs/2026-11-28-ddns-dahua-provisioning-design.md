# Thiết kế: Cài DDNS cho đầu ghi Dahua ngay trong app, đồng bộ tài khoản cameratuson.com

Ngày: 2026-11-28 · Trạng thái: chờ duyệt

## 1. Mục đích và lý do

Nhiều đầu ghi Dahua đời cũ không xem/cấu hình được qua web, bắt buộc phải cài plugin riêng của Dahua trên máy tính. Thợ ở công trình vì thế rất khó cài DDNS cho khách.
Chủ app cũng đang vận hành hệ thống DDNS riêng (**CAMDDNS – Hệ thống DDNS của Cameratuson.com**).

Mục tiêu: thợ đứng trước đầu ghi, mở app, bấm **"Cài DDNS"** trên thẻ đầu ghi Dahua. App sẽ:
1. Đăng nhập tài khoản cameratuson.com (cùng tài khoản với web).
2. Tạo tên miền mới trên hệ thống DDNS, gần như không phải gõ.
3. Đăng nhập vào đầu ghi qua NetSDK (cổng 37777) và ghi cấu hình DDNS vào đầu ghi.
4. Kiểm tra lại từ ngoài internet: tên miền đã trỏ đúng IP chưa, port đầu ghi đã mở chưa.

Thành công = thợ cài xong DDNS cho một đầu ghi Dahua cũ trong khoảng 1–2 phút, không cần máy tính hay web, và tên miền xuất hiện ngay trong tài khoản trên web cameratuson.com.

## 2. Mục tiêu / Không làm / Điều cần tránh

**Làm trong đợt này (đã thống nhất: gợi ý 1, 2, 3):**
- G1. Đăng nhập tài khoản cameratuson.com bằng **Google** hoặc **tên đăng nhập/mật khẩu** (kể cả 2FA nếu tài khoản bật).
- G2. Tạo tên miền mới trong app, **tự điền sẵn** thông tin.
- G3. Ghi cấu hình DDNS vào đầu ghi **Dahua** qua NetSDK, rồi **tự kiểm tra** IP và port.

**Không làm đợt này (để đợt sau):**
- Hikvision và các hãng khác.
- Mã QR / tên miền trong biên bản bàn giao (gợi ý 4).
- Nhãn "🌐 DDNS" và trạng thái online trên thẻ thiết bị (gợi ý 5).
- Phương án dự phòng cài cấu hình lên modem (gợi ý 6). Đợt này chỉ cần **báo rõ** khi đầu ghi không hỗ trợ.
- Hiện gói tài khoản / hạn dùng (gợi ý 7). Đợt này chỉ cần **hiện nguyên văn lỗi** máy chủ trả về khi hết lượt.
- Quản lý, sửa, xoá tên miền có sẵn; chọn tên miền có sẵn để gán cho đầu ghi.
- Sửa máy chủ DDNS. **Không đụng vào mã nguồn máy chủ** (đã chọn cách A).
- Giao diện màn hình chính và khung mạng WAN: là việc riêng, không gộp vào đây.

**Điều cần tránh (dù chạy được vẫn coi là hỏng):**
- **Bắt buộc đăng nhập** mới dùng được app. Đăng nhập chỉ cần khi dùng tính năng DDNS; quét/cấu hình camera vẫn dùng bình thường khi chưa đăng nhập.
- Tạo tên miền trên máy chủ, nhưng ghi vào đầu ghi thất bại mà **không báo** thợ, để lại tên miền "mồ côi" không ai biết.
- Ghi đè cấu hình DDNS đang có trên đầu ghi mà **không hỏi**. Nếu đầu ghi đã bật DDNS khác, phải hiện cấu hình cũ và hỏi xác nhận.
- Lưu token đăng nhập, mật khẩu DDNS hoặc mật khẩu đầu ghi dạng chữ thường trong SharedPreferences hay log.
- Nút "Đăng nhập Google" hiện tại (chỉ chọn tài khoản trong máy) **không được** coi là đăng nhập DDNS.

## 3. Ràng buộc

- Máy chủ: **`https://ddns.cameratuson.com`** (FastAPI, đã kiểm tra trả lời được từ internet). Không dùng 192.168.1.50 trong app, vì thợ ở công trình không cùng mạng.
- Dùng **API hiện có**, không sửa máy chủ. Các API sẽ dùng (theo `/openapi.json`, xác thực `Authorization: Bearer <token>`):
  - `POST /api/auth/google-login` body `{credential}`: `credential` là **Google ID token**.
  - `POST /api/auth/login` body `{username, password, remember_me}`; nếu tài khoản có 2FA thì dùng tiếp `POST /api/auth/login/2fa` body `{ticket, code}`.
  - `GET /api/auth/me`, `POST /api/auth/logout`.
  - `GET /api/user/domains`: danh sách tên miền gốc (lấy `root_domain_id`).
  - `GET /api/user/my-ip`.
  - `POST /api/user/subdomains` body `SubdomainCreate {subdomain_prefix, root_domain_id, initial_ip, customer_name, customer_phone, device_model, notes, check_ports, customer_email}`, trả về `SubdomainOut` (có `full_domain`, `ddns_username`, `ddns_password`, `current_ip`, `status`).
  - `GET /api/user/subdomains/{id}/configs`: cấu hình router/đầu ghi; dùng để biết địa chỉ máy chủ cập nhật và kiểu giao thức nên đặt cho Dahua.
  - `GET /api/user/subdomains`: đọc lại `current_ip` để kiểm tra đầu ghi đã cập nhật chưa.
  - `POST /api/user/check-ports-batch` body `{host, ports[]}`: kiểm tra port từ máy chủ ở Việt Nam.
  - Máy chủ có các đường cập nhật kiểu DynDNS2: `/nic/update`, `/update`, `/dyndns/update`, `/api/v1/update`.
- **Google ID token:** máy chủ dùng Google client ID dạng web `756419043785-fn4g9oabkq4vsm8514q162ldjuur1pus.apps.googleusercontent.com` (lấy từ `/api/public/settings` → `google_client_id`). App xin ID token bằng **Credential Manager** (`GetGoogleIdOption`, `serverClientId` = client ID trên). **Việc chủ app phải làm:** tạo OAuth client loại **Android** trong cùng project Google Cloud, với package `com.scanipcamera.app` và SHA-1 của khoá ký (debug và release). Builder phải đưa ra SHA-1 cụ thể.
- App Android: Kotlin, Jetpack Compose Material 3, minSdk 24, targetSdk 35, đã có OkHttp 4.12 và Gson. Dahua NetSDK đã tích hợp (`DahuaNetSdkManager`: `login()`, `logout()`, và `SetDevConfig` đang dùng cho NTP).
- Kiến trúc hiện có: một `ScannerViewModel` lớn. Hộp thoại nằm trong `ui/components`. Thao tác cấu hình phải chạy qua `busy { }` để tạm dừng quét nền.
- Giao diện và thông báo đều bằng **tiếng Việt**.

## 4. Các cách đã cân nhắc

| Cách | Nội dung | Được | Mất |
|---|---|---|---|
| **A. App gọi thẳng API hiện có** ✅ | App tự ghép các bước: đăng nhập → tạo tên miền → NetSDK ghi đầu ghi → kiểm tra | Không sửa máy chủ, dùng ngay, tài khoản/tên miền chung 100% với web | App phải ghép nhiều bước; máy chủ đổi API thì app phải sửa theo |
| B. Thêm API riêng cho app trên máy chủ | Một API `/api/mobile/provision` làm trọn gói | App gọn, logic tập trung | Phải sửa và triển khai lại máy chủ đang phục vụ khách |
| C. Nhúng trang web vào app | Web lo tài khoản và tên miền, app chỉ ghi đầu ghi | Ít việc | Rời rạc, khó tự điền, Google thường chặn đăng nhập trong khung web |

**Chủ app đã chọn A.** Phần ghi vào đầu ghi chỉ có một cách hợp lý: **NetSDK qua cổng 37777**, vì đầu ghi cũ không có web/CGI.

## 5. Những phần đã quyết định

### 5.1 Đăng nhập (G1)
- Nơi đăng nhập: hộp thoại **"Tài khoản & Đồng bộ Google"** hiện có (`GoogleSyncDialog`) đổi thành **"Tài khoản CameraTuSon"**, có 2 lựa chọn: **[Đăng nhập Google]** và **[Tên đăng nhập + mật khẩu]**.
- Khi bấm "Cài DDNS" mà chưa đăng nhập: mở hộp thoại đăng nhập; đăng nhập xong thì quay lại đúng bước cài DDNS.
- Token được lưu mã hoá (Android Keystore / EncryptedSharedPreferences hoặc tương đương). Khi máy chủ trả 401 thì xoá token và yêu cầu đăng nhập lại.
- Hiện tên/email tài khoản đang đăng nhập, có nút **Đăng xuất**.
- Phần "chọn tài khoản Google trong máy" cũ dùng cho sao lưu Google Drive giữ nguyên, không trộn với đăng nhập DDNS.

### 5.2 Luồng "Cài DDNS" (G2 + G3)
Nút **"Cài DDNS"** nằm trong menu ⋮ của thẻ thiết bị, chỉ hiện với thiết bị Dahua (đầu ghi hoặc camera).

```
Bước 1 – Đầu ghi        Bước 2 – Tên miền          Bước 3 – Cài & kiểm tra
┌──────────────────┐   ┌───────────────────────┐   ┌──────────────────────────┐
│ DHI-XVR4108      │   │ Tên miền              │   │ ✓ Đăng nhập đầu ghi      │
│ 192.168.1.252    │   │ [nhaanhhung ] .cam…vn │   │ ✓ Tạo tên miền           │
│ Tài khoản [admin]│   │ ✓ Còn trống           │   │ ✓ Ghi cấu hình DDNS      │
│ Mật khẩu [•••••] │   │ Khách  [Anh Hùng   ]  │   │ ⏳ Chờ đầu ghi cập nhật IP│
│ DDNS hiện tại:   │   │ SĐT    [0912…      ]  │   │ Port từ internet:        │
│  Tắt             │   │ Model  DHI-XVR4108    │   │  37777 ✓  80 ✗  554 ✓    │
│      [Tiếp ›]    │   │ IP WAN 113.186.180.52 │   │  ⚠ Port 80 chưa mở: …    │
└──────────────────┘   │      [Tạo & cài ›]    │   └──────────────────────────┘
                       └───────────────────────┘
```

- **Bước 1:** dùng tài khoản/mật khẩu đầu ghi đang có trong app (ô admin/mật khẩu mặc định). Đăng nhập NetSDK, **đọc cấu hình DDNS hiện tại**. Nếu đầu ghi đang bật DDNS khác thì hiện ra và hỏi có ghi đè không.
- **Bước 2: tự điền sẵn:**
  - Tên miền gợi ý = tên khách hoặc tên dự án đang mở, bỏ dấu, chữ thường, chỉ gồm a-z 0-9 và gạch ngang. Không có thì dùng model + 4 ký tự cuối serial.
  - Tên miền gốc: mặc định chọn tên miền `is_primary`; nếu có nhiều thì cho chọn.
  - Khách / SĐT: lấy từ dự án (`SiteProject`) đang mở, nếu có.
  - Model = model quét được. IP ban đầu = IP WAN hiện tại.
  - Ghi chú = `SN:<serial>; MAC:<mac>; tạo từ app Scan IP`.
  - `check_ports` = các port của đầu ghi (SDK, HTTP, RTSP) để máy chủ tự theo dõi.
  - Báo "đã có người dùng" khi máy chủ trả lỗi trùng tên.
- **Bước 3: cài và kiểm tra (theo thứ tự, hiện từng dòng tiến độ):**
  1. Tạo tên miền trên máy chủ.
  2. Ghi DDNS vào đầu ghi qua NetSDK: bật DDNS, máy chủ, tên miền, tài khoản/mật khẩu DDNS lấy từ `SubdomainOut`.
  3. Chờ đầu ghi tự cập nhật: đọc lại `current_ip` của tên miền, tối đa khoảng 2 phút. Khớp IP WAN thì báo ✓.
  4. Gọi `check-ports-batch` với `full_domain` và các port của đầu ghi; hiện ✓/✗ từng port. Port đóng thì gợi ý mở NAT trên modem (dùng lại phần hướng dẫn trong `WanPortDialog` nếu hợp).
- **Khi lỗi giữa chừng:** nếu đã tạo tên miền mà ghi đầu ghi thất bại, **không tự xoá** tên miền. Hiện rõ "Đã tạo `xxx` nhưng chưa cài được vào đầu ghi: <lý do>", kèm nút **[Thử ghi lại]** và hiện tài khoản/mật khẩu DDNS để thợ có thể cài tay.
- **Tên miền đã tạo nhưng chưa ghi xong mà thợ đóng hộp thoại** *(quyết định của builder)*: khi mở "Cài DDNS", app gọi `GET /api/user/subdomains` và tìm tên miền có ghi chú chứa `SN:<serial>` hoặc `MAC:<mac>` của đầu ghi này. Nếu có thì hiện "Đầu ghi này đã có tên miền `xxx`" và cho **[Dùng lại & ghi vào đầu ghi]** thay vì tạo mới. Không cần lưu thêm gì trong máy, và không tạo tên miền thừa.
- **Đầu ghi không hỗ trợ máy chủ tuỳ chỉnh:** báo rõ "Đầu ghi này không cho nhập máy chủ DDNS riêng", hiện thông tin để cài lên modem bằng tay.

### 5.3 Vị trí code (đề xuất)
- `data/ddns/CamDdnsApi.kt`: gọi API bằng OkHttp + Gson, xử lý 401, lỗi tiếng Việt.
- `data/ddns/CamDdnsSession.kt`: lưu và đọc token mã hoá, trạng thái đăng nhập dạng `StateFlow`.
- `data/ddns/GoogleIdTokenHelper.kt`: Credential Manager → ID token.
- `DahuaNetSdkManager`: thêm `getDdnsConfig(...)` và `setDdnsConfig(...)`.
- `ui/components/DdnsSetupDialog.kt`: hộp thoại 3 bước ở trên.
- `ScannerViewModel`: state và hành động cho luồng DDNS, chạy trong `busy { }`.

## 6. Để builder tự quyết / tự tìm hiểu
- **Cấu trúc NetSDK cho DDNS** (vd `SDK_DEV_MULTI_DDNS_CFG`/`DH_DEV_MULTI_DDNS_CFG` qua `GetDevConfig/SetDevConfig`, hoặc `CFG_CMD_DDNS` qua `GetNewDevConfig/SetNewDevConfig` dạng JSON) và **kiểu DDNS nên chọn** trên Dahua (Dyndns/NO-IP/Private…) sao cho đầu ghi gọi đúng đường cập nhật DynDNS2 của máy chủ. Đọc `/configs` để lấy địa chỉ cập nhật. **Phải thử thật** trên đầu ghi DHI-XVR4108 (192.168.1.252) trong mạng của chủ app; ưu tiên cách chạy được cả với đầu ghi đời cũ.
- Định dạng JSON trả về của `/api/auth/login`, `/google-login`, `/configs`, `/check-ports-batch`, `/api/user/domains` (openapi không mô tả). Builder đăng nhập thử để xem. Nếu cần tài khoản thử thì hỏi chủ app.
- Thư viện lưu token mã hoá, cách chia nhỏ composable, thời gian chờ và số lần thử lại.
- Có thể cần xem mã nguồn máy chủ trên 192.168.1.50 nếu API không rõ; chủ app sẵn sàng cho xem.

### 6.1 Thử nghiệm trên đầu ghi thật *(quyết định của builder)*
Builder thử trực tiếp: máy tính phát triển và điện thoại thử (cắm adb) đều ở cùng mạng LAN 192.168.1.x với đầu ghi DHI-XVR4108. Làm trước một bước **thử nghiệm riêng** (một hàm debug hoặc test tay) để đọc/ghi DDNS bằng cả hai kiểu API NetSDK, xem cách nào chạy được, rồi mới làm luồng chính. Cài cả hai cách theo thứ tự ưu tiên: dùng cấu hình kiểu mới (JSON), lỗi thì lùi về kiểu cũ (struct), để chạy được trên nhiều đời firmware.

### 6.2 Khoá ký app *(quyết định của builder, chủ app chưa nói cách phát hành)*
Giả định phát hành bằng **file APK** (không qua Google Play). Tạo một khoá ký release riêng (keystore ngoài repo, không commit; mật khẩu để trong `local.properties`), cấu hình `signingConfigs.release` đọc từ đó, và đưa SHA-1 của cả khoá debug lẫn khoá release cho chủ app khai báo với Google. Nếu sau này lên Google Play thì thêm SHA-1 của Play App Signing.

## 7. Việc chủ app phải làm
- Tạo OAuth client **Android** trong Google Cloud (project chứa client ID web ở trên): package `com.scanipcamera.app` + SHA-1 builder đưa ra.
- Cung cấp một tài khoản thử trên cameratuson.com, nếu builder cần.

## Phụ lục A – Kết quả thử nghiệm (2026-11-28)

### A.1 Đầu ghi DHI-XVR4108 (192.168.1.252), NetSDK
- Đăng nhập `LoginWithHighLevelSecurity` thành công.
- **Cả hai cách đều chạy:**
  - `GetNewDevConfig(handle, "DDNS", -1, char[64K], ...)` trả JSON `{"params":{"table":[...]}}`. Mỗi phần tử có `Address, DefaultHostName{Enable,HostName}, EmailAddress, Enable, HostName, KeepAlive, Name, Password, Port, Protocol, UserName`.
  - `GetDevConfig(SDK_DEV_MULTI_DDNS=12, SDKDEV_MULTI_DDNS_CFG)` trả 4 mục (`szServerType`, `szServerIp`, `dwServerPort`, `szDomainName`, `szUserName`, `szUserPsw`, `bEnable`, `dwAlivePeriod`=300 giây).
- Đầu ghi có **4 kiểu cố định** (không thêm/xoá được mục): `Private DDNS` (Dahua, www.dahuaddns.com:12366), `Dyndns DDNS`, `NO-IP DDNS`, `CN99 DDNS`. **Ba kiểu sau cho sửa Address (máy chủ) và Port.** Có thể bật nhiều mục cùng lúc.
- Đầu ghi này **đang dùng thật hệ thống DDNS của chủ app**:
  - `Dyndns DDNS`: Address=`cameratrungthuc.com`:80, HostName=`backhoahuong`, UserName=`backhoahuong`, **bật**.
  - `NO-IP DDNS`: Address=`cameratuson.com`:80, HostName=`thangbeo1`, tắt.
  - `CN99 DDNS`: Address=`cameratuson.com`:80, HostName=`thangbeo3`, **bật**.
  - Kết luận: cách cài thông dụng hiện nay là Address = **tên miền gốc**, HostName = **prefix** (không phải tên đầy đủ), UserName = ddns_username.
- `http://cameratuson.com/nic/update` và `http://cameratrungthuc.com/nic/update` đều trả `badauth` (401), tức là tên miền gốc cũng là điểm nhận cập nhật kiểu DynDNS2.
- `GET /api/public/lookup?domain=<fqdn>` (không cần đăng nhập) trả `{"domain","status","minutes_since_update"}`. `backhoahuong.cameratrungthuc.com` đang **offline, 1487 phút chưa cập nhật**, nên cách HostName=prefix **chưa được chứng minh là chạy**; cần xem mã máy chủ hoặc `/configs`.

### A.2 API máy chủ (đọc mã nguồn trong container `ddns_server` trên 192.168.1.50, chỉ đọc)
- **Đăng nhập** `POST /api/auth/login {username, password, remember_me}`: `username` nhận cả username lẫn email. Thành công → `{"access_token","token_type":"bearer","role","username"}`. Có 2FA → `{"need_2fa":true,"ticket","username"}`, sau đó `POST /api/auth/login/2fa {ticket, code}` → cùng dạng thành công (vé hết hạn sau 5 phút). Sai → 401 `{"detail":"Tên đăng nhập hoặc mật khẩu không chính xác"}`; bị khoá → 403.
- **Google** `POST /api/auth/google-login {credential}`: máy chủ kiểm ID token qua `oauth2.googleapis.com/tokeninfo`, yêu cầu `aud == google_client_id` (client web), `email_verified`. Chưa có tài khoản thì **tự tạo** theo email. Phản hồi cùng dạng như đăng nhập (token 30 ngày). Tài khoản tạo bằng Google có mật khẩu ngẫu nhiên, nên **không đăng nhập mật khẩu được**. Đó là lý do tài khoản thử bị 401.
- **Xác thực API:** `Authorization: Bearer <access_token>` (JWT). 401 `detail` = "Chưa đăng nhập hoặc phiên làm việc đã hết hạn" / "Token không hợp lệ…".
- `GET /api/auth/me` → `UserOut {id, username, email, full_name, role, plan_code, plan_expires_at, totp_enabled, subdomain_count, …}`.
- `GET /api/user/domains` → `[RootDomainOut {id, domain, is_primary, is_active, …}]` (các tên miền gốc người dùng được tạo).
- `POST /api/user/subdomains` → `SubdomainOut` (có `ddns_username`, `ddns_password`). Lỗi: 403 hết hạn ("Tài khoản đã hết hạn…") hoặc hết hạn mức ("Hạng X cho N tên miền…"); 400 sai định dạng prefix (`^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$`); 400 trùng ("Tên miền 'x' đã được đăng ký bởi người khác"). `initial_ip` rỗng → `0.0.0.0`. `check_ports` là chuỗi cổng.
- `GET /api/user/subdomains/{id}/configs` → `{full_domain, subdomain_prefix, hostname, username, token (= mật khẩu DDNS), server_address (tên miền gốc chính), available_domains, ddns_type: "DynDNS hoặc No-IP", …}`.
- `POST /api/user/check-ports-batch {host, ports}` → `{host, target_ip, results:[{port, service, is_open, latency_ms, …}]}`. Có giới hạn tần suất; quá nhanh → lỗi `detail` "Bạn kiểm tra quá nhanh…".
- **Đường cập nhật** `/nic/update`: Basic auth `<prefix | ddns_username | chủ> : <ddns_password | token/mật khẩu chủ>`. `hostname` khớp **tên đầy đủ**, hoặc prefix nếu không trùng giữa các tên miền gốc (trùng → `notfqdn`). Không gửi `myip` thì lấy IP nguồn.

### A.3 Quyết định từ thử nghiệm
- Ghi vào mục **`Dyndns DDNS`** của đầu ghi: `Enable=true`, `Address = configs.server_address`, `Port = 80`, `HostName = full_domain` (đầy đủ, tránh `notfqdn`), `UserName = configs.username`, `Password = configs.token`. Không đụng các mục khác (Private/NO-IP/CN99) **trừ khi** chúng đang bật và trỏ tới cùng `full_domain`.
- Nếu mục Dyndns đang bật với tên khác thì đó là "DDNS đang dùng" → hỏi ghi đè (spec §5.2).
- Ưu tiên API JSON (`GetNewDevConfig/SetNewDevConfig "DDNS"`); lỗi thì dùng struct `SDK_DEV_MULTI_DDNS` (`szServerType == "Dyndns DDNS"`).
- Tài khoản thử chủ app đưa là tài khoản Google, nên **kiểm tra API thật phải qua đăng nhập Google trên điện thoại** (cần OAuth client Android, Task 7/9). Task 3 dùng MockWebServer với các mẫu ở trên.

### A.4 Khoá ký và Google (Task 7)
- Khoá release: `C:\Users\AdminPC\keystores\scanip-release.jks` (alias `scanip`), mật khẩu trong `local.properties` (không commit). **Chủ app phải sao lưu file này và mật khẩu.**
- SHA-1 debug: `78:E6:24:EE:80:F4:01:B9:47:75:88:B8:4F:5B:49:D5:01:81:C4:27`
- SHA-1 release: `22:41:43:BE:E6:17:0F:5C:B9:EC:EE:03:20:23:4C:D1:96:E0:5B:EC`
- Việc chủ app làm: Google Cloud Console → project chứa client web `756419043785-…` → APIs & Services → Credentials → Create credentials → OAuth client ID → loại **Android**, package `com.scanipcamera.app`, SHA-1 như trên (tạo 2 client: debug và release).

### A.5 Chạy thật từ đầu đến cuối (Task 9, 2026-12-09)
- Máy: Redmi M2103K19G (Android 13), đầu ghi DHI-XVR4108C-S2 192.168.1.252, NetSDK V3.061.0000002 (17/11/2026).
- Google Cloud project "Linux VM": đã tạo OAuth client Android `ScanIP Android (debug)` và `ScanIP Android (release)` cho `com.scanipcamera.app`. Màn hình đồng ý OAuth đang ở chế độ **Testing**; đăng nhập Google vẫn chạy. Tên miền thử `xvr4108test` được tạo dưới tài khoản vantrungpclaptop@gmail.com (gói free), không phải toanthangts.
- Kết quả: tạo `xvr4108test.cameratrungthuc.com` → ghi mục Dyndns (Address `ddnsvn.cameratuson.com`) → đầu ghi báo IP 14.171.31.105 trong < 1 phút → cổng 37777/8089/554 mở. Mở lại hộp thoại: nhận ra tên miền cũ, có nút dùng lại. Sau thử nghiệm đã ghi trả cấu hình DDNS cũ (`toanthangts`), so khớp từng dòng với bản sao lưu.
- Lỗi tìm thấy khi chạy thật và đã sửa:
  1. R8 bỏ tham số kiểu của `TypeToken` → Gson báo "TypeToken must be created with a type argument" (cả debug và release). Thêm luật keep TypeToken trong `proguard-rules.pro`.
  2. Điện thoại đi IPv6 nên `/api/user/my-ip` trả `ip:null, needs_client_v4:true` → `initial_ip` thành 0.0.0.0. App giờ hỏi `api4.ipify.org` như trang web (`client-ip.js`).
  3. Kiểm tra port bằng tên miền ngay sau khi tạo bị DNS còn nhớ 0.0.0.0 → máy chủ từ chối ("chỉ IP công cộng"). App giờ kiểm tra bằng IP đầu ghi vừa báo về (lùi về tên miền nếu hết giờ chờ IP).
