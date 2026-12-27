package com.greensnow.adbrowser.util

enum class UriAction {
    ALLOW_IN_BROWSER,
    PROMPT_EXTERNAL_APP,
    BLOCK_SILENT
}

object ExternalSchemeGuard {
    private val IN_BROWSER_SCHEMES = setOf("http", "https", "about", "moz-extension", "blob", "data")
    private val BLOCKED_SCHEMES = setOf("javascript", "vbscript", "file")

    fun classifyUri(uriString: String?): UriAction {
        val trimmed = uriString?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return UriAction.BLOCK_SILENT
        }
        val colonIndex = trimmed.indexOf(':')
        if (colonIndex <= 0) {
            return UriAction.BLOCK_SILENT
        }
        val scheme = trimmed.substring(0, colonIndex).lowercase()
        return when {
            scheme in IN_BROWSER_SCHEMES -> UriAction.ALLOW_IN_BROWSER
            scheme in BLOCKED_SCHEMES -> UriAction.BLOCK_SILENT
            else -> UriAction.PROMPT_EXTERNAL_APP
        }
    }
}
