package com.greensnow.adbrowser.data

import android.content.Context
import android.content.SharedPreferences
import com.greensnow.adbrowser.model.SearchEngine

class BrowserPrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var defaultSearchEngine: SearchEngine
        get() = SearchEngine.fromId(prefs.getString(KEY_SEARCH_ENGINE, SearchEngine.STARTPAGE.id))
        set(value) {
            prefs.edit().putString(KEY_SEARCH_ENGINE, value.id).apply()
        }

    var httpsOnly: Boolean
        get() = prefs.getBoolean(KEY_HTTPS_ONLY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HTTPS_ONLY, value).apply()
        }

    var defaultDesktopMode: Boolean
        get() = prefs.getBoolean(KEY_DESKTOP_DEFAULT, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DESKTOP_DEFAULT, value).apply()
        }

    var adGuardDnsEnabled: Boolean
        get() = prefs.getBoolean(KEY_ADGUARD_DNS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ADGUARD_DNS, value).apply()
        }

    var popupBlockStrict: Boolean
        get() = prefs.getBoolean(KEY_POPUP_BLOCK_STRICT, true)
        set(value) {
            prefs.edit().putBoolean(KEY_POPUP_BLOCK_STRICT, value).apply()
        }

    var antiNagUnlockEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANTI_NAG_UNLOCK, true)
        set(value) {
            prefs.edit().putBoolean(KEY_ANTI_NAG_UNLOCK, value).apply()
        }

    var cleanShareUrls: Boolean
        get() = prefs.getBoolean(KEY_CLEAN_SHARE_URLS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_CLEAN_SHARE_URLS, value).apply()
        }

    fun getWhitelistedHosts(): Set<String> {
        val raw = prefs.getStringSet(KEY_WHITELISTED_HOSTS, emptySet()) ?: emptySet()
        return raw.toSet()
    }

    fun isHostWhitelisted(host: String?): Boolean {
        val normalized = normalizeHost(host) ?: return false
        return normalized in getWhitelistedHosts()
    }

    fun setHostWhitelisted(host: String?, whitelisted: Boolean) {
        val normalized = normalizeHost(host) ?: return
        val updated = HashSet(getWhitelistedHosts())
        if (whitelisted) {
            updated.add(normalized)
        } else {
            updated.remove(normalized)
        }
        prefs.edit().putStringSet(KEY_WHITELISTED_HOSTS, updated).apply()
    }

    private fun normalizeHost(host: String?): String? {
        return host?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    }

    companion object {
        private const val PREFS_NAME = "adbrowser_prefs"
        private const val KEY_SEARCH_ENGINE = "default_search_engine"
        private const val KEY_HTTPS_ONLY = "https_only"
        private const val KEY_DESKTOP_DEFAULT = "desktop_default"
        private const val KEY_ADGUARD_DNS = "adguard_dns_enabled"
        private const val KEY_POPUP_BLOCK_STRICT = "popup_block_strict"
        private const val KEY_ANTI_NAG_UNLOCK = "anti_nag_unlock_enabled"
        private const val KEY_CLEAN_SHARE_URLS = "clean_share_urls"
        private const val KEY_WHITELISTED_HOSTS = "whitelisted_hosts"
    }
}
