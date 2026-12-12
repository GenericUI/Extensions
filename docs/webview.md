# `:extensions:ui:webview` & `:extensions:ui:webview:dsl` — Modular Hybrid Subprocess WebView (`Alien + Stylesheet + Canvas2D + Plugin Companions + :NJS` on Desktop; Native on Mobile & Web)

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**Extensions Index (`../README.md`)**](../README.md) · [**Root Extensions Guide (`../../docs/extensions.md`)**](../../docs/extensions.md) · [**Source Sets (`../../docs/sourcesets.md`)**](../../docs/sourcesets.md) · [**Backends (`../../docs/backends.md`)**](../../docs/backends.md) · [**Gradle Plugin (`../../docs/gradle-plugin.md`)**](../../docs/gradle-plugin.md)

`:extensions:ui:webview` (`com.nexustools.genericui.ext.webview`) is a **lightweight, modular Single Consolidated KMP Project** providing the cross-platform **`WebView`** component (`webViewExt` / `webView` in `:extensions:ui:webview:dsl`) with URL and HTML loading, navigation history, JavaScript evaluation, bidirectional host $\leftrightarrow$ guest communication functions, Kotlin-driven `ThemeMode` propagation, console/error hooks, and web messaging.

> [!IMPORTANT]
> **Platform Engine Architecture**:
> - **Desktop (`:windows`, `:macos`, `:gtk`, `:kde`, `:swing`) — Lightweight Core + Modular `WebViewFeaturePlugin` Companions + Isolated `:NJS` Worker (`WebViewEngineType.ALIEN_NJS`)**:
>   - Base `:extensions:ui:webview` depends only on `:common`, `:extensions:ui:alien`, `:extensions:graphics:canvas2d` (`+ :alien`), `knode:extensions:{ipc,binarycodecs,htmlparser}`, `knode:modules:{fs,http,https,fetch}`, and [**`:NJS` (`../../lib/NJS/README.md`)**](../../lib/NJS/README.md) (ES2020+ runtime with [AsmJit/SLJIT Native JIT (`../../lib/NJS/docs/native-jit.md`)](../../lib/NJS/docs/native-jit.md) on Kotlin/Native, and [`javax.tools.JavaCompiler` JVM bytecode compilation (`../../lib/NJS/docs/jvm-compiler.md`)](../../lib/NJS/docs/jvm-compiler.md) via `JavaTranspiler` on JVM/Swing).
>   - Runs HTML/DOM layout (CSS L4, Shadow DOM, SDF box-shadows, HTTP `WebCookieJar` persistence) and compositing inside an **isolated per-instance OS subprocess** with core always-on/default capabilities (`canvas2d`, `storage`, `shadowDom`, `iframes`, `workers`), default-enabled `enableSvg` and `enableGpuProcess` (`-gpu` Chromium parity), and **18 modular `:webview` companion plugins** wired dynamically through `WebViewFeaturePlugin` / `WebViewFeaturePluginRegistry` only when enabled.
>   - Communicates cleanly over [**`knode:extensions:ipc`**](../../lib/knode/ARCHITECTURE.md) backed by **`knode:extensions:binarycodecs`** (`IpcPacket` + raw `TYPE_BYTES` dirty RGBA framebuffer tiles)—eliminating browser memory bloat in the main UI process, enabling [Chrome DevTools inspection (`webviewdevtools`)](webviewdevtools.md), and preventing single-tab crashes or infinite guest scripts from hanging the host app.
>   - **Native Desktop (`windows`, `macos`, `gtk`, `kde`)** spawns a dedicated `${baseName}-wv` (`${baseName}-wv.exe` on Windows; macOS helper bundle executable) contributed by [`WebViewExtensionContributor`](../../gradle-plugin/src/main/kotlin/com/nexustools/genericui/plugin/spi/WebViewExtensionContributor.kt) entering `WebViewWorkerMain.main(args)`.
>   - **Desktop JVM (`swing`)** spawns a child JVM process running `<genPkg>.GeneratedSwingWebViewWorkerMain` packaged directly inside the main application JAR (entering `WebViewWorkerMain.main(args)`).
> - **Mobile (`:android`, `:ios`)**: Uses native OS platform WebViews — **`android.webkit.WebView`** (`WebViewEngineType.ANDROID_WEBVIEW`) on Android and Apple **`WKWebView`** (`WebViewEngineType.APPLE_WKWEBVIEW`) on iOS/iPadOS — and **never links or executes `:NJS`**, `:extensions:ui:alien`, or desktop IPC subprocesses.
> - **Web (`:web`)**: Uses a sandboxed browser **`<iframe>`** (`WebNativeIframeWebViewImpl`, `WebViewEngineType.WEB_IFRAME`) — **never links `:NJS`** and obeys standard browser cross-origin security policies (`Same-Origin Policy`, `X-Frame-Options`, `Content-Security-Policy: frame-ancestors`).

