package org.i2pbrowser.app

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import java.io.File

/**
 * Configures and holds the singleton [GeckoRuntime] with privacy, anti-leak,
 * and external I2P proxy hardening.
 *
 * Proxy & engine preferences are written to an internal YAML file passed via
 * [GeckoRuntimeSettings.Builder.configFilePath] so they are applied unconditionally
 * in both debug and release builds before Gecko networking initializes.
 */
object GeckoRuntimeManager {

    private const val TAG = "GeckoRuntimeManager"
    private const val CONFIG_FILE_NAME = "geckoview-config.yaml"
    private const val EXTENSION_URI = "resource://android/assets/i2p_guard/"
    private const val EXTENSION_ID = "i2p-guard@i2pbrowser.local"
    private const val NATIVE_APP_NAME = "i2pGuard"

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var guardPort: WebExtension.Port? = null

    @Volatile
    private var currentSettings: ProxySettings = ProxySettings()

    @Synchronized
    fun getOrCreateRuntime(context: Context, proxySettings: ProxySettings): GeckoRuntime {
        currentSettings = proxySettings
        runtime?.let { existing ->
            pushPolicyToExtension(proxySettings)
            return existing
        }

        val appContext = context.applicationContext
        val configFile = writeGeckoConfigYaml(appContext, proxySettings)

        val contentBlocking = ContentBlocking.Settings.Builder()
            .antiTracking(
                ContentBlocking.AntiTracking.AD or
                    ContentBlocking.AntiTracking.ANALYTIC or
                    ContentBlocking.AntiTracking.SOCIAL or
                    ContentBlocking.AntiTracking.CONTENT or
                    ContentBlocking.AntiTracking.CRYPTOMINING or
                    ContentBlocking.AntiTracking.FINGERPRINTING
            )
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            // Disable external Google Safe Browsing lookups to prevent clearnet leaks.
            .safeBrowsing(ContentBlocking.SafeBrowsing.NONE)
            .build()

        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .configFilePath(configFile.absolutePath)
            .aboutConfigEnabled(false)
            .consoleOutput(BuildConfig.DEBUG)
            .remoteDebuggingEnabled(false)
            .enterpriseRootsEnabled(false)
            .javaScriptEnabled(true)
            .webFontsEnabled(true)
            .automaticFontSizeAdjustment(true)
            .contentBlocking(contentBlocking)
            .build()

        val created = GeckoRuntime.create(appContext, runtimeSettings)
        installI2pGuardExtension(created)
        runtime = created
        return created
    }

    /**
     * Rewrites the Gecko YAML config for future launches and updates the active
     * WebExtension proxy/guard policy immediately at runtime.
     */
    fun updateProxySettings(context: Context, proxySettings: ProxySettings) {
        currentSettings = proxySettings
        writeGeckoConfigYaml(context.applicationContext, proxySettings)
        pushPolicyToExtension(proxySettings)
    }

    /**
     * Builds hardened per-tab/session settings with private-mode isolation enabled.
     */
    fun createPrivateSession(): GeckoSession {
        val sessionSettings = GeckoSessionSettings.Builder()
            .usePrivateMode(true)
            .useTrackingProtection(true)
            .build()
        return GeckoSession(sessionSettings)
    }

    /**
     * Clears cookies, caches, DOM storage, auth sessions, and site permissions.
     * Note: active sessions should be closed before calling this to ensure full cleanup.
     */
    fun clearAllSessionData(runtimeInstance: GeckoRuntime): GeckoResult<Void> {
        val flags = StorageController.ClearFlags.SITE_DATA or
            StorageController.ClearFlags.SITE_SETTINGS or
            StorageController.ClearFlags.ALL_CACHES or
            StorageController.ClearFlags.COOKIES or
            StorageController.ClearFlags.NETWORK_CACHE or
            StorageController.ClearFlags.IMAGE_CACHE or
            StorageController.ClearFlags.DOM_STORAGES or
            StorageController.ClearFlags.AUTH_SESSIONS or
            StorageController.ClearFlags.PERMISSIONS
        return runtimeInstance.storageController.clearData(flags)
    }

