package com.greensnow.adbrowser

import android.app.Application
import com.greensnow.adbrowser.engine.GeckoEngine

class BrowserApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        GeckoEngine.init(this)
    }
}
