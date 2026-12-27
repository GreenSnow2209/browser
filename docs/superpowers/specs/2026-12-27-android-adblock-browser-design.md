# Design Doc: Android Ad-Block Browser (GeckoView + uBlock Origin)

**Date:** 2026-12-27  
**Target Device:** Xiaomi Redmi Note 10S (`arm64-v8a`, Android 11–13 / MIUI)  
**Repository:** `https://github.com/GreenSnow2209/browser`

---

## 1. Intent & Why

Build a straightforward, everyday Android web browser tailored for a **Xiaomi Redmi Note 10S** that prioritizes two pain points of modern mobile browsing:
1. **Aggressive, reliable ad blocking:** Most lightweight Android browsers only block basic ad domains and still let popups, overlays, anti-adblock nags, redirect hijacks, and video ads slip through. This app embeds **uBlock Origin** directly inside **Mozilla GeckoView**, delivering desktop-grade filtering on mobile.
2. **Search without forced Google sign-in:** Google increasingly forces sign-in or bot verification on clean/incognito sessions. The browser defaults to **Startpage** (which serves Google search results privately without ever requiring a Google account), while allowing the user to switch to **DuckDuckGo**, **Brave Search**, or **Google** in Settings or from the search bar.

The user wants a normal, familiar browser experience (tabs, incognito tabs, bookmarks, history, downloads, desktop mode, find-in-page) without bloat, compiled into an installable APK and pushed to GitHub.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- **Near-total ad/popup/tracker blocking:** Bundle official **uBlock Origin** (`uBlock0@raymondhill.net`) as a built-in WebExtension in GeckoView, auto-granted permissions, and enabled in **both normal and private (incognito) tabs**, combined with GeckoView's `STRICT` Enhanced Tracking Protection.
- **Zero-login default search:** Default to Startpage (`https://www.startpage.com/sp/search?query=%s`), with configurable fallback engines (DuckDuckGo, Brave Search, Google).
- **Normal + Incognito browsing:** Multi-tab support with separate Normal tabs (history saved locally) and Incognito tabs (`usePrivateMode(true)`, zero history/cookie persistence).
- **Standard browser essentials:** URL/search omnibox, back/forward/reload, tab switcher, bookmarks, history, find-in-page, desktop site toggle, fullscreen video, file downloads, share link, and safe external-intent confirmation.
- **Deliverables:** Complete Android Kotlin project, unit tests + lint/build verification, installable `arm64-v8a` APK built and verified locally, and all source code pushed to `https://github.com/GreenSnow2209/browser` (plus a GitHub Actions workflow to build APKs on push).

### Non-Goals
- Multi-ABI fat APKs (only `arm64-v8a` is targeted for Redmi Note 10S to keep APK size manageable).
- Cloud sync, user accounts, built-in VPN, news feed, crypto wallet, or general extension store UI.
- Custom Chromium/WebView compilation.

### Anti-Goals
- **Broken or half-configured uBlock Origin:** Silently failing to grant permissions or leaving uBlock disabled in incognito tabs would defeat the primary requirement.
- **Incognito leaks:** Writing incognito URLs, titles, or search queries to history or autocomplete storage.
- **Ad-driven app hijacking:** Allowing `intent://`, `market://`, or custom-scheme redirects to launch Play Store or external apps without explicit user confirmation.

---

## 3. Constraints & Environment

