# Thiết kế Tối ưu Giao diện Chuyên nghiệp, Khắc phục lỗi IP điện thoại & Nâng cấp Xem trực tiếp RTSP đa năng

## 1. Mục đích & Bối cảnh (Intent & Why)
Người dùng phản ánh 3 vấn đề lớn trong trải nghiệm sử dụng ứng dụng **ScanIPCamera**:
1. **Lỗi nhận diện IP điện thoại:** Khi quét mạng, địa chỉ IP của chính điện thoại người dùng bị nhận diện thành "Camera Dahua" với đầy đủ trình điều khiển Dahua.
2. **Trải nghiệm xem trực tiếp bị ẩn và hạn chế:** Để xem trực tiếp, người dùng phải bấm vào nhãn cổng dịch vụ `RTSP:554` (rất khó thấy và phản trực giác UX). Hơn nữa, tính năng xem trực tiếp trước đây chỉ mở được cho thiết bị Dahua (qua NetSDK), còn các thiết bị khác (Hikvision, Tiandy, Uniview, ONVIF...) chỉ hiện danh sách link text để copy hoặc mở app ngoài.
3. **Giao diện bị đè chồng, chật chội, thiếu chuyên nghiệp:** Header màn hình chính nhồi nhét quá nhiều lớp (tài khoản, 4 nút toolbar, 2 banner cảnh báo, network dashboard, search bar, author bar...), chiếm tới 60-70% màn hình. Thẻ thiết bị (`DeviceCard`) ép chữ vào 3 dòng bé xíu (7.5-9sp), không có thanh nút thao tác rõ ràng.

Dự án cần một đợt nâng cấp toàn diện: sửa lỗi dội gói tin IP máy, bổ sung thương hiệu **Tiandy**, thiết kế lại thẻ thiết bị chuyên nghiệp với nút **"▶ Xem trực tiếp"** độc lập, và xây dựng trình xem trực tiếp đa năng hỗ trợ phát **Luồng RTSP** chuẩn cho mọi hãng camera.

---

## 2. Mục tiêu (Goals, Non-Goals, Anti-Goals)

### Goals:
- **Khắc phục triệt để lỗi IP điện thoại:**
  - Trong `DahuaDiscoveryScanner`: Bỏ qua các gói tin broadcast loopback/echo (`client.search`, `DHDiscover.search`).
  - Trong `DeviceScannerManager` & `SubnetIpScanner`: Bỏ qua địa chỉ IP của chính điện thoại (`wifiInfo.ipAddress` / `localhost`), không cho phép thêm vào danh sách camera.
- **Bổ sung nhận diện thương hiệu TIANDY:**
  - Thêm `TIANDY` vào `DeviceBrand.kt` (nhận diện MAC OUI `00:0B:46`, `68:4C:64`, `70:B1:4E`, `BC:B2:7D`, `E8:86:1B` và tiền tố model `TC-C`, `TC-R`, `TC-N`).
  - Bổ sung cấu trúc luồng RTSP Tiandy vào `RtspHelper.kt`.
- **Thiết kế lại Thẻ thiết bị (`DeviceCard.kt`):**
  - Layout thông thoáng, phân cấp rõ ràng (Header hãng & trạng thái $\rightarrow$ Thông số IP & MAC $\rightarrow$ Thanh nút thao tác chuyên nghiệp).
  - Thêm nút chính **"▶ Xem trực tiếp"** nổi bật trên mỗi thẻ camera.
  - Thêm các nút thao tác chuẩn: **"⚡ Đổi IP"**, **"🕒 Xem lại"** (cho Dahua/NVR), **"⚙ Thêm..."** (mở menu tùy chọn: Reboot, Ping chẩn đoán, Cài đặt thông số).
- **Trình xem trực tiếp Đa năng (`UniversalLivePlayerDialog.kt`):**
  - Xem trực tiếp video cho **TẤT CẢ các hãng camera** (Hikvision, Tiandy, Dahua, EZVIZ, IMOU, Uniview, Xiongmai, ONVIF).
  - Tích hợp trình phát video luồng **RTSP** nội mạng (qua Android MediaPlayer/VideoView) với chuyển đổi Luồng chính (Main HD) / Luồng phụ (Sub SD mượt mà).
  - Đối với thiết bị Dahua, hỗ trợ chuyển đổi giữa chế độ **NetSDK (H.265/PTZ)** và **Luồng RTSP**.
  - Tích hợp các nút điều khiển chuyên nghiệp: Chụp ảnh (Snapshot), Tải lại (Reconnect), Xem bằng VLC ngoài nếu cần, và Phóng to toàn màn hình.
