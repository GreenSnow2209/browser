package com.greensnow.adbrowser.util

import java.net.URI
import kotlin.math.roundToInt

enum class GestureSide {
    LEFT,
    RIGHT
}

object VideoGestureMath {
    const val MIN_BRIGHTNESS = 0.05f
    const val MAX_BRIGHTNESS = 1.0f
    const val MIN_SPEED = 0.5f
    const val MAX_SPEED = 3.0f
    private const val SAFE_TOP_RATIO = 0.82f

    private val NATIVE_DOUBLE_TAP_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be"
    )

    fun isInGestureSafeZone(y: Float, height: Float): Boolean {
        if (height <= 0f || y < 0f) return false
        return y <= height * SAFE_TOP_RATIO
    }

    fun classifySide(x: Float, width: Float): GestureSide {
        return if (x < width / 2f) GestureSide.LEFT else GestureSide.RIGHT
    }

    fun computeBrightness(current: Float, deltaY: Float, viewHeight: Float): Float {
        if (viewHeight <= 0f) return current.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
        val normalizedCurrent = if (current < 0f) 0.5f else current
        val deltaRatio = (-deltaY) / (viewHeight * 0.7f)
        return (normalizedCurrent + deltaRatio).coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
    }

    fun computeVolume(current: Int, maxVolume: Int, deltaY: Float, viewHeight: Float): Int {
        if (maxVolume <= 0 || viewHeight <= 0f) return current.coerceAtLeast(0)
        val deltaSteps = ((-deltaY) / (viewHeight * 0.7f)) * maxVolume
        return (current + deltaSteps.roundToInt()).coerceIn(0, maxVolume)
    }

    fun shouldDelegateDoubleTapToNativePlayer(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val host = try {
            URI(raw).host?.lowercase().orEmpty()
        } catch (_: Exception) {
            ""
        }
        return host in NATIVE_DOUBLE_TAP_HOSTS
    }

    fun clampPlaybackSpeed(speed: Float): Float {
        return speed.coerceIn(MIN_SPEED, MAX_SPEED)
    }
}
