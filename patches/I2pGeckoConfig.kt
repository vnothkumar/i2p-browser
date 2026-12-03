package org.mozilla.i2p

import android.content.Context
import android.util.Log
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import java.io.File

/**
 * Minimal I2P proxy and anti-leak helper for Mozilla Fenix / Focus for Android.
 *
 * 1. Call [applyToBuilder] in GeckoProvider.kt before GeckoRuntime.create(...)
 * 2. Call [installGuardExtension] right after GeckoRuntime.create(...)
 */
object I2pGeckoConfig {

    private const val TAG = "I2pGeckoConfig"
    private const val CONFIG_FILE = "geckoview-i2p-config.yaml"
    private const val EXTENSION_URI = "resource://android/assets/i2p_guard/"
    private const val EXTENSION_ID = "i2p-guard@i2pbrowser.local"

    fun applyToBuilder(
        context: Context,
        builder: GeckoRuntimeSettings.Builder,
        proxyHost: String = I2pPolicy.DEFAULT_PROXY_HOST,
        proxyPort: Int = I2pPolicy.DEFAULT_PROXY_PORT
    ): GeckoRuntimeSettings.Builder {
        val yamlFile = writeConfigYaml(context.applicationContext, proxyHost, proxyPort)
        return builder
            .configFilePath(yamlFile.absolutePath)
            .aboutConfigEnabled(false)
            .enterpriseRootsEnabled(false)
            .remoteDebuggingEnabled(false)
    }

    fun installGuardExtension(runtime: GeckoRuntime) {
        runtime.webExtensionController
            .ensureBuiltIn(EXTENSION_URI, EXTENSION_ID)
            .accept(
                { ext ->
                    if (ext != null) {
                        runtime.webExtensionController.setAllowedInPrivateBrowsing(ext, true)
                    }
                },
                { err ->
                    Log.e(TAG, "Failed to install i2p_guard built-in WebExtension", err)
                }
            )
    }

    private fun writeConfigYaml(context: Context, host: String, port: Int): File {
        val safeHost = host.replace("\"", "").replace("\n", "").replace("\r", "")
        val file = File(context.filesDir, CONFIG_FILE)
        val yaml = """
            prefs:
              # External I2P HTTP proxy (no embedded router)
              network.proxy.type: 1
              network.proxy.http: "$safeHost"
              network.proxy.http_port: $port
              network.proxy.ssl: "$safeHost"
              network.proxy.ssl_port: $port
              network.proxy.share_proxy_settings: true
              network.proxy.socks_remote_dns: true
              network.proxy.no_proxies_on: ""
              network.proxy.allow_hijacking_localhost: true

              # Zero DNS / clearnet leaks
              network.dns.disablePrefetch: true
              network.dns.disablePrefetchFromHTTPS: true
              network.trr.mode: 5
              network.predictor.enabled: false
              network.prefetch-next: false
              network.http.speculative-parallel-limit: 0
              network.captive-portal-service.enabled: false
              network.connectivity-service.enabled: false

              # Disable WebRTC & telemetry
              media.peerconnection.enabled: false
              media.peerconnection.ice.default_address_only: true
              media.peerconnection.ice.no_host: true
              media.navigator.enabled: false
              toolkit.telemetry.enabled: false
              toolkit.telemetry.unified: false
              datareporting.healthreport.uploadEnabled: false
              datareporting.policy.dataSubmissionEnabled: false
              app.normandy.enabled: false
              app.shield.optoutstudies.enabled: false
              browser.safebrowsing.malware.enabled: false
              browser.safebrowsing.phishing.enabled: false
              browser.safebrowsing.downloads.enabled: false

              # Allow http://*.i2p eepsites (I2P already encrypts tunnels end-to-end)
              dom.security.https_only_mode: false
              privacy.resistFingerprinting: true
              privacy.firstparty.isolate: true
        """.trimIndent() + "\n"
        file.writeText(yaml)
        return file
    }
}
