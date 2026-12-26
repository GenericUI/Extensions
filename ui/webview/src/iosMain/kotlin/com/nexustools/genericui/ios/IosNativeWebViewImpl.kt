@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ios

import com.nexustools.genericui.enums.ui.ThemeMode
import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.ext.webview.WebViewThemeResolver
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.PixelFormat
import com.nexustools.genericui.nativeimpl.media.WebViewNativeImpl
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CompletableDeferred
import platform.CoreFoundation.CFRunLoopGetMain
import platform.CoreFoundation.CFRunLoopRunInMode
import platform.CoreFoundation.CFRunLoopWakeUp
import platform.CoreFoundation.kCFRunLoopDefaultMode
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGColorSpaceRelease
import platform.Foundation.NSDate
import platform.Foundation.NSDictionary
import platform.Foundation.NSError
import platform.Foundation.NSThread
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.distantPast
import platform.UIKit.UIColor
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIScrollViewContentInsetAdjustmentBehavior
import platform.UIKit.UIUserInterfaceStyle
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKSnapshotConfiguration
import platform.WebKit.WKUserContentController
import platform.WebKit.WKUserScript
import platform.WebKit.WKUserScriptInjectionTime
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebpagePreferences
import platform.WebKit.WKWebsiteDataStore
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * iOS & iPadOS `WebViewNativeImpl` backed by real Apple `platform.WebKit.WKWebView`
 * (`WKNavigationDelegateProtocol`, `WKScriptMessageHandlerProtocol`, `WKUserContentController`)
 * wrapped inside [UikitViewHandle].
 *
 * **Strictly Apple Native WKWebView — Never Uses NJS.**
 */
