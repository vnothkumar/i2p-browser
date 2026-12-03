package org.i2pbrowser.app

import java.net.URI
import java.util.Locale

/**
 * Enforces strict I2P-only destination validation and local scheme normalization.
 *
 * Design guarantees:
 * - Zero search-engine fallback: free text or clearnet domains never trigger searches.
 * - Fail closed: only .i2p (including .b32.i2p) destinations and about:blank are allowed,
 *   plus the local loopback I2P router console if explicitly enabled by the user.
 * - Scheme normalization (adding http:// and optionally .i2p for single-label hostnames)
 *   runs before, and never bypasses, strict host/scheme validation.
 */
object I2pPolicy {

    data class PolicyConfig(
        val allowRouterConsole: Boolean = false,
        val routerConsoleHost: String = ProxySettings.DEFAULT_ROUTER_CONSOLE_HOST,
        val routerConsolePort: Int = ProxySettings.DEFAULT_ROUTER_CONSOLE_PORT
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

    /**
     * Normalizes user-entered address bar text and validates it against the strict I2P policy.
     */
    fun normalizeUserInput(rawInput: String, config: PolicyConfig = PolicyConfig()): Decision {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return Decision.Allowed("about:blank")
        }
        if (trimmed.equals("about:blank", ignoreCase = true)) {
            return Decision.Allowed("about:blank")
        }

        // Reject whitespace anywhere in input — search queries are never forwarded.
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
            // Check for non-http schemes like javascript:, data:, file:, mailto:, etc.
            if (!AUTHORITY_HOST_PORT_REGEX.matches(trimmed)) {
                return Decision.Blocked(
                    rawTarget = trimmed,
                    reason = BlockReason.DISALLOWED_SCHEME,
                    message = "Unsupported or unsafe URI scheme. Only http:// and https:// .i2p URLs are permitted."
                )
            }

            // Split host[:port] from path/query/fragment
            val slashIdx = trimmed.indexOfFirst { it == '/' || it == '?' || it == '#' }
            val authorityPart = if (slashIdx >= 0) trimmed.substring(0, slashIdx) else trimmed
            val suffixPart = if (slashIdx >= 0) trimmed.substring(slashIdx) else ""

            // Reject userinfo (@) or backslashes before scheme normalization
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
                // Allow explicit loopback console without appending .i2p
                isLoopbackHost(hostPart) -> hostPart
                // Single-label bare hostname (e.g. "stats" -> "stats.i2p")
                !hostPart.contains('.') && SINGLE_LABEL_REGEX.matches(hostPart) -> "$hostPart.i2p"
                // Dotted non-.i2p clearnet domain or IP (e.g., example.com, 1.1.1.1) -> pass as-is so validator blocks it
                else -> hostPart
            }

            "http://$normalizedHost$portPart$suffixPart"
        }

        return evaluateRequest(candidateUrl, config)
    }

    /**
     * Validates an explicit URI (from navigation delegates, redirects, or normalized input).
     * Never performs autocomplete mutations; strictly validates scheme and destination host.
     */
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

        // Guard against authority confusion with backslashes or non-ASCII control characters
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

        // Reject trailing dot bypasses (e.g., "example.com.")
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

        // Allow strictly matched local router console only when explicitly enabled in settings.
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

    fun extractNormalizedHost(url: String): String? {
        return try {
            URI(url).host?.lowercase(Locale.US)
        } catch (_: Exception) {
            null
        }
    }
}
