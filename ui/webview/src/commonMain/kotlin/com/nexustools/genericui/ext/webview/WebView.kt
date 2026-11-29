package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl

/**
 * Modular WebView component provided by `:extensions:webview`.
 *
 * - **Desktop (`:windows`, `:macos`, `:gtk`, `:kde`, `:swing`)**: Uses an isolated per-instance
 *   Alien DOM/CSS/Layout/Paint + companion extensions (`svg`, `canvas2d`, `canvas3d`, `media`)
 *   + **`NJS`** worker OS process communicating over `knode:extensions:ipc`.
 * - **Mobile (`:android`, `:ios`) & `:web`**: Uses the native platform WebView
 *   (`android.webkit.WebView` on Android, `WKWebView` on iOS, and `<iframe>` on Web) and
 *   **never** uses NJS.
 */
class WebView(
    initialUrl: String? = null,
    val config: WebViewConfig = WebViewConfig()
) : AbstractComponent() {

    var url: String? = initialUrl
        private set

    var htmlContent: String? = null
        private set

    var htmlBaseUrl: String? = null
        private set

    private val communicationFunctions = LinkedHashMap<String, (String) -> String>()
    private val devToolsEventListeners = ArrayList<(method: String, paramsJson: String) -> Unit>()
    private var devToolsAttachedFlag: Boolean = config.enableDevTools
    private var standaloneWebViewImpl: WebViewNativeImpl<*>? = null

    var onWebMessageReceived: ((String) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnWebMessageReceived(value)
        }

    var onPageFinished: ((String) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnPageFinished(value)
        }

    var onConsoleMessage: ((WebViewConsoleMessage) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnConsoleMessage(value)
        }

    var onJavaScriptError: ((String) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnJavaScriptError(value)
        }

    var onTitleChanged: ((String) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnTitleChanged(value)
        }

    var onFaviconChanged: ((String?) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnFaviconChanged(value)
        }

    var onLoadingChanged: ((Boolean) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnLoadingChanged(value)
        }

    var onNavStateChanged: ((canGoBack: Boolean, canGoForward: Boolean) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl()?.setOnNavStateChanged(value)
        }

    var onInspectNodeRequested: ((nodeId: Int, x: Float, y: Float) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl(autoCreate = false)?.setOnInspectNodeRequested(value)
        }

    var onWebViewContextMenuRequested: ((WebViewContextMenuTarget) -> Unit)? = null
        set(value) {
            field = value
            activeWebViewImpl(autoCreate = false)?.setOnWebViewContextMenuRequested(value)
        }

    val currentTitle: String?
        get() = activeWebViewImpl()?.getTitle()

    val currentFaviconUrl: String?
        get() = activeWebViewImpl()?.getFaviconUrl()

    val isLoading: Boolean
        get() = activeWebViewImpl()?.isLoading() ?: false

    val engineType: WebViewEngineType
        get() = WebViewExtension.activeEngineType

    fun registerCommunicationFunction(name: String, handler: (String) -> String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        communicationFunctions[trimmed] = handler
        activeWebViewImpl()?.registerCommunicationFunction(trimmed, handler)
    }

    fun unregisterCommunicationFunction(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        communicationFunctions.remove(trimmed)
        activeWebViewImpl()?.unregisterCommunicationFunction(trimmed)
    }

    fun hasCommunicationFunction(name: String): Boolean =
        name.trim() in communicationFunctions

    fun getCommunicationFunctionNames(): Set<String> =
        communicationFunctions.keys.toSet()

    fun callCommunicationFunction(
        name: String,
        payloadJson: String = "",
        callback: ((String?) -> Unit)? = null
    ) {
        if (!config.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            callback?.invoke(null)
            return
        }
        val impl = activeWebViewImpl(autoCreate = true)
        if (impl == null) {
            callback?.invoke(null)
            return
        }
        impl.callCommunicationFunction(trimmed, payloadJson, callback)
    }

    fun invokeCommunicationFunctionFromGuest(name: String, payloadJson: String = ""): String =
        communicationFunctions[name.trim()]?.invoke(payloadJson) ?: "{}"

    fun loadUrl(targetUrl: String) {
        url = targetUrl
        htmlContent = null
        activeWebViewImpl(autoCreate = true)?.loadUrl(targetUrl)
    }

    fun loadHtml(html: String, baseUrl: String? = null) {
        htmlContent = html
        htmlBaseUrl = baseUrl
        url = null
        activeWebViewImpl(autoCreate = true)?.loadHtml(html, baseUrl)
    }

    fun reload() {
        activeWebViewImpl()?.reload()
    }

    fun goBack() {
        activeWebViewImpl()?.goBack()
    }

    fun goForward() {
        activeWebViewImpl()?.goForward()
    }

    fun canGoBack(): Boolean =
        activeWebViewImpl()?.canGoBack() ?: false

    fun canGoForward(): Boolean =
        activeWebViewImpl()?.canGoForward() ?: false

    fun evaluateJavascript(script: String, callback: ((String?) -> Unit)? = null) {
        if (!config.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        val impl = activeWebViewImpl(autoCreate = true)
        if (impl == null) {
            callback?.invoke(null)
            return
        }
        impl.evaluateJavascript(script, callback)
    }

    fun postWebMessage(message: String) {
        activeWebViewImpl(autoCreate = true)?.postWebMessage(message)
    }

    fun stopLoading() {
        activeWebViewImpl(autoCreate = false)?.stopLoading()
    }

    fun resizeViewport(width: Int, height: Int) {
        activeWebViewImpl(autoCreate = true)?.resizeViewport(width, height)
    }

    fun captureViewportRgba(): ByteArray? =
        activeWebViewImpl(autoCreate = false)?.captureViewportRgba()

    fun captureViewportSize(): Pair<Int, Int>? =
        activeWebViewImpl(autoCreate = false)?.captureViewportSize()

    fun getWorkerProcessId(): Long? =
        activeWebViewImpl(autoCreate = false)?.getWorkerProcessId()

    suspend fun sendDevToolsCommand(method: String, paramsJson: String = "{}"): String =
        activeWebViewImpl(autoCreate = true)?.sendDevToolsCommand(method, paramsJson) ?: "{}"

    fun setDevToolsAttached(attached: Boolean) {
        devToolsAttachedFlag = attached
        activeWebViewImpl(autoCreate = attached)?.setDevToolsAttached(attached)
    }

    fun addDevToolsEventListener(listener: (method: String, paramsJson: String) -> Unit) {
        if (!devToolsEventListeners.contains(listener)) {
            devToolsEventListeners.add(listener)
        }
        activeWebViewImpl(autoCreate = false)?.addDevToolsEventListener(listener)
    }

    fun removeDevToolsEventListener(listener: (method: String, paramsJson: String) -> Unit) {
        devToolsEventListeners.remove(listener)
        activeWebViewImpl(autoCreate = false)?.removeDevToolsEventListener(listener)
    }

    fun requestContextMenuHitTest(x: Float, y: Float): WebViewContextMenuTarget? =
        activeWebViewImpl(autoCreate = false)?.requestContextMenuHitTest(x, y)

    override fun dispose() {
        val standalone = standaloneWebViewImpl
        standaloneWebViewImpl = null
        if (standalone != null && standalone !== nativeImpl) {
            standalone.dispose()
        }
        super.dispose()
    }

    protected override fun createNativeImpl(factory: NativeFactory): WebViewNativeImpl<*> {
        standaloneWebViewImpl?.let { return it }
        val extFactory = WebViewExtension.ensureProviderInstalled()
        return extFactory?.invoke(config)
            ?: throw IllegalStateException("No WebViewNativeImpl provider registered in WebViewExtension")
    }

    override fun syncStateToNative() {
        super.syncStateToNative()
        val impl = typedNative<WebViewNativeImpl<*>>() ?: return
        if (impl === standaloneWebViewImpl) return
        syncWebViewStateTo(impl)
    }

    private fun activeWebViewImpl(autoCreate: Boolean = false): WebViewNativeImpl<*>? {
        typedNative<WebViewNativeImpl<*>>()?.let { return it }
        standaloneWebViewImpl?.let { return it }
        if (!autoCreate) return null
        val extFactory = WebViewExtension.nativeImplFactory ?: return null
        val created = extFactory.invoke(config)
        standaloneWebViewImpl = created
        syncWebViewStateTo(created, loadPendingPage = false)
        return created
    }

    private fun syncWebViewStateTo(impl: WebViewNativeImpl<*>, loadPendingPage: Boolean = true) {
        impl.setOnWebMessageReceived(onWebMessageReceived)
        impl.setOnPageFinished(onPageFinished)
        impl.setOnConsoleMessage(onConsoleMessage)
        impl.setOnJavaScriptError(onJavaScriptError)
        impl.setOnTitleChanged(onTitleChanged)
        impl.setOnFaviconChanged(onFaviconChanged)
        impl.setOnLoadingChanged(onLoadingChanged)
        impl.setOnNavStateChanged(onNavStateChanged)
        impl.setOnInspectNodeRequested(onInspectNodeRequested)
        impl.setOnWebViewContextMenuRequested(onWebViewContextMenuRequested)
        impl.setDevToolsAttached(devToolsAttachedFlag)
        for (listener in devToolsEventListeners) {
            impl.addDevToolsEventListener(listener)
        }
        for ((fnName, fnHandler) in communicationFunctions) {
            impl.registerCommunicationFunction(fnName, fnHandler)
        }
        if (loadPendingPage) {
            when {
                url != null -> impl.loadUrl(url!!)
                htmlContent != null -> impl.loadHtml(htmlContent!!, htmlBaseUrl)
            }
        }
    }
}