- **Tinh gọn Header màn hình chính (`ScannerScreen.kt`):**
  - Tối ưu không gian dọc, gom các chức năng phụ vào dạng Card gọn gàng hoặc Popup, tăng diện tích hiển thị danh sách thiết bị từ 30% lên 75% màn hình.

### Non-Goals:
- Không loại bỏ tính năng NetSDK đang chạy tốt của Dahua; thay vào đó tích hợp song song cả NetSDK lẫn RTSP.
- Không can thiệp vào các logic nghiệp vụ backend đã ổn định (SADP, DHIP, ARP table).

### Anti-Goals:
- Không để các nút bấm bị tràn viền (overflow) hoặc đè chữ lên nhau trên màn hình điện thoại tỷ lệ nhỏ.
- Không để xảy ra crash khi phát RTSP từ các camera có codec đặc thù (luôn có cơ chế xử lý lỗi và fallback sang luồng phụ / mở app ngoài).

---

## 3. Các ràng buộc (Constraints)
- Nền tảng: Android (Jetpack Compose Material 3).
- Không thêm các thư viện bên thứ 3 cồng kềnh làm phình APK (sử dụng Android MediaPlayer/VideoView native để phát RTSP kết hợp Intent app ngoài).

---

## 4. Các phương án & Lựa chọn (Approaches)

### Về Trình xem trực tiếp (Live Player):
- **Phương án 1 (Đã chọn): Trình xem trực tiếp Universal tích hợp Native VideoView/RTSP + Dahua NetSDK**
  - Hỗ trợ phát RTSP chuẩn cho mọi hãng (Hikvision, Tiandy, Uniview, Dahua, ONVIF...) sử dụng `AndroidView` với `VideoView/SurfaceView`.
  - Giữ nguyên sức mạnh NetSDK cho Dahua khi cần PTZ/đàm thoại 2 chiều.
  - *Ưu điểm:* Nhẹ, không phình to APK, chạy ngay lập tức trên 100% dòng máy Android mà không cần cài thêm dependencies phức tạp.
- **Phương án 2: Bắt buộc cài đặt thư viện VLC (libvlc-all) dung lượng 80MB+**
  - *Nhược điểm:* Quá nặng, vi phạm mục tiêu tối ưu dung lượng của dự án (vốn vừa giảm từ 215MB xuống 59MB).

### Về Bố cục Thẻ thiết bị (`DeviceCard`):
- **Phương án 1 (Đã chọn): Bố cục 3 tầng hiện đại chuẩn CCTV Pro Tool**
  - Tầng 1: STT, Logo Hãng (Badge), Model rõ nét, Trạng thái (Online/Lệch IP/Chưa active).
  - Tầng 2: Địa chỉ IP font monospace to rõ, nút copy MAC và Serial nhanh.
  - Tầng 3: Thanh công cụ nút bấm độc lập: `[▶ Xem trực tiếp]` (xanh lá/xanh dương nổi bật), `[⚡ Đổi IP]`, `[🕒 Xem lại]` (nếu là Dahua/NVR), `[⋮ Thêm]`.
  - *Ưu điểm:* Dễ dùng bằng 1 tay, rõ ràng, không còn tình trạng "bấm mò" vào chữ IP hay nhãn RTSP.

---

## 5. Kế hoạch triển khai (Implementation Breakdown)
1. **Sửa lỗi IP điện thoại:**
   - Cập nhật `DahuaDiscoveryScanner.kt` lọc bỏ `client.search` và `DHDiscover.search`.
   - Cập nhật `DeviceScannerManager.kt` và `SubnetIpScanner.kt` bỏ qua IP máy điện thoại.
2. **Thêm thương hiệu Tiandy:**
   - Cập nhật `DeviceBrand.kt` và `RtspHelper.kt`.
3. **Xây dựng `UniversalLivePlayerDialog.kt`:**
   - Khung hình xem video tỷ lệ 16:9 với VideoView phát RTSP.
   - Hỗ trợ đổi luồng Main/Sub, chụp ảnh, mở VLC, và tích hợp Dahua NetSDK.
4. **Thiết kế lại `DeviceCard.kt`:**
   - Bố cục 3 tầng thông thoáng, nút "Xem trực tiếp" độc lập.
5. **Tối ưu hóa `ScannerScreen.kt`:**
   - Tinh gọn Header, đưa nút xem trực tiếp vào ViewModel / Screen state.
6. **Xác minh và kiểm thử:**
   - Kiểm tra giao diện hiển thị, đảm bảo không còn IP máy điện thoại và không bị tràn layout.