---

## 1. Source-Set, Subprocess, & `WebViewFeaturePlugin` Matrix

```mermaid
flowchart TD
    WebViewCommon["commonMain<br/>(WebView, WebViewConfig, WebViewCapabilities, WebViewThemeResolver, WebViewEngineType, WebViewExtension, WebCookieJar)"]
    HostDesktop["Desktop Host Process (:windows, :macos, :gtk, :kde, :swing)<br/>DesktopAlienNjsWebViewImpl / SwingAlienNjsWebViewImpl + WebViewSwingPanel"]
    PluginRegistry["WebViewFeaturePluginRegistry<br/>(18 Modular :webview Companions — e.g. svg:webview, canvas3d:webview, media:webview, webview:websockets, notifications:webview, ...)"]
    WorkerSubprocess["Isolated WebView Subprocess (${baseName}-wv / GeneratedSwingWebViewWorkerMain)<br/>Alien + Stylesheet Engine + canvas2d:alien + Active WebViewFeaturePlugins + :NJS (ES2020+)"]
    IpcChannel["knode:extensions:ipc + knode:extensions:binarycodecs<br/>(IpcPacket + TYPE_BYTES Dirty RGBA Tiles + Plugin Host/Worker Bridge)"]
    MobileTargets["androidMain / iosMain<br/>(android.webkit.WebView / Apple WKWebView)"]
    WebEngine["webMain<br/>(Sandboxed HTML5 &lt;iframe&gt; via WebNativeIframeWebViewImpl)"]
    WebViewDsl[":extensions:ui:webview:dsl<br/>(webViewExt, webView)"]
    DevTools[":extensions:ui:webviewdevtools<br/>(Elements / Console / Network / Sources / Application / Performance / Memory)"]

    HostDesktop <--> IpcChannel
    IpcChannel <--> WorkerSubprocess
    PluginRegistry --> HostDesktop & WorkerSubprocess
    HostDesktop --> WebViewCommon
    HostDesktop -.-> DevTools
    MobileTargets --> WebViewCommon
    WebEngine --> WebViewCommon
    WebViewDsl --> WebViewCommon
```

