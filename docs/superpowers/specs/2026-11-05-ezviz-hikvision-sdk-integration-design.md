# Thiết kế Tích hợp EZVIZ & Hikvision Mobile SDK (EZOpenSDK v5.7) vào ScanIPCamera

## 1. Mục đích & Bối cảnh (Intent & Why)
Hiện tại ứng dụng **ScanIPCamera** đã hỗ trợ xem trực tiếp và phát lại qua Dahua NetSDK native (`INetSDK.jar`, `IPlaySDK.jar`, `libnetsdk.so`...), nhưng đối với các thiết bị **Hikvision** và **EZVIZ**, ứng dụng mới chỉ hỗ trợ dò quét mạng (SADP/ONVIF) và trích xuất đường dẫn RTSP mà chưa có tầng SDK chuyên dụng để kết nối và giải mã trực tiếp.

Người dùng cung cấp gói SDK chính thức **EZOpenSDK v5.7** (build 20231221) tại đường dẫn:
`C:\Users\AdminPC\Downloads\Android_v5.7_build20231221\android_EZOpenSDK_v5.7_build20231221`

Mục tiêu là trích xuất và tích hợp các thư viện native `.so` cốt lõi và các thư viện Java/Kotlin cần thiết vào dự án để hỗ trợ khởi tạo SDK, quản lý thiết bị và xem trực tiếp cho Hikvision / EZVIZ.

---

## 2. Mục tiêu (Goals, Non-Goals, Anti-Goals)

### Goals:
- Trích xuất các thư viện `.so` lõi kiến trúc `arm64-v8a` từ `EzvizSDK-Demo.apk` vào thư mục `app/src/main/jniLibs/arm64-v8a/`.
- Sao chép tệp `wificonfig.jar` (SmartConfig/AP provisioning cho EZVIZ/Hikvision) từ `app-common/libs/` vào `app/libs/`.
- Thêm dependency `io.github.ezviz-open:ezviz-sdk:5.7` cùng các phụ thuộc đi kèm (`okhttp`, `gson`) vào `app/build.gradle.kts`.
- Xây dựng lớp quản lý `HikvisionEzvizSdkManager.kt` chịu trách nhiệm khởi tạo `EZOpenSDK` trong `ScanCamApp.kt` một cách an toàn, không gây crash ứng dụng nếu thiếu cấu hình AppKey.
- Bổ sung file `gradlew.bat` từ gói SDK vào thư mục gốc dự án để thuận tiện build trên môi trường Windows.

### Non-Goals:
- Không đưa toàn bộ 43 file `.so` (loại bỏ các file thư viện làm đẹp, bộ lọc khuôn mặt `effectfilter`, các module video talk không phục vụ CCTV).
- Không làm thay đổi cấu trúc quét mạng SADP hiện hữu vốn đang hoạt động ổn định.

### Anti-Goals:
- Không làm phình to kích thước APK quá mức (tránh thêm 40MB+ dữ liệu thừa).
- Không để xảy ra xung đột thư viện native (ví dụ: `libcryptoPrivate.so` và `libsslPrivate.so` của EZVIZ tách biệt với `libcrypto.so` của Dahua).

---

## 3. Các ràng buộc (Constraints)
- Kiến trúc CPU mục tiêu: `arm64-v8a` (phù hợp với thiết lập `ndk { abiFilters.add("arm64-v8a") }` đã được tối ưu trong `app/build.gradle.kts`).
- Tương thích Android SDK: `minSdk = 24`, `targetSdk = 35`, Java 17.

---

## 4. Các phương án & Lựa chọn (Approaches)
- **Phương án 1 (Đã chọn): Tích hợp chọn lọc module lõi**
  - Chỉ lấy các `.so` cần thiết cho stream & cấu hình camera: `libhcnetsdk.so`, `libPlayCtrl.so`, `libsadp.so`, `libHCPreview.so`, `libHCPlayBack.so`, `libHCDisplay.so`, `libHCCore.so`, `libezstreamclient.so`, `libopensslwrap.so`, `libhpr.so`, `libjnidispatch.so`...
  - Sử dụng `io.github.ezviz-open:ezviz-sdk:5.7` qua Maven và `wificonfig.jar`.
  - *Lý do chọn:* Tiết kiệm dung lượng APK, sạch sẽ, tập trung đúng nghiệp vụ CCTV.
- **Phương án 2: Tích hợp toàn bộ 43 file `.so`**
  - *Đánh đổi:* Tăng kích thước APK thêm hơn 35MB chứa các file không dùng tới.

---

## 5. Kế hoạch triển khai chi tiết (Implementation Steps)

1. **Trích xuất thư viện native (.so arm64-v8a):**
   - Trích xuất danh sách `.so` từ `EzvizSDK-Demo.apk` vào `app/src/main/jniLibs/arm64-v8a/`:
     - `libhcnetsdk.so`
     - `libPlayCtrl.so`
     - `libsadp.so`
     - `libHCPreview.so`
     - `libHCPlayBack.so`
     - `libHCDisplay.so`
     - `libHCCore.so`
     - `libHCCoreDevCfg.so`
     - `libHCGeneralCfgMgr.so`
     - `libHCAlarm.so`
     - `libHCVoiceTalk.so`
     - `libezstreamclient.so`
     - `libezlinksdk.so`
     - `libezlinkapp.so`
     - `libezutils.so`
     - `libezwatch.so`
     - `libopensslwrap.so`
     - `libcryptoPrivate.so`
     - `libsslPrivate.so`
     - `libhpr.so`
     - `libjnidispatch.so`
     - `libmbedtls.so`
     - `libsrt.so`
     - `libUdpClient.so`
     - `libstunClient.so`
     - `libStunClientSDK.so`
     - `libNPClient.so`
     - `libNPQos.so`
     - `libFormatConversion.so`
     - `libSystemTransform.so`
     - `libMediaAssistant.so`
     - `libMediaExtractor.so`
     - `libMediaMuxer.so`
     - `libMediaVDecode.so`
     - `libMediaVEncode.so`
     - `libMediaPlatform.so`
     - `libMediaACodec.so`
     - `libecdhCryption.so`
     - `libencryptprotect.so`
     - `libEZAudioSDK.so`
     - `libEZStreamController.so`

2. **Sao chép thư viện Jar:**
   - Sao chép `wificonfig.jar` vào `app/libs/`.
   - Sao chép `gradlew.bat` vào thư mục gốc `D:\MaNguon\IPScan\`.

3. **Cập nhật Build Configuration:**
   - Cập nhật `app/build.gradle.kts`:
     - Thêm `implementation("io.github.ezviz-open:ezviz-sdk:5.7")`
     - Thêm `implementation("com.squareup.okhttp3:okhttp:4.12.0")` (hoặc tương thích)
     - Thêm `implementation("com.google.code.gson:gson:2.10.1")`

4. **Tích hợp Code khởi tạo & Quản lý:**
   - Tạo `com.scanipcamera.app.data.player.HikvisionEzvizSdkManager.kt`:
     - Khởi tạo `EZOpenSDK.initLib(application, appKey)`
     - Quản lý trạng thái khởi tạo SDK
   - Cập nhật `ScanCamApp.kt` để khởi chạy an toàn khi mở ứng dụng.

5. **Xác minh (Verification):**
   - Kiểm tra các file `.so` và `.jar` đã nằm đúng vị trí.
   - Kiểm tra cú pháp và cấu trúc mã nguồn.
