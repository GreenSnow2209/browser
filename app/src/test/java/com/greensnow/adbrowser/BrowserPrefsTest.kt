package com.greensnow.adbrowser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.greensnow.adbrowser.data.BrowserPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserPrefsTest {

    private lateinit var prefs: BrowserPrefs

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("adbrowser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefs = BrowserPrefs(context)
    }

    @Test
    fun `fresh prefs enable all adblock protections by default`() {
        assertTrue(prefs.adGuardDnsEnabled)
        assertTrue(prefs.popupBlockStrict)
        assertTrue(prefs.antiNagUnlockEnabled)
        assertTrue(prefs.cleanShareUrls)
    }

    @Test
    fun `whitelist normalizes hosts and persists add and remove`() {
        assertFalse(prefs.isHostWhitelisted("example.com"))

        prefs.setHostWhitelisted("Example.COM", true)
        assertTrue(prefs.isHostWhitelisted("example.com"))
        assertEquals(setOf("example.com"), prefs.getWhitelistedHosts())

        prefs.setHostWhitelisted("EXAMPLE.com", false)
        assertFalse(prefs.isHostWhitelisted("example.com"))
        assertTrue(prefs.getWhitelistedHosts().isEmpty())
    }
}
