# Design Doc: Toàn diện Chặn quảng cáo, Tối ưu Hiệu năng & Hỗ trợ Xem Video

**Date:** 2026-12-27  
**Target Device:** Xiaomi Redmi Note 10S (`arm64-v8a`, MediaTek Helio G95, 4–6 GB RAM, Android 11–13 / MIUI)  
**Repository:** `https://github.com/GreenSnow2209/browser`

---

## 1. Intent & Why

Người dùng muốn nâng cấp **Khiên Browser** từ bản trình duyệt chặn quảng cáo cơ bản thành một trình duyệt hằng ngày toàn diện trên Xiaomi Redmi Note 10S với 3 trụ cột rõ ràng:

1. **Chặn quảng cáo triệt để ("không một quảng cáo nào lọt qua") ở mức cân bằng thực tế:** Không chỉ dựa vào bộ lọc mặc định của uBlock Origin, mà kết hợp chặn từ tầng mạng (AdGuard DNS-over-HTTPS), tầng engine (GeckoView ETP Strict + Bounce Tracking + Local Network Access), tầng uBlock đầy đủ bộ lọc Việt Nam/Mobile/Popup/Annoyances gói sẵn offline, tầng DOM chống popup/overlay, kèm thống kê số mục đã chặn và nút tạm tắt Khiên cho riêng từng trang khi cần.
2. **Nhẹ và mượt nhất có thể:** Giảm tối đa lag UI, giảm tiêu thụ RAM và tải GPU trên máy tầm trung (Helio G95 / Mali-G76), đưa toàn bộ SQLite ra khỏi main thread, bật quản lý bộ nhớ thấp của GeckoView và cơ chế ngủ/thu hồi tab nền.
3. **Hỗ trợ xem video nâng cao:** Mang lại trải nghiệm xem video mượt trên mọi trang web (HTML5 player / web phim / YouTube web): tự xoay ngang thông minh theo tỷ lệ video khi toàn màn hình, giữ sáng màn hình khi phát, menu chỉnh tốc độ `0.5x–3.0x`, nút tua nhanh/lùi `10s`, double-tap 2 bên màn hình để tua `10s`, và vuốt nửa trái/phải để chỉnh độ sáng & âm lượng khi toàn màn hình.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- **Chặn quảng cáo 4 tầng (Chặn tối đa cân bằng):**
  - **Tầng 1 (DNS-over-HTTPS):** Mặc định bật `TRR_MODE_FIRST` với **AdGuard DNS** (`https://dns.adguard-dns.com/dns-query`), có công tắc bật/tắt trong Cài đặt (`BrowserPrefs.adGuardDnsEnabled`, mặc định `true`). Dùng `TRR_MODE_FIRST` để tự rơi về DNS hệ thống khi mạng nội bộ/captive portal chặn DoH.
  - **Tầng 2 (GeckoView Engine):** `EtpLevel.STRICT`, `AntiTracking.STRICT`, `BounceTrackingProtectionMode.BOUNCE_TRACKING_PROTECTION_MODE_ENABLED`, `emailTrackerBlockingPrivateMode(true)`, `lnaBlocking(true)`, `lnaBlockTrackers(true)`, `fingerprintingProtection(true)` / baseline protection, `ContentBlocking.Delegate` ghi nhận tracker/cookie/fingerprinter đã chặn trên từng tab.
  - **Tầng 3 (uBlock Origin đầy đủ bộ lọc VN + Mobile + Popup):** Bật mặc định và gói sẵn file `.txt` offline trong `app/src/main/assets/ublock/assets/` cho các bộ lọc: `VIE-1` (ABPVN List), `adguard-generic`, `adguard-mobile`, `adguard-popup-overlays`, `adguard-mobile-app-banners`, `adguard-spyware-url`, `ublock-annoyances`, `curben-phishing`, `block-lan` (bên cạnh các bộ mặc định `ublock-filters`, `easylist`, `easyprivacy`, v.v.). Kết nối `WebExtension.ActionDelegate` để đọc badge count thực tế của uBlock Origin hiển thị trên nút Khiên.
  - **Tầng 4 (Chống popup/redirect & Whitelist theo trang):** Chặn `window.open` / `onNewSession` không có thao tác người dùng (hoặc hiển thị Snackbar xác nhận mở popup), bổ sung Companion WebExtension (`assets/media_shield/`) chặn `window.open` spam và overlay chống adblock phổ biến, và hỗ trợ **Tạm tắt Khiên cho trang hiện tại** ngay trong `ShieldBottomSheet` (lưu danh sách host ngoại lệ trong `BrowserDatabase`/`BrowserPrefs`, đồng bộ cả `session.settings.useTrackingProtection`, Companion WebExtension, và uBlock Origin qua bridge nhẹ).
