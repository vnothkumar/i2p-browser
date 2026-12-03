#!/usr/bin/env bash
set -euo pipefail

# Applies the minimal I2P-only configuration, WebExtension guard, and policy
# files onto an upstream Mozilla Focus or Fenix Android source directory.
#
# Usage:
#   ./apply-patch.sh /path/to/mozilla-source/mobile/android/focus-android
#   ./apply-patch.sh /path/to/mozilla-source/mobile/android/fenix

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TARGET_DIR="${1:-}"

if [[ -z "$TARGET_DIR" ]]; then
  echo "Usage: $0 <path-to-focus-android-or-fenix-dir>" >&2
  exit 1
fi

APP_MAIN="${TARGET_DIR}/app/src/main"
if [[ ! -d "$APP_MAIN" ]]; then
  echo "ERROR: Could not find ${APP_MAIN}. Pass the focus-android or fenix root directory." >&2
  exit 1
fi

echo "Installing i2p_guard WebExtension into ${APP_MAIN}/assets/i2p_guard ..."
mkdir -p "${APP_MAIN}/assets/i2p_guard"
cp "${SCRIPT_DIR}/assets/i2p_guard/manifest.json" "${APP_MAIN}/assets/i2p_guard/manifest.json"
cp "${SCRIPT_DIR}/assets/i2p_guard/background.js" "${APP_MAIN}/assets/i2p_guard/background.js"

echo "Installing org.mozilla.i2p Kotlin patch files into ${APP_MAIN}/java/org/mozilla/i2p ..."
mkdir -p "${APP_MAIN}/java/org/mozilla/i2p"
cp "${SCRIPT_DIR}/patches/"*.kt "${APP_MAIN}/java/org/mozilla/i2p/"

MANIFEST="${APP_MAIN}/AndroidManifest.xml"
if [[ -f "$MANIFEST" ]] && ! grep -q 'android:usesCleartextTraffic="true"' "$MANIFEST"; then
  python3 - "$MANIFEST" <<'PYEOF'
import sys
path = sys.argv[1]
with open(path, "r", encoding="utf-8") as f:
    text = f.read()
if 'android:usesCleartextTraffic=' not in text:
    text = text.replace("<application", '<application\n        android:usesCleartextTraffic="true"', 1)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print(f"Updated {path} with android:usesCleartextTraffic=\"true\"")
PYEOF
fi

echo ""
echo "Patch files installed cleanly."
echo "Next manual wiring steps (2 small hooks in your fork):"
echo "  1) In GeckoProvider.kt: call org.mozilla.i2p.I2pGeckoConfig.applyToBuilder(context, builder)"
echo "     before GeckoRuntime.create(...), and I2pGeckoConfig.installGuardExtension(runtime) after."
echo "  2) In AppRequestInterceptor.kt / FocusRequestInterceptor.kt: wrap with"
echo "     org.mozilla.i2p.I2pRequestInterceptorWrapper(originalInterceptor)."
echo "  3) In toolbar search handling: pass raw input through org.mozilla.i2p.I2pPolicy.normalizeUserInput(...)"
echo "     instead of falling back to a search engine."
