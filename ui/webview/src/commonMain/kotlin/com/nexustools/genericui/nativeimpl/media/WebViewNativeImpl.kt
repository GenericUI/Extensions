package com.nexustools.genericui.nativeimpl.media

import com.nexustools.genericui.core.NativeImpl
import com.nexustools.genericui.exception.UnsupportedBackendCapabilityException
import com.nexustools.genericui.ext.webview.WebViewCapability
import com.nexustools.genericui.ext.webview.WebViewKeyEventKind
import com.nexustools.genericui.ext.webview.WebViewPointerEventKind
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageEncodeOptions
import com.nexustools.genericui.image.ImageLoader
import kotlin.reflect.KClass

/**
 * Low-level native bridge contract used by the `:extensions:webview` extension ([com.nexustools.genericui.ext.webview.WebView]).
 *
 * - On Desktop (`:desktop` / `:windows`, `:macos`, `:gtk`, `:kde`, `:swing`), backed by an isolated
 *   per-instance Alien + Companion Extensions (`svg`, `canvas2d`, `canvas3d`, `media`) + `NJS`
 *   worker process communicating over `knode:extensions:ipc`.
 * - On Mobile (`:android` `android.webkit.WebView`, `:ios` `WKWebView`) and `:web` (`<iframe>`),
 *   backed by the native platform WebView (without NJS).
 */
interface WebViewNativeImpl<out W> : NativeImpl<W> {
    fun loadUrl(url: String)
    fun getUrl(): String?
    fun getTitle(): String? = null
    fun getFaviconUrl(): String? = null
    fun isLoading(): Boolean = false
    fun loadHtml(html: String, baseUrl: String? = null)
    fun reload()
    fun stopLoading() {}
    fun goBack()
    fun goForward()
    fun canGoBack(): Boolean
    fun canGoForward(): Boolean
    fun evaluateJavascript(script: String, callback: ((String?) -> Unit)? = null)
    fun postWebMessage(message: String)
    fun setOnWebMessageReceived(listener: ((String) -> Unit)?)
    fun setOnPageFinished(listener: ((String) -> Unit)?)
    fun setOnTitleChanged(listener: ((String) -> Unit)?) {}
    fun setOnFaviconChanged(listener: ((String?) -> Unit)?) {}
    fun setOnLoadingChanged(listener: ((Boolean) -> Unit)?) {}
    fun setOnNavStateChanged(listener: ((canGoBack: Boolean, canGoForward: Boolean) -> Unit)?) {}
    fun registerCommunicationFunction(name: String, handler: (String) -> String)
    fun unregisterCommunicationFunction(name: String)
    fun callCommunicationFunction(name: String, payloadJson: String = "", callback: ((String?) -> Unit)? = null)
    fun setOnConsoleMessage(listener: ((com.nexustools.genericui.ext.webview.WebViewConsoleMessage) -> Unit)?)
    fun setOnJavaScriptError(listener: ((String) -> Unit)?)
    fun resizeViewport(width: Int, height: Int) {}
    fun captureViewportRgba(): ByteArray? = null
    fun captureViewportSize(): Pair<Int, Int>? = null
    fun setViewportRedrawListener(listener: (() -> Unit)?) {}
    fun <T : WebViewCapability> getCapability(capabilityClass: KClass<T>): T? = null
    fun setOnInspectNodeRequested(listener: ((nodeId: Int, x: Float, y: Float) -> Unit)?) {}
    fun setOnWebViewContextMenuRequested(listener: ((target: com.nexustools.genericui.ext.webview.WebViewContextMenuTarget) -> Unit)?) {}
    fun requestContextMenuHitTest(x: Float, y: Float): com.nexustools.genericui.ext.webview.WebViewContextMenuTarget? = null
    fun setColorScheme(resolvedTheme: com.nexustools.genericui.enums.ui.ThemeMode) {}
    fun setContentInsets(insets: EdgeInsets) {}
    fun addUserScript(script: String) {}
    fun clearUserScripts() {}
    suspend fun clearHttpCache() {}

    suspend fun exportImage(): ImageBuffer {
        throw UnsupportedBackendCapabilityException(
            capability = "WebView.exportImage",
            backendName = this::class.simpleName ?: "WebView",
            message = "exportImage is not supported on this WebView backend."
        )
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
        throw UnsupportedBackendCapabilityException(
            capability = "WebView.dispatchPointerEvent",
            backendName = this::class.simpleName ?: "WebView",
            message = "Synthetic pointer event injection is not supported on this WebView backend."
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
        throw UnsupportedBackendCapabilityException(
            capability = "WebView.dispatchWheelEvent",
            backendName = this::class.simpleName ?: "WebView",
            message = "Synthetic wheel event injection is not supported on this WebView backend."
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
        throw UnsupportedBackendCapabilityException(
            capability = "WebView.dispatchKeyEvent",
            backendName = this::class.simpleName ?: "WebView",
            message = "Synthetic key event injection is not supported on this WebView backend."
        )
    }

    suspend fun dispatchFocusEvent(focused: Boolean) {
        throw UnsupportedBackendCapabilityException(
            capability = "WebView.dispatchFocusEvent",
            backendName = this::class.simpleName ?: "WebView",
            message = "Synthetic focus event injection is not supported on this WebView backend."
        )
    }
}