- **Tối ưu nhẹ & mượt:**
  - `GeckoRuntimeSettings`: `lowMemoryDetection(true)`, `glMsaaLevel(0)`.
  - Đưa toàn bộ đọc/ghi `BrowserDatabase` (lịch sử, dấu trang, host ngoại lệ) khỏi main thread bằng `Dispatchers.IO` + cache `bookmarkedUrls` trong RAM.
  - Quản lý tab thông minh: chỉ tab hiện tại được `session.setActive(true)`; khi vượt ngưỡng tab nền nhàn rỗi hoặc nhận `onTrimMemory(TRIM_MEMORY_RUNNING_LOW / MODERATE)`, giải phóng cache/ngủ tab nền mà vẫn giữ URL/tiêu đề để phục hồi khi người dùng bấm lại.
- **Hỗ trợ xem video nâng cao:**
  - Kết nối `MediaSession.Delegate` (`onFullscreen`, `onPlay`, `onPause`, `onDeactivated`):
    - Khi vào toàn màn hình với video có tỷ lệ ngang (`elementMetadata.width > elementMetadata.height`), tự chuyển `requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE`, và khôi phục `SCREEN_ORIENTATION_UNSPECIFIED` khi thoát.
    - Giữ sáng màn hình (`WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON`) khi đang phát video / đang fullscreen, tắt ngay khi pause/thoát.
  - Companion WebExtension (`assets/media_shield/`) + Gesture Overlay trên Android khi fullscreen:
    - **Double-tap nửa trái / nửa phải** khi đang xem video fullscreen: tua lùi / tua tới `10s` kèm indicator trực quan (`-10s` / `+10s`) gửi lệnh sang Companion WebExtension để cập nhật `video.currentTime`.
    - **Vuốt dọc nửa trái / nửa phải** khi fullscreen: chỉnh độ sáng màn hình (`window.attributes.screenBrightness`) và âm lượng hệ thống (`AudioManager.STREAM_MUSIC`) kèm thanh HUD nhỏ trên màn hình.
    - **Thanh công cụ nhanh khi fullscreen (tự ẩn sau 3s, chạm để hiện):** chọn tốc độ phát (`0.5x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`, `2.5x`, `3.0x`), nút tua `-10s` / `+10s`, nút khóa xoay ngang/dọc thủ công, và nút thoát fullscreen.
- **Kiểm chứng & Giao hàng:**
  - Mở rộng unit test (JUnit 4 + Robolectric), chạy `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`, verify chữ ký APK + kích thước `< 100 MiB` để push GitHub sạch sẽ, cập nhật `releases/adblock-browser-arm64-v8a.apk` và CI xanh.

### Non-Goals
- Không làm Picture-in-Picture (PiP) hoặc Foreground Service phát nhạc tắt màn hình trong đợt này (người dùng không chọn trong yêu cầu video).
- Không viết lại engine lọc mạng từ đầu bằng Kotlin; tận dụng trực tiếp uBlock Origin + GeckoView ContentBlocking + AdGuard DoH.
- Không thêm đa ABI (`armeabi-v7a`, `x86`) để giữ APK `arm64-v8a` dưới giới hạn GitHub 100 MiB.

### Anti-Goals
- **Không phá vỡ tính năng cập nhật bộ lọc tự động của uBlock Origin:** Chỉ bật thêm các danh sách có sẵn trong `assets.json` và cung cấp bản local dự phòng, không sửa logic lõi lọc mạng của uBlock.
- **Không xung đột với thao tác chạm/cuộn trang web thường:** Gesture overlay (double-tap tua, vuốt sáng/âm lượng) chỉ kích hoạt khi đang ở chế độ **video fullscreen**, tuyệt đối không chặn thao tác cuộn/tap khi duyệt web bình thường.
- **Không rò rỉ dữ liệu Ẩn danh:** Host tạm tắt Khiên, lịch sử chặn hoặc metadata video ở tab ẩn danh không được ghi vào SQLite lịch sử.
- **Không vượt quá giới hạn 100 MiB của GitHub:** Bộ lọc gói thêm offline phải nén/chọn lọc (~2–3 MB text nén thành < 1 MB trong APK) để APK release ký số vẫn dưới 100 MiB.

