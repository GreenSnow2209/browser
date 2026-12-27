# Khiên Browser (Trình duyệt Android chặn quảng cáo)

Trình duyệt Android tối ưu cho **Xiaomi Redmi Note 10S (`arm64-v8a`)**, tập trung vào 3 mục tiêu cốt lõi:

1. **Chặn quảng cáo 4 tầng toàn diện (bật sẵn mặc định):**
   - **Tầng DNS:** DNS-over-HTTPS **AdGuard DNS** (`TRR_MODE_FIRST`) chặn quảng cáo & tracker ngay từ tầng phân giải tên miền.
   - **Tầng GeckoView Engine:** Chống theo dõi nghiêm ngặt (**ETP Strict**), chặn Bounce Tracking, chặn truy cập mạng nội bộ (LNA), chống dấu vân tay trình duyệt (Fingerprinting Protection) và cắt tham số theo dõi URL.
   - **Tầng uBlock Origin (`1.78.2`):** Gói sẵn offline và bật mặc định các bộ lọc thiết yếu cho di động Việt Nam: **ABPVN List (`VIE-1`)**, **AdGuard Mobile & Generic Ads**, **Popup Overlays**, **Mobile App Banners**, **Cookie Notices**, **EasyList Notifications**, **URL Tracking Protection**, **Phishing Blocklist**, và **LAN Block** — chạy đồng bộ trên cả tab thường lẫn tab ẩn danh.
   - **Tầng Khiên & Chống popup thông minh:** Đếm số quảng cáo/tracker đã chặn trực tiếp trên nút Khiên, xem tên miền bị chặn gần đây, công tắc **Tạm tắt Khiên cho trang này** (tab ẩn danh lưu hoàn toàn trên RAM), chặn `window.open` / chuyển hướng ẩn kèm nút mở lại khi cần, tự động gỡ khóa cuộn & lớp phủ chống AdBlock, và tự làm sạch tham số theo dõi (`utm_*`, `fbclid`, `gclid`, `si`...) khi chia sẻ link.
2. **Nhẹ, mượt & giao diện 1 tay gọn gàng:**
   - Thanh điều hướng đáy 46dp tối ưu thao tác 1 tay (`Quay lại`, `Tiến tới`, `Trang chủ`, `Tab`, `Menu`), thanh trên thoáng rộng cho URL.
   - Trang chủ hiển thị **Hay truy cập** (tối đa 6 lối tắt, chỉ từ lịch sử thường), **Dấu trang đã lưu**, nút **Tab Ẩn danh** và nút **Dọn nhanh** 1 chạm.
   - Đưa toàn bộ đọc/ghi SQLite ra nền (`Dispatchers.IO`), bật `lowMemoryDetection` & `glMsaaLevel(0)`, và tự động **đóng băng tab thường ở nền** theo LRU (tối đa 6 session sống) để tiết kiệm RAM.
3. **Hỗ trợ xem video nâng cao:**
   - Tự xoay ngang thông minh theo tỷ lệ video khi toàn màn hình & giữ sáng màn hình khi đang phát.
   - Cửa sổ cử chỉ toàn màn hình tức thì (`0ms` trễ): vuốt dọc nửa trái chỉnh độ sáng, nửa phải chỉnh âm lượng, double-tap 2 bên tua `-10s / +10s` (tự nhường cho player gốc trên YouTube web).
   - Thanh nút nhanh gọn nhẹ: tốc độ phát (`0.5x – 3.0x`), tua `-10s / +10s`, **Vừa khung / Tràn màn (`Fit/Fill`)** cho màn hình 20:9, xoay ngang/dọc, và **Khóa cảm ứng** chống chạm nhầm.

## Cài đặt APK trên Xiaomi Redmi Note 10S

1. Tải file [`releases/adblock-browser-arm64-v8a.apk`](releases/adblock-browser-arm64-v8a.apk) (hoặc bản phát hành từ GitHub Actions Artifacts) về điện thoại.
2. Mở file APK trên máy -> cho phép cài đặt từ nguồn không xác định nếu MIUI hỏi -> Cài đặt.

## Tự build từ mã nguồn

Yêu cầu **JDK 17+** và **Android SDK** (`compileSdk 37.2`, `build-tools 36.0.0`).

```bash
# Chạy unit test & lint
./gradlew testDebugUnitTest lintDebug

# Build APK arm64-v8a
./gradlew assembleDebug assembleRelease
```
