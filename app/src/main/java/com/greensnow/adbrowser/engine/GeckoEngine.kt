package com.greensnow.adbrowser.engine

import android.content.Context
import android.util.Log
import com.greensnow.adbrowser.data.BrowserPrefs
import com.greensnow.adbrowser.util.ProcessUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File

object GeckoEngine {
    private const val TAG = "GeckoEngine"
    private const val UBLOCK_ID = "uBlock0@raymondhill.net"
    private const val UBLOCK_ASSET_URI = "resource://android/assets/ublock/"
    private const val MEDIA_SHIELD_ID = "media-shield@greensnow.adbrowser"
    private const val MEDIA_SHIELD_ASSET_URI = "resource://android/assets/media_shield/"
    private const val MEDIA_SHIELD_NATIVE_APP = "media_shield"
    private const val ADGUARD_DOH_URI = "https://dns.adguard-dns.com/dns-query"

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var mediaShieldPort: WebExtension.Port? = null

    @Volatile
    private var pendingPolicyPayload: JSONObject? = null

    @Volatile
    private var lastPrivatePausedHosts: Set<String> = emptySet()

    @Volatile
    private var mediaShieldEventListener: ((JSONObject) -> Unit)? = null

    private val _uBlockReady = MutableStateFlow(false)
    val uBlockReady: StateFlow<Boolean> = _uBlockReady.asStateFlow()

    private val _uBlockDashboardUrl = MutableStateFlow<String?>(null)
    val uBlockDashboardUrl: StateFlow<String?> = _uBlockDashboardUrl.asStateFlow()

    private val _uBlockVersion = MutableStateFlow<String?>(null)
    val uBlockVersion: StateFlow<String?> = _uBlockVersion.asStateFlow()

    private val _uBlockExtension = MutableStateFlow<WebExtension?>(null)
    val uBlockExtension: StateFlow<WebExtension?> = _uBlockExtension.asStateFlow()

    private val _mediaShieldExtension = MutableStateFlow<WebExtension?>(null)
    val mediaShieldExtension: StateFlow<WebExtension?> = _mediaShieldExtension.asStateFlow()

    fun init(context: Context): GeckoRuntime {
        runtime?.let { return it }
        synchronized(this) {
            runtime?.let { return it }
            val appContext = context.applicationContext
            check(ProcessUtils.isMainProcess(appContext)) {
                "GeckoEngine.init must only run in the main process"
            }
            val prefs = BrowserPrefs(appContext)

            val contentBlockingSettings = ContentBlocking.Settings.Builder()
                .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
                .enhancedTrackingProtectionCategory(ContentBlocking.EtpCategory.STANDARD)
                .antiTracking(ContentBlocking.AntiTracking.DEFAULT)
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                .safeBrowsing(ContentBlocking.SafeBrowsing.DEFAULT)
                .bounceTrackingProtectionMode(
                    ContentBlocking.BounceTrackingProtectionMode.BOUNCE_TRACKING_PROTECTION_MODE_ENABLED
                )
                .emailTrackerBlockingPrivateMode(true)
                .strictSocialTrackingProtection(false)
                .cookiePurging(true)
                .queryParameterStrippingEnabled(true)
                .queryParameterStrippingPrivateBrowsingEnabled(true)
                .build()

            val runtimeConfigFile = ensureRuntimeConfigFile(appContext)

            val runtimeSettings = GeckoRuntimeSettings.Builder()
                .configFilePath(runtimeConfigFile.absolutePath)
                .contentBlocking(contentBlockingSettings)
                .javaScriptEnabled(true)
                .globalPrivacyControlEnabled(true)
                .automaticFontSizeAdjustment(true)
                .lowMemoryDetection(true)
                .glMsaaLevel(0)
                .setLnaBlocking(true)
                .setLnaBlockTrackers(true)
                .setLnaEnabled(true)
                .trustedRecursiveResolverMode(
                    if (prefs.adGuardDnsEnabled) GeckoRuntimeSettings.TRR_MODE_FIRST
                    else GeckoRuntimeSettings.TRR_MODE_OFF
                )
                .trustedRecursiveResolverUri(ADGUARD_DOH_URI)
                .allowInsecureConnections(
                    if (prefs.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY
                    else GeckoRuntimeSettings.ALLOW_ALL
                )
                .build()

            runtimeSettings.setFingerprintingProtection(false)
            runtimeSettings.setBaselineFingerprintingProtection(true)

            val created = GeckoRuntime.create(appContext, runtimeSettings)
            created.delegate = GeckoRuntime.Delegate {
                Log.w(TAG, "GeckoRuntime requested shutdown")
            }
            runtime = created
            installExtensions(created, prefs)
            return created
        }
    }

    private fun ensureRuntimeConfigFile(context: Context): File {
        val file = File(context.filesDir, "geckoview-config.yaml")
        val content = """
            prefs:
              dom.max_chrome_script_run_time: 0
              dom.max_ext_content_script_run_time: 0
              dom.max_script_run_time: 0
        """.trimIndent() + "\n"
        if (!file.exists() || runCatching { file.readText() }.getOrNull() != content) {
            file.writeText(content)
        }
        return file
    }

    private fun installExtensions(geckoRuntime: GeckoRuntime, prefs: BrowserPrefs) {
        val controller = geckoRuntime.webExtensionController
        controller.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                if (extension.id == UBLOCK_ID || extension.id == MEDIA_SHIELD_ID) {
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
                if (extension.metaData.allowedInPrivateBrowsing) {
                    publishUBlockMetadata(extension)
                } else {
                    controller.setAllowedInPrivateBrowsing(extension, true).accept(
                        { updated ->
                            publishUBlockMetadata(updated ?: extension)
                        },
                        { error ->
                            publishUBlockMetadata(extension)
                            Log.w(TAG, "Failed to set private browsing on uBlock Origin", error)
                        }
                    )
                }
            },
            { error ->
                Log.e(TAG, "Failed to initialize built-in uBlock Origin", error)
            }
        )

        syncMediaShieldPolicy(
            pausedHosts = prefs.getWhitelistedHosts(),
            antiNagUnlock = prefs.antiNagUnlockEnabled,
            popupBlockStrict = prefs.popupBlockStrict
        )

        controller.ensureBuiltIn(MEDIA_SHIELD_ASSET_URI, MEDIA_SHIELD_ID).accept(
            { extension ->
                if (extension == null) return@accept
                bindMediaShieldMessaging(extension)
                if (!extension.metaData.allowedInPrivateBrowsing) {
                    controller.setAllowedInPrivateBrowsing(extension, true).accept(
                        { updated ->
                            if (updated != null && updated !== extension) {
                                bindMediaShieldMessaging(updated)
                            }
                        },
                        { error ->
                            Log.w(TAG, "Failed to set private browsing on media_shield", error)
                        }
                    )
                }
            },
            { error ->
                Log.e(TAG, "Failed to initialize built-in media_shield", error)
            }
        )
    }

