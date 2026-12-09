# Quản lý tên miền DDNS trong app – Giai đoạn 1 – Thiết kế

Ngày: 2026-12-10 · Chủ app duyệt ("ok sửa đi") · Nhánh `feature/ddns-domains` (nối tiếp `feature/scan-speed-device-card`)

## 1. Vì sao
Thợ muốn làm trong app những việc đang phải làm trên web ddns.cameratuson.com, và muốn **tạo sẵn tên miền ở văn phòng, ra công trình chọn đầu ghi/camera rồi gắn vào tên miền chưa nhận IP**.

## 2. Phạm vi giai đoạn 1
1. Màn hình **"Tên miền của tôi"**: danh sách tên miền của tài khoản; lọc Tất cả / Online / Offline / Chưa nhận IP / Sắp hết hạn; tìm theo tên miền, khách, SĐT; nút **Tạo tên miền** (không cần thiết bị).
2. **Chi tiết tên miền**, 4 thẻ:
   - *Tổng quan*: trạng thái + thông điệp máy chủ, IP hiện tại/trước, lần cập nhật, cổng theo dõi, nút Kiểm tra cổng, nút **Gắn vào thiết bị** (khi chưa nhận IP), nút Xoá (xác nhận).
   - *Khách hàng & hạn*: tên, SĐT, dòng đầu ghi, ghi chú, email khách (Lưu); **hạn sử dụng của khách**: +1/+3/+6/+12 tháng, chọn ngày, bỏ hạn; lịch sử gia hạn.
   - *Thông báo*: bật/tắt báo email cho chủ, cho khách; Telegram cho chủ/khách (chỉ bật/tắt; liên kết Telegram làm ở giai đoạn 2).
   - *Nhật ký*: mất kết nối 7/30 ngày (số lần, tổng thời gian, lần lâu nhất, danh sách), gần đây (đang mất / mất rồi có lại / đổi IP), nhật ký cập nhật IP của tên miền.
3. **Gắn tên miền vào thiết bị** (Dahua/Imou/KBVision):
   - Trong hộp Cài DDNS: mục **"Tên miền chưa nhận IP"** liệt kê tên miền `health_status = waiting`, chọn một cái → ghi vào đầu ghi như "Dùng lại".
   - Từ chi tiết tên miền: **Gắn vào thiết bị** → chọn thiết bị Dahua đang quét được → mở hộp Cài DDNS với tên miền đã chọn sẵn.
   - Gắn xong: ghi số serial/MAC vào ghi chú tên miền (`PUT /info notes`) để lần sau app nhận ra.
4. Không làm (giai đoạn 2): tài khoản khách, đổi mật khẩu DDNS, chuyển nhượng/chia sẻ, liên kết Telegram, Hikvision.

## 3. API máy chủ dùng (đã đọc mã nguồn, không sửa máy chủ)
- `GET /api/user/subdomains` → `SubdomainOut` (thêm các trường: `health_status` online/warning/offline/waiting/untracked, `health_message`, `customer_name/phone/email`, `device_model`, `check_ports`, `created_at`, `previous_ip`, `ip_changed_at`, `notify_owner_email/tg`, `notify_cust_email/tg`, `customer_expires_at`, `customer_expiry_status`, `customer_days_left`, `expires_at`, `root_domain.domain`).
- `PUT /api/user/subdomain/{id}/info` (`customer_name, customer_phone, device_model, notes, check_ports, customer_email, notify_*`).
- `PUT /api/user/subdomain/{id}/customer-expiry` (`months` 1..60 | `date` YYYY-MM-DD | `clear`); lỗi 400 có `detail` tiếng Việt (vd vượt hạn gói); `GET …/customer-expiry/history` → `[{at, by, detail}]`.
- `GET …/outages?days=7|30` → `{tracked, days, count, total, longest{duration,start}, items[{start,end,ongoing,duration}], message?}`.
- `GET …/recent?limit=10` → `{tracked, items[{kind: ongoing|outage|ip, start?, end?, duration?, at?, old?, new?}]}`.
- `GET /api/user/logs` → 50 dòng `IpLogOut{subdomain_id, old_ip, new_ip, client_ip, user_agent, status, message, created_at}` (lọc theo tên miền ở app).
- `POST …/check-ports`, `DELETE /api/user/subdomains/{id}`.

## 4. Kiến trúc
- `CamDdnsApi`: thêm các hàm trên; model mới `OutageSummary`, `RecentEvent`, `IpLogEntry`, `ExpiryHistoryEntry`, `SubdomainInfoUpdate`.
- `DomainsViewModel` (AndroidViewModel riêng, dùng `ddnsSession` của `ScanCamApp`), hàm thuần `filterDomains`, `domainStatusText`, `customerExpiryText` để test.
- UI: `DomainsScreen.kt` (hộp toàn màn hình: danh sách + chi tiết), mở từ hộp Tài khoản ("Tên miền của tôi") và từ thanh tiêu đề.
- `DdnsProvisioner.inspect` trả thêm `waiting: List<Subdomain>`; `provision` với `reuse` cập nhật ghi chú nếu chưa khớp thiết bị.

## 5. Kiểm thử
- Unit: phân tích các phản hồi API (MockWebServer), lọc/hiển thị, cập nhật ghi chú khi gắn.
- Máy thật: mở danh sách (tài khoản toanthangts, 6 tên miền), xem chi tiết/nhật ký; **không** gia hạn/xoá/sửa tên miền thật khi chưa hỏi chủ app; gắn thử chỉ với tên miền thử khi được cho phép.
