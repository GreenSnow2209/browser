# Comprehensive Ad-Blocking, Performance & Video Support Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nâng cấp Khiên Browser với chặn quảng cáo 4 tầng (mặc định bật toàn bộ), tối ưu nhẹ/mượt trên Redmi Note 10S (`arm64-v8a`), giao diện 1 tay gọn nhẹ, và hỗ trợ xem video toàn màn hình nâng cao, sau đó build/verify APK release ký số (< 100 MiB) và push CI xanh lên GitHub.

**Architecture:** Giữ nguyên nền GeckoView `162` + uBlock Origin `1.78.2` cấu hình sẵn toàn bộ bộ lọc Việt Nam/Mobile/Annoyances offline, bổ sung DoH AdGuard DNS + ETP/Bounce/LNA/Fingerprinting trên `GeckoEngine`, kết hợp Companion WebExtension `media_shield` (`assets/media_shield/`) giao tiếp qua `WebExtension.Port` và `adbrowser-bridge.js` để điều khiển `<video>`, phân loại click chống popup, gỡ khóa cuộn anti-adblock, và tạm tắt Khiên (lưu RAM-only với Ẩn danh). Tầng Android dùng `TabManager` LRU hibernation, `Dispatchers.IO` cho toàn bộ SQLite, thanh đáy 1 tay 44dp, và `MediaSession.Delegate` + overlay cử chỉ 0ms trễ.

**Tech Stack:** Kotlin, AndroidX / Material 3, Mozilla GeckoView `162.0.20261218144139` (`arm64-v8a`), uBlock Origin `1.78.2`, WebExtension MV2 (`media_shield`), SQLiteOpenHelper, Coroutines/StateFlow, JUnit 4 + Robolectric.

