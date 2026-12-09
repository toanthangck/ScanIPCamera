# Tăng tốc quét, thẻ thiết bị gọn, đổi cổng – Kế hoạch

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Quét ~2 s, không nhận nhầm máy chủ, thẻ thiết bị hai cột, đổi từng cổng.
**Architecture:** Tách dò sâu khỏi lượt quét; hàm phân loại thuần; `PortChanger` (hàm thuần + gọi HTTP); thẻ thiết bị sửa phần mở rộng.
**Tech Stack:** Kotlin coroutines, Compose M3, JUnit4.
**Spec:** `docs/superpowers/specs/2026-12-09-scan-speed-device-card-design.md`

## Global Constraints
- Chữ tiếng Việt; không build release; không thêm thư viện; kiểm tra bằng `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug`.

## Review Focus
1. Thiết bị chỉ thấy qua dò dải mà cổng 22 mở cùng 554 (một số NVR Hikvision): vẫn là camera. Test `nvr_with_ssh_and_rtsp_is_cctv`.
2. Dò sâu cập nhật thẻ sau khi lượt quét đã kết thúc: không làm mất thiết bị, không gây quét chồng. Kiểm tra tay.
3. Đổi cổng Web khi đang gọi qua chính cổng đó: đọc lại phải dùng cổng mới. Test chuỗi truy vấn + kiểm tra tay hộp thoại.
4. XML Hikvision có nhiều `AdminAccessProtocol`: chỉ sửa đúng giao thức. Test `hik_apply_only_target_protocol`.
5. Cổng mới trùng cổng khác của chính thiết bị: chặn. Test `validate_rejects_duplicate_own_port`.

### Task 1: Phân loại camera (`isLikelyCctv`) – Files: `data/scanner/CctvClassifier.kt` (mới), `SubnetIpScanner.kt`; Test `CctvClassifierTest.kt`
- `fun isLikelyCctv(openPorts: Set<Int>, brand: DeviceBrand, modelName: String): Boolean`
- Tests: `server_with_ssh_web_8000_is_not_cctv` ({22,80,8000}, HIKVISION, "Kiểm tra mở port…") → false; `hikvision_camera_is_cctv` ({80,554,8000}) → true; `dahua_37777_is_cctv`; `nvr_with_ssh_and_rtsp_is_cctv` ({22,80,554,8000}) → true; `explicit_server_title_is_not_cctv`.
- Commit `fix(scan): do not treat SSH hosts without RTSP as cameras`.

### Task 2: Tăng tốc quét – Files: `DeviceScannerManager.kt`, `SubnetIpScanner.kt`, `ScannerViewModel.kt` (quét thủ công không xoá)
- Theo spec §3.1. Đo `scan-timing` 5 lượt trước/sau trên máy thật, ghi vào spec.
- Commit `perf(scan): finish scan when discovery ends; faster, steadier subnet probe`.

### Task 3: Đổi cổng – Files: `data/config/PortChanger.kt` (mới), `ScannerViewModel.kt`, `ui/components/ChangePortDialog.kt` (mới); Test `PortChangerTest.kt`
- `enum class PortKind { WEB, SDK, RTSP }`; `fun dahuaSetPortQuery(kind, port): String`; `fun hikApplyPort(xml, kind, port): String`; `fun hikReadPorts(xml): Map<PortKind, Int>`; `fun validatePort(kind, newPort, own: Map<PortKind, Int>): String?`; `fun portConflictWarning(kind, newPort, others: List<CameraDevice>): String?`; `suspend fun changePort(device, kind, newPort, user, pass): Result<Unit>`.
- Tests: `dahua_query_per_kind`, `hik_read_ports`, `hik_apply_only_target_protocol`, `validate_range`, `validate_rejects_duplicate_own_port`, `conflict_warning_other_device`.
- Commit `feat(device): change Web/SDK/RTSP port per device`.

### Task 4: Thẻ thiết bị phương án A – Files: `ui/components/DeviceCard.kt`, `ScannerScreen.kt`
- Theo spec §3.3; ✏️ mở `ChangePortDialog` (chỉ Dahua/Imou/KBVision/Hikvision/Ezviz).
- Máy thật: chụp thẻ; mở hộp đổi cổng, không ghi. Commit `feat(ui): two-column device card with copy and port edit`.
