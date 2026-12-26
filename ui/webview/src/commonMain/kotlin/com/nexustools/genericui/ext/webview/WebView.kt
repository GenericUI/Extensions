package com.nexustools.genericui.ext.webview

import com.nexustools.genericui.component.shell.Application
import com.nexustools.genericui.core.AbstractComponent
import com.nexustools.genericui.core.Disposable
import com.nexustools.genericui.core.GenericUI
import com.nexustools.genericui.core.NativeFactory
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.event.InputFocusManager
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.genericui.image.cache.ImageCacheManager
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.genericui.style.ThemeScope
import com.nexustools.genericui.style.css.ComputedStyle
import com.nexustools.genericui.style.css.CssStyleSheet
import com.nexustools.genericui.style.policy.StyleEngineMode
import com.nexustools.genericui.style.theme.SystemThemeDetector
import com.nexustools.genericui.threading.GenericUiThreading
import com.nexustools.genericui.util.CacheDirectory
import kotlin.reflect.KClass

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
    private var boundApplication: Application? = null
    private var systemThemeHookInstalled: Boolean = false
    private val ancestorThemeScopeDisposables = ArrayList<Disposable>()
    private var lastSyncedResolvedTheme: ThemeMode? = null

    init {
        styleEngineMode = StyleEngineMode.CUSTOM
    }

    private val appThemeChangeListener: (ThemeMode) -> Unit = {
        applyResolvedColorScheme(WebViewThemeResolver.resolveTheme(this, config.themeMode))
    }

    private val systemThemeChangeListener: (ThemeMode) -> Unit = {
        applyResolvedColorScheme(WebViewThemeResolver.resolveTheme(this, config.themeMode))
    }

    private val ancestorThemeModeListener: (ThemeMode?) -> Unit = {
        applyResolvedColorScheme(WebViewThemeResolver.resolveTheme(this, config.themeMode))
    }

    private val devToolsSessionAdapter: WebViewDevToolsSession = object : WebViewDevToolsSession {
        override suspend fun sendCommand(method: String, paramsJson: String): String {
            val impl = activeWebViewImpl(autoCreate = true) ?: return "{}"
            return impl.getCapability(WebViewDevToolsSession::class)?.sendCommand(method, paramsJson) ?: "{}"
        }

        override fun setAttached(attached: Boolean) {
            devToolsAttachedFlag = attached
            val impl = activeWebViewImpl(autoCreate = attached) ?: return
            impl.getCapability(WebViewDevToolsSession::class)?.setAttached(attached)
        }

        override fun addEventListener(listener: (method: String, paramsJson: String) -> Unit) {
            if (!devToolsEventListeners.contains(listener)) {
                devToolsEventListeners.add(listener)
            }
            activeWebViewImpl(autoCreate = false)
                ?.getCapability(WebViewDevToolsSession::class)
                ?.addEventListener(listener)
        }

        override fun removeEventListener(listener: (method: String, paramsJson: String) -> Unit) {
            devToolsEventListeners.remove(listener)
            activeWebViewImpl(autoCreate = false)
                ?.getCapability(WebViewDevToolsSession::class)
                ?.removeEventListener(listener)
        }
    }

    val resolvedTheme: ThemeMode
        get() = WebViewThemeResolver.resolveTheme(this, config.themeMode)

    var isInnerTextInputFocused: Boolean = false
        set(value) {
            val effective = if (isDisposed) false else value
            field = effective
            InputFocusManager.setEditableInputFocused(effective, this)
        }

    var contentInsets: EdgeInsets = EdgeInsets.ZERO
        set(value) {
            if (field != value) {
                field = value
                activeWebViewImpl(autoCreate = false)?.let { impl ->
                    GenericUiThreading.runOnUi { impl.setContentInsets(value) }
                }
            }
        }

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
        activeWebViewImpl()?.let { impl -> GenericUiThreading.runOnUi { impl.reload() } }
    }

    fun goBack() {
        activeWebViewImpl()?.let { impl -> GenericUiThreading.runOnUi { impl.goBack() } }
    }

    fun goForward() {
        activeWebViewImpl()?.let { impl -> GenericUiThreading.runOnUi { impl.goForward() } }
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
        activeWebViewImpl(autoCreate = false)?.let { impl -> GenericUiThreading.runOnUi { impl.stopLoading() } }
    }

    /**
     * Clears this WebView's persistent HTTP cache on disk (desktop `FetchCache` / native
     * Android/iOS WebView caches), or throws [UnsupportedBackendCapabilityException] on
     * browser-managed `:web`.
     */
    suspend fun clearHttpCache() {
        val impl = activeWebViewImpl(autoCreate = false)
        if (impl != null) {
            impl.clearHttpCache()
            return
        }
        if (ImageCacheManager.isWebBrowserManaged) {
            throw UnsupportedBackendCapabilityException(
                capability = "WebView.clearHttpCache",
                backendName = "Web",
                message = "Browser-managed <iframe> HTTP cache cannot be cleared programmatically."
            )
        }
        CacheDirectory(
            appName = GenericUI.applicationName.ifBlank { "genericui-webview" },
            subdirectory = config.httpCache.subdirectory
        ).clear()
    }

    fun resizeViewport(width: Int, height: Int) {
        activeWebViewImpl(autoCreate = true)?.resizeViewport(width, height)
    }

    fun captureViewportRgba(): ByteArray? =
        activeWebViewImpl(autoCreate = false)?.captureViewportRgba()

    fun captureViewportSize(): Pair<Int, Int>? =
        activeWebViewImpl(autoCreate = false)?.captureViewportSize()

    suspend fun exportImage(): ImageBuffer {
        val impl = activeWebViewImpl(autoCreate = true)
            ?: throw UnsupportedBackendCapabilityException(
                capability = "WebView.exportImage",
                backendName = "WebView",
                message = "No WebViewNativeImpl provider registered in WebViewExtension."
            )
        return impl.exportImage()
    }

    suspend fun exportImageBytes(options: ImageEncodeOptions = ImageEncodeOptions()): ByteArray =
        ImageLoader.encode(exportImage(), options)

    suspend fun dispatchPointerEvent(
        kind: WebViewPointerEventKind,
        x: Float,
        y: Float,
        button: Int = 0,
        buttons: Int = 0,
        shiftKey: Boolean = false,
        ctrlKey: Boolean = false,
        altKey: Boolean = false,
        metaKey: Boolean = false
    ) {
        val impl = activeWebViewImpl(autoCreate = true)
            ?: throw UnsupportedBackendCapabilityException(
                capability = "WebView.dispatchPointerEvent",
                backendName = "WebView",
                message = "No WebViewNativeImpl provider registered in WebViewExtension."
            )
        impl.dispatchPointerEvent(
            kind = kind,
            x = x,
            y = y,
            button = button,
            buttons = buttons,
            shiftKey = shiftKey,
            ctrlKey = ctrlKey,
            altKey = altKey,
            metaKey = metaKey
        )
    }

    suspend fun dispatchWheelEvent(
        x: Float,
        y: Float,
        deltaX: Float,
        deltaY: Float,
        shiftKey: Boolean = false,
        ctrlKey: Boolean = false,
        altKey: Boolean = false,
        metaKey: Boolean = false
    ) {
        val impl = activeWebViewImpl(autoCreate = true)
            ?: throw UnsupportedBackendCapabilityException(
                capability = "WebView.dispatchWheelEvent",
                backendName = "WebView",
                message = "No WebViewNativeImpl provider registered in WebViewExtension."
            )
        impl.dispatchWheelEvent(
            x = x,
            y = y,
            deltaX = deltaX,
            deltaY = deltaY,
            shiftKey = shiftKey,
            ctrlKey = ctrlKey,
            altKey = altKey,
            metaKey = metaKey
        )
    }

    suspend fun dispatchKeyEvent(
        kind: WebViewKeyEventKind,
        key: String,
        code: String = key,
        keyCode: Int = 0,
        shiftKey: Boolean = false,
        ctrlKey: Boolean = false,
        altKey: Boolean = false,
        metaKey: Boolean = false,
        text: String = ""
    ) {
        val impl = activeWebViewImpl(autoCreate = true)
            ?: throw UnsupportedBackendCapabilityException(
                capability = "WebView.dispatchKeyEvent",
                backendName = "WebView",
                message = "No WebViewNativeImpl provider registered in WebViewExtension."
            )
        impl.dispatchKeyEvent(
            kind = kind,
            key = key,
            code = code,
            keyCode = keyCode,
            shiftKey = shiftKey,
            ctrlKey = ctrlKey,
            altKey = altKey,
            metaKey = metaKey,
            text = text
        )
    }

    suspend fun dispatchFocusEvent(focused: Boolean) {
        val impl = activeWebViewImpl(autoCreate = true)
            ?: throw UnsupportedBackendCapabilityException(
                capability = "WebView.dispatchFocusEvent",
                backendName = "WebView",
                message = "No WebViewNativeImpl provider registered in WebViewExtension."
            )
        impl.dispatchFocusEvent(focused)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : WebViewCapability> getCapability(capabilityClass: KClass<T>): T? {
        val impl = activeWebViewImpl(autoCreate = false)
        if (capabilityClass == WebViewDevToolsSession::class) {
            if (impl != null && impl.getCapability(WebViewDevToolsSession::class) == null) {
                return null
            }
            return devToolsSessionAdapter as T
        }
        return impl?.getCapability(capabilityClass)
    }

    inline fun <reified T : WebViewCapability> getCapability(): T? = getCapability(T::class)

    fun requestContextMenuHitTest(x: Float, y: Float): WebViewContextMenuTarget? =
        activeWebViewImpl(autoCreate = false)?.requestContextMenuHitTest(x, y)

    protected override fun onAncestorHierarchyChanged() {
        super.onAncestorHierarchyChanged()
        refreshColorSchemeFromHierarchy()
    }

    override fun applyStyleSheet(styleSheet: CssStyleSheet, viewportWidthPx: Int) {
        super.applyStyleSheet(styleSheet, viewportWidthPx)
        refreshColorSchemeFromHierarchy()
    }

    override fun applyComputedStyle(style: ComputedStyle) {
        super.applyComputedStyle(style)
        refreshColorSchemeFromHierarchy()
    }

    private fun refreshColorSchemeFromHierarchy(force: Boolean = false) {
        bindThemeObservers()
        applyResolvedColorScheme(WebViewThemeResolver.resolveTheme(this, config.themeMode), force = force)
    }

    override fun dispose() {
        isInnerTextInputFocused = false
        InputFocusManager.setEditableInputFocused(false, this)
        boundApplication?.removeThemeChangeListener(appThemeChangeListener)
        boundApplication = null
        if (systemThemeHookInstalled) {
            SystemThemeDetector.removeSystemThemeListener(systemThemeChangeListener)
            systemThemeHookInstalled = false
        }
        clearAncestorThemeObservers()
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
        val extFactory = WebViewExtension.ensureProviderInstalled() ?: return null
        val created = extFactory.invoke(config)
        standaloneWebViewImpl = created
        syncWebViewStateTo(created, loadPendingPage = false)
        return created
    }

    private fun bindThemeObservers() {
        if (isDisposed) return
        val currentApp = Application.current
        if (boundApplication !== currentApp) {
            boundApplication?.removeThemeChangeListener(appThemeChangeListener)
            boundApplication = currentApp
            currentApp?.addThemeChangeListener(appThemeChangeListener)
        }
        if (!systemThemeHookInstalled) {
            SystemThemeDetector.addSystemThemeListener(systemThemeChangeListener)
            systemThemeHookInstalled = true
        }
        clearAncestorThemeObservers()
        var cur: AbstractComponent? = parent
        while (cur != null) {
            if (cur is ThemeScope) {
                ancestorThemeScopeDisposables.add(cur.addThemeModeListener(ancestorThemeModeListener))
            }
            cur = cur.parent
        }
    }

    private fun clearAncestorThemeObservers() {
        for (disposable in ancestorThemeScopeDisposables) {
            disposable.dispose()
        }
        ancestorThemeScopeDisposables.clear()
    }

    private fun applyResolvedColorScheme(
        resolved: ThemeMode,
        force: Boolean = false,
        targetImpl: WebViewNativeImpl<*>? = activeWebViewImpl(autoCreate = false)
    ) {
        if (isDisposed) return
        val normalized = if (resolved == ThemeMode.DARK) ThemeMode.DARK else ThemeMode.LIGHT
        if (!force && lastSyncedResolvedTheme == normalized) return
        lastSyncedResolvedTheme = normalized
        targetImpl?.setColorScheme(normalized)
    }

    private fun syncWebViewStateTo(impl: WebViewNativeImpl<*>, loadPendingPage: Boolean = true) {
        bindThemeObservers()
        applyResolvedColorScheme(WebViewThemeResolver.resolveTheme(this, config.themeMode), force = true, targetImpl = impl)
        impl.setContentInsets(contentInsets)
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
        impl.getCapability(WebViewDevToolsSession::class)?.let { devTools ->
            devTools.setAttached(devToolsAttachedFlag)
            for (listener in devToolsEventListeners) {
                devTools.addEventListener(listener)
            }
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
