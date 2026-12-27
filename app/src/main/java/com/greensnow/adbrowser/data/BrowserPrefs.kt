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

    companion object {
        private const val PREFS_NAME = "adbrowser_prefs"
        private const val KEY_SEARCH_ENGINE = "default_search_engine"
        private const val KEY_HTTPS_ONLY = "https_only"
        private const val KEY_DESKTOP_DEFAULT = "desktop_default"
    }
}
