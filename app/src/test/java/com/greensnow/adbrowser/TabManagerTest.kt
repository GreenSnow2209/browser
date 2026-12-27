package com.greensnow.adbrowser

import com.greensnow.adbrowser.tabs.TabManager
import com.greensnow.adbrowser.util.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabManagerTest {

    private class FakeSession(val isPrivate: Boolean, var isDesktop: Boolean) {
        var closed = false
    }

    private fun createManager(): Pair<TabManager<FakeSession>, MutableList<FakeSession>> {
        val created = mutableListOf<FakeSession>()
        val manager = TabManager(
            sessionFactory = { isPrivate, isDesktop ->
                FakeSession(isPrivate, isDesktop).also { created.add(it) }
            },
            sessionCloser = { session -> session.closed = true }
        )
        return manager to created
    }

    @Test
    fun `initial state starts with one normal home tab`() {
        val (manager, _) = createManager()
        assertEquals(1, manager.tabsFlow.value.size)
        val active = manager.activeTabFlow.value
        assertFalse(active.isPrivate)
        assertEquals(UrlUtils.HOME_URL, active.url)
    }

    @Test
    fun `opening private tab switches active tab and keeps normal tab`() {
        val (manager, _) = createManager()
        val normalId = manager.activeTabFlow.value.id

        val privateTab = manager.openTab(url = "https://www.startpage.com", isPrivate = true, isDesktop = false, select = true)
        assertTrue(privateTab.isPrivate)
        assertEquals(privateTab.id, manager.activeTabFlow.value.id)
        assertEquals(2, manager.tabsFlow.value.size)

        manager.selectTab(normalId)
        assertEquals(normalId, manager.activeTabFlow.value.id)
    }

    @Test
    fun `closing last tab creates fresh normal fallback tab and closes old session`() {
        val (manager, created) = createManager()
        val firstTab = manager.activeTabFlow.value
        val firstSession = created.first()

        manager.closeTab(firstTab.id)

        assertTrue(firstSession.closed)
        assertEquals(1, manager.tabsFlow.value.size)
        assertFalse(manager.activeTabFlow.value.isPrivate)
        assertEquals(UrlUtils.HOME_URL, manager.activeTabFlow.value.url)
        assertTrue(manager.activeTabFlow.value.id != firstTab.id)
    }

    @Test
    fun `closeAllPrivateTabs closes every private session and preserves normal tabs`() {
        val (manager, _) = createManager()
        val normalTab = manager.activeTabFlow.value
        val p1 = manager.openTab(url = "https://a.com", isPrivate = true, isDesktop = false, select = true)
        val p2 = manager.openTab(url = "https://b.com", isPrivate = true, isDesktop = false, select = true)
        val s1 = manager.getSession(p1.id)!!
        val s2 = manager.getSession(p2.id)!!

        manager.closeAllPrivateTabs()

        assertTrue(s1.closed)
        assertTrue(s2.closed)
        assertEquals(1, manager.tabsFlow.value.size)
        assertEquals(normalTab.id, manager.activeTabFlow.value.id)
    }

    @Test
    fun `closeAll closes every open session and clears tabs`() {
        val (manager, created) = createManager()
        manager.openTab(url = "https://example.com", isPrivate = true, isDesktop = false, select = true)
        manager.closeAll()

        assertTrue(created.all { it.closed })
        assertTrue(manager.tabsFlow.value.isEmpty())
    }
}
