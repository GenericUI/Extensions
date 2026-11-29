# `:extensions:ui:webviewdevtools` — Chrome DevTools Inspector for `WebView`

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**WebView (`webview.md`)**](webview.md) · [**GPU Process (`gpuprocess.md`)**](gpuprocess.md) · [**Root Extensions Guide (`../../docs/extensions.md`)**](../../docs/extensions.md)

`:extensions:ui:webviewdevtools` (`com.nexustools.genericui.ext.webviewdevtools`) provides a pure-GenericUI Chrome DevTools-style inspector bound to any [`WebView`](webview.md) instance, supporting inline `RIGHT`/`BOTTOM` docking, `DETACHED_WINDOW` undocking, live DOM inspection, console REPL, network waterfall inspection, script sources, storage/cookie editing, and performance/memory telemetry.

---

## 1. Built-In DevTools Panels (`DevToolsPanelTab` & `ui/`)

| Panel Class | `DevToolsPanelTab` | Capabilities |
| :--- | :--- | :--- |
| **`DevToolsElementsPanel`** | `ELEMENTS` | Live DOM tree (`DevToolsDomNodeSnapshot`), node picker (`Inspect`), box-model metrics (`DevToolsBoxModelSnapshot`), matched & inline CSS editing (`applyInlineStyleEdit`), and forced pseudo-states (`forcePseudoStates`). |
| **`DevToolsConsolePanel`** | `CONSOLE` | Console log stream (`Runtime.consoleAPICalled`, `Runtime.exceptionThrown`) and interactive JavaScript REPL (`evaluateConsoleExpression`). |
| **`DevToolsNetworkPanel`** | `NETWORK` | Request/response waterfall (`DevToolsNetworkEntry` with DNS/connect/TLS/TTFB/download timings), response bodies (`loadNetworkBody`), and cache toggle (`setNetworkCacheDisabled`). |
| **`DevToolsSourcesPanel`** | `SOURCES` | Parsed script list (`Debugger.scriptParsed`, `DevToolsSourceEntry`) and source viewer (`loadSourceText`). |
| **`DevToolsApplicationPanel`** | `APPLICATION` | RFC 6265 cookies (`DevToolsCookieEntry`), `localStorage`, and `sessionStorage` inspection (`DevToolsStorageEntry`). |
| **`DevToolsPerformancePanel`** | `PERFORMANCE` | Frame timing (`fps`, `layoutMs`, `paintMs`, `compositeMs`), DOM/CSS counts, **Memory / Heap & NJS Cache metrics** (`jsHeapBytes`, `njsL1Hits`, `njsL2Hits`), and `-gpu` subprocess telemetry (`gpuActive`, `gpuMode`, `gpuBackend`, `gpuAdapter`, `gpuVramBytes`, `gpuRestartCount`). |

---

## 2. Gradle Plugin Configuration (`webViewDevTools { ... }` / `devtools { ... }`)

```kotlin
genericui {
    extensions {
        webView()
        webViewDevTools {
            defaultDockMode = "RIGHT"           // RIGHT, BOTTOM, DETACHED_WINDOW, HIDDEN
            enableInspectContextMenu = true
        }
    }
}
```

---

## 3. Core API (`com.nexustools.genericui.ext.webviewdevtools`)

- **`WebViewDevToolsController`**: Stateful session controller bound to a `WebView` (`attach()`, `detach()`, `selectNode(nodeId)`, `setInspectMode(enabled)`, `evaluateConsoleExpression(...)`, `refreshAll()`, `dispose()`). Preserves console/network/source history across dock/undock transitions.
- **`WebViewDevToolsFragment`**: Pure GenericUI `Fragment` hosting the toolbar (`Inspect`, dock dropdown, close) and `TabContainer` over all panels.
- **`WebViewDevToolsHost`**: Coordinates docking (`DevToolsDockMode.RIGHT`, `BOTTOM`, `DETACHED_WINDOW`, `HIDDEN`) alongside a `WebView`.
- **`DevToolsProtocolClient`**: CDP-compatible protocol client speaking to `WebViewDevToolsAgent` inside the desktop `-wv` worker.
