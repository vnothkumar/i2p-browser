# Firefox / Focus for Android — I2P-Only Patch Kit

A minimal, fail-closed patch kit that turns an upstream Mozilla **Focus for Android** (`mobile/android/focus-android`) or **Firefox for Android / Fenix** (`mobile/android/fenix`) source checkout into an **I2P-only** browser routed exclusively through an external I2P router proxy (`127.0.0.1:4444` by default).

## What Is Included

- **[apply-patch.sh](apply-patch.sh)** — Copies the WebExtension and Kotlin patch files into `app/src/main/` and enables `android:usesCleartextTraffic="true"` in `AndroidManifest.xml` for `http://*.i2p` over the local proxy.
- **[assets/i2p_guard/](assets/i2p_guard/manifest.json)** — Built-in GeckoView WebExtension (`webRequest.onBeforeRequest` + `proxy.onRequest`) that cancels all non-`.i2p` subresources (`<img>`, `<script>`, `fetch()`, `<iframe>`, WebSockets) and enforces `127.0.0.1:4444` proxying inside Gecko.
- **[patches/I2pGeckoConfig.kt](patches/I2pGeckoConfig.kt)** — Writes `geckoview-i2p-config.yaml` via `configFilePath(...)` (works in debug and release builds): sets manual HTTP/SSL proxy `127.0.0.1:4444`, disables DNS prefetch, DoH/TRR (`network.trr.mode: 5`), WebRTC (`media.peerconnection.enabled: false`), telemetry, Safe Browsing, and keeps `dom.security.https_only_mode: false` for `http://*.i2p` eepsites.
- **[patches/I2pPolicy.kt](patches/I2pPolicy.kt)** — Strict `.i2p` / `.b32.i2p` validator and `http://` normalizer with zero search-engine fallback.
- **[patches/I2pRequestInterceptorWrapper.kt](patches/I2pRequestInterceptorWrapper.kt)** & **[patches/LocalHtmlPages.kt](patches/LocalHtmlPages.kt)** — Drop-in `RequestInterceptor` wrapper returning self-contained offline HTML error pages for blocked clearnet/search requests.
- **[tests/](tests/src/test/kotlin/org/mozilla/i2p/I2pPolicyTest.kt)** — Pure-JVM unit tests verifying `I2pPolicy` and `LocalHtmlPages`.

## Applying the Patch to Mozilla Source

1. Clone Mozilla's source tree (e.g., `mozilla-firefox/firefox` or an existing `focus-android` / `fenix` checkout) and bootstrap with `./mach bootstrap`.
2. Run:
   ```bash
   ./apply-patch.sh /path/to/mozilla/mobile/android/focus-android
   # or:
   ./apply-patch.sh /path/to/mozilla/mobile/android/fenix
   ```
3. Wire the two hooks in your fork:
   - In **`GeckoProvider.kt`**: call `org.mozilla.i2p.I2pGeckoConfig.applyToBuilder(context, builder)` before `GeckoRuntime.create(...)` and `org.mozilla.i2p.I2pGeckoConfig.installGuardExtension(runtime)` right after.
   - In **`FocusRequestInterceptor.kt` / `AppRequestInterceptor.kt`**: wrap the existing `RequestInterceptor` with `org.mozilla.i2p.I2pRequestInterceptorWrapper(originalInterceptor)`.
   - In toolbar search handling: run raw user input through `org.mozilla.i2p.I2pPolicy.normalizeUserInput(input)` instead of falling back to a search engine.
4. Build with Mozilla's toolchain (`./mach gradle focus:assembleDebug` or `./mach gradle fenix:assembleDebug`).

## Connecting an External I2P Router

1. Install and start **I2P for Android** or **i2pd** on the device with its HTTP proxy listening on `127.0.0.1:4444`.
2. Wait 1–3 minutes for tunnels to build, then open a `.i2p` or `.b32.i2p` destination.
