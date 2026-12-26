package com.nexustools.genericui.ext.webview.desktop

import com.nexustools.genericui.desktop.core.DesktopBaseNativeImpl
import com.nexustools.genericui.desktop.core.DesktopInteractiveSurfaceSpec
import com.nexustools.genericui.desktop.core.DesktopNativeWidget
import com.nexustools.genericui.system.surface.SystemSurfaceWidgetHooks
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.webview.WebViewCapability
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.WebViewDevToolsSession
import com.nexustools.genericui.ext.webview.WebViewRuntimeDiagnostics
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewWorkerHostSession
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.genericui.style.css.ComponentStyle
import kotlin.math.roundToInt
import kotlin.reflect.KClass

/**
 * Native desktop (`:windows`, `:macos`, `:gtk`, `:kde`) [WebViewNativeImpl] backed by an isolated
 * per-instance `genericui-webview-process` worker binary running Alien + Companion Extensions +
 * `NJS` over `knode:extensions:ipc` and compositing incoming RGBA tiles onto a
 * [DesktopInteractiveSurfaceSpec].
 */
internal class DesktopAlienNjsWebViewImpl(
    val config: WebViewConfig = WebViewConfig()
) : DesktopBaseNativeImpl<DesktopNativeWidget>(
    nativeWidget = SystemSurfaceWidgetHooks.createInteractiveSurfaceHandle?.invoke("AlienNjsWebView")?.handle as? DesktopNativeWidget
        ?: DesktopNativeWidget("Desktop", "AlienNjsWebView"),
    componentClassPrefix = "webview"
), WebViewNativeImpl<DesktopNativeWidget> {

    val workerSession: WebViewWorkerHostSession = WebViewWorkerHostSession(config)

    private var userPointerDown: ((PointerEvent) -> Unit)? = null
    private var userPointerMove: ((PointerEvent) -> Unit)? = null
    private var userPointerUp: ((PointerEvent) -> Unit)? = null
    private var userWheel: ((WheelEvent) -> Unit)? = null
    private var userKeyDown: ((KeyEvent) -> Unit)? = null
    private var userKeyUp: ((KeyEvent) -> Unit)? = null
    private var viewportRedrawListener: (() -> Unit)? = null
    private var explicitContentInsets: EdgeInsets = EdgeInsets.ZERO
    private var autoGlassTopPx: Float = 0f
    private var autoGlassBottomPx: Float = 0f
    private var autoGlassLeftPx: Float = 0f
    private var autoGlassRightPx: Float = 0f

    override val participatesInGlassUnderscroll: Boolean
        get() = true

    init {
        DesktopInteractiveSurfaceSpec(
            surfaceWidth = { workerSession.framebuffer.width },
            surfaceHeight = { workerSession.framebuffer.height },
            swapCount = { workerSession.framebuffer.frameSequence },
            captureRgba = { workerSession.framebuffer.copyRgbaSnapshot() },
            captureBgra = { workerSession.framebuffer.copyBgraSnapshot() },
            resizeSurface = { w, h -> workerSession.resizeSmart(w, h) },
            preferHardwareStretchBlit = false,
            suppressDefaultBorder = true,
            contentFitMode = { ObjectFit.FILL }
        ).attachTo(nativeWidget)

        workerSession.onViewportRedraw = {
            val seq = workerSession.framebuffer.frameSequence
            nativeWidget.interactiveSurfaceSpec?.dispatchBeforePresentFrame(seq, 0.0)
            DesktopNativeWidget.notifySurfaceFrameReady(nativeWidget)
            viewportRedrawListener?.invoke()
        }

        super.setOnPointerDown { ev ->
            workerSession.dispatchPointerEventSmart("down", ev.x, ev.y, ev.button)
            userPointerDown?.invoke(ev)
        }
        super.setOnPointerMove { ev ->
            workerSession.dispatchPointerEventSmart("move", ev.x, ev.y, ev.button)
            userPointerMove?.invoke(ev)
        }
        super.setOnPointerUp { ev ->
            workerSession.dispatchPointerEventSmart("up", ev.x, ev.y, ev.button)
            if (ev.button == 2 && workerSession.onWebViewContextMenuRequested != null) {
                workerSession.dispatchContextMenuHitTestSmart(ev.x, ev.y)
            }
            userPointerUp?.invoke(ev)
        }
        super.setOnContextMenu { ev ->
            if (workerSession.onWebViewContextMenuRequested != null) {
                workerSession.dispatchContextMenuHitTestSmart(ev.x, ev.y)
            }
        }
        super.setOnWheel { ev ->
            workerSession.dispatchWheelEventSmart(ev.x, ev.y, ev.deltaX, ev.deltaY)
            userWheel?.invoke(ev)
        }
        super.setOnKeyDown { ev ->
            workerSession.dispatchKeyEventSmart(
                kind = "keydown",
                key = ev.key,
                code = ev.code,
                keyCode = ev.keyCode,
                shift = ev.shiftKey,
                ctrl = ev.ctrlKey,
                alt = ev.altKey,
                meta = ev.metaKey
            )
            userKeyDown?.invoke(ev)
        }
        super.setOnKeyUp { ev ->
            workerSession.dispatchKeyEventSmart(
                kind = "keyup",
                key = ev.key,
                code = ev.code,
                keyCode = ev.keyCode,
                shift = ev.shiftKey,
                ctrl = ev.ctrlKey,
                alt = ev.altKey,
                meta = ev.metaKey
            )
            userKeyUp?.invoke(ev)
        }

        workerSession.ensureStartedSmart()
    }

    override fun applyComponentStyle(style: ComponentStyle) {
        super<DesktopBaseNativeImpl>.applyComponentStyle(style)
        val w = style.width?.resolvePx()?.roundToInt()
        val h = style.height?.resolvePx()?.roundToInt()
        if (w != null && h != null && w > 0 && h > 0) {
            workerSession.resizeSmart(w, h)
        }
    }

    override fun setOnPointerDown(listener: ((PointerEvent) -> Unit)?) {
        userPointerDown = listener
    }

    override fun setOnPointerMove(listener: ((PointerEvent) -> Unit)?) {
        userPointerMove = listener
    }

    override fun setOnPointerUp(listener: ((PointerEvent) -> Unit)?) {
        userPointerUp = listener
    }

    override fun setOnWheel(listener: ((WheelEvent) -> Unit)?) {
        userWheel = listener
    }

    override fun setOnKeyDown(listener: ((KeyEvent) -> Unit)?) {
        userKeyDown = listener
    }

    override fun setOnKeyUp(listener: ((KeyEvent) -> Unit)?) {
        userKeyUp = listener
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
        workerSession.resizeSmart(width, height)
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

    override fun onAutoGlassContentInsetsChanged(
        topPx: Float,
        bottomPx: Float,
        leftPx: Float,
        rightPx: Float
    ) {
        val t = topPx.coerceAtLeast(0f)
        val b = bottomPx.coerceAtLeast(0f)
        val l = leftPx.coerceAtLeast(0f)
        val r = rightPx.coerceAtLeast(0f)
        if (autoGlassTopPx == t && autoGlassBottomPx == b && autoGlassLeftPx == l && autoGlassRightPx == r) {
            return
        }
        autoGlassTopPx = t
        autoGlassBottomPx = b
        autoGlassLeftPx = l
        autoGlassRightPx = r
        syncComposedContentInsets()
    }

    override fun setContentInsets(insets: EdgeInsets) {
        if (explicitContentInsets == insets) return
        explicitContentInsets = insets
        syncComposedContentInsets()
    }

    private fun syncComposedContentInsets() {
        val top = explicitContentInsets.top.coerceAtLeast(0).toFloat() + autoGlassTopPx
        val right = explicitContentInsets.right.coerceAtLeast(0).toFloat() + autoGlassRightPx
        val bottom = explicitContentInsets.bottom.coerceAtLeast(0).toFloat() + autoGlassBottomPx
        val left = explicitContentInsets.left.coerceAtLeast(0).toFloat() + autoGlassLeftPx
        workerSession.setContentInsetsSmart(top = top, right = right, bottom = bottom, left = left)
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
}
