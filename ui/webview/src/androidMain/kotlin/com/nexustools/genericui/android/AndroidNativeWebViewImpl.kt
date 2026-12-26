package com.nexustools.genericui.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.WebViewKeyEventKind
import com.nexustools.genericui.ext.webview.WebViewPointerEventKind
import com.nexustools.genericui.ext.webview.WebViewThemeResolver
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import kotlinx.coroutines.CompletableDeferred
import kotlin.coroutines.cancellation.CancellationException

/**
 * Android `WebViewNativeImpl` backed by a real `android.webkit.WebView` instance.
 *
 * **Strictly Android Native WebKit — Never Uses NJS.**
 */
internal class AndroidNativeWebViewImpl(
    val config: WebViewConfig = WebViewConfig()
) : AndroidBaseNativeImpl("android.webkit.WebView", "webview"), WebViewNativeImpl<AndroidViewHandle> {

    private var currentUrl: String? = null
    private var currentTitleState: String? = null
    private var currentFaviconUrlState: String? = null
    private var loadingState: Boolean = false
    private var lastLoadedHtml: String? = null
    private val history = ArrayList<String>()
    private var historyIndex: Int = -1
    private var lastReportedCanGoBack: Boolean = false
    private var lastReportedCanGoForward: Boolean = false
    private var messageListener: ((String) -> Unit)? = null
    private var pageFinishedListener: ((String) -> Unit)? = null
    private var titleChangedListener: ((String) -> Unit)? = null
    private var faviconChangedListener: ((String?) -> Unit)? = null
    private var loadingChangedListener: ((Boolean) -> Unit)? = null
    private var navStateChangedListener: ((canGoBack: Boolean, canGoForward: Boolean) -> Unit)? = null
    private var consoleMessageListener: ((WebViewConsoleMessage) -> Unit)? = null
    private var jsErrorListener: ((String) -> Unit)? = null
    private val communicationHandlers = LinkedHashMap<String, (String) -> String>()
    private var resolvedThemeState: ThemeMode = WebViewThemeResolver.resolveTheme(configMode = config.themeMode)

    init {
        nativeWidget.attributes["javaScriptEnabled"] = config.enableJavaScript.toString()
        nativeWidget.attributes["domStorageEnabled"] = config.domStorageEnabled.toString()
        nativeWidget.attributes["allowFileAccess"] = config.allowFileAccess.toString()
        nativeWidget.attributes["colorScheme"] = resolvedThemeState.bsThemeValue
        config.userAgentOverride?.let { nativeWidget.attributes["userAgent"] = it }
    }

    private fun reportAndroidError(contextLabel: String, err: Throwable) {
        if (err is CancellationException || err is Error) throw err
        jsErrorListener?.invoke("$contextLabel: ${err.message ?: err::class.simpleName}")
    }

    private fun updateLoadingState(loading: Boolean) {
        if (loadingState != loading) {
            loadingState = loading
            loadingChangedListener?.invoke(loading)
        }
    }

    private fun notifyNavStateChanged() {
        val back = canGoBack()
        val fwd = canGoForward()
        if (back != lastReportedCanGoBack || fwd != lastReportedCanGoForward) {
            lastReportedCanGoBack = back
            lastReportedCanGoForward = fwd
            navStateChangedListener?.invoke(back, fwd)
        }
    }

    @Suppress("DEPRECATION")
    private fun applyColorSchemeToSettings(settings: WebSettings, theme: ThemeMode) {
        val isDark = theme == ThemeMode.DARK
        if (Build.VERSION.SDK_INT >= 33) {
            settings.isAlgorithmicDarkeningAllowed = isDark
        } else if (Build.VERSION.SDK_INT >= 29) {
            settings.forceDark = if (isDark) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF
        }
    }

    override fun setColorScheme(resolvedTheme: ThemeMode) {
        val normalized = if (resolvedTheme == ThemeMode.DARK) ThemeMode.DARK else ThemeMode.LIGHT
        resolvedThemeState = normalized
        nativeWidget.attributes["colorScheme"] = normalized.bsThemeValue
        val view = nativeWidget.androidView as? WebView ?: return
        AndroidViewHandle.runOnMainThread {
            try {
                applyColorSchemeToSettings(view.settings, normalized)
            } catch (t: Throwable) {
                reportAndroidError("WebView.setColorScheme", t)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun createDefaultAndroidView(context: Context): View? {
        val webView = WebView(context)
        val settings = webView.settings
        settings.javaScriptEnabled = config.enableJavaScript
        settings.domStorageEnabled = config.domStorageEnabled
        settings.allowFileAccess = config.allowFileAccess
        config.userAgentOverride?.let { settings.userAgentString = it }
        applyColorSchemeToSettings(settings, resolvedThemeState)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null) currentUrl = url
                updateLoadingState(true)
                notifyNavStateChanged()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val resolved = url ?: currentUrl ?: "about:blank"
                currentUrl = resolved
                val viewTitle = view?.title?.takeIf { it.isNotEmpty() }
                if (viewTitle != null && viewTitle != currentTitleState) {
                    currentTitleState = viewTitle
                    titleChangedListener?.invoke(viewTitle)
                }
                val fallbackIcon = resolveFallbackFaviconUrl(resolved)
                updateFaviconUrl(fallbackIcon)
                if (view != null && config.enableJavaScript) {
                    try {
                        view.evaluateJavascript(BRIDGE_BOOTSTRAP_JS, null)
                        view.evaluateJavascript(
                            "(function(){var l=document.querySelector('link[rel~=\"icon\"],link[rel=\"apple-touch-icon\"]');return l&&l.href?l.href:'';})();"
                        ) { raw ->
                            val clean = raw?.trim()?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() && it != "null" && it != "undefined" }
                            if (clean != null) {
                                updateFaviconUrl(clean)
                            }
                        }
                    } catch (t: Throwable) {
                        reportAndroidError("WebView.onPageFinished", t)
                    }
                }
                updateLoadingState(false)
                notifyNavStateChanged()
                pageFinishedListener?.invoke(resolved)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame != false) {
                    updateLoadingState(false)
                    jsErrorListener?.invoke(error?.description?.toString() ?: "Android WebView load error")
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                val nextTitle = title ?: ""
                if (nextTitle != currentTitleState) {
                    currentTitleState = nextTitle
                    titleChangedListener?.invoke(nextTitle)
                }
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage != null) {
                    val level = consoleMessage.messageLevel()?.name?.lowercase() ?: "log"
                    val msg = WebViewConsoleMessage(
                        level = level,
                        message = consoleMessage.message() ?: "",
                        sourceId = consoleMessage.sourceId() ?: "",
                        line = consoleMessage.lineNumber()
                    )
                    consoleMessageListener?.invoke(msg)
                    if (level == "error") {
                        jsErrorListener?.invoke(msg.message)
                    }
                }
                return super.onConsoleMessage(consoleMessage)
            }
        }
        if (config.enableJavaScript) {
            webView.addJavascriptInterface(this, "genericUi")
        }
        return webView
    }

    @JavascriptInterface
    fun postMessage(message: String) {
        messageListener?.invoke(message)
    }

    @JavascriptInterface
    fun call(name: String, payloadJson: String = ""): String =
        communicationHandlers[name]?.invoke(payloadJson) ?: "{}"

    @JavascriptInterface
    fun callCommunicationFunction(name: String, payloadJson: String = ""): String =
        communicationHandlers[name]?.invoke(payloadJson) ?: "{}"

    override fun loadUrl(url: String) {
        currentUrl = url
        lastLoadedHtml = null
        if (historyIndex < history.size - 1) {
            history.subList(historyIndex + 1, history.size).clear()
        }
        history.add(url)
        historyIndex = history.size - 1
        nativeWidget.attributes["url"] = url
        nativeWidget.attributes.remove("html")
        val view = nativeWidget.androidView as? WebView
        if (view != null) {
            updateLoadingState(true)
            AndroidViewHandle.runOnMainThread {
                try {
                    view.loadUrl(url)
                } catch (t: Throwable) {
                    updateLoadingState(false)
                    reportAndroidError("WebView.loadUrl", t)
                }
            }
        } else {
            updateFaviconUrl(resolveFallbackFaviconUrl(url))
            notifyNavStateChanged()
            pageFinishedListener?.invoke(url)
        }
    }

    override fun getUrl(): String? = (nativeWidget.androidView as? WebView)?.url ?: currentUrl

    override fun getTitle(): String? = (nativeWidget.androidView as? WebView)?.title ?: currentTitleState

    override fun getFaviconUrl(): String? = currentFaviconUrlState

    override fun isLoading(): Boolean = loadingState

    override fun loadHtml(html: String, baseUrl: String?) {
        val effectiveUrl = baseUrl ?: "about:blank"
        currentUrl = effectiveUrl
        lastLoadedHtml = html
        nativeWidget.attributes["html"] = html
        nativeWidget.attributes["baseUrl"] = effectiveUrl
        val view = nativeWidget.androidView as? WebView
        if (view != null) {
            updateLoadingState(true)
            AndroidViewHandle.runOnMainThread {
                try {
                    view.loadDataWithBaseURL(effectiveUrl, html, "text/html", "UTF-8", null)
                } catch (t: Throwable) {
                    updateLoadingState(false)
                    reportAndroidError("WebView.loadHtml", t)
                }
            }
        } else {
            updateFaviconUrl(resolveFallbackFaviconUrl(effectiveUrl))
            notifyNavStateChanged()
            pageFinishedListener?.invoke(effectiveUrl)
        }
    }

    override fun reload() {
        val view = nativeWidget.androidView as? WebView
        if (view != null) {
            updateLoadingState(true)
            AndroidViewHandle.runOnMainThread {
                try {
                    view.reload()
                } catch (t: Throwable) {
                    updateLoadingState(false)
                    reportAndroidError("WebView.reload", t)
                }
            }
        } else {
            currentUrl?.let { pageFinishedListener?.invoke(it) }
        }
    }

    override fun stopLoading() {
        val view = nativeWidget.androidView as? WebView
        if (view != null) {
            AndroidViewHandle.runOnMainThread {
                try {
                    view.stopLoading()
                    updateLoadingState(false)
                } catch (t: Throwable) {
                    reportAndroidError("WebView.stopLoading", t)
                }
            }
        } else {
            updateLoadingState(false)
        }
    }

    override fun goBack() {
        val view = nativeWidget.androidView as? WebView
        if (view != null) {
            if (!canGoBack()) return
            AndroidViewHandle.runOnMainThread {
                try {
                    view.goBack()
                } catch (t: Throwable) {
                    reportAndroidError("WebView.goBack", t)
                }
            }
        } else if (canGoBack()) {
            historyIndex--
            val url = history[historyIndex]
            currentUrl = url
            nativeWidget.attributes["url"] = url
            notifyNavStateChanged()
            pageFinishedListener?.invoke(url)
        }
    }

    override fun goForward() {
        val view = nativeWidget.androidView as? WebView
        if (view != null) {
            if (!canGoForward()) return
            AndroidViewHandle.runOnMainThread {
                try {
                    view.goForward()
                } catch (t: Throwable) {
                    reportAndroidError("WebView.goForward", t)
                }
            }
        } else if (canGoForward()) {
            historyIndex++
            val url = history[historyIndex]
            currentUrl = url
            nativeWidget.attributes["url"] = url
            notifyNavStateChanged()
            pageFinishedListener?.invoke(url)
        }
    }

    override fun canGoBack(): Boolean =
        (nativeWidget.androidView as? WebView)?.canGoBack() ?: (historyIndex > 0)

    override fun canGoForward(): Boolean =
        (nativeWidget.androidView as? WebView)?.canGoForward() ?: (historyIndex >= 0 && historyIndex < history.size - 1)

    override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
        if (!config.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        nativeWidget.attributes["lastEvaluatedScript"] = script
        val view = nativeWidget.androidView as? WebView
        if (view == null) {
            jsErrorListener?.invoke("Android WebView is not attached to a live View; cannot evaluate JavaScript.")
            callback?.invoke(null)
            return
        }
        AndroidViewHandle.runOnMainThread {
            try {
                view.evaluateJavascript(script) { result ->
                    callback?.invoke(result)
                }
            } catch (err: Throwable) {
                reportAndroidError("Android WebView evaluateJavascript", err)
                callback?.invoke(null)
            }
        }
    }

    override fun postWebMessage(message: String) {
        nativeWidget.attributes["lastPostedMessage"] = message
        val view = nativeWidget.androidView as? WebView ?: return
        if (!config.enableJavaScript) return
        val escaped = escapeJsStringLiteral(message)
        AndroidViewHandle.runOnMainThread {
            try {
                view.evaluateJavascript(
                    "window.dispatchEvent(new MessageEvent('message', { data: \"$escaped\" }));",
                    null
                )
            } catch (err: Throwable) {
                reportAndroidError("Android WebView postWebMessage", err)
            }
        }
    }

    override fun setOnWebMessageReceived(listener: ((String) -> Unit)?) {
        messageListener = listener
    }

    override fun setOnPageFinished(listener: ((String) -> Unit)?) {
        pageFinishedListener = listener
    }

    override fun setOnTitleChanged(listener: ((String) -> Unit)?) {
        titleChangedListener = listener
    }

    override fun setOnFaviconChanged(listener: ((String?) -> Unit)?) {
        faviconChangedListener = listener
    }

    override fun setOnLoadingChanged(listener: ((Boolean) -> Unit)?) {
        loadingChangedListener = listener
    }

    override fun setOnNavStateChanged(listener: ((canGoBack: Boolean, canGoForward: Boolean) -> Unit)?) {
        navStateChangedListener = listener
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
        val view = nativeWidget.androidView as? WebView
        if (view == null) {
            callback?.invoke(null)
            return
        }
        val escapedName = escapeJsStringLiteral(name)
        val escapedPayload = escapeJsStringLiteral(payloadJson)
        val script = """
            (function() {
                var fn = (window.__genericUiGuestFunctions && window.__genericUiGuestFunctions["$escapedName"]) || window["$escapedName"];
                if (typeof fn !== "function") return null;
                var out = fn("$escapedPayload");
                return out === undefined || out === null ? null : String(out);
            })();
        """.trimIndent()
        AndroidViewHandle.runOnMainThread {
            try {
                view.evaluateJavascript(script) { raw ->
                    val decoded = decodeEvaluateJavascriptResult(raw)
                    callback?.invoke(decoded)
                }
            } catch (err: Throwable) {
                reportAndroidError("Android WebView callCommunicationFunction", err)
                callback?.invoke(null)
            }
        }
    }

    override fun setOnConsoleMessage(listener: ((WebViewConsoleMessage) -> Unit)?) {
        consoleMessageListener = listener
    }

    override fun setOnJavaScriptError(listener: ((String) -> Unit)?) {
        jsErrorListener = listener
    }

    override suspend fun clearHttpCache() {
        val view = nativeWidget.androidView as? WebView ?: return
        val done = CompletableDeferred<Unit>()
        AndroidViewHandle.runOnMainThread {
            try {
                view.clearCache(true)
                done.complete(Unit)
            } catch (err: Throwable) {
                done.completeExceptionally(err)
            }
        }
        done.await()
    }

    override suspend fun exportImage(): ImageBuffer {
        val view = nativeWidget.androidView as? WebView
            ?: throw GenericUiException("Android WebView is not attached for exportImage.")
        val result = CompletableDeferred<ImageBuffer>()
        AndroidViewHandle.runOnMainThread {
            try {
                val w = view.width.coerceAtLeast(config.initialViewportWidth.coerceAtLeast(1))
                val h = view.height.coerceAtLeast(config.initialViewportHeight.coerceAtLeast(1))
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                view.draw(canvas)
                val pixels = IntArray(w * h)
                bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                bitmap.recycle()
                val rgba = ByteArray(w * h * 4)
                for (i in pixels.indices) {
                    val c = pixels[i]
                    val o = i * 4
                    rgba[o] = ((c ushr 16) and 0xFF).toByte()
                    rgba[o + 1] = ((c ushr 8) and 0xFF).toByte()
                    rgba[o + 2] = (c and 0xFF).toByte()
                    rgba[o + 3] = ((c ushr 24) and 0xFF).toByte()
                }
                result.complete(ImageBuffer(width = w, height = h, pixelFormat = PixelFormat.RGBA_8888, bytes = rgba))
            } catch (t: Throwable) {
                result.completeExceptionally(t)
            }
        }
        return result.await()
    }

    override suspend fun dispatchPointerEvent(
        kind: WebViewPointerEventKind,
        x: Float,
        y: Float,
        button: Int,
        buttons: Int,
        shiftKey: Boolean,
        ctrlKey: Boolean,
        altKey: Boolean,
        metaKey: Boolean
    ) {
        val view = nativeWidget.androidView as? WebView
            ?: throw GenericUiException("Android WebView is not attached for dispatchPointerEvent.")
        val action = when (kind) {
            WebViewPointerEventKind.DOWN -> MotionEvent.ACTION_DOWN
            WebViewPointerEventKind.UP -> MotionEvent.ACTION_UP
            WebViewPointerEventKind.MOVE -> MotionEvent.ACTION_MOVE
            WebViewPointerEventKind.CANCEL -> MotionEvent.ACTION_CANCEL
            WebViewPointerEventKind.ENTER -> MotionEvent.ACTION_HOVER_ENTER
            WebViewPointerEventKind.LEAVE -> MotionEvent.ACTION_HOVER_EXIT
        }
        val metaState = buildAndroidMetaState(shiftKey, ctrlKey, altKey, metaKey)
        val result = CompletableDeferred<Unit>()
        AndroidViewHandle.runOnMainThread {
            try {
                val now = SystemClock.uptimeMillis()
                val ev = MotionEvent.obtain(now, now, action, x, y, metaState)
                try {
                    if (kind == WebViewPointerEventKind.ENTER || kind == WebViewPointerEventKind.LEAVE) {
                        view.dispatchGenericMotionEvent(ev)
                    } else {
                        view.dispatchTouchEvent(ev)
                    }
                } finally {
                    ev.recycle()
                }
                result.complete(Unit)
            } catch (t: Throwable) {
                result.completeExceptionally(t)
            }
        }
        result.await()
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
        val view = nativeWidget.androidView as? WebView
            ?: throw GenericUiException("Android WebView is not attached for dispatchWheelEvent.")
        val metaState = buildAndroidMetaState(shiftKey, ctrlKey, altKey, metaKey)
        val result = CompletableDeferred<Unit>()
        AndroidViewHandle.runOnMainThread {
            try {
                val now = SystemClock.uptimeMillis()
                val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE })
                val coords = arrayOf(
                    MotionEvent.PointerCoords().apply {
                        this.x = x
                        this.y = y
                        setAxisValue(MotionEvent.AXIS_HSCROLL, deltaX)
                        setAxisValue(MotionEvent.AXIS_VSCROLL, -deltaY)
                    }
                )
                val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_SCROLL, 1, props, coords, metaState, 0, 1f, 1f, 0, 0, 0x2002, 0)
                try {
                    view.dispatchGenericMotionEvent(ev)
                } finally {
                    ev.recycle()
                }
                result.complete(Unit)
            } catch (t: Throwable) {
                result.completeExceptionally(t)
            }
        }
        result.await()
    }

    override suspend fun dispatchKeyEvent(
        kind: WebViewKeyEventKind,
        key: String,
        code: String,
        keyCode: Int,
        shiftKey: Boolean,
        ctrlKey: Boolean,
        altKey: Boolean,
        metaKey: Boolean,
        text: String
    ) {
        val view = nativeWidget.androidView as? WebView
            ?: throw GenericUiException("Android WebView is not attached for dispatchKeyEvent.")
        val action = if (kind == WebViewKeyEventKind.KEY_DOWN) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        val metaState = buildAndroidMetaState(shiftKey, ctrlKey, altKey, metaKey)
        val result = CompletableDeferred<Unit>()
        AndroidViewHandle.runOnMainThread {
            try {
                val now = SystemClock.uptimeMillis()
                val ev = KeyEvent(now, now, action, keyCode, 0, metaState)
                view.dispatchKeyEvent(ev)
                result.complete(Unit)
            } catch (t: Throwable) {
                result.completeExceptionally(t)
            }
        }
        result.await()
    }

    override suspend fun dispatchFocusEvent(focused: Boolean) {
        val view = nativeWidget.androidView as? WebView
            ?: throw GenericUiException("Android WebView is not attached for dispatchFocusEvent.")
        val result = CompletableDeferred<Unit>()
        AndroidViewHandle.runOnMainThread {
            try {
                if (focused) view.requestFocus() else view.clearFocus()
                result.complete(Unit)
            } catch (t: Throwable) {
                result.completeExceptionally(t)
            }
        }
        result.await()
    }

    private fun buildAndroidMetaState(
        shiftKey: Boolean,
        ctrlKey: Boolean,
        altKey: Boolean,
        metaKey: Boolean
    ): Int {
        var meta = 0
        if (shiftKey) meta = meta or KeyEvent.META_SHIFT_ON
        if (ctrlKey) meta = meta or KeyEvent.META_CTRL_ON
        if (altKey) meta = meta or KeyEvent.META_ALT_ON
        if (metaKey) meta = meta or KeyEvent.META_META_ON
        return meta
    }

    override fun dispose() {
        messageListener = null
        pageFinishedListener = null
        titleChangedListener = null
        faviconChangedListener = null
        loadingChangedListener = null
        navStateChangedListener = null
        consoleMessageListener = null
        jsErrorListener = null
        communicationHandlers.clear()
        val view = nativeWidget.androidView as? WebView
        if (view != null) {
            AndroidViewHandle.runOnMainThread {
                try {
                    view.stopLoading()
                    view.removeJavascriptInterface("genericUi")
                    view.webViewClient = WebViewClient()
                    view.webChromeClient = null
                    view.destroy()
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                    println("[GenericUI WebView] Android WebView dispose error: ${t.message}")
                }
            }
        }
        super.dispose()
    }

    companion object {
        private val BRIDGE_BOOTSTRAP_JS = """
            (function() {
                window.__genericUiGuestFunctions = window.__genericUiGuestFunctions || {};
                if (window.genericUi && !window.genericUi.registerFunction) {
                    window.genericUi.registerFunction = function(name, fn) {
                        if (typeof fn === "function") {
                            window.__genericUiGuestFunctions[String(name)] = fn;
                        }
                    };
                }
            })();
        """.trimIndent()

        private fun escapeJsStringLiteral(text: String): String =
            text.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t")
                .replace("<", "\\u003c")

        private fun decodeEvaluateJavascriptResult(raw: String?): String? {
            if (raw == null || raw == "null" || raw == "undefined") return null
            if (raw.length >= 2 && raw.first() == '"' && raw.last() == '"') {
                val sb = StringBuilder(raw.length - 2)
                var i = 1
                val end = raw.length - 1
                while (i < end) {
                    val c = raw[i]
                    if (c == '\\' && i + 1 < end) {
                        when (val next = raw[i + 1]) {
                            '\\' -> { sb.append('\\'); i += 2 }
                            '"' -> { sb.append('"'); i += 2 }
                            'n' -> { sb.append('\n'); i += 2 }
                            'r' -> { sb.append('\r'); i += 2 }
                            't' -> { sb.append('\t'); i += 2 }
                            'u' -> {
                                if (i + 5 < end) {
                                    val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                                    if (code != null) {
                                        sb.append(code.toChar())
                                        i += 6
                                        continue
                                    }
                                }
                                sb.append(c)
                                i++
                            }
                            else -> { sb.append(next); i += 2 }
                        }
                    } else {
                        sb.append(c)
                        i++
                    }
                }
                return sb.toString()
            }
            return raw
        }
    }
}