- **Target Hardware/OS:** Xiaomi Redmi Note 10S (`arm64-v8a`, MediaTek Helio G95, MIUI Android 11–13). Minimum SDK `26` (Android 8.0), Target/Compile SDK `35` or `36` (matching GeckoView `162.x` AndroidX dependencies).
- **Host Environment:** Windows machine currently has JDK 11 (`corretto-11.0.25`) and no `ANDROID_HOME` configured yet. The build phase must install/configure JDK 17+ and Android SDK command-line tools (`platforms`, `build-tools`, `platform-tools`) to compile and test locally.
- **APK Size:** `geckoview-arm64-v8a` AAR is ~94 MB; configuring ABI filtering (`abiFilters += "arm64-v8a"`) and `packaging { jniLibs { useLegacyPackaging = true } }` compresses native libraries inside the APK (targeting ~50–70 MB, well under GitHub's 100 MB file limit) and keeps installs fast on Redmi Note 10S.
- **Signing:** Produce both `arm64-v8a` debug APK and release-signed APK locally (using an auto-generated local release keystore excluded from git via `.gitignore`, so MIUI can install and upgrade cleanly without `debuggable` overhead). CI builds debug/unsigned release APKs as workflow artifacts.

---

## 4. Approaches Considered

1. **GeckoView + Bundled uBlock Origin (`uBlock0@raymondhill.net`) — Selected**
   - Uses `org.mozilla.geckoview:geckoview-arm64-v8a` from `https://maven.mozilla.org/maven2/` and unpacks the official uBlock Origin Firefox `.xpi` release into `app/src/main/assets/ublock/`.
   - **Pros:** Real uBlock Origin engine (network filters, EasyList/uBlock filters, cosmetic CSS hiding, scriptlet injection, popup/anti-adblock defense), actively maintained by Mozilla & gorhill.
   - **Cons:** Larger APK (~75–90 MB) and slightly higher cold-start memory than system WebView.
2. **Android System WebView + Custom EasyList Blocker — Rejected**
   - **Pros:** Tiny APK (~10 MB), instant startup.
   - **Cons:** Cannot run full uBlock scriptlets/CNAME/advanced cosmetic rules reliably; struggles against aggressive popups, redirects, and embedded video ads.
3. **Local VPN DNS Blocker + WebView — Rejected**
   - **Cons:** Requires `VpnService` permission, conflicts with user VPNs, domain-only blocking leaves empty ad frames and fails on first-party/inline ads.

---

## 5. Architecture & Implementation Design

### 5.1 Tech Stack
- **Language & UI:** Kotlin, XML layouts + ViewBinding, Material Components (Material 3), `AppCompatActivity`, `RecyclerView`, `LiveData`/`StateFlow` + Coroutines. (Avoids Compose/Kotlin compiler plugin friction with GeckoView's traditional `View` host.)
- **Browser Engine:** `org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261218144139` (from `https://maven.mozilla.org/maven2/`).
- **Persistence:** SQLite via `androidx.room` (or lightweight `SQLiteOpenHelper` + `SharedPreferences` — Room with KSP or simple SQLiteOpenHelper; `SQLiteOpenHelper` avoids annotation processor / KSP version conflicts with Kotlin 2.4.x while remaining fast, testable, and dependency-light).
- **Testing:** JUnit 4 + Kotlin test / Robolectric (or pure JVM unit tests for domain logic + Android lint + Gradle assembleDebug/assembleRelease verification).

### 5.2 Ad & Popup Blocking (`GeckoRuntime` + uBlock Origin)
- **Bundling uBlock Origin:**
  - Download official latest signed Firefox release `uBlock0_<version>.firefox.signed.xpi` from `gorhill/uBlock` GitHub releases (`1.78.2` or latest) and extract its contents into `app/src/main/assets/ublock/` (containing `manifest.json` at root).
  - Verify `manifest.json` ID (`uBlock0@raymondhill.net`).
- **Runtime Initialization (`BrowserApplication` / `GeckoEngine`):**
  - Build `GeckoRuntimeSettings`:
    - `ContentBlocking.Settings`: `EnhancedTrackingProtectionLevel.STRICT`, `AntiTracking.STRICT`, `SafeBrowsing.DEFAULT`, `CookieBehavior.ACCEPT_NON_TRACKERS`.
    - `allowInsecureConnections` left secure by default (standard HTTP allowed for normal browsing if needed, or HTTPS-Only optional toggle in Settings).
  - Set `runtime.webExtensionController.promptDelegate` **before** calling `ensureBuiltIn`:
    - On `onInstallPromptRequest`, if `extension.id == "uBlock0@raymondhill.net"`, return `GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, true, false))` (auto-allow + allow in private browsing).
  - Call `runtime.webExtensionController.ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net")`.
  - On completion, explicitly call `runtime.webExtensionController.setAllowedInPrivateBrowsing(extension, true)` so uBlock Origin runs in incognito tabs too.
  - Expose uBlock status & direct button to open uBlock's dashboard/options URL (`extension.metaData?.optionsPageUrl`) in a browser tab from the Shield menu (keeping the Shield menu simple, lightweight, and reliable without a nested popup `GeckoView`).
- **Anti-Redirect & Popup Protection (`NavigationDelegate`):**
  - Inspect `onLoadRequest` URIs:
    - Standard `http://`, `https://`, `about:`, `moz-extension:`, `data:`, `blob:` are handled normally.
    - External schemes (`intent://`, `market://`, `tel:`, `mailto:`, etc.): block automatic redirects; only prompt the user via a Snackbar ("Mở liên kết bằng ứng dụng ngoài?") when appropriate, preventing silent Play Store/ad app hijacks.
  - Handle `onNewSession` cleanly: when a page opens a target=`_blank` link via user action, open a new tab inheriting the parent tab's `isPrivate` flag.

### 5.3 Search Engine & URL Handling
- **Supported Search Engines (`SearchEngine` enum):**
  - `STARTPAGE` (Default): `https://www.startpage.com/sp/search?query=%s`
  - `DUCKDUCKGO`: `https://duckduckgo.com/?q=%s`
  - `BRAVE`: `https://search.brave.com/search?q=%s`
  - `GOOGLE`: `https://www.google.com/search?q=%s`
- **Omnibox Parsing (`UrlUtils`):**
  - Trims whitespace.
  - If input has a valid scheme (`http://`, `https://`, `about:`, `moz-extension:`), load directly.
  - If input looks like a domain/host (no spaces, contains `.` with valid TLD/IPv4/port, or `localhost`), prepend `https://`.
  - Otherwise URL-encode as UTF-8 and format into the selected `SearchEngine` template.
- **UX:**
  - Setting persisted in `SharedPreferences` (`BrowserPrefs`).
  - While the address bar is focused, display compact 1-tap engine selector chips (`Startpage | DuckDuckGo | Brave | Google`) below the bar so switching engines for a single search or changing default is effortless.

### 5.4 Browser Features & UI Layout
- **UI Language:** All user-facing UI strings (`values/strings.xml`) are in **Vietnamese** (matching the user's request), so the app displays Vietnamese consistently regardless of MIUI system locale.
- **Main Screen (`MainActivity`):**
  - **Top Address Toolbar:**
    - Shield/uBlock button (green/active badge; tap opens protection sheet with link to uBlock dashboard & desktop-site toggle).
    - Address/Search `EditText` (shows clean URL or "Tìm kiếm với Startpage..." placeholder; highlights full URL on tap; clear button when editing).
    - Tab counter button (shows count; purple/mask tint in incognito mode; opens Tab Switcher modal sheet).
    - Overflow menu (`⋮`): Back/Forward/Reload row at top of menu, New Tab, New Incognito Tab, Bookmark this page, Desktop Site toggle, Find in Page, Bookmarks, History, Downloads, Settings.
  - **Progress Bar:** Thin 2dp horizontal progress bar directly under toolbar (`ProgressDelegate.onProgressChange`).
  - **Content Area:** `GeckoView` bound to the currently active `GeckoSession`.
  - **Home / New Tab View:** Clean lightweight overlay shown when active tab URL is `about:home` (or initial blank tab), featuring a search prompt card, quick Incognito toggle, and pinned Bookmarks grid.
  - **Find-in-Page Bar:** Collapsible bar with query input, match counter (`finderDisplay` / `session.finder`), prev/next buttons, and close button.
  - **Fullscreen Video:** `ContentDelegate.onFullScreen` hides toolbar and system bars via `WindowInsetsControllerCompat` and restores on exit or hardware Back press.
- **Tabs & Incognito Isolation (`TabManager`):**
  - Maintains `List<BrowserTab>` in memory (active session + normal tab metadata persisted for session restore if desired, while **private tabs are strictly in-memory only**).
  - Switching tabs detaches/reattaches `GeckoView.setSession(tab.session)`.
  - Tab Switcher bottom sheet shows Normal tabs and Incognito tabs clearly separated, with `+ Tab mới`, `+ Ẩn danh`, and `Đóng tất cả ẩn danh` actions.
  - Hardware Back button: closes Find-in-Page or Fullscreen if active -> goes back in `GeckoSession` if `canGoBack` -> closes child tab or exits app gracefully.
- **History, Bookmarks & Storage (`BrowserDatabase` via `SQLiteOpenHelper`):**
  - Tables: `bookmarks(id, title, url, created_at)` and `history(id, title, url, visited_at)`.
  - History insertion **explicitly checks `!tab.isPrivate`**; incognito browsing never touches SQLite or `SharedPreferences` search history.
  - History screen supports search filter, item deletion, and "Xóa toàn bộ lịch sử".
  - Bookmarks screen supports opening in current/new tab and deleting.
- **Downloads (`ContentDelegate.onExternalResponse`):**
  - Uses `DownloadManager` for standard `http`/`https` downloads to public `Downloads` directory (no storage permission needed on Android 10–13) and shows a Snackbar with download status; falls back to `MediaStore.Downloads` stream write if `DownloadManager` cannot handle a response body.
- **Permissions (`PermissionDelegate`):**
  - Maps GeckoView `ContentPermission` (`PERMISSION_GEOLOCATION`, `PERMISSION_MEDIA_KEY_SYSTEM_ACCESS`, `PERMISSION_AUTOPLAY_AUDIBLE`, `PERMISSION_DESKTOP_NOTIFICATION`, etc.) and `AndroidPermission` (camera/mic/location) to Android runtime permission requests when needed, denying risky defaults safely.

---

## 6. Verification & Build Plan

1. **Unit Tests (JVM):**
   - `UrlUtilsTest`: URL vs search query detection, Startpage/DuckDuckGo/Brave/Google URL encoding, IPv4/localhost/scheme handling.
   - `IntentFilterTest`: Blocking/prompting `intent://` and `market://` schemes vs allowing `http`/`https`.
   - `BrowserDatabaseTest` (or repository tests with Robolectric/in-memory): Bookmarks CRUD, history CRUD, verifying private-tab events do not record history.
   - `TabManagerTest`: Normal vs incognito tab lifecycle, closing active tab selects neighbor, closing all incognito tabs leaves normal tabs intact.
2. **Android Build & Lint Verification:**
   - `./gradlew testDebugUnitTest`
   - `./gradlew lintDebug`
   - `./gradlew assembleDebug` and `./gradlew assembleRelease` (signed with local keystore)
   - Verify generated APK contains `lib/arm64-v8a/libxul.so` and `assets/ublock/manifest.json` using `unzip`/`aapt2` or zip listing.
3. **GitHub Delivery:**
   - `.gitignore` excludes `.gradle/`, `build/`, `*.keystore`, `*.jks`, `local.properties`, and `app/build/**/*.apk`.
   - Copy the verified signed release APK to `releases/adblock-browser-arm64-v8a.apk` (checking file size < 95 MB so GitHub accepts it cleanly in git) and commit it alongside the full Android source code, unpacked `assets/ublock/`, tests, `README.md` (with APK build/install instructions), and `.github/workflows/android.yml`.
   - Push everything to `https://github.com/GreenSnow2209/browser` and verify remote push succeeded.

---

## 7. Left to the Builder

- Exact color palette, icon vector drawables, and Material 3 spacing details.
- Exact Gradle/AGP/Kotlin plugin versions compatible with `geckoview-arm64-v8a:162.0.20261218144139` and JDK 17+.
- Setting up the local Android SDK (`platforms`, `build-tools`) and JDK 17+ on the Windows host.
- Handling MIUI edge cases (e.g., `network_security_config` if needed, `android:usesCleartextTraffic="true"` for local/HTTP sites, hardware Back gesture / `OnBackPressedCallback`).
