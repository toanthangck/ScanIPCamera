# Tích hợp EZVIZ & Hikvision Mobile SDK (EZOpenSDK v5.7) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tích hợp bộ thư viện SDK native (arm64-v8a) và Java/Kotlin của EZVIZ/Hikvision (EZOpenSDK v5.7) vào ứng dụng Android ScanIPCamera.

**Architecture:** Trích xuất các thư viện `.so` arm64-v8a cốt lõi từ `EzvizSDK-Demo.apk` vào `app/src/main/jniLibs/arm64-v8a/`, bổ sung `wificonfig.jar` vào `app/libs/`, cập nhật `build.gradle.kts` với dependency `ezviz-sdk:5.7`, và xây dựng lớp `HikvisionEzvizSdkManager` khởi tạo an toàn trong ứng dụng.

**Tech Stack:** Android, Kotlin, Gradle Kotlin DSL, EZOpenSDK v5.7, Hikvision HCNetSDK, JNI/Native `.so`.

**Spec:** [docs/superpowers/specs/2026-11-05-ezviz-hikvision-sdk-integration-design.md](file:///D:/MaNguon/IPScan/docs/superpowers/specs/2026-11-05-ezviz-hikvision-sdk-integration-design.md)

## Global Constraints
- Target ABI: `arm64-v8a` chỉ định trong `ndk { abiFilters.add("arm64-v8a") }`.
- Java Version: Java 17.
- Không đưa các thư viện thừa (bộ lọc effectfilter, làm đẹp) vào jniLibs.

## Review Focus
- Sự tương thích giữa các thư viện `.so` arm64-v8a và thư viện Dahua hiện có (`libcryptoPrivate.so` vs `libcrypto.so`).
- Khởi tạo an toàn khi chưa có AppKey Hikvision/EZVIZ, không làm crash app (`ScanCamApp.kt`).
- Đảm bảo các tệp `.so` cốt lõi (`libhcnetsdk.so`, `libPlayCtrl.so`, `libsadp.so`, `libHCCore.so`, `libHCPreview.so`, `libHCPlayBack.so`, `libezstreamclient.so`) được trích xuất đầy đủ.

---

### Task 1: Trích xuất các thư viện Native `.so` (arm64-v8a) từ `EzvizSDK-Demo.apk`

**Files:**
- Create: `app/src/main/jniLibs/arm64-v8a/*.so` (danh sách tệp lõi)
- Source: `C:\Users\AdminPC\Downloads\Android_v5.7_build20231221\android_EZOpenSDK_v5.7_build20231221\EzvizSDK-Demo.apk`

**Interfaces:**
- Produces: Các tệp `.so` trong `app/src/main/jniLibs/arm64-v8a/`

- [ ] **Step 1: Trích xuất danh sách `.so` arm64-v8a từ APK**
  Trích xuất từ `lib/arm64-v8a/` trong APK vào thư mục `app/src/main/jniLibs/arm64-v8a/`:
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

- [ ] **Step 2: Kiểm tra sự tồn tại và kích thước các tệp vừa trích xuất**
  Run PowerShell kiểm tra số lượng file `.so` và các file lõi quan trọng (`libhcnetsdk.so`, `libPlayCtrl.so`, `libsadp.so`).

- [ ] **Step 3: Commit các tệp native libraries**
  `git add app/src/main/jniLibs/arm64-v8a/`
  `git commit -m "feat(sdk): add Hikvision EZVIZ native arm64-v8a libraries"`

---

### Task 2: Bổ sung `wificonfig.jar` và `gradlew.bat`

**Files:**
- Create: `app/libs/wificonfig.jar`
- Create: `gradlew.bat`
- Source: `C:\Users\AdminPC\Downloads\Android_v5.7_build20231221\android_EZOpenSDK_v5.7_build20231221\EzvizSDK-Android\`

- [ ] **Step 1: Sao chép `wificonfig.jar` vào `app/libs/`**
  Nguồn: `EzvizSDK-Android\app-common\libs\wificonfig.jar`
  Đích: `app/libs/wificonfig.jar`

- [ ] **Step 2: Sao chép `gradlew.bat` vào thư mục gốc dự án**
  Nguồn: `EzvizSDK-Android\gradlew.bat`
  Đích: `gradlew.bat`

- [ ] **Step 3: Xác minh sự tồn tại của 2 tệp**
  Kiểm tra kích thước tệp `app/libs/wificonfig.jar` (~18.5 KB) và `gradlew.bat`.

- [ ] **Step 4: Commit**
  `git add app/libs/wificonfig.jar gradlew.bat`
  `git commit -m "feat(sdk): add wificonfig.jar and Windows gradlew.bat"`

---

### Task 3: Cập nhật cấu hình Gradle (`app/build.gradle.kts`)

**Files:**
- Modify: `app/build.gradle.kts`

- [ ] **Step 1: Bổ sung dependencies vào `app/build.gradle.kts`**
  Thêm:
  ```kotlin
  // EZVIZ & Hikvision OpenSDK
  implementation("io.github.ezviz-open:ezviz-sdk:5.7")
  implementation("com.squareup.okhttp3:okhttp:4.12.0")
  implementation("com.google.code.gson:gson:2.10.1")
  ```

- [ ] **Step 2: Kiểm tra cú pháp `app/build.gradle.kts`**
  Đảm bảo file `build.gradle.kts` không có lỗi cú pháp.

- [ ] **Step 3: Commit**
  `git add app/build.gradle.kts`
  `git commit -m "build(gradle): add EZOpenSDK dependency and helpers"`

---

### Task 4: Xây dựng `HikvisionEzvizSdkManager.kt`

**Files:**
- Create: `app/src/main/java/com/scanipcamera/app/data/player/HikvisionEzvizSdkManager.kt`

**Interfaces:**
- Produces:
  `object HikvisionEzvizSdkManager { fun initSdk(application: Application, appKey: String? = null): Boolean; val isInitialized: Boolean }`

- [ ] **Step 1: Tạo `HikvisionEzvizSdkManager.kt`**
  Triển khai quản lý nạp thư viện native và khởi tạo `EZOpenSDK`:
  - Kiểm tra xem thư viện `.so` đã sẵn sàng chưa bằng `System.loadLibrary` hoặc an toàn bắt `UnsatisfiedLinkError`.
  - Khởi tạo an toàn (try-catch) để nếu chưa có AppKey hoặc nạp lỗi, ứng dụng vẫn chạy mượt mà không crash.
  - Cung cấp các cờ trạng thái `isSdkReady`, `isInitialized`.

- [ ] **Step 2: Viết kiểm tra sơ bộ / xác minh mã nguồn**

- [ ] **Step 3: Commit**
  `git add app/src/main/java/com/scanipcamera/app/data/player/HikvisionEzvizSdkManager.kt`
  `git commit -m "feat(sdk): implement HikvisionEzvizSdkManager for lifecycle management"`

---

### Task 5: Tích hợp vào `ScanCamApp.kt`

**Files:**
- Modify: `app/src/main/java/com/scanipcamera/app/ScanCamApp.kt`

- [ ] **Step 1: Gọi `HikvisionEzvizSdkManager.initSdk(this)` trong `ScanCamApp.onCreate()`**
  Đặt trong khối try-catch sau khi khởi tạo Dahua NetSDK.

- [ ] **Step 2: Commit**
  `git add app/src/main/java/com/scanipcamera/app/ScanCamApp.kt`
  `git commit -m "feat(app): initialize HikvisionEzvizSdkManager on Application startup"`

---

### Task 6: Kiểm tra tổng thể & Báo cáo kết quả

- [ ] **Step 1: Kiểm tra toàn bộ git status và danh sách tệp**
- [ ] **Step 2: Xác nhận không có lỗi biên dịch cơ bản**
- [ ] **Step 3: Báo cáo kết quả tích hợp**