---

## 3. Constraints & Environment

- **Thiết bị mục tiêu:** Xiaomi Redmi Note 10S (`arm64-v8a`, Helio G95, Android 11–13, MIUI).
- **Engine:** `org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261218144139`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 37.2`.
- **Signing & APK Size:** Bản release bật R8 (`isMinifyEnabled = true`, `isShrinkResources = true`), ký bằng `keystore.jks` (gitignored), tổng dung lượng APK sau khi thêm bộ lọc offline + Companion WebExtension phải `< 104,857,600` bytes (mục tiêu `<= 97 MiB`).

---

## 4. Approaches Considered

1. **Phương án A (Được chọn) — Hybrid 3 lớp: uBlock đầy đủ + AdGuard DoH + Companion WebExtension + Tối ưu GeckoView/Native**
   - Kết hợp DoH (`TRR_MODE_FIRST`), GeckoView ETP Strict + Bounce/LNA, uBlock Origin bật sẵn bộ lọc VN/Mobile/Popup (kèm 1 bridge nhỏ `adbrowser-bridge.js` cho toggle whitelist theo trang), và 1 Companion WebExtension tách riêng (`assets/media_shield/`) lo điều khiển HTML5 `<video>` (`playbackRate`, `currentTime ±10s`, anti-popup DOM).
   - **Ưu điểm:** Chặn toàn diện nhất cả mạng/JS/DOM/popup; tách biệt code video/gesture khỏi lõi uBlock; đọc được badge count thực tế qua `WebExtension.ActionDelegate`.
   - **Đánh đổi:** Cần đồng bộ thông điệp JSON qua `WebExtension.MessageDelegate` giữa Android và Companion WebExtension.
2. **Phương án B — Sửa trực tiếp mã nguồn JS của uBlock Origin để gộp luôn phần video — Đã loại**
   - Dễ gây lỗi khi nâng cấp uBlock Origin và trộn lẫn trách nhiệm.
3. **Phương án C — Chỉ dùng Android thuần không có Companion WebExtension — Đã loại**
   - Không thể chỉnh `playbackRate` hay tua `currentTime ±10s` trên mọi trình phát `<video>` HTML5 bên trong GeckoView.

---

## 5. Architecture & Implementation Design

### 5.1 Tầng Chặn quảng cáo toàn diện

1. **Bộ lọc uBlock Origin gói sẵn (`app/src/main/assets/ublock/`):**
   - Bật mặc định **toàn bộ** bộ lọc chặn quảng cáo/annoyance thiết yếu và lưu bản offline trong `assets/ublock/assets/`:
     - `VIE-1` (ABPVN List — quảng cáo/popup/cờ bạc Việt Nam)
     - `adguard-generic`, `adguard-mobile` (quảng cáo di động)
     - `adguard-popup-overlays`, `adguard-mobile-app-banners`, `ublock-annoyances`, `easylist-notifications` (popup, lớp phủ, banner "Mở bằng app", thông báo phiền nhiễu)
     - `adguard-cookies`, `ublock-cookies-adguard` (banner cookie)
     - `adguard-spyware-url`, `curben-phishing`, `block-lan` (theo dõi URL, lừa đảo, quét mạng LAN)
   - Cập nhật `assets/ublock/assets/assets.json`: gỡ `"off": true` cho các key trên và trỏ fallback `contentURL` về file cục bộ trong `assets/` (vẫn giữ URL gốc đứng đầu để uBlock tự cập nhật nền khi hết hạn).
   - Thêm `app/src/main/assets/ublock/js/adbrowser-bridge.js` (nạp từ `background.html`) để nhận lệnh từ `media_shield@greensnow.adbrowser` qua `browser.runtime.onMessageExternal`:
     - Với **tab thường**: gọi `µb.toggleNetFilteringSwitch` cho host hiện tại (lưu vào `BrowserPrefs.whitelistedHosts` + storage của uBlock).
     - Với **tab Ẩn danh**: dùng `µb.addInMemoryFilter("@@||host^$document")` / `µb.removeInMemoryFilter(...)` hoàn toàn trên RAM, tuyệt đối không ghi xuống `BrowserPrefs` hay ổ đĩa, và gọi `µb.clearInMemoryFilters()` khi đóng tất cả tab ẩn danh (kết hợp set ngoại lệ RAM riêng trong `TabManager`).

2. **GeckoView Network & Tracking Hardening (`GeckoEngine.kt` & `BrowserPrefs.kt`):**
   - Mặc định **bật sẵn toàn bộ** cài đặt chống quảng cáo trong `BrowserPrefs`:
     - `adGuardDnsEnabled = true`
     - `popupBlockStrict = true`
     - `antiNagUnlockEnabled = true`
     - `cleanShareUrls = true`
   - `BrowserPrefs.whitelistedHosts`: `StringSet` lowercase host chỉ dùng cho tab thường để đọc đồng bộ O(1) trên RAM không lag.
   - Cấu hình `GeckoRuntimeSettings`:
     - `trustedRecursiveResolverMode(if (prefs.adGuardDnsEnabled) TRR_MODE_FIRST else TRR_MODE_OFF)`
     - `trustedRecursiveResolverUri("https://dns.adguard-dns.com/dns-query")`
     - `lnaBlocking(true)`, `lnaBlockTrackers(true)`, `lnaEnabled(true)`
     - `fingerprintingProtection(true)`
     - `lowMemoryDetection(true)`
     - `glMsaaLevel(0)`
   - Cấu hình `ContentBlocking.Settings`:
     - `enhancedTrackingProtectionLevel(EtpLevel.STRICT)`
     - `enhancedTrackingProtectionCategory(EtpCategory.STRICT)`
     - `antiTracking(AntiTracking.STRICT)`
     - `bounceTrackingProtectionMode(BOUNCE_TRACKING_PROTECTION_MODE_ENABLED)`
     - `emailTrackerBlockingPrivateMode(true)`
     - `strictSocialTrackingProtection(true)`, `cookiePurging(true)`, `queryParameterStrippingEnabled(true)`, `queryParameterStrippingPrivateBrowsingEnabled(true)`.

3. **Thống kê chặn trực tiếp & Khiên (`ShieldBottomSheet` + `MainActivity` + `BrowserTab`):**
   - `BrowserTab` bổ sung `blockedCount: Int = 0`, `trackerBlockedCount: Int = 0`, `isSiteShieldPaused: Boolean = false`.
   - `GeckoSession`:
     - Gắn `uBlock` `ActionDelegate` qua `session.webExtensionController.setActionDelegate(uBlockExt, ...)` để đọc `action.badgeText` -> cập nhật `blockedCount`.
     - Gắn `ContentBlocking.Delegate` (`onContentBlocked`) để tăng `trackerBlockedCount` và lưu tối đa 20 domain bị chặn gần nhất của tab hiện tại (chỉ giữ trong RAM theo `tabId`, không ghi ổ đĩa).
   - Nút Khiên trên thanh địa chỉ (`btnShield`) hiển thị huy hiệu số lượng nhỏ (badge) tổng số quảng cáo/tracker đã chặn trên tab đang xem; màu xanh khi bảo vệ bật, màu xám/vàng khi trang hiện tại đang tạm tắt Khiên.
   - `ShieldBottomSheet`:
     - Hiển thị tổng số quảng cáo & tracker đã chặn ở trang hiện tại + danh sách rút gọn các tên miền bị chặn gần đây.
     - Công tắc **"Tạm tắt Khiên cho trang này"** (`switchSiteShield`): với tab thường cập nhật `BrowserPrefs.whitelistedHosts`, với tab ẩn danh chỉ lưu trong `TabManager` (RAM); đồng bộ tắt/bật `session.settings.useTrackingProtection`, `media_shield`, và `adbrowser-bridge.js`, rồi `session.reload()`.
     - Công tắc Chế độ máy tính + Nút mở bảng điều khiển uBlock Origin.

4. **Chống Popup, Redirect, Gỡ Khóa Cuộn Anti-Adblock & Clean Share URL (`MainActivity` + `media_shield` + `UrlUtils`):**
   - Trong `NavigationDelegate.onLoadRequest`: dựa vào `request.hasUserGesture` + `ExternalSchemeGuard`. Với `intent://`/`market://` không có user gesture -> chặn im lặng + hiện thông báo ngắn; nếu có user gesture -> hỏi xác nhận qua Snackbar.
   - Phân loại click thông minh cho `NavigationDelegate.onNewSession`: `media_shield/content.js` theo dõi click trực tiếp trên thẻ `<a href target="_blank">` (chỉ chấp nhận click thật `event.isTrusted === true` không bị overlay ẩn đè) và gửi timestamp + URL đích về `MainActivity` qua `WebExtension.Port`.
   - Trong `onNewSession(session, uri)`: nếu `popupBlockStrict` bật, chỉ tự động cho mở tab mới khi khớp link `<a target="_blank">` hợp lệ vừa bấm trong vòng `1.5s`; mọi `window.open()` quảng cáo/popunder/không có click hợp lệ đều bị chặn và hiển thị Snackbar **"Đã chặn popup — Mở"** để người dùng chủ động mở nếu muốn.
   - **Tự động gỡ khóa cuộn & lớp phủ chống AdBlock (Anti-Nag Unlock):** Khi `antiNagUnlockEnabled` bật và trang không nằm trong ngoại lệ, `media_shield` định kỳ nhẹ nhàng kiểm tra nếu `html`/`body` bị khóa `overflow: hidden` bởi các modal/overlay chống adblock phổ biến (detect qua class/id/text chống adblock & backdrop toàn màn hình không phải video fullscreen), tự ẩn overlay và khôi phục cuộn trang.
   - **Clean Share URL (`UrlUtils.cleanTrackingParams`):** Khi người dùng bấm **Chia sẻ liên kết** (và `cleanShareUrls` bật), tự động cắt bỏ các tham số theo dõi (`utm_*`, `fbclid`, `gclid`, `yclid`, `mc_cid`, `mc_eid`, `igshid`, `si`, `ref_src`, `_hsenc`, `_hsmi`) mà giữ nguyên URL gốc có nghĩa.

