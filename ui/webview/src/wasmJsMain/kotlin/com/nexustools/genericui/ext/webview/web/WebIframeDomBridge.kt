@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.nexustools.genericui.ext.webview.web

import com.nexustools.genericui.ext.webview.WebViewConsoleMessage
import com.nexustools.genericui.web.WebDomElement

@JsFun("(peer, url, onError) => { " +
    "if (!peer) return; " +
    "try { peer.removeAttribute('srcdoc'); peer.src = url; } " +
    "catch (e) { onError(String(e && e.message ? e.message : e)); } " +
    "}")
private external fun wasmNavigateIframeSrc(peer: JsAny?, url: String, onError: (String) -> Unit)

@JsFun("(peer, handle, html, onError) => { " +
    "if (!peer) return; " +
    "try { " +
    "  peer.srcdoc = html; " +
    "  if (handle && peer.contentWindow) { handle.attach(peer.contentWindow); } " +
    "} catch (e) { onError(String(e && e.message ? e.message : e)); } " +
    "}")
private external fun wasmSetIframeSrcdoc(peer: JsAny?, handle: JsAny?, html: String, onError: (String) -> Unit)

@JsFun("(peer) => { " +
    "if (peer && peer.contentWindow && peer.contentWindow.location && typeof peer.contentWindow.location.reload === 'function') { " +
    "  try { peer.contentWindow.location.reload(); return true; } catch (_e) { return false; } " +
    "} return false; }")
private external fun wasmReloadIframeContentWindow(peer: JsAny?): Boolean

@JsFun("(peer, message, onError) => { " +
    "if (!peer || !peer.contentWindow || typeof peer.contentWindow.postMessage !== 'function') return; " +
    "try { peer.contentWindow.postMessage(message, '*'); } " +
    "catch (e) { onError(String(e && e.message ? e.message : e)); } " +
    "}")
private external fun wasmPostMessageToIframe(peer: JsAny?, message: String, onError: (String) -> Unit)

@JsFun("(peer, onLoad, onMessage, onConsole, onCommCall) => { " +
    "if (!peer) return null; " +
    "const guestFns = Object.create(null); " +
    "const postMsgFn = (msg) => { onMessage(msg === undefined || msg === null ? '' : String(msg)); }; " +
    "const callBridgeFn = (name, payload) => { " +
    "  return onCommCall(name === undefined || name === null ? '' : String(name), payload === undefined || payload === null ? '' : String(payload)); " +
    "}; " +
    "const regFn = (name, fn) => { " +
    "  const n = name === undefined || name === null ? '' : String(name); " +
    "  if (n && typeof fn === 'function') guestFns[n] = fn; " +
    "}; " +
    "const unregFn = (name) => { " +
    "  const n = name === undefined || name === null ? '' : String(name); " +
    "  if (n) delete guestFns[n]; " +
    "}; " +
    "const bridgeObj = { " +
    "  postMessage: postMsgFn, " +
    "  call: callBridgeFn, " +
    "  callCommunicationFunction: callBridgeFn, " +
    "  invokeBridge: callBridgeFn, " +
    "  registerFunction: regFn, " +
    "  registerCommunicationFunction: regFn, " +
    "  unregisterFunction: unregFn, " +
    "  unregisterCommunicationFunction: unregFn " +
    "}; " +
    "const attach = (cw) => { " +
    "  if (!cw) return; " +
    "  try { " +
    "    cw.genericUi = bridgeObj; " +
    "    if (cw.console && !cw.console.__genericUiWrapped) { " +
    "      cw.console.__genericUiWrapped = true; " +
    "      for (const lvl of ['log', 'info', 'warn', 'error']) { " +
    "        const orig = cw.console[lvl]; " +
    "        cw.console[lvl] = function(msg) { " +
    "          if (typeof orig === 'function') orig.apply(cw.console, arguments); " +
    "          onConsole(lvl, msg === undefined || msg === null ? '' : String(msg)); " +
    "        }; " +
    "      } " +
    "    } " +
    "  } catch (_e) {} " +
    "}; " +
    "const loadListener = () => { " +
    "  const cw = peer.contentWindow; " +
    "  attach(cw); " +
    "  let href = ''; " +
    "  if (cw) { " +
    "    try { if (cw.location && cw.location.href && cw.location.href !== 'about:blank') href = String(cw.location.href); } catch (_e) {} " +
    "  } " +
    "  const attrSrc = typeof peer.getAttribute === 'function' ? peer.getAttribute('src') : null; " +
    "  const baseAttr = typeof peer.getAttribute === 'function' ? peer.getAttribute('data-base-url') : null; " +
    "  onLoad(href || attrSrc || baseAttr || 'about:blank'); " +
    "}; " +
    "const msgListener = (ev) => { " +
    "  if (ev && peer.contentWindow && ev.source === peer.contentWindow) { " +
    "    onMessage(ev.data === undefined || ev.data === null ? '' : String(ev.data)); " +
    "  } " +
    "}; " +
    "if (typeof peer.addEventListener === 'function') peer.addEventListener('load', loadListener); " +
    "if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') window.addEventListener('message', msgListener); " +
    "attach(peer.contentWindow); " +
    "return { peer, loadListener, msgListener, bridgeObj, guestFns, attach }; " +
    "}")
private external fun wasmBindIframeListeners(
    peer: JsAny,
    onLoad: (String) -> Unit,
    onMessage: (String) -> Unit,
    onConsole: (String, String) -> Unit,
    onCommCall: (String, String) -> String
): JsAny?

