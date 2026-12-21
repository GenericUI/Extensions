@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomDocument
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomElement
import com.nexustools.genericui.ext.webview.desktop.dom.WebDomHtmlParser
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceLoader
import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.security.WebCorsPolicyEvaluator
import com.nexustools.genericui.image.ImageBuffer
import com.nexustools.genericui.image.ImageFormat
import com.nexustools.genericui.image.ImageLoader
import com.nexustools.knode.htmlparser.DomHandler
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.concurrent.atomics.AtomicInt

/**
 * Installs Web networking, data/form container types, GenericUI host<->guest bridge, console,
 * and `<iframe>` sub-document bindings onto an NJS worker runtime:
 * - `Headers`, `Blob`, `File`, `FormData`, `Request`, `Response`, `fetch(input, init?)`
 * - `XMLHttpRequest`
 * - `console` (`debug`, `info`, `log`, `warn`, `error`, `assert`)
 * - `window.postMessage` & `window.genericUi` (`registerCommunicationFunction`,
 *   `unregisterCommunicationFunction`, `callCommunicationFunction`, `postMessage`, `onMessage`, `capabilities`)
 * - `<iframe>` `srcdoc` / `src` sub-document & sub-window instantiation
 */
class NjsNetworkAndHostBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val scheduler: NjsEventScheduler,
    private val events: NjsDomEventSystem,
    private val registry: NjsDomNodeRegistry,
    private val bomBridge: NjsBomApisBridge,
    private val windowObj: GenericObject,
    private val onConsoleLog: (String, String) -> Unit,
    private val onPostMessageToHost: (String) -> Unit,
    private val onHostBridgeCall: (String, String) -> String
) {
    private companion object {
        private const val FORM_DATA_BOUNDARY = "----GenericUIFormBoundary7MA4YWxkTrZu0gW"
        private const val MAX_CONCURRENT_FETCHES_PER_HOST = 6
    }

    private class RequestInternalState(
        val url: String,
        val method: String,
        val headers: GenericObject,
        val signal: BaseObject,
        val rawBody: BaseObject,
        var activeStreamBody: BaseObject,
        val mode: String,
        val credentials: String,
        var consumed: Boolean = false
    )

    private data class CompletedAsyncFetch(
        val generation: Int,
        val resolvedTargetUrl: String,
        val method: String,
        val effectiveHeaders: LinkedHashMap<String, String>,
        val corsRequestHeaders: LinkedHashMap<String, String>,
        val reqBytes: ByteArray?,
        val reqBodyObj: BaseObject,
        val requestOrigin: String,
        val isCrossOriginHttp: Boolean,
        val reqMode: WebCorsPolicyEvaluator.RequestMode,
        val credsMode: WebCorsPolicyEvaluator.CredentialsMode,
        val startMs: Double,
        val res: WebResourceResult?,
        val errorMessage: String?,
        val isAbortedSignal: () -> Boolean,
        val logAbortAndReject: (BaseFunction, String) -> Unit,
        val resolve: BaseFunction,
        val reject: BaseFunction
    )

    private data class CompletedAsyncImageFetch(
        val generation: Int,
        val imgEl: WebDomElement,
        val rawSrc: String,
        val result: WebResourceResult,
        val predecodedBuffer: ImageBuffer? = null
    )

    private val guestBridgeFunctions = LinkedHashMap<String, BaseFunction>()
    private lateinit var genericUiObj: GenericObject
    private lateinit var readableStreamCtor: AbstractFunction
    private lateinit var headersCtor: AbstractFunction
    private lateinit var blobCtor: AbstractFunction
    private lateinit var fileCtor: AbstractFunction
    private lateinit var responseCtor: AbstractFunction
    private lateinit var requestCtor: AbstractFunction
    private lateinit var formDataCtor: AbstractFunction

    private val iframeStates = LinkedHashMap<WebDomElement, Pair<GenericObject?, GenericObject?>>()
    private val deferredIframeLoads = LinkedHashSet<WebDomElement>()
    private val requestStates = LinkedHashMap<BaseObject, RequestInternalState>()
    private var activeIframeShouldStop: (() -> Boolean)? = null
    private var netDiagCount: Int = 0
    private val fetchSupervisor = SupervisorJob()
    private val asyncFetchScope = CoroutineScope(fetchSupervisor + Dispatchers.IO)
    private val asyncFetchLock = KNodePlatformLock()
    private val inFlightAsyncFetches = AtomicInt(0)
    private var asyncFetchGeneration: Int = 0
    private val completedAsyncFetches = ArrayDeque<CompletedAsyncFetch>()
    private val completedAsyncImageFetches = ArrayDeque<CompletedAsyncImageFetch>()
    private val hostFetchSemaphores = HashMap<String, Semaphore>()
    var securityEngine: NjsCspAndSriSecurityEngine? = null
    internal var isInitialPageLoadActiveProvider: (() -> Boolean)? = null
    internal var wrapAsyncImageApply: ((() -> Unit) -> Unit)? = null

    private fun hostConcurrencyKey(url: String): String {
        val schemeIdx = url.indexOf("://")
        if (schemeIdx < 0) return "default"
        val authorityStart = schemeIdx + 3
        var authorityEnd = url.length
        for (i in authorityStart until url.length) {
            val ch = url[i]
            if (ch == '/' || ch == '?' || ch == '#') {
                authorityEnd = i
                break
            }
        }
        val scheme = url.substring(0, schemeIdx).lowercase()
        val authority = url.substring(authorityStart, authorityEnd).lowercase()
        return "$scheme://$authority"
    }
    var corsEnabled: Boolean = true
    var resourceTimingRecorder: ((url: String, initiatorType: String, startMs: Double, endMs: Double, transferSize: Long, status: Int) -> Unit)? = null
    var nowMsProvider: (() -> Double)? = null

    fun install() {
        installConsole()
        installReadableStream()
        installHeadersBlobFileFormData()
        installRequestResponseFetch()
        installXmlHttpRequest()
        installGenericUiBridgeAndPostMessage()
        installIframeBindings()
    }

    fun hasPendingAsyncFetches(): Boolean =
        inFlightAsyncFetches.load() > 0 || asyncFetchLock.withLock {
            completedAsyncFetches.isNotEmpty() || completedAsyncImageFetches.isNotEmpty()
        }

    fun scheduleAsyncImageFetch(
        imgEl: WebDomElement,
        rawSrc: String,
        resolvedUrl: String,
        baseUrl: String
    ) {
        val gen = asyncFetchGeneration
        val hostSem = asyncFetchLock.withLock {
            hostFetchSemaphores.getOrPut(hostConcurrencyKey(resolvedUrl)) {
                Semaphore(MAX_CONCURRENT_FETCHES_PER_HOST)
            }
        }
        inFlightAsyncFetches.addAndFetch(1)
        asyncFetchScope.launch {
            var res: WebResourceResult? = null
            var predecoded: ImageBuffer? = null
            try {
                hostSem.withPermit {
                    res = engine.resourceLoader.loadSync(
                        rawUrl = resolvedUrl,
                        baseUrl = baseUrl,
                        timeoutMs = WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
                    )
                }
                val fetched = res
                if (fetched != null && fetched.ok && fetched.bytes.isNotEmpty() && !fetched.mimeType.contains("svg", ignoreCase = true)) {
                    val detected = ImageFormat.detectFromHeader(fetched.bytes)
                    if (detected != ImageFormat.UNKNOWN && detected != ImageFormat.SVG) {
                        predecoded = try {
                            ImageLoader.loadFromBytes(fetched.bytes)
                        } catch (t: Throwable) {
                            if (t is CancellationException || t is Error) throw t
                            onConsoleLog("warn", "Failed to predecode async image '$resolvedUrl': ${t.message}")
                            null
                        }
                    }
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                res = WebResourceResult(
                    url = resolvedUrl,
                    status = 504,
                    statusText = t.message ?: t::class.simpleName ?: "Subresource Fetch Error",
                    mimeType = "text/plain"
                )
            } finally {
                val finalRes = res
                if (finalRes != null) {
                    var staleGeneration = false
                    asyncFetchLock.withLock {
                        if (gen == asyncFetchGeneration) {
                            completedAsyncImageFetches.addLast(
                                CompletedAsyncImageFetch(gen, imgEl, rawSrc, finalRes, predecoded)
                            )
                        } else {
                            staleGeneration = true
                        }
                    }
                    if (!staleGeneration) {
                        engine.resourceLoader.cacheSubresourceResult(resolvedUrl, finalRes)
                    }
                }
                inFlightAsyncFetches.addAndFetch(-1)
            }
        }
    }

    fun pumpAsyncFetches(onTaskStart: () -> Unit = {}): Int {
        val (ready, readyImages) = asyncFetchLock.withLock {
            val fetches = if (completedAsyncFetches.isEmpty()) emptyList()
            else completedAsyncFetches.toList().also { completedAsyncFetches.clear() }
            val images = if (completedAsyncImageFetches.isEmpty()) emptyList()
            else completedAsyncImageFetches.toList().also { completedAsyncImageFetches.clear() }
            fetches to images
        }
        if (ready.isEmpty() && readyImages.isEmpty()) return 0
        var settled = 0
        for (item in ready) {
            if (item.generation != asyncFetchGeneration) continue
            settled++
            onTaskStart()
            if (item.isAbortedSignal()) {
                item.logAbortAndReject(item.reject, "abortedPostFetch")
                continue
            }
            val res = item.res
            if (res == null || item.errorMessage != null) {
                if (netDiagCount < 64) {
                    netDiagCount++
                    onConsoleLog(
                        "warn",
                        "[NetDiag] fetch-fail method=${item.method} url=${item.resolvedTargetUrl.take(140)} err=${item.errorMessage ?: "Network request failed"}"
                    )
                }
                item.reject.call(Undefined, typeError(item.errorMessage ?: "Network request failed"))
                continue
            }
            completeFetchResponse(
                res = res,
                resolvedTargetUrl = item.resolvedTargetUrl,
                method = item.method,
                effectiveHeaders = item.effectiveHeaders,
                corsRequestHeaders = item.corsRequestHeaders,
                reqBytes = item.reqBytes,
                reqBodyObj = item.reqBodyObj,
                requestOrigin = item.requestOrigin,
                isCrossOriginHttp = item.isCrossOriginHttp,
                reqMode = item.reqMode,
                credsMode = item.credsMode,
                startMs = item.startMs,
                resolve = item.resolve,
                reject = item.reject
            )
        }
        for (imgItem in readyImages) {
            if (imgItem.generation != asyncFetchGeneration) continue
            settled++
            onTaskStart()
            val applyImage: () -> Unit = {
                engine.applyLoadedImageResponse(
                    imgItem.imgEl,
                    imgItem.rawSrc,
                    imgItem.result,
                    predecodedBuffer = imgItem.predecodedBuffer
                )
            }
            val wrapper = wrapAsyncImageApply
            if (wrapper != null) wrapper(applyImage) else applyImage()
        }
        if (settled > 0) {
            scheduler.drainMicrotasks(onTaskStart)
        }
        return settled
    }

    fun clearTransientState() {
        asyncFetchGeneration++
        fetchSupervisor.cancelChildren()
        asyncFetchLock.withLock {
            completedAsyncFetches.clear()
            completedAsyncImageFetches.clear()
        }
        guestBridgeFunctions.clear()
        iframeStates.clear()
        deferredIframeLoads.clear()
        requestStates.clear()
        netDiagCount = 0
    }

    fun dispose() {
        clearTransientState()
    }

    fun invokeGuestCommunicationFunction(name: String, payloadJson: String): Pair<Boolean, String> {
        val fn = guestBridgeFunctions[name] ?: return false to ""
        val result = fn.call(genericUiObj, jsGlobal.wrap(payloadJson))
        return true to (if (result === Undefined || result === Null) "" else result.toString())
    }

    fun deliverHostMessageToGuest(message: String) {
        val handler = genericUiObj.get("onMessage", Scopable.OR_NULL) as? BaseFunction
        handler?.call(genericUiObj, jsGlobal.wrap(message))
        events.dispatchSimpleEvent(
            windowObj,
            "message",
            bubbles = false,
            cancelable = false,
            extraProps = { ev ->
                ev.set("data", jsGlobal.wrap(message))
                ev.set("origin", jsGlobal.wrap("genericui://host"))
                ev.set("source", windowObj)
            }
        )
    }

    fun loadOutstandingIframes(
        deferHiddenIframes: Boolean = false,
        shouldStop: () -> Boolean = { false }
    ) {
        val prevShouldStop = activeIframeShouldStop
        activeIframeShouldStop = shouldStop
        try {
            fun visit(el: WebDomElement) {
                if (shouldStop()) return
                if (el.lowerTagName == "iframe" && !iframeStates.containsKey(el)) {
                    if (deferHiddenIframes && isHiddenOrZeroAreaIframe(el) && isInitialPageLoadActiveProvider?.invoke() != false) {
                        deferredIframeLoads.add(el)
                    } else {
                        deferredIframeLoads.remove(el)
                        val jsObj = registry.wrapNode(el)
                        if (!iframeStates.containsKey(el)) {
                            reloadIframeElement(el, jsObj, shouldStop)
                        }
                    }
                }
                for (c in el.children.toList()) {
                    if (shouldStop()) return
                    visit(c)
                }
            }
            engine.document.documentElement?.let { visit(it) }
        } finally {
            activeIframeShouldStop = prevShouldStop
        }
    }

    fun flushDeferredIframes(shouldStop: () -> Boolean = { false }) {
        if (deferredIframeLoads.isEmpty()) return
        val pending = deferredIframeLoads.toList()
        deferredIframeLoads.clear()
        val prevShouldStop = activeIframeShouldStop
        val flushStopCheck: () -> Boolean = {
            shouldStop() ||
                (prevShouldStop?.invoke() == true) ||
                (jsGlobal.executionDeadlineCheck?.invoke() == true)
        }
        activeIframeShouldStop = flushStopCheck
        try {
            for ((idx, el) in pending.withIndex()) {
                if (flushStopCheck()) {
                    for (restIdx in idx until pending.size) {
                        deferredIframeLoads.add(pending[restIdx])
                    }
                    break
                }
                if (!el.isConnected || el.ownerDocument !== engine.document || iframeStates.containsKey(el)) {
                    continue
                }
                val jsObj = registry.wrapNode(el)
                if (!iframeStates.containsKey(el)) {
                    reloadIframeElement(el, jsObj, flushStopCheck)
                }
            }
        } finally {
            activeIframeShouldStop = prevShouldStop
        }
    }

    private fun isHiddenOrZeroAreaIframe(el: WebDomElement): Boolean {
        if (el.hasAttribute("hidden")) return true
        val widthAttr = el.getAttribute("width")?.trim()
        if (widthAttr == "0" || widthAttr.equals("0px", ignoreCase = true)) return true
        val heightAttr = el.getAttribute("height")?.trim()
        if (heightAttr == "0" || heightAttr.equals("0px", ignoreCase = true)) return true
        if (el.inlineStyleMap["display"]?.trim()?.equals("none", ignoreCase = true) == true) return true
        if (el.inlineStyleMap["visibility"]?.trim()?.equals("hidden", ignoreCase = true) == true) return true
        val resolved = el.cachedResolvedElementStyle
        if (resolved != null) {
            if (resolved.mergedStyle.display == CssDisplay.NONE) return true
            if (resolved.resolvedExtraProperties["display"]?.trim()?.equals("none", ignoreCase = true) == true) return true
            if (resolved.mergedStyle.visibility == CssVisibility.HIDDEN) return true
        }
        return false
    }

    private fun installConsole() {
        val consoleObj = GenericObject(jsGlobal)
        fun emit(level: String, args: Array<out BaseObject>): BaseObject {
            val formatted = args.joinToString(" ") { formatConsoleArg(it) }
            onConsoleLog(level, formatted)
            return Undefined
        }
        for (lvl in listOf("debug", "info", "log", "warn", "error")) {
            consoleObj.setHidden(lvl, fn(lvl) { _, params -> emit(lvl, params) })
        }
        consoleObj.setHidden("assert", fn("assert") { _, params ->
            val ok = params.getOrNull(0)?.toBool() == true
            if (!ok) {
                val rest = if (params.size > 1) params.copyOfRange(1, params.size) else arrayOf(jsGlobal.wrap("Assertion failed"))
                emit("error", rest)
            }
            Undefined
        })
        windowObj.setHidden("console", consoleObj)
        jsGlobal.setHidden("console", consoleObj)
    }

    private fun formatConsoleArg(v: BaseObject): String {
        if (v === Undefined) return "undefined"
        if (v === Null) return "null"
        if (v is com.nexustools.njs.runtime.JSString.Instance) return v.string
        if (v is com.nexustools.njs.runtime.JSNumber.Instance || v is com.nexustools.njs.runtime.JSBoolean.Instance) {
            return v.toString()
        }
        if (v is GenericObject) {
            val jsonObj = jsGlobal.get("JSON", Scopable.OR_NULL)
            val stringify = jsonObj?.get("stringify", Scopable.OR_NULL) as? BaseFunction
            if (stringify != null) {
                return try {
                    stringify.call(jsonObj, v).toString()
                } catch (t: Throwable) {
                    "{\"error\":\"stringify_failed\",\"fallback\":\"${v}\"}"
                }
            }
        }
        return v.toString()
    }

    private fun typeError(msg: String): JSError.Instance = JSError.Instance(
        jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
        "TypeError", msg, msg
    )

    private fun installReadableStream() {
        fun createDeferred(): Triple<BaseObject, BaseFunction, BaseFunction> {
            lateinit var resFn: BaseFunction
            lateinit var rejFn: BaseFunction
            val p = jsGlobal.Promise.construct(fn("deferredExec") { _, args ->
                resFn = args[0] as BaseFunction
                rejFn = args[1] as BaseFunction
                Undefined
            })
            return Triple(p, resFn, rejFn)
        }

        readableStreamCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val inst = GenericObject(this, jsGlobal)
                inst.setHidden("__isReadableStream", jsGlobal.wrap(true))
                val source = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val strategy = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val hwm = strategy?.get("highWaterMark", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toDouble()?.takeIf { !it.isNaN() } ?: 1.0

                val queue = ArrayDeque<BaseObject>()
                val pendingReads = ArrayDeque<Pair<BaseFunction, BaseFunction>>()
                var closed = false
                var errored = false
                var storedError: BaseObject? = null
                var locked = false
                var closedSettled = false
                val (closedPromise, resolveClosed, rejectClosed) = createDeferred()

                fun settleClosed(err: BaseObject?) {
                    if (closedSettled) return
                    closedSettled = true
                    if (err != null) rejectClosed.call(Undefined, err)
                    else resolveClosed.call(Undefined, Undefined)
                }

                fun readResult(value: BaseObject, done: Boolean): GenericObject = GenericObject(jsGlobal).apply {
                    set("value", value)
                    set("done", jsGlobal.wrap(done))
                }

                val controller = GenericObject(jsGlobal)
                fun doError(err: BaseObject?) {
                    if (errored) return
                    errored = true
                    storedError = err ?: Undefined
                    queue.clear()
                    while (pendingReads.isNotEmpty()) {
                        val (_, rej) = pendingReads.removeFirst()
                        rej.call(Undefined, storedError!!)
                    }
                    settleClosed(storedError)
                }

                fun doClose() {
                    if (closed || errored) return
                    closed = true
                    while (pendingReads.isNotEmpty()) {
                        val (res, _) = pendingReads.removeFirst()
                        res.call(Undefined, readResult(Undefined, true))
                    }
                    settleClosed(null)
                }

                fun doEnqueue(chunk: BaseObject) {
                    if (closed || errored) {
                        throw JSError.Thrown(typeError("Cannot enqueue into a closed or errored ReadableStream"))
                    }
                    if (pendingReads.isNotEmpty()) {
                        val (res, _) = pendingReads.removeFirst()
                        res.call(Undefined, readResult(chunk, false))
                    } else {
                        queue.addLast(chunk)
                    }
                }

                controller.defineProperty(
                    "desiredSize",
                    fn("get_desiredSize") { _, _ ->
                        when {
                            errored -> Null
                            closed -> jsGlobal.wrap(0.0)
                            else -> jsGlobal.wrap(hwm - queue.size.toDouble())
                        }
                    },
                    jsGlobal.NOOP
                )
                controller.setHidden("enqueue", fn("enqueue") { _, a ->
                    doEnqueue(a.getOrNull(0) ?: Undefined)
                    Undefined
                })
                controller.setHidden("close", fn("close") { _, _ ->
                    doClose()
                    Undefined
                })
                controller.setHidden("error", fn("error") { _, a ->
                    doError(a.getOrNull(0))
                    Undefined
                })

                val startFn = source?.get("start", Scopable.OR_NULL) as? BaseFunction
                val pullFn = source?.get("pull", Scopable.OR_NULL) as? BaseFunction
                val cancelFn = source?.get("cancel", Scopable.OR_NULL) as? BaseFunction

                if (startFn != null && source != null) {
                    try {
                        val startRes = startFn.call(source, controller)
                        val thenFn = startRes.get("then", Scopable.OR_NULL) as? BaseFunction
                        if (thenFn != null) {
                            thenFn.call(startRes, jsGlobal.NOOP, fn("onStartErr") { _, a ->
                                doError(a.getOrNull(0))
                                Undefined
                            })
                        }
                    } catch (t: Throwable) {
                        val errObj = (t as? JSError.Thrown)?.what ?: typeError(t.message ?: "ReadableStream start error")
                        doError(errObj)
                    }
                }

                fun cancelStream(reason: BaseObject?): BaseObject {
                    if (errored) return rejectedPromise(storedError ?: Undefined)
                    closed = true
                    queue.clear()
                    while (pendingReads.isNotEmpty()) {
                        val (res, _) = pendingReads.removeFirst()
                        res.call(Undefined, readResult(Undefined, true))
                    }
                    settleClosed(null)
                    if (cancelFn != null && source != null) {
                        return try {
                            val r = cancelFn.call(source, reason ?: Undefined)
                            val thenFn = r.get("then", Scopable.OR_NULL) as? BaseFunction
                            if (thenFn != null) r else resolvedPromise(Undefined)
                        } catch (t: Throwable) {
                            val errObj = (t as? JSError.Thrown)?.what ?: typeError(t.message ?: "ReadableStream cancel error")
                            rejectedPromise(errObj)
                        }
                    }
                    return resolvedPromise(Undefined)
                }

                inst.defineProperty("locked", fn("get_locked") { _, _ -> jsGlobal.wrap(locked) }, jsGlobal.NOOP)
                inst.setHidden("cancel", fn("cancel") { _, a ->
                    if (locked) return@fn rejectedPromise(typeError("Cannot cancel a locked ReadableStream"))
                    cancelStream(a.getOrNull(0))
                })

                val ctorRef = this
                inst.setHidden("getReader", fn("getReader") { _, _ ->
                    if (locked) throw JSError.Thrown(typeError("ReadableStream is locked"))
                    locked = true
                    var readerActive = true
                    val reader = GenericObject(jsGlobal)
                    reader.setHidden("closed", closedPromise)
                    reader.setHidden("releaseLock", fn("releaseLock") { _, _ ->
                        readerActive = false
                        locked = false
                        Undefined
                    })
                    reader.setHidden("cancel", fn("cancel") { _, a ->
                        if (!readerActive) return@fn rejectedPromise(typeError("Reader has been released"))
                        readerActive = false
                        locked = false
                        cancelStream(a.getOrNull(0))
                    })
                    reader.setHidden("read", fn("read") { _, _ ->
                        if (!readerActive) return@fn rejectedPromise(typeError("Reader has been released"))
                        when {
                            queue.isNotEmpty() -> resolvedPromise(readResult(queue.removeFirst(), false))
                            errored -> rejectedPromise(storedError ?: Undefined)
                            closed -> resolvedPromise(readResult(Undefined, true))
                            else -> {
                                val (readPromise, res, rej) = createDeferred()
                                pendingReads.addLast(res to rej)
                                if (pullFn != null && source != null) {
                                    try {
                                        val pullRes = pullFn.call(source, controller)
                                        val thenFn = pullRes.get("then", Scopable.OR_NULL) as? BaseFunction
                                        if (thenFn != null) {
                                            thenFn.call(pullRes, jsGlobal.NOOP, fn("onPullErr") { _, a ->
                                                doError(a.getOrNull(0))
                                                Undefined
                                            })
                                        }
                                    } catch (t: Throwable) {
                                        val errObj = (t as? JSError.Thrown)?.what ?: typeError(t.message ?: "ReadableStream pull error")
                                        doError(errObj)
                                    }
                                }
                                readPromise
                            }
                        }
                    })
                    reader
                })

                fun observeClosedQuietly() {
                    // Internal readers acquired by tee()/pipeTo() must not emit spurious unhandled rejections on source closedPromise.
                    (closedPromise.get("then", Scopable.OR_NULL) as? BaseFunction)
                        ?.call(closedPromise, jsGlobal.NOOP, jsGlobal.NOOP)
                }

                inst.setHidden("tee", fn("tee") { _, _ ->
                    val getReaderFn = inst.get("getReader") as BaseFunction
                    val reader = getReaderFn.call(inst)
                    observeClosedQuietly()
                    val readFn = reader.get("read") as BaseFunction
                    var reading = false
                    var canceled1 = false
                    var canceled2 = false
                    var ctrl1: GenericObject? = null
                    var ctrl2: GenericObject? = null
                    var branch1Obj: GenericObject? = null
                    var branch2Obj: GenericObject? = null
                    val pullStep = fn("teePull") { _, _ ->
                        if (reading) return@fn Undefined
                        reading = true
                        val p = readFn.call(reader)
                        val thenFn = p.get("then", Scopable.OR_NULL) as? BaseFunction
                        thenFn?.call(p, fn("onChunk") { _, a ->
                            reading = false
                            val chunkRes = a.getOrNull(0)
                            val done = chunkRes?.get("done", Scopable.OR_NULL)?.toBool() == true
                            if (done) {
                                if (!canceled1) (ctrl1?.get("close", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl1!!)
                                if (!canceled2) (ctrl2?.get("close", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl2!!)
                            } else {
                                val valObj = chunkRes?.get("value", Scopable.OR_NULL) ?: Undefined
                                if (!canceled1) (ctrl1?.get("enqueue", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl1!!, valObj)
                                if (!canceled2) (ctrl2?.get("enqueue", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl2!!, valObj)
                            }
                            Undefined
                        }, fn("onErr") { _, a ->
                            reading = false
                            val err = a.getOrNull(0) ?: Undefined
                            if (!canceled1) (ctrl1?.get("error", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl1!!, err)
                            if (!canceled2) (ctrl2?.get("error", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl2!!, err)
                            Undefined
                        })
                        Undefined
                    }
                    branch1Obj = ctorRef.construct(GenericObject(jsGlobal).apply {
                        set("start", fn("start1") { _, a -> ctrl1 = a.getOrNull(0) as? GenericObject; Undefined })
                        set("pull", pullStep)
                        set("cancel", fn("cancel1") { _, _ -> canceled1 = true; resolvedPromise(Undefined) })
                    }) as GenericObject
                    branch2Obj = ctorRef.construct(GenericObject(jsGlobal).apply {
                        set("start", fn("start2") { _, a -> ctrl2 = a.getOrNull(0) as? GenericObject; Undefined })
                        set("pull", pullStep)
                        set("cancel", fn("cancel2") { _, _ -> canceled2 = true; resolvedPromise(Undefined) })
                    }) as GenericObject
                    GenericArray(jsGlobal, jsGlobal.Array, arrayOf(branch1Obj, branch2Obj))
                })

                inst.setHidden("pipeTo", fn("pipeTo") { _, a ->
                    val dest = a.getOrNull(0) ?: return@fn rejectedPromise(typeError("pipeTo requires a WritableStream"))
                    val getReaderFn = inst.get("getReader", Scopable.OR_NULL) as? BaseFunction
                        ?: return@fn rejectedPromise(typeError("Missing getReader"))
                    val getWriterFn = dest.get("getWriter", Scopable.OR_NULL) as? BaseFunction
                        ?: return@fn rejectedPromise(typeError("Destination has no getWriter"))
                    val reader = getReaderFn.call(inst)
                    observeClosedQuietly()
                    val writer = getWriterFn.call(dest)
                    val readFn = reader.get("read") as BaseFunction
                    val writeFn = writer.get("write", Scopable.OR_NULL) as? BaseFunction
                    val closeWriterFn = writer.get("close", Scopable.OR_NULL) as? BaseFunction
                    val releaseLockFn = reader.get("releaseLock", Scopable.OR_NULL) as? BaseFunction
                    val releaseWriterFn = writer.get("releaseLock", Scopable.OR_NULL) as? BaseFunction
                    val (pipePromise, resolvePipe, rejectPipe) = createDeferred()

                    fun pumpNext() {
                        try {
                            val p = readFn.call(reader)
                            val thenFn = p.get("then", Scopable.OR_NULL) as? BaseFunction
                            thenFn?.call(p, fn("onPipeChunk") { _, resArgs ->
                                val item = resArgs.getOrNull(0)
                                val done = item?.get("done", Scopable.OR_NULL)?.toBool() == true
                                if (done) {
                                    closeWriterFn?.call(writer)
                                    releaseLockFn?.call(reader)
                                    releaseWriterFn?.call(writer)
                                    resolvePipe.call(Undefined, Undefined)
                                } else {
                                    val chunkVal = item?.get("value", Scopable.OR_NULL) ?: Undefined
                                    writeFn?.call(writer, chunkVal)
                                    pumpNext()
                                }
                                Undefined
                            }, fn("onPipeErr") { _, errArgs ->
                                releaseLockFn?.call(reader)
                                releaseWriterFn?.call(writer)
                                rejectPipe.call(Undefined, errArgs.getOrNull(0) ?: Undefined)
                                Undefined
                            })
                        } catch (t: Throwable) {
                            releaseLockFn?.call(reader)
                            releaseWriterFn?.call(writer)
                            rejectPipe.call(Undefined, (t as? JSError.Thrown)?.what ?: typeError(t.message ?: "pipeTo failed"))
                        }
                    }
                    pumpNext()
                    pipePromise
                })

                inst.setHidden("pipeThrough", fn("pipeThrough") { _, a ->
                    val transform = a.getOrNull(0) ?: throw JSError.Thrown(typeError("pipeThrough requires a transform object"))
                    val writable = transform.get("writable", Scopable.OR_NULL)
                    val readable = transform.get("readable", Scopable.OR_NULL)
                    if (writable != null && writable !== Undefined && writable !== Null) {
                        val pipeToFn = inst.get("pipeTo") as BaseFunction
                        pipeToFn.call(inst, writable)
                    }
                    readable ?: inst
                })

                return inst
            }
            override fun name(): String = "ReadableStream"
        }

        windowObj.setHidden("ReadableStream", readableStreamCtor)
        jsGlobal.setHidden("ReadableStream", readableStreamCtor)
    }

    private fun installHeadersBlobFileFormData() {
        headersCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                return createHeadersObject(params.getOrNull(0))
            }
            override fun name(): String = "Headers"
        }

        blobCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val bytes = collectBlobBytes(params.getOrNull(0))
                val mime = params.getOrNull(1)?.get("type", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase().orEmpty()
                return createBlobObject(this, bytes, mime)
            }
            override fun name(): String = "Blob"
        }

        fileCtor = object : AbstractFunction(jsGlobal) {
            init {
                (prototype() as? GenericObject)?.setPrototypeOf(blobCtor.prototype())
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val bytes = collectBlobBytes(params.getOrNull(0))
                val fileName = params.getOrNull(1)?.toString().orEmpty()
                val opts = params.getOrNull(2)
                val mime = opts?.get("type", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase().orEmpty()
                val lastMod = opts?.get("lastModified", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
                return createBlobObject(this, bytes, mime).apply {
                    setHidden("name", jsGlobal.wrap(fileName))
                    setHidden("lastModified", jsGlobal.wrap(lastMod))
                }
            }
            override fun name(): String = "File"
        }

        formDataCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val entries = ArrayList<Pair<String, BaseObject>>()
                val formArg = params.getOrNull(0)?.let { registry.unwrapElement(it) }
                if (formArg != null) {
                    collectFormControls(formArg, entries)
                }

                val inst = GenericObject(this, jsGlobal)
                inst.setHidden("__isFormData", jsGlobal.wrap(true))
                inst.setHidden("append", fn("append") { _, a ->
                    val k = a.getOrNull(0)?.toString().orEmpty()
                    val v = a.getOrNull(1) ?: Undefined
                    entries.add(k to v)
                    Undefined
                })
                inst.setHidden("set", fn("set") { _, a ->
                    val k = a.getOrNull(0)?.toString().orEmpty()
                    val v = a.getOrNull(1) ?: Undefined
                    val idx = entries.indexOfFirst { it.first == k }
                    entries.removeAll { it.first == k }
                    if (idx >= 0) entries.add(idx.coerceAtMost(entries.size), k to v)
                    else entries.add(k to v)
                    Undefined
                })
                inst.setHidden("get", fn("get") { _, a ->
                    val k = a.getOrNull(0)?.toString().orEmpty()
                    entries.firstOrNull { it.first == k }?.second ?: Null
                })
                inst.setHidden("getAll", fn("getAll") { _, a ->
                    val k = a.getOrNull(0)?.toString().orEmpty()
                    val arr = entries.filter { it.first == k }.map { it.second as BaseObject? }.toTypedArray()
                    GenericArray(jsGlobal, jsGlobal.Array, arr)
                })
                inst.setHidden("has", fn("has") { _, a ->
                    val k = a.getOrNull(0)?.toString().orEmpty()
                    jsGlobal.wrap(entries.any { it.first == k })
                })
                inst.setHidden("delete", fn("delete") { _, a ->
                    val k = a.getOrNull(0)?.toString().orEmpty()
                    entries.removeAll { it.first == k }
                    Undefined
                })
                inst.setHidden("forEach", fn("forEach") { _, a ->
                    val cb = a.getOrNull(0) as? BaseFunction ?: return@fn Undefined
                    val thisArg = a.getOrNull(1) ?: Undefined
                    for ((k, v) in entries.toList()) {
                        cb.call(thisArg, v, jsGlobal.wrap(k), inst)
                    }
                    Undefined
                })
                inst.setHidden("keys", fn("keys") { _, _ ->
                    NjsEs6Polyfills.createJsIterator(jsGlobal, entries.map { jsGlobal.wrap(it.first) })
                })
                inst.setHidden("values", fn("values") { _, _ ->
                    NjsEs6Polyfills.createJsIterator(jsGlobal, entries.map { it.second })
                })
                val entriesFn = fn("entries") { _, _ ->
                    NjsEs6Polyfills.createJsIterator(jsGlobal, entries.map {
                        GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(it.first), it.second))
                    })
                }
                inst.setHidden("entries", entriesFn)
                inst.set(jsGlobal.Symbol.iteratorSymbol, entriesFn)
                return inst
            }
            override fun name(): String = "FormData"
        }

        val fileReaderCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                lateinit var reader: GenericObject
                reader = GenericObject(this, jsGlobal)
                events.attachEventTargetMethods(reader, reader)
                reader.setHidden("EMPTY", jsGlobal.wrap(0.0))
                reader.setHidden("LOADING", jsGlobal.wrap(1.0))
                reader.setHidden("DONE", jsGlobal.wrap(2.0))
                reader.set("readyState", jsGlobal.wrap(0.0))
                reader.set("result", Null)
                reader.set("error", Null)
                reader.set("onloadstart", Null)
                reader.set("onprogress", Null)
                reader.set("onload", Null)
                reader.set("onloadend", Null)
                reader.set("onerror", Null)
                reader.set("onabort", Null)
                var aborted = false

                fun startAsyncRead(blobArg: BaseObject?, produce: (ByteArray, String) -> BaseObject) {
                    aborted = false
                    val bytes = bomBridge.extractByteArrayFromJs(blobArg ?: Undefined)
                    val mime = blobArg?.get("type", Scopable.OR_NULL)
                        ?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                    reader.set("readyState", jsGlobal.wrap(1.0))
                    scheduler.setTimeout(0.0) {
                        if (aborted) return@setTimeout
                        val outVal = produce(bytes, mime)
                        reader.set("result", outVal)
                        reader.set("readyState", jsGlobal.wrap(2.0))
                        events.dispatchSimpleEvent(reader, "load", bubbles = false, cancelable = false)
                        events.dispatchSimpleEvent(reader, "loadend", bubbles = false, cancelable = false)
                    }
                }

                reader.setHidden("readAsText", fn("readAsText") { _, a ->
                    startAsyncRead(a.getOrNull(0)) { bytes, _ -> jsGlobal.wrap(bytes.decodeToString()) }
                    Undefined
                })
                reader.setHidden("readAsDataURL", fn("readAsDataURL") { _, a ->
                    startAsyncRead(a.getOrNull(0)) { bytes, mime ->
                        val effectiveMime = mime.ifEmpty { "application/octet-stream" }
                        jsGlobal.wrap("data:$effectiveMime;base64,${bomBridge.base64Encode(bytes)}")
                    }
                    Undefined
                })
                reader.setHidden("readAsArrayBuffer", fn("readAsArrayBuffer") { _, a ->
                    startAsyncRead(a.getOrNull(0)) { bytes, _ -> createArrayBufferFromBytes(bytes) }
                    Undefined
                })
                reader.setHidden("abort", fn("abort") { _, _ ->
                    aborted = true
                    reader.set("readyState", jsGlobal.wrap(2.0))
                    events.dispatchSimpleEvent(reader, "abort", bubbles = false, cancelable = false)
                    events.dispatchSimpleEvent(reader, "loadend", bubbles = false, cancelable = false)
                    Undefined
                })
                return reader
            }
            override fun name(): String = "FileReader"
        }.apply {
            setHidden("EMPTY", jsGlobal.wrap(0.0))
            setHidden("LOADING", jsGlobal.wrap(1.0))
            setHidden("DONE", jsGlobal.wrap(2.0))
        }

        windowObj.setHidden("Headers", headersCtor)
        windowObj.setHidden("Blob", blobCtor)
        windowObj.setHidden("File", fileCtor)
        windowObj.setHidden("FormData", formDataCtor)
        windowObj.setHidden("FileReader", fileReaderCtor)
        jsGlobal.setHidden("Headers", headersCtor)
        jsGlobal.setHidden("Blob", blobCtor)
        jsGlobal.setHidden("File", fileCtor)
        jsGlobal.setHidden("FormData", formDataCtor)
        jsGlobal.setHidden("FileReader", fileReaderCtor)
    }

    private fun collectFormControls(root: WebDomElement, out: MutableList<Pair<String, BaseObject>>) {
        fun visit(el: WebDomElement) {
            val tag = el.lowerTagName
            if (!el.hasAttribute("disabled")) {
                val name = el.getAttribute("name")?.trim().orEmpty()
                if (name.isNotEmpty()) {
                    when (tag) {
                        "input" -> {
                            val t = (el.getAttribute("type") ?: "text").trim().lowercase()
                            when (t) {
                                "checkbox", "radio" -> {
                                    if (el.checked) {
                                        val valStr = el.getAttribute("value") ?: "on"
                                        out.add(name to jsGlobal.wrap(valStr))
                                    }
                                }
                                "submit", "button", "reset", "image", "file" -> Unit
                                else -> out.add(name to jsGlobal.wrap(el.value))
                            }
                        }
                        "textarea" -> out.add(name to jsGlobal.wrap(el.value))
                        "select" -> {
                            val opts = el.collectOptions()
                            if (el.hasAttribute("multiple")) {
                                for (opt in opts) {
                                    if (opt.checked && !opt.hasAttribute("disabled")) {
                                        out.add(name to jsGlobal.wrap(opt.value))
                                    }
                                }
                            } else {
                                val sel = opts.firstOrNull { it.checked } ?: opts.firstOrNull()
                                if (sel != null) {
                                    out.add(name to jsGlobal.wrap(sel.value))
                                }
                            }
                        }
                    }
                }
            }
            for (c in el.children) visit(c)
        }
        visit(root)
    }

    private fun findSymbolIteratorMethod(obj: BaseObject): BaseFunction? {
        val iterSym = jsGlobal.Symbol.iteratorSymbol
        var cur: BaseObject? = obj
        var hops = 0
        while (cur != null && cur !== Null && cur !== Undefined && hops < 64) {
            val found = cur.get(iterSym)
            if (found != null && found !== Undefined && found !== Null) {
                return found as? BaseFunction
            }
            val next = cur.prototypeOf()
            if (next === cur) break
            cur = next
            hops++
        }
        return null
    }

    private fun createHeadersObject(initArg: BaseObject?): GenericObject {
        val map = LinkedHashMap<String, String>()
        if (initArg != null && initArg !== Undefined && initArg !== Null) {
            val rawMap = initArg.get("__headerMap", Scopable.OR_NULL)
            if (rawMap != null && rawMap !== Undefined && rawMap is GenericObject) {
                for (k in rawMap.keys()) {
                    map[k.lowercase()] = rawMap.get(k).toString()
                }
            } else if (initArg is GenericArray) {
                for (i in 0 until initArg.length()) {
                    val pair = initArg.get(i)
                    val k = pair.get(0).toString().lowercase()
                    val v = pair.get(1).toString()
                    map[k] = map[k]?.let { "$it, $v" } ?: v
                }
            } else if (initArg !is JSString.Instance) {
                val iterFn = findSymbolIteratorMethod(initArg)
                if (iterFn != null) {
                    val iterator = iterFn.call(initArg)
                    val nextFn = iterator.get("next", Scopable.OR_NULL) as? BaseFunction
                    if (nextFn != null) {
                        var guard = 0
                        while (guard++ < 1_000_000) {
                            jsGlobal.checkExecutionBudget()
                            val step = nextFn.call(iterator)
                            if (step.get("done", Scopable.OR_NULL)?.toBool() == true) break
                            val pair = step.get("value", Scopable.OR_NULL) ?: Undefined
                            if (pair === Undefined || pair === Null || pair is JSString.Instance) {
                                throw JSError.Thrown(typeError("Headers constructor: expected [name, value] entry"))
                            }
                            val pairLen = pair.get("length", Scopable.OR_NULL)
                            val key: String
                            val value: String
                            if (pairLen != null && pairLen !== Undefined && pairLen !== Null) {
                                if (pairLen.toInt() != 2) {
                                    throw JSError.Thrown(typeError("Headers constructor: each entry must have length 2"))
                                }
                                key = pair.get(0).toString().lowercase()
                                value = pair.get(1).toString()
                            } else {
                                val subItems = NjsEs6Polyfills.consumeIterable(jsGlobal, pair)
                                if (subItems == null || subItems.size != 2) {
                                    throw JSError.Thrown(typeError("Headers constructor: each entry must have length 2"))
                                }
                                key = subItems[0].toString().lowercase()
                                value = subItems[1].toString()
                            }
                            map[key] = map[key]?.let { "$it, $value" } ?: value
                        }
                    }
                } else if (initArg is GenericObject) {
                    for (k in initArg.keys()) {
                        map[k.lowercase()] = initArg.get(k).toString()
                    }
                }
            }
        }
        val inst = GenericObject(headersCtor, jsGlobal)
        val shadow = GenericObject(jsGlobal)
        map.forEach { (k, v) -> shadow.set(k, jsGlobal.wrap(v)) }
        inst.setHidden("__headerMap", shadow)

        inst.setHidden("get", fn("get") { _, a ->
            val k = a.getOrNull(0)?.toString()?.lowercase().orEmpty()
            map[k]?.let { jsGlobal.wrap(it) } ?: Null
        })
        inst.setHidden("has", fn("has") { _, a ->
            val k = a.getOrNull(0)?.toString()?.lowercase().orEmpty()
            jsGlobal.wrap(map.containsKey(k))
        })
        inst.setHidden("set", fn("set") { _, a ->
            val k = a.getOrNull(0)?.toString()?.lowercase().orEmpty()
            val v = a.getOrNull(1)?.toString().orEmpty()
            map[k] = v
            shadow.set(k, jsGlobal.wrap(v))
            Undefined
        })
        inst.setHidden("append", fn("append") { _, a ->
            val k = a.getOrNull(0)?.toString()?.lowercase().orEmpty()
            val v = a.getOrNull(1)?.toString().orEmpty()
            val combined = map[k]?.let { "$it, $v" } ?: v
            map[k] = combined
            shadow.set(k, jsGlobal.wrap(combined))
            Undefined
        })
        inst.setHidden("delete", fn("delete") { _, a ->
            val k = a.getOrNull(0)?.toString()?.lowercase().orEmpty()
            map.remove(k)
            shadow.delete(k)
            Undefined
        })
        inst.setHidden("forEach", fn("forEach") { _, a ->
            val cb = a.getOrNull(0) as? BaseFunction ?: return@fn Undefined
            val thisArg = a.getOrNull(1) ?: Undefined
            for ((k, v) in map.toList()) cb.call(thisArg, jsGlobal.wrap(v), jsGlobal.wrap(k), inst)
            Undefined
        })
        inst.setHidden("keys", fn("keys") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, map.keys.map { jsGlobal.wrap(it) })
        })
        inst.setHidden("values", fn("values") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, map.values.map { jsGlobal.wrap(it) })
        })
        val entriesFn = fn("entries") { _, _ ->
            NjsEs6Polyfills.createJsIterator(jsGlobal, map.entries.map {
                GenericArray(jsGlobal, jsGlobal.Array, arrayOf(jsGlobal.wrap(it.key), jsGlobal.wrap(it.value)))
            })
        }
        inst.setHidden("entries", entriesFn)
        inst.set(jsGlobal.Symbol.iteratorSymbol, entriesFn)
        return inst
    }

    private fun extractHeadersMap(headersObj: BaseObject?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (headersObj == null || headersObj === Undefined || headersObj === Null) return out
        val shadow = headersObj.get("__headerMap", Scopable.OR_NULL) as? GenericObject
        if (shadow != null) {
            for (k in shadow.keys()) out[k] = shadow.get(k).toString()
            return out
        }
        if (headersObj is GenericObject) {
            for (k in headersObj.keys()) out[k] = headersObj.get(k).toString()
        }
        return out
    }

    private fun collectBlobBytes(partsArg: BaseObject?): ByteArray {
        if (partsArg == null || partsArg === Undefined || partsArg === Null) return ByteArray(0)
        val len = partsArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
            ?: return ByteArray(0)
        val out = ArrayList<Byte>()
        for (i in 0 until len) {
            val part = partsArg.get(i)
            val partBytes = if (part.get("__bytes", Scopable.OR_NULL) != null || part is Uint8Array.Instance) {
                bomBridge.extractByteArrayFromJs(part)
            } else {
                part.toString().encodeToByteArray()
            }
            for (b in partBytes) out.add(b)
        }
        return out.toByteArray()
    }

    private fun createBlobObject(ctor: AbstractFunction, bytes: ByteArray, mimeType: String): GenericObject {
        val rawUint8Ctor = NjsEs6Polyfills.getRawUint8ArrayCtor(jsGlobal)
        val inst = GenericObject(ctor, jsGlobal)
        inst.setHidden("__bytes", Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes))
        inst.setHidden("size", jsGlobal.wrap(bytes.size.toDouble()))
        inst.setHidden("type", jsGlobal.wrap(mimeType))
        inst.setHidden("text", fn("text") { _, _ -> resolvedPromise(jsGlobal.wrap(bytes.decodeToString())) })
        inst.setHidden("arrayBuffer", fn("arrayBuffer") { _, _ -> resolvedPromise(createArrayBufferFromBytes(bytes)) })
        inst.setHidden("slice", fn("slice") { _, a ->
            val start = (a.getOrNull(0)?.toInt() ?: 0).let { if (it < 0) bytes.size + it else it }.coerceIn(0, bytes.size)
            val end = (a.getOrNull(1)?.takeIf { it !== Undefined }?.toInt() ?: bytes.size)
                .let { if (it < 0) bytes.size + it else it }.coerceIn(start, bytes.size)
            val contentType = a.getOrNull(2)?.takeIf { it !== Undefined }?.toString()?.lowercase() ?: mimeType
            createBlobObject(blobCtor, bytes.copyOfRange(start, end), contentType)
        })
        return inst
    }

    private fun createUint8ArrayFromBytes(bytes: ByteArray): BaseObject =
        NjsEs6Polyfills.createUint8ArrayFromBytes(jsGlobal, bytes)

    private fun createArrayBufferFromBytes(bytes: ByteArray): BaseObject {
        val abCtor = jsGlobal.get("ArrayBuffer", Scopable.OR_NULL) as? BaseFunction
        val ab = abCtor?.construct(jsGlobal.wrap(bytes.size.toDouble()))
        if (ab != null) {
            val u8 = ab.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
            bytes.copyInto(u8?.arrayStorage ?: ByteArray(0))
            return ab
        }
        return GenericObject(jsGlobal).apply {
            setHidden("byteLength", jsGlobal.wrap(bytes.size.toDouble()))
            setHidden("__bytes", createUint8ArrayFromBytes(bytes))
        }
    }

    private fun isBinaryBodyObject(obj: BaseObject): Boolean =
        obj.get("__bytes", Scopable.OR_NULL) != null ||
            obj is Uint8Array.Instance ||
            obj.get("buffer", Scopable.OR_NULL) != null ||
            obj.get("byteLength", Scopable.OR_NULL) != null

    private fun isReadableStreamObject(obj: BaseObject?): Boolean =
        obj != null && obj !== Undefined && obj !== Null && (
            obj.get("__isReadableStream", Scopable.OR_NULL)?.toBool() == true ||
                (obj.get("getReader", Scopable.OR_NULL) is BaseFunction &&
                    obj.get("locked", Scopable.OR_NULL) != null)
            )

    private fun drainReadableStreamToBytes(
        stream: BaseObject,
        onSuccess: (ByteArray) -> Unit,
        onError: (BaseObject) -> Unit
    ) {
        val getReaderFn = stream.get("getReader", Scopable.OR_NULL) as? BaseFunction
        val reader = try {
            jsGlobal.checkExecutionBudget()
            getReaderFn?.call(stream)
        } catch (t: Throwable) {
            if (t is NjsExecutionBudgetExceededException) throw t
            onError((t as? JSError.Thrown)?.what ?: typeError(t.message ?: "Failed to get ReadableStream reader"))
            return
        }
        if (reader == null || reader === Undefined || reader === Null) {
            onError(typeError("ReadableStream has no getReader"))
            return
        }
        val readFn = reader.get("read", Scopable.OR_NULL) as? BaseFunction
        if (readFn == null) {
            onError(typeError("ReadableStream reader has no read()"))
            return
        }
        val releaseLockFn = reader.get("releaseLock", Scopable.OR_NULL) as? BaseFunction
        fun releaseLockQuietly() {
            try {
                releaseLockFn?.call(reader)
            } catch (t: Throwable) {
                if (t is NjsExecutionBudgetExceededException) throw t
            }
        }
        val out = ArrayList<Byte>()
        fun readNext() {
            try {
                jsGlobal.checkExecutionBudget()
                val p = readFn.call(reader)
                val thenFn = p.get("then", Scopable.OR_NULL) as? BaseFunction
                if (thenFn == null) {
                    releaseLockQuietly()
                    onError(typeError("ReadableStream reader.read() did not return a Promise"))
                    return
                }
                thenFn.call(
                    p,
                    fn("onDrainChunk") { _, args ->
                        try {
                            jsGlobal.checkExecutionBudget()
                            val step = args.getOrNull(0)
                            val done = step?.get("done", Scopable.OR_NULL)?.toBool() == true
                            if (done) {
                                releaseLockQuietly()
                                onSuccess(out.toByteArray())
                            } else {
                                val chunk = step?.get("value", Scopable.OR_NULL)
                                if (chunk != null && chunk !== Undefined && chunk !== Null) {
                                    val chunkBytes = if (isBinaryBodyObject(chunk)) {
                                        bomBridge.extractByteArrayFromJs(chunk)
                                    } else {
                                        jsToString(chunk).encodeToByteArray()
                                    }
                                    for (b in chunkBytes) out.add(b)
                                }
                                readNext()
                            }
                        } catch (t: Throwable) {
                            if (t is NjsExecutionBudgetExceededException) throw t
                            releaseLockQuietly()
                            onError((t as? JSError.Thrown)?.what ?: typeError(t.message ?: "Failed to drain ReadableStream"))
                        }
                        Undefined
                    },
                    fn("onDrainErr") { _, args ->
                        releaseLockQuietly()
                        onError(args.getOrNull(0) ?: typeError("ReadableStream read failed"))
                        Undefined
                    }
                )
            } catch (t: Throwable) {
                if (t is NjsExecutionBudgetExceededException) throw t
                releaseLockQuietly()
                onError((t as? JSError.Thrown)?.what ?: typeError(t.message ?: "Failed to read ReadableStream"))
            }
        }
        readNext()
    }

    private fun jsToString(bodyObj: BaseObject): String {
        if (bodyObj is JSString.Instance) return bodyObj.string
        return (bodyObj.get("toString", Scopable.OR_NULL) as? BaseFunction)?.let { fn ->
            val r = fn.call(bodyObj)
            if (r is JSString.Instance) r.string else jsGlobal.String?.call(Undefined, r)?.toString()
        } ?: jsGlobal.String?.call(Undefined, bodyObj)?.toString() ?: bodyObj.toString()
    }

    private fun serializeFormDataBody(formData: BaseObject): ByteArray {
        val entries = ArrayList<Pair<String, BaseObject>>()
        val forEachFn = formData.get("forEach", Scopable.OR_NULL) as? BaseFunction
        if (forEachFn != null) {
            forEachFn.call(formData, fn("collectFormDataEntry") { _, a ->
                val value = a.getOrNull(0) ?: Undefined
                val key = a.getOrNull(1)?.toString().orEmpty()
                entries.add(key to value)
                Undefined
            })
        }
        val out = ArrayList<Byte>()
        fun appendUtf8(s: String) {
            for (b in s.encodeToByteArray()) out.add(b)
        }
        for ((k, v) in entries) {
            appendUtf8("--$FORM_DATA_BOUNDARY\r\n")
            val escapedName = k.replace("\"", "%22").replace("\r", "").replace("\n", "")
            val isBlobOrFile = v.get("__bytes", Scopable.OR_NULL) != null
            if (isBlobOrFile) {
                val rawName = v.get("name", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "blob"
                val escapedFile = rawName.replace("\"", "%22").replace("\r", "").replace("\n", "")
                val mime = v.get("type", Scopable.OR_NULL)
                    ?.takeIf { it !== Undefined && it !== Null }
                    ?.toString()?.ifEmpty { "application/octet-stream" } ?: "application/octet-stream"
                appendUtf8("Content-Disposition: form-data; name=\"$escapedName\"; filename=\"$escapedFile\"\r\n")
                appendUtf8("Content-Type: $mime\r\n\r\n")
                for (b in bomBridge.extractByteArrayFromJs(v)) out.add(b)
                appendUtf8("\r\n")
            } else {
                appendUtf8("Content-Disposition: form-data; name=\"$escapedName\"\r\n\r\n")
                appendUtf8(jsToString(v))
                appendUtf8("\r\n")
            }
        }
        appendUtf8("--$FORM_DATA_BOUNDARY--\r\n")
        return out.toByteArray()
    }

    private fun serializeBodyObject(
        bodyObj: BaseObject?,
        headersOut: MutableMap<String, String>? = null
    ): ByteArray? {
        if (bodyObj == null || bodyObj === Undefined || bodyObj === Null) return null
        if (isBinaryBodyObject(bodyObj)) {
            return bomBridge.extractByteArrayFromJs(bodyObj)
        }
        if (bodyObj is JSString.Instance) {
            return bodyObj.string.encodeToByteArray()
        }
        if (bodyObj.get("__isFormData", Scopable.OR_NULL)?.toBool() == true) {
            val bytes = serializeFormDataBody(bodyObj)
            if (headersOut != null && headersOut.keys.none { it.equals("content-type", ignoreCase = true) }) {
                headersOut["Content-Type"] = "multipart/form-data; boundary=$FORM_DATA_BOUNDARY"
            }
            return bytes
        }
        val isUrlSearchParams = bodyObj.get("__isURLSearchParams", Scopable.OR_NULL)?.toBool() == true ||
            (bodyObj.get("append", Scopable.OR_NULL) is BaseFunction &&
                bodyObj.get("getAll", Scopable.OR_NULL) is BaseFunction &&
                bodyObj.get("toString", Scopable.OR_NULL) is BaseFunction)
        if (isUrlSearchParams) {
            val serialized = (bodyObj.get("toString", Scopable.OR_NULL) as? BaseFunction)
                ?.call(bodyObj)?.toString()
                ?: jsToString(bodyObj)
            if (headersOut != null && headersOut.keys.none { it.equals("content-type", ignoreCase = true) }) {
                headersOut["Content-Type"] = "application/x-www-form-urlencoded;charset=UTF-8"
            }
            return serialized.encodeToByteArray()
        }
        return jsToString(bodyObj).encodeToByteArray()
    }

    private fun computeDefaultRefererHeader(
        docUrl: String,
        targetUrl: String,
        isCrossOrigin: Boolean,
        requestOrigin: String
    ): String? {
        val isHttpDoc = docUrl.startsWith("http://", ignoreCase = true) ||
            docUrl.startsWith("https://", ignoreCase = true)
        if (!isHttpDoc) return null
        if (docUrl.startsWith("https://", ignoreCase = true) &&
            targetUrl.startsWith("http://", ignoreCase = true)
        ) {
            return null
        }
        if (!isCrossOrigin) {
            return docUrl.substringBefore('#')
        }
        if (requestOrigin != "null") {
            return "$requestOrigin/"
        }
        return null
    }

    private fun createRequestInstance(
        resolvedUrl: String,
        method: String,
        headersObj: GenericObject,
        signal: BaseObject,
        rawBody: BaseObject,
        mode: String,
        credentials: String
    ): GenericObject {
        val inst = GenericObject(requestCtor, jsGlobal)
        val state = RequestInternalState(
            url = resolvedUrl,
            method = method,
            headers = headersObj,
            signal = signal,
            rawBody = rawBody,
            activeStreamBody = rawBody,
            mode = mode,
            credentials = credentials,
            consumed = false
        )
        requestStates[inst] = state

        defineConfigurableAccessor(inst, "url", fn("get_url") { _, _ -> jsGlobal.wrap(state.url) })
        defineConfigurableAccessor(inst, "method", fn("get_method") { _, _ -> jsGlobal.wrap(state.method) })
        defineConfigurableAccessor(inst, "headers", fn("get_headers") { _, _ -> state.headers })
        defineConfigurableAccessor(inst, "signal", fn("get_signal") { _, _ -> state.signal })
        defineConfigurableAccessor(inst, "body", fn("get_body") { _, _ -> state.activeStreamBody })
        defineConfigurableAccessor(inst, "mode", fn("get_mode") { _, _ -> jsGlobal.wrap(state.mode) })
        defineConfigurableAccessor(inst, "credentials", fn("get_credentials") { _, _ -> jsGlobal.wrap(state.credentials) })
        defineConfigurableAccessor(inst, "bodyUsed", fn("get_bodyUsed") { _, _ -> jsGlobal.wrap(state.consumed) })

        if (isReadableStreamObject(rawBody)) {
            attachStreamBodyConsumers(
                target = inst,
                headersObj = state.headers,
                onConsume = { state.consumed = true },
                streamProvider = { state.activeStreamBody }
            )
        } else {
            var cachedAutoCt: String? = null
            fun resolveBodyBytes(): ByteArray {
                val autoHeaders = LinkedHashMap<String, String>()
                val bytes = serializeBodyObject(state.rawBody, autoHeaders) ?: ByteArray(0)
                if (cachedAutoCt == null) cachedAutoCt = autoHeaders["Content-Type"].orEmpty()
                return bytes
            }
            attachBodyConsumers(
                target = inst,
                headersObj = state.headers,
                onConsume = { state.consumed = true },
                bytesProvider = ::resolveBodyBytes,
                defaultContentTypeProvider = { cachedAutoCt.orEmpty() }
            )
        }

        inst.setHidden("clone", fn("clone") { thisObj, _ ->
            val targetState = requestStates[thisObj] ?: state
            if (isReadableStreamObject(targetState.activeStreamBody)) {
                if (targetState.consumed) {
                    throw JSError.Thrown(typeError("Cannot clone a Request whose body is already used"))
                }
                val teeFn = targetState.activeStreamBody.get("tee", Scopable.OR_NULL) as? BaseFunction
                if (teeFn != null) {
                    val branches = teeFn.call(targetState.activeStreamBody)
                    val branch1 = branches.get(0)
                    val branch2 = branches.get(1)
                    targetState.activeStreamBody = branch1
                    return@fn createRequestInstance(
                        resolvedUrl = targetState.url,
                        method = targetState.method,
                        headersObj = createHeadersObject(targetState.headers),
                        signal = targetState.signal,
                        rawBody = branch2,
                        mode = targetState.mode,
                        credentials = targetState.credentials
                    )
                }
            }
            createRequestInstance(
                resolvedUrl = targetState.url,
                method = targetState.method,
                headersObj = createHeadersObject(targetState.headers),
                signal = targetState.signal,
                rawBody = targetState.rawBody,
                mode = targetState.mode,
                credentials = targetState.credentials
            )
        })
        return inst
    }

    private fun installRequestResponseFetch() {
        requestCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val input = params.getOrNull(0)
                val init = params.getOrNull(1)
                val inputState = input?.let { requestStates[it] }
                val hasInit = init != null && init !== Undefined && init !== Null
                try {
                    val resolvedUrl = if (inputState != null) {
                        inputState.url
                    } else {
                        val baseUrl = if (input is GenericObject && input.get("url", Scopable.OR_NULL) != null) {
                            input.get("url").toString()
                        } else {
                            input?.toString().orEmpty()
                        }
                        engine.resourceLoader.resolveUrl(baseUrl, engine.document.url)
                    }

                    val initMethod = if (hasInit) {
                        init!!.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase()
                    } else null
                    val method = initMethod
                        ?: inputState?.method
                        ?: input?.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase()
                        ?: "GET"

                    val initHeaders = if (hasInit) {
                        init!!.get("headers", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    } else null
                    val rawHeaders = initHeaders
                        ?: inputState?.headers
                        ?: input?.get("headers", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    val hdrs = createHeadersObject(rawHeaders)

                    val initSignal = if (hasInit) {
                        init!!.get("signal", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                    } else null
                    val rawSignal = initSignal
                        ?: inputState?.signal
                        ?: input?.get("signal", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
                        ?: Null

                    val initBodyRaw = if (hasInit) init!!.get("body", Scopable.OR_NULL) else null
                    val hasInitBody = initBodyRaw != null && initBodyRaw !== Undefined
                    val rawBody: BaseObject = if (hasInitBody) {
                        initBodyRaw!!
                    } else if (inputState != null) {
                        val hasInputBody = inputState.rawBody !== Null && inputState.rawBody !== Undefined
                        if (hasInputBody && inputState.consumed) {
                            throw JSError.Thrown(typeError("Cannot construct a Request with a Request object that has already been used"))
                        }
                        if (isReadableStreamObject(inputState.activeStreamBody) &&
                            inputState.activeStreamBody.get("locked", Scopable.OR_NULL)?.toBool() == true
                        ) {
                            throw JSError.Thrown(typeError("Cannot construct a Request with a Request object whose body is locked"))
                        }
                        if (hasInputBody) {
                            inputState.consumed = true
                        }
                        inputState.activeStreamBody
                    } else {
                        input?.get("body", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } ?: Null
                    }

                    val initMode = if (hasInit) {
                        init!!.get("mode", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.trim()?.lowercase()
                    } else null
                    val reqMode = initMode
                        ?: inputState?.mode
                        ?: input?.get("mode", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.trim()?.lowercase()
                        ?: "cors"

                    val initCreds = if (hasInit) {
                        init!!.get("credentials", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.trim()?.lowercase()
                    } else null
                    val reqCreds = initCreds
                        ?: inputState?.credentials
                        ?: input?.get("credentials", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.trim()?.lowercase()
                        ?: "same-origin"

                    return createRequestInstance(
                        resolvedUrl = resolvedUrl,
                        method = method,
                        headersObj = hdrs,
                        signal = rawSignal,
                        rawBody = rawBody,
                        mode = reqMode,
                        credentials = reqCreds
                    )
                } catch (t: Throwable) {
                    if (t !is NjsExecutionBudgetExceededException && netDiagCount < 64) {
                        netDiagCount++
                        val errStr = (t as? JSError.Thrown)?.what?.toString() ?: t.message ?: t.toString()
                        val rawUrlPreview = try {
                            inputState?.url
                                ?: (input as? GenericObject)?.get("url", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                                ?: input?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                        } catch (t2: Throwable) {
                            if (t2 is CancellationException || t2 is Error) throw t2
                            ""
                        }
                        val rawMethod = try {
                            (if (hasInit) init!!.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase() else null)
                                ?: inputState?.method
                                ?: input?.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase()
                                ?: "GET"
                        } catch (t2: Throwable) {
                            if (t2 is CancellationException || t2 is Error) throw t2
                            "GET"
                        }
                        onConsoleLog(
                            "warn",
                            "[NetDiag] request-ctor-fail method=${sanitizeDiagString(rawMethod, 32)} url=${sanitizeDiagString(rawUrlPreview, 400)} err=${sanitizeDiagString(errStr, 200)}"
                        )
                    }
                    throw t
                }
            }
            override fun name(): String = "Request"
        }

        responseCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val rawBody = params.getOrNull(0)
                val init = params.getOrNull(1)
                val headersObj = createHeadersObject(init?.get("headers", Scopable.OR_NULL))
                val status = init?.get("status", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 200
                val statusText = init?.get("statusText", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: if (status in 200..299) "OK" else ""
                if (isReadableStreamObject(rawBody)) {
                    return buildStreamResponseObject(
                        url = engine.document.url,
                        status = status,
                        statusText = statusText,
                        headersObj = headersObj,
                        bodyStream = rawBody!!
                    )
                }
                val autoHeaders = LinkedHashMap<String, String>()
                val bodyBytes = serializeBodyObject(rawBody, autoHeaders) ?: ByteArray(0)
                val autoCt = autoHeaders["Content-Type"]
                if (autoCt != null) {
                    val hasFn = headersObj.get("has", Scopable.OR_NULL) as? BaseFunction
                    val setFn = headersObj.get("set", Scopable.OR_NULL) as? BaseFunction
                    if (hasFn?.call(headersObj, jsGlobal.wrap("content-type"))?.toBool() != true) {
                        setFn?.call(headersObj, jsGlobal.wrap("content-type"), jsGlobal.wrap(autoCt))
                    }
                }
                return buildResponseObject(engine.document.url, status, statusText, headersObj, bodyBytes)
            }
            override fun name(): String = "Response"
        }
        responseCtor.setHidden("json", fn("json") { _, a ->
            val json = (jsGlobal.get("JSON")?.get("stringify") as? BaseFunction)
                ?.call(jsGlobal.get("JSON"), a.getOrNull(0) ?: Null)?.toString() ?: "null"
            val headers = createHeadersObject(GenericObject(jsGlobal).apply { set("content-type", jsGlobal.wrap("application/json")) })
            buildResponseObject(engine.document.url, 200, "OK", headers, json.encodeToByteArray())
        })

        val fetchFn = fn("fetch") { _, params ->
            val input = params.getOrNull(0)
            val init = params.getOrNull(1)
            val inputState = input?.let { requestStates[it] }
            val hasInit = init != null && init !== Undefined && init !== Null
            val reqObj = try {
                if (inputState != null && !hasInit) {
                    val hasInputBody = inputState.rawBody !== Null && inputState.rawBody !== Undefined
                    if (hasInputBody && inputState.consumed) {
                        throw JSError.Thrown(typeError("Cannot construct a Request with a Request object that has already been used"))
                    }
                    input!!
                } else {
                    requestCtor.construct(input ?: jsGlobal.wrap(""), init ?: Undefined)
                }
            } catch (t: Throwable) {
                if (t is NjsExecutionBudgetExceededException) throw t
                val err = (t as? JSError.Thrown)?.what ?: typeError(t.message ?: "Failed to construct Request")
                val rawUrlPreview = inputState?.url
                    ?: (input as? GenericObject)?.get("url", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: input?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val rawMethod = (if (hasInit) init!!.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase() else null)
                    ?: inputState?.method
                    ?: input?.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase()
                    ?: "GET"
                if (netDiagCount < 64) {
                    netDiagCount++
                    onConsoleLog(
                        "warn",
                        "[NetDiag] fetch-fail method=$rawMethod stage=constructRequest url=${rawUrlPreview.take(400)} err=${sanitizeDiagString(err.toString(), 200)}"
                    )
                }
                return@fn rejectedPromise(err)
            }
            val reqState = requestStates[reqObj]
                ?: return@fn rejectedPromise(typeError("Invalid Request internal state"))
            val targetUrl = reqState.url
            val method = reqState.method
            val reqHeaders = extractHeadersMap(reqState.headers)
            val effectiveHeaders = LinkedHashMap(reqHeaders)
            val signal = reqState.signal
            val reqBodyObj = reqState.activeStreamBody
            if (reqBodyObj !== Null && reqBodyObj !== Undefined) {
                reqState.consumed = true
            }
            val isStreamBody = isReadableStreamObject(reqBodyObj)
            val syncReqBytes = if (isStreamBody) null else serializeBodyObject(reqBodyObj, effectiveHeaders)

            fun buildAbortError(): BaseObject =
                (jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
                    ?.construct(jsGlobal.wrap("The user aborted a request."), jsGlobal.wrap("AbortError"))
                    ?: jsGlobal.wrap("AbortError")

            fun isAbortedSignal(): Boolean =
                signal !== Null && signal !== Undefined && signal.get("aborted").toBool()

            jsGlobal.Promise.construct(fn("fetchExecutor") { _, execArgs ->
                val resolve = execArgs[0] as BaseFunction
                val reject = execArgs[1] as BaseFunction
                fun logAbortAndReject(rejectFn: BaseFunction, stage: String) {
                    if (netDiagCount < 64) {
                        netDiagCount++
                        onConsoleLog("warn", "[NetDiag] fetch-fail method=$method stage=$stage url=${targetUrl.take(400)} err=AbortError")
                    }
                    rejectFn.call(Undefined, buildAbortError())
                }
                if (isAbortedSignal()) {
                    scheduler.queueMicrotask { logAbortAndReject(reject, "abortedPreQueue") }
                    return@fn Undefined
                }
                scheduler.queueMicrotask {
                    if (isAbortedSignal()) {
                        logAbortAndReject(reject, "abortedPreDrain")
                        return@queueMicrotask
                    }

                    fun runNetworkFetch(reqBytes: ByteArray?) {
                        if (isAbortedSignal()) {
                            logAbortAndReject(reject, "abortedPreFetch")
                            return
                        }
                        val corsRequestHeaders = LinkedHashMap(effectiveHeaders)
                        var resolvedTargetUrl = targetUrl
                        try {
                            resolvedTargetUrl = engine.resourceLoader.resolveUrl(targetUrl, engine.document.url)
                            val csp = securityEngine
                            if (csp != null && !csp.allowsResource("connect-src", resolvedTargetUrl)) {
                                throw IllegalStateException("Blocked fetch to '$resolvedTargetUrl' by Content-Security-Policy (connect-src)")
                            }
                            val reqMode = WebCorsPolicyEvaluator.parseRequestMode(reqState.mode)
                            val credsMode = WebCorsPolicyEvaluator.parseCredentialsMode(reqState.credentials)
                            val isHttpTarget = resolvedTargetUrl.startsWith("http://", ignoreCase = true) ||
                                resolvedTargetUrl.startsWith("https://", ignoreCase = true)
                            val requestOrigin = parseUriPartsOrigin()
                            val isCrossOriginUrl = isHttpTarget && WebCorsPolicyEvaluator.isCrossOrigin(requestOrigin, resolvedTargetUrl)
                            val isCrossOriginHttp = corsEnabled && isCrossOriginUrl
                            if (isCrossOriginHttp && reqMode == WebCorsPolicyEvaluator.RequestMode.SAME_ORIGIN) {
                                throw IllegalStateException("Fetch API cannot load $resolvedTargetUrl with mode 'same-origin' across origins")
                            }
                            val isRealHttpFetch = isHttpTarget && engine.resourceLoader.customFetcher == null
                            val needsPreflight = isCrossOriginHttp &&
                                reqMode == WebCorsPolicyEvaluator.RequestMode.CORS &&
                                WebCorsPolicyEvaluator.requiresPreflight(method, corsRequestHeaders)

                            if (isHttpTarget &&
                                requestOrigin != "null" &&
                                (isCrossOriginHttp || (method != "GET" && method != "HEAD")) &&
                                effectiveHeaders.keys.none { it.equals("origin", ignoreCase = true) }
                            ) {
                                effectiveHeaders["Origin"] = requestOrigin
                            }
                            if (isHttpTarget && effectiveHeaders.keys.none { it.equals("referer", ignoreCase = true) }) {
                                computeDefaultRefererHeader(
                                    docUrl = engine.document.url,
                                    targetUrl = resolvedTargetUrl,
                                    isCrossOrigin = isCrossOriginUrl,
                                    requestOrigin = requestOrigin
                                )?.let { referer ->
                                    effectiveHeaders["Referer"] = referer
                                }
                            }
                            val startMs = nowMsProvider?.invoke() ?: 0.0
                            if (!isRealHttpFetch) {
                                if (needsPreflight) {
                                    val preflightHeaders = WebCorsPolicyEvaluator.buildPreflightHeaders(requestOrigin, method, corsRequestHeaders)
                                    jsGlobal.checkExecutionBudget(force = true)
                                    val preflightRes = engine.resourceLoader.loadSync(
                                        rawUrl = resolvedTargetUrl,
                                        baseUrl = engine.document.url,
                                        method = "OPTIONS",
                                        headers = preflightHeaders,
                                        bodyBytes = null,
                                        timeoutMs = WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
                                    )
                                    val preflightEval = WebCorsPolicyEvaluator.evaluatePreflightResponse(
                                        requestOrigin = requestOrigin,
                                        method = method,
                                        requestHeaders = corsRequestHeaders,
                                        credentialsMode = credsMode,
                                        preflightStatus = preflightRes.status,
                                        responseHeaders = preflightRes.headers
                                    )
                                    if (!preflightEval.allowed) {
                                        throw IllegalStateException(preflightEval.errorReason ?: "CORS preflight failed for '$resolvedTargetUrl'")
                                    }
                                }
                                jsGlobal.checkExecutionBudget(force = true)
                                val res = engine.resourceLoader.loadSync(
                                    rawUrl = resolvedTargetUrl,
                                    baseUrl = engine.document.url,
                                    method = method,
                                    headers = effectiveHeaders,
                                    bodyBytes = reqBytes,
                                    timeoutMs = WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
                                )
                                completeFetchResponse(
                                    res = res,
                                    resolvedTargetUrl = resolvedTargetUrl,
                                    method = method,
                                    effectiveHeaders = effectiveHeaders,
                                    corsRequestHeaders = corsRequestHeaders,
                                    reqBytes = reqBytes,
                                    reqBodyObj = reqBodyObj,
                                    requestOrigin = requestOrigin,
                                    isCrossOriginHttp = isCrossOriginHttp,
                                    reqMode = reqMode,
                                    credsMode = credsMode,
                                    startMs = startMs,
                                    resolve = resolve,
                                    reject = reject
                                )
                            } else {
                                val gen = asyncFetchGeneration
                                val docUrl = engine.document.url
                                val headersCopy = LinkedHashMap(effectiveHeaders)
                                val corsHeadersCopy = LinkedHashMap(corsRequestHeaders)
                                val bodyCopy = reqBytes?.copyOf()
                                val hostSem = asyncFetchLock.withLock {
                                    hostFetchSemaphores.getOrPut(hostConcurrencyKey(resolvedTargetUrl)) {
                                        Semaphore(MAX_CONCURRENT_FETCHES_PER_HOST)
                                    }
                                }
                                inFlightAsyncFetches.addAndFetch(1)
                                asyncFetchScope.launch {
                                    var fetchedRes: WebResourceResult? = null
                                    var fetchErrorMsg: String? = null
                                    try {
                                        hostSem.withPermit {
                                            if (needsPreflight) {
                                                val preflightHeaders = WebCorsPolicyEvaluator.buildPreflightHeaders(requestOrigin, method, corsHeadersCopy)
                                                val preflightRes = engine.resourceLoader.loadSync(
                                                    rawUrl = resolvedTargetUrl,
                                                    baseUrl = docUrl,
                                                    method = "OPTIONS",
                                                    headers = preflightHeaders,
                                                    bodyBytes = null,
                                                    timeoutMs = WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
                                                )
                                                val preflightEval = WebCorsPolicyEvaluator.evaluatePreflightResponse(
                                                    requestOrigin = requestOrigin,
                                                    method = method,
                                                    requestHeaders = corsHeadersCopy,
                                                    credentialsMode = credsMode,
                                                    preflightStatus = preflightRes.status,
                                                    responseHeaders = preflightRes.headers
                                                )
                                                if (!preflightEval.allowed) {
                                                    throw IllegalStateException(preflightEval.errorReason ?: "CORS preflight failed for '$resolvedTargetUrl'")
                                                }
                                            }
                                            fetchedRes = engine.resourceLoader.loadSync(
                                                rawUrl = resolvedTargetUrl,
                                                baseUrl = docUrl,
                                                method = method,
                                                headers = headersCopy,
                                                bodyBytes = bodyCopy,
                                                timeoutMs = WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
                                            )
                                        }
                                    } catch (t: Throwable) {
                                        if (t is CancellationException) {
                                            fetchErrorMsg = "Fetch aborted"
                                        } else {
                                            fetchErrorMsg = t.message ?: t::class.simpleName ?: "Network request failed"
                                        }
                                    } finally {
                                        asyncFetchLock.withLock {
                                            if (gen == asyncFetchGeneration) {
                                                completedAsyncFetches.addLast(
                                                    CompletedAsyncFetch(
                                                        generation = gen,
                                                        resolvedTargetUrl = resolvedTargetUrl,
                                                        method = method,
                                                        effectiveHeaders = headersCopy,
                                                        corsRequestHeaders = corsHeadersCopy,
                                                        reqBytes = bodyCopy,
                                                        reqBodyObj = reqBodyObj,
                                                        requestOrigin = requestOrigin,
                                                        isCrossOriginHttp = isCrossOriginHttp,
                                                        reqMode = reqMode,
                                                        credsMode = credsMode,
                                                        startMs = startMs,
                                                        res = fetchedRes,
                                                        errorMessage = fetchErrorMsg,
                                                        isAbortedSignal = ::isAbortedSignal,
                                                        logAbortAndReject = ::logAbortAndReject,
                                                        resolve = resolve,
                                                        reject = reject
                                                    )
                                                )
                                            }
                                        }
                                        inFlightAsyncFetches.addAndFetch(-1)
                                    }
                                }
                            }
                        } catch (t: Throwable) {
                            if (t is NjsExecutionBudgetExceededException) throw t
                            if (netDiagCount < 64) {
                                netDiagCount++
                                onConsoleLog("warn", "[NetDiag] fetch-fail method=$method url=${resolvedTargetUrl.take(140)} err=${t.message}")
                            }
                            reject.call(Undefined, typeError(t.message ?: "Network request failed"))
                        }
                    }

                    if (isStreamBody) {
                        val wasLockedBeforeDrain = reqBodyObj.get("locked", Scopable.OR_NULL)?.toBool() == true
                        if (netDiagCount < 64) {
                            netDiagCount++
                            onConsoleLog(
                                "info",
                                "[NetDiag] fetch-stream method=$method locked=$wasLockedBeforeDrain url=${targetUrl.take(400)}"
                            )
                        }
                        drainReadableStreamToBytes(
                            stream = reqBodyObj,
                            onSuccess = { drained -> runNetworkFetch(drained) },
                            onError = { err ->
                                if (netDiagCount < 64) {
                                    netDiagCount++
                                    onConsoleLog(
                                        "warn",
                                        "[NetDiag] fetch-fail method=$method stage=drainStream locked=$wasLockedBeforeDrain url=${targetUrl.take(400)} err=${sanitizeDiagString(err.toString(), 200)}"
                                    )
                                }
                                reject.call(Undefined, err)
                            }
                        )
                    } else {
                        runNetworkFetch(syncReqBytes)
                    }
                }
                Undefined
            })
        }

        windowObj.setHidden("Request", requestCtor)
        windowObj.setHidden("Response", responseCtor)
        windowObj.setHidden("fetch", fetchFn)
        jsGlobal.setHidden("Request", requestCtor)
        jsGlobal.setHidden("Response", responseCtor)
        jsGlobal.setHidden("fetch", fetchFn)
    }

    private fun completeFetchResponse(
        res: WebResourceResult,
        resolvedTargetUrl: String,
        method: String,
        effectiveHeaders: LinkedHashMap<String, String>,
        corsRequestHeaders: LinkedHashMap<String, String>,
        reqBytes: ByteArray?,
        reqBodyObj: BaseObject,
        requestOrigin: String,
        isCrossOriginHttp: Boolean,
        reqMode: WebCorsPolicyEvaluator.RequestMode,
        credsMode: WebCorsPolicyEvaluator.CredentialsMode,
        startMs: Double,
        resolve: BaseFunction,
        reject: BaseFunction
    ) {
        try {
            val endMs = nowMsProvider?.invoke() ?: startMs
            val responseHeadersForJs: Map<String, String>
            val finalStatus: Int
            val finalStatusText: String
            val finalBytes: ByteArray
            val finalResponseType: String
            if (isCrossOriginHttp) {
                val corsEval = WebCorsPolicyEvaluator.evaluateResponse(
                    requestOrigin = requestOrigin,
                    targetUrl = resolvedTargetUrl,
                    method = method,
                    requestHeaders = corsRequestHeaders,
                    mode = reqMode,
                    credentialsMode = credsMode,
                    responseStatus = res.status,
                    responseHeaders = res.headers
                )
                if (!corsEval.allowed) {
                    throw IllegalStateException(corsEval.errorReason ?: "Blocked by CORS policy for '$resolvedTargetUrl'")
                }
                finalResponseType = corsEval.responseType
                responseHeadersForJs = corsEval.exposedHeaders
                if (corsEval.opaque) {
                    finalStatus = 0
                    finalStatusText = ""
                    finalBytes = ByteArray(0)
                } else {
                    finalStatus = res.status
                    finalStatusText = res.statusText
                    finalBytes = res.bytes
                }
            } else {
                finalResponseType = "basic"
                responseHeadersForJs = res.headers
                finalStatus = res.status
                finalStatusText = res.statusText
                finalBytes = res.bytes
            }
            val wasRedirected = res.url != resolvedTargetUrl && finalStatus != 0
            resourceTimingRecorder?.invoke(res.url, "fetch", startMs, endMs, finalBytes.size.toLong(), finalStatus)
            val hdrs = createHeadersObject(GenericObject(jsGlobal).apply {
                for ((k, v) in responseHeadersForJs) set(k, jsGlobal.wrap(v))
                if (!responseHeadersForJs.containsKey("content-type") && !(isCrossOriginHttp && finalStatus == 0)) {
                    set("content-type", jsGlobal.wrap(res.mimeType))
                }
            })
            if (netDiagCount < 64 && (finalStatus !in 200..299 || method == "POST" || (isCrossOriginHttp && finalBytes.size >= 4096))) {
                netDiagCount++
                val diagSuffix = buildNetDiagSuffix(finalStatus, reqBytes, finalBytes, reqBodyObj, effectiveHeaders, res.headers)
                val urlLimit = if (finalStatus >= 400) 1400 else 140
                onConsoleLog(
                    "info",
                    "[NetDiag] fetch-ok method=$method status=$finalStatus type=$finalResponseType reqBytes=${reqBytes?.size ?: 0} bytes=${finalBytes.size} ct=${res.mimeType.take(40)} url=${res.url.take(urlLimit)}$diagSuffix"
                )
            }
            resolve.call(
                Undefined,
                buildResponseObject(
                    url = res.url,
                    status = finalStatus,
                    statusText = finalStatusText,
                    headersObj = hdrs,
                    bodyBytes = finalBytes,
                    responseType = finalResponseType,
                    redirected = wasRedirected
                )
            )
        } catch (t: Throwable) {
            if (t is NjsExecutionBudgetExceededException) throw t
            if (netDiagCount < 64) {
                netDiagCount++
                onConsoleLog("warn", "[NetDiag] fetch-fail method=$method url=${resolvedTargetUrl.take(140)} err=${t.message}")
            }
            reject.call(Undefined, typeError(t.message ?: "Network request failed"))
        }
    }

    private fun initResponseBaseProperties(
        resp: GenericObject,
        url: String,
        status: Int,
        statusText: String,
        headersObj: GenericObject,
        responseType: String,
        redirected: Boolean,
        consumedProvider: () -> Boolean
    ) {
        resp.setHidden("url", jsGlobal.wrap(url))
        resp.setHidden("status", jsGlobal.wrap(status.toDouble()))
        resp.setHidden("statusText", jsGlobal.wrap(statusText))
        resp.setHidden("ok", jsGlobal.wrap(status in 200..299))
        resp.setHidden("headers", headersObj)
        resp.setHidden("type", jsGlobal.wrap(responseType))
        resp.setHidden("redirected", jsGlobal.wrap(redirected))
        resp.defineProperty("bodyUsed", fn("get_bodyUsed") { _, _ -> jsGlobal.wrap(consumedProvider()) }, jsGlobal.NOOP)
    }

    private fun buildStreamResponseObject(
        url: String,
        status: Int,
        statusText: String,
        headersObj: GenericObject,
        bodyStream: BaseObject,
        responseType: String = "basic",
        redirected: Boolean = false
    ): GenericObject {
        val resp = GenericObject(responseCtor, jsGlobal)
        var consumed = false
        var activeStream = bodyStream
        initResponseBaseProperties(resp, url, status, statusText, headersObj, responseType, redirected) { consumed }
        resp.setHidden("body", activeStream)
        attachStreamBodyConsumers(
            target = resp,
            headersObj = headersObj,
            onConsume = { consumed = true },
            streamProvider = { activeStream }
        )
        resp.setHidden("clone", fn("clone") { _, _ ->
            if (consumed) {
                throw JSError.Thrown(typeError("Cannot clone a Response whose body is already used"))
            }
            val teeFn = activeStream.get("tee", Scopable.OR_NULL) as? BaseFunction
            if (teeFn != null) {
                val branches = teeFn.call(activeStream)
                val branch1 = branches.get(0)
                val branch2 = branches.get(1)
                activeStream = branch1
                resp.setHidden("body", branch1)
                return@fn buildStreamResponseObject(url, status, statusText, headersObj, branch2, responseType, redirected)
            }
            buildStreamResponseObject(url, status, statusText, headersObj, activeStream, responseType, redirected)
        })
        return resp
    }

    private fun buildResponseObject(
        url: String,
        status: Int,
        statusText: String,
        headersObj: GenericObject,
        bodyBytes: ByteArray,
        responseType: String = "basic",
        redirected: Boolean = false
    ): GenericObject {
        val resp = GenericObject(responseCtor, jsGlobal)
        var consumed = false
        initResponseBaseProperties(resp, url, status, statusText, headersObj, responseType, redirected) { consumed }
        var streamPulled = false
        val bodySource = GenericObject(jsGlobal).apply {
            set("pull", fn("pullBody") { _, a ->
                consumed = true
                if (!streamPulled) {
                    streamPulled = true
                    val ctrl = a.getOrNull(0)
                    if (bodyBytes.isNotEmpty()) {
                        val chunk = createUint8ArrayFromBytes(bodyBytes)
                        (ctrl?.get("enqueue", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl, chunk)
                    }
                    (ctrl?.get("close", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl)
                }
                Undefined
            })
            set("cancel", fn("cancelBody") { _, _ ->
                consumed = true
                streamPulled = true
                Undefined
            })
        }
        val bodyStream = readableStreamCtor.construct(bodySource)
        resp.setHidden("body", bodyStream)

        attachBodyConsumers(
            target = resp,
            headersObj = headersObj,
            onConsume = { consumed = true },
            bytesProvider = { bodyBytes }
        )
        resp.setHidden("clone", fn("clone") { _, _ ->
            buildResponseObject(url, status, statusText, headersObj, bodyBytes.copyOf(), responseType, redirected)
        })
        return resp
    }

    private fun attachStreamBodyConsumers(
        target: GenericObject,
        headersObj: GenericObject,
        onConsume: () -> Unit,
        streamProvider: () -> BaseObject,
        defaultContentTypeProvider: (() -> String)? = null
    ) {
        installBodyConsumerMethods(target, headersObj, onConsume, defaultContentTypeProvider) { onSuccess, onError ->
            drainReadableStreamToBytes(streamProvider(), onSuccess, onError)
        }
    }

    private fun attachBodyConsumers(
        target: GenericObject,
        headersObj: GenericObject,
        onConsume: () -> Unit,
        bytesProvider: () -> ByteArray,
        defaultContentTypeProvider: (() -> String)? = null
    ) {
        installBodyConsumerMethods(target, headersObj, onConsume, defaultContentTypeProvider) { onSuccess, _ ->
            onSuccess(bytesProvider())
        }
    }

    private fun installBodyConsumerMethods(
        target: GenericObject,
        headersObj: GenericObject,
        onConsume: () -> Unit,
        defaultContentTypeProvider: (() -> String)? = null,
        resolveBytesAsync: (onSuccess: (ByteArray) -> Unit, onError: (BaseObject) -> Unit) -> Unit
    ) {
        fun consumeWith(transform: (ByteArray) -> BaseObject): BaseObject {
            onConsume()
            return jsGlobal.Promise.construct(fn("bodyConsumer") { _, execArgs ->
                val resolve = execArgs[0] as BaseFunction
                val reject = execArgs[1] as BaseFunction
                resolveBytesAsync(
                    { bytes ->
                        try {
                            resolve.call(Undefined, transform(bytes))
                        } catch (t: Throwable) {
                            if (t is NjsExecutionBudgetExceededException) throw t
                            reject.call(Undefined, (t as? JSError.Thrown)?.what ?: jsGlobal.wrap(t))
                        }
                    },
                    { err -> reject.call(Undefined, err) }
                )
                Undefined
            })
        }

        target.setHidden("text", fn("text") { _, _ ->
            consumeWith { bytes -> jsGlobal.wrap(bytes.decodeToString()) }
        })
        target.setHidden("json", fn("json") { _, _ ->
            consumeWith { bytes ->
                val text = bytes.decodeToString()
                val jsonMod = jsGlobal.get("JSON")
                val parseFn = jsonMod.get("parse") as? BaseFunction
                parseFn?.call(jsonMod, jsGlobal.wrap(text)) ?: Null
            }
        })
        target.setHidden("arrayBuffer", fn("arrayBuffer") { _, _ ->
            consumeWith { bytes -> createArrayBufferFromBytes(bytes) }
        })
        target.setHidden("bytes", fn("bytes") { _, _ ->
            consumeWith { bytes -> createUint8ArrayFromBytes(bytes) }
        })
        target.setHidden("blob", fn("blob") { _, _ ->
            consumeWith { bytes ->
                val mime = (headersObj.get("get") as? BaseFunction)
                    ?.call(headersObj, jsGlobal.wrap("content-type"))
                    ?.takeIf { it !== Null && it !== Undefined }
                    ?.toString()
                    .orEmpty()
                    .ifEmpty { defaultContentTypeProvider?.invoke().orEmpty() }
                createBlobObject(blobCtor, bytes, mime)
            }
        })
    }

    private fun installXmlHttpRequest() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val xhrUploadCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: XMLHttpRequestUpload")
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.JavaException("TypeError", "Illegal constructor: XMLHttpRequestUpload")
            override fun name(): String = "XMLHttpRequestUpload"
        }

        val xhrCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val inst = GenericObject(this, jsGlobal)
                val uploadObj = GenericObject(xhrUploadCtor, jsGlobal)
                events.attachEventTargetMethods(uploadObj, uploadObj)
                for (evtName in listOf("onloadstart", "onprogress", "onload", "onloadend", "onerror", "onabort")) {
                    uploadObj.setHidden(evtName, Null)
                }

                var method = "GET"
                var url = ""
                var asyncFlag = true
                var readyState = 0
                var status = 0
                var statusText = ""
                var responseUrl = ""
                var responseType = ""
                var responseBytes = ByteArray(0)
                var responseHeaders = emptyMap<String, String>()
                val requestHeaders = LinkedHashMap<String, String>()
                var aborted = false
                var uploadInFlight = false
                var uploadTotal = 0
                var parsedResponseDocument: BaseObject? = null
                var cachedBlobResponse: BaseObject? = null

                events.attachEventTargetMethods(inst, inst)
                for (evtName in listOf("onreadystatechange", "onloadstart", "onprogress", "onload", "onerror", "onabort", "onloadend")) {
                    inst.setHidden(evtName, Null)
                }

                fun updateReadyState(next: Int) {
                    readyState = next
                    events.dispatchSimpleEvent(inst, "readystatechange", bubbles = false, cancelable = false)
                }

                fun dispatchProgress(target: Any, type: String, loaded: Int, total: Int) {
                    events.dispatchSimpleEvent(target, type, bubbles = false, cancelable = false) { ev ->
                        ev.set("lengthComputable", jsGlobal.wrap(total > 0))
                        ev.set("loaded", jsGlobal.wrap(loaded.toDouble()))
                        ev.set("total", jsGlobal.wrap(total.toDouble()))
                    }
                }

                fun parseResponseDocument(requireDocContentType: Boolean): BaseObject {
                    if (readyState != 4 || responseBytes.isEmpty()) return Null
                    parsedResponseDocument?.let { return it }
                    val ct = responseHeaders["content-type"]?.lowercase().orEmpty()
                    val isXml = ct.contains("xml") && !ct.contains("text/html")
                    val isHtmlOrXmlCt = ct.isEmpty() || ct.contains("html") || isXml
                    if (requireDocContentType && !isHtmlOrXmlCt) return Null
                    val text = responseBytes.decodeToString()
                    val options = if (isXml) WebDomHtmlParser.XML_OPTIONS else WebDomHtmlParser.HTML_OPTIONS
                    val parsedDoc = WebDomHtmlParser.toWebDomDocument(
                        DomHandler.parseDocument(text, options),
                        url = responseUrl.ifEmpty { engine.document.url },
                        allowStorage = engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true),
                        xmlMode = isXml
                    )
                    return registry.wrapNode(parsedDoc).also { parsedResponseDocument = it }
                }

                inst.defineProperty("upload", fn("get_upload") { _, _ -> uploadObj }, jsGlobal.NOOP)
                var withCredentialsFlag = false
                inst.defineProperty("withCredentials", fn("get_wc") { _, _ -> jsGlobal.wrap(withCredentialsFlag) },
                    fn("set_wc") { _, p -> withCredentialsFlag = p.getOrNull(0)?.toBool() ?: false; Undefined })
                inst.defineProperty("readyState", fn("get_rs") { _, _ -> jsGlobal.wrap(readyState.toDouble()) }, jsGlobal.NOOP)
                inst.defineProperty("status", fn("get_st") { _, _ -> jsGlobal.wrap(status.toDouble()) }, jsGlobal.NOOP)
                inst.defineProperty("statusText", fn("get_stt") { _, _ -> jsGlobal.wrap(statusText) }, jsGlobal.NOOP)
                inst.defineProperty("responseURL", fn("get_rurl") { _, _ -> jsGlobal.wrap(responseUrl) }, jsGlobal.NOOP)
                inst.defineProperty("responseText", fn("get_rt") { _, _ -> jsGlobal.wrap(responseBytes.decodeToString()) }, jsGlobal.NOOP)
                inst.defineProperty("responseXML", fn("get_rxml") { _, _ ->
                    if (responseType.isNotEmpty() && responseType != "document") return@fn Null
                    parseResponseDocument(requireDocContentType = responseType.isEmpty())
                }, jsGlobal.NOOP)
                inst.defineProperty("responseType", fn("get_rtype") { _, _ -> jsGlobal.wrap(responseType) },
                    fn("set_rtype") { _, p ->
                        val next = p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase().orEmpty()
                        if (next in setOf("", "text", "arraybuffer", "blob", "document", "json")) {
                            responseType = next
                        }
                        Undefined
                    })
                inst.defineProperty("response", fn("get_resp") { _, _ ->
                    when (responseType) {
                        "arraybuffer" -> createArrayBufferFromBytes(responseBytes)
                        "blob" -> cachedBlobResponse ?: createBlobObject(
                            blobCtor,
                            responseBytes,
                            responseHeaders["content-type"]?.lowercase().orEmpty()
                        ).also { cachedBlobResponse = it }
                        "document" -> parseResponseDocument(requireDocContentType = false)
                        "json" -> {
                            val jsonMod = jsGlobal.get("JSON")
                            val parseFn = jsonMod.get("parse") as? BaseFunction
                            try {
                                parseFn?.call(jsonMod, jsGlobal.wrap(responseBytes.decodeToString())) ?: Null
                            } catch (t: Throwable) {
                                onConsoleLog("warn", "XHR JSON parse failed: ${t.message}")
                                Null
                            }
                        }
                        else -> jsGlobal.wrap(responseBytes.decodeToString())
                    }
                }, jsGlobal.NOOP)

                inst.setHidden("open", fn("open") { _, p ->
                    method = p.getOrNull(0)?.toString()?.uppercase() ?: "GET"
                    url = p.getOrNull(1)?.toString().orEmpty()
                    asyncFlag = p.getOrNull(2)?.takeIf { it !== Undefined }?.toBool() ?: true
                    aborted = false
                    uploadInFlight = false
                    uploadTotal = 0
                    parsedResponseDocument = null
                    cachedBlobResponse = null
                    updateReadyState(1)
                    Undefined
                })
                inst.setHidden("setRequestHeader", fn("setRequestHeader") { _, p ->
                    val k = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
                    val v = p.getOrNull(1)?.toString().orEmpty()
                    if (k.isNotEmpty()) requestHeaders[k] = v
                    Undefined
                })
                inst.setHidden("abort", fn("abort") { _, _ ->
                    aborted = true
                    readyState = 0
                    parsedResponseDocument = null
                    cachedBlobResponse = null
                    if (uploadInFlight) {
                        uploadInFlight = false
                        dispatchProgress(uploadObj, "abort", 0, uploadTotal)
                        dispatchProgress(uploadObj, "loadend", 0, uploadTotal)
                    }
                    events.dispatchSimpleEvent(inst, "abort", bubbles = false, cancelable = false)
                    events.dispatchSimpleEvent(inst, "loadend", bubbles = false, cancelable = false)
                    Undefined
                })
                inst.setHidden("getResponseHeader", fn("getResponseHeader") { _, p ->
                    val k = p.getOrNull(0)?.toString()?.lowercase().orEmpty()
                    responseHeaders[k]?.let { jsGlobal.wrap(it) } ?: Null
                })
                inst.setHidden("getAllResponseHeaders", fn("getAllResponseHeaders") { _, _ ->
                    jsGlobal.wrap(responseHeaders.entries.joinToString("\r\n") { "${it.key}: ${it.value}" })
                })
                inst.setHidden("send", fn("send") { _, p ->
                    val bodyArg = p.getOrNull(0)
                    val effectiveXhrHeaders = LinkedHashMap(requestHeaders)
                    val bodyBytes = serializeBodyObject(bodyArg, effectiveXhrHeaders)
                    val corsXhrHeaders = LinkedHashMap(effectiveXhrHeaders)
                    parsedResponseDocument = null
                    cachedBlobResponse = null

                    fun executeLoad() {
                        if (aborted) return
                        val hasUploadBody = bodyBytes != null && bodyBytes.isNotEmpty()
                        if (hasUploadBody) {
                            uploadInFlight = true
                            uploadTotal = bodyBytes!!.size
                            dispatchProgress(uploadObj, "loadstart", 0, uploadTotal)
                            if (aborted) return
                        }
                        try {
                            val resolvedTargetUrl = engine.resourceLoader.resolveUrl(url, engine.document.url)
                            val csp = securityEngine
                            if (csp != null && !csp.allowsResource("connect-src", resolvedTargetUrl)) {
                                throw IllegalStateException("Blocked XHR to '$resolvedTargetUrl' by Content-Security-Policy (connect-src)")
                            }
                            val isHttpTarget = resolvedTargetUrl.startsWith("http://", ignoreCase = true) ||
                                resolvedTargetUrl.startsWith("https://", ignoreCase = true)
                            val requestOrigin = parseUriPartsOrigin()
                            val isCrossOriginUrl = isHttpTarget && WebCorsPolicyEvaluator.isCrossOrigin(requestOrigin, resolvedTargetUrl)
                            val isCrossOriginHttp = corsEnabled && isCrossOriginUrl
                            val withCreds = inst.get("withCredentials", Scopable.OR_NULL)?.toBool() == true
                            val credsMode = if (withCreds) WebCorsPolicyEvaluator.CredentialsMode.INCLUDE else WebCorsPolicyEvaluator.CredentialsMode.SAME_ORIGIN
                            if (isCrossOriginHttp && WebCorsPolicyEvaluator.requiresPreflight(method, corsXhrHeaders)) {
                                val preflightHeaders = WebCorsPolicyEvaluator.buildPreflightHeaders(requestOrigin, method, corsXhrHeaders)
                                jsGlobal.checkExecutionBudget(force = true)
                                val preflightRes = engine.resourceLoader.loadSync(
                                    rawUrl = resolvedTargetUrl,
                                    baseUrl = engine.document.url,
                                    method = "OPTIONS",
                                    headers = preflightHeaders,
                                    bodyBytes = null,
                                    timeoutMs = WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
                                )
                                val preflightEval = WebCorsPolicyEvaluator.evaluatePreflightResponse(
                                    requestOrigin = requestOrigin,
                                    method = method,
                                    requestHeaders = corsXhrHeaders,
                                    credentialsMode = credsMode,
                                    preflightStatus = preflightRes.status,
                                    responseHeaders = preflightRes.headers
                                )
                                if (!preflightEval.allowed) {
                                    throw IllegalStateException(preflightEval.errorReason ?: "CORS preflight failed for '$resolvedTargetUrl'")
                                }
                            }
                            if (isHttpTarget &&
                                requestOrigin != "null" &&
                                (isCrossOriginHttp || (method != "GET" && method != "HEAD")) &&
                                effectiveXhrHeaders.keys.none { it.equals("origin", ignoreCase = true) }
                            ) {
                                effectiveXhrHeaders["Origin"] = requestOrigin
                            }
                            if (isHttpTarget && effectiveXhrHeaders.keys.none { it.equals("referer", ignoreCase = true) }) {
                                computeDefaultRefererHeader(
                                    docUrl = engine.document.url,
                                    targetUrl = resolvedTargetUrl,
                                    isCrossOrigin = isCrossOriginUrl,
                                    requestOrigin = requestOrigin
                                )?.let { referer ->
                                    effectiveXhrHeaders["Referer"] = referer
                                }
                            }
                            val startMs = nowMsProvider?.invoke() ?: 0.0
                            jsGlobal.checkExecutionBudget(force = true)
                            val res: WebResourceResult = engine.resourceLoader.loadSync(
                                rawUrl = resolvedTargetUrl,
                                baseUrl = engine.document.url,
                                method = method,
                                headers = effectiveXhrHeaders,
                                bodyBytes = bodyBytes,
                                timeoutMs = WebResourceLoader.DEFAULT_SUBRESOURCE_TIMEOUT_MS
                            )
                            val endMs = nowMsProvider?.invoke() ?: startMs
                            if (isCrossOriginHttp) {
                                val corsEval = WebCorsPolicyEvaluator.evaluateResponse(
                                    requestOrigin = requestOrigin,
                                    targetUrl = resolvedTargetUrl,
                                    method = method,
                                    requestHeaders = corsXhrHeaders,
                                    mode = WebCorsPolicyEvaluator.RequestMode.CORS,
                                    credentialsMode = credsMode,
                                    responseStatus = res.status,
                                    responseHeaders = res.headers
                                )
                                if (!corsEval.allowed) {
                                    throw IllegalStateException(corsEval.errorReason ?: "Blocked XHR by CORS policy for '$resolvedTargetUrl'")
                                }
                                responseHeaders = corsEval.exposedHeaders
                            } else {
                                responseHeaders = res.headers
                            }
                            resourceTimingRecorder?.invoke(res.url, "xmlhttprequest", startMs, endMs, res.bytes.size.toLong(), res.status)
                            if (aborted) return
                            if (uploadInFlight) {
                                uploadInFlight = false
                                dispatchProgress(uploadObj, "progress", uploadTotal, uploadTotal)
                                dispatchProgress(uploadObj, "load", uploadTotal, uploadTotal)
                                dispatchProgress(uploadObj, "loadend", uploadTotal, uploadTotal)
                            }
                            responseUrl = res.url
                            status = res.status
                            statusText = res.statusText
                            responseBytes = res.bytes
                            if (netDiagCount < 64 && (status !in 200..299 || method == "POST" || (isCrossOriginHttp && responseBytes.size >= 4096))) {
                                netDiagCount++
                                val diagSuffix = buildNetDiagSuffix(status, bodyBytes, responseBytes, bodyArg, effectiveXhrHeaders, res.headers)
                                val urlLimit = if (status >= 400) 1400 else 140
                                onConsoleLog(
                                    "info",
                                    "[NetDiag] xhr-ok method=$method status=$status reqBytes=${bodyBytes?.size ?: 0} bytes=${responseBytes.size} ct=${res.mimeType.take(40)} url=${responseUrl.take(urlLimit)}$diagSuffix"
                                )
                            }
                            updateReadyState(2)
                            updateReadyState(3)
                            updateReadyState(4)
                            dispatchProgress(inst, "progress", responseBytes.size, responseBytes.size)
                            dispatchProgress(inst, "load", responseBytes.size, responseBytes.size)
                            dispatchProgress(inst, "loadend", responseBytes.size, responseBytes.size)
                        } catch (t: Throwable) {
                            if (t is NjsExecutionBudgetExceededException) throw t
                            if (netDiagCount < 64) {
                                netDiagCount++
                                onConsoleLog("warn", "[NetDiag] xhr-fail method=$method url=${url.take(140)} err=${t.message}")
                            }
                            onConsoleLog("error", "XHR request failed ($url): ${t.message}")
                            if (uploadInFlight) {
                                uploadInFlight = false
                                dispatchProgress(uploadObj, "error", 0, uploadTotal)
                                dispatchProgress(uploadObj, "loadend", 0, uploadTotal)
                            }
                            status = 0
                            updateReadyState(4)
                            events.dispatchSimpleEvent(inst, "error", bubbles = false, cancelable = false)
                            events.dispatchSimpleEvent(inst, "loadend", bubbles = false, cancelable = false)
                        }
                    }

                    if (asyncFlag) {
                        scheduler.queueMicrotask { executeLoad() }
                    } else {
                        executeLoad()
                    }
                    Undefined
                })
                return inst
            }
            override fun name(): String = "XMLHttpRequest"
        }

        windowObj.setHidden("XMLHttpRequestUpload", xhrUploadCtor)
        jsGlobal.setHidden("XMLHttpRequestUpload", xhrUploadCtor)
        windowObj.setHidden("XMLHttpRequest", xhrCtor)
        jsGlobal.setHidden("XMLHttpRequest", xhrCtor)
    }

    private fun installGenericUiBridgeAndPostMessage() {
        val capsObj = GenericObject(jsGlobal).apply {
            set("engineName", jsGlobal.wrap("Alien+NJS"))
            for ((featureKey, enabled) in engine.capabilities.enabledFeatures) {
                set(featureKey, jsGlobal.wrap(enabled))
            }
        }

        genericUiObj = GenericObject(jsGlobal)
        genericUiObj.setHidden("capabilities", capsObj)
        genericUiObj.setHidden("onMessage", Null)
        genericUiObj.setHidden("registerCommunicationFunction", fn("registerCommunicationFunction") { _, params ->
            val name = params.getOrNull(0)?.toString()?.trim().orEmpty()
            val callback = params.getOrNull(1) as? BaseFunction
            if (name.isNotEmpty() && callback != null) {
                guestBridgeFunctions[name] = callback
            }
            Undefined
        })
        genericUiObj.setHidden("unregisterCommunicationFunction", fn("unregisterCommunicationFunction") { _, params ->
            val name = params.getOrNull(0)?.toString()?.trim().orEmpty()
            if (name.isNotEmpty()) guestBridgeFunctions.remove(name)
            Undefined
        })
        genericUiObj.setHidden("postMessage", fn("postMessage") { _, params ->
            val msg = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            onPostMessageToHost(msg)
            Undefined
        })
        genericUiObj.setHidden("callCommunicationFunction", fn("callCommunicationFunction") { _, params ->
            val name = params.getOrNull(0)?.toString()?.trim().orEmpty()
            val payload = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
            val cb = params.getOrNull(2) as? BaseFunction
            val resStr = if (name.isNotEmpty()) onHostBridgeCall(name, payload) else ""
            val wrapped = jsGlobal.wrap(resStr)
            if (cb != null) {
                cb.call(genericUiObj, wrapped)
            }
            wrapped
        })

        windowObj.setHidden("genericUi", genericUiObj)
        jsGlobal.setHidden("genericUi", genericUiObj)

        val postMessageFn = fn("postMessage") { _this, params ->
            val data = params.getOrNull(0) ?: Undefined
            val origin = parseUriPartsOrigin()
            val arg1 = params.getOrNull(1)
            val targetOrigin = when {
                arg1 == null || arg1 === Undefined -> "*"
                arg1 is GenericObject && arg1 !is com.nexustools.njs.runtime.JSString.Instance ->
                    arg1.get("targetOrigin", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "*"
                else -> arg1.toString()
            }
            val matched = securityEngine?.originMatchesTarget(origin, targetOrigin, origin)
                ?: (targetOrigin == "*" || targetOrigin == "/" || WebCorsPolicyEvaluator.normalizeOrigin(targetOrigin) == origin)
            if (!matched) {
                onConsoleLog("warn", "Failed to execute 'postMessage': target origin '$targetOrigin' does not match recipient origin '$origin'.")
                return@fn Undefined
            }
            scheduler.queueMicrotask {
                val targetWin = if (_this is GenericObject && _this !== Undefined && _this !== Null) _this else windowObj
                events.dispatchSimpleEvent(
                    targetWin,
                    "message",
                    bubbles = false,
                    cancelable = false,
                    extraProps = { ev ->
                        ev.set("data", data)
                        ev.set("origin", jsGlobal.wrap(origin))
                        ev.set("source", windowObj)
                    }
                )
            }
            Undefined
        }
        windowObj.setHidden("postMessage", postMessageFn)
        jsGlobal.setHidden("postMessage", postMessageFn)

        val inspectPaintFn = fn("__genericuiInspectPaintAt") { _, params ->
            val x = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
            val y = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
            jsGlobal.wrap(engine.inspectPaintPathAt(x, y))
        }
        windowObj.setHidden("__genericuiInspectPaintAt", inspectPaintFn)
        jsGlobal.setHidden("__genericuiInspectPaintAt", inspectPaintFn)
    }

    private fun buildNetDiagSuffix(
        status: Int,
        reqBytes: ByteArray?,
        respBytes: ByteArray,
        reqBodyObj: BaseObject? = null,
        reqHeaders: Map<String, String>? = null,
        respHeaders: Map<String, String>? = null
    ): String {
        val sb = StringBuilder()
        if (respBytes.size in 1..64) {
            sb.append(" hex=").append(formatHexPreview(respBytes))
        }
        if (status >= 400) {
            if (reqBytes != null && reqBytes.isNotEmpty()) {
                sb.append(" reqPreview=").append(sanitizeDiagPreview(reqBytes, 48))
            }
            if (respBytes.isNotEmpty()) {
                sb.append(" respPreview=").append(sanitizeDiagPreview(respBytes, 120))
            }
            if (reqBodyObj != null && reqBodyObj !== Undefined && reqBodyObj !== Null &&
                reqBytes != null && reqBytes.decodeToString().startsWith("[object ")
            ) {
                val ctorObj = reqBodyObj.get("constructor", Scopable.OR_NULL)
                val ctorName = if (ctorObj === jsGlobal.Object) {
                    "Object"
                } else {
                    ctorObj?.get("name", Scopable.OR_NULL)
                        ?.takeIf { it !== Undefined && it !== Null }
                        ?.toString()
                        ?.takeIf { it.isNotEmpty() && it != "function" }
                        ?: (ctorObj as? BaseFunction)?.name()?.takeIf { it.isNotEmpty() && it != "function" }
                        ?: reqBodyObj::class.simpleName
                }
                val bodyKeys = (reqBodyObj as? GenericObject)?.keys()?.take(8)?.joinToString(",")
                    ?: "<non-generic>"
                sb.append(" bodyCtor=").append(ctorName).append(" bodyKeys=").append(bodyKeys)
            }
            if (!reqHeaders.isNullOrEmpty()) {
                val sensitiveKeys = setOf("cookie", "authorization", "proxy-authorization", "x-api-key")
                val joined = reqHeaders.entries.joinToString(";") { (k, v) ->
                    val safeVal = if (k.trim().lowercase() in sensitiveKeys) "<redacted>" else v
                    "$k=$safeVal"
                }
                sb.append(" reqHdrs=").append(sanitizeDiagString(joined, 180))
            }
            if (!respHeaders.isNullOrEmpty()) {
                val joinedResp = respHeaders.entries
                    .filterNot { it.key.trim().equals("set-cookie", ignoreCase = true) }
                    .joinToString(";") { (k, v) -> "$k=$v" }
                if (joinedResp.isNotEmpty()) {
                    sb.append(" respHdrs=").append(sanitizeDiagString(joinedResp, 180))
                }
            }
        } else if (status == 204 && reqBytes != null && reqBytes.isNotEmpty() && reqBytes.size <= 4096) {
            sb.append(" reqPreview=").append(sanitizeDiagPreview(reqBytes, 240))
        }
        return sb.toString()
    }

    private fun sanitizeDiagPreview(bytes: ByteArray, maxChars: Int): String {
        if (bytes.isEmpty() || maxChars <= 0) return ""
        val slice = if (bytes.size > maxChars * 4) bytes.copyOfRange(0, maxChars * 4) else bytes
        return sanitizeDiagString(slice.decodeToString(), maxChars)
    }

    private fun sanitizeDiagString(raw: String, maxChars: Int): String {
        if (raw.isEmpty() || maxChars <= 0) return ""
        val sb = StringBuilder(minOf(raw.length, maxChars))
        for (ch in raw) {
            if (sb.length >= maxChars) break
            when {
                ch.code in 0x20..0x7E -> sb.append(ch)
                ch == '\r' || ch == '\n' || ch == '\t' -> sb.append(' ')
                !ch.isISOControl() -> sb.append(ch)
                else -> sb.append('.')
            }
        }
        return sb.toString()
    }

    private fun formatHexPreview(bytes: ByteArray): String {
        val digits = "0123456789abcdef"
        return buildString(bytes.size * 2) {
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                append(digits[v ushr 4])
                append(digits[v and 0x0F])
            }
        }
    }

    private fun parseUriPartsOrigin(): String {
        val url = engine.document.url
        val scheme = url.substringBefore("://", "")
        if (scheme == "http" || scheme == "https") {
            val rest = url.substringAfter("://")
            val authority = rest.substringBefore('/')
            return "$scheme://$authority"
        }
        return "null"
    }

    private fun installIframeBindings() {
        registry.iframeBindHook = { iframeEl, jsObj ->
            // Pre-initialize own properties so `"contentDocument" in iframe` is strictly true
            if (!jsObj.hasOwnProperty("contentDocument")) {
                jsObj.set("contentDocument", Null)
            }
            if (!jsObj.hasOwnProperty("contentWindow")) {
                jsObj.set("contentWindow", Null)
            }
            jsObj.defineProperty("srcdoc",
                fn("get_srcdoc") { _, _ -> jsGlobal.wrap(iframeEl.getAttribute("srcdoc").orEmpty()) },
                fn("set_srcdoc") { _, p ->
                    val v = p.getOrNull(0)?.toString().orEmpty()
                    iframeEl.setAttribute("srcdoc", v)
                    reloadIframeElement(iframeEl, jsObj, activeIframeShouldStop ?: { false })
                    Undefined
                }
            )
            jsObj.defineProperty("src",
                fn("get_src") { _, _ -> jsGlobal.wrap(iframeEl.getAttribute("src").orEmpty()) },
                fn("set_src") { _, p ->
                    val v = p.getOrNull(0)?.toString().orEmpty()
                    iframeEl.setAttribute("src", v)
                    reloadIframeElement(iframeEl, jsObj, activeIframeShouldStop ?: { false })
                    Undefined
                }
            )
            if (iframeEl.hasAttribute("srcdoc") || iframeEl.hasAttribute("src")) {
                reloadIframeElement(iframeEl, jsObj, activeIframeShouldStop ?: { false })
            }
        }
    }

    private fun reloadIframeElement(
        iframeEl: WebDomElement,
        jsObj: GenericObject,
        shouldStop: () -> Boolean = { false }
    ) {
        if (shouldStop()) return
        if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_IFRAMES, true)) {
            jsObj.set("contentDocument", Null)
            jsObj.set("contentWindow", Null)
            iframeStates[iframeEl] = null to null
            return
        }
        val srcdoc = iframeEl.getAttribute("srcdoc")
        val src = iframeEl.getAttribute("src")?.trim()
        val hasSandbox = iframeEl.hasAttribute("sandbox")
        val sandboxPolicy = if (hasSandbox) {
            securityEngine?.parseSandboxFlags(iframeEl.getAttribute("sandbox"))
        } else null
        val allowIframeScripts = sandboxPolicy?.allowScripts ?: true
        val allowIframeStorage = if (sandboxPolicy != null && !sandboxPolicy.allowSameOrigin) {
            false
        } else {
            engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_STORAGE, true)
        }
        val htmlText: String
        val docUrl: String
        if (srcdoc != null) {
            htmlText = srcdoc
            docUrl = "about:srcdoc"
        } else if (!src.isNullOrEmpty() && !src.startsWith("about:", ignoreCase = true) && !src.startsWith("javascript:", ignoreCase = true)) {
            val resolvedSrc = engine.resourceLoader.resolveUrl(src, engine.document.url)
            if (securityEngine != null && !securityEngine!!.allowsResource("frame-src", resolvedSrc)) {
                onConsoleLog("warn", "Blocked <iframe> src '$resolvedSrc' by Content-Security-Policy (frame-src)")
                htmlText = "<html><body></body></html>"
                docUrl = "about:blank"
            } else if (resolvedSrc == engine.document.url && engine.document.url != "about:blank") {
                onConsoleLog("warn", "Blocked recursive self-referential <iframe> src '$resolvedSrc'")
                htmlText = "<html><body></body></html>"
                docUrl = "about:blank"
            } else {
                if (shouldStop()) return
                val res = engine.resourceLoader.loadSubresourceSync(resolvedSrc, engine.document.url, timeoutMs = 2_000L)
                if (shouldStop()) return
                if (!res.ok) {
                    onConsoleLog("warn", "Failed loading iframe src '$src': ${res.status} ${res.statusText}")
                }
                htmlText = if (res.ok) res.decodeUtf8Text() else "<html><body></body></html>"
                docUrl = res.url
            }
        } else {
            htmlText = "<html><head></head><body></body></html>"
            docUrl = "about:blank"
        }

        if (shouldStop()) return
        val subDoc = WebDomHtmlParser.toWebDomDocument(
            DomHandler.parseDocument(htmlText, WebDomHtmlParser.HTML_OPTIONS),
            url = docUrl,
            allowStorage = allowIframeStorage
        )
        val subGlobal = Global(RuntimeCompiler(RuntimeCompiler.compilationCache)).apply { initStandards() }
        val parentDeadlineCheck = jsGlobal.executionDeadlineCheck
        val activeIframeDeadlineCheck: () -> Boolean = {
            shouldStop() || (parentDeadlineCheck?.invoke() == true)
        }
        subGlobal.executionDeadlineCheck = activeIframeDeadlineCheck
        val subScheduler = NjsEventScheduler().also { subSched ->
            subSched.onError = { t -> onConsoleLog("error", "Iframe script error: ${t.message}") }
        }
        NjsEs6Polyfills.install(subGlobal, subScheduler)
        val subEvents = NjsDomEventSystem(subGlobal, subScheduler)
        val subWin: GenericObject = subGlobal
        subEvents.windowObject = subWin
        subEvents.attachEventTargetMethods(subWin, subWin)
        subEvents.installConstructors()
        subWin.setHidden("window", subWin)
        subWin.setHidden("self", subWin)
        subWin.setHidden("globalThis", subWin)
        subWin.setHidden("parent", windowObj)
        subWin.setHidden("top", windowObj)
        subWin.setHidden("postMessage", object : AbstractFunction(subGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject {
                val message = if (params.isNotEmpty()) params[0] else Undefined
                val targetOrigin = if (params.size > 1 && params[1] !== Undefined) params[1].toString() else "*"
                val targetUrl = docUrl
                val targetOriginResolved = if (targetUrl.startsWith("http://") || targetUrl.startsWith("https://")) {
                    val schemeEnd = targetUrl.indexOf("://")
                    val pathStart = targetUrl.indexOf('/', schemeEnd + 3)
                    if (pathStart >= 0) targetUrl.substring(0, pathStart) else targetUrl
                } else {
                    "null"
                }
                if (targetOrigin != "*" && targetOrigin != "/" && targetOrigin != targetOriginResolved) {
                    return Undefined
                }
                val sourceOrigin = run {
                    val u = engine.document.url
                    if (u.startsWith("http://") || u.startsWith("https://")) {
                        val schemeEnd = u.indexOf("://")
                        val pathStart = u.indexOf('/', schemeEnd + 3)
                        if (pathStart >= 0) u.substring(0, pathStart) else u
                    } else {
                        "null"
                    }
                }
                subScheduler.queueMicrotask {
                    val evt = subEvents.createSimpleEvent("message", bubbles = false, cancelable = false)
                    evt.set("data", message)
                    evt.set("origin", subGlobal.wrap(sourceOrigin))
                    evt.set("source", windowObj)
                    subEvents.dispatchEventObject(subWin, evt)
                }
                return Undefined
            }
            override fun name(): String = "Window_postMessage"
        })

        val attrW = parseIframePixelAttr(iframeEl.getAttribute("width"))
        val attrH = parseIframePixelAttr(iframeEl.getAttribute("height"))
        val subEngine = WebAlienDocumentEngine(
            initialWidth = attrW ?: 300,
            initialHeight = attrH ?: 150,
            capabilities = engine.capabilities,
            allowFileAccess = engine.resourceLoader.allowFileAccess
        ).also {
            it.prefersDarkColorScheme = engine.prefersDarkColorScheme
            it.scriptingEnabled = allowIframeScripts && engine.scriptingEnabled
            it.resourceLoader.isAbortedProvider = {
                shouldStop() || (engine.resourceLoader.isAbortedProvider?.invoke() == true)
            }
            it.onExecutionBudgetCheck = {
                engine.onExecutionBudgetCheck?.invoke()
                if (subGlobal.executionDeadlineCheck != null) {
                    subGlobal.checkExecutionBudget()
                }
            }
        }
        subEngine.resourceLoader.beginSubresourceSession(budgetMs = 1_500L)
        try {
            subEngine.replaceDocument(subDoc)
            engine.attachIframeSubEngine(iframeEl, subEngine)
            val subRegistry = NjsDomNodeRegistry(subGlobal, subEngine, subEvents).also {
                it.windowObject = subWin
                it.installConstructors()
            }
            val docWrapper = subRegistry.wrapNode(subDoc)
            subWin.setHidden("document", docWrapper)

            // Expose host-visible contentDocument / contentWindow cleanly
            val hostSubDocWrapper = registry.wrapNode(subDoc)
            jsObj.set("contentDocument", hostSubDocWrapper)
            jsObj.set("contentWindow", subWin)
            iframeStates[iframeEl] = hostSubDocWrapper to subWin

            // Execute inline scripts inside srcdoc/iframe sequentially
            fun collectScripts(node: WebDomElement, out: MutableList<WebDomElement>) {
                if (node.lowerTagName == "script") out.add(node)
                for (c in node.children) collectScripts(c, out)
            }
            val scripts = ArrayList<WebDomElement>()
            subDoc.documentElement?.let { collectScripts(it, scripts) }
            for (sc in scripts) {
                if (!allowIframeScripts || shouldStop()) break
                val sType = sc.getAttribute("type")?.trim()?.lowercase().orEmpty()
                if (sType.isNotEmpty() && sType != "text/javascript" && sType != "application/javascript") continue
                val prevCompileDeadline = Global.activeCompileDeadlineCheck
                Global.activeCompileDeadlineCheck = activeIframeDeadlineCheck
                try {
                    val code = NjsEs6Preprocessor.preprocess(sc.textContent, deadlineCheck = activeIframeDeadlineCheck)
                    if (shouldStop()) break
                    if (code.isNotBlank()) {
                        val s = Scope(subGlobal)
                        val compiled = NjsCompileSync.withLock {
                            subGlobal.compiler?.compile(code, docUrl, false)
                        }
                        compiled?.exec(subGlobal, s)
                        if (!shouldStop()) {
                            subScheduler.flushReadyTimersAndPump(
                                maxTimers = 32,
                                budgetMs = 500L,
                                shouldYield = activeIframeDeadlineCheck
                            )
                        }
                    }
                } catch (_: NjsExecutionBudgetExceededException) {
                    onConsoleLog("warn", "Iframe script execution budget exceeded")
                    break
                } catch (t: Throwable) {
                    if (NjsEventScheduler.isBudgetExceeded(t)) {
                        onConsoleLog("warn", "Iframe script execution budget exceeded")
                        break
                    }
                    onConsoleLog("error", "Iframe script execution error: ${t.message}")
                } finally {
                    Global.activeCompileDeadlineCheck = prevCompileDeadline
                }
            }
            if (!shouldStop()) {
                try {
                    subEngine.ensureLayoutSynced()
                    if (!shouldStop()) {
                        subEngine.renderAndConsumeDirtyTiles(fullFrame = true)
                    }
                } catch (t: Throwable) {
                    if (!NjsEventScheduler.isBudgetExceeded(t)) throw t
                    onConsoleLog("warn", "Iframe layout/render budget exceeded")
                }
            }
            engine.markDomTreeDirty()
            engine.markLayoutDirty()
            iframeEl.alienNode?.let { aNode ->
                if (aNode.bounds.width > 0 && aNode.bounds.height > 0) {
                    engine.session.repaintManager.markDirty(aNode.bounds, padPx = 4)
                } else {
                    engine.session.repaintManager.markFullViewportDirty()
                }
            } ?: engine.session.repaintManager.markFullViewportDirty()
            if (!shouldStop()) {
                scheduler.queueMicrotask {
                    events.dispatchSimpleEvent(iframeEl, "load", bubbles = false, cancelable = false)
                }
            }
        } finally {
            subEngine.resourceLoader.endSubresourceSession()
            subGlobal.executionDeadlineCheck = jsGlobal.executionDeadlineCheck
            subEngine.onExecutionBudgetCheck = engine.onExecutionBudgetCheck
            subEngine.resourceLoader.isAbortedProvider = { engine.resourceLoader.isAbortedProvider?.invoke() == true }
        }
    }

    private fun parseIframePixelAttr(raw: String?): Int? {
        val trimmed = raw?.trim()?.lowercase() ?: return null
        if (trimmed.isEmpty() || trimmed.endsWith("%")) return null
        val numStr = if (trimmed.endsWith("px")) trimmed.dropLast(2).trim() else trimmed
        return numStr.toIntOrNull()?.takeIf { it > 0 }
            ?: numStr.toFloatOrNull()?.toInt()?.takeIf { it > 0 }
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

    private fun resolvedPromise(value: BaseObject): BaseObject {
        val fnObj = fn("resolveImmediate") { _, execArgs ->
            val resolve = execArgs[0] as BaseFunction
            resolve.call(Undefined, value)
            Undefined
        }
        return jsGlobal.Promise.construct(fnObj)
    }

    private fun rejectedPromise(reason: BaseObject): BaseObject {
        val fnObj = fn("rejectImmediate") { _, execArgs ->
            val reject = execArgs[1] as BaseFunction
            reject.call(Undefined, reason)
            Undefined
        }
        return jsGlobal.Promise.construct(fnObj)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
