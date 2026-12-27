# Android Ad-Block Browser Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a clean, everyday Vietnamese Android browser for Xiaomi Redmi Note 10S (`arm64-v8a`) powered by Mozilla GeckoView + bundled uBlock Origin (`uBlock0@raymondhill.net`) with Startpage as the zero-login default search engine, build and verify the `arm64-v8a` release APK, and push source + APK to GitHub.

**Architecture:** Single-activity Material 3 Android app (`MainActivity`) backed by a singleton `GeckoRuntime` (`GeckoEngine`) that loads unpacked uBlock Origin from `assets/ublock/` via `ensureBuiltIn()` and enables it in both normal and private browsing sessions. Pure-Kotlin domain utilities (`UrlUtils`, `ExternalSchemeGuard`, `TabManager`) and SQLite persistence (`BrowserDatabase`) are cleanly separated from Android UI so they can be thoroughly unit-tested with JUnit 4 + Robolectric.

**Tech Stack:** Kotlin, Android Gradle Plugin 8.x, Gradle 8.x/9.x, JDK 17+, `org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261218144139`, Official uBlock Origin (`1.78.2` Firefox `.xpi` unpacked), Material Components, SQLiteOpenHelper, JUnit 4 + Robolectric.

**Spec:** [2026-12-27-android-adblock-browser-design.md](file:///C:/Repo/browser/docs/superpowers/specs/2026-12-27-android-adblock-browser-design.md)

## Global Constraints

- Target ABI: `arm64-v8a` only (`abiFilters += "arm64-v8a"`), `packaging { jniLibs { useLegacyPackaging = true } }` so final release APK stays under GitHub's 100 MB limit.
- SDK levels: `minSdk = 26`, `targetSdk = 35`, `compileSdk = 36` (compatible with GeckoView `162.x` AndroidX `core:1.19.1`).
- Ad blocking: Official uBlock Origin (`uBlock0@raymondhill.net`) bundled in `app/src/main/assets/ublock/`, auto-granted via `WebExtensionController.PromptDelegate`, and enabled in private browsing via `setAllowedInPrivateBrowsing(extension, true)`, plus GeckoView `EtpLevel.STRICT`.
- Search default: Startpage (`https://www.startpage.com/sp/search?query=%s`), switchable to DuckDuckGo, Brave Search, or Google.
- Incognito guarantee: Private tabs use `GeckoSessionSettings.Builder().usePrivateMode(true)` and never write to SQLite `history`.
- UI language: All user-facing strings in `values/strings.xml` are Vietnamese.
- Shield menu: Simple Shield bottom sheet showing protection status + Desktop Site toggle + direct button to open uBlock Dashboard (`optionsPageUrl`) in a tab.
- GitHub delivery: Push full source, `.github/workflows/android.yml`, `README.md`, and `releases/adblock-browser-arm64-v8a.apk` (< 95 MB) to `https://github.com/GreenSnow2209/browser`.

## Review Focus

- Omnibox input edge cases: Vietnamese queries with spaces/accents, bare domains (`vnexpress.net`), IPv4/localhost with ports (`192.168.1.1:8080/app`), and explicit schemes (`about:home`, `moz-extension://...`) must resolve unambiguously without double-encoding or missing `https://`.
- Malicious ad redirects: `intent://`, `market://`, `tel:`, `sms:`, and `javascript:` redirects via `onLoadRequest` must never silently launch external apps or Play Store; `intent://` / `market://` prompt confirmation, `http`/`https`/`about`/`moz-extension` stay in-browser.
- Incognito isolation & tab closing edge cases: `recordHistory(..., isPrivate = true)` must be a strict no-op, and closing the last tab or closing all incognito tabs must automatically create/select a valid fallback tab so active tab is never null.
- Asynchronous uBlock Origin startup: `MainActivity` opening a URL before `ensureBuiltIn` finishes must not crash or drop the Shield sheet; `uBlockDashboardUrl` degrades gracefully if still initializing.
- Non-standard download URLs: `onExternalResponse` filenames without extensions or with query parameters must sanitize safely and fall back cleanly if `DownloadManager` only supports `http`/`https`.

---

## File Structure

- `.gitignore`, `README.md`, `.github/workflows/android.yml`
- `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/*`
- `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`
- `app/src/main/assets/ublock/*` (unpacked official uBlock Origin `1.78.2`)
- `app/src/main/java/com/greensnow/adbrowser/model/SearchEngine.kt`
- `app/src/main/java/com/greensnow/adbrowser/util/UrlUtils.kt`
- `app/src/main/java/com/greensnow/adbrowser/util/ExternalSchemeGuard.kt`
- `app/src/main/java/com/greensnow/adbrowser/data/BrowserPrefs.kt`
- `app/src/main/java/com/greensnow/adbrowser/data/BrowserDatabase.kt`
- `app/src/main/java/com/greensnow/adbrowser/tabs/BrowserTab.kt`
- `app/src/main/java/com/greensnow/adbrowser/tabs/TabManager.kt`
- `app/src/main/java/com/greensnow/adbrowser/engine/GeckoEngine.kt`
- `app/src/main/java/com/greensnow/adbrowser/BrowserApplication.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/MainActivity.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/TabSwitcherBottomSheet.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/TabAdapter.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/ShieldBottomSheet.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/BookmarksActivity.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/HistoryActivity.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/SettingsActivity.kt`
- `app/src/main/java/com/greensnow/adbrowser/ui/BookmarkHistoryAdapter.kt`
- `app/src/main/res/...` (layouts, Vietnamese strings, Material 3 DayNight themes, vector icons, menu)
- `app/src/test/java/com/greensnow/adbrowser/UrlUtilsTest.kt`
- `app/src/test/java/com/greensnow/adbrowser/ExternalSchemeGuardTest.kt`
- `app/src/test/java/com/greensnow/adbrowser/TabManagerTest.kt`
- `app/src/test/java/com/greensnow/adbrowser/BrowserDatabaseTest.kt`

---

### Task 1: Toolchain & Gradle Android Project Scaffolding + uBlock Origin Assets

**Files:**
- Create: `.gitignore`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `gradlew`, `gradlew.bat`
- Create: `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/assets/ublock/*` (from official `gorhill/uBlock` `1.78.2` Firefox `.xpi`)
- Create: `app/src/main/java/com/greensnow/adbrowser/BrowserApplication.kt` (minimal stub for build smoke test)

**Interfaces:**
- Produces: Compilable Gradle Android project targeting `arm64-v8a` with `geckoview-arm64-v8a:162.0.20261218144139`, Robolectric test dependency, and unpacked `app/src/main/assets/ublock/manifest.json` (`uBlock0@raymondhill.net`).

- [ ] **Step 1: Install/configure JDK 17+ and Android SDK command-line tools on host**

Install Eclipse Temurin JDK 17 via `winget` (or local zip if needed) and install Android SDK (`platforms;android-36`, `build-tools;35.0.0`, `platform-tools`) into `C:\Android\Sdk` (or `%LOCALAPPDATA%\Android\Sdk`) with licenses accepted; configure `local.properties` (`sdk.dir=...`) excluded from git.

- [ ] **Step 2: Download & unpack official uBlock Origin `1.78.2` into `app/src/main/assets/ublock/`**

Fetch `https://github.com/gorhill/uBlock/releases/download/1.78.2/uBlock0_1.78.2.firefox.signed.xpi`, extract to `app/src/main/assets/ublock/`, and verify `manifest.json` contains `"id": "uBlock0@raymondhill.net"`.

- [ ] **Step 3: Create Gradle build configuration, wrapper, `.gitignore`, and `AndroidManifest.xml`**

Configure `settings.gradle.kts` (Google, MavenCentral, `https://maven.mozilla.org/maven2/`), `app/build.gradle.kts` (`compileSdk = 36`, `minSdk = 26`, `targetSdk = 35`, `abiFilters += "arm64-v8a"`, `jniLibs.useLegacyPackaging = true`, release `signingConfigs` reading `keystore.properties` if present), and `AndroidManifest.xml`.

- [ ] **Step 4: Verify Gradle configuration compiles cleanly**

Run: `.\gradlew.bat tasks --all` and `.\gradlew.bat compileDebugSources`
Expected: `BUILD SUCCESSFUL` and `assets/ublock/manifest.json` present.

- [ ] **Step 5: Commit scaffolding**

```bash
git add .gitignore settings.gradle.kts build.gradle.kts gradle.properties gradle/ gradlew gradlew.bat app/build.gradle.kts app/proguard-rules.pro app/src/main/AndroidManifest.xml app/src/main/assets/ublock/
git commit -m "chore: scaffold Android GeckoView project with bundled uBlock Origin"
```

---

### Task 2: SearchEngine Model & UrlUtils (TDD)

**Files:**
- Create: `app/src/main/java/com/greensnow/adbrowser/model/SearchEngine.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/util/UrlUtils.kt`
- Test: `app/src/test/java/com/greensnow/adbrowser/UrlUtilsTest.kt`

**Interfaces:**
- Produces:
  - `enum class SearchEngine(val id: String, val displayName: String, val searchUrlTemplate: String, val homeUrl: String)` (`STARTPAGE`, `DUCKDUCKGO`, `BRAVE`, `GOOGLE`) + `companion object { fun fromId(id: String?): SearchEngine }`
  - `object UrlUtils`:
    - `const val HOME_URL = "about:home"`
    - `fun resolveInput(rawInput: String, engine: SearchEngine): String`
    - `fun isProbablyUrl(trimmed: String): Boolean`
    - `fun extractDisplayHost(url: String): String`
    - `fun isInternalHome(url: String?): Boolean`

- [ ] **Step 1: Write failing unit tests in `UrlUtilsTest.kt`**

Assert:
- `resolveInput("", STARTPAGE)` returns `UrlUtils.HOME_URL`
- `resolveInput("cách chặn quảng cáo", STARTPAGE)` returns `"https://www.startpage.com/sp/search?query=c%C3%A1ch+ch%E1%BA%B7n+qu%E1%BA%A3ng+c%C3%A1o"`
- `resolveInput("vnexpress.net", STARTPAGE)` returns `"https://vnexpress.net"`
- `resolveInput("http://192.168.1.1:8080/login", STARTPAGE)` returns `"http://192.168.1.1:8080/login"`
- `resolveInput("localhost:3000", STARTPAGE)` returns `"https://localhost:3000"`
- `resolveInput("moz-extension://abc/dashboard.html", STARTPAGE)` returns `"moz-extension://abc/dashboard.html"`
- `resolveInput("privacy test", DUCKDUCKGO)` / `BRAVE` / `GOOGLE` format correct engine URLs
- `extractDisplayHost("https://www.startpage.com/sp/search?q=1")` returns `"startpage.com"`

- [ ] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.UrlUtilsTest"`
Expected: FAIL (unresolved reference `SearchEngine` / `UrlUtils`).

- [ ] **Step 3: Implement `SearchEngine.kt` and `UrlUtils.kt`**

Implement `SearchEngine` enum with exact URL templates from spec and `UrlUtils` using `URLEncoder.encode(..., "UTF-8")` and strict host/IPv4/scheme detection.

- [ ] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.UrlUtilsTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/model/SearchEngine.kt app/src/main/java/com/greensnow/adbrowser/util/UrlUtils.kt app/src/test/java/com/greensnow/adbrowser/UrlUtilsTest.kt
git commit -m "feat: add SearchEngine registry and UrlUtils omnibox parser"
```

---

### Task 3: ExternalSchemeGuard (Anti-Ad-Redirect Protection, TDD)

**Files:**
- Create: `app/src/main/java/com/greensnow/adbrowser/util/ExternalSchemeGuard.kt`
- Test: `app/src/test/java/com/greensnow/adbrowser/ExternalSchemeGuardTest.kt`

**Interfaces:**
- Produces:
  - `enum class UriAction { ALLOW_IN_BROWSER, PROMPT_EXTERNAL_APP, BLOCK_SILENT }`
  - `object ExternalSchemeGuard { fun classifyUri(uriString: String?): UriAction }`

- [ ] **Step 1: Write failing unit tests in `ExternalSchemeGuardTest.kt`**

Assert:
- `https://example.com`, `http://localhost:8080`, `about:home`, `about:blank`, `moz-extension://id/page.html`, `blob:https://site/123`, `data:text/plain,hi` -> `ALLOW_IN_BROWSER`
- `intent://scan/#Intent;scheme=zxing;end`, `market://details?id=com.spam`, `tel:0123456789`, `mailto:a@b.com` -> `PROMPT_EXTERNAL_APP`
- `null`, `""`, `javascript:alert(1)`, `vbscript:foo` -> `BLOCK_SILENT`

- [ ] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.ExternalSchemeGuardTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `ExternalSchemeGuard.kt`**

Parse scheme safely via lowercase prefix/URI inspection without Android-only `Uri.parse` pitfalls on malformed strings.

- [ ] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.ExternalSchemeGuardTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/util/ExternalSchemeGuard.kt app/src/test/java/com/greensnow/adbrowser/ExternalSchemeGuardTest.kt
git commit -m "feat: add ExternalSchemeGuard to block silent ad-intent redirects"
```

---

### Task 4: Persistence Layer (`BrowserPrefs` & `BrowserDatabase`, TDD)

**Files:**
- Create: `app/src/main/java/com/greensnow/adbrowser/data/BrowserPrefs.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/data/BrowserDatabase.kt`
- Test: `app/src/test/java/com/greensnow/adbrowser/BrowserDatabaseTest.kt`

**Interfaces:**
- Consumes: `SearchEngine`
- Produces:
  - `data class BookmarkItem(val id: Long, val title: String, val url: String, val createdAt: Long)`
  - `data class HistoryItem(val id: Long, val title: String, val url: String, val visitedAt: Long)`
  - `class BrowserPrefs(context: Context)` (`var defaultSearchEngine: SearchEngine`, `var httpsOnly: Boolean`, `var defaultDesktopMode: Boolean`)
  - `class BrowserDatabase(context: Context)` (`addBookmark`, `removeBookmarkByUrl`, `isBookmarked`, `getAllBookmarks`, `recordHistory(title, url, isPrivate)`, `getHistory(query)`, `deleteHistoryItem`, `clearHistory`)

- [ ] **Step 1: Write failing Robolectric unit tests in `BrowserDatabaseTest.kt`**

Assert:
- `addBookmark` / `isBookmarked` / `getAllBookmarks` / `removeBookmarkByUrl` work and deduplicate by URL.
- `recordHistory("Secret", "https://secret.com", isPrivate = true)` writes **zero** rows (`getHistory()` remains empty).
- `recordHistory("News", "https://vnexpress.net", isPrivate = false)` writes a row, ignores `about:home` and `moz-extension://`, supports `getHistory(query)` filtering, `deleteHistoryItem(id)`, and `clearHistory()`.

- [ ] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.BrowserDatabaseTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `BrowserPrefs.kt` and `BrowserDatabase.kt`**

Use `SQLiteOpenHelper` (database `adbrowser.db`, version `1`) with indexed `url` on `bookmarks` and `visited_at` on `history`.

- [ ] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.BrowserDatabaseTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/data/ app/src/test/java/com/greensnow/adbrowser/BrowserDatabaseTest.kt
git commit -m "feat: add BrowserPrefs and SQLite BrowserDatabase with private-mode isolation"
```

---

### Task 5: Multi-Tab & Incognito State Management (`TabManager`, TDD)

**Files:**
- Create: `app/src/main/java/com/greensnow/adbrowser/tabs/BrowserTab.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/tabs/TabManager.kt`
- Test: `app/src/test/java/com/greensnow/adbrowser/TabManagerTest.kt`

**Interfaces:**
- Consumes: `UrlUtils.HOME_URL`
- Produces:
  - `data class BrowserTab(val id: String, val url: String = UrlUtils.HOME_URL, val title: String = "", val isPrivate: Boolean = false, val isDesktopMode: Boolean = false, val canGoBack: Boolean = false, val canGoForward: Boolean = false, val progress: Int = 0, val isLoading: Boolean = false, val isSecure: Boolean = false)`
  - `class TabManager<S>(private val sessionFactory: (isPrivate: Boolean, isDesktop: Boolean) -> S, private val sessionCloser: (S) -> Unit)`
  - Methods: `openTab(url, isPrivate, isDesktop, select)`, `selectTab(tabId)`, `closeTab(tabId)`, `closeAllPrivateTabs()`, `updateTab(tabId, transform)`, `getSession(tabId)`, `tabsFlow: StateFlow<List<BrowserTab>>`, `activeTabFlow: StateFlow<BrowserTab>`

- [ ] **Step 1: Write failing unit tests in `TabManagerTest.kt`**

Assert:
- Initial state has 1 normal tab on `about:home`.
- Opening a private tab switches active tab, sets `isPrivate = true`, and leaves normal tabs intact.
- Closing active middle tab selects neighbor; closing the very last tab spawns a new normal `about:home` tab (active tab never null) and invokes `sessionCloser` on the closed session.
- `closeAllPrivateTabs()` closes every private session, keeps all normal tabs, and selects a normal tab if active was private.

- [ ] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.TabManagerTest"`
Expected: FAIL.

- [ ] **Step 3: Implement `BrowserTab.kt` and `TabManager.kt`**

Generic over session type `S` so pure JVM tests run instantly with fake session objects without Android runtime.

- [ ] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat testDebugUnitTest --tests "com.greensnow.adbrowser.TabManagerTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/tabs/ app/src/test/java/com/greensnow/adbrowser/TabManagerTest.kt
git commit -m "feat: add TabManager supporting normal and incognito tab lifecycle"
```

---

### Task 6: GeckoView Runtime & uBlock Origin Engine (`GeckoEngine` & `BrowserApplication`)

**Files:**
- Create: `app/src/main/java/com/greensnow/adbrowser/engine/GeckoEngine.kt`
- Modify: `app/src/main/java/com/greensnow/adbrowser/BrowserApplication.kt`

**Interfaces:**
- Produces:
  - `object GeckoEngine`:
    - `fun init(context: Context): GeckoRuntime`
    - `fun createSession(isPrivate: Boolean, isDesktop: Boolean): GeckoSession`
    - `fun updateTrackingProtection(httpsOnly: Boolean)`
    - `val uBlockReady: StateFlow<Boolean>`
    - `val uBlockDashboardUrl: StateFlow<String?>`
    - `val uBlockVersion: StateFlow<String?>`

- [ ] **Step 1: Implement `GeckoEngine.kt`**

Configure `GeckoRuntimeSettings` (`ContentBlocking.EtpLevel.STRICT`, `AntiTracking.STRICT`, `CookieBehavior.ACCEPT_NON_TRACKERS`, `SafeBrowsing.DEFAULT`), attach `PromptDelegate` auto-granting `uBlock0@raymondhill.net` (`PermissionPromptResponse(true, true, false)`), invoke `ensureBuiltIn("resource://android/assets/ublock/", "uBlock0@raymondhill.net")`, then call `setAllowedInPrivateBrowsing(ext, true)` and capture `ext.metaData?.optionsPageUrl`.

- [ ] **Step 2: Wire `BrowserApplication.kt` to initialize `GeckoEngine` on startup**

Call `GeckoEngine.init(this)` in `Application.onCreate()`.

- [ ] **Step 3: Verify compilation**

Run: `.\gradlew.bat compileDebugKotlin`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/greensnow/adbrowser/engine/GeckoEngine.kt app/src/main/java/com/greensnow/adbrowser/BrowserApplication.kt
git commit -m "feat: initialize GeckoRuntime with strict tracking protection and uBlock Origin"
```

---

### Task 7: Main Browser UI, Delegates, Downloads & Shield/Tab Sheets

**Files:**
- Create: `app/src/main/res/values/strings.xml`, `app/src/main/res/values/colors.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/values-night/themes.xml`
- Create: `app/src/main/res/drawable/*.xml` (Material vector icons)
- Create: `app/src/main/res/menu/menu_browser.xml`
- Create: `app/src/main/res/layout/activity_main.xml`, `view_home_page.xml`, `bottom_sheet_tabs.xml`, `item_tab.xml`, `bottom_sheet_shield.xml`
- Create: `app/src/main/java/com/greensnow/adbrowser/ui/MainActivity.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/ui/TabSwitcherBottomSheet.kt`, `TabAdapter.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/ui/ShieldBottomSheet.kt`

**Interfaces:**
- Consumes: `GeckoEngine`, `TabManager`, `BrowserPrefs`, `BrowserDatabase`, `UrlUtils`, `ExternalSchemeGuard`
- Produces: Complete interactive browser UI with toolbar, incognito theming, omnibox + quick search-engine chips, Home view with Startpage card & bookmarks, Find-in-page bar, fullscreen video, `DownloadManager` + `MediaStore.Downloads` fallback, `ExternalSchemeGuard` Snackbar confirmation, `TabSwitcherBottomSheet`, and `ShieldBottomSheet`.

- [ ] **Step 1: Add Vietnamese string resources, colors, DayNight Material 3 themes, vector drawables, and menu XML**

Ensure all strings in `values/strings.xml` are natural Vietnamese.

- [ ] **Step 2: Create layouts for `MainActivity`, Home overlay, Tab Switcher sheet, and Shield sheet**

Include top toolbar (Shield icon, Omnibox `EditText`, Clear button, Tab counter button, Overflow menu), search-engine quick chips row (`Startpage`, `DuckDuckGo`, `Brave`, `Google`), 2dp progress bar, `GeckoView`, Home overlay, and Find-in-Page bar.

- [ ] **Step 3: Implement `TabAdapter.kt`, `TabSwitcherBottomSheet.kt`, and `ShieldBottomSheet.kt`**

`ShieldBottomSheet` displays uBlock Origin status, ETP Strict status, Desktop Site switch, and `Mở bảng điều khiển uBlock` button opening `GeckoEngine.uBlockDashboardUrl` in a new tab.

- [ ] **Step 4: Implement `MainActivity.kt` with all GeckoSession delegates, download handler, permission handler, and back press callback**

Wire `NavigationDelegate` (using `ExternalSchemeGuard` + `onNewSession` inheriting `isPrivate`), `ProgressDelegate`, `ContentDelegate` (`onTitleChange`, `onFullScreen`, `onExternalResponse` download via `DownloadManager`), `HistoryDelegate`, and `PermissionDelegate`.

- [ ] **Step 5: Verify compilation**

Run: `.\gradlew.bat compileDebugKotlin`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/res/ app/src/main/java/com/greensnow/adbrowser/ui/MainActivity.kt app/src/main/java/com/greensnow/adbrowser/ui/TabSwitcherBottomSheet.kt app/src/main/java/com/greensnow/adbrowser/ui/TabAdapter.kt app/src/main/java/com/greensnow/adbrowser/ui/ShieldBottomSheet.kt
git commit -m "feat: implement MainActivity browser UI, tabs, incognito mode, and shield sheet"
```

---

### Task 8: Secondary Screens (Bookmarks, History, Settings) & Activity Navigation

**Files:**
- Create: `app/src/main/res/layout/activity_list.xml`, `item_bookmark_history.xml`, `activity_settings.xml`
- Create: `app/src/main/java/com/greensnow/adbrowser/ui/BookmarkHistoryAdapter.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/ui/BookmarksActivity.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/ui/HistoryActivity.kt`
- Create: `app/src/main/java/com/greensnow/adbrowser/ui/SettingsActivity.kt`
- Modify: `app/src/main/AndroidManifest.xml`, `app/src/main/java/com/greensnow/adbrowser/ui/MainActivity.kt`

**Interfaces:**
- Consumes: `BrowserDatabase`, `BrowserPrefs`, `SearchEngine`, `GeckoEngine`
- Produces: Activity routes returning `EXTRA_SELECTED_URL` to `MainActivity` when user taps a bookmark/history entry or opens uBlock dashboard from Settings.

- [ ] **Step 1: Create layouts and `BookmarkHistoryAdapter.kt`**

Shared clean list item layout with title, URL, and delete icon button.

- [ ] **Step 2: Implement `BookmarksActivity.kt`, `HistoryActivity.kt`, `SettingsActivity.kt`, register in `AndroidManifest.xml`, and wire `MainActivity` ActivityResultLaunchers**

`SettingsActivity` allows switching default search engine (`Startpage` / `DuckDuckGo` / `Brave Search` / `Google`), toggling HTTPS-Only mode, toggling Desktop Mode default, clearing history, and opening uBlock Origin settings.

- [ ] **Step 3: Run full unit test suite & lint**

Run: `.\gradlew.bat testDebugUnitTest lintDebug`
Expected: All unit tests PASS, lint succeeds without fatal errors.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/AndroidManifest.xml app/src/main/res/ app/src/main/java/com/greensnow/adbrowser/ui/
git commit -m "feat: add Bookmarks, History, and Settings activities"
```

---

### Task 9: Signed Release APK Build, CI Workflow, Documentation & GitHub Push

**Files:**
- Create: `.github/workflows/android.yml`, `README.md`
- Create: `releases/adblock-browser-arm64-v8a.apk` (built signed release APK, verified < 95 MB)

- [ ] **Step 1: Generate local release keystore (outside git) and build `assembleDebug` + `assembleRelease`**

Use `keytool` to create `keystore.jks` + `keystore.properties` (both gitignored), then run `.\gradlew.bat assembleDebug assembleRelease`.

- [ ] **Step 2: Inspect generated APK contents & size**

Verify `app/build/outputs/apk/release/app-release.apk`:
- File size is `< 95 MB` (GitHub push safe).
- Zip entries include `lib/arm64-v8a/libxul.so` and `assets/ublock/manifest.json` (and no `armeabi-v7a`/`x86` bloat).
- `apksigner verify` passes cleanly.

- [ ] **Step 3: Copy verified release APK to `releases/adblock-browser-arm64-v8a.apk`, add `README.md` and `.github/workflows/android.yml`**

Document features, Redmi Note 10S installation steps, uBlock Origin usage, and local build instructions in `README.md`.

- [ ] **Step 4: Run final full verification & code review**

Run `.\gradlew.bat testDebugUnitTest lintDebug assembleRelease`, dispatch fresh code reviewer subagent on the branch, and fix any issues found.

- [ ] **Step 5: Commit and push to `origin master` (`https://github.com/GreenSnow2209/browser`)**

```bash
git add README.md .github/workflows/android.yml releases/adblock-browser-arm64-v8a.apk
git commit -m "chore: add CI workflow, README, and release arm64-v8a APK"
git push -u origin master
```
Verify `git push` exits 0 and `git ls-remote origin` confirms `refs/heads/master`.
