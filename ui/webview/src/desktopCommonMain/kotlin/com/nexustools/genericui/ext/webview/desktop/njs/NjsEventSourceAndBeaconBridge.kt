package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.res.DataUrlCodec
import com.nexustools.knode.KNode
import com.nexustools.knode.buffer.KNodeBuffer
import com.nexustools.knode.events.KNodeAbortController
import com.nexustools.knode.loop.KNodeEventLoop
import com.nexustools.knode.model.KNodeFetchRequestInit
import com.nexustools.knode.model.KNodeHttpRequestOptions
import com.nexustools.knode.model.KNodeHttpsRequestOptions
import com.nexustools.knode.modules.http.KNodeHttp
import com.nexustools.knode.modules.https.KNodeHttps
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Installs WHATWG Server-Sent Events (`EventSource`) and Beacon (`Navigator.prototype.sendBeacon`)
 * onto an NJS worker runtime.
 */
class NjsEventSourceAndBeaconBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val scheduler: NjsEventScheduler,
    private val events: NjsDomEventSystem,
    private val bomBridge: NjsBomApisBridge,
    private val windowObj: GenericObject = jsGlobal,
    var sseConnector: ((
        url: String,
        headers: Map<String, String>,
        withCredentials: Boolean,
        onOpen: () -> Unit,
        onChunk: (String) -> Unit,
        onCloseOrError: (fatal: Boolean, message: String?) -> Unit
    ) -> (() -> Unit))? = null,
    var beaconTransport: ((url: String, contentType: String?, bodyBytes: ByteArray) -> Boolean)? = null
) {
    companion object {
        const val CONNECTING = 0
        const val OPEN = 1
        const val CLOSED = 2
        const val BEACON_QUOTA_BYTES = 65_536
        private const val DEFAULT_RETRY_MS = 3_000L
        private const val BEACON_BOUNDARY = "----GenericUiBeaconBoundary7MA4YWxkTrZu0gW"
    }

    private sealed class InboundSseEvent(val state: EventSourceState, val generation: Long) {
        class Opened(state: EventSourceState, generation: Long) : InboundSseEvent(state, generation)
        class Chunk(state: EventSourceState, generation: Long, val text: String) : InboundSseEvent(state, generation)
        class Ended(state: EventSourceState, generation: Long, val fatal: Boolean, val message: String?) :
            InboundSseEvent(state, generation)
    }

    private inner class EventSourceState(
        val jsObj: GenericObject,
        val url: String,
        val origin: String,
        val withCredentials: Boolean
    ) {
        var readyState: Int = CONNECTING
        var onOpenFn: BaseObject = Null
        var onMessageFn: BaseObject = Null
        var onErrorFn: BaseObject = Null

        var reconnectTimeMs: Long = DEFAULT_RETRY_MS
        var lastEventId: String = ""
        var eventTypeBuffer: String = ""
        val dataLines = ArrayList<String>()
        var hasDataField: Boolean = false
        var lineBuffer = StringBuilder()
        var lastEndedWithCr: Boolean = false
        var firstChunkOfStream: Boolean = true

        var connectionGeneration: Long = 0L
        var activeCancel: (() -> Unit)? = null
        var reconnectTimerId: Int? = null

        fun resetParserForNewConnection() {
            eventTypeBuffer = ""
            dataLines.clear()
            hasDataField = false
            lineBuffer.clear()
            lastEndedWithCr = false
            firstChunkOfStream = true
        }

        fun close() {
            if (readyState == CLOSED) return
            readyState = CLOSED
            connectionGeneration++
            reconnectTimerId?.let { scheduler.clearTimer(it) }
            reconnectTimerId = null
            val cancelFn = activeCancel
            activeCancel = null
            cancelFn?.invoke()
            resetParserForNewConnection()
        }

        fun openConnection() {
            if (readyState == CLOSED) return
            readyState = CONNECTING
            val gen = ++connectionGeneration
            reconnectTimerId?.let { scheduler.clearTimer(it) }
            reconnectTimerId = null
            activeCancel?.invoke()
            activeCancel = null
            resetParserForNewConnection()

            val headers = LinkedHashMap<String, String>().apply {
                put("Accept", "text/event-stream")
                put("Cache-Control", "no-cache")
                if (lastEventId.isNotEmpty()) {
                    put("Last-Event-ID", lastEventId)
                }
            }

            val custom = sseConnector
            if (custom != null) {
                activeCancel = custom(
                    url,
                    headers,
                    withCredentials,
                    { enqueueInbound(InboundSseEvent.Opened(this, gen)) },
                    { chunk -> enqueueInbound(InboundSseEvent.Chunk(this, gen, chunk)) },
                    { fatal, msg -> enqueueInbound(InboundSseEvent.Ended(this, gen, fatal, msg)) }
                )
                return
            }

            if (DataUrlCodec.isDataUrl(url)) {
                val decoded = DataUrlCodec.decodeBytes(url)?.decodeToString()
                scheduler.queueMicrotask {
                    if (readyState == CLOSED || connectionGeneration != gen) return@queueMicrotask
                    if (decoded == null) {
                        handleEnded(gen, fatal = true, message = "Invalid data: URL for EventSource")
                    } else {
                        handleOpened(gen)
                        feedChunk(decoded)
                        handleEnded(gen, fatal = false, message = null)
                    }
                }
                return
            }

            if (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)) {
                activeCancel = openKNodeHttpStream(this, gen, headers)
                return
            }

            scheduler.queueMicrotask {
                if (readyState != CLOSED && connectionGeneration == gen) {
                    handleEnded(gen, fatal = true, message = "Unsupported EventSource URL scheme: $url")
                }
            }
        }

        fun handleOpened(gen: Long) {
            if (readyState == CLOSED || connectionGeneration != gen) return
            if (readyState != OPEN) {
                readyState = OPEN
                events.dispatchSimpleEvent(jsObj, "open", bubbles = false, cancelable = false)
            }
        }

        fun handleEnded(gen: Long, fatal: Boolean, message: String?) {
            if (readyState == CLOSED || connectionGeneration != gen) return
            activeCancel = null
            // Flush incomplete line if needed (without trailing blank line, pending event is discarded per spec)
            if (fatal) {
                readyState = CLOSED
                events.dispatchSimpleEvent(jsObj, "error", bubbles = false, cancelable = false)
                return
            }
            readyState = CONNECTING
            events.dispatchSimpleEvent(jsObj, "error", bubbles = false, cancelable = false)
            if (readyState == CLOSED) return
            val delay = reconnectTimeMs.coerceAtLeast(0L)
            reconnectTimerId = scheduler.setTimeout(delay.toDouble()) {
                reconnectTimerId = null
                if (readyState != CLOSED && connectionGeneration == gen) {
                    openConnection()
                }
            }
        }

        fun feedChunk(rawChunk: String) {
            if (readyState == CLOSED || rawChunk.isEmpty()) return
            var chunk = rawChunk
            if (firstChunkOfStream) {
                firstChunkOfStream = false
                if (chunk.startsWith("\uFEFF")) {
                    chunk = chunk.substring(1)
                }
            }
            var idx = 0
            if (lastEndedWithCr) {
                lastEndedWithCr = false
                if (chunk.isNotEmpty() && chunk[0] == '\n') {
                    idx = 1
                }
            }
            while (idx < chunk.length) {
                val ch = chunk[idx++]
                when (ch) {
                    '\r' -> {
                        processLine(lineBuffer.toString())
                        lineBuffer.clear()
                        if (idx < chunk.length && chunk[idx] == '\n') {
                            idx++
                        } else if (idx >= chunk.length) {
                            lastEndedWithCr = true
                        }
                    }
                    '\n' -> {
                        processLine(lineBuffer.toString())
                        lineBuffer.clear()
                    }
                    else -> lineBuffer.append(ch)
                }
            }
        }

        private fun processLine(line: String) {
            if (readyState == CLOSED) return
            if (line.isEmpty()) {
                dispatchParsedEvent()
                return
            }
            if (line.startsWith(':')) {
                return
            }
            val colonIdx = line.indexOf(':')
            val field: String
            val value: String
            if (colonIdx >= 0) {
                field = line.substring(0, colonIdx)
                val rawVal = line.substring(colonIdx + 1)
                value = if (rawVal.startsWith(' ')) rawVal.substring(1) else rawVal
            } else {
                field = line
                value = ""
            }
            when (field) {
                "event" -> eventTypeBuffer = value
                "data" -> {
                    hasDataField = true
                    dataLines.add(value)
                }
                "id" -> {
                    if ('\u0000' !in value) {
                        lastEventId = value
                    }
                }
                "retry" -> {
                    if (value.isNotEmpty() && value.all { it in '0'..'9' }) {
                        value.toLongOrNull()?.let { reconnectTimeMs = it }
                    }
                }
            }
        }

        private fun dispatchParsedEvent() {
            if (!hasDataField) {
                eventTypeBuffer = ""
                return
            }
            val payload = dataLines.joinToString("\n")
            val evType = eventTypeBuffer.ifEmpty { "message" }
            val evId = lastEventId
            hasDataField = false
            dataLines.clear()
            eventTypeBuffer = ""

            val msgCtor = jsGlobal.get("MessageEvent", Scopable.OR_NULL) as? BaseFunction
            val initDict = GenericObject(jsGlobal).apply {
                set("data", jsGlobal.wrap(payload))
                set("origin", jsGlobal.wrap(origin))
                set("lastEventId", jsGlobal.wrap(evId))
            }
            val evtObj = (msgCtor?.construct(jsGlobal.wrap(evType), initDict) as? GenericObject)
                ?: events.createSimpleEvent(evType, bubbles = false, cancelable = false).apply {
                    set("data", jsGlobal.wrap(payload))
                    set("origin", jsGlobal.wrap(origin))
                    set("lastEventId", jsGlobal.wrap(evId))
                }
            evtObj.set("source", Null)
            evtObj.set("ports", GenericArray(jsGlobal, jsGlobal.Array, emptyArray()))
            events.dispatchEventObject(jsObj, evtObj)
        }
    }

    private val lock = KNodePlatformLock()
    private val inboundEvents = ArrayDeque<InboundSseEvent>()
    private val eventSources = LinkedHashMap<BaseObject, EventSourceState>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var inFlightBeaconBytes: Int = 0
    private var beaconDiagCount: Int = 0

    private lateinit var eventSourceCtor: AbstractFunction

    fun install() {
        install(windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject)
    }

    fun install(navigatorObj: GenericObject?) {
        installEventSource()
        installSendBeacon(navigatorObj)
    }

    fun clearTransientState() {
        val snapshot = eventSources.values.toList()
        eventSources.clear()
        for (es in snapshot) {
            es.close()
        }
        lock.withLock {
            inboundEvents.clear()
            inFlightBeaconBytes = 0
            beaconDiagCount = 0
        }
    }

    fun dispose() {
        clearTransientState()
        ioScope.cancel()
    }

    fun activeEventSourceCount(): Int = eventSources.values.count { it.readyState != CLOSED }

    fun feedRawChunk(eventSourceJs: BaseObject, chunk: String, openIfConnecting: Boolean = true) {
        val state = eventSources[eventSourceJs] ?: return
        if (state.readyState == CLOSED) return
        if (openIfConnecting && state.readyState == CONNECTING) {
            state.handleOpened(state.connectionGeneration)
        }
        state.feedChunk(chunk)
    }

    fun feedRawChunkByUrl(urlContains: String, chunk: String, openIfConnecting: Boolean = true): Boolean {
        val match = eventSources.values.firstOrNull { it.url.contains(urlContains) && it.readyState != CLOSED }
            ?: return false
        if (openIfConnecting && match.readyState == CONNECTING) {
            match.handleOpened(match.connectionGeneration)
        }
        match.feedChunk(chunk)
        return true
    }

    fun simulateStreamEnd(eventSourceJs: BaseObject, fatal: Boolean = false, message: String? = null) {
        val state = eventSources[eventSourceJs] ?: return
        state.handleEnded(state.connectionGeneration, fatal, message)
    }

    fun pump(): Int {
        val batch = lock.withLock {
            if (inboundEvents.isEmpty()) emptyList()
            else {
                val list = inboundEvents.toList()
                inboundEvents.clear()
                list
            }
        }
        for (ev in batch) {
            when (ev) {
                is InboundSseEvent.Opened -> ev.state.handleOpened(ev.generation)
                is InboundSseEvent.Chunk -> {
                    if (ev.state.readyState == CONNECTING) {
                        ev.state.handleOpened(ev.generation)
                    }
                    ev.state.feedChunk(ev.text)
                }
                is InboundSseEvent.Ended -> ev.state.handleEnded(ev.generation, ev.fatal, ev.message)
            }
        }
        return batch.size
    }

    private fun enqueueInbound(ev: InboundSseEvent) {
        lock.withLock {
            inboundEvents.addLast(ev)
        }
    }

    private fun installEventSource() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        eventSourceCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
                (prototype() as? GenericObject)?.let { proto ->
                    proto.setHidden("CONNECTING", jsGlobal.wrap(CONNECTING.toDouble()))
                    proto.setHidden("OPEN", jsGlobal.wrap(OPEN.toDouble()))
                    proto.setHidden("CLOSED", jsGlobal.wrap(CLOSED.toDouble()))
                    (jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance)?.let { tagSym ->
                        proto.set(tagSym, jsGlobal.wrap("EventSource"))
                    }
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                val urlArg = params.getOrNull(0)
                if (urlArg == null || urlArg === Undefined) {
                    throw JSError.Thrown(createJsError("TypeError", "Failed to construct 'EventSource': 1 argument required"))
                }
                val rawUrl = urlArg.toString()
                val resolvedUrl = try {
                    engine.resourceLoader.resolveUrl(rawUrl, engine.document.url)
                } catch (t: Throwable) {
                    throw JSError.Thrown(createDomException(t.message ?: "Invalid URL '$rawUrl'", "SyntaxError"))
                }
                if (!resolvedUrl.startsWith("http://", ignoreCase = true) &&
                    !resolvedUrl.startsWith("https://", ignoreCase = true) &&
                    !resolvedUrl.startsWith("data:", ignoreCase = true)
                ) {
                    throw JSError.Thrown(createDomException("Unsupported EventSource URL '$resolvedUrl'", "SyntaxError"))
                }

                val initDict = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val withCredentials = initDict?.get("withCredentials", Scopable.OR_NULL)?.toBool() ?: false
                val origin = extractOrigin(resolvedUrl)

                val inst = GenericObject(this, jsGlobal)
                val state = EventSourceState(inst, resolvedUrl, origin, withCredentials)
                eventSources[inst] = state

                events.attachEventTargetMethods(inst, inst)
                inst.setHidden("CONNECTING", jsGlobal.wrap(CONNECTING.toDouble()))
                inst.setHidden("OPEN", jsGlobal.wrap(OPEN.toDouble()))
                inst.setHidden("CLOSED", jsGlobal.wrap(CLOSED.toDouble()))

                inst.defineProperty("url", fn("get_url") { _, _ -> jsGlobal.wrap(state.url) }, jsGlobal.NOOP)
                inst.defineProperty("withCredentials", fn("get_withCredentials") { _, _ -> jsGlobal.wrap(state.withCredentials) }, jsGlobal.NOOP)
                inst.defineProperty("readyState", fn("get_readyState") { _, _ -> jsGlobal.wrap(state.readyState.toDouble()) }, jsGlobal.NOOP)
                inst.defineProperty(
                    "onopen",
                    fn("get_onopen") { _, _ -> state.onOpenFn },
                    fn("set_onopen") { _, p -> state.onOpenFn = p.getOrNull(0) ?: Null; Undefined }
                )
                inst.defineProperty(
                    "onmessage",
                    fn("get_onmessage") { _, _ -> state.onMessageFn },
                    fn("set_onmessage") { _, p -> state.onMessageFn = p.getOrNull(0) ?: Null; Undefined }
                )
                inst.defineProperty(
                    "onerror",
                    fn("get_onerror") { _, _ -> state.onErrorFn },
                    fn("set_onerror") { _, p -> state.onErrorFn = p.getOrNull(0) ?: Null; Undefined }
                )
                inst.setHidden("close", fn("close") { _, _ ->
                    state.close()
                    Undefined
                })

                state.openConnection()
                return inst
            }

            override fun name(): String = "EventSource"
        }.apply {
            setHidden("CONNECTING", jsGlobal.wrap(CONNECTING.toDouble()))
            setHidden("OPEN", jsGlobal.wrap(OPEN.toDouble()))
            setHidden("CLOSED", jsGlobal.wrap(CLOSED.toDouble()))
        }

        windowObj.setHidden("EventSource", eventSourceCtor)
        jsGlobal.setHidden("EventSource", eventSourceCtor)
    }

    private fun installSendBeacon(navigatorObj: GenericObject?) {
        val sendBeaconFn = fn("sendBeacon") { _, params ->
            val urlArg = params.getOrNull(0)
            if (urlArg == null || urlArg === Undefined) {
                throw JSError.Thrown(createJsError("TypeError", "Failed to execute 'sendBeacon': 1 argument required"))
            }
            val rawUrl = urlArg.toString()
            val resolvedUrl = try {
                engine.resourceLoader.resolveUrl(rawUrl, engine.document.url)
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                return@fn jsGlobal.wrap(false)
            }
            if (!resolvedUrl.startsWith("http://", ignoreCase = true) &&
                !resolvedUrl.startsWith("https://", ignoreCase = true)
            ) {
                return@fn jsGlobal.wrap(false)
            }

            val dataArg = params.getOrNull(1)
            val (bodyBytes, contentType) = serializeBeaconPayload(dataArg)

            val acceptedQuota = lock.withLock {
                if (bodyBytes.size > BEACON_QUOTA_BYTES || inFlightBeaconBytes + bodyBytes.size > BEACON_QUOTA_BYTES) {
                    false
                } else {
                    inFlightBeaconBytes += bodyBytes.size
                    true
                }
            }
            if (!acceptedQuota) {
                return@fn jsGlobal.wrap(false)
            }

            if (beaconDiagCount < 16) {
                beaconDiagCount++
                val preview = bodyBytes.decodeToString(0, minOf(bodyBytes.size, 240))
                    .replace('\n', ' ')
                    .replace('\r', ' ')
                engine.emitDiagnostic(
                    "warn",
                    "[NetDiag] beacon bytes=${bodyBytes.size} url=${resolvedUrl.take(220)} preview=$preview"
                )
            }

            val customTransport = beaconTransport
            if (customTransport != null) {
                val ok = try {
                    customTransport(resolvedUrl, contentType, bodyBytes)
                } finally {
                    lock.withLock {
                        inFlightBeaconBytes = (inFlightBeaconBytes - bodyBytes.size).coerceAtLeast(0)
                    }
                }
                return@fn jsGlobal.wrap(ok)
            }

            dispatchAsyncBeacon(resolvedUrl, contentType, bodyBytes)
            jsGlobal.wrap(true)
        }

        navigatorObj?.setHidden("sendBeacon", sendBeaconFn)
        val navCtor = jsGlobal.get("Navigator", Scopable.OR_NULL) as? BaseFunction
        (navCtor?.prototype() as? GenericObject)?.setHidden("sendBeacon", sendBeaconFn)
    }

    private fun serializeBeaconPayload(dataArg: BaseObject?): Pair<ByteArray, String?> {
        if (dataArg == null || dataArg === Undefined || dataArg === Null) {
            return ByteArray(0) to null
        }

        // ReadableStream cannot be used with sendBeacon per WHATWG Beacon spec
        val writableCtor = jsGlobal.get("ReadableStream", Scopable.OR_NULL) as? BaseFunction
        val hasGetReader = dataArg.get("getReader", Scopable.OR_NULL) is BaseFunction
        val hasLocked = dataArg.get("locked", Scopable.OR_NULL) != null
        if (hasGetReader && hasLocked && (writableCtor == null || dataArg.prototypeOf() === writableCtor.prototype() || dataArg.get("tee", Scopable.OR_NULL) is BaseFunction)) {
            throw JSError.Thrown(createJsError("TypeError", "sendBeacon() cannot transmit a ReadableStream body"))
        }

        val urlSearchParamsCtor = jsGlobal.get("URLSearchParams", Scopable.OR_NULL) as? BaseFunction
        if (urlSearchParamsCtor != null && isInstanceOf(dataArg, urlSearchParamsCtor)) {
            val serialized = dataArg.toString()
            return serialized.encodeToByteArray() to "application/x-www-form-urlencoded;charset=UTF-8"
        }

        val formDataCtor = jsGlobal.get("FormData", Scopable.OR_NULL) as? BaseFunction
        if (formDataCtor != null && isInstanceOf(dataArg, formDataCtor)) {
            val bytes = serializeFormData(dataArg)
            return bytes to "multipart/form-data; boundary=$BEACON_BOUNDARY"
        }

        val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        val fileCtor = jsGlobal.get("File", Scopable.OR_NULL) as? BaseFunction
        if ((blobCtor != null && isInstanceOf(dataArg, blobCtor)) ||
            (fileCtor != null && isInstanceOf(dataArg, fileCtor)) ||
            (dataArg.get("__bytes", Scopable.OR_NULL) != null && dataArg.get("slice", Scopable.OR_NULL) is BaseFunction)
        ) {
            val bytes = bomBridge.extractByteArrayFromJs(dataArg)
            val mime = dataArg.get("type", Scopable.OR_NULL)
                ?.takeIf { it !== Undefined && it !== Null }
                ?.toString()?.takeIf { it.isNotEmpty() }
            return bytes to mime
        }

        if (dataArg is Uint8Array.Instance ||
            dataArg.get("__bytes", Scopable.OR_NULL) != null ||
            dataArg.get("buffer", Scopable.OR_NULL) != null ||
            dataArg.get("byteLength", Scopable.OR_NULL) != null
        ) {
            return bomBridge.extractByteArrayFromJs(dataArg) to null
        }

        return dataArg.toString().encodeToByteArray() to "text/plain;charset=UTF-8"
    }

    private fun serializeFormData(formData: BaseObject): ByteArray {
        val entries = ArrayList<Pair<String, BaseObject>>()
        val forEachFn = formData.get("forEach", Scopable.OR_NULL) as? BaseFunction
        if (forEachFn != null) {
            forEachFn.call(formData, fn("collectEntry") { _, a ->
                val value = a.getOrNull(0) ?: Undefined
                val key = a.getOrNull(1)?.toString().orEmpty()
                entries.add(key to value)
                Undefined
            })
        }
        val out = ArrayList<Byte>()
        fun appendStr(s: String) {
            for (b in s.encodeToByteArray()) out.add(b)
        }
        for ((k, v) in entries) {
            appendStr("--$BEACON_BOUNDARY\r\n")
            val isFileOrBlob = v.get("__bytes", Scopable.OR_NULL) != null && v.get("slice", Scopable.OR_NULL) is BaseFunction
            if (isFileOrBlob) {
                val fileName = v.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "blob"
                val mime = v.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.ifEmpty { "application/octet-stream" }
                    ?: "application/octet-stream"
                appendStr("Content-Disposition: form-data; name=\"$k\"; filename=\"$fileName\"\r\n")
                appendStr("Content-Type: $mime\r\n\r\n")
                for (b in bomBridge.extractByteArrayFromJs(v)) out.add(b)
                appendStr("\r\n")
            } else {
                appendStr("Content-Disposition: form-data; name=\"$k\"\r\n\r\n")
                appendStr(v.toString())
                appendStr("\r\n")
            }
        }
        appendStr("--$BEACON_BOUNDARY--\r\n")
        return out.toByteArray()
    }

    private fun isInstanceOf(obj: BaseObject, ctor: BaseFunction): Boolean {
        val targetProto = ctor.prototype()
        var cur: BaseObject? = obj.prototypeOf()
        var hops = 0
        while (cur != null && hops++ < 16) {
            if (cur === targetProto) return true
            val next = cur.prototypeOf()
            if (next === cur) break
            cur = next
        }
        return false
    }

    private fun dispatchAsyncBeacon(url: String, contentType: String?, bodyBytes: ByteArray) {
        ioScope.launch {
            try {
                WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
                val loop = KNodeEventLoop()
                val abort = KNodeAbortController()
                val headers = LinkedHashMap<String, String>()
                if (!contentType.isNullOrEmpty()) {
                    headers["content-type"] = contentType
                }
                loop.withCurrent {
                    val timeout = loop.setTimeout(10_000L) {
                        abort.abort()
                        loop.stop(0)
                    }
                    val init = KNodeFetchRequestInit(
                        method = "POST",
                        headers = headers,
                        body = if (bodyBytes.isNotEmpty()) KNodeBuffer.wrap(bodyBytes) else null,
                        redirect = "follow",
                        signal = abort.signal
                    )
                    KNode.fetch.fetch(url, init).then {
                        timeout.cancel()
                        loop.stop(0)
                    }.catchError {
                        timeout.cancel()
                        loop.stop(0)
                    }
                }
                loop.run()
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                println("[GenericUI WebView] sendBeacon transport error for '$url': ${t.message}")
            } finally {
                lock.withLock {
                    inFlightBeaconBytes = (inFlightBeaconBytes - bodyBytes.size).coerceAtLeast(0)
                }
            }
        }
    }

    private fun openKNodeHttpStream(
        state: EventSourceState,
        gen: Long,
        headers: Map<String, String>
    ): () -> Unit {
        val cancelled = KNodePlatformLock()
        var isCancelled = false
        var activeLoop: KNodeEventLoop? = null
        var activeReqAbort: (() -> Unit)? = null

        val job = ioScope.launch {
            try {
                WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
                val loop = KNodeEventLoop()
                val alreadyCancelled = cancelled.withLock {
                    if (!isCancelled) {
                        activeLoop = loop
                    }
                    isCancelled
                }
                if (alreadyCancelled) return@launch
                loop.withCurrent {
                    val reqOpts = KNodeHttpRequestOptions(method = "GET", headers = headers)
                    val req = if (state.url.startsWith("https://", ignoreCase = true)) {
                        KNodeHttps.request(state.url, KNodeHttpsRequestOptions(http = reqOpts))
                    } else {
                        KNodeHttp.request(state.url, reqOpts)
                    }
                    cancelled.withLock {
                        activeReqAbort = {
                            try {
                                req.abort()
                            } catch (t: Throwable) {
                                if (t is CancellationException || t is Error) throw t
                            }
                            try {
                                loop.stop(0)
                            } catch (t: Throwable) {
                                if (t is CancellationException || t is Error) throw t
                            }
                        }
                    }
                    req.onResponse { resp ->
                        val status = resp.statusCode ?: 0
                        val ctype = resp.headers["content-type"]?.lowercase().orEmpty()
                        if (status !in 200..299 || (ctype.isNotEmpty() && !ctype.contains("text/event-stream"))) {
                            enqueueInbound(InboundSseEvent.Ended(state, gen, fatal = true, message = "HTTP $status"))
                            loop.stop(0)
                            return@onResponse
                        }
                        enqueueInbound(InboundSseEvent.Opened(state, gen))
                        resp.onData { buf ->
                            val text = buf.toByteArray().decodeToString()
                            if (text.isNotEmpty()) {
                                enqueueInbound(InboundSseEvent.Chunk(state, gen, text))
                            }
                        }
                        resp.onEnd {
                            enqueueInbound(InboundSseEvent.Ended(state, gen, fatal = false, message = null))
                            loop.stop(0)
                        }
                        resp.onError { err ->
                            enqueueInbound(InboundSseEvent.Ended(state, gen, fatal = false, message = err.message))
                            loop.stop(0)
                        }
                    }
                    req.onError { err ->
                        enqueueInbound(InboundSseEvent.Ended(state, gen, fatal = false, message = err.message))
                        loop.stop(0)
                    }
                    req.end()
                }
                loop.run()
            } catch (t: Throwable) {
                val wasCancelled = cancelled.withLock { isCancelled }
                if (!wasCancelled) {
                    enqueueInbound(InboundSseEvent.Ended(state, gen, fatal = false, message = t.message))
                }
            }
        }

        return {
            cancelled.withLock {
                isCancelled = true
                activeReqAbort?.invoke()
                activeLoop?.stop(0)
            }
            job.cancel()
        }
    }

    private fun extractOrigin(url: String): String {
        val lower = url.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("blob:") || lower.startsWith("about:")) {
            return "null"
        }
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return "null"
        val scheme = url.substring(0, schemeEnd).lowercase()
        val after = url.substring(schemeEnd + 3)
        val slash = after.indexOf('/')
        val authority = if (slash >= 0) after.substring(0, slash) else after
        return if (authority.isEmpty()) "null" else "$scheme://$authority"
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
