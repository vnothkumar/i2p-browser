package org.mozilla.i2p

import java.net.URI
import java.util.Locale

/**
 * Strict I2P-only destination validation and local scheme normalization for
 * Mozilla Fenix / Focus for Android forks.
 */
object I2pPolicy {

    const val DEFAULT_PROXY_HOST = "127.0.0.1"
    const val DEFAULT_PROXY_PORT = 4444
    const val DEFAULT_ROUTER_CONSOLE_HOST = "127.0.0.1"
    const val DEFAULT_ROUTER_CONSOLE_PORT = 7070

    data class PolicyConfig(
        val allowRouterConsole: Boolean = false,
        val routerConsoleHost: String = DEFAULT_ROUTER_CONSOLE_HOST,
        val routerConsolePort: Int = DEFAULT_ROUTER_CONSOLE_PORT
    )

    enum class BlockReason {
        EMPTY_OR_SEARCH_QUERY,
        DISALLOWED_SCHEME,
        USERINFO_NOT_ALLOWED,
        NON_I2P_HOST,
        MALFORMED_URL
    }

    sealed class Decision {
        data class Allowed(val normalizedUrl: String) : Decision()
        data class Blocked(val rawTarget: String, val reason: BlockReason, val message: String) : Decision()
    }

    private val SINGLE_LABEL_REGEX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val HOST_LABEL_REGEX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
    private val AUTHORITY_HOST_PORT_REGEX = Regex("^[^/:?#\\s]+(:\\d{1,5})?(/.*|\\?.*|#.*)?$")

    fun normalizeUserInput(rawInput: String, config: PolicyConfig = PolicyConfig()): Decision {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || trimmed.equals("about:blank", ignoreCase = true)) {
            return Decision.Allowed("about:blank")
        }

        if (trimmed.any { it.isWhitespace() }) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.EMPTY_OR_SEARCH_QUERY,
                message = "Search engines are disabled. Enter a valid .i2p address (e.g., stats.i2p)."
            )
        }

        val candidateUrl = if (trimmed.contains("://")) {
            trimmed
        } else {
            if (!AUTHORITY_HOST_PORT_REGEX.matches(trimmed)) {
                return Decision.Blocked(
                    rawTarget = trimmed,
                    reason = BlockReason.DISALLOWED_SCHEME,
                    message = "Unsupported or unsafe URI scheme. Only http:// and https:// .i2p URLs are permitted."
                )
            }

            val slashIdx = trimmed.indexOfFirst { it == '/' || it == '?' || it == '#' }
            val authorityPart = if (slashIdx >= 0) trimmed.substring(0, slashIdx) else trimmed
            val suffixPart = if (slashIdx >= 0) trimmed.substring(slashIdx) else ""

            if (authorityPart.contains('@') || authorityPart.contains('\\')) {
                return Decision.Blocked(
                    rawTarget = trimmed,
                    reason = BlockReason.USERINFO_NOT_ALLOWED,
                    message = "Userinfo credentials (@) are blocked to prevent host spoofing."
                )
            }

            val colonIdx = authorityPart.indexOf(':')
            val hostPart = (if (colonIdx >= 0) authorityPart.substring(0, colonIdx) else authorityPart)
                .lowercase(Locale.US)
            val portPart = if (colonIdx >= 0) authorityPart.substring(colonIdx) else ""

            val normalizedHost = when {
                hostPart.endsWith(".i2p") -> hostPart
                isLoopbackHost(hostPart) -> hostPart
                !hostPart.contains('.') && SINGLE_LABEL_REGEX.matches(hostPart) -> "$hostPart.i2p"
                else -> hostPart
            }

            "http://$normalizedHost$portPart$suffixPart"
        }

        return evaluateRequest(candidateUrl, config)
    }

    fun evaluateRequest(rawUri: String, config: PolicyConfig = PolicyConfig()): Decision {
        val trimmed = rawUri.trim()
        if (trimmed.equals("about:blank", ignoreCase = true)) {
            return Decision.Allowed("about:blank")
        }

        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.DISALLOWED_SCHEME,
                message = "Only http:// and https:// .i2p destinations are permitted."
            )
        }

        val scheme = trimmed.substring(0, schemeSep).lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.DISALLOWED_SCHEME,
                message = "Blocked scheme '$scheme:'. Only http:// and https:// .i2p destinations are permitted."
            )
        }

        val afterScheme = trimmed.substring(schemeSep + 3)
        val authorityEnd = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val rawAuthority = if (authorityEnd >= 0) afterScheme.substring(0, authorityEnd) else afterScheme
        if (rawAuthority.contains('@') || rawAuthority.contains('\\')) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.USERINFO_NOT_ALLOWED,
                message = "URLs containing '@' or '\\' in authority are blocked."
            )
        }

        val parsed = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.MALFORMED_URL,
                message = "Malformed URL: $trimmed"
            )
        }

        if (parsed.userInfo != null) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.USERINFO_NOT_ALLOWED,
                message = "URL userinfo is blocked to prevent destination spoofing."
            )
        }

        val host = parsed.host?.lowercase(Locale.US)
        if (host.isNullOrBlank()) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.MALFORMED_URL,
                message = "URL has no destination host."
            )
        }

        if (host.endsWith(".")) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.NON_I2P_HOST,
                message = "Trailing-dot hosts are not permitted."
            )
        }

        val effectivePort = when {
            parsed.port != -1 -> parsed.port
            scheme == "https" -> 443
            else -> 80
        }

        if (config.allowRouterConsole && isAllowedRouterConsole(scheme, host, effectivePort, config)) {
            val canonical = URI(
                scheme,
                null,
                host,
                parsed.port,
                parsed.rawPath?.ifEmpty { "/" } ?: "/",
                parsed.rawQuery,
                parsed.rawFragment
            ).toASCIIString()
            return Decision.Allowed(canonical)
        }

        if (!isValidI2pHost(host)) {
            return Decision.Blocked(
                rawTarget = trimmed,
                reason = BlockReason.NON_I2P_HOST,
                message = "Clearnet destination blocked: '$host'. Only .i2p addresses are allowed."
            )
        }

        val canonical = URI(
            scheme,
            null,
            host,
            parsed.port,
            parsed.rawPath ?: "",
            parsed.rawQuery,
            parsed.rawFragment
        ).toASCIIString()
        return Decision.Allowed(canonical)
    }

    fun isValidI2pHost(host: String): Boolean {
        val lower = host.lowercase(Locale.US)
        if (lower.length > 253 || !lower.endsWith(".i2p")) return false
        val labels = lower.split('.')
        if (labels.size < 2 || labels.last() != "i2p") return false
        return labels.all { HOST_LABEL_REGEX.matches(it) }
    }

    fun isBase32I2pHost(host: String): Boolean {
        val lower = host.lowercase(Locale.US)
        if (!isValidI2pHost(lower)) return false
        val labels = lower.split('.')
        return labels.size >= 3 && labels[labels.size - 2] == "b32"
    }

    fun isLoopbackHost(host: String): Boolean {
        val lower = host.trim().lowercase(Locale.US)
        return lower == "127.0.0.1" || lower == "localhost" || lower == "[::1]" || lower == "::1"
    }

    private fun isAllowedRouterConsole(
        scheme: String,
        host: String,
        port: Int,
        config: PolicyConfig
    ): Boolean {
        if (scheme != "http") return false
        val configuredHost = config.routerConsoleHost.trim().lowercase(Locale.US)
        if (!isLoopbackHost(configuredHost)) return false
        return host == configuredHost && port == config.routerConsolePort
    }
}
