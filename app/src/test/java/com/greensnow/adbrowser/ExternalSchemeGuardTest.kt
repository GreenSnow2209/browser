package com.greensnow.adbrowser

import com.greensnow.adbrowser.util.ExternalSchemeGuard
import com.greensnow.adbrowser.util.UriAction
import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalSchemeGuardTest {

    @Test
    fun `standard web and internal schemes stay in browser`() {
        assertEquals(UriAction.ALLOW_IN_BROWSER, ExternalSchemeGuard.classifyUri("https://example.com"))
        assertEquals(UriAction.ALLOW_IN_BROWSER, ExternalSchemeGuard.classifyUri("http://localhost:8080/test"))
        assertEquals(UriAction.ALLOW_IN_BROWSER, ExternalSchemeGuard.classifyUri("about:home"))
        assertEquals(UriAction.ALLOW_IN_BROWSER, ExternalSchemeGuard.classifyUri("about:blank"))
        assertEquals(UriAction.ALLOW_IN_BROWSER, ExternalSchemeGuard.classifyUri("moz-extension://123/dashboard.html"))
        assertEquals(UriAction.ALLOW_IN_BROWSER, ExternalSchemeGuard.classifyUri("blob:https://site.com/abc"))
        assertEquals(UriAction.ALLOW_IN_BROWSER, ExternalSchemeGuard.classifyUri("data:text/plain;base64,SGVsbG8="))
    }

    @Test
    fun `external app and store schemes require prompt`() {
        assertEquals(
            UriAction.PROMPT_EXTERNAL_APP,
            ExternalSchemeGuard.classifyUri("intent://scan/#Intent;scheme=zxing;end")
        )
        assertEquals(
            UriAction.PROMPT_EXTERNAL_APP,
            ExternalSchemeGuard.classifyUri("market://details?id=com.spam.app")
        )
        assertEquals(UriAction.PROMPT_EXTERNAL_APP, ExternalSchemeGuard.classifyUri("tel:0123456789"))
        assertEquals(UriAction.PROMPT_EXTERNAL_APP, ExternalSchemeGuard.classifyUri("mailto:user@example.com"))
        assertEquals(UriAction.PROMPT_EXTERNAL_APP, ExternalSchemeGuard.classifyUri("sms:+84901234567"))
    }

    @Test
    fun `empty or script schemes are blocked silently`() {
        assertEquals(UriAction.BLOCK_SILENT, ExternalSchemeGuard.classifyUri(null))
        assertEquals(UriAction.BLOCK_SILENT, ExternalSchemeGuard.classifyUri(""))
        assertEquals(UriAction.BLOCK_SILENT, ExternalSchemeGuard.classifyUri("   "))
        assertEquals(UriAction.BLOCK_SILENT, ExternalSchemeGuard.classifyUri("javascript:alert(1)"))
        assertEquals(UriAction.BLOCK_SILENT, ExternalSchemeGuard.classifyUri("vbscript:msgbox(1)"))
    }
}
