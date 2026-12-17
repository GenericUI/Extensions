package com.nexustools.genericui.ext.webview.web

import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.web.WebDomElement
import kotlinx.coroutines.CancellationException

internal actual object WebIframeDomBridge {

    private class FrameContext(
        var onLoad: (String) -> Unit,
        var onMessage: (String) -> Unit,
        var onConsole: (WebViewConsoleMessage) -> Unit,
        var onError: (String) -> Unit,
        var commInvoker: (String, String) -> String
    ) {
        val guestFunctions = LinkedHashMap<String, dynamic>()
        var boundPeer: dynamic = null
        var loadListener: dynamic = null
        var messageListener: dynamic = null
        val bridgeObj: dynamic = js("({})")

        init {
            val postMsgFn = { msg: Any? ->
                val text = msg?.toString() ?: ""
                onMessage(text)
                Unit
            }
            val callBridgeFn = { name: Any?, payload: Any? ->
                val fnName = name?.toString() ?: ""
                val arg = payload?.toString() ?: ""
                commInvoker(fnName, arg)
            }
            val regFn = { name: Any?, fn: dynamic ->
                val fnName = name?.toString() ?: ""
                if (fnName.isNotEmpty() && fn != null && (js("typeof fn === 'function'") as Boolean)) {
                    guestFunctions[fnName] = fn
                }
                Unit
            }
            val unregFn = { name: Any? ->
                val fnName = name?.toString() ?: ""
                if (fnName.isNotEmpty()) {
                    guestFunctions.remove(fnName)
                }
                Unit
            }
            bridgeObj.postMessage = postMsgFn
            bridgeObj.call = callBridgeFn
            bridgeObj.callCommunicationFunction = callBridgeFn
            bridgeObj.invokeBridge = callBridgeFn
            bridgeObj.registerFunction = regFn
            bridgeObj.registerCommunicationFunction = regFn
            bridgeObj.unregisterFunction = unregFn
            bridgeObj.unregisterCommunicationFunction = unregFn
        }
    }

    private val frameContexts = HashMap<WebDomElement, FrameContext>()

    private fun ensureFrameContext(
        element: WebDomElement,
        onLoad: (String) -> Unit,
        onMessage: (String) -> Unit,
        onConsole: (WebViewConsoleMessage) -> Unit,
        onError: (String) -> Unit,
        commInvoker: (String, String) -> String
    ): FrameContext {
        val existing = frameContexts[element]
        if (existing != null) {
            existing.onLoad = onLoad
            existing.onMessage = onMessage
            existing.onConsole = onConsole
            existing.onError = onError
            existing.commInvoker = commInvoker
            return existing
        }
        return FrameContext(
            onLoad = onLoad,
            onMessage = onMessage,
            onConsole = onConsole,
            onError = onError,
            commInvoker = commInvoker
        ).also { frameContexts[element] = it }
    }

    private fun detachPeerListeners(ctx: FrameContext) {
        val oldPeer: dynamic = ctx.boundPeer
        val oldLoad: dynamic = ctx.loadListener
        if (oldPeer != null && oldLoad != null) {
            try {
                if (js("typeof oldPeer.removeEventListener === 'function'") as Boolean) {
                    oldPeer.removeEventListener("load", oldLoad)
                }
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
            }
        }
        val oldMsg: dynamic = ctx.messageListener
        if (oldMsg != null && (js("typeof window !== 'undefined' && typeof window.removeEventListener === 'function'") as Boolean)) {
            try {
                js("window").removeEventListener("message", oldMsg)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
            }
        }
        ctx.boundPeer = null
        ctx.loadListener = null
        ctx.messageListener = null
    }

    private fun attachBridgeToContentWindow(cw: dynamic, ctx: FrameContext) {
        if (cw == null) return
        try {
            cw.genericUi = ctx.bridgeObj
            val cwConsole: dynamic = cw.console
            if (cwConsole != null && js("cwConsole.__genericUiWrapped !== true") as Boolean) {
                cwConsole.__genericUiWrapped = true
                for (level in arrayOf("log", "info", "warn", "error")) {
                    val orig: dynamic = cwConsole[level]
                    cwConsole[level] = { msg: Any? ->
                        if (orig != null && js("typeof orig === 'function'") as Boolean) {
                            orig.apply(cwConsole, js("arguments"))
                        }
                        ctx.onConsole(WebViewConsoleMessage(level, msg?.toString() ?: ""))
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            // Cross-origin iframes throw SecurityError when accessing contentWindow properties.
        }
    }

    actual fun bindIframeElement(
        element: WebDomElement,
        onLoad: (String) -> Unit,
        onMessage: (String) -> Unit,
        onConsole: (WebViewConsoleMessage) -> Unit,
        onError: (String) -> Unit,
        commInvoker: (String, String) -> String
    ) {
        val ctx = ensureFrameContext(element, onLoad, onMessage, onConsole, onError, commInvoker)
        val peer: dynamic = element.nativeBrowserPeer ?: return
        if (ctx.boundPeer === peer && ctx.loadListener != null) {
            attachBridgeToContentWindow(peer.contentWindow, ctx)
            return
        }
        detachPeerListeners(ctx)

        val loadListener: dynamic = { _: Any? ->
            val cw: dynamic = peer.contentWindow
            attachBridgeToContentWindow(cw, ctx)
            var loadedUrl: String? = null
            if (cw != null) {
                try {
                    val href = cw.location?.href as? String
                    if (!href.isNullOrBlank() && href != "about:blank") {
                        loadedUrl = href
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                }
            }
            val resolvedUrl = loadedUrl
                ?: (peer.getAttribute("src") as? String)?.takeIf { it.isNotBlank() }
                ?: element.getAttribute("src")?.takeIf { it.isNotBlank() }
                ?: element.getAttribute("data-base-url")?.takeIf { it.isNotBlank() }
                ?: "about:blank"
            ctx.onLoad(resolvedUrl)
        }

        val messageListener: dynamic = { ev: dynamic ->
            val cw: dynamic = peer.contentWindow
            if (ev != null && cw != null && ev.source === cw) {
                val data: Any? = ev.data
                ctx.onMessage(data?.toString() ?: "")
            }
        }

        ctx.boundPeer = peer
        ctx.loadListener = loadListener
        ctx.messageListener = messageListener
        if (js("typeof peer.addEventListener === 'function'") as Boolean) {
            peer.addEventListener("load", loadListener)
        }
        if (js("typeof window !== 'undefined' && typeof window.addEventListener === 'function'") as Boolean) {
            js("window").addEventListener("message", messageListener)
        }
        attachBridgeToContentWindow(peer.contentWindow, ctx)
    }

    actual fun navigateIframeSrc(element: WebDomElement, url: String) {
        val peer: dynamic = element.nativeBrowserPeer ?: return
        try {
            peer.removeAttribute("srcdoc")
            peer.src = url
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            frameContexts[element]?.onError?.invoke(t.message ?: t.toString())
        }
    }

    actual fun setIframeSrcdoc(element: WebDomElement, html: String, baseUrl: String?) {
        val peer: dynamic = element.nativeBrowserPeer ?: return
        try {
            peer.srcdoc = html
            val ctx = frameContexts[element]
            if (ctx != null) {
                attachBridgeToContentWindow(peer.contentWindow, ctx)
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            frameContexts[element]?.onError?.invoke(t.message ?: t.toString())
        }
    }

    actual fun reloadIframe(element: WebDomElement, fallbackUrl: String?, fallbackHtml: String?) {
        val peer: dynamic = element.nativeBrowserPeer
        if (peer != null) {
            val cw: dynamic = peer.contentWindow
            if (cw != null && cw.location != null) {
                try {
                    cw.location.reload()
                    return
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                }
            }
        }
        if (fallbackHtml != null) {
            setIframeSrcdoc(element, fallbackHtml, fallbackUrl)
        } else if (fallbackUrl != null) {
            navigateIframeSrc(element, fallbackUrl)
        }
    }

    actual fun evaluateInIframe(
        element: WebDomElement,
        script: String,
        commInvoker: (String, String) -> String,
        onMessage: (String) -> Unit,
        onConsole: (WebViewConsoleMessage) -> Unit,
        onError: (String) -> Unit,
        callback: ((String?) -> Unit)?
    ) {
        val existing = frameContexts[element]
        val ctx = ensureFrameContext(
            element = element,
            onLoad = existing?.onLoad ?: {},
            onMessage = onMessage,
            onConsole = onConsole,
            onError = onError,
            commInvoker = commInvoker
        )
        val peer: dynamic = element.nativeBrowserPeer
        val cw: dynamic = peer?.contentWindow
        if (cw == null || !(js("typeof cw.eval === 'function'") as Boolean)) {
            callback?.invoke(null)
            return
        }
        try {
            attachBridgeToContentWindow(cw, ctx)
            val raw = cw.eval(script)
            callback?.invoke(if (raw == undefined || raw == null) null else raw.toString())
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            ctx.onError(t.message ?: t.toString())
            callback?.invoke(null)
        }
    }

    actual fun postMessageToIframe(element: WebDomElement, message: String, onMessage: (String) -> Unit) {
        val peer: dynamic = element.nativeBrowserPeer ?: return
        val cw: dynamic = peer.contentWindow ?: return
        if (js("typeof cw.postMessage === 'function'") as Boolean) {
            try {
                cw.postMessage(message, "*")
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                frameContexts[element]?.onError?.invoke(t.message ?: t.toString())
            }
        }
    }

    actual fun callGuestFunctionInIframe(element: WebDomElement, name: String, payloadJson: String): String? {
        val ctx = frameContexts[element]
        val registered: dynamic = ctx?.guestFunctions?.get(name)
        val peer: dynamic = element.nativeBrowserPeer
        val cw: dynamic = peer?.contentWindow
        val fn: dynamic = registered ?: try {
            cw?.get(name)
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            null
        }
        if (fn != undefined && fn != null && (js("typeof fn === 'function'") as Boolean)) {
            return try {
                val res = fn(payloadJson)
                if (res == undefined || res == null) null else res.toString()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                ctx?.onError?.invoke(t.message ?: t.toString())
                null
            }
        }
        return null
    }

    actual fun disposeIframeElement(element: WebDomElement) {
        val ctx = frameContexts.remove(element) ?: return
        detachPeerListeners(ctx)
        ctx.guestFunctions.clear()
    }
}
