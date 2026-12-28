package com.greensnow.adbrowser.ui

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.greensnow.adbrowser.R
import com.greensnow.adbrowser.data.BrowserDatabase
import com.greensnow.adbrowser.data.BrowserPrefs
import com.greensnow.adbrowser.data.FrequentSite
import com.greensnow.adbrowser.databinding.ActivityMainBinding
import com.greensnow.adbrowser.engine.GeckoEngine
import com.greensnow.adbrowser.model.SearchEngine
import com.greensnow.adbrowser.tabs.BrowserTab
import com.greensnow.adbrowser.tabs.TabManager
import com.greensnow.adbrowser.util.DownloadHelper
import com.greensnow.adbrowser.util.ExternalSchemeGuard
import com.greensnow.adbrowser.util.GestureSide
import com.greensnow.adbrowser.util.UriAction
import com.greensnow.adbrowser.util.UrlUtils
import com.greensnow.adbrowser.util.VideoGestureMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebResponse
import kotlin.math.abs

class MainActivity :
    AppCompatActivity(),
    ShieldBottomSheet.Listener,
    TabSwitcherBottomSheet.Listener {

    private enum class SwipeMode { NONE, BRIGHTNESS, VOLUME }

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: BrowserPrefs
    private lateinit var db: BrowserDatabase
    private lateinit var tabManager: TabManager<GeckoSession>
    private lateinit var homeBookmarksAdapter: BookmarkHistoryAdapter
    private lateinit var audioManager: AudioManager

    private val attachedTabIds = HashSet<String>()
    private val uBlockActionAttachedIds = HashSet<String>()
    private val bookmarkedUrls = HashSet<String>()

    private var activeSessionBoundId: String? = null
    private var activeSearchEngineOverride: SearchEngine? = null
    private var isFullscreen = false
    private var isVideoPlaying = false
    private var isTouchLocked = false
    private var isAspectFill = false
    private var currentVideoSpeed = 1.0f
    private var currentOrientationIsLandscape = false
    private var lastTrustedBlankUrl: String = ""
    private var lastTrustedBlankTimestamp: Long = 0L
    private var lastRenderedIsHome: Boolean? = null
    private var lastAppliedPrivateTheme: Boolean? = null
    private var lastRenderedUrlRaw: String? = null
    private var lastSecurityMode: Int = -1
    private var lastReloadIsLoading: Boolean? = null
    private var pendingAndroidPermissionCallback: GeckoSession.PermissionDelegate.Callback? = null

    private val uiHandler = Handler(Looper.getMainLooper())
    private val hideHudRunnable = Runnable {
        binding.videoOverlay.cardVideoHud.visibility = View.GONE
    }
    private val hideQuickBarRunnable = Runnable {
        if (isFullscreen && !isTouchLocked) {
            binding.videoOverlay.scrollVideoQuickBar.visibility = View.GONE
            binding.videoOverlay.btnToggleVideoBar.visibility = View.VISIBLE
        }
    }

    override val tabsFlow: StateFlow<List<BrowserTab>>
        get() = tabManager.tabsFlow

    override val activeTabFlow: StateFlow<BrowserTab>
        get() = tabManager.activeTabFlow

    private val openUrlLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val url = result.data?.getStringExtra(BookmarksActivity.EXTRA_SELECTED_URL)
                if (!url.isNullOrBlank()) {
                    loadInCurrentTab(url)
                }
            }
            refreshHomeData()
            updateSearchHint()
            syncPolicyToExtensions()
        }

    private val androidPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val callback = pendingAndroidPermissionCallback ?: return@registerForActivityResult
            pendingAndroidPermissionCallback = null
            val allGranted = grants.values.isNotEmpty() && grants.values.all { it }
            if (allGranted) callback.grant() else callback.reject()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = BrowserPrefs(this)
        db = BrowserDatabase(this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager

        tabManager = TabManager(
            sessionFactory = { isPrivate, isDesktop ->
                GeckoEngine.createSession(this, isPrivate, isDesktop)
            },
            sessionCloser = { session ->
                session.close()
            },
            maxLiveSessions = MAX_LIVE_SESSIONS,
            onSessionRecreated = { wokenTab, newSession ->
                attachedTabIds.remove(wokenTab.id)
                uBlockActionAttachedIds.remove(wokenTab.id)
                val paused = isHostCurrentlyPaused(wokenTab.url, wokenTab.isPrivate)
                newSession.settings.useTrackingProtection = !paused
                tabManager.updateTab(wokenTab.id) { it.copy(isSiteShieldPaused = paused) }
                ensureDelegatesAttached(wokenTab.id, newSession)
                if (!UrlUtils.isInternalHome(wokenTab.url)) {
                    newSession.loadUri(wokenTab.url)
                }
            },
            onAllPrivateTabsClosed = {
                GeckoEngine.clearUBlockPrivatePauses()
                syncPolicyToExtensions()
            }
        )

        setupMediaShieldEvents()
        setupInitialSession()
        setupToolbarAndOmnibox()
        setupBottomBar()
        setupHomePage()
        setupFindBar()
        setupVideoOverlayControls()
        setupBackNavigation()
        observeTabState()
        syncPolicyToExtensions()

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val shouldTrim = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        if (shouldTrim) {
            tabManager.hibernateBackgroundNormalTabs(keepCount = 1)
            pruneDetachedTabSets()
        }
    }

    private fun pruneDetachedTabSets() {
        val liveIds = tabManager.tabsFlow.value
            .filterNot { it.isHibernated }
            .mapTo(HashSet()) { it.id }
        attachedTabIds.retainAll(liveIds)
        uBlockActionAttachedIds.retainAll(liveIds)
    }

    private fun setupMediaShieldEvents() {
        GeckoEngine.setOnMediaShieldEventListener { json ->
            val type = json.optString("type")
            runOnUiThread {
                when (type) {
                    "TRUSTED_BLANK_CLICK" -> {
                        lastTrustedBlankUrl = json.optString("url")
                        lastTrustedBlankTimestamp = System.currentTimeMillis()
                    }
                    "POPUP_BLOCKED_DOM" -> {
                        val blockedUrl = json.optString("url")
                        showPopupBlockedSnackbar(blockedUrl)
                    }
                    "VIDEO_STATE" -> {
                        if (json.has("speed")) {
                            currentVideoSpeed = VideoGestureMath.clampPlaybackSpeed(
                                json.optDouble("speed", 1.0).toFloat()
                            )
                            updateSpeedButtonLabel()
                        }
                        if (json.has("aspectFill")) {
                            isAspectFill = json.optBoolean("aspectFill", false)
                        }
                    }
                }
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.dataString
            if (!uri.isNullOrBlank() && ExternalSchemeGuard.classifyUri(uri) == UriAction.ALLOW_IN_BROWSER) {
                openNewTabAndLoad(uri, isPrivate = false)
            }
        }
    }

    private fun setupInitialSession() {
        val initial = tabManager.activeTabFlow.value
        val session = tabManager.getSession(initial.id) ?: return
        ensureDelegatesAttached(initial.id, session)
    }

    private fun ensureDelegatesAttached(tabId: String, session: GeckoSession) {
        if (attachedTabIds.add(tabId)) {
            attachDelegates(tabId, session)
        }
        val uBlockExt = GeckoEngine.uBlockExtension.value
        if (uBlockExt != null && uBlockActionAttachedIds.add(tabId)) {
            attachUBlockActionDelegate(tabId, session, uBlockExt)
        }
    }

    private fun attachUBlockActionDelegate(
        tabId: String,
        session: GeckoSession,
        extension: WebExtension
    ) {
        session.webExtensionController.setActionDelegate(
            extension,
            object : WebExtension.ActionDelegate {
                override fun onBrowserAction(
                    extension: WebExtension,
                    session: GeckoSession?,
                    action: WebExtension.Action
                ) {
                    val count = parseBadgeCount(action.badgeText)
                    tabManager.updateTab(tabId) { it.copy(blockedCount = count) }
                }
            }
        )
    }

    private fun parseBadgeCount(badgeText: String?): Int {
        val clean = badgeText?.trim().orEmpty()
        if (clean.isEmpty()) return 0
        if (clean.endsWith("k", ignoreCase = true)) {
            val base = clean.dropLast(1).toFloatOrNull() ?: return 0
            return (base * 1000f).toInt()
        }
        return clean.toIntOrNull() ?: 0
    }

    private fun setupToolbarAndOmnibox() {
        binding.btnShield.setOnClickListener {
            val active = tabManager.activeTabFlow.value
            val host = UrlUtils.extractNormalizedHost(active.url)
            val paused = isHostCurrentlyPaused(active.url, active.isPrivate)
            ShieldBottomSheet.newInstance(
                isPrivate = active.isPrivate,
                isDesktopMode = active.isDesktopMode,
                isSitePaused = paused,
                host = host,
                blockedCount = active.blockedCount,
                trackerBlockedCount = active.trackerBlockedCount,
                blockedDomains = active.blockedDomains
            ).show(supportFragmentManager, "shield_sheet")
        }

        binding.btnReloadUrl.setOnClickListener {
            val active = tabManager.activeTabFlow.value
            if (!UrlUtils.isInternalHome(active.url)) {
                val session = tabManager.getSession(active.id)
                if (active.isLoading) {
                    session?.stop()
                } else {
                    session?.reload()
                }
            }
        }

        binding.btnClearUrl.setOnClickListener {
            binding.etUrl.setText("")
            binding.etUrl.requestFocus()
        }

        binding.etUrl.setOnFocusChangeListener { _, hasFocus ->
            binding.searchEngineChipsScroll.visibility = if (hasFocus) View.VISIBLE else View.GONE
            binding.bottomBar.visibility = if (hasFocus || isFullscreen) View.GONE else View.VISIBLE
            updateUrlActionButtons(hasFocus, tabManager.activeTabFlow.value)

            if (hasFocus) {
                val selectedEngine = activeSearchEngineOverride ?: prefs.defaultSearchEngine
                syncEngineChips(selectedEngine)
                binding.etUrl.hint = getString(R.string.home_search_hint, selectedEngine.displayName)
                val currentUrl = tabManager.activeTabFlow.value.url
                if (UrlUtils.isInternalHome(currentUrl)) {
                    binding.etUrl.setText("")
                } else {
                    binding.etUrl.setText(currentUrl)
                    binding.etUrl.selectAll()
                }
            } else {
                activeSearchEngineOverride = null
                binding.etUrl.setHint(R.string.search_hint)
                renderUrlDisplay(tabManager.activeTabFlow.value)
            }
        }

        binding.etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (binding.etUrl.hasFocus()) {
                    binding.btnClearUrl.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.etUrl.setOnEditorActionListener { _, actionId, event ->
            val isSubmitAction = actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_ACTION_SEND ||
                actionId == EditorInfo.IME_ACTION_NEXT ||
                (actionId == EditorInfo.IME_NULL &&
                    event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                    event.action == KeyEvent.ACTION_DOWN)
            if (isSubmitAction) {
                submitOmnibox()
                true
            } else {
                false
            }
        }

        binding.chipStartpage.setOnClickListener { selectOverrideEngine(SearchEngine.STARTPAGE) }
        binding.chipDuckDuckGo.setOnClickListener { selectOverrideEngine(SearchEngine.DUCKDUCKGO) }
        binding.chipBrave.setOnClickListener { selectOverrideEngine(SearchEngine.BRAVE) }
        binding.chipGoogle.setOnClickListener { selectOverrideEngine(SearchEngine.GOOGLE) }
    }

    private fun setupBottomBar() {
        binding.btnNavBack.setOnClickListener {
            val active = tabManager.activeTabFlow.value
            val session = tabManager.getSession(active.id)
            if (!UrlUtils.isInternalHome(active.url) && active.canGoBack && session != null) {
                session.goBack()
            } else if (!UrlUtils.isInternalHome(active.url)) {
                returnActiveTabToHome()
            }
        }

        binding.btnNavForward.setOnClickListener {
            val active = tabManager.activeTabFlow.value
            if (active.canGoForward) {
                tabManager.getSession(active.id)?.goForward()
            }
        }

        binding.btnNavHome.setOnClickListener {
            val active = tabManager.activeTabFlow.value
            if (!UrlUtils.isInternalHome(active.url)) {
                returnActiveTabToHome()
            }
        }

        binding.btnTabs.setOnClickListener {
            TabSwitcherBottomSheet().show(supportFragmentManager, "tab_switcher")
        }

        binding.btnMenu.setOnClickListener { showOverflowMenu(it) }
    }

    private fun returnActiveTabToHome() {
        resetVideoSessionState(exitSessionFullscreen = true)
        val active = tabManager.activeTabFlow.value
        val session = tabManager.getSession(active.id)
        session?.stop()
        tabManager.updateTab(active.id) {
            it.copy(
                url = UrlUtils.HOME_URL,
                title = "",
                progress = 0,
                isLoading = false,
                isSecure = false,
                blockedCount = 0,
                trackerBlockedCount = 0,
                blockedDomains = emptyList(),
                isSiteShieldPaused = false
            )
        }
    }

    private fun updateUrlActionButtons(hasFocus: Boolean, tab: BrowserTab) {
        val isHome = UrlUtils.isInternalHome(tab.url)
        binding.btnClearUrl.visibility =
            if (hasFocus && !binding.etUrl.text.isNullOrEmpty()) View.VISIBLE else View.GONE
        binding.btnReloadUrl.visibility =
            if (!hasFocus && !isHome) View.VISIBLE else View.GONE
        if (!hasFocus && !isHome && lastReloadIsLoading != tab.isLoading) {
            lastReloadIsLoading = tab.isLoading
            binding.btnReloadUrl.setImageResource(
                if (tab.isLoading) R.drawable.ic_close else R.drawable.ic_refresh
            )
            binding.btnReloadUrl.contentDescription = getString(
                if (tab.isLoading) R.string.menu_stop else R.string.menu_reload
            )
        }
    }

    private fun selectOverrideEngine(engine: SearchEngine) {
        activeSearchEngineOverride = engine
        if (binding.etUrl.hasFocus()) {
            binding.etUrl.hint = getString(R.string.home_search_hint, engine.displayName)
        }
    }

    private fun syncEngineChips(engine: SearchEngine) {
        val chipId = when (engine) {
            SearchEngine.STARTPAGE -> R.id.chipStartpage
            SearchEngine.DUCKDUCKGO -> R.id.chipDuckDuckGo
            SearchEngine.BRAVE -> R.id.chipBrave
            SearchEngine.GOOGLE -> R.id.chipGoogle
        }
        binding.chipGroupEngines.check(chipId)
    }

    private fun submitOmnibox() {
        val raw = binding.etUrl.text?.toString().orEmpty()
        val engine = activeSearchEngineOverride ?: prefs.defaultSearchEngine
        val targetUrl = UrlUtils.resolveInput(raw, engine)
        hideKeyboard()
        binding.etUrl.clearFocus()
        loadInCurrentTab(targetUrl)
    }

    private fun setupHomePage() {
        homeBookmarksAdapter = BookmarkHistoryAdapter(
            onClick = { item -> loadInCurrentTab(item.url) },
            onDelete = { item ->
                bookmarkedUrls.remove(item.url)
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        db.removeBookmarkByUrl(item.url)
                    }
                    refreshHomeData()
                }
            }
        )
        binding.homeView.rvHomeBookmarks.layoutManager = LinearLayoutManager(this)
        binding.homeView.rvHomeBookmarks.adapter = homeBookmarksAdapter

        binding.homeView.cardHomeSearch.setOnClickListener {
            binding.etUrl.requestFocus()
            showKeyboard(binding.etUrl)
        }

        binding.homeView.btnHomeNewIncognito.setOnClickListener {
            onNewIncognitoTab()
        }

        binding.homeView.btnHomeQuickClean.setOnClickListener {
            GeckoEngine.clearBrowsingData()
            Snackbar.make(binding.root, R.string.quick_clean_done, Snackbar.LENGTH_SHORT).show()
        }

        updateSearchHint()
        refreshHomeData()
    }

    private fun updateSearchHint() {
        val engineName = prefs.defaultSearchEngine.displayName
        binding.homeView.tvHomeSearchHint.text = getString(R.string.home_search_hint, engineName)
    }

    private fun refreshHomeData() {
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val b = db.getAllBookmarks()
                    val f = db.getFrequentSites(6)
                    b to f
                } catch (_: IllegalStateException) {
                    null
                }
            } ?: return@launch
            val (bookmarks, frequent) = loaded
            bookmarkedUrls.clear()
            bookmarks.forEach { bookmarkedUrls.add(it.url) }

            val rows = bookmarks.map { SavedPageRow(it.id, it.title, it.url) }
            homeBookmarksAdapter.submitList(rows)
            binding.homeView.tvHomeBookmarksEmpty.visibility =
                if (rows.isEmpty()) View.VISIBLE else View.GONE

            renderFrequentSites(frequent)
        }
    }

    private fun renderFrequentSites(sites: List<FrequentSite>) {
        val group = binding.homeView.chipGroupFrequent
        group.removeAllViews()
        if (sites.isEmpty()) {
            binding.homeView.tvHomeFrequentTitle.visibility = View.GONE
            group.visibility = View.GONE
            return
        }
        binding.homeView.tvHomeFrequentTitle.visibility = View.VISIBLE
        group.visibility = View.VISIBLE
        for (site in sites) {
            val label = site.title.ifBlank { UrlUtils.extractDisplayHost(site.url) }
            val shortLabel = if (label.length > 22) label.take(21) + "…" else label
            val chip = Chip(this).apply {
                text = shortLabel
                isCheckable = false
                setOnClickListener { loadInCurrentTab(site.url) }
            }
            group.addView(chip)
        }
    }

    private fun setupFindBar() {
        binding.btnFindClose.setOnClickListener {
            binding.findBar.visibility = View.GONE
            binding.etFindQuery.setText("")
            binding.tvFindCount.text = getString(R.string.find_count_fmt, 0, 0)
            tabManager.getSession(tabManager.activeTabFlow.value.id)?.finder?.clear()
            hideKeyboard()
        }

        binding.etFindQuery.setOnEditorActionListener { _, actionId, event ->
            val isSearchAction = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (actionId == EditorInfo.IME_NULL &&
                    event?.keyCode == KeyEvent.KEYCODE_ENTER &&
                    event.action == KeyEvent.ACTION_DOWN)
            if (isSearchAction) {
                runFind(0)
                true
            } else {
                false
            }
        }

        binding.btnFindNext.setOnClickListener { runFind(0) }
        binding.btnFindPrev.setOnClickListener { runFind(GeckoSession.FINDER_FIND_BACKWARDS) }
    }

    private fun runFind(flags: Int) {
        val query = binding.etFindQuery.text?.toString().orEmpty()
        if (query.isBlank()) return
        val session = tabManager.getSession(tabManager.activeTabFlow.value.id) ?: return
        session.finder.find(query, flags).accept(
            { result ->
                if (result != null) {
                    binding.tvFindCount.text = getString(
                        R.string.find_count_fmt,
                        if (result.found) result.current else 0,
                        result.total
                    )
                }
            },
            { _ -> }
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupVideoOverlayControls() {
        val overlay = binding.videoOverlay

        overlay.btnVideoReplay10.setOnClickListener {
            seekVideoBy(-10)
            showVideoHud(getString(R.string.video_seek_back))
            scheduleQuickBarAutoHide()
        }

        overlay.btnVideoForward10.setOnClickListener {
            seekVideoBy(10)
            showVideoHud(getString(R.string.video_seek_fwd))
            scheduleQuickBarAutoHide()
        }

        overlay.btnVideoSpeed.setOnClickListener { anchor ->
            val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f)
            val popup = PopupMenu(this, anchor)
            speeds.forEachIndexed { idx, s ->
                popup.menu.add(0, idx, idx, getString(R.string.video_speed_fmt, formatSpeed(s)))
            }
            popup.setOnMenuItemClickListener { item ->
                val chosen = VideoGestureMath.clampPlaybackSpeed(speeds[item.itemId])
                currentVideoSpeed = chosen
                updateSpeedButtonLabel()
                GeckoEngine.sendVideoCommand(
                    "SET_SPEED",
                    JSONObject().put("speed", chosen.toDouble())
                )
                scheduleQuickBarAutoHide()
                true
            }
            popup.show()
        }

        overlay.btnVideoFitFill.setOnClickListener {
            isAspectFill = !isAspectFill
            GeckoEngine.sendVideoCommand(
                "SET_ASPECT_FILL",
                JSONObject().put("fill", isAspectFill)
            )
            showVideoHud(
                getString(if (isAspectFill) R.string.video_fill else R.string.video_fit)
            )
            scheduleQuickBarAutoHide()
        }

        overlay.btnVideoRotate.setOnClickListener {
            currentOrientationIsLandscape = !currentOrientationIsLandscape
            requestedOrientation = if (currentOrientationIsLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            scheduleQuickBarAutoHide()
        }

        overlay.btnVideoLock.setOnClickListener {
            setTouchLocked(true)
        }

        overlay.btnVideoExitFullscreen.setOnClickListener {
            val session = tabManager.getSession(tabManager.activeTabFlow.value.id)
            session?.exitFullScreen()
            setFullscreenUi(false, null)
        }

        overlay.btnToggleVideoBar.setOnClickListener {
            overlay.btnToggleVideoBar.visibility = View.GONE
            overlay.scrollVideoQuickBar.visibility = View.VISIBLE
            scheduleQuickBarAutoHide()
        }

        val unlockGesture = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    showVideoHud(getString(R.string.video_unlock_hint))
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    setTouchLocked(false)
                    return true
                }
            }
        )
        val touchUnlockListener = View.OnTouchListener { _, event ->
            unlockGesture.onTouchEvent(event)
            true
        }
        overlay.touchLockLayer.setOnTouchListener(touchUnlockListener)
        overlay.btnUnlockTouch.setOnTouchListener(touchUnlockListener)

        // Zero-latency fullscreen gesture detector on GeckoView:
        // Never buffers single taps; intercepts only vertical swipe in safe top 82% zone.
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startBrightness = 0.5f
        var startVolume = 0
        var swipeMode = SwipeMode.NONE

        val doubleTapDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (!isFullscreen || isTouchLocked) return false
                    if (!VideoGestureMath.isInGestureSafeZone(e.y, binding.geckoView.height.toFloat())) {
                        return false
                    }
                    val activeUrl = tabManager.activeTabFlow.value.url
                    if (VideoGestureMath.shouldDelegateDoubleTapToNativePlayer(activeUrl)) {
                        return false
                    }
                    val side = VideoGestureMath.classifySide(e.x, binding.geckoView.width.toFloat())
                    if (side == GestureSide.LEFT) {
                        seekVideoBy(-10)
                        showVideoHud(getString(R.string.video_seek_back))
                    } else {
                        seekVideoBy(10)
                        showVideoHud(getString(R.string.video_seek_fwd))
                    }
                    return true
                }
            }
        )

        binding.geckoView.setOnTouchListener { view, event ->
            if (!isFullscreen || isTouchLocked || !view.isShown) {
                swipeMode = SwipeMode.NONE
                return@setOnTouchListener false
            }

            doubleTapDetector.onTouchEvent(event)

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    swipeMode = SwipeMode.NONE
                    startBrightness = window.attributes.screenBrightness.let {
                        if (it < 0f) 0.5f else it
                    }
                    startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (event.pointerCount > 1) {
                        swipeMode = SwipeMode.NONE
                        return@setOnTouchListener false
                    }
                    val dx = event.x - downX
                    val dy = event.y - downY
                    if (swipeMode == SwipeMode.NONE) {
                        val h = view.height.toFloat()
                        if (abs(dy) > touchSlop &&
                            abs(dy) > abs(dx) * 1.4f &&
                            VideoGestureMath.isInGestureSafeZone(downY, h)
                        ) {
                            swipeMode = if (VideoGestureMath.classifySide(downX, view.width.toFloat()) == GestureSide.LEFT) {
                                SwipeMode.BRIGHTNESS
                            } else {
                                SwipeMode.VOLUME
                            }
                            val cancelEvent = MotionEvent.obtain(event).apply {
                                action = MotionEvent.ACTION_CANCEL
                            }
                            view.onTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                            return@setOnTouchListener true
                        }
                        return@setOnTouchListener false
                    }

                    val h = view.height.toFloat()
                    if (swipeMode == SwipeMode.BRIGHTNESS) {
                        val nextB = VideoGestureMath.computeBrightness(startBrightness, dy, h)
                        val attrs = window.attributes
                        attrs.screenBrightness = nextB
                        window.attributes = attrs
                        showVideoHud(getString(R.string.video_brightness_fmt, (nextB * 100).toInt()))
                    } else if (swipeMode == SwipeMode.VOLUME) {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val nextVol = VideoGestureMath.computeVolume(startVolume, maxVol, dy, h)
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                        val pct = ((nextVol.toFloat() / maxVol) * 100f).toInt()
                        showVideoHud(getString(R.string.video_volume_fmt, pct))
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val consumed = swipeMode != SwipeMode.NONE
                    swipeMode = SwipeMode.NONE
                    consumed
                }

                else -> false
            }
        }
    }

    private fun seekVideoBy(deltaSeconds: Int) {
        GeckoEngine.sendVideoCommand(
            "SEEK_BY",
            JSONObject().put("delta", deltaSeconds)
        )
    }

    private fun updateSpeedButtonLabel() {
        binding.videoOverlay.btnVideoSpeed.text =
            getString(R.string.video_speed_fmt, formatSpeed(currentVideoSpeed))
    }

    private fun formatSpeed(speed: Float): String {
        return if (speed % 1f == 0f) speed.toInt().toString() + ".0" else speed.toString()
    }

    private fun showVideoHud(text: String) {
        binding.videoOverlay.tvVideoHud.text = text
        binding.videoOverlay.cardVideoHud.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideHudRunnable)
        uiHandler.postDelayed(hideHudRunnable, 1100L)
    }

    private fun scheduleQuickBarAutoHide() {
        uiHandler.removeCallbacks(hideQuickBarRunnable)
        if (isFullscreen && !isTouchLocked) {
            uiHandler.postDelayed(hideQuickBarRunnable, 3500L)
        }
    }

    private fun setTouchLocked(locked: Boolean) {
        isTouchLocked = locked
        binding.videoOverlay.touchLockLayer.visibility = if (locked) View.VISIBLE else View.GONE
        if (locked) {
            uiHandler.removeCallbacks(hideQuickBarRunnable)
            binding.videoOverlay.scrollVideoQuickBar.visibility = View.GONE
            binding.videoOverlay.btnToggleVideoBar.visibility = View.GONE
            showVideoHud(getString(R.string.video_touch_locked))
        } else {
            binding.videoOverlay.scrollVideoQuickBar.visibility = View.VISIBLE
            binding.videoOverlay.btnToggleVideoBar.visibility = View.GONE
            scheduleQuickBarAutoHide()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isFullscreen) {
                    if (isTouchLocked) {
                        showVideoHud(getString(R.string.video_unlock_hint))
                        return
                    }
                    val session = tabManager.getSession(tabManager.activeTabFlow.value.id)
                    session?.exitFullScreen()
                    setFullscreenUi(false, null)
                    return
                }
                if (binding.findBar.visibility == View.VISIBLE) {
                    binding.btnFindClose.performClick()
                    return
                }
                if (binding.etUrl.hasFocus()) {
                    binding.etUrl.clearFocus()
                    hideKeyboard()
                    return
                }
                val active = tabManager.activeTabFlow.value
                val session = tabManager.getSession(active.id)
                if (!UrlUtils.isInternalHome(active.url) && active.canGoBack && session != null) {
                    session.goBack()
                    return
                }
                if (!UrlUtils.isInternalHome(active.url)) {
                    returnActiveTabToHome()
                    return
                }
                if (tabManager.tabsFlow.value.size > 1) {
                    attachedTabIds.remove(active.id)
                    uBlockActionAttachedIds.remove(active.id)
                    tabManager.closeTab(active.id)
                    return
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })
    }

    private fun observeTabState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    GeckoEngine.uBlockExtension.collect { ext ->
                        if (ext != null) {
                            for (tab in tabManager.tabsFlow.value) {
                                val session = tabManager.getSession(tab.id) ?: continue
                                if (uBlockActionAttachedIds.add(tab.id)) {
                                    attachUBlockActionDelegate(tab.id, session, ext)
                                }
                            }
                        }
                    }
                }
                launch {
                    GeckoEngine.uBlockReady.collect {
                        renderShieldButton(tabManager.activeTabFlow.value)
                    }
                }
                launch {
                    tabManager.tabsFlow.collect { list ->
                        binding.tvTabCount.text = getString(R.string.tab_count_fmt, list.size)
                    }
                }
                launch {
                    tabManager.activeTabFlow.collect { tab ->
                        val session = tabManager.getSession(tab.id)
                        if (session != null && activeSessionBoundId != tab.id) {
                            if (activeSessionBoundId != null) {
                                resetVideoSessionState(exitSessionFullscreen = true)
                            }
                            activeSessionBoundId?.let { prevId ->
                                if (prevId != tab.id) {
                                    tabManager.getSession(prevId)?.let { prevSession ->
                                        GeckoEngine.setTabActive(prevSession, false)
                                    }
                                }
                            }
                            ensureDelegatesAttached(tab.id, session)
                            binding.geckoView.setSession(session)
                            activeSessionBoundId = tab.id
                            GeckoEngine.setTabActive(session, true)
                        }
                        renderActiveTab(tab)
                    }
                }
            }
        }
    }

    private fun renderActiveTab(tab: BrowserTab) {
        val isHome = UrlUtils.isInternalHome(tab.url)
        binding.homeView.root.visibility = if (isHome) View.VISIBLE else View.GONE
        binding.geckoView.visibility = if (isHome) View.INVISIBLE else View.VISIBLE
        if (isHome && lastRenderedIsHome != true) {
            refreshHomeData()
        }
        lastRenderedIsHome = isHome

        if (lastAppliedPrivateTheme != tab.isPrivate) {
            applyToolbarTheme(tab.isPrivate)
            applyImePrivacyFlag(tab.isPrivate)
            lastAppliedPrivateTheme = tab.isPrivate
        }
        renderShieldButton(tab)

        if (!binding.etUrl.hasFocus() && lastRenderedUrlRaw != tab.url) {
            renderUrlDisplay(tab)
            lastRenderedUrlRaw = tab.url
        }
        updateUrlActionButtons(binding.etUrl.hasFocus(), tab)

        val securityMode = when {
            tab.isPrivate -> 2
            tab.isSecure -> 1
            else -> 0
        }
        if (securityMode != lastSecurityMode) {
            lastSecurityMode = securityMode
            binding.ivSecurityIcon.setImageResource(
                when (securityMode) {
                    2 -> R.drawable.ic_incognito
                    1 -> R.drawable.ic_lock
                    else -> R.drawable.ic_search
                }
            )
        }

        binding.progressBar.visibility = if (tab.isLoading && !isHome) View.VISIBLE else View.GONE
        binding.progressBar.progress = tab.progress

        binding.btnNavBack.isEnabled = !isHome
        binding.btnNavBack.alpha = if (!isHome) 1f else 0.35f
        binding.btnNavForward.isEnabled = tab.canGoForward
        binding.btnNavForward.alpha = if (tab.canGoForward) 1f else 0.35f
        binding.btnNavHome.isEnabled = !isHome
        binding.btnNavHome.alpha = if (!isHome) 1f else 0.45f
    }

    private fun renderShieldButton(tab: BrowserTab) {
        val isHome = UrlUtils.isInternalHome(tab.url)
        val paused = !isHome && isHostCurrentlyPaused(tab.url, tab.isPrivate)
        val ready = GeckoEngine.uBlockReady.value
        val tintRes = when {
            paused -> R.color.shield_warning
            ready -> R.color.shield_active
            else -> R.color.shield_warning
        }
        binding.btnShield.setColorFilter(ContextCompat.getColor(this, tintRes))

        val totalBlocked = tab.blockedCount + tab.trackerBlockedCount
        if (!isHome && totalBlocked > 0) {
            binding.tvShieldBadge.visibility = View.VISIBLE
            binding.tvShieldBadge.text = if (totalBlocked > 99) "99+" else totalBlocked.toString()
        } else {
            binding.tvShieldBadge.visibility = View.GONE
        }
    }

    private fun applyToolbarTheme(isPrivate: Boolean) {
        val onSurface = resolveThemeColor(com.google.android.material.R.attr.colorOnSurface, R.color.brand_on_surface)
        val onSurfaceVariant = resolveThemeColor(com.google.android.material.R.attr.colorOnSurfaceVariant, R.color.brand_on_surface)
        val surface = resolveThemeColor(com.google.android.material.R.attr.colorSurface, R.color.brand_surface)

        if (isPrivate) {
            val incognitoBg = ContextCompat.getColor(this, R.color.incognito_bg)
            val incognitoSurface = ContextCompat.getColor(this, R.color.incognito_surface)
            val incognitoAccent = ContextCompat.getColor(this, R.color.incognito_accent)
            val white = Color.WHITE
            val hintLavender = Color.parseColor("#D8B4FE")

            binding.toolbarContainer.setBackgroundColor(incognitoBg)
            binding.bottomBar.setBackgroundColor(incognitoBg)
            binding.etUrl.setTextColor(white)
            binding.etUrl.setHintTextColor(hintLavender)
            binding.ivSecurityIcon.setColorFilter(incognitoAccent)
            binding.btnReloadUrl.setColorFilter(white)
            binding.btnClearUrl.setColorFilter(white)
            binding.btnNavBack.setColorFilter(white)
            binding.btnNavForward.setColorFilter(white)
            binding.btnNavHome.setColorFilter(white)
            binding.btnMenu.setColorFilter(white)
            binding.tvTabCount.setTextColor(white)
            binding.tvTabCount.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 6f * resources.displayMetrics.density
                setStroke((1.5f * resources.displayMetrics.density).toInt(), white)
            }
            binding.urlBarBox.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 20f * resources.displayMetrics.density
                setColor(incognitoSurface)
            }
            binding.etFindQuery.setTextColor(white)
            binding.etFindQuery.setHintTextColor(hintLavender)
            binding.tvFindCount.setTextColor(hintLavender)
            binding.btnFindPrev.setColorFilter(white)
            binding.btnFindNext.setColorFilter(white)
            binding.btnFindClose.setColorFilter(white)
        } else {
            binding.toolbarContainer.setBackgroundColor(surface)
            binding.bottomBar.setBackgroundColor(surface)
            binding.etUrl.setTextColor(onSurface)
            binding.etUrl.setHintTextColor(onSurfaceVariant)
            binding.ivSecurityIcon.setColorFilter(onSurfaceVariant)
            binding.btnReloadUrl.setColorFilter(onSurfaceVariant)
            binding.btnClearUrl.setColorFilter(onSurfaceVariant)
            binding.btnNavBack.setColorFilter(onSurface)
            binding.btnNavForward.setColorFilter(onSurface)
            binding.btnNavHome.setColorFilter(onSurface)
            binding.btnMenu.setColorFilter(onSurface)
            binding.tvTabCount.setTextColor(onSurface)
            binding.tvTabCount.setBackgroundResource(R.drawable.bg_tab_counter)
            binding.urlBarBox.setBackgroundResource(R.drawable.bg_url_bar)
            binding.etFindQuery.setTextColor(onSurface)
            binding.etFindQuery.setHintTextColor(onSurfaceVariant)
            binding.tvFindCount.setTextColor(onSurfaceVariant)
            binding.btnFindPrev.setColorFilter(onSurface)
            binding.btnFindNext.setColorFilter(onSurface)
            binding.btnFindClose.setColorFilter(onSurface)
        }
    }

    private fun applyImePrivacyFlag(isPrivate: Boolean) {
        val noLearn = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        val targetUrlIme = if (isPrivate) {
            EditorInfo.IME_ACTION_GO or noLearn
        } else {
            EditorInfo.IME_ACTION_GO
        }
        if (binding.etUrl.imeOptions != targetUrlIme) {
            binding.etUrl.imeOptions = targetUrlIme
        }

        val targetFindIme = if (isPrivate) {
            EditorInfo.IME_ACTION_SEARCH or noLearn
        } else {
            EditorInfo.IME_ACTION_SEARCH
        }
        if (binding.etFindQuery.imeOptions != targetFindIme) {
            binding.etFindQuery.imeOptions = targetFindIme
        }
    }

    private fun resolveThemeColor(attrRes: Int, fallbackColorRes: Int): Int {
        val typedArray = obtainStyledAttributes(intArrayOf(attrRes))
        val color = typedArray.getColor(0, ContextCompat.getColor(this, fallbackColorRes))
        typedArray.recycle()
        return color
    }

    private fun renderUrlDisplay(tab: BrowserTab) {
        if (UrlUtils.isInternalHome(tab.url)) {
            binding.etUrl.setText("")
        } else {
            binding.etUrl.setText(UrlUtils.extractDisplayHost(tab.url))
        }
    }

    private fun isHostCurrentlyPaused(url: String?, isPrivate: Boolean): Boolean {
        val host = UrlUtils.extractNormalizedHost(url)
        if (host.isEmpty()) return false
        return if (isPrivate) {
            tabManager.isPrivateHostWhitelisted(host)
        } else {
            prefs.isHostWhitelisted(host)
        }
    }

    private fun syncPolicyToExtensions() {
        GeckoEngine.syncMediaShieldPolicy(
            pausedHosts = prefs.getWhitelistedHosts(),
            antiNagUnlock = prefs.antiNagUnlockEnabled,
            popupBlockStrict = prefs.popupBlockStrict,
            privatePausedHosts = tabManager.getPrivateWhitelistedHosts()
        )
    }

    private fun loadInCurrentTab(url: String) {
        val active = tabManager.activeTabFlow.value
        val session = tabManager.getSession(active.id) ?: return
        val paused = isHostCurrentlyPaused(url, active.isPrivate)
        session.settings.useTrackingProtection = !paused
        tabManager.updateTab(active.id) {
            it.copy(
                url = url,
                title = if (UrlUtils.isInternalHome(url)) "" else it.title,
                isSecure = if (UrlUtils.isInternalHome(url)) false else it.isSecure,
                blockedCount = 0,
                trackerBlockedCount = 0,
                blockedDomains = emptyList(),
                isSiteShieldPaused = paused
            )
        }
        if (UrlUtils.isInternalHome(url)) {
            session.stop()
        } else {
            GeckoEngine.setTabActive(session, true)
            session.loadUri(url)
        }
    }

    private fun openNewTabAndLoad(url: String, isPrivate: Boolean) {
        val created = tabManager.openTab(
            url = url,
            isPrivate = isPrivate,
            isDesktop = prefs.defaultDesktopMode,
            select = true
        )
        val session = tabManager.getSession(created.id) ?: return
        val paused = isHostCurrentlyPaused(url, isPrivate)
        session.settings.useTrackingProtection = !paused
        ensureDelegatesAttached(created.id, session)
        if (!UrlUtils.isInternalHome(url)) {
            GeckoEngine.setTabActive(session, true)
            session.loadUri(url)
        }
    }

    override fun onToggleDesktopMode(enabled: Boolean) {
        toggleDesktopModeForActiveTab(enabled)
    }

    override fun onOpenUBlockDashboard(dashboardUrl: String) {
        val active = tabManager.activeTabFlow.value
        openNewTabAndLoad(dashboardUrl, isPrivate = active.isPrivate)
    }

    override fun onToggleSiteShieldPause(paused: Boolean) {
        val active = tabManager.activeTabFlow.value
        val host = UrlUtils.extractNormalizedHost(active.url)
        if (host.isEmpty()) return

        if (active.isPrivate) {
            tabManager.setPrivateHostWhitelisted(host, paused)
        } else {
            prefs.setHostWhitelisted(host, paused)
        }

        val session = tabManager.getSession(active.id)
        session?.settings?.useTrackingProtection = !paused
        tabManager.updateTab(active.id) { it.copy(isSiteShieldPaused = paused) }

        GeckoEngine.setUBlockSitePause(
            url = active.url,
            host = host,
            isPrivate = active.isPrivate,
            paused = paused
        )
        syncPolicyToExtensions()

        if (!UrlUtils.isInternalHome(active.url)) {
            session?.reload()
        }
    }

    override fun onSelectTab(tabId: String) {
        tabManager.selectTab(tabId)
    }

    override fun onCloseTab(tabId: String) {
        attachedTabIds.remove(tabId)
        uBlockActionAttachedIds.remove(tabId)
        tabManager.closeTab(tabId)
    }

    override fun onNewNormalTab() {
        openNewTabAndLoad(UrlUtils.HOME_URL, isPrivate = false)
    }

    override fun onNewIncognitoTab() {
        openNewTabAndLoad(UrlUtils.HOME_URL, isPrivate = true)
    }

    override fun onCloseAllIncognitoTabs() {
        tabManager.tabsFlow.value
            .filter { it.isPrivate }
            .forEach {
                attachedTabIds.remove(it.id)
                uBlockActionAttachedIds.remove(it.id)
            }
        tabManager.closeAllPrivateTabs()
    }

    private fun toggleDesktopModeForActiveTab(enabled: Boolean) {
        val active = tabManager.activeTabFlow.value
        val session = tabManager.getSession(active.id) ?: return
        session.settings.userAgentMode =
            if (enabled) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        tabManager.updateTab(active.id) { it.copy(isDesktopMode = enabled) }
        if (!UrlUtils.isInternalHome(active.url)) {
            session.reload()
        }
    }

    private fun showOverflowMenu(anchor: View) {
        val active = tabManager.activeTabFlow.value
        val session = tabManager.getSession(active.id)
        val isHome = UrlUtils.isInternalHome(active.url)
        val bookmarked = !isHome && (active.url in bookmarkedUrls)

        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.menu_browser, popup.menu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true)
        }
        popup.menu.findItem(R.id.action_back).isEnabled = !isHome && active.canGoBack
        popup.menu.findItem(R.id.action_forward).isEnabled = active.canGoForward
        popup.menu.findItem(R.id.action_reload).isEnabled = !isHome
        popup.menu.findItem(R.id.action_bookmark_toggle).apply {
            isEnabled = !isHome
            setTitle(if (bookmarked) R.string.menu_bookmark_remove else R.string.menu_bookmark_add)
            setIcon(if (bookmarked) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark_border)
        }
        popup.menu.findItem(R.id.action_desktop_site).isChecked = active.isDesktopMode
        popup.menu.findItem(R.id.action_find_in_page).isEnabled = !isHome
        popup.menu.findItem(R.id.action_share).isEnabled = !isHome

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_back -> {
                    session?.goBack()
                    true
                }
                R.id.action_forward -> {
                    session?.goForward()
                    true
                }
                R.id.action_reload -> {
                    session?.reload()
                    true
                }
                R.id.action_new_tab -> {
                    onNewNormalTab()
                    true
                }
                R.id.action_new_incognito -> {
                    onNewIncognitoTab()
                    true
                }
                R.id.action_bookmark_toggle -> {
                    if (bookmarked) {
                        bookmarkedUrls.remove(active.url)
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { db.removeBookmarkByUrl(active.url) }
                            refreshHomeData()
                        }
                        Snackbar.make(binding.root, R.string.bookmark_removed, Snackbar.LENGTH_SHORT).show()
                    } else {
                        bookmarkedUrls.add(active.url)
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { db.addBookmark(active.title, active.url) }
                            refreshHomeData()
                        }
                        Snackbar.make(binding.root, R.string.bookmark_saved, Snackbar.LENGTH_SHORT).show()
                    }
                    true
                }
                R.id.action_desktop_site -> {
                    toggleDesktopModeForActiveTab(!active.isDesktopMode)
                    true
                }
                R.id.action_find_in_page -> {
                    binding.findBar.visibility = View.VISIBLE
                    binding.etFindQuery.requestFocus()
                    showKeyboard(binding.etFindQuery)
                    true
                }
                R.id.action_share -> {
                    val shareUrl = if (prefs.cleanShareUrls) {
                        UrlUtils.cleanTrackingParams(active.url)
                    } else {
                        active.url
                    }
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, active.title)
                        putExtra(Intent.EXTRA_TEXT, shareUrl)
                    }
                    startActivity(Intent.createChooser(shareIntent, getString(R.string.menu_share)))
                    true
                }
                R.id.action_bookmarks -> {
                    openUrlLauncher.launch(Intent(this, BookmarksActivity::class.java))
                    true
                }
                R.id.action_history -> {
                    openUrlLauncher.launch(Intent(this, HistoryActivity::class.java))
                    true
                }
                R.id.action_downloads -> {
                    try {
                        startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
                    } catch (_: ActivityNotFoundException) {
                    }
                    true
                }
                R.id.action_settings -> {
                    openUrlLauncher.launch(Intent(this, SettingsActivity::class.java))
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun attachDelegates(tabId: String, session: GeckoSession) {
        session.contentBlockingDelegate = object : ContentBlocking.Delegate {
            override fun onContentBlocked(
                session: GeckoSession,
                event: ContentBlocking.BlockEvent
            ) {
                val domain = UrlUtils.extractNormalizedHost(event.uri).ifEmpty { event.uri }
                tabManager.recordBlockedDomain(tabId, domain)
            }
        }

        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                isVideoPlaying = true
                updateKeepScreenOn()
            }

            override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                isVideoPlaying = false
                updateKeepScreenOn()
            }

            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                isVideoPlaying = false
                updateKeepScreenOn()
            }

            override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                isVideoPlaying = false
                updateKeepScreenOn()
            }

            override fun onFullscreen(
                session: GeckoSession,
                mediaSession: MediaSession,
                enabled: Boolean,
                meta: MediaSession.ElementMetadata?
            ) {
                setFullscreenUi(enabled, meta)
            }
        }

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (url.isNullOrBlank()) return
                tabManager.updateTab(tabId) { current ->
                    if (url.equals("about:blank", ignoreCase = true) && UrlUtils.isInternalHome(current.url)) {
                        current
                    } else {
                        val baseChanged = current.url.substringBefore('#') != url.substringBefore('#')
                        val paused = isHostCurrentlyPaused(url, current.isPrivate)
                        if (baseChanged) {
                            session.settings.useTrackingProtection = !paused
                        }
                        current.copy(
                            url = url,
                            title = if (baseChanged) "" else current.title,
                            isSecure = if (baseChanged) false else current.isSecure,
                            blockedCount = if (baseChanged) 0 else current.blockedCount,
                            trackerBlockedCount = if (baseChanged) 0 else current.trackerBlockedCount,
                            blockedDomains = if (baseChanged) emptyList() else current.blockedDomains,
                            isSiteShieldPaused = paused
                        )
                    }
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                tabManager.updateTab(tabId) { it.copy(canGoBack = canGoBack) }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                tabManager.updateTab(tabId) { it.copy(canGoForward = canGoForward) }
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                return when (ExternalSchemeGuard.classifyUri(request.uri)) {
                    UriAction.ALLOW_IN_BROWSER -> GeckoResult.fromValue(AllowOrDeny.ALLOW)
                    UriAction.BLOCK_SILENT -> GeckoResult.fromValue(AllowOrDeny.DENY)
                    UriAction.PROMPT_EXTERNAL_APP -> {
                        if (request.hasUserGesture) {
                            runOnUiThread { promptOpenExternalApp(request.uri) }
                        } else {
                            runOnUiThread {
                                Snackbar.make(binding.root, R.string.external_app_blocked, Snackbar.LENGTH_SHORT).show()
                            }
                        }
                        GeckoResult.fromValue(AllowOrDeny.DENY)
                    }
                }
            }

            override fun onNewSession(
                session: GeckoSession,
                uri: String
            ): GeckoResult<GeckoSession> {
                when (ExternalSchemeGuard.classifyUri(uri)) {
                    UriAction.BLOCK_SILENT -> {
                        if (uri.isNotBlank()) {
                            return GeckoResult.fromValue(null)
                        }
                    }
                    UriAction.PROMPT_EXTERNAL_APP -> {
                        runOnUiThread { promptOpenExternalApp(uri) }
                        return GeckoResult.fromValue(null)
                    }
                    UriAction.ALLOW_IN_BROWSER -> Unit
                }

                val parent = tabManager.tabsFlow.value.firstOrNull { it.id == tabId }
                val isPrivate = parent?.isPrivate ?: false
                val parentPaused = isHostCurrentlyPaused(parent?.url, isPrivate)

                if (prefs.popupBlockStrict && !parentPaused) {
                    val withinWindow = (System.currentTimeMillis() - lastTrustedBlankTimestamp) <= POPUP_CLICK_WINDOW_MS
                    val matchesTrusted = withinWindow && (
                        uri.isBlank() ||
                            uri.equals("about:blank", ignoreCase = true) ||
                            uri == lastTrustedBlankUrl ||
                            lastTrustedBlankUrl.startsWith(uri.substringBefore('#'))
                        )
                    if (!matchesTrusted) {
                        runOnUiThread { showPopupBlockedSnackbar(uri) }
                        return GeckoResult.fromValue(null)
                    }
                }

                val targetUrl = if (uri.isBlank()) "about:blank" else uri
                val childPaused = isHostCurrentlyPaused(targetUrl, isPrivate)
                val childSession = GeckoEngine.createUnopenedSession(
                    isPrivate = isPrivate,
                    isDesktop = prefs.defaultDesktopMode
                )
                childSession.settings.useTrackingProtection = !childPaused
                val newTab = tabManager.openTabWithSession(
                    url = targetUrl,
                    isPrivate = isPrivate,
                    isDesktop = prefs.defaultDesktopMode,
                    session = childSession,
                    select = false
                )
                if (childPaused) {
                    tabManager.updateTab(newTab.id) { it.copy(isSiteShieldPaused = true) }
                }
                ensureDelegatesAttached(newTab.id, childSession)
                uiHandler.post {
                    if (!isDestroyed && !isFinishing) {
                        tabManager.selectTab(newTab.id)
                    }
                }
                return GeckoResult.fromValue(childSession)
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                if (tabId == tabManager.activeTabFlow.value.id && !UrlUtils.isInternalHome(url)) {
                    resetVideoSessionState(exitSessionFullscreen = true)
                }
                tabManager.updateTab(tabId) { it.copy(isLoading = true, progress = 10) }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tabManager.updateTab(tabId) {
                    it.copy(progress = progress, isLoading = progress in 1..99)
                }
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tabManager.updateTab(tabId) { it.copy(isLoading = false, progress = 100) }
            }

            override fun onSecurityChange(
                session: GeckoSession,
                securityInfo: GeckoSession.ProgressDelegate.SecurityInformation
            ) {
                tabManager.updateTab(tabId) { it.copy(isSecure = securityInfo.isSecure) }
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (title.isNullOrBlank()) return
                tabManager.updateTab(tabId) { it.copy(title = title) }
                val tab = tabManager.tabsFlow.value.firstOrNull { it.id == tabId } ?: return
                if (!tab.isPrivate && !UrlUtils.isInternalHome(tab.url)) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        try {
                            db.updateLatestHistoryTitle(tab.url, title, isPrivate = false)
                        } catch (_: IllegalStateException) {
                        }
                    }
                }
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                setFullscreenUi(fullScreen, null)
            }

            override fun onCloseRequest(session: GeckoSession) {
                attachedTabIds.remove(tabId)
                uBlockActionAttachedIds.remove(tabId)
                tabManager.closeTab(tabId)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                lifecycleScope.launch {
                    val savedName = withContext(Dispatchers.IO) {
                        DownloadHelper.enqueueOrSave(this@MainActivity, response)
                    }
                    val message = if (savedName != null) {
                        getString(R.string.download_started, savedName)
                    } else {
                        getString(R.string.download_failed)
                    }
                    Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
                }
            }

            override fun onCrash(session: GeckoSession) {
                tabManager.updateTab(tabId) { it.copy(isLoading = false, progress = 0) }
                val tab = tabManager.tabsFlow.value.firstOrNull { it.id == tabId }
                if (tab != null && tab.id == tabManager.activeTabFlow.value.id && !UrlUtils.isInternalHome(tab.url)) {
                    session.reload()
                }
            }

            override fun onKill(session: GeckoSession) {
                tabManager.updateTab(tabId) { it.copy(isLoading = false, progress = 0) }
                val tab = tabManager.tabsFlow.value.firstOrNull { it.id == tabId }
                if (tab != null && tab.id == tabManager.activeTabFlow.value.id && !UrlUtils.isInternalHome(tab.url)) {
                    session.reload()
                }
            }
        }

        session.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onVisited(
                session: GeckoSession,
                url: String,
                lastVisitedURL: String?,
                flags: Int
            ): GeckoResult<Boolean> {
                val tab = tabManager.tabsFlow.value.firstOrNull { it.id == tabId }
                if (tab == null || tab.isPrivate) {
                    return GeckoResult.fromValue(false)
                }
                val isTopLevel = (flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL) != 0
                val isError = (flags and GeckoSession.HistoryDelegate.VISIT_UNRECOVERABLE_ERROR) != 0
                if (isTopLevel && !isError) {
                    val currentTitle = if (tab.url.substringBefore('#') == url.substringBefore('#')) {
                        tab.title
                    } else {
                        ""
                    }
                    lifecycleScope.launch(Dispatchers.IO) {
                        try {
                            db.recordHistory(currentTitle, url, isPrivate = false)
                        } catch (_: IllegalStateException) {
                        }
                    }
                    return GeckoResult.fromValue(true)
                }
                return GeckoResult.fromValue(false)
            }
        }

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<out String>?,
                callback: GeckoSession.PermissionDelegate.Callback
            ) {
                val list = permissions.orEmpty()
                if (Build.VERSION.SDK_INT < 36 && list.any { it == "android.permission.ACCESS_LOCAL_NETWORK" }) {
                    callback.reject()
                    return
                }
                val reqs = list.filter {
                    ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
                }
                if (reqs.isEmpty()) {
                    callback.grant()
                } else {
                    pendingAndroidPermissionCallback?.reject()
                    pendingAndroidPermissionCallback = callback
                    androidPermissionLauncher.launch(reqs.toTypedArray())
                }
            }

            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                return when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS ->
                        GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)

                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ->
                        GeckoResult.fromValue(
                            if (tabId == tabManager.activeTabFlow.value.id) {
                                GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                            } else {
                                GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                            }
                        )

                    GeckoSession.PermissionDelegate.PERMISSION_TRACKING ->
                        GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)

                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION,
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> {
                        val result = GeckoResult<Int>()
                        val label = if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION) {
                            "vị trí"
                        } else {
                            "thông báo"
                        }
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setMessage("Trang ${UrlUtils.extractDisplayHost(perm.uri)} muốn truy cập $label?")
                            .setPositiveButton("Cho phép") { _, _ ->
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                            }
                            .setNegativeButton("Từ chối") { _, _ ->
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                            }
                            .setOnCancelListener {
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                            }
                            .show()
                        result
                    }

                    else -> GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                }
            }
        }

        session.promptDelegate = object : GeckoSession.PromptDelegate {
            override fun onPopupPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.PopupPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val uri = prompt.targetUri.orEmpty()
                if (uri.isNotBlank() && ExternalSchemeGuard.classifyUri(uri) != UriAction.ALLOW_IN_BROWSER) {
                    return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
                }
                val tab = tabManager.tabsFlow.value.firstOrNull { it.id == tabId }
                val isPrivate = tab?.isPrivate ?: false
                val paused = isHostCurrentlyPaused(tab?.url, isPrivate)
                val withinWindow = (System.currentTimeMillis() - lastTrustedBlankTimestamp) <= POPUP_CLICK_WINDOW_MS
                val matchesTrusted = withinWindow && (
                    uri.isBlank() ||
                        uri.equals("about:blank", ignoreCase = true) ||
                        uri == lastTrustedBlankUrl ||
                        lastTrustedBlankUrl.startsWith(uri.substringBefore('#'))
                    )
                if (!prefs.popupBlockStrict || paused || matchesTrusted) {
                    return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))
                }
                runOnUiThread { showPopupBlockedSnackbar(uri) }
                return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
            }

            override fun onAlertPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(prompt.title)
                    .setMessage(prompt.message)
                    .setPositiveButton(android.R.string.ok) { _, _ -> result.complete(prompt.dismiss()) }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
                return result
            }

            override fun onButtonPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(prompt.title)
                    .setMessage(prompt.message)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE))
                    }
                    .setNegativeButton(android.R.string.cancel) { _, _ ->
                        result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE))
                    }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
                return result
            }
        }
    }

    private fun showPopupBlockedSnackbar(uri: String) {
        val bar = Snackbar.make(binding.root, R.string.popup_blocked_prompt, Snackbar.LENGTH_LONG)
        if (uri.startsWith("http://", ignoreCase = true) || uri.startsWith("https://", ignoreCase = true)) {
            bar.setAction(R.string.popup_blocked_open) {
                val active = tabManager.activeTabFlow.value
                openNewTabAndLoad(uri, isPrivate = active.isPrivate)
            }
        }
        bar.show()
    }

    private fun promptOpenExternalApp(uriString: String) {
        Snackbar.make(binding.root, R.string.external_app_prompt, Snackbar.LENGTH_LONG)
            .setAction(R.string.external_app_open) {
                try {
                    val intent = if (uriString.startsWith("intent://", ignoreCase = true)) {
                        Intent.parseUri(uriString, Intent.URI_INTENT_SCHEME)
                    } else {
                        Intent(Intent.ACTION_VIEW, Uri.parse(uriString))
                    }
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                } catch (_: Exception) {
                }
            }
            .show()
    }

    private fun updateKeepScreenOn() {
        if (isFullscreen || isVideoPlaying) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun resetVideoSessionState(exitSessionFullscreen: Boolean) {
        if (isTouchLocked) {
            isTouchLocked = false
        }
        binding.videoOverlay.touchLockLayer.visibility = View.GONE
        if (isFullscreen) {
            if (exitSessionFullscreen) {
                tabManager.getSession(tabManager.activeTabFlow.value.id)?.exitFullScreen()
            }
            setFullscreenUi(false, null)
        }
        isVideoPlaying = false
        isAspectFill = false
        if (currentVideoSpeed != 1.0f) {
            currentVideoSpeed = 1.0f
            updateSpeedButtonLabel()
        }
        updateKeepScreenOn()
    }

    private fun setFullscreenUi(fullScreen: Boolean, meta: MediaSession.ElementMetadata?) {
        if (isFullscreen == fullScreen && meta == null) return
        isFullscreen = fullScreen
        binding.toolbarContainer.visibility = if (fullScreen) View.GONE else View.VISIBLE
        binding.bottomBar.visibility =
            if (fullScreen || binding.etUrl.hasFocus()) View.GONE else View.VISIBLE
        binding.videoOverlay.root.visibility = if (fullScreen) View.VISIBLE else View.GONE

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullScreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())

            if (meta != null && meta.width > meta.height) {
                currentOrientationIsLandscape = true
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            binding.videoOverlay.scrollVideoQuickBar.visibility = View.VISIBLE
            binding.videoOverlay.btnToggleVideoBar.visibility = View.GONE
            scheduleQuickBarAutoHide()
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            uiHandler.removeCallbacks(hideQuickBarRunnable)
            if (isTouchLocked) {
                setTouchLocked(false)
            } else {
                binding.videoOverlay.touchLockLayer.visibility = View.GONE
            }
            if (isAspectFill) {
                isAspectFill = false
                GeckoEngine.sendVideoCommand("SET_ASPECT_FILL", JSONObject().put("fill", false))
            }
            currentOrientationIsLandscape = false
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        updateKeepScreenOn()
    }

    private fun showKeyboard(target: View) {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(target, 0)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.etUrl.windowToken, 0)
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        attachedTabIds.clear()
        uBlockActionAttachedIds.clear()
        tabManager.closeAll()
        super.onDestroy()
        db.close()
    }

    companion object {
        private const val MAX_LIVE_SESSIONS = 6
        private const val POPUP_CLICK_WINDOW_MS = 1500L
    }
}
