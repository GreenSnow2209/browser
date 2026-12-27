package com.greensnow.adbrowser

import android.app.Application
import com.greensnow.adbrowser.engine.GeckoEngine
import com.greensnow.adbrowser.util.ProcessUtils

class BrowserApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (ProcessUtils.isMainProcess(this)) {
            GeckoEngine.init(this)
        }
    }
}
