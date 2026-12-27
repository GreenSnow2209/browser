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

    @Test
    fun `opening tabs beyond maxLiveSessions hibernates older normal tabs and wakes on selectTab`() {
        val created = mutableListOf<FakeSession>()
        val recreatedIds = mutableListOf<String>()
        val manager = TabManager(
            sessionFactory = { isPrivate, isDesktop ->
                FakeSession(isPrivate, isDesktop).also { created.add(it) }
            },
            sessionCloser = { it.closed = true },
            maxLiveSessions = 3,
            onSessionRecreated = { tab, _ -> recreatedIds.add(tab.id) }
        )
        val firstTab = manager.activeTabFlow.value
        val firstSession = manager.getSession(firstTab.id)!!

        val pTab = manager.openTab("https://private.example", isPrivate = true, isDesktop = false, select = true)
        manager.openTab("https://one.example", isPrivate = false, isDesktop = false, select = true)
        manager.openTab("https://two.example", isPrivate = false, isDesktop = false, select = true)
        manager.openTab("https://three.example", isPrivate = false, isDesktop = false, select = true)

        assertTrue(firstSession.closed)
        assertEquals(null, manager.getSession(firstTab.id))
        assertTrue(manager.tabsFlow.value.first { it.id == firstTab.id }.isHibernated)
        assertFalse(manager.getSession(pTab.id)!!.closed)

        manager.selectTab(firstTab.id)
        val woken = manager.activeTabFlow.value
        assertFalse(woken.isHibernated)
        assertTrue(manager.getSession(firstTab.id) != null)
        assertTrue(firstTab.id in recreatedIds)
    }

    @Test
    fun `hibernateBackgroundNormalTabs keeps active tab live and hibernates background normal tabs`() {
        val (manager, _) = createManager()
        val first = manager.activeTabFlow.value
        val second = manager.openTab("https://two.example", isPrivate = false, isDesktop = false, select = true)

        val hibernatedCount = manager.hibernateBackgroundNormalTabs(keepCount = 1)
        assertEquals(1, hibernatedCount)
        assertTrue(manager.tabsFlow.value.first { it.id == first.id }.isHibernated)
        assertFalse(manager.tabsFlow.value.first { it.id == second.id }.isHibernated)
    }

    @Test
    fun `recordBlockedDomain deduplicates and private whitelist clears when private tabs close`() {
        val (manager, _) = createManager()
        val p1 = manager.openTab("https://video.example", isPrivate = true, isDesktop = false, select = true)
        manager.recordBlockedDomain(p1.id, "ads.example.com")
        manager.recordBlockedDomain(p1.id, "ads.example.com")
        manager.recordBlockedDomain(p1.id, "tracker.example.com")

        val tab = manager.activeTabFlow.value
        assertEquals(listOf("ads.example.com", "tracker.example.com"), tab.blockedDomains)
        assertEquals(3, tab.trackerBlockedCount)

        manager.setPrivateHostWhitelisted("Video.Example", true)
        assertTrue(manager.isPrivateHostWhitelisted("video.example"))

        manager.closeAllPrivateTabs()
        assertFalse(manager.isPrivateHostWhitelisted("video.example"))
        assertTrue(manager.getPrivateWhitelistedHosts().isEmpty())
    }

    @Test
    fun `closing last private tab via closeTab invokes onAllPrivateTabsClosed callback`() {
        var clearedCount = 0
        val manager = TabManager(
            sessionFactory = { isPrivate, isDesktop -> FakeSession(isPrivate, isDesktop) },
            sessionCloser = { it.closed = true },
            onAllPrivateTabsClosed = { clearedCount++ }
        )
        val p1 = manager.openTab("https://a.example", isPrivate = true, isDesktop = false, select = true)
        val p2 = manager.openTab("https://b.example", isPrivate = true, isDesktop = false, select = true)

        manager.closeTab(p1.id)
        assertEquals(0, clearedCount)

        manager.closeTab(p2.id)
        assertEquals(1, clearedCount)
    }

    @Test
    fun `openTabWithSession registers caller-provided session without calling sessionFactory`() {
        val (manager, created) = createManager()
        val initialCreatedCount = created.size
        val prebuilt = FakeSession(isPrivate = false, isDesktop = true)

        val tab = manager.openTabWithSession(
            url = "https://popup.example",
            isPrivate = false,
            isDesktop = true,
            session = prebuilt,
            select = false
        )

        assertEquals(initialCreatedCount, created.size)
        assertEquals(prebuilt, manager.getSession(tab.id))
        assertTrue(manager.activeTabFlow.value.id != tab.id)

        manager.selectTab(tab.id)
        assertEquals(tab.id, manager.activeTabFlow.value.id)
    }
}
