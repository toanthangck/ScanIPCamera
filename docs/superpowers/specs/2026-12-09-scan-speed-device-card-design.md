# Tăng tốc quét, thẻ thiết bị gọn, đổi cổng nhanh – Thiết kế

Ngày: 2026-12-09 · Chủ app duyệt ("ok sửa đi") · Nhánh mới từ `main`

## 1. Vì sao
- Quét mạng chậm: đo trên máy thật (6 thiết bị, mạng /24): dò dải 254 IP ~2,0 s, dò multicast Dahua ~2,65 s (chờ cố định 2,5 s), **xong hẳn 2,8–5,6 s** vì lượt quét chờ cả phần "dò sâu" (UDP + HTTP tuần tự từng cổng, 250 ms mỗi bước) và kiểm tra cổng của từng thiết bị.
- Kết quả "lúc 5 lúc 6": thiết bị thất thường là **192.168.1.50 – máy chủ VPS (SSH 22, HTTP 80, 8000)** bị nhận nhầm là camera Hikvision vì có cổng 8000; thất thường do kiểm tra IP sống chỉ chờ 80 ms.
- Thẻ thiết bị mở rộng tốn chỗ; chủ app muốn S/N + MAC bên trái, cổng Web/SDK/RTSP xếp dọc bên phải (phương án A) và nút ✏️ đổi từng cổng.

## 2. Mục tiêu / Không làm
- Lượt quét kết thúc khi các nguồn dò xong (~2 s); dò sâu và kiểm tra cổng chạy tiếp ở nền, cập nhật thẻ khi có kết quả.
- Không nhận máy chủ (SSH mở, không RTSP) là camera.
- Quét lại thủ công không xoá trắng danh sách; thiết bị không còn thấy sau lượt quét đầy đủ thì gỡ.
- Thẻ thiết bị phương án A: trái S/N, MAC (nút 📋); phải Web/SDK/RTSP xếp dọc, chấm ● xanh nếu cổng đã thấy mở, nút ✏️ đổi cổng.
- Đổi từng cổng cho Dahua (kể cả Imou/KBVision) và Hikvision/Ezviz; hãng khác ẩn ✏️. **Chưa làm** "đổi nhanh cả 3 cổng".
- Không đổi luồng DDNS, không build release.

## 3. Thiết kế
### 3.1 Quét
- `DeviceScannerManager`: dò sâu và kiểm tra cổng chạy trong scope riêng của manager (SupervisorJob + Dispatchers.IO), không nằm trong `coroutineScope` của lượt quét.
- `SubnetIpScanner`: kết nối socket chạy trên `Dispatchers.IO.limitedParallelism(256)`; số host đồng thời 128; kiểm tra sống chờ 250 ms với cổng {80, 554, 37777, 8000, 34567}.
- Dò multicast (DHIP/SADP/ONVIF) chờ 1 500 ms thay vì 2 500 ms (dò dải bù cho thiết bị trả lời chậm).
- Quét thủ công: không xoá danh sách; sau lượt đầy đủ, gỡ ngay thiết bị không thấy (thủ công: 1 lượt; quét nền giữ nguyên 2 lượt).
- Phân loại camera tách thành hàm thuần `isLikelyCctv(openPorts, brand, modelName)`: cổng 22 mở và 554 đóng → không phải camera; còn lại giữ luật cũ.
- Giữ log `scan-timing` (thời điểm từng giai đoạn) để đo lại.

### 3.2 Đổi cổng
- `PortKind { WEB, SDK, RTSP }`.
- Dahua (CGI, xác thực Digest qua `CameraConfigService.sendHttpRequest`): `configManager.cgi?action=setConfig&Web.Port=`, `&DVRIP.TCPPort=`, `&RTSP.Port=`; đọc lại bằng `getConfig&name=Web|DVRIP|RTSP`. Gọi qua cổng Web hiện tại.
- Hikvision: `GET /ISAPI/Security/adminAccesses`, sửa `portNo` của giao thức HTTP / DEV_MANAGE (SDK) / RTSP, `PUT` lại.
- Kiểm tra trước khi ghi: 1..65535; không trùng 2 cổng còn lại của thiết bị; cảnh báo (không chặn) nếu trùng cổng tương ứng của thiết bị khác trong danh sách.
- Cảnh báo theo loại: Web (địa chỉ web và NAT đổi), SDK (CMS/iDMSS/SmartPSS, NAT phải sửa), RTSP (link RTSP đổi).
- Sau khi ghi: chờ tối đa 45 s đến khi cổng mới mở (thử kết nối TCP mỗi 3 s), rồi cập nhật thẻ; quá hạn thì báo "đã gửi lệnh, thiết bị chưa mở cổng mới – kiểm tra lại sau".

### 3.3 Thẻ thiết bị
Theo phác thảo A đã duyệt: hai cột, nhãn S/N/MAC thẳng hàng, chữ đơn cách; cột phải 3 dòng cổng, số căn phải, chấm trạng thái, ✏️.

## 4. Kiểm thử
- Unit: `isLikelyCctv` (máy chủ 22/80/8000 → false; Hikvision 80/554/8000 → true; Dahua 37777 → true); đổi cổng Dahua (chuỗi truy vấn), Hikvision (sửa XML giữ nguyên phần khác), kiểm tra hợp lệ.
- Máy thật: đo `scan-timing` trước/sau (5 lượt); 192.168.1.50 không còn hiện; thẻ mới; mở hộp đổi cổng (không ghi trên đầu ghi đang dùng trừ khi chủ app cho phép).

## 5. Kết quả đo trên máy thật (2026-12-10)
- Trước: xong hẳn 2,8–5,6 s; thỉnh thoảng hiện thêm 192.168.1.50 (máy chủ) nhận nhầm là Hikvision.
- Sau: xong hẳn ~1,8 s (subnet ~1,8 s, multicast ~1,5–1,8 s); 5/5 camera/đầu ghi thật; 192.168.1.50 không còn hiện (sau khi dò thêm cổng 22).
- Đổi cổng thật trên camera 192.168.1.181 (Dahua DH-P20A1) qua giao diện app: RTSP 554 → 555 (≈5 s, camera xác nhận `RTSP.Port=555`, cổng 555 mở), rồi 555 → 554 (≈5 s, đã trả về như cũ).
