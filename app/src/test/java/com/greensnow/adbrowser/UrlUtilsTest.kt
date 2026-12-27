package com.greensnow.adbrowser

import com.greensnow.adbrowser.model.SearchEngine
import com.greensnow.adbrowser.util.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {

    @Test
    fun `blank input resolves to internal home url`() {
        assertEquals(UrlUtils.HOME_URL, UrlUtils.resolveInput("   ", SearchEngine.STARTPAGE))
        assertEquals(UrlUtils.HOME_URL, UrlUtils.resolveInput("", SearchEngine.DUCKDUCKGO))
    }

    @Test
    fun `vietnamese search query encodes with selected engine`() {
        val result = UrlUtils.resolveInput("cách chặn quảng cáo", SearchEngine.STARTPAGE)
        assertEquals(
            "https://www.startpage.com/sp/search?query=c%C3%A1ch+ch%E1%BA%B7n+qu%E1%BA%A3ng+c%C3%A1o",
            result
        )
    }

    @Test
    fun `bare domain prepends https`() {
        assertEquals("https://vnexpress.net", UrlUtils.resolveInput("vnexpress.net", SearchEngine.STARTPAGE))
        assertEquals("https://example.com/path?a=1", UrlUtils.resolveInput("example.com/path?a=1", SearchEngine.STARTPAGE))
        assertEquals("https://example.com?q=1", UrlUtils.resolveInput("example.com?q=1", SearchEngine.STARTPAGE))
        assertEquals("https://example.com#top", UrlUtils.resolveInput("example.com#top", SearchEngine.STARTPAGE))
    }

    @Test
    fun `explicit schemes are preserved verbatim`() {
        assertEquals(
            "http://192.168.1.1:8080/login",
            UrlUtils.resolveInput("http://192.168.1.1:8080/login", SearchEngine.STARTPAGE)
        )
        assertEquals(
            "moz-extension://abc-123/dashboard.html",
            UrlUtils.resolveInput("moz-extension://abc-123/dashboard.html", SearchEngine.STARTPAGE)
        )
        assertEquals(
            "about:home",
            UrlUtils.resolveInput("about:home", SearchEngine.STARTPAGE)
        )
    }

    @Test
    fun `localhost and ipv4 without scheme prepend https`() {
        assertEquals("https://localhost:3000", UrlUtils.resolveInput("localhost:3000", SearchEngine.STARTPAGE))
        assertEquals("https://192.168.1.1/admin", UrlUtils.resolveInput("192.168.1.1/admin", SearchEngine.STARTPAGE))
    }

    @Test
    fun `switching search engines formats expected url`() {
        assertEquals(
            "https://duckduckgo.com/?q=privacy+test",
            UrlUtils.resolveInput("privacy test", SearchEngine.DUCKDUCKGO)
        )
        assertEquals(
            "https://search.brave.com/search?q=privacy+test",
            UrlUtils.resolveInput("privacy test", SearchEngine.BRAVE)
        )
        assertEquals(
            "https://www.google.com/search?q=privacy+test",
            UrlUtils.resolveInput("privacy test", SearchEngine.GOOGLE)
        )
    }

    @Test
    fun `isProbablyUrl distinguishes queries from domains`() {
        assertTrue(UrlUtils.isProbablyUrl("github.com"))
        assertTrue(UrlUtils.isProbablyUrl("https://google.com"))
        assertFalse(UrlUtils.isProbablyUrl("2.5 kg"))
        assertFalse(UrlUtils.isProbablyUrl("what is adblock"))
    }

    @Test
    fun `extractDisplayHost strips www and handles internal pages`() {
        assertEquals("startpage.com", UrlUtils.extractDisplayHost("https://www.startpage.com/sp/search?q=1"))
        assertEquals("Trang chủ", UrlUtils.extractDisplayHost(UrlUtils.HOME_URL))
        assertEquals("uBlock Origin", UrlUtils.extractDisplayHost("moz-extension://xyz/dashboard.html"))
    }

    @Test
    fun `cleanTrackingParams strips trackers and preserves meaningful query and fragment`() {
        assertEquals(
            "https://example.com/watch?v=abc123#t=10s",
            UrlUtils.cleanTrackingParams("https://example.com/watch?v=abc123&utm_source=fb&fbclid=xyz#t=10s")
        )
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ",
            UrlUtils.cleanTrackingParams("https://youtu.be/dQw4w9WgXcQ?si=track123")
        )
        assertEquals(
            "https://news.example.com/post?id=42",
            UrlUtils.cleanTrackingParams("https://news.example.com/post?gclid=1&id=42&igsh=abc")
        )
        assertEquals(
            "https://www.google.com/search?q=c%C3%A1ch%20ch%E1%BA%B7n#sec%201",
            UrlUtils.cleanTrackingParams("https://www.google.com/search?q=c%C3%A1ch%20ch%E1%BA%B7n&utm_source=fb#sec%201")
        )
    }

    @Test
    fun `extractNormalizedHost lowercases host and ignores ports or blanks`() {
        assertEquals("www.vnexpress.net", UrlUtils.extractNormalizedHost("https://WWW.VnExpress.net:443/tin-tuc"))
        assertEquals("", UrlUtils.extractNormalizedHost(null))
        assertEquals("", UrlUtils.extractNormalizedHost("about:home"))
    }
}
