# I2P-Only Browser (Android / GeckoView)

A minimal, privacy-hardened Android browser built on Mozilla **GeckoView** that routes exclusively through an external I2P router HTTP proxy (`127.0.0.1:4444` by default) and enforces strict `.i2p`-only fail-closed isolation.

## Key Security & Privacy Properties

- **No Embedded I2P Router:** Connects to an external I2P router already running on the device (such as *I2P for Android* or *i2pd*) at `127.0.0.1:4444` (configurable in Settings).
- **Strict `.i2p`-Only Enforcement (Defense in Depth):**
  1. `I2pPolicy` normalizes bare `.i2p` / single-label hostnames to `http://*.i2p` and rejects search queries, clearnet domains, direct IPs, userinfo `@` spoofing, and unsafe URI schemes (`javascript:`, `data:`, `file:`, `intent:`, `ftp:`).
  2. `GeckoSession.NavigationDelegate` intercepts top-level navigations, redirects, and new-window requests, failing closed with a local offline error page.
  3. A built-in GeckoView WebExtension (`assets/i2p_guard/`) uses `browser.webRequest.onBeforeRequest` (`blocking`) and `browser.proxy.onRequest` to cancel non-`.i2p` subresources (`<img>`, `<script>`, `fetch()`, `<iframe>`, WebSockets) before any packet or DNS query leaves Gecko.
  4. `geckoview-config.yaml` (passed via `configFilePath` for both debug and release builds) configures manual HTTP/HTTPS proxying (`network.proxy.type: 1`), disables DNS prefetch, disables DoH/TRR (`network.trr.mode: 5`), disables WebRTC (`media.peerconnection.enabled: false`), disables telemetry/experiments/Safe Browsing, and keeps `dom.security.https_only_mode: false` so standard `http://*.i2p` eepsites load normally.
- **No Search Engine, No Remote Home Page:** Launches in a neutral `about:blank` state with offline local-only `.i2p` autocomplete.
- **Private Session Isolation:** Every session runs with `usePrivateMode(true)`, `useTrackingProtection(true)`, First-Party Isolation, and one-tap session/data wipe (`StorageController.clearData`).

## Connecting an External I2P Router (`127.0.0.1:4444`)

1. Install and start an external Android I2P router (e.g., **I2P for Android** or **i2pd**).
2. Ensure its **HTTP Proxy** tunnel is active on `127.0.0.1` port `4444` (the standard I2P HTTP proxy port).
3. Wait 1–3 minutes for your external router to integrate into the I2P network and build client tunnels.
4. Open **I2P-Only Browser** and type a destination such as `stats.i2p` or a `.b32.i2p` address — `http://` is added automatically.
5. *(Optional)* If you use a non-default proxy port or want access to your local router console (e.g., `127.0.0.1:7070`), open the **Settings** icon in the top-right bar.

## Building in GitHub Actions CI

The repository is configured to build reproducibly in `.github/workflows/android.yml` with zero local setup required:

1. Push to `main` / `master` or open a Pull Request (or trigger **Android CI** manually via `workflow_dispatch`).
2. CI installs **JDK 17** (Temurin) and **Gradle 8.10.2**, runs unit tests (`testDebugUnitTest`), and builds:
   - Per-ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`) and universal Debug APKs (`assembleDebug`)
   - Release APKs (`assembleRelease`)
   - Release AAB (`bundleRelease`)
3. **Optional Release Signing:** Add repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` in GitHub Settings → Secrets and variables → Actions. If omitted, CI produces unsigned release artifacts cleanly.