### 5.2 Tối ưu Nhẹ & Mượt + Giao diện Gọn Dễ Dùng (Redmi Note 10S)

1. **Zero UI-Thread Database I/O:**
   - Cache `bookmarkedUrls: StateFlow<Set<String>>` trong RAM (load 1 lần trên `Dispatchers.IO`, cập nhật ngay khi thêm/xóa bookmark) để `showOverflowMenu` không bao giờ query SQLite trên main thread.
   - `refreshHomeBookmarks()`, `BookmarksActivity.loadItems()`, `HistoryActivity.loadItems()` thực hiện truy vấn SQLite trên `Dispatchers.IO` thông qua `lifecycleScope`.
2. **Quản lý RAM & Vòng đời Tab (`TabManager` + `MainActivity`):**
   - Giữ `session.setActive(true)` **chỉ cho tab đang hiển thị** (tất cả tab nền gọi `setActive(false)`).
   - Giới hạn tối đa **6 `GeckoSession` sống đồng thời** theo cơ chế LRU: các tab thường cũ hơn được "đóng băng" (giữ nguyên `BrowserTab` metadata `url`, `title`, `isDesktopMode` trong danh sách tab, đóng `GeckoSession` để trả RAM cho Android, và tự tạo lại `GeckoSession` + `loadUri(tab.url)` khi người dùng chọn lại tab đó). Tab ẩn danh giữ nguyên trong RAM cho đến khi đóng hoặc hệ thống thu hồi.
   - Override `onTrimMemory(level)` trong `MainActivity`: khi `TRIM_MEMORY_RUNNING_LOW` / `TRIM_MEMORY_BACKGROUND`, chủ động đóng băng các tab thường ở nền không phải tab đang xem.
