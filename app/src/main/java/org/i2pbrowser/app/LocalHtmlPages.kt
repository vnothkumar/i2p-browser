package org.i2pbrowser.app

import android.util.Base64
import java.nio.charset.StandardCharsets

/**
 * Generates clean, self-contained offline HTML error/status pages for fail-closed states.
 * Never loads external fonts, styles, scripts, or images.
 */
object LocalHtmlPages {

    fun buildBlockedUrlHtml(target: String, reasonMessage: String): String {
        val safeTarget = escapeHtml(target)
        val safeReason = escapeHtml(reasonMessage)
        return wrapHtml(
            title = "Blocked — I2P-Only Policy",
            badge = "BLOCKED (FAIL-CLOSED)",
            badgeColor = "#b91c1c",
            heading = "Non-I2P or Unsafe Request Blocked",
            bodyHtml = """
                <p><strong>Target:</strong> <code>$safeTarget</code></p>
                <p>$safeReason</p>
                <div class="box">
                  <strong>I2P-Only Browser Policy:</strong>
                  <ul>
                    <li>Only <code>.i2p</code> and <code>.b32.i2p</code> destinations are permitted.</li>
                    <li>Clearnet domains, direct IPs, and search engine fallbacks are strictly disabled.</li>
                    <li>If you need your router console, enable it explicitly in Settings.</li>
                  </ul>
                </div>
            """.trimIndent()
        )
    }

    fun buildProxyUnreachableHtml(
        failedUri: String,
        proxyHost: String,
        proxyPort: Int,
        errorDetail: String
    ): String {
        val safeUri = escapeHtml(failedUri)
        val safeProxy = escapeHtml("$proxyHost:$proxyPort")
        val safeDetail = escapeHtml(errorDetail)
        return wrapHtml(
            title = "I2P Proxy Unreachable",
            badge = "PROXY UNREACHABLE",
            badgeColor = "#b45309",
            heading = "External I2P Router Proxy Not Reachable",
            bodyHtml = """
                <p>Could not connect to the external I2P HTTP proxy at <code>$safeProxy</code> while requesting <code>$safeUri</code>.</p>
                <p class="muted">Detail: $safeDetail</p>
                <div class="box">
                  <strong>How to resolve:</strong>
                  <ul>
                    <li>Start your external I2P router app (e.g., <em>I2P for Android</em> or <em>i2pd</em>) and wait for its HTTP proxy tunnel to initialize.</li>
                    <li>Verify the HTTP proxy is listening on <code>$safeProxy</code>, or update the proxy host/port in Settings.</li>
                    <li><strong>Fail-closed guarantee:</strong> This browser will never bypass the proxy or fall back to clearnet.</li>
                  </ul>
                </div>
            """.trimIndent()
        )
    }

    fun buildLoadErrorHtml(failedUri: String, errorDetail: String): String {
        val safeUri = escapeHtml(failedUri)
        val safeDetail = escapeHtml(errorDetail)
        return wrapHtml(
            title = "Eepsite Load Error",
            badge = "LOAD ERROR",
            badgeColor = "#374151",
            heading = "Unable to Load I2P Destination",
            bodyHtml = """
                <p><strong>Destination:</strong> <code>$safeUri</code></p>
                <p>$safeDetail</p>
                <p class="muted">I2P tunnels can take 1–3 minutes after router startup to build, or the eepsite may currently be offline.</p>
            """.trimIndent()
        )
    }

    fun toBase64DataUri(html: String): String {
        val encoded = Base64.encodeToString(html.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        return "data:text/html;charset=utf-8;base64,$encoded"
    }

    private fun wrapHtml(
        title: String,
        badge: String,
        badgeColor: String,
        heading: String,
        bodyHtml: String
    ): String {
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>${escapeHtml(title)}</title>
              <style>
                :root { color-scheme: dark light; }
                body {
                  font-family: system-ui, -apple-system, sans-serif;
                  margin: 0;
                  padding: 24px 18px;
                  background: #0f172a;
                  color: #e2e8f0;
                  line-height: 1.5;
                }
                .card {
                  max-width: 640px;
                  margin: 24px auto;
                  padding: 20px;
                  background: #1e293b;
                  border: 1px solid #334155;
                  border-radius: 12px;
                }
                .badge {
                  display: inline-block;
                  padding: 4px 10px;
                  border-radius: 999px;
                  background: $badgeColor;
                  color: #ffffff;
                  font-size: 12px;
                  font-weight: 700;
                  letter-spacing: 0.04em;
                }
                h1 { font-size: 20px; margin: 14px 0 10px; color: #f8fafc; }
                p { margin: 8px 0; word-break: break-word; }
                .muted { color: #94a3b8; font-size: 13px; }
                .box {
                  margin-top: 16px;
                  padding: 12px 14px;
                  background: #0f172a;
                  border-radius: 8px;
                  border: 1px solid #334155;
                  font-size: 14px;
                }
                ul { margin: 8px 0 0 18px; padding: 0; }
                li { margin: 6px 0; }
                code {
                  font-family: monospace;
                  background: #0b1220;
                  padding: 2px 5px;
                  border-radius: 4px;
                  color: #93c5fd;
                }
              </style>
            </head>
            <body>
              <div class="card">
                <span class="badge">$badge</span>
                <h1>${escapeHtml(heading)}</h1>
                $bodyHtml
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '&' -> sb.append("&amp;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
