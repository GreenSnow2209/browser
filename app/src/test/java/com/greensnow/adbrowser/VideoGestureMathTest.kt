package com.greensnow.adbrowser

import com.greensnow.adbrowser.util.GestureSide
import com.greensnow.adbrowser.util.VideoGestureMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoGestureMathTest {

    @Test
    fun `gesture safe zone excludes bottom 18 percent seekbar area`() {
        assertTrue(VideoGestureMath.isInGestureSafeZone(y = 500f, height = 1000f))
        assertTrue(VideoGestureMath.isInGestureSafeZone(y = 820f, height = 1000f))
        assertFalse(VideoGestureMath.isInGestureSafeZone(y = 850f, height = 1000f))
        assertFalse(VideoGestureMath.isInGestureSafeZone(y = 100f, height = 0f))
    }

    @Test
    fun `classifySide splits horizontally at midpoint`() {
        assertEquals(GestureSide.LEFT, VideoGestureMath.classifySide(x = 200f, width = 1000f))
        assertEquals(GestureSide.RIGHT, VideoGestureMath.classifySide(x = 700f, width = 1000f))
    }

    @Test
    fun `computeBrightness increases on upward swipe and clamps bounds`() {
        val brighter = VideoGestureMath.computeBrightness(current = 0.5f, deltaY = -200f, viewHeight = 1000f)
        assertTrue(brighter > 0.5f)
        assertEquals(1.0f, VideoGestureMath.computeBrightness(current = 0.9f, deltaY = -800f, viewHeight = 1000f), 0.001f)
        assertEquals(0.05f, VideoGestureMath.computeBrightness(current = 0.1f, deltaY = 800f, viewHeight = 1000f), 0.001f)
    }

    @Test
    fun `computeVolume scales within zero to maxVolume`() {
        val louder = VideoGestureMath.computeVolume(current = 5, maxVolume = 15, deltaY = -300f, viewHeight = 1000f)
        assertTrue(louder > 5)
        assertEquals(15, VideoGestureMath.computeVolume(current = 14, maxVolume = 15, deltaY = -500f, viewHeight = 1000f))
        assertEquals(0, VideoGestureMath.computeVolume(current = 1, maxVolume = 15, deltaY = 500f, viewHeight = 1000f))
    }

    @Test
    fun `youtube domains defer double tap seek to native web player`() {
        assertTrue(VideoGestureMath.shouldDelegateDoubleTapToNativePlayer("https://www.youtube.com/watch?v=123"))
        assertTrue(VideoGestureMath.shouldDelegateDoubleTapToNativePlayer("https://m.youtube.com/watch?v=123"))
        assertTrue(VideoGestureMath.shouldDelegateDoubleTapToNativePlayer("https://youtu.be/abc"))
        assertFalse(VideoGestureMath.shouldDelegateDoubleTapToNativePlayer("https://phimmoi.example.com/xem-phim"))
        assertFalse(VideoGestureMath.shouldDelegateDoubleTapToNativePlayer(null))
    }

    @Test
    fun `clampPlaybackSpeed restricts range to 0_5 to 3_0`() {
        assertEquals(0.5f, VideoGestureMath.clampPlaybackSpeed(0.1f), 0.001f)
        assertEquals(1.5f, VideoGestureMath.clampPlaybackSpeed(1.5f), 0.001f)
        assertEquals(3.0f, VideoGestureMath.clampPlaybackSpeed(5.0f), 0.001f)
    }
}