| Target Backend | Source Set | Rendering & Layout Engine | JavaScript Runtime | `WebViewEngineType` |
| :--- | :--- | :--- | :--- | :--- |
| **Windows (`:windows`)** | `nativeDesktopMain` + `mingwMain` | `DesktopAlienNjsWebViewImpl` $\leftrightarrow$ isolated `${baseName}-wv.exe` worker (`Alien` CSS L4/Shadow DOM/SDF + `:system` stylesheet/layout + `canvas2d:alien` + active `WebViewFeaturePlugin`s) streaming dirty RGBA tiles over `knode:extensions:ipc` (Named Pipes) | `:NJS` ES2020+ AsmJit / SLJIT Native x86_64 JIT | `ALIEN_NJS` |
| **macOS (`:macos`)** | `nativeDesktopMain` + `macosMain` | `DesktopAlienNjsWebViewImpl` $\leftrightarrow$ isolated `${baseName}-wv` helper worker (`Alien` CSS L4/Shadow DOM/SDF + `:system` stylesheet/layout + active `WebViewFeaturePlugin`s) over `knode:extensions:ipc` (`AF_UNIX` / XPC) | `:NJS` ES2020+ AsmJit / SLJIT Native ARM64 JIT | `ALIEN_NJS` |
| **Linux GTK4 (`:gtk`) & KDE (`:kde`)** | `nativeDesktopMain` + `linuxMain` | `DesktopAlienNjsWebViewImpl` $\leftrightarrow$ isolated `${baseName}-wv` worker (`Alien` CSS L4/Shadow DOM/SDF + `:system` stylesheet/layout + active `WebViewFeaturePlugin`s) over `knode:extensions:ipc` (`AF_UNIX`) | `:NJS` ES2020+ AsmJit / SLJIT Native JIT | `ALIEN_NJS` |
| **Desktop JVM (`:swing`)** | `jvmMain` | `SwingAlienNjsWebViewImpl` + `WebViewSwingPanel` $\leftrightarrow$ isolated child JVM running `<genPkg>.GeneratedSwingWebViewWorkerMain` (`Alien` CSS L4/Shadow DOM/SDF + `:system` stylesheet/layout + active `WebViewFeaturePlugin`s) over `knode:extensions:ipc` | `:NJS` ES2020+ `JavaCompiler` JVM Bytecode (`JavaTranspiler`) | `ALIEN_NJS` |
| **Android (`:android`)** | `androidMain` | Native `android.webkit.WebView` (`AndroidNativeWebViewImpl`) | Android System WebView JS *(Never `:NJS`)* | `ANDROID_WEBVIEW` |
| **iOS & iPadOS (`:ios`)** | `iosMain` | Native Apple `WKWebView` (`IosNativeWebViewImpl`) | Apple JavaScriptCore *(Never `:NJS`)* | `APPLE_WKWEBVIEW` |
| **Web (`:web`)** | `webMain` | Sandboxed HTML5 `<iframe>` (`WebNativeIframeWebViewImpl`) | Host Browser JS Engine *(Never `:NJS`)* | `WEB_IFRAME` |

> [!NOTE]
> **Web (`:web`) Cross-Origin Sandboxing (`WebNativeIframeWebViewImpl`)**:
> Because `:web` mounts an HTML5 `<iframe>` inside the browser document, third-party URLs are governed by standard browser security rules:
> - Cross-origin frames cannot be arbitrarily scripted via `evaluateJavascript` or direct DOM traversal (`SecurityError`), and sites sending `X-Frame-Options: DENY/SAMEORIGIN` or restrictive `Content-Security-Policy: frame-ancestors` headers cannot be framed.
> - Same-origin URLs and inline `loadHtml(html, baseUrl)` documents (`srcdoc`) support full `evaluateJavascript`, `registerCommunicationFunction`, `postWebMessage`, and `onConsoleMessage` / `onJavaScriptError` hooks via `WebIframeDomBridge`, while cross-origin frames communicate cleanly via standard `window.postMessage` (`postWebMessage` / `onWebMessageReceived`).

---

## 2. Gradle Plugin Configuration (`webView { ... }`) & Modular `:webview` Companions

Enabling `webView()` in the [GenericUI Gradle Plugin (`../../docs/gradle-plugin.md`)](../../docs/gradle-plugin.md) configures `:extensions:ui:webview` across all active backends (plus `:extensions:ui:webview:dsl` when `dsl()` is enabled).

On **Desktop** targets (`windows`, `macos`, `gtk`, `kde`, `swing`), `webView { ... }` automatically enables `knode:extensions:ipc`, `knode:extensions:htmlparser`, `:extensions:ui:alien`, `:extensions:ui:overlay`, `:extensions:graphics:canvas2d` (`+ :alien`), `:extensions:graphics:gpuprocess` (when `enableGpuProcess = true`, default), and `:extensions:graphics:svg` (`+ :alien` + `:webview`, when `enableSvg = true`, default)—while Mobile and Web builds omit `knode:extensions:ipc` and Desktop-only worker artifacts automatically.

