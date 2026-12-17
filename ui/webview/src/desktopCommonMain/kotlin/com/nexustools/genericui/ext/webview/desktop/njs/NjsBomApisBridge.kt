package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomMutationRecord
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomNode
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Float32Array
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.Int16Array
import com.nexustools.njs.runtime.Int32Array
import com.nexustools.njs.runtime.Int8Array
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Uint16Array
import com.nexustools.njs.runtime.Uint32Array
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.njs.runtime.Undefined
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Installs BOM & Observer browser APIs onto an NJS worker runtime:
 * - `location`, `history` (`pushState`/`replaceState`/`back`/`forward`/`go` + `popstate`)
 * - `navigator`, `screen`, `performance` (`now`, `timeOrigin`, `mark`, `measure`)
 * - `localStorage` & `sessionStorage` (respecting `capabilities.storage`)
 * - `URL` (`createObjectURL`/`revokeObjectURL`), `URLSearchParams`
 * - `TextEncoder`, `TextDecoder`, `atob`, `btoa`, `DOMParser`
 * - `crypto` (`getRandomValues`, `randomUUID`)
 * - `AbortController` & `AbortSignal`
 * - `MutationObserver`, `ResizeObserver`, `IntersectionObserver`
 * - `setTimeout`, `clearTimeout`, `setInterval`, `clearInterval`, `requestAnimationFrame`, `cancelAnimationFrame`
 * - `Worker` (respecting `capabilities.workers`)
 */
class NjsBomApisBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val scheduler: NjsEventScheduler,
    private val events: NjsDomEventSystem,
    private val registry: NjsDomNodeRegistry,
    private val windowObj: GenericObject,
    private val userAgentOverride: String?,
    private val onNavigateRequest: (String) -> Unit,
    private val onReloadRequest: () -> Unit,
    private val onConsoleLog: (String, String) -> Unit
) {
    private data class ParsedUriParts(
        var protocol: String = "about:",
        var username: String = "",
        var password: String = "",
        var hostname: String = "",
        var port: String = "",
        var pathname: String = "blank",
        var search: String = "",
        var hash: String = ""
    ) {
        val host: String
            get() = if (port.isNotEmpty() && hostname.isNotEmpty()) "$hostname:$port" else hostname

        val origin: String
            get() = when {
                protocol == "file:" || protocol == "about:" || protocol == "data:" -> "null"
                host.isNotEmpty() -> "$protocol//$host"
                else -> "null"
            }

        val href: String
            get() {
                if (protocol == "about:" || protocol == "data:" || protocol == "blob:") {
                    return buildString {
                        append(protocol)
                        if (protocol == "blob:" && hostname.isNotEmpty()) {
                            append(hostname)
                        }
                        append(pathname)
                        append(search)
                        append(hash)
                    }
                }
                val auth = when {
                    username.isNotEmpty() && password.isNotEmpty() -> "$username:$password@"
                    username.isNotEmpty() -> "$username@"
                    else -> ""
                }
                val sep = if (protocol == "file:") "///" else "//"
                val cleanPath = if (protocol == "file:") pathname.trimStart('/') else pathname.ifEmpty { "/" }
                return "$protocol$sep$auth$host$cleanPath$search$hash"
            }
    }

    private data class HistoryEntry(
        val url: String,
        val state: BaseObject,
        val docId: Long = 0L
    )

    private data class MutationObservation(
        val target: WebDomNode,
        val childList: Boolean,
        val attributes: Boolean,
        val characterData: Boolean,
        val subtree: Boolean,
        val attributeOldValue: Boolean,
        val characterDataOldValue: Boolean,
        val attributeFilter: Set<String>?
    )

    private inner class MutationObserverBinding(
        val jsObserver: GenericObject,
        val callback: BaseFunction
    ) {
        val observations = ArrayList<MutationObservation>()
        val pendingRecords = ArrayList<GenericObject>()
        var microtaskScheduled = false
    }

    private inner class ResizeObserverBinding(
        val jsObserver: GenericObject,
        val callback: BaseFunction
    ) {
        val lastSizes = LinkedHashMap<WebDomElement, Pair<Double, Double>>()
        val pendingInitialTargets = LinkedHashSet<WebDomElement>()
    }

    private data class RootMarginValue(
        val value: Double,
        val isPercent: Boolean
    ) {
        fun resolveAgainst(dimensionPx: Double): Double =
            if (isPercent) (dimensionPx * value) / 100.0 else value

        fun format(): String {
            val clean = if (value == value.toLong().toDouble()) {
                value.toLong().toString()
            } else {
                value.toString()
            }
            return if (isPercent) "${clean}%" else "${clean}px"
        }
    }

    private data class ParsedRootMargin(
        val top: RootMarginValue,
        val right: RootMarginValue,
        val bottom: RootMarginValue,
        val left: RootMarginValue,
        val normalizedString: String
    )

    private inner class IntersectionObserverBinding(
        val jsObserver: GenericObject,
        val callback: BaseFunction,
        val rootElement: WebDomElement?,
        val rootMargin: ParsedRootMargin,
        val thresholds: List<Double>
    ) {
        val observedTargets = LinkedHashMap<WebDomElement, Pair<Boolean, Int>>()
        val pendingInitialTargets = LinkedHashSet<WebDomElement>()
        val pendingEntries = ArrayList<GenericObject>()
    }

    private val localStorageMap = LinkedHashMap<String, String>()
    private val sessionStorageMap = LinkedHashMap<String, String>()
    private var lastLocalStorageOrigin: String = "null"
    var originStoragePersistence: NjsOriginStoragePersistence? = null
    private val historyStack = ArrayList<HistoryEntry>().apply { add(HistoryEntry("about:blank", Null, 0L)) }
    private var historyIndex = 0
    private var nextDocumentId: Long = 1L
    private var currentDocumentId: Long = 0L
    private var suppressingNavReload = false

    private val mutationObservers = ArrayList<MutationObserverBinding>()
    private val resizeObservers = ArrayList<ResizeObserverBinding>()
    private val intersectionObservers = ArrayList<IntersectionObserverBinding>()
    private val resizeBindingsByObj = LinkedHashMap<GenericObject, ResizeObserverBinding>()
    private val intersectionBindingsByObj = LinkedHashMap<GenericObject, IntersectionObserverBinding>()
    private data class ObserverLayoutKey(
        val layoutSyncRevision: Long,
        val viewportWidth: Int,
        val viewportHeight: Int,
        val scrollLeft: Double,
        val scrollTop: Double
    )

    private var resizeEvalScheduled: Boolean = false
    private var intersectionEvalScheduled: Boolean = false
    private var lastResizeEvalKey: ObserverLayoutKey? = null
    private var lastIntersectionEvalKey: ObserverLayoutKey? = null
    private val broadcastChannelsByName = HashMap<String, MutableList<GenericObject>>()

    private lateinit var locationObj: GenericObject
    private lateinit var historyObj: GenericObject
    private lateinit var urlCtor: AbstractFunction
    private lateinit var urlSearchParamsCtor: AbstractFunction
    private lateinit var roEntryCtor: AbstractFunction
    private lateinit var ioEntryCtor: AbstractFunction

    fun install() {
        installTimers()
        installBase64AndEncoding()
        installUrlAndSearchParams()
        installLocationAndHistory()
        installNavigatorScreenAndPerf()
        installStorageApis()
        installCrypto()
        installDomParser()
        installAbortController()
        installObservers()
        installMessageChannels()
        installPerformanceObserver()
        installIntl()
        installWorkerConstructor()
        registry.anchorBindHook = { el, js -> attachAnchorApis(el, js) }
    }

    private fun resolveAnchorParts(el: WebDomElement): ParsedUriParts? {
        val raw = el.getAttribute("href") ?: return null
        val baseUrl = engine.resolveDocumentBaseUrl(el.ownerDocument?.url ?: engine.document.url)
        val resolved = engine.resourceLoader.resolveUrl(raw, baseUrl)
        return parseUriParts(resolved)
    }

    private fun attachAnchorApis(el: WebDomElement, js: GenericObject) {
        fun updateParts(mutator: (ParsedUriParts) -> Unit) {
            val parts = resolveAnchorParts(el) ?: ParsedUriParts(pathname = "/")
            mutator(parts)
            el.setAttribute("href", parts.href)
        }
        js.defineProperty("href", fn("get_href") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.href.orEmpty())
        }, fn("set_href") { _, p ->
            val v = p.getOrNull(0)
            if (v == null || v === Null || v === Undefined) el.removeAttribute("href")
            else el.setAttribute("href", v.toString())
            Undefined
        })
        js.defineProperty("origin", fn("get_origin") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.origin.orEmpty())
        }, jsGlobal.NOOP)
        js.defineProperty("protocol", fn("get_protocol") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.protocol ?: ":")
        }, fn("set_protocol") { _, p ->
            val proto = p.getOrNull(0)?.toString().orEmpty().trimEnd(':')
            if (proto.isNotEmpty()) updateParts { it.protocol = "${proto.lowercase()}:" }
            Undefined
        })
        js.defineProperty("host", fn("get_host") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.host.orEmpty())
        }, fn("set_host") { _, p ->
            val raw = p.getOrNull(0)?.toString().orEmpty()
            updateParts { parts ->
                val colon = raw.lastIndexOf(':')
                if (colon > 0 && !raw.endsWith(']')) {
                    parts.hostname = raw.substring(0, colon)
                    parts.port = raw.substring(colon + 1)
                } else {
                    parts.hostname = raw
                    parts.port = ""
                }
            }
            Undefined
        })
        js.defineProperty("hostname", fn("get_hostname") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.hostname.orEmpty())
        }, fn("set_hostname") { _, p ->
            updateParts { it.hostname = p.getOrNull(0)?.toString().orEmpty() }
            Undefined
        })
        js.defineProperty("port", fn("get_port") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.port.orEmpty())
        }, fn("set_port") { _, p ->
            updateParts { it.port = p.getOrNull(0)?.toString().orEmpty() }
            Undefined
        })
        js.defineProperty("pathname", fn("get_pathname") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.pathname.orEmpty())
        }, fn("set_pathname") { _, p ->
            val raw = p.getOrNull(0)?.toString().orEmpty()
            updateParts { it.pathname = if (raw.startsWith("/")) raw else "/$raw" }
            Undefined
        })
        js.defineProperty("search", fn("get_search") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.search.orEmpty())
        }, fn("set_search") { _, p ->
            val s = p.getOrNull(0)?.toString().orEmpty()
            updateParts { it.search = if (s.isEmpty() || s == "?") "" else if (s.startsWith("?")) s else "?$s" }
            Undefined
        })
        js.defineProperty("hash", fn("get_hash") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.hash.orEmpty())
        }, fn("set_hash") { _, p ->
            val h = p.getOrNull(0)?.toString().orEmpty()
            updateParts { it.hash = if (h.isEmpty() || h == "#") "" else if (h.startsWith("#")) h else "#$h" }
            Undefined
        })
        js.defineProperty("username", fn("get_username") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.username.orEmpty())
        }, jsGlobal.NOOP)
        js.defineProperty("password", fn("get_password") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.password.orEmpty())
        }, jsGlobal.NOOP)
        for (attr in listOf("target", "rel", "download", "hreflang", "type", "referrerPolicy")) {
            val lower = attr.lowercase()
            js.defineProperty(attr, fn("get_$attr") { _, _ ->
                jsGlobal.wrap(el.getAttribute(lower).orEmpty())
            }, fn("set_$attr") { _, p ->
                val v = p.getOrNull(0)
                if (v == null || v === Null || v === Undefined) el.removeAttribute(lower)
                else el.setAttribute(lower, v.toString())
                Undefined
            })
        }
        js.setHidden("toString", fn("toString") { _, _ ->
            jsGlobal.wrap(resolveAnchorParts(el)?.href.orEmpty())
        })
    }

    fun syncForNewDocument(url: String, resetHistory: Boolean = false, pushHistory: Boolean = false) {
        engine.document.onMutation = { record -> onDomMutation(record) }
        val nextOrigin = currentStorageOrigin(url)
        if (nextOrigin != lastLocalStorageOrigin) {
            localStorageMap.clear()
            if (engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true) && nextOrigin != "null") {
                originStoragePersistence?.loadLocalStorageInto(nextOrigin, localStorageMap)
            }
            lastLocalStorageOrigin = nextOrigin
        } else if (engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true) && nextOrigin != "null") {
            val persistence = originStoragePersistence
            if (persistence != null) {
                localStorageMap.clear()
                persistence.loadLocalStorageInto(nextOrigin, localStorageMap)
            }
        }
        if (resetHistory) {
            currentDocumentId = nextDocumentId++
            historyStack.clear()
            historyStack.add(HistoryEntry(url, Null, currentDocumentId))
            historyIndex = 0
        } else if (pushHistory) {
            currentDocumentId = nextDocumentId++
            if (historyStack.isEmpty()) {
                historyStack.add(HistoryEntry(url, Null, currentDocumentId))
                historyIndex = 0
            } else if (historyStack.size == 1 && historyIndex == 0 && historyStack[0].url == "about:blank" && historyStack[0].state === Null) {
                historyStack[0] = HistoryEntry(url, Null, currentDocumentId)
            } else {
                while (historyStack.size > historyIndex + 1) {
                    historyStack.removeAt(historyStack.lastIndex)
                }
                historyStack.add(HistoryEntry(url, Null, currentDocumentId))
                historyIndex = historyStack.lastIndex
            }
        } else if (historyIndex in historyStack.indices) {
            currentDocumentId = nextDocumentId++
            historyStack[historyIndex] = historyStack[historyIndex].copy(url = url, docId = currentDocumentId)
        }
        syncLocationFieldsFromUrl(url)
        resizeEvalScheduled = false
        intersectionEvalScheduled = false
        mutationObservers.forEach { it.pendingRecords.clear(); it.observations.clear() }
        resizeObservers.forEach {
            it.lastSizes.clear()
            it.pendingInitialTargets.clear()
        }
        intersectionObservers.forEach {
            it.observedTargets.clear()
            it.pendingInitialTargets.clear()
            it.pendingEntries.clear()
        }
    }

    fun clearTransientState() {
        resizeEvalScheduled = false
        intersectionEvalScheduled = false
        lastResizeEvalKey = null
        lastIntersectionEvalKey = null
        mutationObservers.clear()
        resizeObservers.clear()
        intersectionObservers.clear()
        resizeBindingsByObj.clear()
        intersectionBindingsByObj.clear()
        broadcastChannelsByName.clear()
    }

    fun hasLayoutObservers(): Boolean =
        resizeObservers.isNotEmpty() || intersectionObservers.isNotEmpty()

    fun evaluateObservers() {
        if (resizeObservers.isEmpty() && intersectionObservers.isEmpty()) return
        evaluateResizeObservers()
        evaluateIntersectionObservers()
    }

    fun canGoBack(): Boolean = historyIndex > 0
    fun canGoForward(): Boolean = historyIndex < historyStack.size - 1

    fun historyGoWithSameDocument(delta: Int): Pair<String, Boolean>? {
        val prevEntry = historyStack.getOrNull(historyIndex)
        val nextIdx = historyIndex + delta
        if (nextIdx !in historyStack.indices) return null
        historyIndex = nextIdx
        val target = historyStack[historyIndex]
        val sameDoc = prevEntry != null && prevEntry.docId == target.docId
        syncLocationFieldsFromUrl(target.url)
        if (sameDoc) {
            events.dispatchSimpleEvent(
                windowObj,
                "popstate",
                bubbles = false,
                cancelable = false,
                extraProps = { evt -> evt.set("state", target.state) }
            )
        }
        return target.url to sameDoc
    }

    fun historyGo(delta: Int): String? = historyGoWithSameDocument(delta)?.first

    private fun installTimers() {
        fun wrapTimerFn(name: String, fnImpl: (BaseObject, Array<out BaseObject>) -> BaseObject) {
            val f = fn(name, fnImpl)
            windowObj.setHidden(name, f)
            jsGlobal.setHidden(name, f)
        }

        fun describeTimerCallback(cb: BaseFunction): String {
            val fnName = try {
                cb.name().trim()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                ""
            }
            if (fnName.isNotEmpty() && fnName != "anonymous") return fnName
            return try {
                cb.toString().replace('\n', ' ').replace('\r', ' ').take(120)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                "fn"
            }
        }

        wrapTimerFn("setTimeout") { _, params ->
            val cb = params.getOrNull(0) as? BaseFunction
                ?: return@wrapTimerFn jsGlobal.wrap(0.0)
            val delay = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
            val extraArgs = if (params.size > 2) params.copyOfRange(2, params.size) else emptyArray()
            val id = scheduler.setTimeout(delay, describeTimerCallback(cb)) {
                cb.call(windowObj, *extraArgs)
            }
            jsGlobal.wrap(id.toDouble())
        }

        wrapTimerFn("clearTimeout") { _, params ->
            val id = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: return@wrapTimerFn Undefined
            scheduler.clearTimer(id)
            Undefined
        }

        wrapTimerFn("setInterval") { _, params ->
            val cb = params.getOrNull(0) as? BaseFunction
                ?: return@wrapTimerFn jsGlobal.wrap(0.0)
            val interval = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
            val extraArgs = if (params.size > 2) params.copyOfRange(2, params.size) else emptyArray()
            val id = scheduler.setInterval(interval, describeTimerCallback(cb)) {
                cb.call(windowObj, *extraArgs)
            }
            jsGlobal.wrap(id.toDouble())
        }

        wrapTimerFn("clearInterval") { _, params ->
            val id = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: return@wrapTimerFn Undefined
            scheduler.clearTimer(id)
            Undefined
        }

        wrapTimerFn("requestAnimationFrame") { _, params ->
            val cb = params.getOrNull(0) as? BaseFunction
                ?: return@wrapTimerFn jsGlobal.wrap(0.0)
            val id = scheduler.requestAnimationFrame(describeTimerCallback(cb)) { ts ->
                cb.call(windowObj, jsGlobal.wrap(ts))
            }
            jsGlobal.wrap(id.toDouble())
        }

        wrapTimerFn("cancelAnimationFrame") { _, params ->
            val id = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: return@wrapTimerFn Undefined
            scheduler.cancelAnimationFrame(id)
            Undefined
        }

        wrapTimerFn("requestIdleCallback") { _, params ->
            val cb = params.getOrNull(0) as? BaseFunction
                ?: return@wrapTimerFn jsGlobal.wrap(0.0)
            val opts = params.getOrNull(1)
            val timeoutMs = opts?.takeIf { it !== Undefined && it !== Null }
                ?.get("timeout", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }
                ?.toDouble()
            val id = scheduler.setTimeout(0.0, "idle:${describeTimerCallback(cb)}") {
                val sliceStartMs = scheduler.nowMs()
                val deadline = GenericObject(jsGlobal).apply {
                    set("didTimeout", jsGlobal.wrap(timeoutMs != null && timeoutMs <= 0.0))
                    setHidden("timeRemaining", fn("timeRemaining") { _, _ ->
                        jsGlobal.wrap((50.0 - (scheduler.nowMs() - sliceStartMs)).coerceAtLeast(0.0))
                    })
                }
                cb.call(windowObj, deadline)
            }
            jsGlobal.wrap(id.toDouble())
        }

        wrapTimerFn("cancelIdleCallback") { _, params ->
            val id = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: return@wrapTimerFn Undefined
            scheduler.clearTimer(id)
            Undefined
        }
    }

    private fun installBase64AndEncoding() {
        val atobFn = fn("atob") { _, params ->
            val encoded = params.getOrNull(0)?.toString().orEmpty()
            val decoded = base64Decode(encoded)
                ?: throwDomException("The string to be decoded is not correctly encoded.", "InvalidCharacterError")
            jsGlobal.wrap(buildString(decoded.size) {
                for (b in decoded) append((b.toInt() and 0xFF).toChar())
            })
        }
        val btoaFn = fn("btoa") { _, params ->
            val raw = params.getOrNull(0)?.toString().orEmpty()
            val bytes = ByteArray(raw.length) { i ->
                val code = raw[i].code
                if (code > 0xFF) {
                    throwDomException("The string to be encoded contains characters outside of the Latin1 range.", "InvalidCharacterError")
                }
                code.toByte()
            }
            jsGlobal.wrap(base64Encode(bytes))
        }
        windowObj.setHidden("atob", atobFn)
        windowObj.setHidden("btoa", btoaFn)
        jsGlobal.setHidden("atob", atobFn)
        jsGlobal.setHidden("btoa", btoaFn)

        val textEncoderCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val inst = GenericObject(this, jsGlobal)
                inst.setHidden("encoding", jsGlobal.wrap("utf-8"))
                inst.setHidden("encode", fn("encode") { _, p ->
                    val s = p.getOrNull(0)?.takeIf { it !== Undefined }?.toString().orEmpty()
                    val utf8 = s.encodeToByteArray()
                    NjsEs6Polyfills.createUint8ArrayFromBytes(jsGlobal, utf8)
                })
                inst.setHidden("encodeInto", fn("encodeInto") { _, p ->
                    val s = p.getOrNull(0)?.takeIf { it !== Undefined }?.toString().orEmpty()
                    val dst = p.getOrNull(1)
                    val utf8 = s.encodeToByteArray()
                    val dstLen = dst?.get("length")?.toInt() ?: 0
                    val written = minOf(utf8.size, dstLen)
                    for (i in 0 until written) {
                        dst?.set(i, jsGlobal.wrap((utf8[i].toInt() and 0xFF).toDouble()))
                    }
                    GenericObject(jsGlobal).apply {
                        set("read", jsGlobal.wrap(s.length.toDouble()))
                        set("written", jsGlobal.wrap(written.toDouble()))
                    }
                })
                return inst
            }
            override fun name(): String = "TextEncoder"
        }

        val textDecoderCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val label = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString()?.lowercase()?.ifEmpty { "utf-8" } ?: "utf-8"
                val opts = params.getOrNull(1)
                val fatal = opts?.get("fatal", Scopable.OR_NULL)?.toBool() == true
                val ignoreBOM = opts?.get("ignoreBOM", Scopable.OR_NULL)?.toBool() == true
                val inst = GenericObject(this, jsGlobal)
                inst.setHidden("encoding", jsGlobal.wrap(label))
                inst.setHidden("fatal", jsGlobal.wrap(fatal))
                inst.setHidden("ignoreBOM", jsGlobal.wrap(ignoreBOM))
                inst.setHidden("decode", fn("decode") { _, p ->
                    val input = p.getOrNull(0)
                    if (input == null || input === Undefined || input === Null) {
                        return@fn jsGlobal.wrap("")
                    }
                    val bytes = extractByteArrayFromJs(input)
                    val str = if (label == "latin1" || label == "iso-8859-1" || label == "ascii") {
                        buildString(bytes.size) { for (b in bytes) append((b.toInt() and 0xFF).toChar()) }
                    } else {
                        bytes.decodeToString()
                    }
                    jsGlobal.wrap(if (!ignoreBOM && str.startsWith("\uFEFF")) str.substring(1) else str)
                })
                return inst
            }
            override fun name(): String = "TextDecoder"
        }

        windowObj.setHidden("TextEncoder", textEncoderCtor)
        windowObj.setHidden("TextDecoder", textDecoderCtor)
        jsGlobal.setHidden("TextEncoder", textEncoderCtor)
        jsGlobal.setHidden("TextDecoder", textDecoderCtor)
    }

    private fun installUrlAndSearchParams() {
        urlSearchParamsCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                return buildSearchParams(params.getOrNull(0), onMutate = null)
            }
            override fun name(): String = "URLSearchParams"
        }

        urlCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val rawInput = params.getOrNull(0)?.toString().orEmpty()
                val rawBase = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()
                val resolved = engine.resourceLoader.resolveUrl(rawInput, rawBase)
                if (!resolved.contains(':') && !resolved.startsWith("/")) {
                    throw JSError.JavaException("TypeError", "Invalid URL: $rawInput")
                }
                val parts = parseUriParts(resolved)
                val inst = GenericObject(this, jsGlobal)
                val (liveParams, syncSearchParams) = buildSearchParamsWithSync(jsGlobal.wrap(parts.search)) { serialized ->
                    parts.search = if (serialized.isEmpty()) "" else "?$serialized"
                }
                inst.setHidden("searchParams", liveParams)

                inst.defineProperty("href", fn("get_href") { _, _ -> jsGlobal.wrap(parts.href) }, fn("set_href") { _, a ->
                    val next = parseUriParts(a.getOrNull(0)?.toString().orEmpty())
                    parts.protocol = next.protocol
                    parts.username = next.username
                    parts.password = next.password
                    parts.hostname = next.hostname
                    parts.port = next.port
                    parts.pathname = next.pathname
                    parts.search = next.search
                    parts.hash = next.hash
                    syncSearchParams(parts.search)
                    Undefined
                })
                inst.defineProperty("origin", fn("get_origin") { _, _ -> jsGlobal.wrap(parts.origin) }, jsGlobal.NOOP)
                inst.defineProperty("protocol", fn("get_protocol") { _, _ -> jsGlobal.wrap(parts.protocol) }, fn("set_protocol") { _, a ->
                    val proto = a.getOrNull(0)?.toString().orEmpty().trimEnd(':')
                    if (proto.isNotEmpty()) parts.protocol = "${proto.lowercase()}:"
                    Undefined
                })
                inst.defineProperty("host", fn("get_host") { _, _ -> jsGlobal.wrap(parts.host) }, fn("set_host") { _, a ->
                    val raw = a.getOrNull(0)?.toString().orEmpty()
                    val colon = raw.lastIndexOf(':')
                    if (colon > 0 && !raw.endsWith(']')) {
                        parts.hostname = raw.substring(0, colon)
                        parts.port = raw.substring(colon + 1)
                    } else {
                        parts.hostname = raw
                        parts.port = ""
                    }
                    Undefined
                })
                inst.defineProperty("hostname", fn("get_hostname") { _, _ -> jsGlobal.wrap(parts.hostname) }, fn("set_hostname") { _, a ->
                    parts.hostname = a.getOrNull(0)?.toString().orEmpty()
                    Undefined
                })
                inst.defineProperty("port", fn("get_port") { _, _ -> jsGlobal.wrap(parts.port) }, fn("set_port") { _, a ->
                    parts.port = a.getOrNull(0)?.toString().orEmpty()
                    Undefined
                })
                inst.defineProperty("username", fn("get_username") { _, _ -> jsGlobal.wrap(parts.username) }, fn("set_username") { _, a ->
                    parts.username = a.getOrNull(0)?.toString().orEmpty()
                    Undefined
                })
                inst.defineProperty("password", fn("get_password") { _, _ -> jsGlobal.wrap(parts.password) }, fn("set_password") { _, a ->
                    parts.password = a.getOrNull(0)?.toString().orEmpty()
                    Undefined
                })
                inst.defineProperty("pathname", fn("get_pathname") { _, _ -> jsGlobal.wrap(parts.pathname) }, fn("set_pathname") { _, a ->
                    val p = a.getOrNull(0)?.toString().orEmpty()
                    parts.pathname = if (p.startsWith("/")) p else "/$p"
                    Undefined
                })
                inst.defineProperty("search", fn("get_search") { _, _ -> jsGlobal.wrap(parts.search) }, fn("set_search") { _, a ->
                    val s = a.getOrNull(0)?.toString().orEmpty()
                    parts.search = if (s.isEmpty() || s == "?") "" else if (s.startsWith("?")) s else "?$s"
                    syncSearchParams(parts.search)
                    Undefined
                })
                inst.defineProperty("hash", fn("get_hash") { _, _ -> jsGlobal.wrap(parts.hash) }, fn("set_hash") { _, a ->
                    val h = a.getOrNull(0)?.toString().orEmpty()
                    parts.hash = if (h.isEmpty() || h == "#") "" else if (h.startsWith("#")) h else "#$h"
                    Undefined
                })
                inst.setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap(parts.href) })
                inst.setHidden("toJSON", fn("toJSON") { _, _ -> jsGlobal.wrap(parts.href) })
                return inst
            }
            override fun name(): String = "URL"
        }

        urlCtor.setHidden("createObjectURL", fn("createObjectURL") { _, params ->
            val blob = params.getOrNull(0) ?: return@fn jsGlobal.wrap("")
            val mime = blob.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val bytes = extractByteArrayFromJs(blob)
            jsGlobal.wrap(engine.resourceLoader.registerBlob(mime, bytes))
        })
        urlCtor.setHidden("revokeObjectURL", fn("revokeObjectURL") { _, params ->
            val u = params.getOrNull(0)?.toString().orEmpty()
            if (u.isNotEmpty()) engine.resourceLoader.revokeBlob(u)
            Undefined
        })

        windowObj.setHidden("URLSearchParams", urlSearchParamsCtor)
        windowObj.setHidden("URL", urlCtor)
        jsGlobal.setHidden("URLSearchParams", urlSearchParamsCtor)
        jsGlobal.setHidden("URL", urlCtor)
    }

    private fun buildSearchParams(
        initArg: BaseObject?,
        onMutate: ((String) -> Unit)?
    ): GenericObject = buildSearchParamsWithSync(initArg, onMutate).first

    private fun buildSearchParamsWithSync(
        initArg: BaseObject?,
        onMutate: ((String) -> Unit)?
    ): Pair<GenericObject, (String) -> Unit> {
        val pairs = ArrayList<Pair<String, String>>()

        fun parseQueryString(raw: String) {
            val clean = raw.removePrefix("?")
            if (clean.isEmpty()) return
            for (part in clean.split('&')) {
                if (part.isEmpty()) continue
                val eq = part.indexOf('=')
                if (eq < 0) {
                    pairs.add(decodeFormComponent(part) to "")
                } else {
                    pairs.add(decodeFormComponent(part.substring(0, eq)) to decodeFormComponent(part.substring(eq + 1)))
                }
            }
        }

        when {
            initArg == null || initArg === Undefined || initArg === Null -> Unit
            initArg is GenericArray -> {
                for (i in 0 until initArg.length()) {
                    val item = initArg.get(i)
                    pairs.add(item.get(0).toString() to item.get(1).toString())
                }
            }
            initArg is GenericObject && initArg !is com.nexustools.njs.runtime.JSString.Instance -> {
                val iterated = NjsEs6Polyfills.consumeIterable(jsGlobal, initArg)
                if (iterated != null) {
                    for (item in iterated) {
                        pairs.add(item.get(0).toString() to item.get(1).toString())
                    }
                } else {
                    for (k in initArg.keys()) {
                        pairs.add(k to initArg.get(k).toString())
                    }
                }
            }
            else -> parseQueryString(initArg.toString())
        }

        fun serialize(): String =
            pairs.joinToString("&") { "${encodeFormComponent(it.first)}=${encodeFormComponent(it.second)}" }

        val inst = GenericObject(urlSearchParamsCtor, jsGlobal)
        inst.setHidden("get", fn("get") { _, args ->
            val key = args.getOrNull(0)?.toString().orEmpty()
            val match = pairs.firstOrNull { it.first == key }?.second
            if (match != null) jsGlobal.wrap(match) else Null
        })
        inst.setHidden("getAll", fn("getAll") { _, args ->
            val key = args.getOrNull(0)?.toString().orEmpty()
            val arr = pairs.filter { it.first == key }.map { jsGlobal.wrap(it.second) as BaseObject? }.toTypedArray()
            GenericArray(jsGlobal, jsGlobal.Array, arr)
        })
        inst.setHidden("has", fn("has") { _, args ->
            val key = args.getOrNull(0)?.toString().orEmpty()
            jsGlobal.wrap(pairs.any { it.first == key })
        })
        inst.setHidden("append", fn("append") { _, args ->
            pairs.add(args.getOrNull(0)?.toString().orEmpty() to args.getOrNull(1)?.toString().orEmpty())
            onMutate?.invoke(serialize())
            Undefined
        })
        inst.setHidden("set", fn("set") { _, args ->
            val key = args.getOrNull(0)?.toString().orEmpty()
            val value = args.getOrNull(1)?.toString().orEmpty()
            val firstIdx = pairs.indexOfFirst { it.first == key }
            pairs.removeAll { it.first == key }
            if (firstIdx >= 0) pairs.add(firstIdx.coerceAtMost(pairs.size), key to value)
            else pairs.add(key to value)
            onMutate?.invoke(serialize())
            Undefined
        })
        inst.setHidden("delete", fn("delete") { _, args ->
            val key = args.getOrNull(0)?.toString().orEmpty()
            pairs.removeAll { it.first == key }
            onMutate?.invoke(serialize())
            Undefined
        })
        inst.setHidden("forEach", fn("forEach") { _, args ->
            val cb = args.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val thisArg = args.getOrNull(1) ?: Undefined
            for ((k, v) in pairs.toList()) {
                cb.call(thisArg, jsGlobal.wrap(v), jsGlobal.wrap(k), inst)
            }
            Undefined
        })
        inst.setHidden("keys", fn("keys") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, pairs.map { jsGlobal.wrap(it.first) })
        })
        inst.setHidden("values", fn("values") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, pairs.map { jsGlobal.wrap(it.second) })
        })
        val entriesFn = fn("entries") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, pairs.map {
                GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(it.first), jsGlobal.wrap(it.second)))
            })
        }
        inst.setHidden("entries", entriesFn)
        inst.set(jsGlobal.Symbol.iteratorSymbol, entriesFn)
        inst.defineProperty("size", fn("get_size") { _, _ -> jsGlobal.wrap(pairs.size.toDouble()) }, jsGlobal.NOOP)
        inst.setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap(serialize()) })
        return inst to { rawSearch: String ->
            pairs.clear()
            parseQueryString(rawSearch)
        }
    }

    private fun installLocationAndHistory() {
        locationObj = GenericObject(jsGlobal)
        locationObj.defineProperty("href",
            fn("get_href") { _, _ -> jsGlobal.wrap(engine.document.url) },
            fn("set_href") { _, params ->
                val target = params.getOrNull(0)?.toString().orEmpty()
                if (!suppressingNavReload && target.isNotEmpty()) {
                    val resolved = resolveNavigationTarget(target)
                    val curNoHash = engine.document.url.substringBefore('#')
                    val nextNoHash = resolved.substringBefore('#')
                    if (curNoHash == nextNoHash) {
                        syncLocationFieldsFromUrl(resolved)
                    } else {
                        onNavigateRequest(resolved)
                    }
                }
                Undefined
            }
        )
        locationObj.defineProperty("hash",
            fn("get_hash") { _, _ -> jsGlobal.wrap(parseUriParts(engine.document.url).hash) },
            fn("set_hash") { _, params ->
                val h = params.getOrNull(0)?.toString().orEmpty()
                val cleanHash = if (h.isEmpty() || h == "#") "" else if (h.startsWith("#")) h else "#$h"
                val base = engine.document.url.substringBefore('#')
                val nextUrl = base + cleanHash
                syncLocationFieldsFromUrl(nextUrl)
                events.dispatchSimpleEvent(windowObj, "hashchange", bubbles = false, cancelable = false)
                Undefined
            }
        )
        locationObj.setHidden("assign", fn("assign") { _, params ->
            val target = params.getOrNull(0)?.toString().orEmpty()
            if (target.isNotEmpty()) onNavigateRequest(resolveNavigationTarget(target))
            Undefined
        })
        locationObj.setHidden("replace", fn("replace") { _, params ->
            val target = params.getOrNull(0)?.toString().orEmpty()
            if (target.isNotEmpty()) {
                val resolved = resolveNavigationTarget(target)
                if (historyIndex in historyStack.indices) {
                    historyStack[historyIndex] = historyStack[historyIndex].copy(url = resolved)
                }
                onNavigateRequest(resolved)
            }
            Undefined
        })
        locationObj.setHidden("reload", fn("reload") { _, _ ->
            onReloadRequest()
            Undefined
        })
        locationObj.setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap(engine.document.url) })
        syncLocationFieldsFromUrl(engine.document.url)

        historyObj = GenericObject(jsGlobal)
        historyObj.defineProperty("length", fn("get_length") { _, _ -> jsGlobal.wrap(historyStack.size.toDouble()) }, jsGlobal.NOOP)
        historyObj.defineProperty("state", fn("get_state") { _, _ ->
            historyStack.getOrNull(historyIndex)?.state ?: Null
        }, jsGlobal.NOOP)
        historyObj.setHidden("pushState", fn("pushState") { _, params ->
            val state = params.getOrNull(0) ?: Null
            val urlArg = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toString()
            val newUrl = if (urlArg != null) resolveNavigationTarget(urlArg) else engine.document.url
            while (historyStack.size > historyIndex + 1) {
                historyStack.removeAt(historyStack.size - 1)
            }
            historyStack.add(HistoryEntry(newUrl, state, currentDocumentId))
            historyIndex = historyStack.size - 1
            syncLocationFieldsFromUrl(newUrl)
            Undefined
        })
        historyObj.setHidden("replaceState", fn("replaceState") { _, params ->
            val state = params.getOrNull(0) ?: Null
            val urlArg = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }?.toString()
            val newUrl = if (urlArg != null) resolveNavigationTarget(urlArg) else engine.document.url
            if (historyIndex in historyStack.indices) {
                historyStack[historyIndex] = HistoryEntry(newUrl, state, currentDocumentId)
            } else {
                historyStack.add(HistoryEntry(newUrl, state, currentDocumentId))
                historyIndex = historyStack.size - 1
            }
            syncLocationFieldsFromUrl(newUrl)
            Undefined
        })
        historyObj.setHidden("go", fn("go") { _, params ->
            val delta = params.getOrNull(0)?.toInt() ?: 0
            if (delta != 0) {
                val nextIdx = historyIndex + delta
                if (nextIdx in historyStack.indices) {
                    historyIndex = nextIdx
                    val target = historyStack[historyIndex]
                    syncLocationFieldsFromUrl(target.url)
                    events.dispatchSimpleEvent(
                        windowObj,
                        "popstate",
                        bubbles = false,
                        cancelable = false,
                        extraProps = { evt -> evt.set("state", target.state) }
                    )
                }
            }
            Undefined
        })
        historyObj.setHidden("back", fn("back") { _, _ ->
            (historyObj.get("go") as BaseFunction).call(historyObj, jsGlobal.wrap(-1.0))
        })
        historyObj.setHidden("forward", fn("forward") { _, _ ->
            (historyObj.get("go") as BaseFunction).call(historyObj, jsGlobal.wrap(1.0))
        })

        for (bomCtorName in listOf("History", "Location", "Navigator", "Screen", "Storage", "Performance", "FontFace", "FontFaceSet")) {
            val c = object : AbstractFunction(jsGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
                override fun name(): String = bomCtorName
            }
            windowObj.setHidden(bomCtorName, c)
            jsGlobal.setHidden(bomCtorName, c)
        }
        (jsGlobal.get("History", Scopable.OR_NULL) as? BaseFunction)?.let {
            historyObj.setPrototypeOf(it.prototype())
        }
        (jsGlobal.get("Location", Scopable.OR_NULL) as? BaseFunction)?.let {
            locationObj.setPrototypeOf(it.prototype())
        }
        windowObj.setHidden("location", locationObj)
        jsGlobal.setHidden("location", locationObj)
        registry.locationObject = locationObj
        windowObj.setHidden("history", historyObj)
        jsGlobal.setHidden("history", historyObj)
    }

    private fun resolveNavigationTarget(target: String): String {
        val trimmed = target.trim()
        if (trimmed.startsWith("#")) {
            return engine.document.url.substringBefore('#') + trimmed
        }
        return engine.resourceLoader.resolveUrl(trimmed, engine.document.url)
    }

    private fun syncLocationFieldsFromUrl(url: String) {
        engine.document.url = url
        val p = parseUriParts(url)
        locationObj.setHidden("protocol", jsGlobal.wrap(p.protocol))
        locationObj.setHidden("host", jsGlobal.wrap(p.host))
        locationObj.setHidden("hostname", jsGlobal.wrap(p.hostname))
        locationObj.setHidden("port", jsGlobal.wrap(p.port))
        locationObj.setHidden("pathname", jsGlobal.wrap(p.pathname))
        locationObj.setHidden("search", jsGlobal.wrap(p.search))
        locationObj.setHidden("origin", jsGlobal.wrap(p.origin))
    }

    private fun installTrustedTypesApi() {
        val ttPolicies = LinkedHashMap<String, GenericObject>()
        var defaultPolicyObj: BaseObject = Null

        fun makeTrustedWrapper(typeTag: String, value: String): GenericObject = GenericObject(jsGlobal).apply {
            setHidden("__trustedType", jsGlobal.wrap(typeTag))
            setHidden("toString", fn("toString") { _, _ -> jsGlobal.wrap(value) })
            setHidden("toJSON", fn("toJSON") { _, _ -> jsGlobal.wrap(value) })
        }

        val ttObj = GenericObject(jsGlobal).apply {
            defineProperty("defaultPolicy", fn("get_defaultPolicy") { _, _ -> defaultPolicyObj }, jsGlobal.NOOP)
            setHidden("emptyHTML", makeTrustedWrapper("TrustedHTML", ""))
            setHidden("emptyScript", makeTrustedWrapper("TrustedScript", ""))
            setHidden("isHTML", fn("isHTML") { _, p ->
                val v = p.getOrNull(0) as? GenericObject
                jsGlobal.wrap(v?.get("__trustedType", Scopable.OR_NULL)?.toString() == "TrustedHTML")
            })
            setHidden("isScript", fn("isScript") { _, p ->
                val v = p.getOrNull(0) as? GenericObject
                jsGlobal.wrap(v?.get("__trustedType", Scopable.OR_NULL)?.toString() == "TrustedScript")
            })
            setHidden("isScriptURL", fn("isScriptURL") { _, p ->
                val v = p.getOrNull(0) as? GenericObject
                jsGlobal.wrap(v?.get("__trustedType", Scopable.OR_NULL)?.toString() == "TrustedScriptURL")
            })
            setHidden("getAttributeType", fn("getAttributeType") { _, p ->
                val tag = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
                val attr = p.getOrNull(1)?.toString()?.lowercase().orEmpty()
                when {
                    tag == "script" && attr == "src" -> jsGlobal.wrap("TrustedScriptURL")
                    tag == "iframe" && attr == "srcdoc" -> jsGlobal.wrap("TrustedHTML")
                    attr.startsWith("on") -> jsGlobal.wrap("TrustedScript")
                    else -> Null
                }
            })
            setHidden("getPropertyType", fn("getPropertyType") { _, p ->
                val prop = p.getOrNull(1)?.toString()?.lowercase().orEmpty()
                when (prop) {
                    "innerhtml", "outerhtml" -> jsGlobal.wrap("TrustedHTML")
                    "src" -> jsGlobal.wrap("TrustedScriptURL")
                    else -> Null
                }
            })
            setHidden("createPolicy", fn("createPolicy") { _, p ->
                val name = p.getOrNull(0)?.toString().orEmpty()
                val rules = p.getOrNull(1) as? GenericObject
                val policy = GenericObject(jsGlobal).apply {
                    setHidden("name", jsGlobal.wrap(name))
                    fun attachCreator(methodName: String, fnName: String, typeTag: String) {
                        val userFn = rules?.get(fnName, Scopable.OR_NULL) as? BaseFunction
                        setHidden(methodName, fn(methodName) { _, args ->
                            val input = args.getOrNull(0)?.toString().orEmpty()
                            val res = if (userFn != null) {
                                userFn.call(Undefined, *args).toString()
                            } else {
                                input
                            }
                            makeTrustedWrapper(typeTag, res)
                        })
                    }
                    attachCreator("createHTML", "createHTML", "TrustedHTML")
                    attachCreator("createScript", "createScript", "TrustedScript")
                    attachCreator("createScriptURL", "createScriptURL", "TrustedScriptURL")
                }
                ttPolicies[name] = policy
                if (name == "default") defaultPolicyObj = policy
                policy
            })
        }
        windowObj.setHidden("trustedTypes", ttObj)
        jsGlobal.setHidden("trustedTypes", ttObj)
    }

    private fun installNavigatorScreenAndPerf() {
        val ua = userAgentOverride?.takeIf { it.isNotBlank() }
            ?: com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader.DEFAULT_CHROME_USER_AGENT
        val navObj = GenericObject(jsGlobal).apply {
            setHidden("userAgent", jsGlobal.wrap(ua))
            setHidden("appVersion", jsGlobal.wrap(ua.removePrefix("Mozilla/")))
            setHidden("appName", jsGlobal.wrap("Netscape"))
            setHidden("appCodeName", jsGlobal.wrap("Mozilla"))
            setHidden("product", jsGlobal.wrap("Gecko"))
            setHidden("productSub", jsGlobal.wrap("20030107"))
            setHidden("vendorSub", jsGlobal.wrap(""))
            setHidden("language", jsGlobal.wrap("en-US"))
            setHidden("languages", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap("en-US"), jsGlobal.wrap("en"))))
            setHidden("platform", jsGlobal.wrap("Win32"))
            setHidden("vendor", jsGlobal.wrap("Google Inc."))
            setHidden("onLine", jsGlobal.wrap(true))
            setHidden("cookieEnabled", jsGlobal.wrap(engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true)))
            setHidden("hardwareConcurrency", jsGlobal.wrap(8.0))
        }
        windowObj.setHidden("navigator", navObj)
        jsGlobal.setHidden("navigator", navObj)
        windowObj.defineProperty("origin", fn("get_origin") { _, _ ->
            jsGlobal.wrap(parseUriParts(engine.document.url).origin)
        }, jsGlobal.NOOP)
        installTrustedTypesApi()

        val screenObj = GenericObject(jsGlobal).apply {
            setHidden("width", jsGlobal.wrap(engine.session.viewportWidth.toDouble()))
            setHidden("height", jsGlobal.wrap(engine.session.viewportHeight.toDouble()))
            setHidden("availWidth", jsGlobal.wrap(engine.session.viewportWidth.toDouble()))
            setHidden("availHeight", jsGlobal.wrap(engine.session.viewportHeight.toDouble()))
            setHidden("colorDepth", jsGlobal.wrap(24.0))
            setHidden("pixelDepth", jsGlobal.wrap(24.0))
        }
        windowObj.setHidden("screen", screenObj)
        jsGlobal.setHidden("screen", screenObj)
        windowObj.defineProperty("innerWidth", fn("get_iw") { _, _ -> jsGlobal.wrap(engine.session.viewportWidth.toDouble()) }, jsGlobal.NOOP)
        windowObj.defineProperty("innerHeight", fn("get_ih") { _, _ -> jsGlobal.wrap(engine.session.viewportHeight.toDouble()) }, jsGlobal.NOOP)
        windowObj.defineProperty("outerWidth", fn("get_ow") { _, _ -> jsGlobal.wrap(engine.session.viewportWidth.toDouble()) }, jsGlobal.NOOP)
        windowObj.defineProperty("outerHeight", fn("get_oh") { _, _ -> jsGlobal.wrap(engine.session.viewportHeight.toDouble()) }, jsGlobal.NOOP)
        windowObj.setHidden("devicePixelRatio", jsGlobal.wrap(1.0))
        windowObj.defineProperty("scrollX", fn("get_sx") { _, _ ->
            engine.ensureLayoutSynced()
            jsGlobal.wrap(engine.session.rootNode.scrollOffsetX.toDouble())
        }, jsGlobal.NOOP)
        windowObj.defineProperty("scrollY", fn("get_sy") { _, _ ->
            engine.ensureLayoutSynced()
            jsGlobal.wrap(engine.session.rootNode.scrollOffsetY.toDouble())
        }, jsGlobal.NOOP)
        windowObj.setHidden("pageXOffset", windowObj.get("scrollX"))
        windowObj.setHidden("pageYOffset", windowObj.get("scrollY"))
        val windowScrollToFn = fn("scrollTo") { _, params ->
            engine.ensureLayoutSynced()
            val root = engine.session.rootNode
            val arg0 = params.getOrNull(0)
            val isOptsDict = arg0 is GenericObject &&
                arg0 !is JSNumber.Instance &&
                arg0 !is JSBoolean.Instance &&
                arg0 !is JSString.Instance
            val x = if (isOptsDict) {
                arg0.get("left", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: root.scrollOffsetX.toDouble()
            } else {
                arg0?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
            }
            val y = if (isOptsDict) {
                arg0.get("top", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: root.scrollOffsetY.toDouble()
            } else {
                params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
            }
            root.scrollTo(x.roundToInt().coerceAtLeast(0), y.roundToInt().coerceAtLeast(0))
            engine.document.documentElement?.let { el ->
                el.scrollLeftPx = root.scrollOffsetX.toDouble()
                el.scrollTopPx = root.scrollOffsetY.toDouble()
            }
            events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false, cancelable = false)
            Undefined
        }
        windowObj.setHidden("scrollTo", windowScrollToFn)
        windowObj.setHidden("scroll", windowScrollToFn)
        windowObj.setHidden("scrollBy", fn("scrollBy") { _, params ->
            engine.ensureLayoutSynced()
            val root = engine.session.rootNode
            val arg0 = params.getOrNull(0)
            val isOptsDict = arg0 is GenericObject &&
                arg0 !is JSNumber.Instance &&
                arg0 !is JSBoolean.Instance &&
                arg0 !is JSString.Instance
            val dx = if (isOptsDict) {
                arg0.get("left", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
            } else {
                arg0?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
            }
            val dy = if (isOptsDict) {
                arg0.get("top", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toDouble() ?: 0.0
            } else {
                params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
            }
            root.scrollTo(
                (root.scrollOffsetX + dx.roundToInt()).coerceAtLeast(0),
                (root.scrollOffsetY + dy.roundToInt()).coerceAtLeast(0)
            )
            engine.document.documentElement?.let { el ->
                el.scrollLeftPx = root.scrollOffsetX.toDouble()
                el.scrollTopPx = root.scrollOffsetY.toDouble()
            }
            events.dispatchSimpleEvent(windowObj, "scroll", bubbles = false, cancelable = false)
            Undefined
        })

        val marks = LinkedHashMap<String, Double>()
        val navStartEpoch = 1700000000000.0
        val timingObj = GenericObject(jsGlobal).apply {
            setHidden("navigationStart", jsGlobal.wrap(navStartEpoch))
            setHidden("unloadEventStart", jsGlobal.wrap(0.0))
            setHidden("unloadEventEnd", jsGlobal.wrap(0.0))
            setHidden("redirectStart", jsGlobal.wrap(0.0))
            setHidden("redirectEnd", jsGlobal.wrap(0.0))
            setHidden("fetchStart", jsGlobal.wrap(navStartEpoch + 1.0))
            setHidden("domainLookupStart", jsGlobal.wrap(navStartEpoch + 2.0))
            setHidden("domainLookupEnd", jsGlobal.wrap(navStartEpoch + 5.0))
            setHidden("connectStart", jsGlobal.wrap(navStartEpoch + 5.0))
            setHidden("connectEnd", jsGlobal.wrap(navStartEpoch + 15.0))
            setHidden("secureConnectionStart", jsGlobal.wrap(navStartEpoch + 8.0))
            setHidden("requestStart", jsGlobal.wrap(navStartEpoch + 16.0))
            setHidden("responseStart", jsGlobal.wrap(navStartEpoch + 25.0))
            setHidden("responseEnd", jsGlobal.wrap(navStartEpoch + 35.0))
            setHidden("domLoading", jsGlobal.wrap(navStartEpoch + 36.0))
            setHidden("domInteractive", jsGlobal.wrap(navStartEpoch + 50.0))
            setHidden("domContentLoadedEventStart", jsGlobal.wrap(navStartEpoch + 52.0))
            setHidden("domContentLoadedEventEnd", jsGlobal.wrap(navStartEpoch + 54.0))
            setHidden("domComplete", jsGlobal.wrap(navStartEpoch + 80.0))
            setHidden("loadEventStart", jsGlobal.wrap(navStartEpoch + 81.0))
            setHidden("loadEventEnd", jsGlobal.wrap(navStartEpoch + 82.0))
        }
        val perfObj = GenericObject(jsGlobal).apply {
            setHidden("timeOrigin", jsGlobal.wrap(navStartEpoch))
            setHidden("timing", timingObj)
            setHidden("now", fn("now") { _, _ -> jsGlobal.wrap(scheduler.nowMs()) })
            setHidden("mark", fn("mark") { _, p ->
                val n = p.getOrNull(0)?.toString().orEmpty()
                if (n.isNotEmpty()) marks[n] = scheduler.nowMs()
                Undefined
            })
            setHidden("measure", fn("measure") { _, p ->
                val startName = p.getOrNull(1)?.takeIf { it !== Undefined }?.toString()
                val endName = p.getOrNull(2)?.takeIf { it !== Undefined }?.toString()
                val sTime = startName?.let { marks[it] } ?: 0.0
                val eTime = endName?.let { marks[it] } ?: scheduler.nowMs()
                GenericObject(jsGlobal).apply {
                    set("name", jsGlobal.wrap(p.getOrNull(0)?.toString().orEmpty()))
                    set("startTime", jsGlobal.wrap(sTime))
                    set("duration", jsGlobal.wrap((eTime - sTime).coerceAtLeast(0.0)))
                }
            })
        }
        windowObj.setHidden("performance", perfObj)
        jsGlobal.setHidden("performance", perfObj)
    }

    private fun currentStorageOrigin(url: String = engine.document.url): String {
        originStoragePersistence?.let { return it.normalizeOriginKey(url) }
        val trimmed = url.trim()
        val scheme = trimmed.substringBefore("://", "").lowercase()
        if (scheme == "http" || scheme == "https") {
            val authority = trimmed.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            if (authority.isNotEmpty()) return "$scheme://$authority"
        }
        return if (trimmed.startsWith("file://", ignoreCase = true)) "file://" else "null"
    }

    private fun installStorageApis() {
        fun makeStorageObject(backing: MutableMap<String, String>, persistLocal: Boolean): GenericObject {
            fun ensureAllowed() {
                if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true)) {
                    throwDomException("Access to WebStorage is disabled by WebView capabilities", "SecurityError")
                }
            }
            val storage = GenericObject(jsGlobal)
            storage.defineProperty("length", fn("get_length") { _, _ ->
                ensureAllowed()
                jsGlobal.wrap(backing.size.toDouble())
            }, jsGlobal.NOOP)
            storage.setHidden("getItem", fn("getItem") { _, p ->
                ensureAllowed()
                val k = p.getOrNull(0)?.toString().orEmpty()
                val v = backing[k]
                if (v != null) jsGlobal.wrap(v) else Null
            })
            storage.setHidden("setItem", fn("setItem") { _, p ->
                ensureAllowed()
                val k = p.getOrNull(0)?.toString().orEmpty()
                val v = p.getOrNull(1)?.toString().orEmpty()
                backing[k] = v
                if (persistLocal) {
                    val origin = currentStorageOrigin()
                    if (origin != "null") {
                        originStoragePersistence?.setLocalStorageItem(origin, k, v)
                    }
                }
                Undefined
            })
            storage.setHidden("removeItem", fn("removeItem") { _, p ->
                ensureAllowed()
                val k = p.getOrNull(0)?.toString().orEmpty()
                backing.remove(k)
                if (persistLocal) {
                    val origin = currentStorageOrigin()
                    if (origin != "null") {
                        originStoragePersistence?.removeLocalStorageItem(origin, k)
                    }
                }
                Undefined
            })
            storage.setHidden("clear", fn("clear") { _, _ ->
                ensureAllowed()
                backing.clear()
                if (persistLocal) {
                    val origin = currentStorageOrigin()
                    if (origin != "null") {
                        originStoragePersistence?.clearLocalStorage(origin)
                    }
                }
                Undefined
            })
            storage.setHidden("key", fn("key") { _, p ->
                ensureAllowed()
                val idx = p.getOrNull(0)?.toInt() ?: -1
                val k = backing.keys.elementAtOrNull(idx)
                if (k != null) jsGlobal.wrap(k) else Null
            })
            return storage
        }

        val local = makeStorageObject(localStorageMap, persistLocal = true)
        val session = makeStorageObject(sessionStorageMap, persistLocal = false)
        windowObj.setHidden("localStorage", local)
        windowObj.setHidden("sessionStorage", session)
        jsGlobal.setHidden("localStorage", local)
        jsGlobal.setHidden("sessionStorage", session)
    }

    private fun installCrypto() {
        val cryptoObj = GenericObject(jsGlobal)
        cryptoObj.setHidden("getRandomValues", fn("getRandomValues") { _, params ->
            val target = params.getOrNull(0)
                ?: throwDomException("TypeMismatchError: TypedArray expected", "TypeMismatchError")
            when (target) {
                is Uint8Array.Instance -> {
                    val buf = target.arrayStorage ?: ByteArray(0)
                    Random.Default.nextBytes(buf)
                }
                is Uint8ClampedArray.Instance -> {
                    val buf = target.arrayStorage ?: ByteArray(0)
                    Random.Default.nextBytes(buf)
                }
                else -> {
                    val len = target.get("length").toInt().coerceAtLeast(0)
                    for (i in 0 until len) {
                        val rnd = when (target) {
                            is Int8Array.Instance -> Random.Default.nextInt(-128, 128).toDouble()
                            is Uint16Array.Instance -> Random.Default.nextInt(0, 65536).toDouble()
                            is Int16Array.Instance -> Random.Default.nextInt(-32768, 32768).toDouble()
                            is Uint32Array.Instance -> (Random.Default.nextLong() and 0xFFFFFFFFL).toDouble()
                            is Int32Array.Instance -> Random.Default.nextInt().toDouble()
                            else -> Random.Default.nextInt(1, 256).toDouble()
                        }
                        target.set(i, jsGlobal.wrap(rnd))
                    }
                }
            }
            target
        })
        cryptoObj.setHidden("randomUUID", fn("randomUUID") { _, _ ->
            val bytes = Random.Default.nextBytes(16)
            bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
            bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
            val uuid = buildString(36) {
                for (i in bytes.indices) {
                    if (i == 4 || i == 6 || i == 8 || i == 10) append('-')
                    val v = bytes[i].toInt() and 0xFF
                    append("0123456789abcdef"[v ushr 4])
                    append("0123456789abcdef"[v and 0x0F])
                }
            }
            jsGlobal.wrap(uuid)
        })
        windowObj.setHidden("crypto", cryptoObj)
        jsGlobal.setHidden("crypto", cryptoObj)
    }

    private fun installDomParser() {
        val ctor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val inst = GenericObject(this, jsGlobal)
                inst.setHidden("parseFromString", fn("parseFromString") { _, p ->
                    val markup = p.getOrNull(0)?.toString().orEmpty()
                    val mimeType = p.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString()?.trim()?.lowercase()
                    val xmlMode = mimeType == "text/xml" ||
                        mimeType == "application/xml" ||
                        mimeType == "application/xhtml+xml" ||
                        mimeType == "image/svg+xml"
                    val parsedDom = DomHandler.parseDocument(
                        markup,
                        if (xmlMode) WebDomHtmlParser.XML_OPTIONS else WebDomHtmlParser.HTML_OPTIONS
                    )
                    val subDoc = WebDomHtmlParser.toWebDomDocument(
                        parsedDom,
                        url = engine.document.url,
                        allowStorage = engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true),
                        xmlMode = xmlMode
                    )
                    registry.wrapNode(subDoc)
                })
                return inst
            }
            override fun name(): String = "DOMParser"
        }
        windowObj.setHidden("DOMParser", ctor)
        jsGlobal.setHidden("DOMParser", ctor)
    }

    private fun installAbortController() {
        val abortSignalCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject = createAbortSignal(this)
            override fun name(): String = "AbortSignal"
        }
        abortSignalCtor.setHidden("abort", fn("abort") { _, p ->
            val sig = createAbortSignal(abortSignalCtor)
            triggerAbortSignal(sig, p.getOrNull(0) ?: jsGlobal.wrap("AbortError"))
            sig
        })

        val abortControllerCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val sig = createAbortSignal(abortSignalCtor)
                val ctrl = GenericObject(this, jsGlobal)
                ctrl.setHidden("signal", sig)
                ctrl.setHidden("abort", fn("abort") { _, p ->
                    val reason = p.getOrNull(0)?.takeIf { it !== Undefined }
                        ?: ((jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
                            ?.construct(jsGlobal.wrap("The operation was aborted."), jsGlobal.wrap("AbortError"))
                            ?: jsGlobal.wrap("AbortError"))
                    triggerAbortSignal(sig, reason)
                    Undefined
                })
                return ctrl
            }
            override fun name(): String = "AbortController"
        }

        windowObj.setHidden("AbortSignal", abortSignalCtor)
        windowObj.setHidden("AbortController", abortControllerCtor)
        jsGlobal.setHidden("AbortSignal", abortSignalCtor)
        jsGlobal.setHidden("AbortController", abortControllerCtor)
    }

    private fun createAbortSignal(signalCtor: AbstractFunction): GenericObject {
        val sig = GenericObject(signalCtor, jsGlobal)
        sig.set("aborted", jsGlobal.wrap(false))
        sig.set("reason", Undefined)
        sig.setHidden("onabort", Null)
        events.attachEventTargetMethods(sig, sig)
        return sig
    }

    private fun triggerAbortSignal(signal: GenericObject, reason: BaseObject) {
        if (signal.get("aborted").toBool()) return
        signal.set("aborted", jsGlobal.wrap(true))
        signal.set("reason", reason)
        events.dispatchSimpleEvent(signal, "abort", bubbles = false, cancelable = false)
    }

    private fun installObservers() {
        val moCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val cb = params.getOrNull(0) as? BaseFunction
                    ?: throw JSError.JavaException("TypeError", "MutationObserver callback must be a function")
                val inst = GenericObject(this, jsGlobal)
                val binding = MutationObserverBinding(inst, cb)
                mutationObservers.add(binding)

                inst.setHidden("observe", fn("observe") { _, args ->
                    val node = registry.unwrapNode(args.getOrNull(0))
                        ?: throw JSError.JavaException("TypeError", "MutationObserver.observe requires a DOM Node")
                    val opts = args.getOrNull(1)
                    val childList = opts?.get("childList", Scopable.OR_NULL)?.toBool() == true
                    val attrFilterObj = opts?.get("attributeFilter", Scopable.OR_NULL)
                    val attrFilter: Set<String>? = if (attrFilterObj is GenericArray) {
                        val s = LinkedHashSet<String>()
                        for (i in 0 until attrFilterObj.length()) s.add(attrFilterObj.get(i).toString().lowercase())
                        s
                    } else null
                    val attrOld = opts?.get("attributeOldValue", Scopable.OR_NULL)?.toBool() == true
                    val charOld = opts?.get("characterDataOldValue", Scopable.OR_NULL)?.toBool() == true
                    val attributes = opts?.get("attributes", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool()
                        ?: (attrFilter != null || attrOld)
                    val charData = opts?.get("characterData", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toBool()
                        ?: charOld
                    val subtree = opts?.get("subtree", Scopable.OR_NULL)?.toBool() == true
                    if (!childList && !attributes && !charData) {
                        throw JSError.JavaException("TypeError", "MutationObserver options must enable childList, attributes, or characterData")
                    }
                    binding.observations.removeAll { it.target === node }
                    binding.observations.add(
                        MutationObservation(node, childList, attributes, charData, subtree, attrOld, charOld, attrFilter)
                    )
                    Undefined
                })
                inst.setHidden("disconnect", fn("disconnect") { _, _ ->
                    binding.observations.clear()
                    binding.pendingRecords.clear()
                    Undefined
                })
                inst.setHidden("takeRecords", fn("takeRecords") { _, _ ->
                    val arr = GenericArray(jsGlobal, jsGlobal.Array, binding.pendingRecords.toTypedArray<BaseObject?>())
                    binding.pendingRecords.clear()
                    arr
                })
                return inst
            }
            override fun name(): String = "MutationObserver"
        }

        roEntryCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")
            override fun name(): String = "ResizeObserverEntry"
        }
        (roEntryCtor.prototype() as? GenericObject)?.apply {
            setHidden("target", Null)
            setHidden("contentRect", Null)
            setHidden("borderBoxSize", Null)
            setHidden("contentBoxSize", Null)
            setHidden("devicePixelContentBoxSize", Null)
        }

        ioEntryCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")
            override fun name(): String = "IntersectionObserverEntry"
        }
        (ioEntryCtor.prototype() as? GenericObject)?.apply {
            setHidden("time", jsGlobal.wrap(0.0))
            setHidden("rootBounds", Null)
            setHidden("boundingClientRect", Null)
            setHidden("intersectionRect", Null)
            setHidden("isIntersecting", jsGlobal.wrap(false))
            setHidden("intersectionRatio", jsGlobal.wrap(0.0))
            setHidden("target", Null)
        }

        val roCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val cb = params.getOrNull(0) as? BaseFunction
                    ?: throw JSError.JavaException("TypeError", "ResizeObserver callback must be a function")
                val inst = GenericObject(this, jsGlobal)
                val binding = ResizeObserverBinding(inst, cb)
                resizeObservers.add(binding)
                resizeBindingsByObj[inst] = binding
                return inst
            }
            override fun name(): String = "ResizeObserver"
        }
        (roCtor.prototype() as? GenericObject)?.apply {
            setHidden("observe", fn("observe") { thiz, args ->
                val binding = resizeBindingsByObj[thiz as? GenericObject] ?: return@fn Undefined
                val el = registry.unwrapElement(args.getOrNull(0)) ?: return@fn Undefined
                if (!binding.lastSizes.containsKey(el)) {
                    binding.lastSizes[el] = -1.0 to -1.0
                    binding.pendingInitialTargets.add(el)
                }
                if (!resizeEvalScheduled) {
                    resizeEvalScheduled = true
                    scheduler.queueMicrotask {
                        resizeEvalScheduled = false
                        evaluateResizeObservers()
                    }
                }
                Undefined
            })
            setHidden("unobserve", fn("unobserve") { thiz, args ->
                val binding = resizeBindingsByObj[thiz as? GenericObject] ?: return@fn Undefined
                val el = registry.unwrapElement(args.getOrNull(0)) ?: return@fn Undefined
                binding.lastSizes.remove(el)
                binding.pendingInitialTargets.remove(el)
                Undefined
            })
            setHidden("disconnect", fn("disconnect") { thiz, _ ->
                val binding = resizeBindingsByObj[thiz as? GenericObject] ?: return@fn Undefined
                binding.lastSizes.clear()
                binding.pendingInitialTargets.clear()
                Undefined
            })
        }

        val ioCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val cb = params.getOrNull(0) as? BaseFunction
                    ?: throw JSError.JavaException("TypeError", "IntersectionObserver callback must be a function")
                val opts = params.getOrNull(1)
                val rootEl = opts?.get("root", Scopable.OR_NULL)?.let { registry.unwrapElement(it) }
                val rawMarginObj = opts?.get("rootMargin", Scopable.OR_NULL)
                val rawMarginStr = if (rawMarginObj != null && rawMarginObj !== Undefined && rawMarginObj !== Null) {
                    rawMarginObj.toString()
                } else {
                    null
                }
                val parsedMargin = parseRootMargin(rawMarginStr)
                val parsedThresholds = parseThresholds(opts?.get("threshold", Scopable.OR_NULL))
                val inst = GenericObject(this, jsGlobal)
                val binding = IntersectionObserverBinding(inst, cb, rootEl, parsedMargin, parsedThresholds)
                intersectionObservers.add(binding)
                intersectionBindingsByObj[inst] = binding

                inst.setHidden("root", if (rootEl != null) registry.wrapNode(rootEl) else Null)
                inst.setHidden("rootMargin", jsGlobal.wrap(parsedMargin.normalizedString))
                inst.setHidden(
                    "thresholds",
                    GenericArray(jsGlobal, jsGlobal.Array, parsedThresholds.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
                )
                return inst
            }
            override fun name(): String = "IntersectionObserver"
        }
        (ioCtor.prototype() as? GenericObject)?.apply {
            setHidden("observe", fn("observe") { thiz, args ->
                val binding = intersectionBindingsByObj[thiz as? GenericObject] ?: return@fn Undefined
                val el = registry.unwrapElement(args.getOrNull(0)) ?: return@fn Undefined
                if (!binding.observedTargets.containsKey(el)) {
                    binding.observedTargets[el] = false to -1
                    binding.pendingInitialTargets.add(el)
                }
                if (!intersectionEvalScheduled) {
                    intersectionEvalScheduled = true
                    scheduler.queueMicrotask {
                        intersectionEvalScheduled = false
                        evaluateIntersectionObservers()
                    }
                }
                Undefined
            })
            setHidden("unobserve", fn("unobserve") { thiz, args ->
                val binding = intersectionBindingsByObj[thiz as? GenericObject] ?: return@fn Undefined
                val el = registry.unwrapElement(args.getOrNull(0)) ?: return@fn Undefined
                binding.observedTargets.remove(el)
                binding.pendingInitialTargets.remove(el)
                Undefined
            })
            setHidden("disconnect", fn("disconnect") { thiz, _ ->
                val binding = intersectionBindingsByObj[thiz as? GenericObject] ?: return@fn Undefined
                binding.observedTargets.clear()
                binding.pendingInitialTargets.clear()
                binding.pendingEntries.clear()
                Undefined
            })
            setHidden("takeRecords", fn("takeRecords") { thiz, _ ->
                val binding = intersectionBindingsByObj[thiz as? GenericObject] ?: return@fn GenericArray(jsGlobal)
                val arr = GenericArray(jsGlobal, jsGlobal.Array, binding.pendingEntries.toTypedArray<BaseObject?>())
                binding.pendingEntries.clear()
                arr
            })
        }

        windowObj.setHidden("MutationObserver", moCtor)
        windowObj.setHidden("ResizeObserver", roCtor)
        windowObj.setHidden("ResizeObserverEntry", roEntryCtor)
        windowObj.setHidden("IntersectionObserver", ioCtor)
        windowObj.setHidden("IntersectionObserverEntry", ioEntryCtor)
        jsGlobal.setHidden("MutationObserver", moCtor)
        jsGlobal.setHidden("ResizeObserver", roCtor)
        jsGlobal.setHidden("ResizeObserverEntry", roEntryCtor)
        jsGlobal.setHidden("IntersectionObserver", ioCtor)
        jsGlobal.setHidden("IntersectionObserverEntry", ioEntryCtor)
    }

    private fun onDomMutation(record: WebDomMutationRecord) {
        if (mutationObservers.isEmpty()) return
        for (binding in mutationObservers.toList()) {
            var matchedObs: MutationObservation? = null
            for (obs in binding.observations) {
                val targetMatches = if (obs.subtree) {
                    isSelfOrDescendant(obs.target, record.target)
                } else {
                    obs.target === record.target
                }
                if (!targetMatches) continue
                val typeMatches = when (record.type) {
                    "childList" -> obs.childList
                    "attributes" -> obs.attributes && (obs.attributeFilter == null || record.attributeName?.lowercase() in obs.attributeFilter)
                    "characterData" -> obs.characterData
                    else -> false
                }
                if (typeMatches) {
                    matchedObs = obs
                    break
                }
            }
            if (matchedObs != null) {
                val jsRec = GenericObject(jsGlobal).apply {
                    set("type", jsGlobal.wrap(record.type))
                    set("target", registry.wrapNode(record.target))
                    set("addedNodes", GenericArray(jsGlobal, jsGlobal.Array, record.addedNodes.map { registry.wrapNode(it) as BaseObject? }.toTypedArray()))
                    set("removedNodes", GenericArray(jsGlobal, jsGlobal.Array, record.removedNodes.map { registry.wrapNode(it) as BaseObject? }.toTypedArray()))
                    set("previousSibling", registry.wrapNodeOrNull(record.previousSibling))
                    set("nextSibling", registry.wrapNodeOrNull(record.nextSibling))
                    set("attributeName", if (record.attributeName != null) jsGlobal.wrap(record.attributeName) else Null)
                    val oldVal = when (record.type) {
                        "attributes" -> if (matchedObs.attributeOldValue) record.oldValue else null
                        "characterData" -> if (matchedObs.characterDataOldValue) record.oldValue else null
                        else -> null
                    }
                    set("oldValue", if (oldVal != null) jsGlobal.wrap(oldVal) else Null)
                }
                binding.pendingRecords.add(jsRec)
                if (!binding.microtaskScheduled) {
                    binding.microtaskScheduled = true
                    scheduler.queueMicrotask {
                        binding.microtaskScheduled = false
                        if (binding.pendingRecords.isEmpty()) return@queueMicrotask
                        val batch = binding.pendingRecords.toTypedArray<BaseObject?>()
                        binding.pendingRecords.clear()
                        scheduler.invokeJsCallbackSafely(
                            binding.callback,
                            binding.jsObserver,
                            GenericArray(jsGlobal, jsGlobal.Array, batch),
                            binding.jsObserver
                        )
                    }
                }
            }
        }
    }

    private fun parseRootMarginToken(token: String): RootMarginValue {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return RootMarginValue(0.0, false)
        return when {
            trimmed.endsWith("%") -> {
                val num = trimmed.dropLast(1).toDoubleOrNull()
                if (num != null && num.isFinite()) RootMarginValue(num, true) else RootMarginValue(0.0, false)
            }
            trimmed.endsWith("px", ignoreCase = true) -> {
                val num = trimmed.dropLast(2).toDoubleOrNull()
                if (num != null && num.isFinite()) RootMarginValue(num, false) else RootMarginValue(0.0, false)
            }
            else -> RootMarginValue(0.0, false)
        }
    }

    private fun parseRootMargin(raw: String?): ParsedRootMargin {
        val tokens = raw?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty()
        val parsed = when (tokens.size) {
            1 -> {
                val a = parseRootMarginToken(tokens[0])
                listOf(a, a, a, a)
            }
            2 -> {
                val a = parseRootMarginToken(tokens[0])
                val b = parseRootMarginToken(tokens[1])
                listOf(a, b, a, b)
            }
            3 -> {
                val a = parseRootMarginToken(tokens[0])
                val b = parseRootMarginToken(tokens[1])
                val c = parseRootMarginToken(tokens[2])
                listOf(a, b, c, b)
            }
            4 -> tokens.map(::parseRootMarginToken)
            else -> {
                val zero = RootMarginValue(0.0, false)
                listOf(zero, zero, zero, zero)
            }
        }
        val (t, r, b, l) = parsed
        val norm = "${t.format()} ${r.format()} ${b.format()} ${l.format()}"
        return ParsedRootMargin(t, r, b, l, norm)
    }

    private fun parseThresholdElements(raw: BaseObject, len: Int): List<Double> {
        val out = ArrayList<Double>(len.coerceAtLeast(0))
        for (i in 0 until len) {
            val item: BaseObject? = if (raw is AbstractArray<*>) {
                raw.get(i) as? BaseObject
            } else {
                raw.get(i.toString(), Scopable.OR_NULL)
            }
            val n = item?.toNumber()?.toDouble()
            if (n != null && n.isFinite() && n in 0.0..1.0) {
                out.add(n)
            }
        }
        return if (out.isEmpty()) listOf(0.0) else out.sorted().distinct()
    }

    private fun parseThresholds(raw: BaseObject?): List<Double> {
        if (raw == null || raw === Undefined || raw === Null) return listOf(0.0)
        if (raw is AbstractArray<*>) {
            return parseThresholdElements(raw, raw.length())
        }
        if (raw !is JSNumber && raw !is JSBoolean && raw !is JSString) {
            val lenObj = raw.get("length", Scopable.OR_NULL)
            val len = if (lenObj != null && lenObj !== Undefined && lenObj !== Null) {
                lenObj.toNumber()?.toInt() ?: -1
            } else {
                -1
            }
            if (len >= 0) {
                return parseThresholdElements(raw, len)
            }
        }
        val single = raw.toNumber()?.toDouble()
        return if (single != null && single.isFinite() && single in 0.0..1.0) listOf(single) else listOf(0.0)
    }

    private fun isElementEffectivelyDisplayNone(el: WebDomElement): Boolean {
        var cur: WebDomElement? = el
        while (cur != null) {
            val resolved = cur.cachedResolvedElementStyle
            if (resolved?.mergedStyle?.display == CssDisplay.NONE ||
                resolved?.resolvedExtraProperties?.get("display") == "none"
            ) {
                return true
            }
            cur = cur.parentElement
        }
        return false
    }

    private fun currentObserverLayoutKey(): ObserverLayoutKey = ObserverLayoutKey(
        layoutSyncRevision = engine.layoutSyncRevision,
        viewportWidth = engine.session.viewportWidth,
        viewportHeight = engine.session.viewportHeight,
        scrollLeft = engine.session.rootNode.scrollOffsetX.toDouble(),
        scrollTop = engine.session.rootNode.scrollOffsetY.toDouble()
    )

    private fun evaluateResizeObservers() {
        if (resizeObservers.none { it.lastSizes.isNotEmpty() }) return
        engine.ensureLayoutSynced()
        val key = currentObserverLayoutKey()
        val hasPending = resizeObservers.any { it.pendingInitialTargets.isNotEmpty() }
        if (!hasPending && key == lastResizeEvalKey) return
        lastResizeEvalKey = key
        val toNotify = ArrayList<Pair<ResizeObserverBinding, ArrayList<GenericObject>>>()
        for (binding in resizeObservers.toList()) {
            if (binding.lastSizes.isEmpty()) continue
            val changed = ArrayList<GenericObject>()
            for (el in binding.lastSizes.keys.toList()) {
                val isInitial = binding.pendingInitialTargets.remove(el)
                val rect = engine.computeDomRect(el)
                val prev = binding.lastSizes[el]
                if (isInitial || prev == null || prev.first != rect.width || prev.second != rect.height) {
                    binding.lastSizes[el] = rect.width to rect.height
                    val contentRect = GenericObject(jsGlobal).apply {
                        set("x", jsGlobal.wrap(0.0))
                        set("y", jsGlobal.wrap(0.0))
                        set("top", jsGlobal.wrap(0.0))
                        set("left", jsGlobal.wrap(0.0))
                        set("width", jsGlobal.wrap(rect.width))
                        set("height", jsGlobal.wrap(rect.height))
                        set("right", jsGlobal.wrap(rect.width))
                        set("bottom", jsGlobal.wrap(rect.height))
                    }
                    val boxSize = GenericObject(jsGlobal).apply {
                        set("inlineSize", jsGlobal.wrap(rect.width))
                        set("blockSize", jsGlobal.wrap(rect.height))
                    }
                    val boxArr = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(boxSize as BaseObject?))
                    changed.add(GenericObject(roEntryCtor, jsGlobal).apply {
                        set("target", registry.wrapNode(el))
                        set("contentRect", contentRect)
                        set("contentBoxSize", boxArr)
                        set("borderBoxSize", boxArr)
                        set("devicePixelContentBoxSize", boxArr)
                    })
                }
            }
            if (changed.isNotEmpty()) {
                toNotify.add(binding to changed)
            }
        }
        for ((binding, changed) in toNotify) {
            val arr = GenericArray(jsGlobal, jsGlobal.Array, changed.toTypedArray<BaseObject?>())
            scheduler.invokeJsCallbackSafely(binding.callback, binding.jsObserver, arr, binding.jsObserver)
        }
    }

    private fun evaluateIntersectionObservers() {
        if (intersectionObservers.none { it.observedTargets.isNotEmpty() }) return
        engine.ensureLayoutSynced()
        val key = currentObserverLayoutKey()
        val hasPending = intersectionObservers.any { it.pendingInitialTargets.isNotEmpty() }
        if (!hasPending && key == lastIntersectionEvalKey) return
        lastIntersectionEvalKey = key
        val toNotify = ArrayList<Pair<IntersectionObserverBinding, ArrayList<GenericObject>>>()
        for (binding in intersectionObservers.toList()) {
            if (binding.observedTargets.isEmpty()) continue
            val rawRootRect = if (binding.rootElement != null) {
                engine.computeDomRect(binding.rootElement)
            } else {
                WebAlienDocumentEngine.DomRect(0.0, 0.0, engine.session.viewportWidth.toDouble(), engine.session.viewportHeight.toDouble())
            }
            val mt = binding.rootMargin.top.resolveAgainst(rawRootRect.height)
            val mr = binding.rootMargin.right.resolveAgainst(rawRootRect.width)
            val mb = binding.rootMargin.bottom.resolveAgainst(rawRootRect.height)
            val ml = binding.rootMargin.left.resolveAgainst(rawRootRect.width)
            val expLeft = rawRootRect.left - ml
            val expTop = rawRootRect.top - mt
            val expRight = rawRootRect.right + mr
            val expBottom = rawRootRect.bottom + mb
            val expandedRootRect = WebAlienDocumentEngine.DomRect(
                expLeft,
                expTop,
                (expRight - expLeft).coerceAtLeast(0.0),
                (expBottom - expTop).coerceAtLeast(0.0)
            )
            val entries = ArrayList<GenericObject>()
            for (el in binding.observedTargets.keys.toList()) {
                val isInitial = binding.pendingInitialTargets.remove(el)
                val rect = engine.computeDomRect(el)
                val hiddenOrDetached = !el.isConnected ||
                    isElementEffectivelyDisplayNone(el) ||
                    (binding.rootElement != null && !isSelfOrDescendant(binding.rootElement, el))
                val isIntersecting: Boolean
                val ratio: Double
                val ix1: Double
                val iy1: Double
                val iw: Double
                val ih: Double
                if (hiddenOrDetached) {
                    isIntersecting = false
                    ratio = 0.0
                    ix1 = 0.0
                    iy1 = 0.0
                    iw = 0.0
                    ih = 0.0
                } else {
                    val cx1 = maxOf(rect.left, expLeft)
                    val cy1 = maxOf(rect.top, expTop)
                    val cx2 = minOf(rect.right, expRight)
                    val cy2 = minOf(rect.bottom, expBottom)
                    val cw = (cx2 - cx1).coerceAtLeast(0.0)
                    val ch = (cy2 - cy1).coerceAtLeast(0.0)
                    val area = rect.width * rect.height
                    if (area > 0.0) {
                        isIntersecting = cw > 0.0 && ch > 0.0
                        ratio = if (!isIntersecting) 0.0 else ((cw * ch) / area).coerceIn(0.0, 1.0)
                        ix1 = if (isIntersecting) cx1 else 0.0
                        iy1 = if (isIntersecting) cy1 else 0.0
                        iw = if (isIntersecting) cw else 0.0
                        ih = if (isIntersecting) ch else 0.0
                    } else {
                        isIntersecting = rect.left <= expRight &&
                            rect.right >= expLeft &&
                            rect.top <= expBottom &&
                            rect.bottom >= expTop
                        ratio = if (!isIntersecting) {
                            0.0
                        } else if (rect.left >= expLeft && rect.right <= expRight && rect.top >= expTop && rect.bottom <= expBottom) {
                            1.0
                        } else {
                            0.0
                        }
                        ix1 = if (isIntersecting) maxOf(rect.left, expLeft).coerceAtMost(expRight) else 0.0
                        iy1 = if (isIntersecting) maxOf(rect.top, expTop).coerceAtMost(expBottom) else 0.0
                        iw = 0.0
                        ih = 0.0
                    }
                }
                val thresholdIndex = if (!isIntersecting) {
                    -1
                } else {
                    binding.thresholds.count { t -> if (t == 0.0) true else ratio >= t }
                }
                val prev = binding.observedTargets[el]
                if (isInitial || prev == null || prev.first != isIntersecting || prev.second != thresholdIndex) {
                    binding.observedTargets[el] = isIntersecting to thresholdIndex
                    entries.add(GenericObject(ioEntryCtor, jsGlobal).apply {
                        set("target", registry.wrapNode(el))
                        set("time", jsGlobal.wrap(scheduler.nowMs()))
                        set("isIntersecting", jsGlobal.wrap(isIntersecting))
                        set("intersectionRatio", jsGlobal.wrap(ratio))
                        set("boundingClientRect", rectToJs(rect))
                        set("rootBounds", rectToJs(expandedRootRect))
                        set("intersectionRect", rectToJs(WebAlienDocumentEngine.DomRect(ix1, iy1, iw, ih)))
                    })
                }
            }
            if (entries.isNotEmpty()) {
                binding.pendingEntries.clear()
                toNotify.add(binding to entries)
            }
        }
        for ((binding, entries) in toNotify) {
            val arr = GenericArray(jsGlobal, jsGlobal.Array, entries.toTypedArray<BaseObject?>())
            scheduler.invokeJsCallbackSafely(binding.callback, binding.jsObserver, arr, binding.jsObserver)
        }
    }

    private fun rectToJs(r: WebAlienDocumentEngine.DomRect): GenericObject =
        GenericObject(jsGlobal).apply {
            set("x", jsGlobal.wrap(r.x))
            set("y", jsGlobal.wrap(r.y))
            set("width", jsGlobal.wrap(r.width))
            set("height", jsGlobal.wrap(r.height))
            set("top", jsGlobal.wrap(r.top))
            set("left", jsGlobal.wrap(r.left))
            set("right", jsGlobal.wrap(r.right))
            set("bottom", jsGlobal.wrap(r.bottom))
        }

    private fun isSelfOrDescendant(ancestor: WebDomNode, target: WebDomNode): Boolean {
        var cur: WebDomNode? = target
        while (cur != null) {
            if (cur === ancestor) return true
            cur = cur.parentNode
        }
        return false
    }

    private fun installWorkerConstructor() {
        val workerCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_WORKERS, true)) {
                    throwDomException("Web Workers are disabled by WebView capabilities", "SecurityError")
                }
                val rawUrl = params.getOrNull(0)?.toString().orEmpty()
                val res = engine.resourceLoader.loadSync(rawUrl, engine.document.url)
                val workerInst = GenericObject(this, jsGlobal)
                workerInst.setHidden("onmessage", Null)
                workerInst.setHidden("onerror", Null)
                events.attachEventTargetMethods(workerInst, workerInst)

                if (!res.ok) {
                    scheduler.queueMicrotask {
                        events.dispatchSimpleEvent(workerInst, "error", bubbles = false, cancelable = false)
                    }
                    return workerInst
                }

                val subGlobal = Global(RuntimeCompiler()).apply { initStandards() }
                subGlobal.executionDeadlineCheck = jsGlobal.executionDeadlineCheck
                val subScheduler = NjsEventScheduler(isolatedMicrotasks = true).also { subSched ->
                    subSched.onError = { t -> onConsoleLog("error", "Worker error: ${t.message}") }
                }
                subGlobal.microtaskSink = { task -> subScheduler.queueMicrotask(task) }
                NjsEs6Polyfills.install(subGlobal, subScheduler)
                val workerScopeObj = GenericObject(subGlobal)
                subGlobal.setHidden("self", subGlobal)
                subGlobal.setHidden("onmessage", Null)
                var terminated = false

                subGlobal.setHidden("postMessage", object : AbstractFunction(subGlobal) {
                    override fun call(_this: BaseObject, vararg args: BaseObject): BaseObject {
                        if (terminated) return Undefined
                        val msg = args.getOrNull(0) ?: Undefined
                        val cloned = marshalBetweenGlobals(msg, jsGlobal)
                        scheduler.queueMicrotask {
                            if (terminated) return@queueMicrotask
                            events.dispatchSimpleEvent(
                                workerInst,
                                "message",
                                bubbles = false,
                                cancelable = false,
                                extraProps = { ev -> ev.set("data", cloned) }
                            )
                        }
                        return Undefined
                    }
                    override fun name(): String = "Worker_self_postMessage"
                })

                workerInst.setHidden("postMessage", fn("postMessage") { _, args ->
                    if (terminated) return@fn Undefined
                    val msg = args.getOrNull(0) ?: Undefined
                    val cloned = marshalBetweenGlobals(msg, subGlobal)
                    val handler = subGlobal.get("onmessage", Scopable.OR_NULL) as? BaseFunction
                    if (handler != null) {
                        val ev = GenericObject(subGlobal).apply { set("data", cloned) }
                        subScheduler.queueMicrotask { handler.call(subGlobal, ev) }
                        subScheduler.flushReadyTimersAndPump()
                    }
                    Undefined
                })
                workerInst.setHidden("terminate", fn("terminate") { _, _ ->
                    terminated = true
                    subScheduler.clearAll()
                    Undefined
                })
                workerScopeObj.toString()

                try {
                    val code = NjsEs6Preprocessor.preprocess(
                        res.decodeUtf8Text(),
                        deadlineCheck = jsGlobal.executionDeadlineCheck
                    )
                    val s = Scope(subGlobal)
                    val compiled = NjsCompileSync.withLock {
                        subGlobal.compiler?.compile(code, res.url, false)
                    }
                    compiled?.exec(subGlobal, s)
                    subScheduler.flushReadyTimersAndPump()
                } catch (t: Throwable) {
                    if (NjsEventScheduler.isBudgetExceeded(t)) throw t
                    onConsoleLog("error", "Worker execution failed: ${t.message}")
                    scheduler.queueMicrotask {
                        events.dispatchSimpleEvent(workerInst, "error", bubbles = false, cancelable = false)
                    }
                }
                return workerInst
            }
            override fun name(): String = "Worker"
        }
        windowObj.setHidden("Worker", workerCtor)
        jsGlobal.setHidden("Worker", workerCtor)
    }

    private fun marshalBetweenGlobals(value: BaseObject, dstGlobal: Global): BaseObject {
        return when (value) {
            Undefined -> Undefined
            Null -> Null
            is com.nexustools.njs.runtime.JSBoolean.Instance -> dstGlobal.wrap(value.value)
            is com.nexustools.njs.runtime.JSNumber.Instance -> dstGlobal.wrap(value.value)
            is com.nexustools.njs.runtime.JSString.Instance -> dstGlobal.wrap(value.string)
            is GenericArray -> GenericArray(
                dstGlobal,
                dstGlobal.Array,
                Array(value.length()) { idx -> marshalBetweenGlobals(value.get(idx), dstGlobal) }
            )
            is Uint8Array.Instance -> {
                val copy = extractByteArrayFromJs(value).copyOf()
                NjsEs6Polyfills.createUint8ArrayFromBytes(dstGlobal, copy)
            }
            is GenericObject -> GenericObject(dstGlobal).apply {
                for (k in value.keys()) set(k, marshalBetweenGlobals(value.get(k), dstGlobal))
            }
            else -> dstGlobal.wrap(value.toString())
        }
    }

    internal fun extractByteArrayFromJs(input: BaseObject): ByteArray {
        val backedBuffer = input.get("__sourceBuffer", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
            ?: input.get("buffer", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        val backedBytes = (backedBuffer?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
            ?: (backedBuffer as? ArrayBuffer.Instance)?.bytes
        if (backedBytes != null) {
            val offset = (input.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, backedBytes.size)
            val byteLen = (input.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                ?: (backedBytes.size - offset))
                .coerceIn(0, backedBytes.size - offset)
            return if (offset == 0 && byteLen == backedBytes.size) backedBytes else backedBytes.copyOfRange(offset, offset + byteLen)
        }
        val rawBytes = input.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (rawBytes?.arrayStorage != null) return rawBytes.arrayStorage!!
        if (input is ArrayBuffer.Instance) return input.bytes
        if (input is Uint8Array.Instance) {
            if (input.arrayStorage != null) return input.arrayStorage!!
            return input.asForeignBytes() ?: ByteArray(0)
        }
        if (input is Uint8ClampedArray.Instance && input.arrayStorage != null) return input.arrayStorage!!
        val len = input.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0)
            ?: input.get("size", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0)
            ?: return input.toString().encodeToByteArray()
        return ByteArray(len) { i -> input.get(i).toInt().toByte() }
    }

    private fun parseUriParts(url: String): ParsedUriParts {
        val parts = ParsedUriParts()
        var rem = url.trim()
        if (rem.isEmpty()) return parts
        val hashIdx = rem.indexOf('#')
        if (hashIdx >= 0) {
            parts.hash = rem.substring(hashIdx)
            rem = rem.substring(0, hashIdx)
        }
        val queryIdx = rem.indexOf('?')
        if (queryIdx >= 0) {
            parts.search = rem.substring(queryIdx)
            rem = rem.substring(0, queryIdx)
        }
        val colonIdx = rem.indexOf(':')
        if (colonIdx > 0) {
            parts.protocol = rem.substring(0, colonIdx + 1).lowercase()
            rem = rem.substring(colonIdx + 1)
        }
        if (rem.startsWith("//")) {
            rem = rem.substring(2)
            if (parts.protocol == "file:") {
                parts.pathname = if (rem.startsWith("/")) rem else "/$rem"
                return parts
            }
            val slashIdx = rem.indexOf('/')
            val authority = if (slashIdx >= 0) rem.substring(0, slashIdx) else rem
            parts.pathname = if (slashIdx >= 0) rem.substring(slashIdx) else "/"
            val atIdx = authority.lastIndexOf('@')
            val hostPort = if (atIdx >= 0) {
                val userInfo = authority.substring(0, atIdx)
                val upColon = userInfo.indexOf(':')
                if (upColon >= 0) {
                    parts.username = userInfo.substring(0, upColon)
                    parts.password = userInfo.substring(upColon + 1)
                } else {
                    parts.username = userInfo
                }
                authority.substring(atIdx + 1)
            } else authority
            val portColon = hostPort.lastIndexOf(':')
            if (portColon > 0 && !hostPort.endsWith(']')) {
                parts.hostname = hostPort.substring(0, portColon)
                parts.port = hostPort.substring(portColon + 1)
            } else {
                parts.hostname = hostPort
            }
        } else {
            parts.pathname = rem
        }
        return parts
    }

    private fun encodeFormComponent(raw: String): String {
        val unreserved = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~*"
        val bytes = raw.encodeToByteArray()
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val code = b.toInt() and 0xFF
            val ch = code.toChar()
            if (ch == ' ') sb.append('+')
            else if (code < 128 && ch in unreserved) sb.append(ch)
            else {
                sb.append('%')
                sb.append("0123456789ABCDEF"[code ushr 4])
                sb.append("0123456789ABCDEF"[code and 0x0F])
            }
        }
        return sb.toString()
    }

    private fun decodeFormComponent(raw: String): String {
        val bytes = ArrayList<Byte>(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '+') {
                bytes.add(' '.code.toByte())
                i++
            } else if (ch == '%' && i + 2 < raw.length) {
                val hex = raw.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
                bytes.add('%'.code.toByte())
                i++
            } else {
                for (b in ch.toString().encodeToByteArray()) bytes.add(b)
                i++
            }
        }
        return bytes.toByteArray().decodeToString()
    }

    internal fun base64Encode(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i++].toInt() and 0xFF
            val b1 = if (i < data.size) data[i++].toInt() and 0xFF else -1
            val b2 = if (i < data.size) data[i++].toInt() and 0xFF else -1
            sb.append(alphabet[b0 ushr 2])
            sb.append(alphabet[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 ushr 4 else 0)])
            sb.append(if (b1 >= 0) alphabet[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 ushr 6 else 0)] else '=')
            sb.append(if (b2 >= 0) alphabet[b2 and 0x3F] else '=')
        }
        return sb.toString()
    }

    private fun base64Decode(input: String): ByteArray? {
        val clean = buildString {
            for (c in input) if (!c.isWhitespace()) append(c)
        }
        if (clean.length % 4 != 0) return null
        val rev = IntArray(256) { -1 }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        for (i in alphabet.indices) rev[alphabet[i].code] = i
        val out = ArrayList<Byte>((clean.length / 4) * 3)
        var i = 0
        while (i < clean.length) {
            val c0 = clean[i].code
            val c1 = clean[i + 1].code
            val c2 = clean[i + 2]
            val c3 = clean[i + 3]
            if (c0 >= 256 || c1 >= 256 || rev[c0] < 0 || rev[c1] < 0) return null
            val v0 = rev[c0]
            val v1 = rev[c1]
            out.add(((v0 shl 2) or (v1 ushr 4)).toByte())
            if (c2 != '=') {
                if (c2.code >= 256 || rev[c2.code] < 0) return null
                val v2 = rev[c2.code]
                out.add((((v1 and 0x0F) shl 4) or (v2 ushr 2)).toByte())
                if (c3 != '=') {
                    if (c3.code >= 256 || rev[c3.code] < 0) return null
                    val v3 = rev[c3.code]
                    out.add((((v2 and 0x03) shl 6) or v3).toByte())
                }
            } else if (c3 != '=') {
                return null
            }
            i += 4
        }
        return out.toByteArray()
    }

    private fun installMessageChannels() {
        fun createMsgEvent(data: BaseObject, origin: String, ports: List<BaseObject> = emptyList()): GenericObject {
            val portsArr = GenericArray(jsGlobal, jsGlobal.Array, ports.map { it as BaseObject? }.toTypedArray())
            val msgCtor = jsGlobal.get("MessageEvent", Scopable.OR_NULL) as? BaseFunction
            val initDict = GenericObject(jsGlobal).apply {
                set("data", data)
                set("origin", jsGlobal.wrap(origin))
                set("lastEventId", jsGlobal.wrap(""))
            }
            val evt = (msgCtor?.construct(jsGlobal.wrap("message"), initDict) as? GenericObject)
                ?: GenericObject(jsGlobal).apply {
                    set("type", jsGlobal.wrap("message"))
                    set("data", data)
                    set("origin", jsGlobal.wrap(origin))
                    set("lastEventId", jsGlobal.wrap(""))
                }
            evt.set("ports", portsArr)
            return evt
        }

        val messagePortCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor")
            override fun name(): String = "MessagePort"
        }

        fun createPortPair(): Pair<GenericObject, GenericObject> {
            class PortState {
                var started = false
                var closed = false
                var onmessageFn: BaseObject = Null
                val queue = ArrayList<Pair<BaseObject, List<BaseObject>>>()
                lateinit var self: GenericObject
                lateinit var peer: PortState

                fun flush() {
                    if (closed || !started || queue.isEmpty()) return
                    val items = queue.toList()
                    queue.clear()
                    val origin = parseUriParts(engine.document.url).origin
                    scheduler.setTimeout(0.0) {
                        if (closed) return@setTimeout
                        for ((payload, xferPorts) in items) {
                            events.dispatchEventObject(self, createMsgEvent(payload, origin, xferPorts))
                        }
                    }
                }
            }

            fun wirePort(state: PortState): GenericObject {
                val port = GenericObject(messagePortCtor, jsGlobal)
                state.self = port
                events.attachEventTargetMethods(port, port)
                port.defineProperty(
                    "onmessage",
                    fn("get_onmessage") { _, _ -> state.onmessageFn },
                    fn("set_onmessage") { _, p ->
                        val v = p.getOrNull(0) ?: Null
                        state.onmessageFn = v
                        if (v is BaseFunction && !state.started) {
                            state.started = true
                            state.flush()
                        }
                        Undefined
                    }
                )
                port.set("onmessageerror", Null)
                port.setHidden("start", fn("start") { _, _ ->
                    if (!state.started) {
                        state.started = true
                        state.flush()
                    }
                    Undefined
                })
                port.setHidden("close", fn("close") { _, _ ->
                    state.closed = true
                    state.queue.clear()
                    Undefined
                })
                port.setHidden("postMessage", fn("postMessage") { _, p ->
                    val data = p.getOrNull(0) ?: Undefined
                    val xferArg = p.getOrNull(1)
                    val xferPorts = ArrayList<BaseObject>()
                    if (xferArg != null && xferArg !== Undefined && xferArg !== Null) {
                        val len = xferArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined }?.toInt() ?: 0
                        for (i in 0 until len) {
                            xferPorts.add(xferArg.get(i))
                        }
                    }
                    if (!state.closed && !state.peer.closed) {
                        state.peer.queue.add(data to xferPorts)
                        if (state.peer.started) {
                            state.peer.flush()
                        }
                    }
                    Undefined
                })
                return port
            }

            val s1 = PortState()
            val s2 = PortState()
            s1.peer = s2
            s2.peer = s1
            return wirePort(s1) to wirePort(s2)
        }

        val messageChannelCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val (p1, p2) = createPortPair()
                return GenericObject(this, jsGlobal).apply {
                    setHidden("port1", p1)
                    setHidden("port2", p2)
                }
            }
            override fun name(): String = "MessageChannel"
        }

        val broadcastChannelCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val name = params.getOrNull(0)?.toString().orEmpty()
                val channel = GenericObject(this, jsGlobal)
                var closed = false
                events.attachEventTargetMethods(channel, channel)
                channel.setHidden("name", jsGlobal.wrap(name))
                channel.set("onmessage", Null)
                channel.set("onmessageerror", Null)
                val group = broadcastChannelsByName.getOrPut(name) { ArrayList() }
                group.add(channel)
                channel.setHidden("postMessage", fn("postMessage") { _, p ->
                    if (closed) throwDomException("Channel is closed", "InvalidStateError")
                    val data = p.getOrNull(0) ?: Undefined
                    val origin = parseUriParts(engine.document.url).origin
                    val targets = broadcastChannelsByName[name]?.filter { it !== channel }.orEmpty()
                    if (targets.isNotEmpty()) {
                        scheduler.setTimeout(0.0) {
                            for (t in targets) {
                                events.dispatchEventObject(t, createMsgEvent(data, origin))
                            }
                        }
                    }
                    Undefined
                })
                channel.setHidden("close", fn("close") { _, _ ->
                    closed = true
                    broadcastChannelsByName[name]?.remove(channel)
                    Undefined
                })
                return channel
            }
            override fun name(): String = "BroadcastChannel"
        }

        windowObj.setHidden("MessagePort", messagePortCtor)
        jsGlobal.setHidden("MessagePort", messagePortCtor)
        windowObj.setHidden("MessageChannel", messageChannelCtor)
        jsGlobal.setHidden("MessageChannel", messageChannelCtor)
        windowObj.setHidden("BroadcastChannel", broadcastChannelCtor)
        jsGlobal.setHidden("BroadcastChannel", broadcastChannelCtor)
    }

    private fun installPerformanceObserver() {
        val supportedTypes = GenericArray(
            jsGlobal,
            jsGlobal.Array,
            listOf(
                "mark", "measure", "navigation", "resource", "paint",
                "longtask", "element", "layout-shift", "largest-contentful-paint",
                "first-input", "event"
            ).map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray()
        )
        val perfObsCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                return GenericObject(this, jsGlobal).apply {
                    setHidden("observe", fn("observe") { _, _ -> Undefined })
                    setHidden("disconnect", fn("disconnect") { _, _ -> Undefined })
                    setHidden("takeRecords", fn("takeRecords") { _, _ -> GenericArray(jsGlobal) })
                }
            }
            override fun name(): String = "PerformanceObserver"
        }
        perfObsCtor.setHidden("supportedEntryTypes", supportedTypes)
        windowObj.setHidden("PerformanceObserver", perfObsCtor)
        jsGlobal.setHidden("PerformanceObserver", perfObsCtor)
    }

    private fun installIntl() {
        fun extractLocaleList(arg: BaseObject?): List<String> {
            if (arg == null || arg === Undefined || arg === Null) return listOf("en-US")
            if (arg is GenericArray || arg is AbstractArray<*>) {
                val len = arg.get("length").toInt().coerceAtLeast(0)
                val out = (0 until len).mapNotNull { i -> arg.get(i).takeIf { it !== Undefined && it !== Null }?.toString() }
                return out.ifEmpty { listOf("en-US") }
            }
            return listOf(arg.toString().ifEmpty { "en-US" })
        }

        fun resolvePrimaryLocale(arg: BaseObject?): String = extractLocaleList(arg).firstOrNull() ?: "en-US"

        fun supportedLocalesFn(name: String): AbstractFunction = fn("supportedLocalesOf") { _, p ->
            val list = extractLocaleList(p.getOrNull(0))
            GenericArray(jsGlobal, jsGlobal.Array, list.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
        }

        fun makeFormatterCtor(
            name: String,
            buildInstance: (locale: String, options: BaseObject?, protoOwner: AbstractFunction) -> GenericObject
        ): AbstractFunction = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject =
                buildInstance(resolvePrimaryLocale(params.getOrNull(0)), params.getOrNull(1), this)
            override fun name(): String = name
        }.apply {
            setHidden("supportedLocalesOf", supportedLocalesFn(name))
        }

        val intlObj = GenericObject(jsGlobal)

        intlObj.setHidden("getCanonicalLocales", fn("getCanonicalLocales") { _, p ->
            val arg = p.getOrNull(0)
            if (arg == null || arg === Undefined) return@fn GenericArray(jsGlobal)
            val list = extractLocaleList(arg)
            GenericArray(jsGlobal, jsGlobal.Array, list.map { jsGlobal.wrap(it) as BaseObject? }.toTypedArray())
        })

        intlObj.setHidden("DateTimeFormat", makeFormatterCtor("DateTimeFormat") { locale, opts, ctor ->
            GenericObject(ctor, jsGlobal).apply {
                setHidden("format", fn("format") { _, p ->
                    val ts = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toDouble()
                    val ms = ts ?: scheduler.nowMs()
                    jsGlobal.wrap(ms.toString())
                })
                setHidden("formatToParts", fn("formatToParts") { _, p ->
                    val s = (get("format", Scopable.OR_NULL) as? BaseFunction)?.call(this, *p)?.toString().orEmpty()
                    val part = GenericObject(jsGlobal).apply {
                        set("type", jsGlobal.wrap("literal"))
                        set("value", jsGlobal.wrap(s))
                    }
                    GenericArray(jsGlobal, jsGlobal.Array, arrayOf(part as BaseObject?))
                })
                setHidden("resolvedOptions", fn("resolvedOptions") { _, _ ->
                    GenericObject(jsGlobal).apply {
                        set("locale", jsGlobal.wrap(locale))
                        set("calendar", jsGlobal.wrap("gregory"))
                        set("numberingSystem", jsGlobal.wrap("latn"))
                        set("timeZone", jsGlobal.wrap(opts?.get("timeZone", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "UTC"))
                    }
                })
            }
        })

        intlObj.setHidden("NumberFormat", makeFormatterCtor("NumberFormat") { locale, opts, ctor ->
            val style = opts?.get("style", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "decimal"
            GenericObject(ctor, jsGlobal).apply {
                setHidden("format", fn("format") { _, p ->
                    val num = p.getOrNull(0)?.toDouble() ?: 0.0
                    val text = if (num == num.toLong().toDouble()) num.toLong().toString() else num.toString()
                    jsGlobal.wrap(if (style == "percent") "${(num * 100.0).toInt()}%" else text)
                })
                setHidden("formatToParts", fn("formatToParts") { _, p ->
                    val s = (get("format", Scopable.OR_NULL) as? BaseFunction)?.call(this, *p)?.toString().orEmpty()
                    val part = GenericObject(jsGlobal).apply {
                        set("type", jsGlobal.wrap("integer"))
                        set("value", jsGlobal.wrap(s))
                    }
                    GenericArray(jsGlobal, jsGlobal.Array, arrayOf(part as BaseObject?))
                })
                setHidden("resolvedOptions", fn("resolvedOptions") { _, _ ->
                    GenericObject(jsGlobal).apply {
                        set("locale", jsGlobal.wrap(locale))
                        set("numberingSystem", jsGlobal.wrap("latn"))
                        set("style", jsGlobal.wrap(style))
                    }
                })
            }
        })

        intlObj.setHidden("Collator", makeFormatterCtor("Collator") { locale, _, ctor ->
            GenericObject(ctor, jsGlobal).apply {
                setHidden("compare", fn("compare") { _, p ->
                    val a = p.getOrNull(0)?.toString().orEmpty()
                    val b = p.getOrNull(1)?.toString().orEmpty()
                    jsGlobal.wrap(a.compareTo(b).coerceIn(-1, 1).toDouble())
                })
                setHidden("resolvedOptions", fn("resolvedOptions") { _, _ ->
                    GenericObject(jsGlobal).apply { set("locale", jsGlobal.wrap(locale)) }
                })
            }
        })

        intlObj.setHidden("PluralRules", makeFormatterCtor("PluralRules") { locale, _, ctor ->
            GenericObject(ctor, jsGlobal).apply {
                setHidden("select", fn("select") { _, p ->
                    val n = p.getOrNull(0)?.toDouble() ?: 0.0
                    jsGlobal.wrap(if (n == 1.0) "one" else "other")
                })
                setHidden("resolvedOptions", fn("resolvedOptions") { _, _ ->
                    GenericObject(jsGlobal).apply {
                        set("locale", jsGlobal.wrap(locale))
                        set("pluralCategories", GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap("one"), jsGlobal.wrap("other"))))
                    }
                })
            }
        })

        intlObj.setHidden("RelativeTimeFormat", makeFormatterCtor("RelativeTimeFormat") { locale, _, ctor ->
            GenericObject(ctor, jsGlobal).apply {
                setHidden("format", fn("format") { _, p ->
                    val v = p.getOrNull(0)?.toDouble() ?: 0.0
                    val unit = p.getOrNull(1)?.toString().orEmpty()
                    val n = if (v == v.toLong().toDouble()) kotlin.math.abs(v.toLong()).toString() else kotlin.math.abs(v).toString()
                    jsGlobal.wrap(if (v < 0) "$n $unit ago" else "in $n $unit")
                })
                setHidden("formatToParts", fn("formatToParts") { _, p ->
                    val s = (get("format", Scopable.OR_NULL) as? BaseFunction)?.call(this, *p)?.toString().orEmpty()
                    val part = GenericObject(jsGlobal).apply {
                        set("type", jsGlobal.wrap("literal"))
                        set("value", jsGlobal.wrap(s))
                    }
                    GenericArray(jsGlobal, jsGlobal.Array, arrayOf(part as BaseObject?))
                })
                setHidden("resolvedOptions", fn("resolvedOptions") { _, _ ->
                    GenericObject(jsGlobal).apply { set("locale", jsGlobal.wrap(locale)) }
                })
            }
        })

        intlObj.setHidden("ListFormat", makeFormatterCtor("ListFormat") { locale, _, ctor ->
            GenericObject(ctor, jsGlobal).apply {
                setHidden("format", fn("format") { _, p ->
                    val listArg = p.getOrNull(0)
                    val items = listArg?.let { NjsEs6Polyfills.consumeIterable(jsGlobal, it) } ?: emptyList()
                    jsGlobal.wrap(items.joinToString(", ") { it.toString() })
                })
                setHidden("formatToParts", fn("formatToParts") { _, p ->
                    val s = (get("format", Scopable.OR_NULL) as? BaseFunction)?.call(this, *p)?.toString().orEmpty()
                    val part = GenericObject(jsGlobal).apply {
                        set("type", jsGlobal.wrap("literal"))
                        set("value", jsGlobal.wrap(s))
                    }
                    GenericArray(jsGlobal, jsGlobal.Array, arrayOf(part as BaseObject?))
                })
                setHidden("resolvedOptions", fn("resolvedOptions") { _, _ ->
                    GenericObject(jsGlobal).apply { set("locale", jsGlobal.wrap(locale)) }
                })
            }
        })

        intlObj.setHidden("Segmenter", makeFormatterCtor("Segmenter") { locale, _, ctor ->
            GenericObject(ctor, jsGlobal).apply {
                setHidden("segment", fn("segment") { _, p ->
                    val input = p.getOrNull(0)?.toString().orEmpty()
                    val segs = ArrayList<BaseObject>(input.length)
                    for (idx in input.indices) {
                        val ch = input[idx].toString()
                        segs.add(GenericObject(jsGlobal).apply {
                            set("segment", jsGlobal.wrap(ch))
                            set("index", jsGlobal.wrap(idx.toDouble()))
                            set("input", jsGlobal.wrap(input))
                            set("isWordLike", jsGlobal.wrap(input[idx].isLetterOrDigit()))
                        })
                    }
                    GenericObject(jsGlobal).apply {
                        set(jsGlobal.Symbol.iteratorSymbol, fn("iterator") { _, _ ->
                            NjsEs6Polyfills.createJsIterator(jsGlobal, segs)
                        })
                    }
                })
                setHidden("resolvedOptions", fn("resolvedOptions") { _, _ ->
                    GenericObject(jsGlobal).apply { set("locale", jsGlobal.wrap(locale)) }
                })
            }
        })

        windowObj.setHidden("Intl", intlObj)
        jsGlobal.setHidden("Intl", intlObj)
    }

    private fun throwDomException(message: String, name: String): Nothing {
        val ctor = jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        val errObj = ctor?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name)) ?: jsGlobal.wrap("$name: $message")
        throw JSError.Thrown(errObj)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
