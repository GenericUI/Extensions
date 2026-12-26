package com.nexustools.genericui.ext.webview.swing

import com.nexustools.genericui.ext.webview.WebViewCapability
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.WebViewDevToolsSession
import com.nexustools.genericui.ext.webview.WebViewRuntimeDiagnostics
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.swing.SwingBaseNativeImpl
import javax.swing.JComponent
import javax.swing.SwingUtilities
import kotlin.math.roundToInt
import kotlin.reflect.KClass

/**
 * Swing desktop implementation of [WebViewNativeImpl] backed by an isolated child JVM OS worker
 * process running the Alien + NJS Web engine over `knode:extensions:ipc` and rendering dirty
 * RGBA tiles onto a [WebViewSwingPanel] (never using `JEditorPane`).
 */
class SwingAlienNjsWebViewImpl(
    val config: WebViewConfig = WebViewConfig()
) : SwingBaseNativeImpl(
    baseWidget = createPanelPlaceholder(),
    componentClassPrefix = "webview"
), WebViewNativeImpl<JComponent> {

    val workerSession: WebViewWorkerHostSession = WebViewWorkerHostSession(config)
    private val viewportPanel: WebViewSwingPanel = WebViewSwingPanel(workerSession)
    private var viewportRedrawListener: (() -> Unit)? = null

    init {
        viewportPanel.preferredSize = java.awt.Dimension(
            config.initialViewportWidth.coerceAtLeast(1),
            config.initialViewportHeight.coerceAtLeast(1)
        )
        viewportPanel.onContextMenuRequested = { x, y ->
            if (workerSession.onWebViewContextMenuRequested != null) {
                workerSession.dispatchContextMenuHitTestSmart(x, y)
            }
        }
        baseWidget.layout = java.awt.BorderLayout()
        baseWidget.add(viewportPanel, java.awt.BorderLayout.CENTER)
        workerSession.onViewportRedraw = {
            SwingUtilities.invokeLater {
                viewportPanel.repaint()
            }
            viewportRedrawListener?.invoke()
        }
        workerSession.onFullscreenRequested = { fullscreen ->
            val window = SwingUtilities.getWindowAncestor(viewportPanel)
            if (window != null) {
                val device = window.graphicsConfiguration?.device
                    ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
                if (device.isFullScreenSupported) {
                    device.fullScreenWindow = if (fullscreen) window else null
                }
            }
        }
        workerSession.ensureStartedSmart()
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super<SwingBaseNativeImpl>.applyComponentStyle(style)
        val w = style.width?.resolvePx()?.roundToInt()
        val h = style.height?.resolvePx()?.roundToInt()
        if (w != null && h != null && w > 0 && h > 0) {
            viewportPanel.preferredSize = java.awt.Dimension(w, h)
            workerSession.resizeSmart(w, h)
        }
    }

    override fun loadUrl(url: String) {
        workerSession.loadUrlSmart(url)
    }

    override fun getUrl(): String? = workerSession.getCurrentUrl()

    override fun getTitle(): String? = workerSession.getCurrentTitle()

    override fun getFaviconUrl(): String? = workerSession.getCurrentFaviconUrl()

    override fun isLoading(): Boolean = workerSession.isLoading()

    override fun loadHtml(html: String, baseUrl: String?) {
        workerSession.loadHtmlSmart(html, baseUrl)
    }

    override fun reload() {
        workerSession.reloadSmart()
    }

    override fun stopLoading() {
        workerSession.stopLoadingSmart()
    }

    override fun goBack() {
        workerSession.goBackSmart()
    }

    override fun goForward() {
        workerSession.goForwardSmart()
    }

    override fun canGoBack(): Boolean = workerSession.canGoBack()

    override fun canGoForward(): Boolean = workerSession.canGoForward()

    override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
        workerSession.evaluateJavascriptSmart(script, callback)
    }

    override fun postWebMessage(message: String) {
        workerSession.postWebMessageSmart(message)
    }

    override fun setOnWebMessageReceived(listener: ((String) -> Unit)?) {
        workerSession.onWebMessageReceived = listener
    }

    override fun setOnPageFinished(listener: ((String) -> Unit)?) {
        workerSession.onPageFinished = listener
    }

    override fun setOnTitleChanged(listener: ((String) -> Unit)?) {
        workerSession.onTitleChanged = listener
    }

    override fun setOnFaviconChanged(listener: ((String?) -> Unit)?) {
        workerSession.onFaviconChanged = listener
    }

    override fun setOnLoadingChanged(listener: ((Boolean) -> Unit)?) {
        workerSession.onLoadingChanged = listener
    }

    override fun setOnNavStateChanged(listener: ((canGoBack: Boolean, canGoForward: Boolean) -> Unit)?) {
        workerSession.onNavStateChanged = listener
    }

    override fun registerCommunicationFunction(name: String, handler: (String) -> String) {
        workerSession.registerCommunicationFunctionSmart(name, handler)
    }

    override fun unregisterCommunicationFunction(name: String) {
        workerSession.unregisterCommunicationFunctionSmart(name)
    }

    override fun callCommunicationFunction(
        name: String,
        payloadJson: String,
        callback: ((String?) -> Unit)?
    ) {
        workerSession.callCommunicationFunctionSmart(name, payloadJson, callback)
    }

    override fun setOnConsoleMessage(listener: ((WebViewConsoleMessage) -> Unit)?) {
        workerSession.onConsoleMessage = listener
    }

    override fun setOnJavaScriptError(listener: ((String) -> Unit)?) {
        workerSession.onJavaScriptError = listener
    }

    override fun resizeViewport(width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        viewportPanel.preferredSize = java.awt.Dimension(w, h)
        workerSession.resizeSmart(w, h)
        if (SwingUtilities.isEventDispatchThread()) {
            viewportPanel.revalidate()
            viewportPanel.repaint()
        } else {
            SwingUtilities.invokeLater {
                viewportPanel.revalidate()
                viewportPanel.repaint()
            }
        }
    }

    override fun captureViewportRgba(): ByteArray =
        workerSession.framebuffer.copyRgbaSnapshot()

    private val runtimeDiagnosticsCapability = object : WebViewRuntimeDiagnostics {
        override fun getWorkerProcessId(): Long? = workerSession.currentWorkerPid
    }

    private val devToolsSessionCapability = object : WebViewDevToolsSession {
        override suspend fun sendCommand(method: String, paramsJson: String): String =
            workerSession.sendDevToolsCommand(method, paramsJson)

        override fun setAttached(attached: Boolean) {
            workerSession.setDevToolsAttached(attached)
        }

        override fun addEventListener(listener: (method: String, paramsJson: String) -> Unit) {
            workerSession.addDevToolsEventListener(listener)
        }

        override fun removeEventListener(listener: (method: String, paramsJson: String) -> Unit) {
            workerSession.removeDevToolsEventListener(listener)
        }
    }

    override fun captureViewportSize(): Pair<Int, Int> =
        workerSession.framebuffer.copySize()

    override fun setViewportRedrawListener(listener: (() -> Unit)?) {
        viewportRedrawListener = listener
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : WebViewCapability> getCapability(capabilityClass: KClass<T>): T? = when (capabilityClass) {
        WebViewRuntimeDiagnostics::class -> runtimeDiagnosticsCapability as T
        WebViewDevToolsSession::class -> devToolsSessionCapability as T
        else -> null
    }

    override fun setOnInspectNodeRequested(listener: ((nodeId: Int, x: Float, y: Float) -> Unit)?) {
        workerSession.onInspectNodeRequested = listener
    }

    override fun setOnWebViewContextMenuRequested(listener: ((com.nexustools.genericui.ext.webview.WebViewContextMenuTarget) -> Unit)?) {
        workerSession.onWebViewContextMenuRequested = listener
    }

    override fun requestContextMenuHitTest(x: Float, y: Float): com.nexustools.genericui.ext.webview.WebViewContextMenuTarget? =
        workerSession.requestContextMenuHitTest(x, y)

    override fun setColorScheme(resolvedTheme: com.nexustools.genericui.enums.ui.ThemeMode) {
        workerSession.setColorSchemeSmart(resolvedTheme == com.nexustools.genericui.enums.ui.ThemeMode.DARK)
    }

    override fun setContentInsets(insets: EdgeInsets) {
        workerSession.setContentInsetsSmart(
            top = insets.top.coerceAtLeast(0).toFloat(),
            right = insets.right.coerceAtLeast(0).toFloat(),
            bottom = insets.bottom.coerceAtLeast(0).toFloat(),
            left = insets.left.coerceAtLeast(0).toFloat()
        )
    }

    override fun addUserScript(script: String) {
        workerSession.addUserScriptSmart(script)
    }

    override fun clearUserScripts() {
        workerSession.clearUserScriptsSmart()
    }

    override suspend fun clearHttpCache() {
        workerSession.clearHttpCache()
    }

    override suspend fun exportImage(): com.nexustools.genericui.image.ImageBuffer {
        workerSession.requestFreshFrameSuspend()
        val (w, h) = workerSession.framebuffer.copySize()
        val rgba = workerSession.framebuffer.copyRgbaSnapshot()
        return com.nexustools.genericui.image.ImageBuffer(
            width = w.coerceAtLeast(1),
            height = h.coerceAtLeast(1),
            pixelFormat = com.nexustools.genericui.image.PixelFormat.RGBA_8888,
            bytes = rgba
        )
    }

    override suspend fun dispatchPointerEvent(
        kind: com.nexustools.genericui.ext.webview.WebViewPointerEventKind,
        x: Float,
        y: Float,
        button: Int,
        buttons: Int,
        shiftKey: Boolean,
        ctrlKey: Boolean,
        altKey: Boolean,
        metaKey: Boolean
    ) {
        val kindStr = when (kind) {
            com.nexustools.genericui.ext.webview.WebViewPointerEventKind.MOVE -> "move"
            com.nexustools.genericui.ext.webview.WebViewPointerEventKind.DOWN -> "down"
            com.nexustools.genericui.ext.webview.WebViewPointerEventKind.UP -> "up"
            com.nexustools.genericui.ext.webview.WebViewPointerEventKind.ENTER -> "enter"
            com.nexustools.genericui.ext.webview.WebViewPointerEventKind.LEAVE -> "leave"
            com.nexustools.genericui.ext.webview.WebViewPointerEventKind.CANCEL -> "cancel"
        }
        workerSession.dispatchPointerEventSuspend(
            kind = kindStr,
            x = x,
            y = y,
            button = button,
            buttons = buttons,
            shift = shiftKey,
            ctrl = ctrlKey,
            alt = altKey,
            meta = metaKey
        )
    }

    override suspend fun dispatchWheelEvent(
        x: Float,
        y: Float,
        deltaX: Float,
        deltaY: Float,
        shiftKey: Boolean,
        ctrlKey: Boolean,
        altKey: Boolean,
        metaKey: Boolean
    ) {
        workerSession.dispatchWheelEventSuspend(
            x = x,
            y = y,
            deltaX = deltaX,
            deltaY = deltaY,
            shift = shiftKey,
            ctrl = ctrlKey,
            alt = altKey,
            meta = metaKey
        )
    }

    override suspend fun dispatchKeyEvent(
        kind: com.nexustools.genericui.ext.webview.WebViewKeyEventKind,
        key: String,
        code: String,
        keyCode: Int,
        shiftKey: Boolean,
        ctrlKey: Boolean,
        altKey: Boolean,
        metaKey: Boolean,
        text: String
    ) {
        val kindStr = if (kind == com.nexustools.genericui.ext.webview.WebViewKeyEventKind.KEY_DOWN) "keydown" else "keyup"
        workerSession.dispatchKeyEventSuspend(
            kind = kindStr,
            key = key,
            code = code,
            keyCode = keyCode,
            shift = shiftKey,
            ctrl = ctrlKey,
            alt = altKey,
            meta = metaKey,
            text = text
        )
    }

    override suspend fun dispatchFocusEvent(focused: Boolean) {
        workerSession.dispatchFocusEventSuspend(focused)
    }

    override fun dispose() {
        workerSession.disposeSmart()
        super.dispose()
    }

    private companion object {
        fun createPanelPlaceholder(): javax.swing.JPanel = javax.swing.JPanel()
    }
}
