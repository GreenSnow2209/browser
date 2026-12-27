package com.greensnow.adbrowser.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import com.greensnow.adbrowser.R
import com.greensnow.adbrowser.data.BrowserDatabase
import com.greensnow.adbrowser.data.BrowserPrefs
import com.greensnow.adbrowser.databinding.ActivitySettingsBinding
import com.greensnow.adbrowser.engine.GeckoEngine
import com.greensnow.adbrowser.model.SearchEngine
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: BrowserPrefs
    private lateinit var db: BrowserDatabase

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = BrowserPrefs(this)
        db = BrowserDatabase(this)

        binding.topAppBar.setNavigationOnClickListener { finish() }

        when (prefs.defaultSearchEngine) {
            SearchEngine.STARTPAGE -> binding.rbStartpage.isChecked = true
            SearchEngine.DUCKDUCKGO -> binding.rbDuckDuckGo.isChecked = true
            SearchEngine.BRAVE -> binding.rbBrave.isChecked = true
            SearchEngine.GOOGLE -> binding.rbGoogle.isChecked = true
        }

        binding.rgSearchEngine.setOnCheckedChangeListener { _, checkedId ->
            prefs.defaultSearchEngine = when (checkedId) {
                R.id.rbDuckDuckGo -> SearchEngine.DUCKDUCKGO
                R.id.rbBrave -> SearchEngine.BRAVE
                R.id.rbGoogle -> SearchEngine.GOOGLE
                else -> SearchEngine.STARTPAGE
            }
        }

        binding.switchAdGuardDns.isChecked = prefs.adGuardDnsEnabled
        binding.switchAdGuardDns.setOnCheckedChangeListener { _, checked ->
            prefs.adGuardDnsEnabled = checked
            GeckoEngine.updateAdGuardDns(checked)
        }

        binding.switchPopupStrict.isChecked = prefs.popupBlockStrict
        binding.switchPopupStrict.setOnCheckedChangeListener { _, checked ->
            prefs.popupBlockStrict = checked
            syncPolicy()
        }

        binding.switchAntiNag.isChecked = prefs.antiNagUnlockEnabled
        binding.switchAntiNag.setOnCheckedChangeListener { _, checked ->
            prefs.antiNagUnlockEnabled = checked
            syncPolicy()
        }

        binding.switchCleanShare.isChecked = prefs.cleanShareUrls
        binding.switchCleanShare.setOnCheckedChangeListener { _, checked ->
            prefs.cleanShareUrls = checked
        }

        binding.switchHttpsOnly.isChecked = prefs.httpsOnly
        binding.switchHttpsOnly.setOnCheckedChangeListener { _, checked ->
            prefs.httpsOnly = checked
            GeckoEngine.updateHttpsOnly(checked)
        }

        binding.switchDesktopDefault.isChecked = prefs.defaultDesktopMode
        binding.switchDesktopDefault.setOnCheckedChangeListener { _, checked ->
            prefs.defaultDesktopMode = checked
        }

        binding.btnOpenUBlockSettings.setOnClickListener {
            val url = GeckoEngine.uBlockDashboardUrl.value ?: return@setOnClickListener
            setResult(RESULT_OK, Intent().putExtra(BookmarksActivity.EXTRA_SELECTED_URL, url))
            finish()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                GeckoEngine.uBlockDashboardUrl.collect { uBlockUrl ->
                    binding.btnOpenUBlockSettings.isEnabled = !uBlockUrl.isNullOrBlank()
                }
            }
        }

        binding.btnClearHistory.setOnClickListener {
            lifecycleScope.launch {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    db.clearHistory()
                }
                Snackbar.make(binding.root, R.string.history_cleared, Snackbar.LENGTH_SHORT).show()
            }
        }

        binding.btnClearCookies.setOnClickListener {
            GeckoEngine.clearBrowsingData()
            Snackbar.make(binding.root, R.string.settings_cookies_cleared, Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun syncPolicy() {
        GeckoEngine.syncMediaShieldPolicy(
            pausedHosts = prefs.getWhitelistedHosts(),
            antiNagUnlock = prefs.antiNagUnlockEnabled,
            popupBlockStrict = prefs.popupBlockStrict
        )
    }

    override fun onDestroy() {
        db.close()
        super.onDestroy()
    }
}