    private fun installI2pGuardExtension(geckoRuntime: GeckoRuntime) {
        geckoRuntime.webExtensionController
            .ensureBuiltIn(EXTENSION_URI, EXTENSION_ID)
            .accept(
                { extension ->
                    if (extension != null) {
                        geckoRuntime.webExtensionController
                            .setAllowedInPrivateBrowsing(extension, true)
                            .accept(
                                { updatedExt ->
                                    if (updatedExt != null) {
                                        updatedExt.setMessageDelegate(
                                            object : WebExtension.MessageDelegate {
                                                override fun onConnect(port: WebExtension.Port) {
                                                    guardPort = port
                                                    port.setDelegate(object : WebExtension.PortDelegate {
                                                        override fun onPortMessage(
                                                            message: Any,
                                                            port: WebExtension.Port
                                                        ) = Unit

                                                        override fun onDisconnect(port: WebExtension.Port) {
                                                            if (guardPort === port) {
                                                                guardPort = null
                                                            }
                                                        }
                                                    })
                                                    pushPolicyToExtension(currentSettings)
                                                }
                                            },
                                            NATIVE_APP_NAME
                                        )
                                    }
                                },
                                { err ->
                                    Log.e(TAG, "Failed enabling guard extension in private mode", err)
                                }
                            )
                    }
                },
                { err ->
                    Log.e(TAG, "Failed installing built-in I2P guard extension", err)
                }
            )
    }

    private fun pushPolicyToExtension(settings: ProxySettings) {
        val port = guardPort ?: return
        val payload = JSONObject().apply {
            put("proxyHost", settings.proxyHost)
            put("proxyPort", settings.proxyPort)
            put("allowRouterConsole", settings.allowRouterConsole)
            put("routerConsoleHost", settings.routerConsoleHost)
            put("routerConsolePort", settings.routerConsolePort)
        }
        try {
            port.postMessage(payload)
        } catch (e: Exception) {
            Log.w(TAG, "Could not push updated policy to guard extension", e)
        }
    }

    private fun writeGeckoConfigYaml(context: Context, settings: ProxySettings): File {
        val configFile = File(context.filesDir, CONFIG_FILE_NAME)
        val escapedHost = yamlQuote(settings.proxyHost)
        val noProxiesOn = if (settings.allowRouterConsole && I2pPolicy.isLoopbackHost(settings.routerConsoleHost)) {
            yamlQuote(settings.routerConsoleHost)
        } else {
            "\"\""
        }

        // Documented Gecko preferences for GeckoView 138:
        // - Manual HTTP/HTTPS proxy routed to external I2P router (default 127.0.0.1:4444)
        // - DNS prefetch, TRR/DoH, speculative connections, captive portal disabled (zero DNS leaks)
        // - WebRTC, battery API, beacons, telemetry, shield/normandy, disk cache disabled
        // - HTTPS-Only disabled because I2P eepsites use http://*.i2p over encrypted I2P tunnels
        val yaml = """
            prefs:
              # External I2P HTTP Proxy Routing
              network.proxy.type: 1
              network.proxy.http: $escapedHost
              network.proxy.http_port: ${settings.proxyPort}
              network.proxy.ssl: $escapedHost
              network.proxy.ssl_port: ${settings.proxyPort}
              network.proxy.share_proxy_settings: true
              network.proxy.socks_remote_dns: true
              network.proxy.no_proxies_on: $noProxiesOn
              network.proxy.allow_hijacking_localhost: true

              # Zero Clearnet / DNS Leak Hardening
              network.dns.disablePrefetch: true
              network.dns.disablePrefetchFromHTTPS: true
              network.trr.mode: 5
              network.predictor.enabled: false
              network.prefetch-next: false
              network.http.speculative-parallel-limit: 0
              network.captive-portal-service.enabled: false
              network.connectivity-service.enabled: false

              # WebRTC & Hardware / Sensor Isolation
              media.peerconnection.enabled: false
              media.peerconnection.ice.default_address_only: true
              media.peerconnection.ice.no_host: true
              media.navigator.enabled: false
              geo.enabled: false
              dom.battery.enabled: false

              # Telemetry, Experiments & External Services Disabled
              toolkit.telemetry.enabled: false
              toolkit.telemetry.unified: false
              datareporting.healthreport.uploadEnabled: false
              datareporting.policy.dataSubmissionEnabled: false
              app.normandy.enabled: false
              app.shield.optoutstudies.enabled: false
              browser.safebrowsing.malware.enabled: false
              browser.safebrowsing.phishing.enabled: false
              browser.safebrowsing.downloads.enabled: false

              # Tracking, Referrer & Storage Hardening
              privacy.resistFingerprinting: true
              privacy.firstparty.isolate: true
              webgl.disabled: true
              beacon.enabled: false
              browser.send_pings: false
              network.http.referer.XOriginPolicy: 2
              network.http.referer.trimmingPolicy: 2
              security.mixed_content.block_active_content: true
              security.mixed_content.block_display_content: true
              dom.security.https_only_mode: false
              browser.cache.disk.enable: false
              browser.cache.offline.enable: false
              browser.formfill.enable: false
              signon.rememberSignons: false
        """.trimIndent() + "\n"

        configFile.writeText(yaml)
        return configFile
    }

    private fun yamlQuote(value: String): String {
        val sanitized = value.replace("\"", "").replace("\n", "").replace("\r", "")
        return "\"$sanitized\""
    }
}
