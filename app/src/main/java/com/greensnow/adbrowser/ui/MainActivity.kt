package com.greensnow.adbrowser.ui

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.greensnow.adbrowser.R
import com.greensnow.adbrowser.data.BrowserDatabase
import com.greensnow.adbrowser.data.BrowserPrefs
import com.greensnow.adbrowser.databinding.ActivityMainBinding
import com.greensnow.adbrowser.engine.GeckoEngine
import com.greensnow.adbrowser.model.SearchEngine
import com.greensnow.adbrowser.tabs.BrowserTab
import com.greensnow.adbrowser.tabs.TabManager
import com.greensnow.adbrowser.util.DownloadHelper
import com.greensnow.adbrowser.util.ExternalSchemeGuard
import com.greensnow.adbrowser.util.UriAction
import com.greensnow.adbrowser.util.UrlUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebResponse

class MainActivity :
    AppCompatActivity(),
    ShieldBottomSheet.Listener,
    TabSwitcherBottomSheet.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: BrowserPrefs
    private lateinit var db: BrowserDatabase
    private lateinit var tabManager: TabManager<GeckoSession>
    private lateinit var homeBookmarksAdapter: BookmarkHistoryAdapter

    private val attachedTabIds = HashSet<String>()
    private var activeSessionBoundId: String? = null
    private var activeSearchEngineOverride: SearchEngine? = null
    private var isFullscreen = false
    private var pendingAndroidPermissionCallback: GeckoSession.PermissionDelegate.Callback? = null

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
            refreshHomeBookmarks()
            updateSearchHint()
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

        tabManager = TabManager(
            sessionFactory = { isPrivate, isDesktop ->
                GeckoEngine.createSession(this, isPrivate, isDesktop)
            },
            sessionCloser = { session ->
                session.close()
            }
        )

        setupInitialSession()
        setupToolbarAndOmnibox()
        setupHomePage()
        setupFindBar()
        setupBackNavigation()
        observeTabState()

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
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
    }

    private fun setupToolbarAndOmnibox() {
        binding.btnShield.setOnClickListener {
            val active = tabManager.activeTabFlow.value
            ShieldBottomSheet.newInstance(
                isPrivate = active.isPrivate,
                isDesktopMode = active.isDesktopMode
            ).show(supportFragmentManager, "shield_sheet")
        }

        binding.btnTabs.setOnClickListener {
            TabSwitcherBottomSheet().show(supportFragmentManager, "tab_switcher")
        }

        binding.btnMenu.setOnClickListener { showOverflowMenu(it) }

        binding.btnClearUrl.setOnClickListener {
            binding.etUrl.setText("")
            binding.etUrl.requestFocus()
        }

        binding.etUrl.setOnFocusChangeListener { _, hasFocus ->
            binding.searchEngineChipsScroll.visibility = if (hasFocus) View.VISIBLE else View.GONE
            binding.btnClearUrl.visibility =
                if (hasFocus && !binding.etUrl.text.isNullOrEmpty()) View.VISIBLE else View.GONE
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
                db.removeBookmarkByUrl(item.url)
                refreshHomeBookmarks()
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

        updateSearchHint()
        refreshHomeBookmarks()
    }

    private fun updateSearchHint() {
        val engineName = prefs.defaultSearchEngine.displayName
        binding.homeView.tvHomeSearchHint.text = getString(R.string.home_search_hint, engineName)
    }

    private fun refreshHomeBookmarks() {
        val items = db.getAllBookmarks().map { SavedPageRow(it.id, it.title, it.url) }
        homeBookmarksAdapter.submitList(items)
        binding.homeView.tvHomeBookmarksEmpty.visibility =
            if (items.isEmpty()) View.VISIBLE else View.GONE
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

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isFullscreen) {
                    val session = tabManager.getSession(tabManager.activeTabFlow.value.id)
                    session?.exitFullScreen()
                    setFullscreenUi(false)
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
                    session?.stop()
                    session?.setActive(false)
                    tabManager.updateTab(active.id) {
                        it.copy(
                            url = UrlUtils.HOME_URL,
                            title = "",
                            progress = 0,
                            isLoading = false,
                            isSecure = false
                        )
                    }
                    return
                }
                if (tabManager.tabsFlow.value.size > 1) {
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
                    GeckoEngine.uBlockReady.collect { ready ->
                        val tintRes = if (ready) R.color.shield_active else R.color.shield_warning
                        binding.btnShield.setColorFilter(ContextCompat.getColor(this@MainActivity, tintRes))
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
                            ensureDelegatesAttached(tab.id, session)
                            binding.geckoView.setSession(session)
                            activeSessionBoundId = tab.id
                        }
                        session?.setActive(!UrlUtils.isInternalHome(tab.url))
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
        if (isHome) {
            refreshHomeBookmarks()
        }

        applyToolbarTheme(tab.isPrivate)
        applyImePrivacyFlag(tab.isPrivate)

        if (!binding.etUrl.hasFocus()) {
            renderUrlDisplay(tab)
        }

        binding.ivSecurityIcon.setImageResource(
            when {
                tab.isPrivate -> R.drawable.ic_incognito
                tab.isSecure -> R.drawable.ic_lock
                else -> R.drawable.ic_search
            }
        )

        binding.progressBar.visibility = if (tab.isLoading && !isHome) View.VISIBLE else View.GONE
        binding.progressBar.progress = tab.progress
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
            binding.etUrl.setTextColor(white)
            binding.etUrl.setHintTextColor(hintLavender)
            binding.ivSecurityIcon.setColorFilter(incognitoAccent)
            binding.btnClearUrl.setColorFilter(white)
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
            binding.etUrl.setTextColor(onSurface)
            binding.etUrl.setHintTextColor(onSurfaceVariant)
            binding.ivSecurityIcon.setColorFilter(onSurfaceVariant)
            binding.btnClearUrl.setColorFilter(onSurfaceVariant)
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

    private fun loadInCurrentTab(url: String) {
        val active = tabManager.activeTabFlow.value
        val session = tabManager.getSession(active.id) ?: return
        tabManager.updateTab(active.id) {
            it.copy(
                url = url,
                title = if (UrlUtils.isInternalHome(url)) "" else it.title,
                isSecure = if (UrlUtils.isInternalHome(url)) false else it.isSecure
            )
        }
        if (UrlUtils.isInternalHome(url)) {
            session.stop()
            session.setActive(false)
        } else {
            session.setActive(true)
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
        ensureDelegatesAttached(created.id, session)
        if (!UrlUtils.isInternalHome(url)) {
            session.setActive(true)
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

    override fun onToggleSiteShieldPause(paused: Boolean) = Unit

    override fun onSelectTab(tabId: String) {
        tabManager.selectTab(tabId)
    }

    override fun onCloseTab(tabId: String) {
        attachedTabIds.remove(tabId)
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
            .forEach { attachedTabIds.remove(it.id) }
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
        val bookmarked = !isHome && db.isBookmarked(active.url)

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
                        db.removeBookmarkByUrl(active.url)
                        Snackbar.make(binding.root, R.string.bookmark_removed, Snackbar.LENGTH_SHORT).show()
                    } else {
                        db.addBookmark(active.title, active.url)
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
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, active.title)
                        putExtra(Intent.EXTRA_TEXT, active.url)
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
                        current.copy(
                            url = url,
                            title = if (baseChanged) "" else current.title,
                            isSecure = if (baseChanged) false else current.isSecure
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
                val targetUrl = if (uri.isBlank()) "about:blank" else uri
                val newTab = tabManager.openTab(
                    url = targetUrl,
                    isPrivate = isPrivate,
                    isDesktop = prefs.defaultDesktopMode,
                    select = true
                )
                val childSession = tabManager.getSession(newTab.id)!!
                ensureDelegatesAttached(newTab.id, childSession)
                return GeckoResult.fromValue(childSession)
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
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
                setFullscreenUi(fullScreen)
            }

            override fun onCloseRequest(session: GeckoSession) {
                attachedTabIds.remove(tabId)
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
                val reqs = permissions.orEmpty().filter {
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

    private fun setFullscreenUi(fullScreen: Boolean) {
        isFullscreen = fullScreen
        binding.toolbarContainer.visibility = if (fullScreen) View.GONE else View.VISIBLE
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullScreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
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
        attachedTabIds.clear()
        tabManager.closeAll()
        db.close()
        super.onDestroy()
    }
}
