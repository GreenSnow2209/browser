package com.greensnow.adbrowser

import android.view.LayoutInflater
import androidx.fragment.app.FragmentActivity
import com.greensnow.adbrowser.data.BrowserDatabase
import com.greensnow.adbrowser.data.BrowserPrefs
import com.greensnow.adbrowser.databinding.ActivityMainBinding
import com.greensnow.adbrowser.databinding.BottomSheetShieldBinding
import com.greensnow.adbrowser.databinding.BottomSheetTabsBinding
import com.greensnow.adbrowser.ui.BookmarksActivity
import com.greensnow.adbrowser.ui.HistoryActivity
import com.greensnow.adbrowser.ui.SettingsActivity
import com.greensnow.adbrowser.ui.ShieldBottomSheet
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiSmokeTest {

    @Test
    fun activitiesInflateAndStartWithoutCrashing() {
        val settings = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        assertNotNull(settings)

        val bookmarks = Robolectric.buildActivity(BookmarksActivity::class.java).setup().get()
        assertNotNull(bookmarks)

        val history = Robolectric.buildActivity(HistoryActivity::class.java).setup().get()
        assertNotNull(history)
    }

    @Test
    fun mainLayoutAndBottomSheetLayoutsInflateWithTheme() {
        val context = RuntimeEnvironment.getApplication()
        context.setTheme(R.style.Theme_AdBlockBrowser)
        val inflater = LayoutInflater.from(context)

        val mainBinding = ActivityMainBinding.inflate(inflater)
        assertNotNull(mainBinding.geckoView)
        assertNotNull(mainBinding.homeView.chipGroupFrequent)
        assertNotNull(mainBinding.homeView.cardHomeSearch)
        assertNotNull(mainBinding.videoOverlay.btnUnlockTouch)
        assertNotNull(mainBinding.videoOverlay.btnToggleVideoBar)
        assertNotNull(mainBinding.videoOverlay.btnVideoExitFullscreen)
        assertNotNull(mainBinding.bottomBar)
        val frequentChip = com.google.android.material.chip.Chip(context).apply {
            text = "example.com"
            isCheckable = false
        }
        mainBinding.homeView.chipGroupFrequent.addView(frequentChip)

        val shieldBinding = BottomSheetShieldBinding.inflate(inflater)
        assertNotNull(shieldBinding.switchSiteShieldPause)
        assertNotNull(shieldBinding.tvShieldHost)

        val tabsBinding = BottomSheetTabsBinding.inflate(inflater)
        assertNotNull(tabsBinding.rvTabs)
    }

    @Test
    fun shieldBottomSheetRendersArgumentsSafely() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        activity.setTheme(R.style.Theme_AdBlockBrowser)
        val sheet = ShieldBottomSheet.newInstance(
            isPrivate = true,
            isDesktopMode = false,
            isSitePaused = true,
            host = "example.com",
            blockedCount = 12,
            trackerBlockedCount = 4,
            blockedDomains = listOf("ads.example.com", "tracker.example.com")
        )
        sheet.show(activity.supportFragmentManager, "shield")
        activity.supportFragmentManager.executePendingTransactions()
        assertTrue(sheet.isAdded)
        val tvHost = sheet.dialog?.findViewById<android.widget.TextView>(R.id.tvShieldHost)
        assertNotNull(tvHost)
        assertTrue(tvHost?.visibility == android.view.View.VISIBLE)
        assertTrue(tvHost?.text?.contains("example.com") == true)
    }

    @Test
    fun prefsAndDatabaseWorkInAppContext() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = BrowserPrefs(context)
        assertTrue(prefs.adGuardDnsEnabled)
        val db = BrowserDatabase(context)
        db.recordHistory("Example", "https://example.com", isPrivate = false)
        assertTrue(db.getFrequentSites(6).isNotEmpty())
        db.close()
    }
}