```kotlin
plugins {
    id("com.nexustools.genericui")
}

genericui {
    app {
        id = "com.example.browser"
        name = "Studio Browser"
        baseName = "studiobrowser"
    }
    backends {
        all()
    }
    extensions {
        dsl() // Enables :extensions:ui:dsl + :extensions:ui:webview:dsl
        webView {
            // Core & Chromium-parity flags default to true:
            enableCanvas2D = true
            enableSvg = true         // Wires :extensions:graphics:svg + :alien + :webview
            enableGpuProcess = true  // Wires :extensions:graphics:gpuprocess (-gpu subprocess)
            enableStorage = true
            enableShadowDom = true
            enableIframes = true
            enableWorkers = true

            // Optional extension-backed & DevTools features default to false:
            enableMedia = true       // Unified HTML5 <audio>/<video> + WebAudio (no separate enableWebAudio)
            enableWebGL = true       // Wires :extensions:graphics:canvas3d + :alien + :webview
            enableWebSockets = true  // Wires knode:extensions:websockets:client + :extensions:ui:webview:websockets
            enableNotifications = true
            enableGamepad = true
            enableText2Speech = true
            enableServiceWorker = true
            enablePushNotifications = true
            enableLocation = true
            enableBluetooth = true
            enableUsb = true
            enableMediaCapture = true
            enableSpeech2Text = true // Wires :extensions:media:speech2text + :webview
            enableWebRtc = true
            enableXr = true
            enableWebAuthn = true
            enablePayments = true
            enableDevTools = false
        }
    }
}
```

### Capability Defaults & Bidirectional Auto-Inclusion (`GenericUiWebViewExtensionSpec`)

[`GenericUiWebViewExtensionSpec`](../../gradle-plugin/src/main/kotlin/com/nexustools/genericui/plugin/GenericUiWebViewExtensionSpec.kt) exposes **25 `Boolean` flags** propagated by [`WebViewExtensionContributor`](../../gradle-plugin/src/main/kotlin/com/nexustools/genericui/plugin/spi/WebViewExtensionContributor.kt) into `GenericUiExtensionRegistry` (`webview.capability.*`, `webview.desktop.workerBinaryBaseName`, and `webview.swing.workerMainClass`):

1. **Core & Chromium-Parity Defaults (`true`)**: `enableCanvas2D`, `enableSvg`, `enableGpuProcess`, `enableStorage`, `enableShadowDom`, `enableIframes`, `enableWorkers`.
2. **Opt-In Extension-Backed & DevTools Flags (`false`)**: `enableMedia` (unified media + WebAudio), `enableWebGL`, `enableWebSockets`, `enableNotifications`, `enablePushNotifications`, `enableServiceWorker`, `enableGamepad`, `enableText2Speech`, `enableLocation`, `enableBluetooth`, `enableUsb`, `enableMediaCapture`, `enableSpeech2Text`, `enableWebRtc`, `enableXr`, `enableWebAuthn`, `enablePayments`, `enableDevTools`.
3. **Bidirectional Auto-Inclusion**:
   - Setting `enableX = true` inside `webView { ... }` automatically enables the underlying GenericUI extension (or `knode:extensions:websockets:client` for `enableWebSockets`) and adds its Desktop `:webview` companion module.
   - Conversely, enabling an underlying GenericUI extension (e.g., `media()`, `canvas3d()`, `notifications()`, `serviceWorker()`, `pushNotifications()`, `gamepad()`, `text2speech()`, `location()`, `bluetooth()`, `usb()`, `mediaCapture()`, `speech2text()`, `webRtc()`, `xr()`, `webAuthn()`, `payments()`) or `knode` WebSockets (`webSocket()`, `websocketsServer()`, `websocketsClient()`, `socketIoClient()`, `socketIoServer()`) alongside `webView()` automatically enables the corresponding WebView capability and `:webview` companion unless explicitly overridden (`enableX = false`).
   - Note that `:extensions:system:notifications` is OS-independent with zero `serviceworker`/`ipc` dependencies, while `:extensions:system:servicenotifications` builds atop `notifications` + `serviceworker` (auto-enabling both `enableNotifications` and `enableServiceWorker` in WebView unless explicitly set to `false`).

### Modular Desktop Feature Plugin SPI (`WebViewFeaturePlugin` & `WebViewFeaturePluginRegistry`)

Instead of bundling optional browser subsystems into `:extensions:ui:webview`, each of the **18 `:webview` companion modules** implements [`WebViewFeaturePlugin`](../../extensions/ui/webview/src/desktopCommonMain/kotlin/com/nexustools/genericui/ext/webview/desktop/plugin/WebViewFeaturePlugin.kt) and registers itself in [`WebViewFeaturePluginRegistry`](../../extensions/ui/webview/src/desktopCommonMain/kotlin/com/nexustools/genericui/ext/webview/desktop/plugin/WebViewFeaturePluginRegistry.kt) during both generated host startup (`GenericUiAppDescriptor.providerInstallers`) and generated worker startup (`mainWebViewWorker` / `GeneratedSwingWebViewWorkerMain`):

