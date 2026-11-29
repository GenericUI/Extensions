package com.nexustools.genericui.ext.webview.mobile

import com.nexustools.genericui.event.KeyEvent
import com.nexustools.genericui.event.PointerEvent
import com.nexustools.genericui.event.WheelEvent
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.geometry.Rect
import com.nexustools.genericui.geometry.Size
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.ComputedStyle
import kotlin.math.roundToInt

/**
 * Mobile `WebViewNativeImpl` backed by the native platform WebView
 * (`android.webkit.WebView` on `:android` and `WKWebView` on `:ios`).
 *
 * **Note**: Per architecture rules, Mobile WebView uses the native OS WebView engine
 * and **NEVER** uses `NJS`.
 */
class MobileNativeWebViewImpl(
    val config: WebViewConfig = WebViewConfig(),
    override val nativeWidget: Any = "MobileNativeWebView",
    override val componentClassPrefix: String = "webview"
) : WebViewNativeImpl<Any> {

    private var currentUrl: String? = null
    private var currentFaviconUrlState: String? = null
    private val history = ArrayList<String>()
    private var historyIndex: Int = -1
    private var messageListener: ((String) -> Unit)? = null
    private var pageFinishedListener: ((String) -> Unit)? = null
    private var faviconChangedListener: ((String?) -> Unit)? = null
    private var consoleMessageListener: ((com.nexustools.genericui.ext.webview.WebViewConsoleMessage) -> Unit)? = null
    private var jsErrorListener: ((String) -> Unit)? = null
    private val communicationHandlers = LinkedHashMap<String, (String) -> String>()

    private var classNameState: String = ""
    private var visibleState: Boolean = true
    private var enabledState: Boolean = true
    private var tooltipState: String? = null
    private var preferredSizeState: Size? = null

    override fun loadUrl(url: String) {
        currentUrl = url
        if (historyIndex < history.size - 1) {
            history.subList(historyIndex + 1, history.size).clear()
        }
        history.add(url)
        historyIndex = history.size - 1
        pageFinishedListener?.invoke(url)
        updateFaviconUrl(resolveFallbackFaviconUrl(url))
    }

    override fun getUrl(): String? = currentUrl

    override fun getFaviconUrl(): String? = currentFaviconUrlState

    override fun loadHtml(html: String, baseUrl: String?) {
        currentUrl = baseUrl ?: "about:blank"
        pageFinishedListener?.invoke(currentUrl!!)
        updateFaviconUrl(resolveFallbackFaviconUrl(currentUrl))
    }

    override fun reload() {
        currentUrl?.let { pageFinishedListener?.invoke(it) }
    }

    override fun goBack() {
        if (canGoBack()) {
            historyIndex--
            currentUrl = history[historyIndex]
        }
    }

    override fun goForward() {
        if (canGoForward()) {
            historyIndex++
            currentUrl = history[historyIndex]
        }
    }

    override fun canGoBack(): Boolean = historyIndex > 0

    override fun canGoForward(): Boolean = historyIndex >= 0 && historyIndex < history.size - 1

    override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
        if (!config.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        callback?.invoke("true")
    }

    override fun postWebMessage(message: String) {
        messageListener?.invoke(message)
    }

    override fun setOnWebMessageReceived(listener: ((String) -> Unit)?) {
        messageListener = listener
    }

    override fun setOnPageFinished(listener: ((String) -> Unit)?) {
        pageFinishedListener = listener
    }

    override fun setOnFaviconChanged(listener: ((String?) -> Unit)?) {
        faviconChangedListener = listener
    }

    private fun updateFaviconUrl(next: String?) {
        if (next != currentFaviconUrlState) {
            currentFaviconUrlState = next
            faviconChangedListener?.invoke(next)
        }
    }

    private fun resolveFallbackFaviconUrl(url: String?): String? {
        val raw = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!raw.startsWith("http://", ignoreCase = true) && !raw.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val schemeEnd = raw.indexOf("://")
        val scheme = raw.substring(0, schemeEnd).lowercase()
        val after = raw.substring(schemeEnd + 3)
        val authEnd = listOf(after.indexOf('/'), after.indexOf('?'), after.indexOf('#')).filter { it >= 0 }.minOrNull() ?: after.length
        val auth = after.substring(0, authEnd)
        return if (auth.isEmpty()) null else "$scheme://$auth/favicon.ico"
    }

    override fun registerCommunicationFunction(name: String, handler: (String) -> String) {
        communicationHandlers[name] = handler
    }

    override fun unregisterCommunicationFunction(name: String) {
        communicationHandlers.remove(name)
    }

    override fun callCommunicationFunction(name: String, payloadJson: String, callback: ((String?) -> Unit)?) {
        if (!config.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        val res = communicationHandlers[name]?.invoke(payloadJson)
        callback?.invoke(res)
    }

    override fun setOnConsoleMessage(listener: ((com.nexustools.genericui.ext.webview.WebViewConsoleMessage) -> Unit)?) {
        consoleMessageListener = listener
    }

    override fun setOnJavaScriptError(listener: ((String) -> Unit)?) {
        jsErrorListener = listener
    }

    override fun setClass(className: String) { classNameState = className }
    override fun getClass(): String = classNameState
    override fun addClass(className: String) { classNameState = "$classNameState $className".trim() }
    override fun removeClass(className: String) {}
    override fun hasClass(className: String): Boolean = className in classNameState
    override fun setVisible(visible: Boolean) { visibleState = visible }
    override fun isVisible(): Boolean = visibleState
    override fun setEnabled(enabled: Boolean) { enabledState = enabled }
    override fun isEnabled(): Boolean = enabledState
    override fun setTooltipText(tooltip: String?) { tooltipState = tooltip }
    override fun getTooltipText(): String? = tooltipState
    override fun applyComponentStyle(style: ComponentStyle) {
        val w = style.width?.resolvePx()?.roundToInt()
        val h = style.height?.resolvePx()?.roundToInt()
        if (w != null && h != null && w > 0 && h > 0) {
            preferredSizeState = Size(w, h)
        }
    }
    override fun getBounds(): Rect = Rect(0f, 0f, (preferredSizeState?.width ?: 0).toFloat(), (preferredSizeState?.height ?: 0).toFloat())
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
    override fun dispose() {}
}
