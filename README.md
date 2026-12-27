# Khiên Browser (Trình duyệt Android chặn quảng cáo)

Trình duyệt Android tối ưu cho **Xiaomi Redmi Note 10S (`arm64-v8a`)**, tập trung vào 2 nhu cầu chính:

1. **Chặn gần như toàn bộ quảng cáo, popup, tracker & chuyển hướng độc hại** nhờ tích hợp trực tiếp **uBlock Origin** (`uBlock0@raymondhill.net`) trên nhân **Mozilla GeckoView** (hoạt động trên cả tab thường lẫn tab ẩn danh) kết hợp chế độ Chống theo dõi nghiêm ngặt (ETP Strict).
2. **Tìm kiếm không bị bắt đăng nhập Google**, mặc định dùng **Startpage** (trả kết quả Google riêng tư, không bao giờ đòi đăng nhập), đồng thời hỗ trợ chuyển nhanh sang **DuckDuckGo**, **Brave Search** hoặc **Google** ngay từ thanh địa chỉ hoặc Cài đặt.

## Tính năng chính

- **uBlock Origin tích hợp sẵn**: tự động cấp quyền và chạy ở cả chế độ thường lẫn tab ẩn danh; có nút truy cập nhanh bảng điều khiển uBlock để cập nhật bộ lọc hoặc tùy chỉnh whitelist.
- **Chống chuyển hướng quảng cáo**: chặn tự động mở Play Store / `intent://` / `market://` ngoài ý muốn (luôn hỏi xác nhận trước khi mở ứng dụng ngoài).
- **Tab thường & Tab Ẩn danh riêng biệt**: tab ẩn danh sử dụng `GeckoSession` private mode và tuyệt đối không lưu lịch sử vào cơ sở dữ liệu.
- **Đầy đủ tính năng trình duyệt hằng ngày**: nhiều tab, dấu trang, lịch sử tìm kiếm/xóa, tải tệp qua `DownloadManager`, tìm kiếm trong trang, chế độ trang web cho máy tính, video toàn màn hình, chia sẻ liên kết.

## Cài đặt APK trên Xiaomi Redmi Note 10S

1. Tải file [`releases/adblock-browser-arm64-v8a.apk`](releases/adblock-browser-arm64-v8a.apk) (hoặc bản phát hành từ GitHub Releases) về điện thoại.
2. Mở file APK trên máy -> cho phép cài đặt từ nguồn không xác định nếu MIUI hỏi -> Cài đặt.

## Tự build từ mã nguồn

Yêu cầu **JDK 17+** và **Android SDK** (`compileSdk 37.2`, `build-tools 36.0.0`).

```bash
# Chạy unit test & lint
./gradlew testDebugUnitTest lintDebug

# Build APK arm64-v8a
./gradlew assembleDebug assembleRelease
```
