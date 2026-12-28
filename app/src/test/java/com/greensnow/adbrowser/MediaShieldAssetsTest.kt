package com.greensnow.adbrowser

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaShieldAssetsTest {

    @Test
    fun contentScriptIncludesThumbnailRescueVideoTrapDisarmAndWindowStub() {
        val assets = RuntimeEnvironment.getApplication().assets
        val contentJs = assets.open("media_shield/content.js").bufferedReader().use { it.readText() }

        assertTrue(
            "Expected blocked window stub helper to prevent null.focus() freeze",
            contentJs.contains("createBlockedWindowStub")
        )
        assertTrue(
            "Expected lazy thumbnail attribute rescue list",
            contentJs.contains("LAZY_ATTRS") && contentJs.contains("data-original") && contentJs.contains("data-src")
        )
        assertTrue(
            "Expected IntersectionObserver fallback for comic thumbnails",
            contentJs.contains("IntersectionObserver")
        )
        assertTrue(
            "Expected click-trap overlay disarming over <video> elements",
            contentJs.contains("disarmVideoClickTraps")
        )
        assertTrue(
            "Expected multi-video emptied/loadedmetadata listeners",
            contentJs.contains("emptied") && contentJs.contains("loadedmetadata")
        )
        assertTrue(
            "Expected blocked window stub when origOpen returns null",
            contentJs.contains("if (!opened && policy.popupBlockStrict")
        )
        assertTrue(
            "Expected image-grid safety guard inside runAntiNagUnlock",
            contentJs.contains("querySelectorAll('img').length >= 3")
        )
        assertTrue(
            "Expected passive scroll listener for offscreen video traps and lazy thumbnails",
            contentJs.contains("addEventListener('scroll', scheduleDomEnhance")
        )
    }
}
