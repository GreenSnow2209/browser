package com.greensnow.adbrowser.util

import com.greensnow.adbrowser.model.SearchEngine
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object UrlUtils {
    const val HOME_URL = "about:home"

    private val SCHEME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
    private val SPECIAL_SCHEME_REGEX = Regex("^(about|moz-extension|data|blob):.*", RegexOption.IGNORE_CASE)
    private val IPV4_HOST_REGEX = Regex("^(\\d{1,3}\\.){3}\\d{1,3}(:\\d{1,5})?([/?#].*)?$")
    private val LOCALHOST_REGEX = Regex("^localhost(:\\d{1,5})?([/?#].*)?$", RegexOption.IGNORE_CASE)
    private val DOMAIN_REGEX = Regex("^[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}(:\\d{1,5})?([/?#].*)?$")

    fun isInternalHome(url: String?): Boolean {
        return url.isNullOrBlank() || url.equals(HOME_URL, ignoreCase = true)
    }

    fun isProbablyUrl(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) {
            return false
        }
        if (SCHEME_REGEX.matches(trimmed) || SPECIAL_SCHEME_REGEX.matches(trimmed)) {
            return true
        }
        return LOCALHOST_REGEX.matches(trimmed) ||
            IPV4_HOST_REGEX.matches(trimmed) ||
            DOMAIN_REGEX.matches(trimmed)
    }

    fun resolveInput(rawInput: String, engine: SearchEngine): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return HOME_URL
        }
        if (SCHEME_REGEX.matches(trimmed) || SPECIAL_SCHEME_REGEX.matches(trimmed)) {
            return trimmed
        }
        if (isProbablyUrl(trimmed)) {
            return "https://$trimmed"
        }
        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
        return engine.searchUrlTemplate.replace("%s", encoded)
    }

    fun extractDisplayHost(url: String): String {
        if (isInternalHome(url)) return "Trang chủ"
        if (url.startsWith("moz-extension://", ignoreCase = true)) return "uBlock Origin"
        return try {
            val host = URI(url).host
            if (host.isNullOrBlank()) url else host.removePrefix("www.")
        } catch (_: Exception) {
            url
        }
    }
}
