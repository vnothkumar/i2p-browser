"use strict";

/**
 * Built-in GeckoView WebExtension enforcing fail-closed I2P-only subresource
 * and proxy rules at the Gecko network layer.
 */
let policy = {
  proxyHost: "127.0.0.1",
  proxyPort: 4444,
  allowRouterConsole: false,
  routerConsoleHost: "127.0.0.1",
  routerConsolePort: 7070
};

function isLoopback(host) {
  return host === "127.0.0.1" || host === "localhost" || host === "[::1]" || host === "::1";
}

function isValidI2pHostname(host) {
  if (!host || host.length > 253) return false;
  const lower = host.toLowerCase();
  if (!lower.endsWith(".i2p")) return false;
  const labels = lower.split(".");
  if (labels.length < 2) return false;
  const labelRe = /^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/;
  return labels.every((l) => labelRe.test(l));
}

function isAllowedRouterConsoleUrl(parsedUrl) {
  if (!policy.allowRouterConsole) return false;
  if (parsedUrl.protocol !== "http:") return false;
  const host = (parsedUrl.hostname || "").toLowerCase();
  const configuredHost = (policy.routerConsoleHost || "").toLowerCase();
  if (!isLoopback(configuredHost) || host !== configuredHost) return false;
  const port = parsedUrl.port ? parseInt(parsedUrl.port, 10) : 80;
  return port === policy.routerConsolePort;
}

function isAllowedRequestUrl(rawUrl) {
  if (!rawUrl) return false;
  let parsed;
  try {
    parsed = new URL(rawUrl);
  } catch (_e) {
    return false;
  }

  const proto = parsed.protocol;
  // Local/inline non-network schemes (top-level data: navigations are blocked in NavigationDelegate).
  if (proto === "about:" || proto === "resource:" || proto === "moz-extension:" || proto === "data:" || proto === "blob:") {
    return true;
  }

  if (proto !== "http:" && proto !== "https:" && proto !== "ws:" && proto !== "wss:") {
    return false;
  }

  // Reject userinfo (@) to prevent authority confusion.
  if (parsed.username || parsed.password) {
    return false;
  }

  const host = (parsed.hostname || "").toLowerCase();
  if (isValidI2pHostname(host)) {
    return true;
  }

  return isAllowedRouterConsoleUrl(parsed);
}

// 1. Block every non-.i2p navigation or subresource (img, script, fetch, xhr, iframe, ws).
browser.webRequest.onBeforeRequest.addListener(
  (details) => {
    if (!isAllowedRequestUrl(details.url)) {
      return { cancel: true };
    }
    return {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

// 2. Enforce I2P HTTP proxy routing dynamically (and fail closed if any non-.i2p slips through).
if (browser.proxy && browser.proxy.onRequest) {
  browser.proxy.onRequest.addListener(
    (requestInfo) => {
      let parsed;
      try {
        parsed = new URL(requestInfo.url);
      } catch (_e) {
        return { type: "http", host: "127.0.0.1", port: 0 };
      }

      if (isAllowedRouterConsoleUrl(parsed)) {
        return { type: "direct" };
      }

      if (isValidI2pHostname((parsed.hostname || "").toLowerCase())) {
        return {
          type: "http",
          host: policy.proxyHost,
          port: policy.proxyPort,
          proxyDNS: true
        };
      }

      // Fail closed to an unbound loopback port; never allow direct clearnet fallback.
      return { type: "http", host: "127.0.0.1", port: 0 };
    },
    { urls: ["<all_urls>"] }
  );
}

// 3. Receive live proxy/router-console policy updates from native Android code.
try {
  const port = browser.runtime.connectNative("i2pGuard");
  port.onMessage.addListener((msg) => {
    if (msg && typeof msg === "object") {
      if (typeof msg.proxyHost === "string" && msg.proxyHost.length > 0) {
        policy.proxyHost = msg.proxyHost;
      }
      if (typeof msg.proxyPort === "number" && msg.proxyPort >= 1 && msg.proxyPort <= 65535) {
        policy.proxyPort = msg.proxyPort;
      }
      if (typeof msg.allowRouterConsole === "boolean") {
        policy.allowRouterConsole = msg.allowRouterConsole;
      }
      if (typeof msg.routerConsoleHost === "string" && msg.routerConsoleHost.length > 0) {
        policy.routerConsoleHost = msg.routerConsoleHost;
      }
      if (typeof msg.routerConsolePort === "number" && msg.routerConsolePort >= 1 && msg.routerConsolePort <= 65535) {
        policy.routerConsolePort = msg.routerConsolePort;
      }
    }
  });
} catch (_e) {
  // Default fail-closed policy remains active.
}