- **Worker Hooks (`WebViewWorkerPluginContext`)**: `registerAlienExtensions()`, `installWorkerApis(context)` (injecting JS globals/constructors onto `window`/DOM when `context.capabilities.*` is `true`), `createAlienNodeForElement(...)`, `createCanvasContext(...)`, `resizeCanvasBackingIfNeeded(...)`, `captureCanvasToImageBuffer(...)`, `decodeCustomImageBytes(...)`, `hasPendingAsyncWork(...)`, `disposeElementBacking(...)`, `onDocumentDisposed(...)`.
- **Host $\leftrightarrow$ Worker IPC Bridge (`WebViewHostPluginContext`)**: `handleHostPluginRequest(requestId, payload, context)`, `onHostSessionAttached(context)`, and `onHostSessionDetached(context)` route privileged host OS calls (notifications, geolocation, BLE/USB choosers, media capture, speech2text, WebRTC, WebAuthn, payments, service workers, push) cleanly between worker JS and the host desktop process over `knode:extensions:ipc`.

| Companion Module | `WebViewExtensionContributor` Flag (`optionFlagKey`) | Default | Registrar FQN Suffix |
| :--- | :--- | :--- | :--- |
| **`:extensions:graphics:svg:webview`** | `webView.enableSvg` | `true` | `ext.svg.webview.SvgWebViewExtension` |
| **`:extensions:graphics:canvas3d:webview`** | `webView.enableWebGL` | `false` | `ext.canvas3d.webview.Canvas3DWebViewExtension` |
| **`:extensions:media:media:webview`** | `webView.enableMedia` | `false` | `ext.media.webview.MediaWebViewExtension` |
| **`:extensions:ui:webview:websockets`** | `webView.enableWebSockets` | `false` | `ext.webview.websockets.WebSocketsWebViewExtension` |
| **`:extensions:system:notifications:webview`** | `webView.enableNotifications` | `false` | `ext.notifications.webview.NotificationsWebViewExtension` |
| **`:extensions:game:gamepad:webview`** | `webView.enableGamepad` | `false` | `ext.gamepad.webview.GamepadWebViewExtension` |
| **`:extensions:media:text2speech:webview`** | `webView.enableText2Speech` | `false` | `ext.text2speech.webview.Text2SpeechWebViewExtension` |
| **`:extensions:system:serviceworker:webview`** | `webView.enableServiceWorker` | `false` | `ext.serviceworker.webview.ServiceWorkerWebViewExtension` |
| **`:extensions:system:pushnotifications:webview`** | `webView.enablePushNotifications` | `false` | `ext.pushnotifications.webview.PushNotificationsWebViewExtension` |
| **`:extensions:device:location:webview`** | `webView.enableLocation` | `false` | `ext.location.webview.LocationWebViewExtension` |
| **`:extensions:device:bluetooth:webview`** | `webView.enableBluetooth` | `false` | `ext.bluetooth.webview.BluetoothWebViewExtension` |
| **`:extensions:device:usb:webview`** | `webView.enableUsb` | `false` | `ext.usb.webview.UsbWebViewExtension` |
| **`:extensions:media:capture:webview`** | `webView.enableMediaCapture` | `false` | `ext.capture.webview.MediaCaptureWebViewExtension` |
| **`:extensions:media:speech2text:webview`** | `webView.enableSpeech2Text` | `false` | `ext.speech2text.webview.Speech2TextWebViewExtension` |
| **`:extensions:network:webrtc:webview`** | `webView.enableWebRtc` | `false` | `ext.webrtc.webview.WebRtcWebViewExtension` |
| **`:extensions:graphics:xr:webview`** | `webView.enableXr` | `false` | `ext.xr.webview.XrWebViewExtension` |
| **`:extensions:system:webauthn:webview`** | `webView.enableWebAuthn` | `false` | `ext.webauthn.webview.WebAuthnWebViewExtension` |
| **`:extensions:system:payments:webview`** | `webView.enablePayments` | `false` | `ext.payments.webview.PaymentsWebViewExtension` |

