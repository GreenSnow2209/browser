package com.greensnow.adbrowser.tabs

import com.greensnow.adbrowser.util.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class TabManager<S>(
    private val sessionFactory: (isPrivate: Boolean, isDesktop: Boolean) -> S,
    private val sessionCloser: (S) -> Unit,
    private val maxLiveSessions: Int = 6,
    private val onSessionRecreated: ((BrowserTab, S) -> Unit)? = null,
    private val onAllPrivateTabsClosed: (() -> Unit)? = null
) {
    private val sessions = LinkedHashMap<String, S>()
    private val lruOrder = ArrayDeque<String>()
    private val privateWhitelistedHosts = HashSet<String>()

    private val _tabsFlow: MutableStateFlow<List<BrowserTab>>
    val tabsFlow: StateFlow<List<BrowserTab>>

    private val _activeTabFlow: MutableStateFlow<BrowserTab>
    val activeTabFlow: StateFlow<BrowserTab>

    init {
        val initialTab = createTabInternal(UrlUtils.HOME_URL, isPrivate = false, isDesktop = false)
        _tabsFlow = MutableStateFlow(listOf(initialTab))
        tabsFlow = _tabsFlow.asStateFlow()
        _activeTabFlow = MutableStateFlow(initialTab)
        activeTabFlow = _activeTabFlow.asStateFlow()
    }

    private fun createTabInternal(url: String, isPrivate: Boolean, isDesktop: Boolean): BrowserTab {
        val id = UUID.randomUUID().toString()
        sessions[id] = sessionFactory(isPrivate, isDesktop)
        touchLru(id)
        return BrowserTab(
            id = id,
            url = url,
            isPrivate = isPrivate,
            isDesktopMode = isDesktop
        )
    }

    private fun touchLru(tabId: String) {
        lruOrder.remove(tabId)
        lruOrder.addLast(tabId)
    }

    fun getSession(tabId: String): S? = sessions[tabId]

    fun openTab(
        url: String = UrlUtils.HOME_URL,
        isPrivate: Boolean = false,
        isDesktop: Boolean = false,
        select: Boolean = true
    ): BrowserTab {
        val newTab = createTabInternal(url, isPrivate, isDesktop)
        val updated = _tabsFlow.value + newTab
        _tabsFlow.value = updated
        if (select) {
            _activeTabFlow.value = newTab
        }
        enforceSessionLimit()
        return newTab
    }

    fun openTabWithSession(
        url: String = UrlUtils.HOME_URL,
        isPrivate: Boolean = false,
        isDesktop: Boolean = false,
        session: S,
        select: Boolean = true
    ): BrowserTab {
        val id = UUID.randomUUID().toString()
        sessions[id] = session
        touchLru(id)
        val newTab = BrowserTab(
            id = id,
            url = url,
            isPrivate = isPrivate,
            isDesktopMode = isDesktop
        )
        _tabsFlow.value = _tabsFlow.value + newTab
        if (select) {
            _activeTabFlow.value = newTab
        }
        enforceSessionLimit()
        return newTab
    }

    fun selectTab(tabId: String) {
        val found = _tabsFlow.value.firstOrNull { it.id == tabId } ?: return
        touchLru(tabId)
        var targetTab = found
        if (found.isHibernated || sessions[tabId] == null) {
            val newSession = sessionFactory(found.isPrivate, found.isDesktopMode)
            sessions[tabId] = newSession
            targetTab = found.copy(isHibernated = false, isLoading = false, progress = 0)
            _tabsFlow.value = _tabsFlow.value.map { if (it.id == tabId) targetTab else it }
            onSessionRecreated?.invoke(targetTab, newSession)
        }
        _activeTabFlow.value = targetTab
        enforceSessionLimit()
    }

    fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        var updatedTab: BrowserTab? = null
        val updatedList = _tabsFlow.value.map { tab ->
            if (tab.id == tabId) {
                transform(tab).also { updatedTab = it }
            } else {
                tab
            }
        }
        _tabsFlow.value = updatedList
        val finalTab = updatedTab
        if (_activeTabFlow.value.id == tabId && finalTab != null) {
            _activeTabFlow.value = finalTab
        }
    }

    fun recordBlockedDomain(tabId: String, domain: String) {
        val clean = domain.trim().lowercase()
        if (clean.isEmpty()) return
        updateTab(tabId) { tab ->
            val updatedDomains = if (clean in tab.blockedDomains) {
                tab.blockedDomains
            } else {
                (tab.blockedDomains + clean).takeLast(MAX_BLOCKED_DOMAINS)
            }
            tab.copy(
                trackerBlockedCount = tab.trackerBlockedCount + 1,
                blockedDomains = updatedDomains
            )
        }
    }

    fun hibernateBackgroundNormalTabs(keepCount: Int = 1): Int {
        val safeKeep = keepCount.coerceAtLeast(1)
        val activeId = _activeTabFlow.value.id
        val liveNormalIds = lruOrder.filter { id ->
            sessions.containsKey(id) &&
                _tabsFlow.value.firstOrNull { it.id == id }?.isPrivate == false
        }
        val toKeep = HashSet<String>()
        toKeep.add(activeId)
        for (id in liveNormalIds.asReversed()) {
            if (toKeep.size >= safeKeep) break
            toKeep.add(id)
        }
        var hibernated = 0
        for (id in liveNormalIds) {
            if (id !in toKeep) {
                if (hibernateTabInternal(id)) {
                    hibernated++
                }
            }
        }
        return hibernated
    }

    private fun enforceSessionLimit() {
        val limit = maxLiveSessions.coerceAtLeast(1)
        if (sessions.size <= limit) return
        val activeId = _activeTabFlow.value.id
        val candidates = lruOrder.filter { id ->
            id != activeId &&
                sessions.containsKey(id) &&
                _tabsFlow.value.firstOrNull { it.id == id }?.isPrivate == false
        }
        for (id in candidates) {
            if (sessions.size <= limit) break
            hibernateTabInternal(id)
        }
    }

    private fun hibernateTabInternal(tabId: String): Boolean {
        val removed = sessions.remove(tabId) ?: return false
        sessionCloser(removed)
        updateTab(tabId) { it.copy(isHibernated = true, isLoading = false, progress = 0) }
        return true
    }

    fun isPrivateHostWhitelisted(host: String?): Boolean {
        val clean = host?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return false
        return clean in privateWhitelistedHosts
    }

    fun setPrivateHostWhitelisted(host: String?, whitelisted: Boolean) {
        val clean = host?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return
        if (whitelisted) {
            privateWhitelistedHosts.add(clean)
        } else {
            privateWhitelistedHosts.remove(clean)
        }
    }

    fun getPrivateWhitelistedHosts(): Set<String> = privateWhitelistedHosts.toSet()

    fun closeTab(tabId: String) {
        val currentList = _tabsFlow.value
        val index = currentList.indexOfFirst { it.id == tabId }
        if (index < 0) return
        val hadPrivate = currentList.any { it.isPrivate }

        lruOrder.remove(tabId)
        sessions.remove(tabId)?.let(sessionCloser)
        val remaining = currentList.filterNot { it.id == tabId }

        if (hadPrivate && remaining.none { it.isPrivate }) {
            privateWhitelistedHosts.clear()
            onAllPrivateTabsClosed?.invoke()
        }

        if (remaining.isEmpty()) {
            val fallback = createTabInternal(UrlUtils.HOME_URL, isPrivate = false, isDesktop = false)
            _tabsFlow.value = listOf(fallback)
            _activeTabFlow.value = fallback
            return
        }

        _tabsFlow.value = remaining
        if (_activeTabFlow.value.id == tabId) {
            val nextIndex = index.coerceAtMost(remaining.lastIndex)
            selectTab(remaining[nextIndex].id)
        }
    }

    fun closeAllPrivateTabs() {
        val currentList = _tabsFlow.value
        val privateTabs = currentList.filter { it.isPrivate }
        val hadWhitelisted = privateWhitelistedHosts.isNotEmpty()
        privateWhitelistedHosts.clear()
        if (privateTabs.isEmpty()) {
            if (hadWhitelisted) onAllPrivateTabsClosed?.invoke()
            return
        }

        privateTabs.forEach { tab ->
            lruOrder.remove(tab.id)
            sessions.remove(tab.id)?.let(sessionCloser)
        }

        val remaining = currentList.filterNot { it.isPrivate }
        if (remaining.isEmpty()) {
            val fallback = createTabInternal(UrlUtils.HOME_URL, isPrivate = false, isDesktop = false)
            _tabsFlow.value = listOf(fallback)
            _activeTabFlow.value = fallback
            onAllPrivateTabsClosed?.invoke()
            return
        }

        _tabsFlow.value = remaining
        if (_activeTabFlow.value.isPrivate) {
            selectTab(remaining.last().id)
        }
        onAllPrivateTabsClosed?.invoke()
    }

    fun closeAll() {
        sessions.values.forEach(sessionCloser)
        sessions.clear()
        lruOrder.clear()
        privateWhitelistedHosts.clear()
        _tabsFlow.value = emptyList()
    }

    companion object {
        private const val MAX_BLOCKED_DOMAINS = 20
    }
}