3. **Giao diện gọn nhẹ dùng 1 tay (`activity_main.xml` & `view_home_page.xml`):**
   - **Thanh trên siêu thoáng:** `[Khiên + Badge]` — `[Icon bảo mật + Ô URL + Tải lại nhanh (khi đang duyệt web) / Xóa chữ (khi đang gõ)]` (bỏ nút Tab & Menu khỏi hàng trên để ô URL rộng tối đa).
   - **Thanh điều hướng đáy gọn 44dp (`bottomBar`, tự ẩn khi fullscreen video hoặc khi bàn phím/chỉnh URL đang mở):** 5 nút cân đối `[Quay lại (<)]` · `[Tiến tới (>)]` · `[Trang chủ (🏠)]` · `[Số Tab]` · `[Menu (⋮)]` giúp thao tác 1 tay mượt trên màn hình 6.43".
   - **Trang chủ gọn (`view_home_page.xml`):**
     - Thanh tìm kiếm + 2 nút pill gọn: **Tab Ẩn danh** và **Dọn nhanh (🧹)** (1 chạm dọn cache/cookie & hiện xác nhận).
     - Mục **Hay truy cập** (tối đa 6 chip/ô gọn tổng hợp từ `history` thường bằng `GROUP BY url ORDER BY COUNT(*) DESC, MAX(visited_at) DESC LIMIT 6` — tuyệt đối không chứa dữ liệu ẩn danh) + danh sách **Dấu trang đã lưu**.
   - **Render mượt:** `GeckoRuntimeSettings`: `lowMemoryDetection(true)` và `glMsaaLevel(0)`; bật `setHasFixedSize(true)` cho RecyclerView cố định kích thước item.

