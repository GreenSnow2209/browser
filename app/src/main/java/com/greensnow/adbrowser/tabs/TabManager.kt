package com.greensnow.adbrowser.tabs

import com.greensnow.adbrowser.util.UrlUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class TabManager<S>(
    private val sessionFactory: (isPrivate: Boolean, isDesktop: Boolean) -> S,
    private val sessionCloser: (S) -> Unit
) {
    private val sessions = LinkedHashMap<String, S>()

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
        return BrowserTab(
            id = id,
            url = url,
            isPrivate = isPrivate,
            isDesktopMode = isDesktop
        )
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
        return newTab
    }

    fun selectTab(tabId: String) {
        val found = _tabsFlow.value.firstOrNull { it.id == tabId } ?: return
        _activeTabFlow.value = found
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

    fun closeTab(tabId: String) {
        val currentList = _tabsFlow.value
        val index = currentList.indexOfFirst { it.id == tabId }
        if (index < 0) return

        sessions.remove(tabId)?.let(sessionCloser)
        val remaining = currentList.filterNot { it.id == tabId }

        if (remaining.isEmpty()) {
            val fallback = createTabInternal(UrlUtils.HOME_URL, isPrivate = false, isDesktop = false)
            _tabsFlow.value = listOf(fallback)
            _activeTabFlow.value = fallback
            return
        }

        _tabsFlow.value = remaining
        if (_activeTabFlow.value.id == tabId) {
            val nextIndex = index.coerceAtMost(remaining.lastIndex)
            _activeTabFlow.value = remaining[nextIndex]
        }
    }

    fun closeAllPrivateTabs() {
        val currentList = _tabsFlow.value
        val privateTabs = currentList.filter { it.isPrivate }
        if (privateTabs.isEmpty()) return

        privateTabs.forEach { tab ->
            sessions.remove(tab.id)?.let(sessionCloser)
        }

        val remaining = currentList.filterNot { it.isPrivate }
        if (remaining.isEmpty()) {
            val fallback = createTabInternal(UrlUtils.HOME_URL, isPrivate = false, isDesktop = false)
            _tabsFlow.value = listOf(fallback)
            _activeTabFlow.value = fallback
            return
        }

        _tabsFlow.value = remaining
        if (_activeTabFlow.value.isPrivate) {
            _activeTabFlow.value = remaining.last()
        }
    }

    fun closeAll() {
        sessions.values.forEach(sessionCloser)
        sessions.clear()
        _tabsFlow.value = emptyList()
    }
}
