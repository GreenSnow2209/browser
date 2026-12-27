package com.greensnow.adbrowser.util

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process

object ProcessUtils {

    fun isMainProcess(context: Context): Boolean {
        if (Process.isIsolated()) {
            return false
        }
        val processName = currentProcessName(context)
        return isMainProcessName(
            packageName = context.packageName,
            processName = processName,
            isIsolated = false
        )
    }

    fun isMainProcessName(
        packageName: String,
        processName: String?,
        isIsolated: Boolean
    ): Boolean {
        if (isIsolated || processName.isNullOrBlank()) {
            return false
        }
        return processName == packageName
    }

    private fun currentProcessName(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val name = Application.getProcessName()
            if (!name.isNullOrBlank()) {
                return name
            }
        }
        val myPid = Process.myPid()
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return am?.runningAppProcesses?.firstOrNull { it.pid == myPid }?.processName
    }
}