### 5.3 Hỗ trợ Xem Video Nâng cao (`MediaSession` + `assets/media_shield/`)

1. **Companion WebExtension (`app/src/main/assets/media_shield/`):**
   - Manifest MV2 built-in (`id: "media-shield@greensnow.adbrowser"`), cấp quyền `activeTab`, `<all_urls>`, `geckoViewAddons`, `nativeMessaging`, auto-grant + cho phép trong Private mode giống uBlock.
   - **Content script (`content.js`, chạy mọi frame `all_frames: true`):**
     - Lắng nghe lệnh từ Native (`browser.runtime.connectNative("media_shield")` qua `WebExtension.Port`):
       - `SET_SPEED` (`0.5`..`3.0`): tìm `<video>` đang phát (hoặc `<video>` lớn nhất trên trang / trong fullscreenElement) và gán `video.playbackRate = speed` + giữ tốc độ khi trang cố reset.
       - `SEEK_BY` (`deltaSeconds`: `-10` / `+10`): cập nhật `video.currentTime = clamp(video.currentTime + delta, 0, video.duration)`.
       - `TOGGLE_ASPECT_FILL` (`fill: boolean`): chuyển CSS `object-fit: cover` vs `contain` cho `<video>` đang fullscreen (trên màn hình AMOLED 20:9 để loại bỏ viền đen).
       - `QUERY_STATE`: trả về `{ hasVideo, speed, paused, currentTime, duration, aspectFill }`.
     - **Phân loại click, chống popup & gỡ khóa anti-adblock DOM** (khi host không nằm trong danh sách tạm tắt Khiên).
