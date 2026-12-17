package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.reflect.KClass

@JestSuite
val webViewCommonApiDepthSuite: JestSuiteNode = jestSuite("WebViewCommonApiDepthTest") {

    class RecordingWebViewNativeImpl(
        val config: WebViewConfig
    ) : WebViewNativeImpl<Unit> {
        override val nativeWidget: Unit = Unit
        override val componentClassPrefix: String = "webview"

        var currentUrlValue: String? = null
        var currentHtmlValue: String? = null
        var currentBaseUrlValue: String? = null
        var titleValue: String? = "Recorded Title"
        var faviconValue: String? = "https://example.test/favicon.ico"
        var loadingValue: Boolean = false
        var canGoBackValue: Boolean = false
        var canGoForwardValue: Boolean = false
        var reloadCount: Int = 0
        var stopLoadingCount: Int = 0
        var goBackCount: Int = 0
        var goForwardCount: Int = 0
        var disposedCount: Int = 0
        var lastResize: Pair<Int, Int>? = null
        var postedMessages = ArrayList<String>()
        var registeredFns = LinkedHashMap<String, (String) -> String>()
        var unregisteredFns = ArrayList<String>()
        var devToolsAttachedState: Boolean = false
        val devToolsListeners = ArrayList<(String, String) -> Unit>()
        var lastDevToolsCmd: Pair<String, String>? = null
        var hitTestResponse: WebViewContextMenuTarget? = null
        var rgbaResponse: ByteArray? = byteArrayOf(1, 2, 3, 4)
        var sizeResponse: Pair<Int, Int>? = 1 to 1
        var workerPidResponse: Long? = 4242L

        var webMessageListener: ((String) -> Unit)? = null
        var pageFinishedListener: ((String) -> Unit)? = null
        var consoleListener: ((WebViewConsoleMessage) -> Unit)? = null
        var jsErrorListener: ((String) -> Unit)? = null
        var titleListener: ((String) -> Unit)? = null
        var faviconListener: ((String?) -> Unit)? = null
        var loadingListener: ((Boolean) -> Unit)? = null
        var navStateListener: ((Boolean, Boolean) -> Unit)? = null
        var inspectListener: ((Int, Float, Float) -> Unit)? = null
        var contextMenuListener: ((WebViewContextMenuTarget) -> Unit)? = null

        private var classAttr: String = ""
        private var visible: Boolean = true
        private var enabled: Boolean = true
        private var tooltip: String? = null

        override fun loadUrl(url: String) {
            currentUrlValue = url
            currentHtmlValue = null
        }

        override fun getUrl(): String? = currentUrlValue
        override fun getTitle(): String? = titleValue
        override fun getFaviconUrl(): String? = faviconValue
        override fun isLoading(): Boolean = loadingValue

        override fun loadHtml(html: String, baseUrl: String?) {
            currentHtmlValue = html
            currentBaseUrlValue = baseUrl
            currentUrlValue = null
        }

        override fun reload() { reloadCount++ }
        override fun stopLoading() { stopLoadingCount++ }
        override fun goBack() { goBackCount++ }
        override fun goForward() { goForwardCount++ }
        override fun canGoBack(): Boolean = canGoBackValue
        override fun canGoForward(): Boolean = canGoForwardValue

        override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
            callback?.invoke("eval:$script")
        }

        override fun postWebMessage(message: String) {
            postedMessages.add(message)
        }

        override fun setOnWebMessageReceived(listener: ((String) -> Unit)?) { webMessageListener = listener }
        override fun setOnPageFinished(listener: ((String) -> Unit)?) { pageFinishedListener = listener }
        override fun setOnTitleChanged(listener: ((String) -> Unit)?) { titleListener = listener }
        override fun setOnFaviconChanged(listener: ((String?) -> Unit)?) { faviconListener = listener }
        override fun setOnLoadingChanged(listener: ((Boolean) -> Unit)?) { loadingListener = listener }
        override fun setOnNavStateChanged(listener: ((Boolean, Boolean) -> Unit)?) { navStateListener = listener }
        override fun setOnConsoleMessage(listener: ((WebViewConsoleMessage) -> Unit)?) { consoleListener = listener }
        override fun setOnJavaScriptError(listener: ((String) -> Unit)?) { jsErrorListener = listener }
        override fun setOnInspectNodeRequested(listener: ((Int, Float, Float) -> Unit)?) { inspectListener = listener }
        override fun setOnWebViewContextMenuRequested(listener: ((WebViewContextMenuTarget) -> Unit)?) {
            contextMenuListener = listener
        }

        override fun registerCommunicationFunction(name: String, handler: (String) -> String) {
            registeredFns[name] = handler
        }

        override fun unregisterCommunicationFunction(name: String) {
            registeredFns.remove(name)
            unregisteredFns.add(name)
        }

        override fun callCommunicationFunction(name: String, payloadJson: String, callback: ((String?) -> Unit)?) {
            val result = registeredFns[name]?.invoke(payloadJson) ?: "missing:$name:$payloadJson"
            callback?.invoke(result)
        }

        override fun resizeViewport(width: Int, height: Int) { lastResize = width to height }
        override fun captureViewportRgba(): ByteArray? = rgbaResponse
        override fun captureViewportSize(): Pair<Int, Int>? = sizeResponse

        private val diagnosticsCapability = object : WebViewRuntimeDiagnostics {
            override fun getWorkerProcessId(): Long? = workerPidResponse
        }

        private val devToolsCapability = object : WebViewDevToolsSession {
            override suspend fun sendCommand(method: String, paramsJson: String): String {
                lastDevToolsCmd = method to paramsJson
                return "{\"method\":\"$method\",\"params\":$paramsJson}"
            }

            override fun setAttached(attached: Boolean) {
                devToolsAttachedState = attached
            }

            override fun addEventListener(listener: (String, String) -> Unit) {
                devToolsListeners.add(listener)
            }

            override fun removeEventListener(listener: (String, String) -> Unit) {
                devToolsListeners.remove(listener)
            }
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T : WebViewCapability> getCapability(capabilityClass: KClass<T>): T? = when (capabilityClass) {
            WebViewRuntimeDiagnostics::class -> diagnosticsCapability as T
            WebViewDevToolsSession::class -> devToolsCapability as T
            else -> null
        }

        override fun requestContextMenuHitTest(x: Float, y: Float): WebViewContextMenuTarget? =
            hitTestResponse?.copy(x = x, y = y)

        override fun setClass(className: String) { classAttr = className }
        override fun getClass(): String = classAttr
        override fun addClass(className: String) { classAttr = "$classAttr $className".trim() }
        override fun removeClass(className: String) {
            classAttr = classAttr.split(" ").filter { it != className && it.isNotEmpty() }.joinToString(" ")
        }
        override fun hasClass(className: String): Boolean = className in getClasses()
        override fun setVisible(visible: Boolean) { this.visible = visible }
        override fun isVisible(): Boolean = visible
        override fun setEnabled(enabled: Boolean) { this.enabled = enabled }
        override fun isEnabled(): Boolean = enabled
        override fun setTooltipText(tooltip: String?) { this.tooltip = tooltip }
        override fun getTooltipText(): String? = tooltip
        override fun getBounds(): Rect = Rect(0f, 0f, 800f, 600f)
        override fun applyComputedStyle(style: ComputedStyle) {}
        override fun setOnClick(listener: (() -> Unit)?) {}
        override fun setOnDoubleClick(listener: (() -> Unit)?) {}
        override fun setOnContextMenu(listener: ((PointerEvent) -> Unit)?) {}
        override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {}
        override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {}
        override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {}
        override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {}
        override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {}
        override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {}
        override fun dispose() { disposedCount++ }
    }

    it("testConfigCapabilitiesEngineTypeConsoleAndContextMenuModels", timeoutMs = 10_000L) {
        val defaultCaps = WebViewCapabilities()
        expect(defaultCaps[WebViewCapabilities.FEATURE_CANVAS2D]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_WEBGL]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_MEDIA]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_SVG]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_WEB_SOCKETS]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_NOTIFICATIONS]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_STORAGE]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_SHADOW_DOM]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_IFRAMES]).toBeNull()
        expect(defaultCaps[WebViewCapabilities.FEATURE_WORKERS]).toBeNull()

        val customCaps = WebViewCapabilities.of(
            WebViewCapabilities.FEATURE_CANVAS2D to true,
            WebViewCapabilities.FEATURE_WEBGL to false,
            WebViewCapabilities.FEATURE_MEDIA to true,
            WebViewCapabilities.FEATURE_SVG to true,
            WebViewCapabilities.FEATURE_WEB_SOCKETS to true,
            WebViewCapabilities.FEATURE_NOTIFICATIONS to true,
            WebViewCapabilities.FEATURE_STORAGE to false,
            WebViewCapabilities.FEATURE_SHADOW_DOM to true,
            WebViewCapabilities.FEATURE_IFRAMES to false,
            WebViewCapabilities.FEATURE_WORKERS to true
        )
        expect(customCaps[WebViewCapabilities.FEATURE_CANVAS2D]).toBe(true)
        expect(customCaps[WebViewCapabilities.FEATURE_WEBGL]).toBe(false)
        expect(customCaps[WebViewCapabilities.FEATURE_NOTIFICATIONS]).toBe(true)
        expect(customCaps[WebViewCapabilities.FEATURE_SHADOW_DOM]).toBe(true)
        expect(customCaps[WebViewCapabilities.FEATURE_WORKERS]).toBe(true)

        val defaultConfig = WebViewConfig()
        expect(defaultConfig.enableJavaScript).toBe(true)
        expect(defaultConfig.domStorageEnabled).toBe(true)
        expect(defaultConfig.enableDevTools).toBe(false)
        expect(defaultConfig.userAgentOverride).toBeNull()
        expect(defaultConfig.allowFileAccess).toBe(false)
        expect(defaultConfig.initialViewportWidth).toEqual(1024)
        expect(defaultConfig.initialViewportHeight).toEqual(768)
        expect(defaultConfig.capabilities).toEqual(defaultCaps)

        val customConfig = defaultConfig.copy(
            enableDevTools = true,
            capabilities = customCaps,
            initialViewportWidth = 1280,
            initialViewportHeight = 720
        )
        expect(customConfig.enableDevTools).toBe(true)
        expect(customConfig.initialViewportWidth).toEqual(1280)
        expect(customConfig.initialViewportHeight).toEqual(720)
        expect(customConfig.capabilities).toEqual(customCaps)

        val consoleMsg = WebViewConsoleMessage(level = "warn", message = "deprecated", sourceId = "app.js", line = 42)
        expect(consoleMsg.level).toEqual("warn")
        expect(consoleMsg.message).toEqual("deprecated")
        expect(consoleMsg.sourceId).toEqual("app.js")
        expect(consoleMsg.line).toEqual(42)
        val defaultConsole = WebViewConsoleMessage(level = "log", message = "hi")
        expect(defaultConsole.sourceId).toEqual("")
        expect(defaultConsole.line).toEqual(0)

        val defaultTarget = WebViewContextMenuTarget()
        expect(defaultTarget.nodeId).toEqual(0)
        expect(defaultTarget.linkUrl).toBeNull()
        expect(defaultTarget.imageUrl).toBeNull()
        expect(defaultTarget.selectedText).toBeNull()
        expect(defaultTarget.isEditable).toBe(false)
        expect(defaultTarget.tagName).toEqual("")
        expect(defaultTarget.selector).toEqual("")
        expect(defaultTarget.x).toEqual(0f)
        expect(defaultTarget.y).toEqual(0f)

        val richTarget = defaultTarget.copy(
            nodeId = 17,
            linkUrl = "https://example.org",
            imageUrl = "https://example.org/img.png",
            selectedText = "hello",
            isEditable = true,
            tagName = "a",
            selector = "#nav > a.link",
            x = 12.5f,
            y = 34.5f
        )
        expect(richTarget.nodeId).toEqual(17)
        expect(richTarget.linkUrl).toEqual("https://example.org")
        expect(richTarget.imageUrl).toEqual("https://example.org/img.png")
        expect(richTarget.selectedText).toEqual("hello")
        expect(richTarget.isEditable).toBe(true)
        expect(richTarget.tagName).toEqual("a")
        expect(richTarget.selector).toEqual("#nav > a.link")
        expect(richTarget.x).toEqual(12.5f)
        expect(richTarget.y).toEqual(34.5f)
    }

    it("testWebViewPreAttachStateCallbacksAndNoProviderGuards") {
        val wv = WebView(config = WebViewConfig(enableJavaScript = true))
        try {
            // Blank registration / unregistration are ignored safely
            wv.registerCommunicationFunction("   ") { "ignored" }
            expect(wv.getCommunicationFunctionNames().isEmpty()).toBe(true)
            wv.unregisterCommunicationFunction("  ")

            wv.registerCommunicationFunction("  trimMe  ") { "ok:$it" }
            expect(wv.hasCommunicationFunction("trimMe")).toBe(true)
            expect(wv.invokeCommunicationFunctionFromGuest("trimMe", "42")).toEqual("ok:42")

            // Blank callCommunicationFunction fails fast with null callback
            var blankCallOut: String? = "sentinel"
            wv.callCommunicationFunction("   ", "{}") { blankCallOut = it }
            expect(blankCallOut).toBeNull()

            // Listeners stored and readable before attach
            wv.onWebMessageReceived = {}
            wv.onPageFinished = {}
            wv.onConsoleMessage = {}
            wv.onJavaScriptError = {}
            wv.onTitleChanged = {}
            wv.onFaviconChanged = {}
            wv.onLoadingChanged = {}
            wv.onNavStateChanged = { _, _ -> }
            wv.onInspectNodeRequested = { _, _, _ -> }
            wv.onWebViewContextMenuRequested = {}
            expect(wv.onWebMessageReceived != null).toBe(true)
            expect(wv.onNavStateChanged != null).toBe(true)
            expect(wv.onInspectNodeRequested != null).toBe(true)
            expect(wv.onWebViewContextMenuRequested != null).toBe(true)

            // DevTools listener deduplication without auto-creating native impl
            val devTools = wv.getCapability<WebViewDevToolsSession>()
                ?: throw AssertionError("Expected WebViewDevToolsSession adapter before attach")
            val dtListener: (String, String) -> Unit = { _, _ -> }
            devTools.addEventListener(dtListener)
            devTools.addEventListener(dtListener)
            devTools.removeEventListener(dtListener)

            // Non-autoCreate getters return safe defaults when unattached
            devTools.setAttached(false)
            wv.stopLoading()
            expect(wv.captureViewportRgba()).toBeNull()
            expect(wv.captureViewportSize()).toBeNull()
            expect(wv.getCapability<WebViewRuntimeDiagnostics>()).toBeNull()
            expect(wv.requestContextMenuHitTest(10f, 20f)).toBeNull()
            expect(wv.canGoBack()).toBe(false)
            expect(wv.canGoForward()).toBe(false)
            expect(wv.isLoading).toBe(false)
            expect(wv.currentTitle).toBeNull()
            expect(wv.currentFaviconUrl).toBeNull()
        } finally {
            wv.dispose()
        }
    }

    it("testWebViewDelegationStateSyncAndDisposeWithRegisteredProvider") {
        val prevFactory = WebViewExtension.nativeImplFactory
        val prevEngine = WebViewExtension.activeEngineType
        var lastCreated: RecordingWebViewNativeImpl? = null
        WebViewExtension.registerProvider(WebViewEngineType.ALIEN_NJS) { cfg ->
            RecordingWebViewNativeImpl(cfg).also { lastCreated = it }
        }
        try {
            val wv = WebView(
                initialUrl = "https://initial.test/",
                config = WebViewConfig(enableJavaScript = true, enableDevTools = true)
            )
            expect(wv.engineType).toEqual(WebViewEngineType.ALIEN_NJS)

            // Configure callbacks and handlers BEFORE standalone impl is auto-created
            val msgLog = ArrayList<String>()
            val finishLog = ArrayList<String>()
            val consoleLog = ArrayList<WebViewConsoleMessage>()
            val jsErrLog = ArrayList<String>()
            val titleLog = ArrayList<String>()
            val favLog = ArrayList<String?>()
            val loadingLog = ArrayList<Boolean>()
            val navLog = ArrayList<Pair<Boolean, Boolean>>()
            val inspectLog = ArrayList<Triple<Int, Float, Float>>()
            val ctxLog = ArrayList<WebViewContextMenuTarget>()
            val dtLog = ArrayList<Pair<String, String>>()

            wv.onWebMessageReceived = { msgLog.add(it) }
            wv.onPageFinished = { finishLog.add(it) }
            wv.onConsoleMessage = { consoleLog.add(it) }
            wv.onJavaScriptError = { jsErrLog.add(it) }
            wv.onTitleChanged = { titleLog.add(it) }
            wv.onFaviconChanged = { favLog.add(it) }
            wv.onLoadingChanged = { loadingLog.add(it) }
            wv.onNavStateChanged = { b, f -> navLog.add(b to f) }
            wv.onInspectNodeRequested = { id, x, y -> inspectLog.add(Triple(id, x, y)) }
            wv.onWebViewContextMenuRequested = { ctxLog.add(it) }
            val dtListener: (String, String) -> Unit = { m, p -> dtLog.add(m to p) }
            val devTools = wv.getCapability<WebViewDevToolsSession>()
                ?: throw AssertionError("Expected WebViewDevToolsSession adapter")
            devTools.addEventListener(dtListener)
            devTools.addEventListener(dtListener) // deduplicated
            wv.registerCommunicationFunction("echo") { "echo:$it" }

            // Trigger autoCreate via loadUrl
            wv.loadUrl("https://next.test/page")
            val impl = lastCreated!!
            expect(impl.currentUrlValue).toEqual("https://next.test/page")
            expect(impl.devToolsAttachedState).toBe(true)
            expect(impl.devToolsListeners.size).toEqual(1)
            expect(impl.registeredFns.containsKey("echo")).toBe(true)

            // Verify synced listeners fire back into WebView callbacks
            impl.webMessageListener?.invoke("msg-1")
            impl.pageFinishedListener?.invoke("https://next.test/page")
            impl.consoleListener?.invoke(WebViewConsoleMessage("info", "ready"))
            impl.jsErrorListener?.invoke("ReferenceError")
            impl.titleListener?.invoke("Next Page")
            impl.faviconListener?.invoke("https://next.test/icon.png")
            impl.loadingListener?.invoke(true)
            impl.navStateListener?.invoke(true, false)
            impl.inspectListener?.invoke(9, 15f, 25f)
            impl.contextMenuListener?.invoke(WebViewContextMenuTarget(nodeId = 9, tagName = "div"))

            expect(msgLog).toEqual(listOf("msg-1"))
            expect(finishLog).toEqual(listOf("https://next.test/page"))
            expect(consoleLog.size).toEqual(1)
            expect(jsErrLog).toEqual(listOf("ReferenceError"))
            expect(titleLog).toEqual(listOf("Next Page"))
            expect(favLog).toEqual(listOf("https://next.test/icon.png"))
            expect(loadingLog).toEqual(listOf(true))
            expect(navLog).toEqual(listOf(true to false))
            expect(inspectLog).toEqual(listOf(Triple(9, 15f, 25f)))
            expect(ctxLog.single().nodeId).toEqual(9)

            // Navigation, JS eval, comm call, viewport, DevTools, hitTest
            impl.canGoBackValue = true
            impl.canGoForwardValue = true
            impl.loadingValue = true
            expect(wv.currentTitle).toEqual("Recorded Title")
            expect(wv.currentFaviconUrl).toEqual("https://example.test/favicon.ico")
            expect(wv.isLoading).toBe(true)
            expect(wv.canGoBack()).toBe(true)
            expect(wv.canGoForward()).toBe(true)

            wv.reload()
            wv.goBack()
            wv.goForward()
            wv.stopLoading()
            expect(impl.reloadCount).toEqual(1)
            expect(impl.goBackCount).toEqual(1)
            expect(impl.goForwardCount).toEqual(1)
            expect(impl.stopLoadingCount).toEqual(1)

            wv.resizeViewport(1280, 800)
            expect(impl.lastResize).toEqual(1280 to 800)
            expect(wv.captureViewportSize()).toEqual(1 to 1)
            expect(wv.captureViewportRgba()?.size).toEqual(4)
            expect(wv.getCapability<WebViewRuntimeDiagnostics>()?.getWorkerProcessId()).toEqual(4242L)

            wv.postWebMessage("hello-host")
            expect(impl.postedMessages).toEqual(listOf("hello-host"))

            var evalRes: String? = null
            wv.evaluateJavascript("2+2") { evalRes = it }
            expect(evalRes).toEqual("eval:2+2")

            var commRes: String? = null
            wv.callCommunicationFunction("echo", "{\"x\":1}") { commRes = it }
            expect(commRes).toEqual("echo:{\"x\":1}")

            val dtOut = devTools.sendCommand("DOM.getDocument", "{\"depth\":2}")
            expect(impl.lastDevToolsCmd).toEqual("DOM.getDocument" to "{\"depth\":2}")
            expect(dtOut.contains("DOM.getDocument")).toBe(true)

            impl.hitTestResponse = WebViewContextMenuTarget(nodeId = 5, tagName = "a", linkUrl = "https://a.test")
            val hit = wv.requestContextMenuHitTest(33f, 44f)
            expect(hit?.nodeId).toEqual(5)
            expect(hit?.x).toEqual(33f)
            expect(hit?.y).toEqual(44f)

            // Live listener & comm updates propagate immediately to active impl
            wv.unregisterCommunicationFunction("echo")
            expect(impl.unregisteredFns).toEqual(listOf("echo"))
            devTools.removeEventListener(dtListener)
            expect(impl.devToolsListeners.isEmpty()).toBe(true)
            devTools.setAttached(false)
            expect(impl.devToolsAttachedState).toBe(false)

            wv.loadHtml("<p>hi</p>", "https://html.test/")
            expect(impl.currentHtmlValue).toEqual("<p>hi</p>")
            expect(impl.currentBaseUrlValue).toEqual("https://html.test/")

            wv.dispose()
            expect(impl.disposedCount).toEqual(1)
        } finally {
            if (prevFactory != null) {
                WebViewExtension.registerProvider(prevEngine, prevFactory)
            }
        }
    }

    it("testWebViewInnerTextInputFocusedSyncsWithInputFocusManagerAndClearsOnDispose") {
        InputFocusManager.reset()
        val wv1 = WebView()
        val wv2 = WebView()
        try {
            expect(wv1.isInnerTextInputFocused).toBe(false)
            expect(InputFocusManager.isTypingInTextInput).toBe(false)

            wv1.isInnerTextInputFocused = true
            expect(wv1.isInnerTextInputFocused).toBe(true)
            expect(InputFocusManager.isTypingInTextInput).toBe(true)

            // Token isolation: clearing/disposing unfocused wv2 must not clobber focused wv1
            wv2.isInnerTextInputFocused = false
            wv2.dispose()
            expect(InputFocusManager.isTypingInTextInput).toBe(true)

            wv1.isInnerTextInputFocused = false
            expect(wv1.isInnerTextInputFocused).toBe(false)
            expect(InputFocusManager.isTypingInTextInput).toBe(false)

            wv1.isInnerTextInputFocused = true
            expect(InputFocusManager.isTypingInTextInput).toBe(true)
            wv1.dispose()
            expect(wv1.isInnerTextInputFocused).toBe(false)
            expect(InputFocusManager.isTypingInTextInput).toBe(false)
        } finally {
            wv1.dispose()
            wv2.dispose()
            InputFocusManager.reset()
        }
    }
}
