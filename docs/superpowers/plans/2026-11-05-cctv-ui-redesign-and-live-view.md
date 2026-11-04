# Kế hoạch Triển khai: Tối ưu Giao diện Chuyên nghiệp, Sửa lỗi IP điện thoại & Trình xem RTSP Đa năng

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Khắc phục triệt để lỗi IP điện thoại bị nhận diện là Dahua, bổ sung thương hiệu Tiandy, thiết kế lại thẻ thiết bị chuyên nghiệp với nút xem trực tiếp độc lập, và xây dựng trình xem trực tiếp đa năng qua luồng RTSP cho mọi hãng camera.

**Architecture:** 
1. Lọc bỏ các gói tin broadcast loopback và loại trừ IP của chính điện thoại trong các module quét.
2. Thêm enum `TIANDY` vào `DeviceBrand.kt` và cấu hình RTSP vào `RtspHelper.kt`.
3. Xây dựng `UniversalLivePlayerDialog.kt` sử dụng native `VideoView` để phát luồng RTSP nội mạng cho mọi hãng, đồng thời tích hợp `DahuaLivePlayerManager` khi xem thiết bị Dahua.
4. Tái cấu trúc `DeviceCard.kt` sang layout 3 tầng thông thoáng với thanh nút bấm rõ ràng (Xem trực tiếp, Đổi IP, Xem lại, Thêm...).
5. Tinh gọn Header trong `ScannerScreen.kt` để giải phóng không gian màn hình.

**Tech Stack:** Android, Kotlin, Jetpack Compose Material 3, Android VideoView / MediaPlayer (RTSP), Dahua NetSDK.