### `JestElectricRunner` Test Execution Wiring (`GenericUiAppDescriptor.providerInstallers`)

For JVM/Swing and Android host tests, `GenericUiGradlePlugin` automatically passes `-Dgenericui.appDescriptorClass=<genPkg>.GeneratedSwingAppDescriptor` (or `GeneratedAndroidAppDescriptor`) to `jestElectricRunnerSwing` and `jestElectricRunnerAndroid` (`KJestExecTask` / internal `RoboElectricBootstrapMain`). [`SwingJestElectricRunnerNativeImpl`](../../tests/src/jvmMain/kotlin/com/nexustools/genericui/tests/swing/SwingJestElectricRunnerNativeImpl.kt) and internal `RoboElectricBootstrapMain` load that descriptor and run `descriptor.providerInstallers` and `descriptor.resourceRegistryInstaller` before mounting test windows, ensuring WebView and companion `WebViewFeaturePlugin` providers are registered identically in tests and production apps. Browser tests (`jestElectricRunnerWebJs` / `jestElectricRunnerWebWasmJs`) execute inside `:tests:web-runner` (`SwingWebViewTestRunnerMain`) powered directly by `SwingAlienNjsWebViewImpl`.

---

## 3. Core API Reference & Kotlin-Only Theme Control (`com.nexustools.genericui.ext.webview`)

| Class / Enum / Function | Package | Description & Key Members |
| :--- | :--- | :--- |
| **`WebView`** | `ext.webview` | Cross-platform WebView widget extending `AbstractComponent`. Key members: `url: String?`, `htmlContent: String?`, `htmlBaseUrl: String?`, `config: WebViewConfig`, `resolvedTheme: ThemeMode`, `engineType: WebViewEngineType`, `loadUrl(targetUrl: String)`, `loadHtml(html: String, baseUrl: String? = null)`, `reload()`, `goBack()`, `goForward()`, `canGoBack(): Boolean`, `canGoForward(): Boolean`, `evaluateJavascript(script: String, callback: ((String?) -> Unit)? = null)`, `postWebMessage(message: String)`, `registerCommunicationFunction(name, handler)`, `unregisterCommunicationFunction(name)`, `hasCommunicationFunction(name)`, `getCommunicationFunctionNames()`, `callCommunicationFunction(name, payloadJson, callback)`, `onWebMessageReceived`, `onPageFinished`, `onConsoleMessage`, `onJavaScriptError`, `onTitleChanged`, `onFaviconChanged`, `onLoadingChanged`, `onNavStateChanged`. |
| **`WebViewConfig`** | `ext.webview` | Configuration data class: `enableJavaScript: Boolean = true`, `domStorageEnabled: Boolean = true`, `enableDevTools: Boolean = false`, `userAgentOverride: String? = null`, `allowFileAccess: Boolean = false`, `capabilities: WebViewCapabilities = WebViewCapabilities()`, `initialViewportWidth: Int = 1024`, `initialViewportHeight: Int = 768`, `themeMode: ThemeMode? = null`. |
| **`WebViewCapabilities`** | `ext.webview` | Per-instance optional capability overrides (`canvas2d`, `webgl`, `media`, `svg`, `webSockets`, `notifications`, `storage`, `shadowDom`, `iframes`, `workers`, `gamepad`, `text2Speech`, `serviceWorker`, `pushNotifications`, `location`, `bluetooth`, `usb`, `mediaCapture`, `speech2Text`, `webRtc`, `xr`, `webAuthn`, `payments`); `null` inherits the `webview.capability.*` registry setting resolved by `WebViewRuntimeConfigResolver`. |
| **`WebViewThemeResolver`** | `ext.webview` | Pure Kotlin theme resolver (`resolveTheme(component, configMode)`, `isDark(...)`, `alienAncestorThemeHook`) resolving `ThemeMode.DARK` / `ThemeMode.LIGHT` strictly from Kotlin hierarchy: `WebViewConfig.themeMode` $\to$ ancestor `IAlien.themeMode` $\to$ `Application.getResolvedTheme()` $\to$ `GenericUI.defaultThemeMode` via `SystemThemeDetector` (including live `ThemeMode.AUTO` OS switches)—**never** inspecting `bs-theme` DOM attributes or HTML/CSS framework classes. |
| **`WebViewConsoleMessage`** | `ext.webview` | Guest console payload: `level: String`, `message: String`, `sourceId: String = ""`, `line: Int = 0`. |
| **`WebViewEngineType`** | `ext.webview` | Engine enum: `ALIEN_NJS`, `ANDROID_WEBVIEW`, `APPLE_WKWEBVIEW`, `WEB_IFRAME`. |
| **`WebViewExtension`** | `ext.webview` | Extension provider registry (`activeEngineType: WebViewEngineType`, `registerProvider(engineType, factory)`). |
| **`webViewExt` / `webView`** | `ext.webview.dsl` | Declarative DSL builders in `:extensions:ui:webview:dsl` ([`DslWebViewBuilders.kt`](../ui/webview/dsl/src/commonMain/kotlin/com/nexustools/genericui/ext/webview/dsl/DslWebViewBuilders.kt)) for mounting and configuring `WebView` components in-place. |