    private fun bindMediaShieldMessaging(extension: WebExtension) {
        extension.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                mediaShieldPort = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val json = message as? JSONObject ?: return
                        mediaShieldEventListener?.invoke(json)
                    }

                    override fun onDisconnect(port: WebExtension.Port) {
                        if (mediaShieldPort === port) {
                            mediaShieldPort = null
                        }
                    }
                })
                pendingPolicyPayload?.let { payload ->
                    postToMediaShield(payload)
                }
            }
        }, MEDIA_SHIELD_NATIVE_APP)
        _mediaShieldExtension.value = extension
        Log.i(TAG, "media_shield extension ready")
    }

    private fun publishUBlockMetadata(extension: WebExtension) {
        _uBlockExtension.value = extension
        _uBlockVersion.value = extension.metaData.version
        _uBlockDashboardUrl.value = extension.metaData.optionsPageUrl
        _uBlockReady.value = true
        Log.i(TAG, "uBlock Origin ready (${extension.metaData.version}), dashboard=${extension.metaData.optionsPageUrl}")
    }

    fun getRuntime(context: Context): GeckoRuntime = init(context)

    fun createUnopenedSession(isPrivate: Boolean, isDesktop: Boolean): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            .useTrackingProtection(true)
            .userAgentMode(
                if (isDesktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            )
            .build()
        return GeckoSession(settings)
    }

    fun createSession(context: Context, isPrivate: Boolean, isDesktop: Boolean): GeckoSession {
        val rt = init(context)
        return createUnopenedSession(isPrivate, isDesktop).apply {
            open(rt)
        }
    }

    fun setTabActive(session: GeckoSession, active: Boolean) {
        session.setActive(active)
        runtime?.webExtensionController?.setTabActive(session, active)
    }

    fun updateHttpsOnly(httpsOnly: Boolean) {
        runtime?.settings?.setAllowInsecureConnections(
            if (httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL
        )
    }

    fun updateAdGuardDns(enabled: Boolean) {
        runtime?.settings?.apply {
            setTrustedRecursiveResolverUri(ADGUARD_DOH_URI)
            setTrustedRecursiveResolverMode(
                if (enabled) GeckoRuntimeSettings.TRR_MODE_FIRST
                else GeckoRuntimeSettings.TRR_MODE_OFF
            )
        }
    }

    fun setOnMediaShieldEventListener(listener: (JSONObject) -> Unit) {
        mediaShieldEventListener = listener
    }

    fun syncMediaShieldPolicy(
        pausedHosts: Set<String>,
        antiNagUnlock: Boolean,
        popupBlockStrict: Boolean,
        privatePausedHosts: Set<String>? = null
    ) {
        if (privatePausedHosts != null) {
            lastPrivatePausedHosts = privatePausedHosts.toSet()
        }
        val payload = JSONObject().apply {
            put("type", "SYNC_HOST_POLICY")
            put("pausedHosts", JSONArray(pausedHosts.toList()))
            put("privatePausedHosts", JSONArray(lastPrivatePausedHosts.toList()))
            put("antiNagUnlock", antiNagUnlock)
            put("popupBlockStrict", popupBlockStrict)
        }
        pendingPolicyPayload = payload
        postToMediaShield(payload)
    }

    fun sendVideoCommand(type: String, payload: JSONObject = JSONObject()) {
        val msg = JSONObject(payload.toString()).apply {
            put("type", type)
        }
        postToMediaShield(msg)
    }

    fun setUBlockSitePause(url: String, host: String, isPrivate: Boolean, paused: Boolean) {
        val msg = JSONObject().apply {
            put("type", "UBLOCK_SITE_PAUSE")
            put("url", url)
            put("host", host)
            put("isPrivate", isPrivate)
            put("paused", paused)
        }
        postToMediaShield(msg)
    }

    fun clearUBlockPrivatePauses() {
        postToMediaShield(JSONObject().apply {
            put("type", "UBLOCK_CLEAR_PRIVATE")
        })
    }

    private fun postToMediaShield(json: JSONObject) {
        try {
            mediaShieldPort?.postMessage(json)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to post message to media_shield", e)
        }
    }

    fun clearBrowsingData(): GeckoResult<Void>? {
        return runtime?.storageController?.clearData(StorageController.ClearFlags.ALL)
    }
}
