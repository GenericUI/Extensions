package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * Installs W3C Fullscreen API, Pointer Lock API, and `Navigator.prototype.registerProtocolHandler` /
 * `unregisterProtocolHandler` onto an NJS worker runtime with clean host IPC callback hooks.
 */
class NjsFullscreenAndPointerLockBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val registry: NjsDomNodeRegistry,
    private val events: NjsDomEventSystem,
    private val windowObj: GenericObject = jsGlobal,
    var fullscreenEnabled: Boolean = true,
    var pointerLockEnabled: Boolean = true,
    var onFullscreenChange: ((Boolean) -> Unit)? = null,
    var onPointerLockChange: ((Boolean) -> Unit)? = null,
    var onProtocolHandlerRegistered: ((scheme: String, url: String, title: String) -> Unit)? = null,
    var onProtocolHandlerUnregistered: ((scheme: String, url: String) -> Unit)? = null
) {
    companion object {
        private val SAFELISTED_PROTOCOL_SCHEMES: Set<String> = setOf(
            "bitcoin", "ftp", "ftps", "geo", "im", "irc", "ircs", "magnet",
            "mailto", "matrix", "mms", "news", "nntp", "openpgp4fpr", "sip",
            "sms", "smsto", "ssh", "tel", "urn", "webcal", "wtai", "xmpp"
        )
    }

    private var fullscreenElement: WebDomElement? = null
    private var pointerLockElement: WebDomElement? = null
    private val registeredProtocolHandlers = LinkedHashMap<Pair<String, String>, String>()

    fun install() {
        val docObj = windowObj.get("document", Scopable.OR_NULL) as? GenericObject
        val navObj = windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        val elemProto = (jsGlobal.get("Element", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject
        install(docObj, navObj, elemProto)
    }

    fun install(
        documentObj: GenericObject?,
        navigatorObj: GenericObject?,
        elementProto: GenericObject?
    ) {
        val docProto = (jsGlobal.get("Document", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject
        val resolvedElemProto = elementProto
            ?: ((jsGlobal.get("Element", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject)
        val navProto = (jsGlobal.get("Navigator", Scopable.OR_NULL) as? BaseFunction)?.prototype() as? GenericObject

        resolvedElemProto?.let { installElementApis(it) }
        docProto?.let { installDocumentApis(it) }
        if (documentObj != null && documentObj !== docProto) {
            installDocumentApis(documentObj)
        }
        navProto?.let { installNavigatorApis(it) }
        if (navigatorObj != null && navigatorObj !== navProto) {
            installNavigatorApis(navigatorObj)
        }
    }

    fun resetForNewDocument() {
        val wasFs = fullscreenElement != null
        val wasPl = pointerLockElement != null
        fullscreenElement?.isFullscreenState = false
        fullscreenElement = null
        pointerLockElement = null
        if (wasFs) onFullscreenChange?.invoke(false)
        if (wasPl) onPointerLockChange?.invoke(false)
    }

    fun clearTransientState() {
        resetForNewDocument()
    }

    fun dispose() {
        fullscreenElement?.isFullscreenState = false
        fullscreenElement = null
        pointerLockElement = null
        registeredProtocolHandlers.clear()
    }

    fun isElementFullscreen(elementId: String): Boolean {
        if (elementId.isEmpty()) return false
        val el = activeFullscreenElement() ?: return false
        return el.id == elementId
    }

    fun isElementFullscreen(element: WebDomElement): Boolean =
        activeFullscreenElement() === element

    fun currentFullscreenElement(): WebDomElement? = activeFullscreenElement()

    fun currentPointerLockElement(): WebDomElement? = activePointerLockElement()

    fun isPointerLocked(): Boolean = activePointerLockElement() != null

    fun exitFullscreenFromHost() {
        val prev = activeFullscreenElement() ?: run {
            fullscreenElement?.isFullscreenState = false
            fullscreenElement = null
            return
        }
        prev.isFullscreenState = false
        fullscreenElement = null
        onFullscreenChange?.invoke(false)
        val target: Any = if (isConnectedToDocument(prev)) prev else engine.document
        events.dispatchSimpleEvent(target, "fullscreenchange", bubbles = true, cancelable = false, composed = true)
    }

    fun exitPointerLockFromHost() {
        if (activePointerLockElement() == null) {
            pointerLockElement = null
            return
        }
        pointerLockElement = null
        onPointerLockChange?.invoke(false)
        events.dispatchSimpleEvent(engine.document, "pointerlockchange", bubbles = false, cancelable = false)
    }

    fun getRegisteredProtocolHandlers(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((key, _) in registeredProtocolHandlers) {
            out[key.first] = key.second
        }
        return out
    }

    private fun installElementApis(elemProto: GenericObject) {
        elemProto.setHidden("requestFullscreen", fn("requestFullscreen") { _this, _ ->
            val p = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val el = registry.unwrapElement(_this)
            if (!fullscreenEnabled || el == null || !isConnectedToDocument(el)) {
                val errTarget: Any = el ?: engine.document
                events.dispatchSimpleEvent(errTarget, "fullscreenerror", bubbles = true, cancelable = false, composed = true)
                p.reject(
                    createDomException(
                        if (!fullscreenEnabled) "Fullscreen is not enabled" else "Element is not connected to document",
                        if (!fullscreenEnabled) "NotAllowedError" else "TypeError"
                    )
                )
                return@fn p
            }

            val prevFs = fullscreenElement
            val wasFullscreen = activeFullscreenElement() != null
            if (prevFs !== el) {
                prevFs?.isFullscreenState = false
            }
            fullscreenElement = el
            el.isFullscreenState = true
            if (!wasFullscreen) {
                onFullscreenChange?.invoke(true)
            }
            events.dispatchSimpleEvent(el, "fullscreenchange", bubbles = true, cancelable = false, composed = true)
            p.resolve(Undefined)
            p
        })

        elemProto.setHidden("requestPointerLock", fn("requestPointerLock") { _this, _ ->
            val p = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val el = registry.unwrapElement(_this)
            if (!pointerLockEnabled || el == null || !isConnectedToDocument(el)) {
                events.dispatchSimpleEvent(engine.document, "pointerlockerror", bubbles = false, cancelable = false)
                p.reject(
                    createDomException(
                        if (!pointerLockEnabled) "Pointer lock is not enabled" else "Element is not connected to document",
                        "SecurityError"
                    )
                )
                return@fn p
            }

            val wasLocked = activePointerLockElement() != null
            pointerLockElement = el
            if (!wasLocked) {
                onPointerLockChange?.invoke(true)
            }
            events.dispatchSimpleEvent(engine.document, "pointerlockchange", bubbles = false, cancelable = false)
            p.resolve(Undefined)
            p
        })
    }

    private fun installDocumentApis(docTarget: GenericObject) {
        defineConfigurableAccessor(docTarget, "fullscreenEnabled", fn("get_fullscreenEnabled") { _, _ ->
            jsGlobal.wrap(fullscreenEnabled)
        })
        defineConfigurableAccessor(docTarget, "fullscreenElement", fn("get_fullscreenElement") { _, _ ->
            activeFullscreenElement()?.let { registry.wrapNode(it) } ?: Null
        })
        defineConfigurableAccessor(docTarget, "fullscreen", fn("get_fullscreen") { _, _ ->
            jsGlobal.wrap(activeFullscreenElement() != null)
        })
        defineConfigurableAccessor(docTarget, "pointerLockElement", fn("get_pointerLockElement") { _, _ ->
            activePointerLockElement()?.let { registry.wrapNode(it) } ?: Null
        })

        docTarget.setHidden("exitFullscreen", fn("exitFullscreen") { _, _ ->
            val p = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val prev = activeFullscreenElement()
            if (prev == null) {
                fullscreenElement?.isFullscreenState = false
                fullscreenElement = null
                p.reject(createJsError("TypeError", "Document is not active in fullscreen mode"))
                return@fn p
            }
            prev.isFullscreenState = false
            fullscreenElement = null
            onFullscreenChange?.invoke(false)
            val target: Any = if (isConnectedToDocument(prev)) prev else engine.document
            events.dispatchSimpleEvent(target, "fullscreenchange", bubbles = true, cancelable = false, composed = true)
            p.resolve(Undefined)
            p
        })

        docTarget.setHidden("exitPointerLock", fn("exitPointerLock") { _, _ ->
            val prev = activePointerLockElement()
            pointerLockElement = null
            if (prev != null) {
                onPointerLockChange?.invoke(false)
                events.dispatchSimpleEvent(engine.document, "pointerlockchange", bubbles = false, cancelable = false)
            }
            Undefined
        })
    }

    private fun installNavigatorApis(navTarget: GenericObject) {
        navTarget.setHidden("registerProtocolHandler", fn("registerProtocolHandler") { _, params ->
            val rawScheme = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(createJsError("TypeError", "registerProtocolHandler requires a scheme"))
            val rawUrl = params.getOrNull(1)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(createJsError("TypeError", "registerProtocolHandler requires a url"))
            val title = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()

            val (scheme, resolvedUrl) = validateProtocolHandlerArgs(rawScheme, rawUrl)
            registeredProtocolHandlers[scheme to resolvedUrl] = title
            onProtocolHandlerRegistered?.invoke(scheme, resolvedUrl, title)
            Undefined
        })

        navTarget.setHidden("unregisterProtocolHandler", fn("unregisterProtocolHandler") { _, params ->
            val rawScheme = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(createJsError("TypeError", "unregisterProtocolHandler requires a scheme"))
            val rawUrl = params.getOrNull(1)?.takeIf { it !== Undefined }?.toString()
                ?: throw JSError.Thrown(createJsError("TypeError", "unregisterProtocolHandler requires a url"))

            val (scheme, resolvedUrl) = validateProtocolHandlerArgs(rawScheme, rawUrl)
            registeredProtocolHandlers.remove(scheme to resolvedUrl)
            onProtocolHandlerUnregistered?.invoke(scheme, resolvedUrl)
            Undefined
        })
    }

    private fun validateProtocolHandlerArgs(rawScheme: String, rawUrl: String): Pair<String, String> {
        val scheme = rawScheme.trim().lowercase()
        if (!isSafelistedScheme(scheme)) {
            throw JSError.Thrown(
                createDomException("The scheme '$rawScheme' does not belong to the safelist and does not start with 'web+'", "SecurityError")
            )
        }
        if (!rawUrl.contains("%s")) {
            throw JSError.Thrown(
                createDomException("The url argument '$rawUrl' does not contain '%s'", "SyntaxError")
            )
        }
        val resolvedUrl = try {
            engine.resourceLoader.resolveUrl(rawUrl, engine.document.url)
        } catch (t: Throwable) {
            throw JSError.Thrown(createDomException(t.message ?: "Malformed handler URL '$rawUrl'", "SyntaxError"))
        }
        if (!resolvedUrl.startsWith("http://", ignoreCase = true) &&
            !resolvedUrl.startsWith("https://", ignoreCase = true)
        ) {
            throw JSError.Thrown(
                createDomException("The scheme of handler URL '$resolvedUrl' must be http or https", "SecurityError")
            )
        }
        val docOrigin = extractNormalizedOrigin(engine.document.url)
        val urlOrigin = extractNormalizedOrigin(resolvedUrl)
        if (docOrigin == "null" || urlOrigin == "null" || docOrigin != urlOrigin) {
            throw JSError.Thrown(
                createDomException(
                    "Can only register protocol handler in the same origin ($docOrigin != $urlOrigin)",
                    "SecurityError"
                )
            )
        }
        return scheme to resolvedUrl
    }

    private fun isSafelistedScheme(scheme: String): Boolean {
        if (scheme in SAFELISTED_PROTOCOL_SCHEMES) return true
        if (scheme.startsWith("web+")) {
            val suffix = scheme.substring(4)
            return suffix.isNotEmpty() && suffix.all { it in 'a'..'z' }
        }
        return false
    }

    private fun extractNormalizedOrigin(url: String): String {
        val trimmed = url.trim()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return "null"
        val scheme = trimmed.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return "null"
        val after = trimmed.substring(schemeEnd + 3)
        val slash = after.indexOf('/')
        val query = after.indexOf('?')
        val hash = after.indexOf('#')
        val endIdx = listOf(slash, query, hash).filter { it >= 0 }.minOrNull() ?: after.length
        val authority = after.substring(0, endIdx).substringAfterLast('@')
        if (authority.isEmpty()) return "null"
        val colon = authority.lastIndexOf(':')
        val host: String
        val port: String
        if (colon > 0 && !authority.endsWith(']')) {
            host = authority.substring(0, colon).lowercase()
            val rawPort = authority.substring(colon + 1)
            port = if ((scheme == "http" && rawPort == "80") || (scheme == "https" && rawPort == "443")) "" else rawPort
        } else {
            host = authority.lowercase()
            port = ""
        }
        return if (port.isEmpty()) "$scheme://$host" else "$scheme://$host:$port"
    }

    private fun activeFullscreenElement(): WebDomElement? {
        val el = fullscreenElement ?: return null
        if (!isConnectedToDocument(el)) {
            fullscreenElement = null
            return null
        }
        return el
    }

    private fun activePointerLockElement(): WebDomElement? {
        val el = pointerLockElement ?: return null
        if (!isConnectedToDocument(el)) {
            pointerLockElement = null
            return null
        }
        return el
    }

    private fun isConnectedToDocument(el: WebDomElement): Boolean {
        if (el.ownerDocument !== engine.document) return false
        var cur: WebDomNode? = el
        while (cur != null) {
            if (cur === engine.document) return true
            cur = cur.parentNode
        }
        return false
    }

    private fun defineConfigurableAccessor(
        target: GenericObject,
        name: String,
        getter: BaseFunction,
        setter: BaseFunction? = null
    ) {
        val prop = BaseObject.ExtendedProperty(getter, setter, enumerable = true).apply {
            configurable = true
        }
        target.setProperty(name, prop)
    }

    private fun createJsError(kind: String, message: String): BaseObject {
        val ctor = jsGlobal.get(kind, Scopable.OR_NULL) as? BaseFunction
        if (ctor != null) return ctor.construct(jsGlobal.wrap(message))
        return JSError.Instance(
            jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
            kind, message, "$kind: $message"
        )
    }

    private fun createDomException(message: String, name: String): BaseObject {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name)) ?: createJsError("Error", "$name: $message")
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