**Spec:** [2026-12-27-adblock-perf-video-design.md](file:///home/antigravity/GreenSnow2209/browser/docs/superpowers/specs/2026-12-27-adblock-perf-video-design.md)

## Global Constraints

- Target ABI: `arm64-v8a` only, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 37.2`, R8 release minification enabled (`isMinifyEnabled = true`, `isShrinkResources = true`).
- Final signed release APK at `releases/adblock-browser-arm64-v8a.apk` MUST stay strictly `< 104,857,600` bytes (100 MiB GitHub limit) — target `<= 97 MiB`.
- All ad-blocking defaults MUST be `true` on fresh install (`adGuardDnsEnabled`, `popupBlockStrict`, `antiNagUnlockEnabled`, `cleanShareUrls`, plus uBlock `VIE-1`, `adguard-generic`, `adguard-mobile`, `adguard-popup-overlays`, `adguard-mobile-app-banners`, `adguard-spyware-url`, `adguard-cookies`, `ublock-cookies-adguard`, `ublock-annoyances`, `easylist-notifications`, `curben-phishing`, `block-lan`).
- Incognito isolation: private tabs never write to `history`, `frequentSites`, or `BrowserPrefs.whitelistedHosts`; per-site Shield pause in private tabs stays strictly in RAM (`TabManager.privateWhitelistedHosts` + uBlock `inMemoryFilters`) and clears on `closeAllPrivateTabs()`.
- All user-facing strings in `values/strings.xml` are Vietnamese.
- Single-tap latency on fullscreen video players MUST be `0ms` (never buffer `MotionEvent` for double-tap); double-tap seek defers to native player on `youtube.com` / `m.youtube.com` while swipe gestures leave the bottom 18% seekbar zone untouched.

## Review Focus

- `UrlUtils.cleanTrackingParams` on URLs with fragments (`#t=10s`), repeated query keys, or no query string must strip only tracking params (`utm_*`, `fbclid`, `gclid`, `yclid`, `mc_cid`, `mc_eid`, `igshid`, `si`, `ref_src`, `_hsenc`, `_hsmi`) without corrupting meaningful params (`v=...`, `q=...`).
- `TabManager` LRU hibernation must never close the active tab, must never hibernate private tabs, and must re-create + reload a hibernated tab's session seamlessly on `selectTab()`.
- `TabManager` private per-site whitelist (`privateWhitelistedHosts`) must never leak to normal tabs and must clear completely when `closeAllPrivateTabs()` runs.
- `VideoGestureMath` swipe/double-tap zone classification must ignore the bottom 18% seekbar safe zone and clamp brightness `[0.05f, 1.0f]` and speed `[0.5f, 3.0f]`.
- `BrowserDatabase.getFrequentSites` must aggregate only normal-tab `history` rows, exclude `about:` / `moz-extension:`, and never return entries from private browsing.

---

## File Structure

- `app/src/main/java/com/greensnow/adbrowser/data/BrowserPrefs.kt` (extend with adblock defaults & `whitelistedHosts`)
- `app/src/main/java/com/greensnow/adbrowser/util/UrlUtils.kt` (add `cleanTrackingParams` & `extractNormalizedHost`)
- `app/src/main/java/com/greensnow/adbrowser/data/BrowserDatabase.kt` (add `FrequentSite` + `getFrequentSites(limit)`)
- `app/src/main/java/com/greensnow/adbrowser/tabs/BrowserTab.kt` (add `blockedCount`, `trackerBlockedCount`, `blockedDomains`, `isHibernated`, `isSiteShieldPaused`)
- `app/src/main/java/com/greensnow/adbrowser/tabs/TabManager.kt` (add LRU hibernation, wake-up hook, block stats, `privateWhitelistedHosts`)
- `app/src/main/java/com/greensnow/adbrowser/util/VideoGestureMath.kt` (pure-JVM gesture zone/brightness/volume/speed math)
- `app/src/main/assets/ublock/assets/...` & `assets.json` & `js/adbrowser-bridge.js` & `background.html`
- `app/src/main/assets/media_shield/manifest.json`, `background.js`, `content.js`
- `app/src/main/java/com/greensnow/adbrowser/engine/GeckoEngine.kt` (TRR AdGuard DNS, Bounce Tracking, LNA, Fingerprinting, lowMemoryDetection, glMsaaLevel, `media_shield` registration, `uBlock` `WebExtension` accessor)
- `app/src/main/java/com/greensnow/adbrowser/ui/ShieldBottomSheet.kt` & `res/layout/bottom_sheet_shield.xml`
- `app/src/main/java/com/greensnow/adbrowser/ui/SettingsActivity.kt` & `res/layout/activity_settings.xml`
- `app/src/main/java/com/greensnow/adbrowser/ui/BookmarksActivity.kt` & `HistoryActivity.kt` (async DB I/O)
- `app/src/main/java/com/greensnow/adbrowser/ui/MainActivity.kt` & `res/layout/activity_main.xml` & `res/layout/view_home_page.xml` & `res/layout/view_video_overlay.xml` & `res/values/strings.xml` & `res/drawable/*.xml`
- `app/src/test/java/com/greensnow/adbrowser/BrowserPrefsTest.kt`, `VideoGestureMathTest.kt`, plus expanded `UrlUtilsTest.kt`, `BrowserDatabaseTest.kt`, `TabManagerTest.kt`

---

### Task 1: Extended Preferences & Clean Share URL (`BrowserPrefs`, `UrlUtils`)

**Files:**
- Modify: `app/src/main/java/com/greensnow/adbrowser/data/BrowserPrefs.kt`
- Modify: `app/src/main/java/com/greensnow/adbrowser/util/UrlUtils.kt`
- Create: `app/src/test/java/com/greensnow/adbrowser/BrowserPrefsTest.kt`
- Modify: `app/src/test/java/com/greensnow/adbrowser/UrlUtilsTest.kt`

**Interfaces:**
- Produces in `BrowserPrefs`:
  - `var adGuardDnsEnabled: Boolean` (default `true`)
  - `var popupBlockStrict: Boolean` (default `true`)
  - `var antiNagUnlockEnabled: Boolean` (default `true`)
  - `var cleanShareUrls: Boolean` (default `true`)
  - `fun isHostWhitelisted(host: String?): Boolean`
  - `fun setHostWhitelisted(host: String?, whitelisted: Boolean)`
  - `fun getWhitelistedHosts(): Set<String>`
- Produces in `UrlUtils`:
  - `fun extractNormalizedHost(url: String?): String`
  - `fun cleanTrackingParams(url: String): String`

- [ ] **Step 1: Write failing tests in `BrowserPrefsTest.kt` and `UrlUtilsTest.kt`**

Assert in `BrowserPrefsTest`:
- Fresh `BrowserPrefs` has `adGuardDnsEnabled == true`, `popupBlockStrict == true`, `antiNagUnlockEnabled == true`, `cleanShareUrls == true`.
- `setHostWhitelisted("Example.COM", true)` normalizes to lowercase and `isHostWhitelisted("example.com") == true`; removing sets it back to `false`.

Assert in `UrlUtilsTest`:
- `cleanTrackingParams("https://example.com/watch?v=abc123&utm_source=fb&fbclid=xyz#t=10s")` returns `"https://example.com/watch?v=abc123#t=10s"`.
- `cleanTrackingParams("https://youtu.be/dQw4w9WgXcQ?si=track123")` returns `"https://youtu.be/dQw4w9WgXcQ"`.
- `extractNormalizedHost("https://WWW.VnExpress.net:443/tin-tuc")` returns `"www.vnexpress.net"`.

- [ ] **Step 2: Run tests to verify failure**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.BrowserPrefsTest" --tests "com.greensnow.adbrowser.UrlUtilsTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `BrowserPrefs` and `UrlUtils` additions**

Use defensive copy (`HashSet(prefs.getStringSet(...) ?: emptySet())`) when mutating `StringSet` in `SharedPreferences` (Android requirement so mutations persist across restarts). Implement `cleanTrackingParams` via `java.net.URI` preserving scheme, authority, path, meaningful query parameters, and fragment.

- [ ] **Step 4: Run tests to verify pass**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.BrowserPrefsTest" --tests "com.greensnow.adbrowser.UrlUtilsTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/data/BrowserPrefs.kt app/src/main/java/com/greensnow/adbrowser/util/UrlUtils.kt app/src/test/java/com/greensnow/adbrowser/BrowserPrefsTest.kt app/src/test/java/com/greensnow/adbrowser/UrlUtilsTest.kt
git commit -m "feat: add adblock preference defaults, whitelist store, and clean share URLs"
```

---

### Task 2: Frequent Sites & Async Database Loading (`BrowserDatabase`, `BookmarksActivity`, `HistoryActivity`)

**Files:**
- Modify: `app/src/main/java/com/greensnow/adbrowser/data/BrowserDatabase.kt`
- Modify: `app/src/main/java/com/greensnow/adbrowser/ui/BookmarksActivity.kt`
- Modify: `app/src/main/java/com/greensnow/adbrowser/ui/HistoryActivity.kt`
- Modify: `app/src/test/java/com/greensnow/adbrowser/BrowserDatabaseTest.kt`

**Interfaces:**
- Produces in `BrowserDatabase.kt`:
  - `data class FrequentSite(val title: String, val url: String, val visitCount: Int)`
  - `fun getFrequentSites(limit: Int = 6): List<FrequentSite>`

- [ ] **Step 1: Write failing test in `BrowserDatabaseTest.kt`**

Assert:
- Recording normal visits (`example.com` x3, `vnexpress.net` x1) and private visits (`secret.com` x5) produces `getFrequentSites(6)` containing `example.com` first (`visitCount == 3`), `vnexpress.net` second, and zero `secret.com` or `about:home`.

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.BrowserDatabaseTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `FrequentSite` + `getFrequentSites` and move `BookmarksActivity` / `HistoryActivity` queries to `Dispatchers.IO`**

Query `history` with `GROUP BY url ORDER BY COUNT(*) DESC, MAX(visited_at) DESC LIMIT ?`, picking latest non-empty title via `MAX(title)` or subquery. Move DB calls in `BookmarksActivity` and `HistoryActivity` into `lifecycleScope.launch(Dispatchers.IO)` and set `setHasFixedSize(true)` on their RecyclerViews.

- [ ] **Step 4: Run test and compile check**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.BrowserDatabaseTest" compileDebugKotlin`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/data/BrowserDatabase.kt app/src/main/java/com/greensnow/adbrowser/ui/BookmarksActivity.kt app/src/main/java/com/greensnow/adbrowser/ui/HistoryActivity.kt app/src/test/java/com/greensnow/adbrowser/BrowserDatabaseTest.kt
git commit -m "feat: add frequent sites query and offload bookmarks/history SQLite to IO"
```

---

### Task 3: TabManager LRU Session Hibernation, Block Stats & RAM-Only Private Whitelist

**Files:**
- Modify: `app/src/main/java/com/greensnow/adbrowser/tabs/BrowserTab.kt`
- Modify: `app/src/main/java/com/greensnow/adbrowser/tabs/TabManager.kt`
- Modify: `app/src/test/java/com/greensnow/adbrowser/TabManagerTest.kt`

**Interfaces:**
- Produces in `BrowserTab`:
  - `val blockedCount: Int = 0`
  - `val trackerBlockedCount: Int = 0`
  - `val blockedDomains: List<String> = emptyList()`
  - `val isHibernated: Boolean = false`
  - `val isSiteShieldPaused: Boolean = false`
- Produces in `TabManager<S>`:
  - Constructor: `TabManager(private val sessionFactory: (isPrivate: Boolean, isDesktop: Boolean) -> S, private val sessionCloser: (S) -> Unit, private val maxLiveSessions: Int = 6, private val onSessionRecreated: ((BrowserTab, S) -> Unit)? = null)`
  - `fun hibernateBackgroundNormalTabs(keepCount: Int = 1): Int`
  - `fun recordBlockedDomain(tabId: String, domain: String)` (deduped, capped at 20)
  - `fun isPrivateHostWhitelisted(host: String?): Boolean`
  - `fun setPrivateHostWhitelisted(host: String?, whitelisted: Boolean)`
  - `fun getPrivateWhitelistedHosts(): Set<String>`

- [ ] **Step 1: Write failing tests in `TabManagerTest.kt`**

Assert:
- Opening 8 normal tabs with `maxLiveSessions = 3` keeps active + 2 most recent sessions live, hibernates older normal tabs (`isHibernated == true`, `session.closed == true`, `getSession(oldId) == null`), and never hibernates private tabs.
- `selectTab(hibernatedId)` recreates the session (`isHibernated == false`, `getSession(hibernatedId) != null`) and invokes `onSessionRecreated`.
- `hibernateBackgroundNormalTabs(keepCount = 1)` hibernates all background normal tabs except the active tab.
- `setPrivateHostWhitelisted("video.example", true)` marks `isPrivateHostWhitelisted("video.example") == true`, and `closeAllPrivateTabs()` clears `privateWhitelistedHosts`.

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.TabManagerTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `BrowserTab` fields and `TabManager` LRU / private whitelist / block stats**

Maintain `lruOrder: ArrayDeque<String>` updated on `openTab` and `selectTab`; enforce `maxLiveSessions` only on non-active normal tabs. Clear `privateWhitelistedHosts` inside `closeAllPrivateTabs()` and `closeAll()`.

- [ ] **Step 4: Run test to verify pass**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.TabManagerTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/tabs/ app/src/test/java/com/greensnow/adbrowser/TabManagerTest.kt
git commit -m "feat: add LRU tab hibernation, block stats, and RAM-only private whitelist to TabManager"
```

---

### Task 4: Offline uBlock Filter Bundle, Default Activation & `adbrowser-bridge.js`

**Files:**
- Create: `app/src/main/assets/ublock/assets/thirdparties/abpvn/abpvn_ublock.txt` (and local `.txt` files for AdGuard Mobile, AdGuard Generic, AdGuard Popup Overlays, AdGuard Mobile App Banners, AdGuard Cookies, AdGuard Spyware URL, EasyList Notifications, uBlock Annoyances, uBlock Cookies AdGuard, Phishing Blocklist, LAN Block)
- Modify: `app/src/main/assets/ublock/assets/assets.json`
- Create: `app/src/main/assets/ublock/js/adbrowser-bridge.js`
- Modify: `app/src/main/assets/ublock/background.html`

**Interfaces:**
- Produces external WebExtension message contract on `uBlock0@raymondhill.net`:
  - Message `{ action: "setSitePause", url: string, host: string, isPrivate: boolean, paused: boolean }` -> calls `µb.toggleTrustedStatus(url, '', paused)` for normal mode or `µb.addInMemoryFilter`/`removeInMemoryFilter("@@||" + host + "^$document")` for private mode; `{ action: "clearPrivatePauses" }` -> calls `µb.clearInMemoryFilters()`.

- [ ] **Step 1: Download the 12 filter lists into `app/src/main/assets/ublock/assets/` and verify total uncompressed size**

Ensure total uncompressed size of added `.txt` assets stays small (~8–15 MB uncompressed -> ~2–4 MB compressed in APK) so final release APK stays `< 100 MiB`. If any single list (like `curben-phishing`) is huge (> 8 MB), check size and keep the leanest variant or rely on network fetch for oversized optional lists while bundling `VIE-1`, `adguard-mobile`, `adguard-popup-overlays`, `adguard-mobile-app-banners`, `adguard-spyware-url`, `ublock-annoyances`, `ublock-cookies-adguard`, `block-lan` locally.

- [ ] **Step 2: Update `assets.json` to enable all 12 lists by default (`del(.off)`) with local asset fallback paths**

Keep remote HTTPS `contentURL` first and append local `assets/...` path so uBlock initializes offline immediately and auto-updates online later.

- [ ] **Step 3: Create `adbrowser-bridge.js` and load it in `background.html`**

Listen via `browser.runtime.onMessageExternal` accepting only `sender.id === "media-shield@greensnow.adbrowser"`. Import `µb` from `./background.js` and handle `setSitePause` (disk whitelist for normal, `inMemoryFilters` for private) and `clearPrivatePauses`.

- [ ] **Step 4: Verify `assets.json` is valid JSON and `assembleRelease` APK size stays `< 100 MiB`**

Run: `jq empty app/src/main/assets/ublock/assets/assets.json`

- [ ] **Step 5: Commit**

```bash
git add app/src/main/assets/ublock/
git commit -m "feat: bundle offline VN/AdGuard/Annoyance filters in uBlock and add whitelist bridge"
```

---

### Task 5: Companion WebExtension `media_shield` (`assets/media_shield/`)

**Files:**
- Create: `app/src/main/assets/media_shield/manifest.json`
- Create: `app/src/main/assets/media_shield/background.js`
- Create: `app/src/main/assets/media_shield/content.js`

**Interfaces:**
- Produces built-in WebExtension ID `"media-shield@greensnow.adbrowser"` with native messaging port `"media_shield"`:
  - Native -> Extension commands: `{ type: "SET_SPEED", speed: number }`, `{ type: "SEEK_BY", delta: number }`, `{ type: "SET_ASPECT_FILL", fill: boolean }`, `{ type: "QUERY_VIDEO" }`, `{ type: "SYNC_HOST_POLICY", pausedHosts: string[], antiNagUnlock: boolean, popupBlockStrict: boolean }`, `{ type: "UBLOCK_SITE_PAUSE", url: string, host: string, isPrivate: boolean, paused: boolean }`, `{ type: "UBLOCK_CLEAR_PRIVATE" }`.
  - Extension -> Native events: `{ type: "TRUSTED_BLANK_CLICK", url: string, ts: number }`, `{ type: "POPUP_BLOCKED_DOM", url: string }`, `{ type: "VIDEO_STATE", hasVideo: boolean, speed: number, aspectFill: boolean }`.

- [ ] **Step 1: Create `manifest.json` (`manifest_version: 2`, `gecko.id: "media-shield@greensnow.adbrowser"`, permissions `activeTab`, `tabs`, `<all_urls>`, `nativeMessaging`, `geckoViewAddons`)**

- [ ] **Step 2: Create `background.js`**

Connect native port `browser.runtime.connectNative("media_shield")`, forward native video/policy commands to the active tab (`browser.tabs.query({ active: true })`), forward `UBLOCK_SITE_PAUSE` / `UBLOCK_CLEAR_PRIVATE` to `"uBlock0@raymondhill.net"` via `browser.runtime.sendMessage`, and relay content script events back to Android.

- [ ] **Step 3: Create `content.js` (`run_at: "document_start"`, `all_frames: true`)**

Implement:
- Validated `<a target="_blank">` trusted click detector (checks `ev.isTrusted`, walks up to `<a>`, ensures no transparent full-screen ad overlay covers it) posting `TRUSTED_BLANK_CLICK`.
- Smart `window.open` guard when `popupBlockStrict` is active and host is not paused (blocks non-user-initiated `window.open` and emits `POPUP_BLOCKED_DOM`).
- Video finder (`document.fullscreenElement?.querySelector('video')` or largest playing `<video>`) supporting `SET_SPEED`, `SEEK_BY`, `SET_ASPECT_FILL` (`object-fit: cover !important`), and `QUERY_VIDEO`.
- Lightweight `antiNagUnlock` observer/check (runs only on non-paused hosts, capped frequency) restoring `overflow` on `html`/`body` and hiding adblock-nag modals when blocking scroll.

- [ ] **Step 4: Validate JSON and JS syntax**

Run: `jq empty app/src/main/assets/media_shield/manifest.json && node --check app/src/main/assets/media_shield/background.js && node --check app/src/main/assets/media_shield/content.js`
Expected: Exit 0.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/assets/media_shield/
git commit -m "feat: add media_shield companion WebExtension for video controls, popup guard, and anti-nag unlock"
```

---

### Task 6: GeckoEngine Hardening, Dual WebExtension Integration & Settings UI

**Files:**
- Modify: `app/src/main/java/com/greensnow/adbrowser/engine/GeckoEngine.kt`
- Modify: `app/src/main/java/com/greensnow/adbrowser/ui/SettingsActivity.kt`
- Modify: `app/src/main/res/layout/activity_settings.xml`
- Modify: `app/src/main/res/values/strings.xml`

**Interfaces:**
- Produces in `GeckoEngine`:
  - `val uBlockExtension: StateFlow<WebExtension?>`
  - `val mediaShieldExtension: StateFlow<WebExtension?>`
  - `fun updateAdGuardDns(enabled: Boolean)`
  - `fun syncMediaShieldPolicy(pausedHosts: Set<String>, antiNagUnlock: Boolean, popupBlockStrict: Boolean)`
  - `fun sendVideoCommand(type: String, payload: JSONObject = JSONObject())`
  - `fun setUBlockSitePause(url: String, host: String, isPrivate: Boolean, paused: Boolean)`
  - `fun clearUBlockPrivatePauses()`
  - `fun setOnMediaShieldEventListener(listener: (JSONObject) -> Unit)`

- [ ] **Step 1: Update `GeckoEngine.kt`**

Configure `ContentBlocking` (`EtpLevel.STRICT`, `EtpCategory.STRICT`, `BounceTrackingProtectionMode.BOUNCE_TRACKING_PROTECTION_MODE_ENABLED`, `emailTrackerBlockingPrivateMode(true)`), `GeckoRuntimeSettings` (`trustedRecursiveResolverMode` + `https://dns.adguard-dns.com/dns-query`, `lnaBlocking(true)`, `lnaBlockTrackers(true)`, `lnaEnabled(true)`, `fingerprintingProtection(true)`, `lowMemoryDetection(true)`, `glMsaaLevel(0)`). Install both `uBlock` and `media_shield` via `ensureBuiltIn` + `setAllowedInPrivateBrowsing(..., true)`, and bind `WebExtension.MessageDelegate` on `media_shield` for the `"media_shield"` port.

- [ ] **Step 2: Update `SettingsActivity.kt`, `activity_settings.xml`, and `strings.xml`**

Add toggles (all defaulting to ON from `BrowserPrefs`):
- `switchAdGuardDns`: "Chặn quảng cáo DNS (AdGuard DoH)" -> updates `prefs.adGuardDnsEnabled` + `GeckoEngine.updateAdGuardDns(checked)`
- `switchPopupStrict`: "Chặn popup & chuyển hướng ẩn" -> updates `prefs.popupBlockStrict` + syncs policy
- `switchAntiNag`: "Tự gỡ khóa cuộn & lớp phủ chống AdBlock" -> updates `prefs.antiNagUnlockEnabled` + syncs policy
- `switchCleanShare`: "Tự làm sạch tham số theo dõi khi chia sẻ" -> updates `prefs.cleanShareUrls`

- [ ] **Step 3: Compile & run lint check**

Run: `./gradlew compileDebugKotlin testDebugUnitTest`
Expected: PASS.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/engine/GeckoEngine.kt app/src/main/java/com/greensnow/adbrowser/ui/SettingsActivity.kt app/src/main/res/layout/activity_settings.xml app/src/main/res/values/strings.xml
git commit -m "feat: harden GeckoEngine with DoH, LNA, Bounce/Memory optimizations and wire settings"
```

---

### Task 7: Video Gesture Math & Fullscreen Video Overlay (`VideoGestureMath`, `view_video_overlay.xml`)

**Files:**
- Create: `app/src/main/java/com/greensnow/adbrowser/util/VideoGestureMath.kt`
- Create: `app/src/main/res/layout/view_video_overlay.xml`
- Create: `app/src/test/java/com/greensnow/adbrowser/VideoGestureMathTest.kt`
- Add vector drawables in `app/src/main/res/drawable/` (`ic_home.xml`, `ic_lock_open.xml`, `ic_speed.xml`, `ic_fit_screen.xml`, `ic_rotate.xml`, `ic_fullscreen_exit.xml`, `ic_clean.xml`, `ic_replay_10.xml`, `ic_forward_10.xml`)

**Interfaces:**
- Produces in `VideoGestureMath`:
  - `enum class GestureSide { LEFT, RIGHT }`
  - `fun isInGestureSafeZone(y: Float, height: Float): Boolean` (top 82% of screen, ignoring bottom 18% seekbar zone)
  - `fun classifySide(x: Float, width: Float): GestureSide`
  - `fun computeBrightness(current: Float, deltaY: Float, viewHeight: Float): Float` (clamped `0.05f..1.0f`)
  - `fun computeVolume(current: Int, maxVolume: Int, deltaY: Float, viewHeight: Float): Int` (clamped `0..maxVolume`)
  - `fun shouldDelegateDoubleTapToNativePlayer(url: String?): Boolean` (`true` for `youtube.com` / `m.youtube.com` / `youtu.be`)
  - `fun clampPlaybackSpeed(speed: Float): Float` (`0.5f..3.0f`)

- [ ] **Step 1: Write failing tests in `VideoGestureMathTest.kt`**

Assert all 6 functions covering boundary conditions (`y = 0.85f * h` -> `false`, `y = 0.5f * h` -> `true`, brightness/volume clamping, `youtube.com` vs `phimmoi` host delegation).

- [ ] **Step 2: Run test to verify failure**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.VideoGestureMathTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `VideoGestureMath.kt`, icons, and `view_video_overlay.xml`**

Create `view_video_overlay.xml` with:
- Center HUD card (brightness % / volume % / `-10s` / `+10s` indicator, `visibility="gone"`).
- Top-right quick bar (`llVideoQuickBar`): `-10s`, `+10s`, `1.0x` speed pill, `Fit/Fill`, `Rotate`, `Touch Lock 🔒`, `Exit Fullscreen`.
- Small floating `btnToggleQuickBar` (shown when quick bar auto-hides) and `btnUnlockTouch` (shown only in Touch Lock mode, requiring double-tap or long-press to unlock).

- [ ] **Step 4: Run test to verify pass**

Run: `./gradlew testDebugUnitTest --tests "com.greensnow.adbrowser.VideoGestureMathTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/util/VideoGestureMath.kt app/src/main/res/layout/view_video_overlay.xml app/src/main/res/drawable/ app/src/test/java/com/greensnow/adbrowser/VideoGestureMathTest.kt
git commit -m "feat: add VideoGestureMath and fullscreen video control overlay layout"
```

---

### Task 8: Compact 1-Hand UI, Home Frequent Sites + Quick Clean & Enhanced Shield Sheet

**Files:**
- Modify: `app/src/main/res/layout/activity_main.xml`
- Modify: `app/src/main/res/layout/view_home_page.xml`
- Modify: `app/src/main/res/layout/bottom_sheet_shield.xml`
- Modify: `app/src/main/java/com/greensnow/adbrowser/ui/ShieldBottomSheet.kt`
- Modify: `app/src/main/res/values/strings.xml`

**Interfaces:**
- Produces in `ShieldBottomSheet`:
  - `Listener`: adds `fun onToggleSiteShieldPause(paused: Boolean)`
  - `newInstance(isPrivate: Boolean, isDesktopMode: Boolean, isSitePaused: Boolean, host: String, blockedCount: Int, trackerBlockedCount: Int, blockedDomains: List<String>)`

- [ ] **Step 1: Update `activity_main.xml`**

- Top toolbar: `[btnShield + tvShieldBadge]` + `[urlBarBox: ivSecurityIcon, etUrl, btnReloadUrl (visible when not focused & not home), btnClearUrl]` (remove `btnTabs` and `btnMenu` from top bar for ultra-clean wide URL bar, fixing `NestedWeights` if needed).
- Add compact 44dp `bottomBar` constrained to bottom of `rootContainer` with 5 balanced buttons: `btnNavBack`, `btnNavForward`, `btnNavHome`, `btnTabs` (`tvTabCount`), `btnMenu`.
- Include `view_video_overlay.xml` (`id="@+id/videoOverlay"`) inside `contentContainer` (`visibility="gone"`).

- [ ] **Step 2: Update `view_home_page.xml`**

Keep clean layout: Search card + compact horizontal row with `[Tab Ẩn danh]` and `[Dọn nhanh 🧹]` pills + **"Hay truy cập"** compact 2x3 grid/chip container (`gridFrequentSites`) + **"Dấu trang đã lưu"** list.

- [ ] **Step 3: Update `bottom_sheet_shield.xml` and `ShieldBottomSheet.kt`**

Show total blocked count (`blockedCount + trackerBlockedCount`), host name, switch **"Tạm tắt Khiên cho trang này"** (`switchSiteShield`), scrollable/compact recent blocked domains chip/text list, desktop mode switch, and uBlock dashboard button.

- [ ] **Step 4: Verify XML & Kotlin compilation**

Run: `./gradlew compileDebugKotlin`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/res/layout/ app/src/main/res/values/strings.xml app/src/main/java/com/greensnow/adbrowser/ui/ShieldBottomSheet.kt
git commit -m "feat: add compact 1-hand bottom bar, quick clean home, and enhanced Shield sheet"
```

---

### Task 9: Wire Ad-Block, Performance Optimization & Video Features in `MainActivity.kt`

**Files:**
- Modify: `app/src/main/java/com/greensnow/adbrowser/ui/MainActivity.kt`

**Interfaces:**
- Consumes all interfaces from Tasks 1–8.

- [ ] **Step 1: Wire `TabManager` with LRU (`maxLiveSessions = 6`), `onSessionRecreated`, `onTrimMemory`, and RAM bookmark cache**

- Preload `bookmarkedUrls` in `lifecycleScope.launch(Dispatchers.IO)` and update on bookmark add/remove.
- On `onTrimMemory(level >= TRIM_MEMORY_RUNNING_LOW)`, call `tabManager.hibernateBackgroundNormalTabs(1)` and update `attachedTabIds`.
- In `observeTabState()`, if a newly selected tab was hibernated or newly recreated, ensure delegates are attached and `session.loadUri(tab.url)` is triggered cleanly.

- [ ] **Step 2: Wire 4-layer Ad-Block, `ActionDelegate`, `ContentBlocking.Delegate`, Smart Popup Guard & Per-Site Pause**

- Attach `uBlockExtension` `ActionDelegate` to read `action.badgeText` -> update `tab.blockedCount` and `tvShieldBadge`.
- Attach `ContentBlocking.Delegate` (`onContentBlocked`) -> `tabManager.recordBlockedDomain(tabId, domain)` and increment `trackerBlockedCount`.
- Apply host whitelist check (`isPrivate` -> `tabManager.isPrivateHostWhitelisted`, normal -> `prefs.isHostWhitelisted`) to `session.settings.useTrackingProtection`, `btnShield` tint/badge, and `ShieldBottomSheet.onToggleSiteShieldPause`.
- On `onNewSession`: compare against `lastTrustedBlankClick` (from `media_shield`); if `prefs.popupBlockStrict` is on and click is NOT a verified `<a target="_blank">` within 1.5s, return `null` and show Snackbar **"Đã chặn popup — Mở"**.
- Apply `UrlUtils.cleanTrackingParams` in `action_share` when `prefs.cleanShareUrls` is true.

- [ ] **Step 3: Wire Bottom Bar, Quick Clean, Frequent Sites & Advanced Fullscreen Video Overlay**

- Wire `btnNavBack`, `btnNavForward`, `btnNavHome`, `btnReloadUrl`, `btnHomeQuickClean`, and `gridFrequentSites` (populated on `Dispatchers.IO`). Hide `bottomBar` in fullscreen video or when `etUrl` has focus.
- Attach `GeckoSession.MediaSession.Delegate`:
  - `onFullscreen`: auto-set `SCREEN_ORIENTATION_SENSOR_LANDSCAPE` when `elementMetadata.width > elementMetadata.height`, reset to `SCREEN_ORIENTATION_UNSPECIFIED` on exit, toggle `videoOverlay` visibility, clear Touch Lock on exit.
  - `onPlay` / `onPause` / `onDeactivated`: update `FLAG_KEEP_SCREEN_ON`.
- Implement fullscreen `videoOverlay` touch handling (swipe left/right brightness/volume in safe top 82%, double-tap `-10s/+10s` when `!VideoGestureMath.shouldDelegateDoubleTapToNativePlayer(active.url)`, zero-delay single tap pass-through, Touch Lock mode, speed picker `0.5x..3.0x`, `Fit/Fill`, `Rotate`, `-10s/+10s`, `Exit`).

- [ ] **Step 4: Run full unit test suite & lint**

Run: `./gradlew testDebugUnitTest lintDebug`
Expected: PASS, 0 fatal lint issues.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/ui/MainActivity.kt
git commit -m "feat: integrate 4-layer adblock, tab hibernation, 1-hand UI, and video controls in MainActivity"
```

---

### Task 10: Final Verification, Signed Release APK (< 100 MiB), Code Review & GitHub Push

**Files:**
- Modify: `releases/adblock-browser-arm64-v8a.apk`
- Update: `README.md` (document new features: AdGuard DNS, VN/Mobile filters, per-site Shield, 1-hand bottom bar, video speed/gesture/Touch Lock/Fit-Fill)

- [ ] **Step 1: Update `README.md` with new capabilities**

- [ ] **Step 2: Run full test, lint, and signed debug + release build**

Run: `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease --console=plain`
Expected: `BUILD SUCCESSFUL`, 100% unit tests PASS.

- [ ] **Step 3: Verify signed APK signature, contents, and `< 100 MiB` size**

Run:
- `/opt/android-sdk/build-tools/36.0.0/apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk`
- `stat -c '%s %n' app/build/outputs/apk/release/app-release.apk` (MUST be `< 104857600`)
- `unzip -l app/build/outputs/apk/release/app-release.apk | grep -E "lib/arm64-v8a/libxul.so|assets/ublock/manifest.json|assets/media_shield/manifest.json"`
Copy to `releases/adblock-browser-arm64-v8a.apk`.

- [ ] **Step 4: Dispatch fresh code-review subagent on branch diff & fix any issues found**

- [ ] **Step 5: Commit, push to `origin master`, and verify GitHub Actions CI run passes**

Run: `git push -u origin master` and `gh run watch ... --exit-status`
Expected: `conclusion: success`.