**Spec:** [docs/superpowers/specs/2026-11-05-cctv-ui-redesign-and-live-view.md](file:///D:/MaNguon/IPScan/docs/superpowers/specs/2026-11-05-cctv-ui-redesign-and-live-view.md)

## Global Constraints
- Giao diện không được đè chồng chữ, không tràn nút bấm trên màn hình nhỏ.
- IP của điện thoại không bao giờ được phép xuất hiện trong danh sách thiết bị.
- Nút "▶ Xem trực tiếp" phải hiển thị trên từng thẻ camera và mở trình phát video thực sự.

---

### Task 1: Khắc phục triệt để lỗi IP điện thoại bị nhận diện là Camera Dahua

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/data/scanner/DahuaDiscoveryScanner.kt`
- Modify: `app/src/main/java/com/scanipcamera/app/data/scanner/DeviceScannerManager.kt`
- Modify: `app/src/main/java/com/scanipcamera/app/data/scanner/SubnetIpScanner.kt`

- [ ] **Step 1: Cập nhật `DahuaDiscoveryScanner.kt`**
  - Trong `parseDahuaPacket`, kiểm tra `method`: nếu chứa `client.search` hoặc `DHDiscover.search`, lập tức trả về `null` (loại bỏ gói tin gửi đi bị dội ngược).
  - Yêu cầu gói tin hợp lệ phải có thông tin thiết bị thực sự (có MAC hoặc Serial hoặc DeviceType hoặc Result hợp lệ).
- [ ] **Step 2: Cập nhật `DeviceScannerManager.kt`**
  - Trong `addOrUpdateDevice`: Lấy danh sách IP local của điện thoại (qua `networkUtils.getLocalIpAddress()` và `_wifiInfo.value.ipAddress`). Nếu `device.ipv4Address` trùng với IP của máy điện thoại hoặc `127.0.0.1`, lập tức bỏ qua (`return`).
- [ ] **Step 3: Cập nhật `SubnetIpScanner.kt`**
  - Trong `scanSubnet`: Nếu `targetIp == localIp`, bỏ qua không probe chính máy mình (`if (targetIp == localIp) return@launch`).
- [ ] **Step 4: Commit**
  `git commit -m "fix(scanner): eliminate phone self-ip detection and Dahua broadcast loopback"`

---

### Task 2: Bổ sung Thương hiệu Tiandy vào Mã nguồn

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/data/model/DeviceBrand.kt`
- Modify: `app/src/main/java/com/scanipcamera/app/data/model/RtspHelper.kt`

- [ ] **Step 1: Cập nhật `DeviceBrand.kt`**
  - Thêm `TIANDY("Tiandy", Color(0xFF0D9488))` vào `DeviceBrand`.
  - Nhận diện `fromModelOrVendor`: chứa `tiandy`, `tc-c`, `tc-r`, `tc-n`.
  - Nhận diện `fromMacAddress`: các dải OUI Tiandy: `00:0B:46`, `68:4C:64`, `70:B1:4E`, `BC:B2:7D`, `E8:86:1B`.
- [ ] **Step 2: Cập nhật `RtspHelper.kt`**
  - Thêm mẫu luồng RTSP Tiandy:
    - Luồng chính: `rtsp://$auth$ip:$port/video1` (hoặc `live/ch0`)
    - Luồng phụ: `rtsp://$auth$ip:$port/video2`
- [ ] **Step 3: Commit**
  `git commit -m "feat(brand): add Tiandy camera brand recognition and RTSP stream templates"`

---

### Task 3: Xây dựng Trình xem trực tiếp Đa năng (`UniversalLivePlayerDialog.kt`)

**Files:**
- Create: `app/src/main/java/com/scanipcamera/app/ui/components/UniversalLivePlayerDialog.kt`

- [ ] **Step 1: Thiết kế giao diện trình phát Video 16:9**
  - Tích hợp `AndroidView` nhúng `VideoView` phát luồng RTSP nội mạng với xử lý sự kiện `onPrepared`, `onError`.
  - Hỗ trợ camera Dahua: nút chuyển đổi linh hoạt giữa chế độ "Luồng RTSP" và "Dahua NetSDK (H.265/PTZ)".
  - Hỗ trợ đổi Luồng chính (Main) / Luồng phụ (Sub) mượt mà.
  - Các công cụ điều khiển: Nút Chụp ảnh Snapshot, Nút Tải lại (Reconnect), Nút mở bằng ứng dụng ngoài (VLC/MX Player), Nút phóng to toàn màn hình.
  - Tự động lấy tài khoản/mật khẩu mặc định hoặc cho phép nhập nhanh.
- [ ] **Step 2: Commit**
  `git commit -m "feat(player): implement UniversalLivePlayerDialog with RTSP and NetSDK support"`

---

### Task 4: Thiết kế lại Thẻ Thiết bị (`DeviceCard.kt`)

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/ui/components/DeviceCard.kt`

- [ ] **Step 1: Tái cấu trúc layout 3 tầng chuẩn CCTV Pro Tool**
  - **Tầng 1 (Header):** STT + Badge thương hiệu + Tên Model to rõ + Badge trạng thái (Online, Lệch dải IP, Chưa kích hoạt).
  - **Tầng 2 (Thông số mạng):** Địa chỉ IP to bản nổi bật (Font Monospace 14sp đậm) kèm nhãn MAC và S/N có thể bấm 1 chạm để sao chép; Các cổng dịch vụ mở (Web, RTSP, SDK).
  - **Tầng 3 (Thanh thao tác Action Bar độc lập):**
    - Nút **[ ▶ Xem trực tiếp ]** (Màu xanh nổi bật, có icon video).
    - Nút **[ ⚡ Đổi IP ]** (Kèm chỉ báo nếu lệch dải mạng).
    - Nút **[ 🕒 Xem lại ]** (Hiển thị cho Dahua / Đầu ghi hình).
    - Nút **[ ⋮ Thêm ]** (Dropdown menu: Khởi động lại, Ping chẩn đoán, Cài đặt thông số, Sao chép RTSP).
- [ ] **Step 2: Đảm bảo không bị tràn hay đè chữ trên mọi kích thước màn hình**
- [ ] **Step 3: Commit**
  `git commit -m "feat(ui): redesign DeviceCard with modern 3-tier layout and dedicated live view action"`

---

### Task 5: Tinh gọn Giao diện Màn hình chính (`ScannerScreen.kt`)

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/ui/screens/ScannerScreen.kt`

- [ ] **Step 1: Tinh gọn Header & Thanh công cụ**
  - Tối ưu chiều cao của phần nhập thông tin và các thanh cảnh báo, đảm bảo danh sách thiết bị chiếm tối đa không gian màn hình.
  - Bổ sung chip lọc hãng có thêm **Tiandy**.
  - Kết nối nút "▶ Xem trực tiếp" trên `DeviceCard` mở trực tiếp `UniversalLivePlayerDialog`.
- [ ] **Step 2: Commit**
  `git commit -m "feat(ui): optimize ScannerScreen header and integrate UniversalLivePlayerDialog"`

---

### Task 6: Kiểm tra Tổng thể & Bàn giao

- [ ] **Step 1: Kiểm tra git status & diff**
- [ ] **Step 2: Kiểm tra biên dịch**
- [ ] **Step 3: Báo cáo kết quả hoàn thành**