internal class IosNativeWebViewImpl(
    val config: WebViewConfig = WebViewConfig(),
    val wkWebView: WKWebView = createConfiguredWkWebView(config)
) : IosBaseNativeImpl(
    nativeWidget = UikitViewHandle(wkWebView),
    componentClassPrefix = "webview"
), WebViewNativeImpl<UikitViewHandle> {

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
    private var explicitContentInsets: EdgeInsets = EdgeInsets.ZERO
    private var autoGlassTopPt: Double = 0.0
    private var autoGlassBottomPt: Double = 0.0
    private var autoGlassLeftPt: Double = 0.0
    private var autoGlassRightPt: Double = 0.0

    override val participatesInGlassUnderscroll: Boolean
        get() = true

    private val webKitDelegate = WebKitBridgeDelegate()

    init {
        wkWebView.navigationDelegate = webKitDelegate
        wkWebView.scrollView.contentInsetAdjustmentBehavior =
            UIScrollViewContentInsetAdjustmentBehavior.UIScrollViewContentInsetAdjustmentNever
        wkWebView.scrollView.automaticallyAdjustsScrollIndicatorInsets = false
        if (config.enableJavaScript) {
            val ucc = wkWebView.configuration.userContentController
            try {
                ucc.removeScriptMessageHandlerForName(BRIDGE_MESSAGE_HANDLER_NAME)
                ucc.addScriptMessageHandler(webKitDelegate, name = BRIDGE_MESSAGE_HANDLER_NAME)
                ucc.removeScriptMessageHandlerForName(CONSOLE_MESSAGE_HANDLER_NAME)
                ucc.addScriptMessageHandler(webKitDelegate, name = CONSOLE_MESSAGE_HANDLER_NAME)
            } catch (t: Throwable) {
                reportIosError("WKWebView.initScriptHandlers", t)
            }
        }
        config.userAgentOverride?.let { wkWebView.customUserAgent = it }
        setColorScheme(WebViewThemeResolver.resolveTheme(configMode = config.themeMode))
    }

    private fun reportIosError(contextLabel: String, err: Throwable) {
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

    override fun setColorScheme(resolvedTheme: ThemeMode) {
        val isDark = resolvedTheme == ThemeMode.DARK
        val style = if (isDark) {
            UIUserInterfaceStyle.UIUserInterfaceStyleDark
        } else {
            UIUserInterfaceStyle.UIUserInterfaceStyleLight
        }
        val bgColor = if (isDark) {
            UIColor.colorWithRed(28.0 / 255.0, green = 28.0 / 255.0, blue = 30.0 / 255.0, alpha = 1.0)
        } else {
            UIColor.whiteColor
        }
        runOnMain {
            try {
                wkWebView.overrideUserInterfaceStyle = style
                wkWebView.backgroundColor = bgColor
                wkWebView.scrollView.backgroundColor = bgColor
            } catch (t: Throwable) {
                reportIosError("WKWebView.setColorScheme", t)
            }
        }
    }

    override fun setContentInsets(insets: EdgeInsets) {
        if (explicitContentInsets != insets) {
            explicitContentInsets = insets
            runOnMain { applyComposedContentInsets(fromNavigation = false) }
        }
    }

    override fun onAutoGlassContentInsetsChanged(
        topPt: Double,
        bottomPt: Double,
        leftPt: Double,
        rightPt: Double
    ) {
        val nextTop = topPt.coerceAtLeast(0.0)
        val nextBottom = bottomPt.coerceAtLeast(0.0)
        val nextLeft = leftPt.coerceAtLeast(0.0)
        val nextRight = rightPt.coerceAtLeast(0.0)
        if (abs(autoGlassTopPt - nextTop) > 0.25 ||
            abs(autoGlassBottomPt - nextBottom) > 0.25 ||
            abs(autoGlassLeftPt - nextLeft) > 0.25 ||
            abs(autoGlassRightPt - nextRight) > 0.25
        ) {
            autoGlassTopPt = nextTop
            autoGlassBottomPt = nextBottom
            autoGlassLeftPt = nextLeft
            autoGlassRightPt = nextRight
            runOnMain { applyComposedContentInsets(fromNavigation = false) }
        }
    }

    private fun applyComposedContentInsets(fromNavigation: Boolean) {
        val targetTop = autoGlassTopPt + explicitContentInsets.top.coerceAtLeast(0).toDouble()
        val targetBottom = autoGlassBottomPt + explicitContentInsets.bottom.coerceAtLeast(0).toDouble()
        val targetLeft = autoGlassLeftPt + explicitContentInsets.left.coerceAtLeast(0).toDouble()
        val targetRight = autoGlassRightPt + explicitContentInsets.right.coerceAtLeast(0).toDouble()

        val sv = wkWebView.scrollView
        sv.contentInsetAdjustmentBehavior =
            UIScrollViewContentInsetAdjustmentBehavior.UIScrollViewContentInsetAdjustmentNever
        sv.automaticallyAdjustsScrollIndicatorInsets = false

        var prevTop = 0.0
        var prevLeft = 0.0
        var prevBottom = 0.0
        var prevRight = 0.0
        sv.contentInset.useContents {
            prevTop = top
            prevLeft = left
            prevBottom = bottom
            prevRight = right
        }
        val (curX, curY) = sv.contentOffset.useContents { x to y }
        val insetsChanged = abs(prevTop - targetTop) > 0.25 ||
            abs(prevLeft - targetLeft) > 0.25 ||
            abs(prevBottom - targetBottom) > 0.25 ||
            abs(prevRight - targetRight) > 0.25

        if (insetsChanged || fromNavigation) {
            val targetInsets = UIEdgeInsetsMake(targetTop, targetLeft, targetBottom, targetRight)
            sv.contentInset = targetInsets
            sv.verticalScrollIndicatorInsets = targetInsets
            sv.horizontalScrollIndicatorInsets = targetInsets
        }

        if (insetsChanged) {
            val atInitialTop = abs(curY + prevTop) <= 0.5 || (prevTop == 0.0 && abs(curY) <= 0.5)
            if (atInitialTop && targetTop > 0.0) {
                sv.setContentOffset(CGPointMake(curX, -targetTop), animated = false)
            } else if (prevTop > 0.0 && targetTop == 0.0 && curY < 0.0) {
                sv.setContentOffset(CGPointMake(curX, 0.0), animated = false)
            }
        } else if (fromNavigation && targetTop > 0.0 && abs(curY) <= 0.5) {
            sv.setContentOffset(CGPointMake(curX, -targetTop), animated = false)
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (NSThread.isMainThread) {
            block()
        } else {
            dispatch_async(dispatch_get_main_queue(), block)
        }
    }

    override fun loadUrl(url: String) {
        currentUrl = url
        lastLoadedHtml = null
        if (historyIndex < history.size - 1) {
            history.subList(historyIndex + 1, history.size).clear()
        }
        history.add(url)
        historyIndex = history.size - 1
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl != null) {
            updateLoadingState(true)
            runOnMain {
                try {
                    wkWebView.loadRequest(NSURLRequest.requestWithURL(nsUrl))
                } catch (t: Throwable) {
                    updateLoadingState(false)
                    reportIosError("WKWebView.loadUrl", t)
                }
            }
        } else {
            jsErrorListener?.invoke("Invalid URL for WKWebView: '$url'")
        }
        updateFaviconUrl(resolveFallbackFaviconUrl(url))
        notifyNavStateChanged()
    }

    override fun getUrl(): String? =
        if (NSThread.isMainThread) {
            wkWebView.URL?.absoluteString ?: currentUrl
        } else {
            currentUrl
        }

    override fun getTitle(): String? =
        if (NSThread.isMainThread) {
            wkWebView.title?.takeIf { it.isNotEmpty() } ?: currentTitleState
        } else {
            currentTitleState
        }

    override fun getFaviconUrl(): String? = currentFaviconUrlState

    override fun isLoading(): Boolean =
        if (NSThread.isMainThread) {
            loadingState || wkWebView.isLoading()
        } else {
            loadingState
        }

    override fun loadHtml(html: String, baseUrl: String?) {
        val effectiveUrl = baseUrl ?: "about:blank"
        currentUrl = effectiveUrl
        lastLoadedHtml = html
        val baseNsUrl = baseUrl?.let { NSURL.URLWithString(it) }
        updateLoadingState(true)
        runOnMain {
            try {
                wkWebView.loadHTMLString(html, baseURL = baseNsUrl)
            } catch (t: Throwable) {
                updateLoadingState(false)
                reportIosError("WKWebView.loadHtml", t)
            }
        }
        updateFaviconUrl(resolveFallbackFaviconUrl(effectiveUrl))
        notifyNavStateChanged()
    }

    override fun reload() {
        updateLoadingState(true)
        runOnMain {
            try {
                wkWebView.reload()
            } catch (t: Throwable) {
                updateLoadingState(false)
                reportIosError("WKWebView.reload", t)
            }
        }
    }

    override fun stopLoading() {
        runOnMain {
            try {
                wkWebView.stopLoading()
                updateLoadingState(false)
            } catch (t: Throwable) {
                reportIosError("WKWebView.stopLoading", t)
            }
        }
    }

    override fun goBack() {
        val canUseNativeBack = NSThread.isMainThread && wkWebView.canGoBack
        if (canUseNativeBack) {
            runOnMain {
                try {
                    wkWebView.goBack()
                } catch (t: Throwable) {
                    reportIosError("WKWebView.goBack", t)
                }
            }
        } else if (historyIndex > 0) {
            historyIndex--
            val url = history[historyIndex]
            currentUrl = url
            NSURL.URLWithString(url)?.let { nsUrl ->
                updateLoadingState(true)
                runOnMain {
                    try {
                        wkWebView.loadRequest(NSURLRequest.requestWithURL(nsUrl))
                    } catch (t: Throwable) {
                        updateLoadingState(false)
                        reportIosError("WKWebView.goBack", t)
                    }
                }
            }
            updateFaviconUrl(resolveFallbackFaviconUrl(url))
            notifyNavStateChanged()
        }
    }

    override fun goForward() {
        val canUseNativeForward = NSThread.isMainThread && wkWebView.canGoForward
        if (canUseNativeForward) {
            runOnMain {
                try {
                    wkWebView.goForward()
                } catch (t: Throwable) {
                    reportIosError("WKWebView.goForward", t)
                }
            }
        } else if (historyIndex >= 0 && historyIndex < history.size - 1) {
            historyIndex++
            val url = history[historyIndex]
            currentUrl = url
            NSURL.URLWithString(url)?.let { nsUrl ->
                updateLoadingState(true)
                runOnMain {
                    try {
                        wkWebView.loadRequest(NSURLRequest.requestWithURL(nsUrl))
                    } catch (t: Throwable) {
                        updateLoadingState(false)
                        reportIosError("WKWebView.goForward", t)
                    }
                }
            }
            updateFaviconUrl(resolveFallbackFaviconUrl(url))
            notifyNavStateChanged()
        }
    }

    override fun canGoBack(): Boolean =
        (NSThread.isMainThread && wkWebView.canGoBack) || historyIndex > 0

    override fun canGoForward(): Boolean =
        (NSThread.isMainThread && wkWebView.canGoForward) || (historyIndex >= 0 && historyIndex < history.size - 1)

    override fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
        if (!config.enableJavaScript) {
            callback?.invoke(null)
            return
        }
        runOnMain {
            wkWebView.evaluateJavaScript(script) { result, error ->
                if (error != null) {
                    jsErrorListener?.invoke(error.localizedDescription)
                    callback?.invoke(null)
                } else {
                    callback?.invoke(result?.toString())
                }
            }
        }
    }

    override fun postWebMessage(message: String) {
        if (!config.enableJavaScript) return
        val escaped = escapeJsStringLiteral(message)
        runOnMain {
            wkWebView.evaluateJavaScript(
                "window.dispatchEvent(new MessageEvent('message', { data: \"$escaped\" }));",
                completionHandler = null
            )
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
            runOnMain {
                faviconChangedListener?.invoke(next)
            }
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

    override fun callCommunicationFunction(
        name: String,
        payloadJson: String,
        callback: ((String?) -> Unit)?
    ) {
        if (!config.enableJavaScript) {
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
        runOnMain {
            wkWebView.evaluateJavaScript(script) { result, error ->
                if (error != null) {
                    jsErrorListener?.invoke(error.localizedDescription)
                    callback?.invoke(null)
                } else {
                    callback?.invoke(result?.toString())
                }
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
        val done = CompletableDeferred<Unit>()
        runOnMain {
            WKWebsiteDataStore.defaultDataStore().removeDataOfTypes(
                dataTypes = WKWebsiteDataStore.allWebsiteDataTypes(),
                modifiedSince = NSDate.distantPast()
            ) {
                done.complete(Unit)
                CFRunLoopGetMain()?.let { CFRunLoopWakeUp(it) }
            }
        }
        if (NSThread.isMainThread && !UikitEnvironment.hasHostedUiApplication()) {
            val deadline = TimeSource.Monotonic.markNow() + 10.seconds
            while (!done.isCompleted && TimeSource.Monotonic.markNow() < deadline) {
                CFRunLoopRunInMode(kCFRunLoopDefaultMode, 0.01, true)
            }
        } else {
            done.await()
        }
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
        runOnMain {
            try {
                wkWebView.navigationDelegate = null
                val ucc = wkWebView.configuration.userContentController
                ucc.removeScriptMessageHandlerForName(BRIDGE_MESSAGE_HANDLER_NAME)
                ucc.removeScriptMessageHandlerForName(CONSOLE_MESSAGE_HANDLER_NAME)
                wkWebView.stopLoading()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                println("[GenericUI WebView] WKWebView dispose error: ${t.message}")
            }
        }
        super.dispose()
    }

    private inner class WebKitBridgeDelegate :
        NSObject(),
        WKNavigationDelegateProtocol,
        WKScriptMessageHandlerProtocol {

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, didCommitNavigation: WKNavigation?) {
            val resolved = webView.URL?.absoluteString
            if (!resolved.isNullOrEmpty()) currentUrl = resolved
            applyComposedContentInsets(fromNavigation = true)
            updateLoadingState(true)
            notifyNavStateChanged()
        }

        @ObjCSignatureOverride
        override fun webView(webView: WKWebView, didFinishNavigation: WKNavigation?) {
            val resolvedUrl = webView.URL?.absoluteString ?: currentUrl ?: "about:blank"
            currentUrl = resolvedUrl
            applyComposedContentInsets(fromNavigation = true)
            val nextTitle = webView.title?.takeIf { it.isNotEmpty() }
            if (nextTitle != null && nextTitle != currentTitleState) {
                currentTitleState = nextTitle
                titleChangedListener?.invoke(nextTitle)
            }
            updateLoadingState(false)
            notifyNavStateChanged()
            pageFinishedListener?.invoke(resolvedUrl)
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView,
            didFailNavigation: WKNavigation?,
            withError: NSError
        ) {
            updateLoadingState(false)
            jsErrorListener?.invoke(withError.localizedDescription)
        }

        @ObjCSignatureOverride
        override fun webView(
            webView: WKWebView,
            didFailProvisionalNavigation: WKNavigation?,
            withError: NSError
        ) {
            updateLoadingState(false)
            jsErrorListener?.invoke(withError.localizedDescription)
        }

        override fun userContentController(
            userContentController: WKUserContentController,
            didReceiveScriptMessage: WKScriptMessage
        ) {
            when (didReceiveScriptMessage.name) {
                BRIDGE_MESSAGE_HANDLER_NAME -> {
                    val body = didReceiveScriptMessage.body
                    if (body is NSDictionary) {
                        val type = body.objectForKey("type")?.toString()
                        val name = body.objectForKey("name")?.toString().orEmpty()
                        val payload = body.objectForKey("payload")?.toString().orEmpty()
                        if (type == "call" && name.isNotEmpty()) {
                            val result = communicationHandlers[name]?.invoke(payload) ?: "{}"
                            val callId = body.objectForKey("callId")?.toString()
                            if (callId != null) {
                                val escaped = escapeJsStringLiteral(result)
                                runOnMain {
                                    wkWebView.evaluateJavaScript(
                                        "window.__genericUiResolveCall && window.__genericUiResolveCall(\"$callId\", \"$escaped\");",
                                        completionHandler = null
                                    )
                                }
                            }
                            return
                        }
                    }
                    messageListener?.invoke(body?.toString().orEmpty())
                }

                CONSOLE_MESSAGE_HANDLER_NAME -> {
                    val body = didReceiveScriptMessage.body
                    if (body is NSDictionary) {
                        val level = body.objectForKey("level")?.toString() ?: "log"
                        val text = body.objectForKey("message")?.toString().orEmpty()
                        val msg = WebViewConsoleMessage(level = level, message = text)
                        consoleMessageListener?.invoke(msg)
                        if (level == "error") {
                            jsErrorListener?.invoke(text)
                        }
                    }
                }
            }
        }
    }

    override suspend fun exportImage(): ImageBuffer {
        val result = CompletableDeferred<ImageBuffer>()
        runOnMain {
            val snapshotConfig = WKSnapshotConfiguration()
            wkWebView.takeSnapshotWithConfiguration(snapshotConfig) { image, error ->
                if (error != null || image == null) {
                    result.completeExceptionally(
                        GenericUiException(error?.localizedDescription ?: "WKWebView snapshot failed.")
                    )
                    return@takeSnapshotWithConfiguration
                }
                val cgImage = image.CGImage
                if (cgImage == null) {
                    result.completeExceptionally(GenericUiException("WKWebView snapshot returned null CGImage."))
                    return@takeSnapshotWithConfiguration
                }
                val w = CGImageGetWidth(cgImage).toInt().coerceAtLeast(1)
                val h = CGImageGetHeight(cgImage).toInt().coerceAtLeast(1)
                val rgba = ByteArray(w * h * 4)
                val colorSpace = CGColorSpaceCreateDeviceRGB()
                if (colorSpace == null) {
                    result.completeExceptionally(GenericUiException("Failed to allocate device RGB color space."))
                    return@takeSnapshotWithConfiguration
                }
                try {
                    rgba.usePinned { pinned ->
                        val ctx = CGBitmapContextCreate(
                            data = pinned.addressOf(0),
                            width = w.toULong(),
                            height = h.toULong(),
                            bitsPerComponent = 8u,
                            bytesPerRow = (w * 4).toULong(),
                            space = colorSpace,
                            bitmapInfo = CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value
                        )
                        if (ctx == null) {
                            result.completeExceptionally(GenericUiException("Failed to create CGBitmapContext for snapshot."))
                            return@usePinned
                        }
                        try {
                            CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), cgImage)
                            result.complete(ImageBuffer(w, h, rgba, PixelFormat.RGBA_8888))
                        } finally {
                            CGContextRelease(ctx)
                        }
                    }
                } finally {
                    CGColorSpaceRelease(colorSpace)
                }
            }
        }
        return result.await()
    }

    companion object {
        private const val BRIDGE_MESSAGE_HANDLER_NAME = "genericUi"
        private const val CONSOLE_MESSAGE_HANDLER_NAME = "genericUiConsole"

        private fun escapeJsStringLiteral(text: String): String =
            text.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t")
                .replace("<", "\\u003c")

        private val BRIDGE_BOOTSTRAP_JS = """
            (function() {
                if (window.genericUi) return;
                var pending = {};
                var nextCallId = 1;
                window.__genericUiGuestFunctions = window.__genericUiGuestFunctions || {};
                window.__genericUiResolveCall = function(id, res) {
                    var cb = pending[id];
                    if (cb) {
                        delete pending[id];
                        cb(res);
                    }
                };
                window.genericUi = {
                    postMessage: function(msg) {
                        if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.genericUi) {
                            window.webkit.messageHandlers.genericUi.postMessage(String(msg));
                        }
                    },
                    registerFunction: function(name, fn) {
                        if (typeof fn === "function") {
                            window.__genericUiGuestFunctions[String(name)] = fn;
                        }
                    },
                    call: function(name, payload) {
                        var id = String(nextCallId++);
                        if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.genericUi) {
                            window.webkit.messageHandlers.genericUi.postMessage({
                                type: "call",
                                callId: id,
                                name: String(name),
                                payload: payload === undefined || payload === null ? "" : String(payload)
                            });
                        }
                        return "{}";
                    },
                    callCommunicationFunction: function(name, payload) {
                        return window.genericUi.call(name, payload);
                    }
                };
            })();
        """.trimIndent()

        private fun createConfiguredWkWebView(config: WebViewConfig): WKWebView {
            val wkConfig = WKWebViewConfiguration()
            val webpagePrefs = WKWebpagePreferences().apply {
                allowsContentJavaScript = config.enableJavaScript
            }
            wkConfig.defaultWebpagePreferences = webpagePrefs
            wkConfig.websiteDataStore = if (config.domStorageEnabled) {
                WKWebsiteDataStore.defaultDataStore()
            } else {
                WKWebsiteDataStore.nonPersistentDataStore()
            }
            val ucc = WKUserContentController()
            if (config.enableJavaScript) {
                val script = WKUserScript(
                    source = BRIDGE_BOOTSTRAP_JS,
                    injectionTime = WKUserScriptInjectionTime.WKUserScriptInjectionTimeAtDocumentStart,
                    forMainFrameOnly = false
                )
                ucc.addUserScript(script)
            }
            wkConfig.userContentController = ucc
            return WKWebView(
                frame = CGRectMake(0.0, 0.0, 320.0, 240.0),
                configuration = wkConfig
            ).apply {
                scrollView.contentInsetAdjustmentBehavior =
                    UIScrollViewContentInsetAdjustmentBehavior.UIScrollViewContentInsetAdjustmentNever
                scrollView.automaticallyAdjustsScrollIndicatorInsets = false
                config.userAgentOverride?.let { customUserAgent = it }
            }
        }
    }
}
