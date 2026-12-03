package org.mozilla.i2p

/**
 * Self-contained offline HTML error pages for blocked clearnet requests and unreachable
 * external I2P router proxies. Never loads external resources.
 */
object LocalHtmlPages {

    fun buildBlockedUrlHtml(target: String, reasonMessage: String): String {
        val safeTarget = escapeHtml(target)
        val safeReason = escapeHtml(reasonMessage)
        return wrapHtml(
            title = "Blocked — I2P-Only Policy",
            badge = "BLOCKED (FAIL-CLOSED)",
            badgeColor = "#c50042",
            heading = "Non-I2P or Unsafe Request Blocked",
            bodyHtml = """
                <p><strong>Target:</strong> <code>$safeTarget</code></p>
                <p>$safeReason</p>
                <div class="box">
                  <strong>I2P-Only Policy:</strong>
                  <ul>
                    <li>Only <code>.i2p</code> and <code>.b32.i2p</code> destinations are permitted.</li>
                    <li>Clearnet domains, direct IPs, and search engine fallbacks are strictly disabled.</li>
                  </ul>
                </div>
            """.trimIndent()
        )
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
                :root { color-scheme: light dark; }
                body {
                  font-family: system-ui, -apple-system, sans-serif;
                  margin: 0;
                  padding: 24px 18px;
                  background: #f9f9fb;
                  color: #15141a;
                  line-height: 1.5;
                }
                .card {
                  max-width: 640px;
                  margin: 20px auto;
                  padding: 22px;
                  background: #ffffff;
                  border: 1px solid #e0e0e6;
                  border-radius: 10px;
                }
                .badge {
                  display: inline-block;
                  padding: 4px 10px;
                  border-radius: 4px;
                  background: $badgeColor;
                  color: #ffffff;
                  font-size: 11px;
                  font-weight: 700;
                  letter-spacing: 0.04em;
                }
                h1 { font-size: 20px; margin: 14px 0 10px; }
                p { margin: 8px 0; word-break: break-word; }
                .box {
                  margin-top: 16px;
                  padding: 12px 14px;
                  background: #f0f0f4;
                  border-radius: 6px;
                  border: 1px solid #e0e0e6;
                  font-size: 14px;
                }
                ul { margin: 8px 0 0 18px; padding: 0; }
                li { margin: 6px 0; }
                code {
                  font-family: monospace;
                  background: #e0e0e6;
                  padding: 2px 5px;
                  border-radius: 4px;
                }
                @media (prefers-color-scheme: dark) {
                  body { background: #1c1b22; color: #fbfbfe; }
                  .card { background: #2b2a33; border-color: #3a3944; }
                  .box { background: #1c1b22; border-color: #3a3944; }
                  code { background: #1c1b22; color: #00b3f4; }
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
