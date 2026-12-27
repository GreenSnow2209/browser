package com.greensnow.adbrowser.tabs

import com.greensnow.adbrowser.util.UrlUtils

data class BrowserTab(
    val id: String,
    val url: String = UrlUtils.HOME_URL,
    val title: String = "",
    val isPrivate: Boolean = false,
    val isDesktopMode: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val isSecure: Boolean = false
)
