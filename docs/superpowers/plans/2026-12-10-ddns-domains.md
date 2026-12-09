# Quản lý tên miền DDNS – Giai đoạn 1 – Kế hoạch

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Màn hình Tên miền của tôi (danh sách, chi tiết, hạn khách, thông báo, nhật ký) và gắn tên miền chưa nhận IP vào thiết bị Dahua.
**Architecture:** Mở rộng `CamDdnsApi`; `DomainsViewModel` riêng; `DomainsScreen`; mở rộng `DdnsProvisioner`/`DdnsSetupDialog`.
**Tech Stack:** Kotlin, Compose M3, OkHttp/Gson, JUnit4 + MockWebServer.
**Spec:** `docs/superpowers/specs/2026-12-10-ddns-domains-design.md`

## Global Constraints
- Chữ tiếng Việt; không sửa máy chủ; không build release; không thêm thư viện.
- Không ghi token/mật khẩu DDNS ra log.
- Thao tác ghi lên máy chủ (gia hạn, xoá, sửa) phải có xác nhận ở UI; xoá có hộp xác nhận ghi rõ không hoàn tác.

## Review Focus
1. Trường thời gian của máy chủ là ISO không có múi giờ (UTC naive): hiển thị giờ Việt Nam (+7). Test `format_server_time_to_vn`.
2. `customer_expires_at` null và `customer_expiry_status` null: hiện "Không đặt hạn riêng (theo hạn gói)". Test `expiry_text_none`.
3. Gia hạn bị máy chủ từ chối (400 vượt hạn gói): hiện nguyên `detail`. Test `set_expiry_error_detail`.
4. `outages` trả `tracked=false`: hiện `message` thay cho danh sách. Test `outages_untracked`.
5. Tên miền chưa nhận IP nhưng đã có ghi chú SN của thiết bị khác: vẫn liệt kê để gắn, và khi gắn thì ghi đè ghi chú. Test `provision_reuse_updates_notes`.

### Task 1: API + model (Test `CamDdnsApiTest`, Create `DomainModelsTest`)
- Subdomain thêm trường (spec §3) với giá trị mặc định; `val isWaiting get() = healthStatus == "waiting"`.
- `updateInfo(id, SubdomainInfoUpdate)`, `setCustomerExpiry(id, months: Int? = null, date: String? = null, clear: Boolean = false): Subdomain?`, `expiryHistory(id)`, `outages(id, days)`, `recent(id, limit)`, `ipLogs()`, `checkPortsNow(id)`, `deleteSubdomain(id)`.
- Tests: `list_parses_extended_fields`, `update_info_body`, `set_expiry_months_body`, `set_expiry_error_detail`, `outages_parse`, `outages_untracked`, `recent_parse`, `logs_parse`, `delete_path`.
- Commit `feat(ddns): domain management API client`.

### Task 2: Hàm hiển thị + ViewModel (Create `DomainsLogic.kt`, `DomainsViewModel.kt`; Test `DomainsLogicTest`)
- `enum class DomainFilter { ALL, ONLINE, OFFLINE, WAITING, EXPIRING }`; `fun filterDomains(list, filter, query): List<Subdomain>`; `fun formatServerTime(iso: String?): String?` (UTC → giờ VN `HH:mm dd/MM/yyyy`); `fun customerExpiryText(s): Pair<String, StatusTone>`; `fun healthTone(s): StatusTone`.
- Tests: `filter_waiting_and_query`, `filter_expiring`, `format_server_time_to_vn`, `expiry_text_none`, `expiry_text_expiring`.
- ViewModel: `domains`, `loading`, `error`, `selected`, `detail` (outages 7/30, recent, logs, history), `refresh()`, `select(id)`, `saveInfo`, `extend(months)`, `setExpiryDate(date)`, `clearExpiry()`, `setNotify(...)`, `checkPorts()`, `delete()`, `create(prefix, rootId, name, phone)`.
- Commit `feat(ddns): domains view model`.

### Task 3: Màn hình Tên miền của tôi (Create `DomainsScreen.kt`; Modify `AccountDialog.kt`, `ScannerScreen.kt`)
- Danh sách + lọc + tìm + tạo; chi tiết 4 thẻ; xác nhận trước khi xoá/gia hạn/đặt ngày.
- Commit `feat(ui): my domains screen`.

### Task 4: Gắn tên miền chưa nhận IP (Modify `DdnsProvisioner.kt`, `DdnsSetupDialog.kt`, `ScannerViewModel.kt`, `DomainsScreen.kt`; Test `DdnsProvisionerTest`)
- `InspectResult.waiting`; mục chọn trong hộp Cài DDNS; `openDdnsSetup(d, preselectId)`; nút "Gắn vào thiết bị" chọn thiết bị Dahua.
- `provision` + `reuse`: sau khi ghi đầu ghi thành công, nếu `DdnsNaming.noteMatchesDevice(reuse.notes, serial, mac)` sai thì `backend.updateNotes(id, buildDeviceNote(...))` (lỗi không làm hỏng lượt cài).
- Tests: `inspect_lists_waiting_domains`, `provision_reuse_updates_notes`, `provision_reuse_keeps_matching_notes`.
- Máy thật (chỉ đọc + mở hộp): danh sách, chi tiết, nhật ký. Commit `feat(ddns): assign waiting domains to devices`.