@JsFun("(handle) => { " +
    "if (!handle) return; " +
    "try { if (handle.peer && typeof handle.peer.removeEventListener === 'function') handle.peer.removeEventListener('load', handle.loadListener); } catch (_e) {} " +
    "try { if (typeof window !== 'undefined' && typeof window.removeEventListener === 'function') window.removeEventListener('message', handle.msgListener); } catch (_e) {} " +
    "}")
private external fun wasmDisposeIframeListeners(handle: JsAny)

@JsFun("(peer, handle, script, onError) => { " +
    "const cw = peer ? peer.contentWindow : null; " +
    "if (!cw || typeof cw.eval !== 'function') return null; " +
    "try { " +
    "  if (handle) handle.attach(cw); " +
    "  const r = cw.eval(script); " +
    "  return (r === undefined || r === null) ? null : String(r); " +
    "} catch (e) { " +
    "  onError(String(e && e.message ? e.message : e)); " +
    "  return null; " +
    "} " +
    "}")
private external fun wasmEvalInIframe(
    peer: JsAny?,
    handle: JsAny?,
    script: String,
    onError: (String) -> Unit
): String?

@JsFun("(peer, handle, name, payloadJson, onError) => { " +
    "let fn = (handle && handle.guestFns) ? handle.guestFns[name] : null; " +
    "if (typeof fn !== 'function' && peer && peer.contentWindow) { " +
    "  try { fn = peer.contentWindow[name]; } catch (_e) { fn = null; } " +
    "} " +
    "if (typeof fn !== 'function') return null; " +
    "try { " +
    "  const r = fn(payloadJson); " +
    "  return (r === undefined || r === null) ? null : String(r); " +
    "} catch (e) { " +
    "  onError(String(e && e.message ? e.message : e)); " +
    "  return null; " +
    "} " +
    "}")
private external fun wasmCallGuestFunction(
    peer: JsAny?,
    handle: JsAny?,
    name: String,
    payloadJson: String,
    onError: (String) -> Unit
): String?

internal actual object WebIframeDomBridge {

    private class WasmFrameContext(
        var onLoad: (String) -> Unit,
        var onMessage: (String) -> Unit,
        var onConsole: (WebViewConsoleMessage) -> Unit,
        var onError: (String) -> Unit,
        var commInvoker: (String, String) -> String,
        var handle: JsAny? = null,
        var boundPeer: JsAny? = null
    )

    private val frameContexts = HashMap<WebDomElement, WasmFrameContext>()

    private fun ensureFrameContext(
        element: WebDomElement,
        onLoad: (String) -> Unit,
        onMessage: (String) -> Unit,
        onConsole: (WebViewConsoleMessage) -> Unit,
        onError: (String) -> Unit,
        commInvoker: (String, String) -> String
    ): WasmFrameContext {
        val existing = frameContexts[element]
        if (existing != null) {
            existing.onLoad = onLoad
            existing.onMessage = onMessage
            existing.onConsole = onConsole
            existing.onError = onError
            existing.commInvoker = commInvoker
            return existing
        }
        return WasmFrameContext(onLoad, onMessage, onConsole, onError, commInvoker).also {
            frameContexts[element] = it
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
        val peer = element.nativeBrowserPeer as? JsAny ?: return
        if (ctx.boundPeer === peer && ctx.handle != null) return
        ctx.handle?.let { wasmDisposeIframeListeners(it) }
        ctx.boundPeer = peer
        ctx.handle = wasmBindIframeListeners(
            peer = peer,
            onLoad = { url -> ctx.onLoad(url) },
            onMessage = { msg -> ctx.onMessage(msg) },
            onConsole = { lvl, msg -> ctx.onConsole(WebViewConsoleMessage(lvl, msg)) },
            onCommCall = { name, payload -> ctx.commInvoker(name, payload) }
        )
    }

    actual fun navigateIframeSrc(element: WebDomElement, url: String) {
        val peer = element.nativeBrowserPeer as? JsAny ?: return
        wasmNavigateIframeSrc(peer, url) { err -> frameContexts[element]?.onError?.invoke(err) }
    }

    actual fun setIframeSrcdoc(element: WebDomElement, html: String, baseUrl: String?) {
        val peer = element.nativeBrowserPeer as? JsAny ?: return
        val ctx = frameContexts[element]
        wasmSetIframeSrcdoc(peer, ctx?.handle, html) { err -> ctx?.onError?.invoke(err) }
    }

    actual fun reloadIframe(element: WebDomElement, fallbackUrl: String?, fallbackHtml: String?) {
        val peer = element.nativeBrowserPeer as? JsAny
        if (peer != null && wasmReloadIframeContentWindow(peer)) {
            return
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
        val peer = element.nativeBrowserPeer as? JsAny
        val res = wasmEvalInIframe(peer, ctx.handle, script) { err -> ctx.onError(err) }
        callback?.invoke(res)
    }

    actual fun postMessageToIframe(element: WebDomElement, message: String, onMessage: (String) -> Unit) {
        val peer = element.nativeBrowserPeer as? JsAny ?: return
        wasmPostMessageToIframe(peer, message) { err -> frameContexts[element]?.onError?.invoke(err) }
    }

    actual fun callGuestFunctionInIframe(element: WebDomElement, name: String, payloadJson: String): String? {
        val ctx = frameContexts[element]
        val peer = element.nativeBrowserPeer as? JsAny
        return wasmCallGuestFunction(peer, ctx?.handle, name, payloadJson) { err -> ctx?.onError?.invoke(err) }
    }

    actual fun disposeIframeElement(element: WebDomElement) {
        val ctx = frameContexts.remove(element) ?: return
        ctx.handle?.let { wasmDisposeIframeListeners(it) }
        ctx.handle = null
        ctx.boundPeer = null
    }
}
