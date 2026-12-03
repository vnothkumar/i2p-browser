package org.i2pbrowser.app

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists minimal local-only browser configuration (proxy host/port, optional local
 * router console access, and user-managed local .i2p address shortcuts).
 *
 * No remote sync, telemetry, or clearnet endpoints are ever stored or queried.
 */
data class ProxySettings(
    val proxyHost: String = DEFAULT_PROXY_HOST,
    val proxyPort: Int = DEFAULT_PROXY_PORT,
    val allowRouterConsole: Boolean = false,
    val routerConsoleHost: String = DEFAULT_ROUTER_CONSOLE_HOST,
    val routerConsolePort: Int = DEFAULT_ROUTER_CONSOLE_PORT
) {
    fun toPolicyConfig(): I2pPolicy.PolicyConfig = I2pPolicy.PolicyConfig(
        allowRouterConsole = allowRouterConsole,
        routerConsoleHost = routerConsoleHost,
        routerConsolePort = routerConsolePort
    )

    companion object {
        const val DEFAULT_PROXY_HOST = "127.0.0.1"
        const val DEFAULT_PROXY_PORT = 4444
        const val DEFAULT_ROUTER_CONSOLE_HOST = "127.0.0.1"
        const val DEFAULT_ROUTER_CONSOLE_PORT = 7070
    }
}

class BrowserSettings(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    fun getProxySettings(): ProxySettings {
        val host = prefs.getString(KEY_PROXY_HOST, ProxySettings.DEFAULT_PROXY_HOST)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: ProxySettings.DEFAULT_PROXY_HOST
        val port = prefs.getInt(KEY_PROXY_PORT, ProxySettings.DEFAULT_PROXY_PORT)
            .takeIf { it in 1..65535 }
            ?: ProxySettings.DEFAULT_PROXY_PORT
        val allowConsole = prefs.getBoolean(KEY_ALLOW_ROUTER_CONSOLE, false)
        val consoleHost = prefs.getString(KEY_ROUTER_CONSOLE_HOST, ProxySettings.DEFAULT_ROUTER_CONSOLE_HOST)
            ?.trim()
            ?.takeIf { I2pPolicy.isLoopbackHost(it) }
            ?: ProxySettings.DEFAULT_ROUTER_CONSOLE_HOST
        val consolePort = prefs.getInt(KEY_ROUTER_CONSOLE_PORT, ProxySettings.DEFAULT_ROUTER_CONSOLE_PORT)
            .takeIf { it in 1..65535 }
            ?: ProxySettings.DEFAULT_ROUTER_CONSOLE_PORT

        return ProxySettings(
            proxyHost = host,
            proxyPort = port,
            allowRouterConsole = allowConsole,
            routerConsoleHost = consoleHost,
            routerConsolePort = consolePort
        )
    }

    fun saveProxySettings(settings: ProxySettings) {
        val safeHost = settings.proxyHost.trim().ifEmpty { ProxySettings.DEFAULT_PROXY_HOST }
        val safePort = settings.proxyPort.coerceIn(1, 65535)
        val safeConsoleHost = settings.routerConsoleHost.trim()
            .takeIf { I2pPolicy.isLoopbackHost(it) }
            ?: ProxySettings.DEFAULT_ROUTER_CONSOLE_HOST
        val safeConsolePort = settings.routerConsolePort.coerceIn(1, 65535)

        prefs.edit()
            .putString(KEY_PROXY_HOST, safeHost)
            .putInt(KEY_PROXY_PORT, safePort)
            .putBoolean(KEY_ALLOW_ROUTER_CONSOLE, settings.allowRouterConsole)
            .putString(KEY_ROUTER_CONSOLE_HOST, safeConsoleHost)
            .putInt(KEY_ROUTER_CONSOLE_PORT, safeConsolePort)
            .apply()
    }

    /**
     * Local-only user-managed .i2p hostnames for offline address bar autocomplete.
     * Defaults to well-known community infrastructure .i2p hostnames (never fetched remotely).
     */
    fun getLocalHosts(): List<String> {
        val stored = prefs.getStringSet(KEY_LOCAL_HOSTS, null)
        if (stored == null) {
            return DEFAULT_LOCAL_I2P_HOSTS
        }
        return stored.mapNotNull { host ->
            val normalized = host.trim().lowercase()
            if (I2pPolicy.isValidI2pHost(normalized)) normalized else null
        }.sorted()
    }

    fun addLocalHost(rawHostOrUrl: String): Boolean {
        val decision = I2pPolicy.normalizeUserInput(rawHostOrUrl, I2pPolicy.PolicyConfig())
        if (decision !is I2pPolicy.Decision.Allowed) return false
        val host = I2pPolicy.extractNormalizedHost(decision.normalizedUrl) ?: return false
        if (!I2pPolicy.isValidI2pHost(host)) return false

        val current = getLocalHosts().toMutableSet()
        current.add(host)
        prefs.edit().putStringSet(KEY_LOCAL_HOSTS, current).apply()
        return true
    }

    fun clearLocalHostsToDefaults() {
        prefs.edit().remove(KEY_LOCAL_HOSTS).apply()
    }

    companion object {
        private const val PREFS_NAME = "i2p_browser_settings"
        private const val KEY_PROXY_HOST = "proxy_host"
        private const val KEY_PROXY_PORT = "proxy_port"
        private const val KEY_ALLOW_ROUTER_CONSOLE = "allow_router_console"
        private const val KEY_ROUTER_CONSOLE_HOST = "router_console_host"
        private const val KEY_ROUTER_CONSOLE_PORT = "router_console_port"
        private const val KEY_LOCAL_HOSTS = "local_i2p_hosts"

        val DEFAULT_LOCAL_I2P_HOSTS = listOf(
            "eepsite.i2p",
            "git.idk.i2p",
            "i2p-projekt.i2p",
            "identiguy.i2p",
            "notbob.i2p",
            "reg.i2p",
            "stats.i2p"
        )
    }
}
