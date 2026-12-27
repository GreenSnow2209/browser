package com.greensnow.adbrowser

import com.greensnow.adbrowser.util.ProcessUtils
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProcessUtilsTest {

    @Test
    fun mainProcessNameReturnsTrueWhenNotIsolated() {
        assertTrue(
            ProcessUtils.isMainProcessName(
                packageName = "com.greensnow.adbrowser",
                processName = "com.greensnow.adbrowser",
                isIsolated = false
            )
        )
    }

    @Test
    fun childProcessNamesReturnFalse() {
        assertFalse(
            ProcessUtils.isMainProcessName(
                packageName = "com.greensnow.adbrowser",
                processName = "com.greensnow.adbrowser:gpu_disable_art_image_",
                isIsolated = false
            )
        )
        assertFalse(
            ProcessUtils.isMainProcessName(
                packageName = "com.greensnow.adbrowser",
                processName = "com.greensnow.adbrowser:sandboxed_tab_disable_art_image_0",
                isIsolated = false
            )
        )
        assertFalse(
            ProcessUtils.isMainProcessName(
                packageName = "com.greensnow.adbrowser",
                processName = "com.greensnow.adbrowser:crashhelper_disable_art_image_",
                isIsolated = false
            )
        )
    }

    @Test
    fun isolatedProcessAlwaysReturnsFalse() {
        assertFalse(
            ProcessUtils.isMainProcessName(
                packageName = "com.greensnow.adbrowser",
                processName = "com.greensnow.adbrowser",
                isIsolated = true
            )
        )
    }

    @Test
    fun nullNonIsolatedProcessNameFallsBackToFalse() {
        assertFalse(
            ProcessUtils.isMainProcessName(
                packageName = "com.greensnow.adbrowser",
                processName = null,
                isIsolated = false
            )
        )
    }
}