2. **Smart Fullscreen & Video Controls Overlay (`MainActivity.kt` + `view_video_overlay.xml`):**
   - Gắn `GeckoSession.MediaSession.Delegate`:
     - `onFullscreen(session, mediaSession, enabled, elementMetadata)`:
       - Nếu `enabled` và `elementMetadata != null` và `elementMetadata.width > elementMetadata.height` (video ngang): tự đặt `requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE`. Khi `enabled == false`: trả về `SCREEN_ORIENTATION_UNSPECIFIED`, thoát Touch Lock & reset aspect-fill.
     - `onPlay` / `onPause` / `onDeactivated`: cập nhật `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON` (chỉ bật khi đang phát video hoặc đang fullscreen).
   - **Fullscreen Gesture & Quick Bar (`videoOverlayContainer` hiển thị khi `isFullscreen == true`):**
     - **Phản hồi chạm 1 lần tức thì (`0ms` trễ):** Không giữ bộ đệm `MotionEvent` để tránh làm chậm thanh điều khiển gốc của player. Touch listener kiểm tra cử chỉ trong `onInterceptTouchEvent` / `GestureDetector` không nuốt single-tap xuống `GeckoView`:
       - *Vuốt dọc nửa trái / nửa phải* (khi kéo dọc vượt `touchSlop` ở vùng trên 82% màn hình, chừa thanh seekbar đáy): chỉnh độ sáng cửa sổ (`screenBrightness` `0.05f..1.0f`) bên trái hoặc âm lượng `STREAM_MUSIC` bên phải kèm HUD `%`.
       - *Double-tap nửa trái / nửa phải* (`-10s` / `+10s`): kích hoạt trên các trang HTML5 video thông thường, **tự động nhường lại cho player gốc** trên các trang đã hỗ trợ double-tap native (như `youtube.com` / `m.youtube.com`) để tránh tua đúp `20s` hoặc xung đột play/pause.
     - **Thanh nút nhanh trên góc phải khi fullscreen** (tự mờ sau 3s, chạm nút nhỏ ở góc để mở lại):
       - Nút **Tốc độ** (`0.5x`, `0.75x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`, `2.5x`, `3.0x`).
       - Nút **Tua -10s / +10s** (luôn dùng được trên mọi trang kể cả YouTube hay player nhúng iframe).
       - Nút **Vừa màn hình (`Fit/Fill`)** (chuyển `cover` / `contain`).
       - Nút **Xoay màn hình** (Ngang ↔ Dọc thủ công).
       - Nút **Khóa cảm ứng (🔒 Touch Lock)**: khóa toàn bộ chạm vào video & gesture khi đang xem, chỉ giữ 1 nút mở khóa nhỏ ở góc (chạm 2 lần hoặc giữ 0.5s để mở khóa).
       - Nút **Thoát toàn màn hình**.

---

## 6. Verification & Build Plan

1. **Unit tests mới & mở rộng:**
   - `BrowserPrefsTest` (Robolectric): lưu/đọc `adGuardDnsEnabled` (default `true`), `popupBlockStrict` (default `true`), `antiNagUnlockEnabled` (default `true`), `cleanShareUrls` (default `true`), và `whitelistedHosts` (chuẩn hóa lowercase, xóa host).
   - `UrlUtilsTest`: `cleanTrackingParams` cắt bỏ `utm_*`, `fbclid`, `gclid`, `si`, `igshid` mà giữ nguyên các query có nghĩa (`v=...`, `q=...`, `page=...`).
   - `BrowserDatabaseTest`: `getFrequentSites(limit)` tổng hợp top trang hay truy cập chỉ từ lịch sử thường, không rò rỉ dữ liệu ẩn danh.
   - `TabManagerTest`: kiểm tra LRU suspend/hibernate tab nền (`suspendTab` giữ nguyên URL/title, đóng session, `selectTab` đánh thức lại), `privateWhitelistedHosts` RAM-only khi đóng tab ẩn danh, và lưu `blockedCount` / `blockedDomains`.
   - `VideoGestureMathTest` (pure JVM): tính toán phần trăm độ sáng, âm lượng, clamp tốc độ `0.5f..3.0f`, xác định vùng trái/phải và vùng tránh thanh seekbar đáy màn hình.
   - Chạy toàn bộ suite hiện có (`UrlUtilsTest`, `ExternalSchemeGuardTest`, `BrowserDatabaseTest`, `DownloadHelperTest`).
2. **Kiểm tra tài nguyên & APK:**
   - `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`
   - Kiểm tra `apksigner verify` bản release, xác nhận `releases/adblock-browser-arm64-v8a.apk` có dung lượng `< 100 MiB`, chứa đủ `assets/ublock/`, `assets/media_shield/`, và `lib/arm64-v8a/libxul.so`.
3. **GitHub & CI:**
   - Push toàn bộ mã nguồn + `releases/adblock-browser-arm64-v8a.apk` lên `origin/master` và xác nhận workflow `Android CI` pass.

---

## 7. Left to the Builder

- Tinh chỉnh khoảng ngưỡng `touchSlop` và vùng an toàn dưới đáy (ví dụ chừa 18% cạnh dưới màn hình khi fullscreen) để người dùng kéo thanh seekbar gốc của YouTube/video player không bị nhầm với gesture độ sáng/âm lượng.
- Chọn danh sách bộ lọc offline gọn nhẹ nhất để tổng APK vẫn giữ dưới 100 MiB.
- Xử lý tương thích `GeckoSession.MediaSession` và `WebExtension.Port` chính xác theo API GeckoView 162.