---

## 4. Imperative Kotlin Examples

### Example 1: Loading URLs, Bidirectional Communication Functions, & JS Evaluation

```kotlin
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig

fun createInteractiveDocumentationWebView(): WebView {
    val config = WebViewConfig(
        enableJavaScript = true,
        domStorageEnabled = true,
        enableDevTools = false,
        userAgentOverride = null,
        allowFileAccess = false
    )

    val webView = WebView(
        initialUrl = "https://example.com/docs",
        config = config
    ).apply {
        // Expose a named host callback callable from guest JavaScript
        registerCommunicationFunction("getHostPlatform") { _ ->
            """{"engine":"$engineType"}"""
        }

        // Listen for string/JSON payloads posted from guest JS
        onWebMessageReceived = { payloadJson ->
            println("Received message from WebView ($engineType): $payloadJson")
        }

        onConsoleMessage = { console ->
            println("[WebView ${console.level}] ${console.message} (${console.sourceId}:${console.line})")
        }

        onJavaScriptError = { err ->
            println("[WebView JS Error] $err")
        }

        // Run custom JavaScript once the page finishes loading
        onPageFinished = { loadedUrl ->
            println("Finished loading: $loadedUrl")
            evaluateJavascript("document.title") { resultTitle ->
                println("Document title: $resultTitle")
            }
            postWebMessage("""{"type":"themeChanged","mode":"dark"}""")
        }
    }

    return webView
}
```

### Example 2: Rendering Self-Contained HTML/CSS/JS Templates with `loadHtml`

```kotlin
import com.nexustools.genericui.ext.webview.WebView

fun createInlineChartWebView(): WebView {
    val view = WebView()
    view.onWebMessageReceived = { msg ->
        println("Guest posted action: $msg")
    }
    view.loadHtml(
        html = """
            <!DOCTYPE html>
            <html>
            <body style="background:#0f172a;color:#f8fafc;font-family:sans-serif;">
                <h2 id="headline">Telemetry Live View</h2>
                <button onclick="window.genericUiBridge && window.genericUiBridge.postMessage('export_csv')">Export CSV</button>
            </body>
            </html>
        """.trimIndent(),
        baseUrl = "https://app.local/"
    )
    return view
}
```

---

## 5. Declarative `:extensions:ui:webview:dsl` Example

With `dsl()` and `webView()` enabled, use `webViewExt { ... }` (or `webView { ... }`) inside any [`:extensions:ui:dsl`](dsl.md) layout container:

```kotlin
import com.nexustools.genericui.ext.dsl.ColorRgba
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.genericui.ext.dsl.button
import com.nexustools.genericui.ext.dsl.hstack
import com.nexustools.genericui.ext.dsl.span
import com.nexustools.genericui.ext.dsl.textInput
import com.nexustools.genericui.ext.webview.WebView
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.dsl.webViewExt

fun createEmbeddedBrowserPanel() = buildDiv(classes = "p-3") {
    lateinit var browser: WebView
    val statusBadge = span("Ready")

    hstack(classes = "gap-2 mb-2") {
        button("Back") {
            onClick = { if (browser.canGoBack()) browser.goBack() }
        }
        button("Forward") {
            onClick = { if (browser.canGoForward()) browser.goForward() }
        }
        button("Reload") {
            onClick = { browser.reload() }
        }
        val urlBar = textInput(
            value = "https://genericui.dev",
            placeholder = "Enter URL..."
        )
        button("Go") {
            onClick = { browser.loadUrl(urlBar.value) }
        }
    }

    browser = webViewExt(
        initialUrl = "https://genericui.dev",
        config = WebViewConfig(enableJavaScript = true, domStorageEnabled = true),
        onWebMessageReceived = { msg ->
            statusBadge.text = "JS Bridge: $msg"
        },
        onPageFinished = { url ->
            statusBadge.text = "Loaded: $url (${browser.engineType})"
        }
    ) {
        style {
            borderRadius = com.nexustools.genericui.style.css.CssCornerRadii.px(8f)
            borderWidth = com.nexustools.genericui.style.css.CssEdgeLengths.px(1f)
            borderStyle = com.nexustools.genericui.enums.css.CssBorderStyle.SOLID
            borderColor = ColorRgba(71, 85, 105, 1.0)
        }
    }
}
```

---

## 6. Related Extensions & Cross-References

- **Core Desktop Subprocess Pillars**:
  - [`:extensions:ui:alien` (`alien.md`)](alien.md) — Self-rendered CSS L4 / Shadow DOM / SDF Box-Shadow / Bootstrap surface & transition engine inside the Desktop worker (verified against Headless Chrome by `:tools:alien-parity-harness`).
  - [`:extensions:ui:webviewdevtools` (`webviewdevtools.md`)](webviewdevtools.md) — Chrome DevTools Elements/Console/Network/Sources/Application/Performance & Memory inspector.
  - [`:extensions:graphics:gpuprocess` (`gpuprocess.md`)](gpuprocess.md) — Isolated desktop `-gpu` subprocess for hardware GPU acceleration and crash/TDR recovery.
  - [**`knode:extensions:ipc` (`../../lib/knode/ARCHITECTURE.md`)**](../../lib/knode/ARCHITECTURE.md) — Target-scoped binary IPC transport connecting Host & `-wv` / `-gpu` subprocesses.
  - [`:extensions:graphics:svg` (`svg.md`)](svg.md), [`:extensions:graphics:canvas2d` (`canvas2d.md`)](canvas2d.md), [`:extensions:graphics:canvas3d` (`canvas3d.md`)](canvas3d.md), [`:extensions:media:media` (`media.md`)](media.md) — Provide the `:alien` companion renderers (`svg:alien`, `canvas2d:alien`, `canvas3d:alien`, `media:alien`) and modular `:webview` feature plugins (`svg:webview`, `canvas3d:webview`, `media:webview`).
  - [`:extensions:system:notifications` (`notifications.md`)](notifications.md) & [`:extensions:system:serviceworker` (`serviceworker.md`)](serviceworker.md) — Provide standalone local notifications and background ServiceWorker `:webview` companions (`notifications:webview`, `serviceworker:webview`).
- **Companion Tools & DSL**:
  - [`:extensions:ui:dsl` (`dsl.md`)](dsl.md) — Base declarative Kotlin UI & Style DSL.
  - [`:extensions:ui:codeeditor` (`codeeditor.md`)](codeeditor.md) — Pair `IdeCodeEditor` with `WebView` for live HTML/CSS/JS/Markdown preview panes.
  - [`:extensions:ui:aichat` (`aichat.md`)](aichat.md) — Multi-provider AI Studio chat container.
- **Root & Backend Documentation**:
  - [GenericUI Root (`../../README.md`)](../../README.md) · [Extensions Architecture (`../../docs/extensions.md`)](../../docs/extensions.md) · [Source Sets (`../../docs/sourcesets.md`)](../../docs/sourcesets.md) · [Backends (`../../docs/backends.md`)](../../docs/backends.md) · [Gradle Plugin (`../../docs/gradle-plugin.md`)](../../docs/gradle-plugin.md)
  - [Desktop Backends (`../../desktop/README.md`)](../../desktop/README.md) · [Mobile Backends (`../../mobile/README.md`)](../../mobile/README.md) · [Web Backend (`../../web/README.md`)](../../web/README.md)
