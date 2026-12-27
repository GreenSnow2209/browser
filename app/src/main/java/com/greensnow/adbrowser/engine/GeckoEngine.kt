package com.greensnow.adbrowser.engine

import android.content.Context
import android.util.Log
import com.greensnow.adbrowser.data.BrowserPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

object GeckoEngine {
    private const val TAG = "GeckoEngine"
    private const val UBLOCK_ID = "uBlock0@raymondhill.net"
    private const val UBLOCK_ASSET_URI = "resource://android/assets/ublock/"

    @Volatile
    private var runtime: GeckoRuntime? = null

    private val _uBlockReady = MutableStateFlow(false)
    val uBlockReady: StateFlow<Boolean> = _uBlockReady.asStateFlow()

    private val _uBlockDashboardUrl = MutableStateFlow<String?>(null)
    val uBlockDashboardUrl: StateFlow<String?> = _uBlockDashboardUrl.asStateFlow()

    private val _uBlockVersion = MutableStateFlow<String?>(null)
    val uBlockVersion: StateFlow<String?> = _uBlockVersion.asStateFlow()

    fun init(context: Context): GeckoRuntime {
        runtime?.let { return it }
        synchronized(this) {
            runtime?.let { return it }
            val appContext = context.applicationContext
            val prefs = BrowserPrefs(appContext)

            val contentBlockingSettings = ContentBlocking.Settings.Builder()
                .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                .antiTracking(ContentBlocking.AntiTracking.STRICT)
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_NON_TRACKERS)
                .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
                .strictSocialTrackingProtection(true)
                .cookiePurging(true)
                .queryParameterStrippingEnabled(true)
                .queryParameterStrippingPrivateBrowsingEnabled(true)
                .build()

            val runtimeSettings = GeckoRuntimeSettings.Builder()
                .contentBlocking(contentBlockingSettings)
                .javaScriptEnabled(true)
                .globalPrivacyControlEnabled(true)
                .automaticFontSizeAdjustment(true)
                .allowInsecureConnections(
                    if (prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY
                    else GeckoRuntimeSettings.ALLOW_ALL
                )
                .build()

            val created = GeckoRuntime.create(appContext, runtimeSettings)
            runtime = created
            installUBlockOrigin(created)
            return created
        }
    }

    private fun installUBlockOrigin(geckoRuntime: GeckoRuntime) {
        val controller = geckoRuntime.webExtensionController
        controller.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                if (extension.id == UBLOCK_ID) {
                    return GeckoResult.fromValue(
                        WebExtension.PermissionPromptResponse(true, true, false)
                    )
                }
                return GeckoResult.fromValue(
                    WebExtension.PermissionPromptResponse(false, false, false)
                )
            }
        }

        controller.ensureBuiltIn(UBLOCK_ASSET_URI, UBLOCK_ID).accept(
            { extension ->
                if (extension == null) return@accept
                controller.setAllowedInPrivateBrowsing(extension, true).accept(
                    { updated ->
                        publishUBlockMetadata(updated ?: extension)
                    },
                    { error ->
                        publishUBlockMetadata(extension)
                        Log.w(TAG, "Failed to set private browsing on uBlock Origin", error)
                    }
                )
            },
            { error ->
                Log.e(TAG, "Failed to initialize built-in uBlock Origin", error)
            }
        )
    }

    private fun publishUBlockMetadata(extension: WebExtension) {
        _uBlockVersion.value = extension.metaData.version
        _uBlockDashboardUrl.value = extension.metaData.optionsPageUrl
        _uBlockReady.value = true
        Log.i(TAG, "uBlock Origin ready (${extension.metaData.version}), dashboard=${extension.metaData.optionsPageUrl}")
    }

    fun getRuntime(context: Context): GeckoRuntime = init(context)

    fun createSession(context: Context, isPrivate: Boolean, isDesktop: Boolean): GeckoSession {
        val rt = init(context)
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            .useTrackingProtection(true)
            .userAgentMode(
                if (isDesktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .build()
        return GeckoSession(settings).apply {
            open(rt)
        }
    }

    fun updateHttpsOnly(httpsOnly: Boolean) {
        runtime?.settings?.setAllowInsecureConnections(
            if (httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL
        )
    }

    fun clearBrowsingData(): GeckoResult<Void>? {
        return runtime?.storageController?.clearData(StorageController.ClearFlags.ALL)
    }
}
