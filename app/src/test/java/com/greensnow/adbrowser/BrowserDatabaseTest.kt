package com.greensnow.adbrowser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.greensnow.adbrowser.data.BrowserDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserDatabaseTest {

    private lateinit var db: BrowserDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = BrowserDatabase(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `bookmarks can be added queried and removed without duplicates`() {
        assertFalse(db.isBookmarked("https://vnexpress.net"))

        db.addBookmark("VnExpress", "https://vnexpress.net")
        db.addBookmark("VnExpress Updated", "https://vnexpress.net")

        assertTrue(db.isBookmarked("https://vnexpress.net"))
        val all = db.getAllBookmarks()
        assertEquals(1, all.size)
        assertEquals("VnExpress Updated", all.first().title)

        db.removeBookmarkByUrl("https://vnexpress.net")
        assertFalse(db.isBookmarked("https://vnexpress.net"))
        assertTrue(db.getAllBookmarks().isEmpty())
    }

    @Test
    fun `private mode never records history`() {
        db.recordHistory("Secret Page", "https://secret.example.com", isPrivate = true)
        assertTrue(db.getHistory().isEmpty())
    }

    @Test
    fun `normal mode records history and ignores internal urls`() {
        db.recordHistory("Home", "about:home", isPrivate = false)
        db.recordHistory("uBlock", "moz-extension://id/dashboard.html", isPrivate = false)
        db.recordHistory("Startpage", "https://www.startpage.com/sp/search?query=test", isPrivate = false)
        db.recordHistory("GitHub", "https://github.com/GreenSnow2209/browser", isPrivate = false)

        val all = db.getHistory()
        assertEquals(2, all.size)

        val filtered = db.getHistory("github")
        assertEquals(1, filtered.size)
        assertEquals("GitHub", filtered.first().title)

        db.deleteHistoryItem(filtered.first().id)
        assertEquals(1, db.getHistory().size)

        db.clearHistory()
        assertTrue(db.getHistory().isEmpty())
    }

    @Test
    fun `updateLatestHistoryTitle updates non-private visit and ignores private mode`() {
        db.recordHistory("", "https://example.com/article", isPrivate = false)
        db.updateLatestHistoryTitle("https://example.com/article", "Real Article Title", isPrivate = true)
        assertEquals("https://example.com/article", db.getHistory().first().title)

        db.updateLatestHistoryTitle("https://example.com/article", "Real Article Title", isPrivate = false)
        assertEquals("Real Article Title", db.getHistory().first().title)
    }

    @Test
    fun `getFrequentSites ranks normal visits and excludes private and internal urls`() {
        repeat(3) {
            db.recordHistory("Example", "https://example.com", isPrivate = false)
        }
        db.recordHistory("VnExpress", "https://vnexpress.net", isPrivate = false)
        repeat(5) {
            db.recordHistory("Secret", "https://secret.example.com", isPrivate = true)
        }
        db.recordHistory("Home", "about:home", isPrivate = false)

        val frequent = db.getFrequentSites(6)
        assertEquals(2, frequent.size)
        assertEquals("https://example.com", frequent[0].url)
        assertEquals(3, frequent[0].visitCount)
        assertEquals("https://vnexpress.net", frequent[1].url)
        assertEquals(1, frequent[1].visitCount)
    }
}
