package org.mozilla.i2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class I2pPolicyTest {

    private val defaultConfig = I2pPolicy.PolicyConfig()

    @Test
    fun `empty and about blank stay neutral`() {
        assertEquals(
            I2pPolicy.Decision.Allowed("about:blank"),
            I2pPolicy.normalizeUserInput("", defaultConfig)
        )
        assertEquals(
            I2pPolicy.Decision.Allowed("about:blank"),
            I2pPolicy.normalizeUserInput("  about:blank  ", defaultConfig)
        )
    }

    @Test
    fun `normalizes bare i2p and b32 hosts with http scheme`() {
        assertEquals(
            I2pPolicy.Decision.Allowed("http://stats.i2p"),
            I2pPolicy.normalizeUserInput("stats.i2p", defaultConfig)
        )
        assertEquals(
            I2pPolicy.Decision.Allowed("http://stats.i2p/cgi-bin/newhosts.txt"),
            I2pPolicy.normalizeUserInput("STATS.I2P/cgi-bin/newhosts.txt", defaultConfig)
        )

        val b32 = "ukeu3k5oycgaauneqgtnvselmt4yemvoilkln7jpvamvfx7dnkdq.b32.i2p"
        assertEquals(
            I2pPolicy.Decision.Allowed("http://$b32:8080/index.html?a=1"),
            I2pPolicy.normalizeUserInput("$b32:8080/index.html?a=1", defaultConfig)
        )
        assertTrue(I2pPolicy.isBase32I2pHost(b32))
    }

    @Test
    fun `normalizes single label bare host to dot i2p`() {
        assertEquals(
            I2pPolicy.Decision.Allowed("http://identiguy.i2p"),
            I2pPolicy.normalizeUserInput("identiguy", defaultConfig)
        )
    }

    @Test
    fun `preserves explicit https scheme on i2p host`() {
        assertEquals(
            I2pPolicy.Decision.Allowed("https://example.i2p/login"),
            I2pPolicy.normalizeUserInput("https://example.i2p/login", defaultConfig)
        )
    }

    @Test
    fun `blocks search queries containing whitespace`() {
        val decision = I2pPolicy.normalizeUserInput("how to access i2p", defaultConfig)
        assertTrue(decision is I2pPolicy.Decision.Blocked)
        assertEquals(
            I2pPolicy.BlockReason.EMPTY_OR_SEARCH_QUERY,
            (decision as I2pPolicy.Decision.Blocked).reason
        )
    }

    @Test
    fun `blocks clearnet domains and ip addresses`() {
        val blockedInputs = listOf(
            "google.com",
            "https://duckduckgo.com/?q=test",
            "http://example.org",
            "http://example.com.",
            "1.1.1.1",
            "http://8.8.8.8/dns-query",
            "http://192.168.1.1",
            "http://[::1]/"
        )

        for (target in blockedInputs) {
            val decision = I2pPolicy.normalizeUserInput(target, defaultConfig)
            assertTrue("Expected blocked for $target", decision is I2pPolicy.Decision.Blocked)
        }
    }

    @Test
    fun `blocks unsafe schemes and userinfo spoofing`() {
        val unsafeInputs = listOf(
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "file:///etc/hosts",
            "ftp://files.i2p/pub",
            "intent://scan/#Intent;end",
            "http://stats.i2p@evil.com/",
            "stats.i2p@evil.com",
            "http://stats.i2p\\evil.com/"
        )

        for (target in unsafeInputs) {
            val decision = I2pPolicy.normalizeUserInput(target, defaultConfig)
            assertTrue("Expected blocked for $target", decision is I2pPolicy.Decision.Blocked)
        }
    }

    @Test
    fun `router console blocked by default and strictly scoped when enabled`() {
        assertTrue(I2pPolicy.normalizeUserInput("127.0.0.1:7070", defaultConfig) is I2pPolicy.Decision.Blocked)

        val enabledConfig = I2pPolicy.PolicyConfig(
            allowRouterConsole = true,
            routerConsoleHost = "127.0.0.1",
            routerConsolePort = 7070
        )

        assertEquals(
            I2pPolicy.Decision.Allowed("http://127.0.0.1:7070/"),
            I2pPolicy.normalizeUserInput("127.0.0.1:7070", enabledConfig)
        )
        assertTrue(I2pPolicy.normalizeUserInput("127.0.0.1:8080", enabledConfig) is I2pPolicy.Decision.Blocked)
        assertTrue(I2pPolicy.normalizeUserInput("https://127.0.0.1:7070", enabledConfig) is I2pPolicy.Decision.Blocked)
        assertTrue(I2pPolicy.normalizeUserInput("localhost:7070", enabledConfig) is I2pPolicy.Decision.Blocked)
        assertFalse(I2pPolicy.isLoopbackHost("192.168.1.1"))
    }

    @Test
    fun `offline blocked html escapes untrusted target`() {
        val html = LocalHtmlPages.buildBlockedUrlHtml("http://evil.com/<script>", "Blocked")
        assertTrue(html.contains("&lt;script&gt;"))
        assertFalse(html.contains("<script>"))
    }
}
