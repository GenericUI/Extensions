@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.websockets

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt

/**
 * Installs W3C `WebSocket` JavaScript constructor, constants (`CONNECTING`, `OPEN`, `CLOSING`,
 * `CLOSED`), properties (`url`, `readyState`, `bufferedAmount`, `extensions`, `protocol`,
 * `binaryType`), methods (`send`, `close`), and event dispatch (`open`, `message`, `error`,
 * `close`) onto an NJS WebView worker runtime.
 */
class NjsWebSocketBridge(
    private val jsGlobal: Global,
    private val windowObj: GenericObject,
    private val scheduler: NjsEventScheduler,
    private val events: NjsDomEventSystem,
    private val engine: WebAlienDocumentEngine
) {
    private class WebSocketInstanceState(
        val url: String,
        val adapter: KNodeWebSocketNativeAdapter,
        val inst: GenericObject
    ) {
        var state: Int = READY_STATE_CONNECTING
        var binaryType: String = "blob"
        var negotiatedProtocol: String = ""
    }

    private companion object {
        const val READY_STATE_CONNECTING: Int = 0
        const val READY_STATE_OPEN: Int = 1
        const val READY_STATE_CLOSING: Int = 2
        const val READY_STATE_CLOSED: Int = 3
        const val CLOSE_CODE_NORMAL: Int = 1000
        const val CLOSE_CODE_ABNORMAL: Int = 1006
        const val MAX_CLOSE_REASON_BYTES: Int = 123
    }

    private val wsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingWsActions = Channel<() -> Unit>(Channel.UNLIMITED)
    private val pendingWsCount = AtomicInt(0)
    private val documentEpoch = AtomicInt(0)
    private val disposed = AtomicBoolean(false)

    private val socketsLock = KNodePlatformLock()
    private val activeSockets = ArrayList<KNodeWebSocketNativeAdapter>()
    private val wsStateByObj = LinkedHashMap<BaseObject, WebSocketInstanceState>()

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        val wsCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (eventTargetProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                if (!engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_WEB_SOCKETS, false)) {
                    throw JSError.Thrown(domException("SecurityError", "WebSocket is disabled by WebView capabilities"))
                }
                if (params.isEmpty() || params[0] === Undefined) {
                    throw JSError.Thrown(
                        domException("TypeError", "Failed to construct 'WebSocket': 1 argument required, but only 0 present.")
                    )
                }
                val wsUrl = params[0].toString()
                if (!wsUrl.startsWith("ws://", ignoreCase = true) && !wsUrl.startsWith("wss://", ignoreCase = true)) {
                    throw JSError.Thrown(
                        domException("SyntaxError", "The URL's scheme must be either 'ws' or 'wss': $wsUrl")
                    )
                }
                val protocols = parseProtocols(params.getOrNull(1))
                val epoch = documentEpoch.load()
                val knodeAdapter = KNodeWebSocketNativeAdapter()
                addActiveSocket(knodeAdapter)

                val inst = GenericObject(this, jsGlobal)
                val wsState = WebSocketInstanceState(wsUrl, knodeAdapter, inst)
                wsStateByObj[inst] = wsState
                events.attachEventTargetMethods(inst, inst)
                for (handler in listOf("onopen", "onmessage", "onerror", "onclose")) {
                    inst.setHidden(handler, Null)
                }

                knodeAdapter.setOnOpen {
                    enqueueWsAction(epoch) {
                        if (wsState.state == READY_STATE_CONNECTING) {
                            wsState.state = READY_STATE_OPEN
                            wsState.negotiatedProtocol = knodeAdapter.protocol
                            events.dispatchSimpleEvent(inst, "open", bubbles = false, cancelable = false)
                        }
                    }
                }
                knodeAdapter.setOnTextMessage { msg ->
                    enqueueWsAction(epoch) {
                        if (wsState.state == READY_STATE_OPEN) {
                            events.dispatchSimpleEvent(
                                inst,
                                "message",
                                bubbles = false,
                                cancelable = false,
                                extraProps = { ev ->
                                    ev.set("data", jsGlobal.wrap(msg))
                                    ev.set("origin", jsGlobal.wrap(wsUrl))
                                }
                            )
                        }
                    }
                }
                knodeAdapter.setOnBinaryMessage { data ->
                    enqueueWsAction(epoch) {
                        if (wsState.state == READY_STATE_OPEN) {
                            val payloadObj = if (wsState.binaryType == "arraybuffer") {
                                createArrayBufferFromBytes(data)
                            } else {
                                createBlobFromBytes(data, "application/octet-stream")
                            }
                            events.dispatchSimpleEvent(
                                inst,
                                "message",
                                bubbles = false,
                                cancelable = false,
                                extraProps = { ev ->
                                    ev.set("data", payloadObj)
                                    ev.set("origin", jsGlobal.wrap(wsUrl))
                                }
                            )
                        }
                    }
                }
                knodeAdapter.setOnError { err ->
                    enqueueWsAction(epoch) {
                        if (wsState.state != READY_STATE_CLOSED) {
                            logDiagnostic("error", "WebSocket error ($wsUrl): ${err.message}")
                            events.dispatchSimpleEvent(inst, "error", bubbles = false, cancelable = false)
                        }
                    }
                }
                knodeAdapter.setOnClose { code, reason ->
                    enqueueWsAction(epoch) {
                        closeInstanceState(wsState, code, reason, wasClean = code == CLOSE_CODE_NORMAL)
                    }
                }

                wsScope.launch {
                    try {
                        val connected = knodeAdapter.connect(wsUrl, protocols)
                        if (!connected) {
                            enqueueWsAction(epoch) {
                                if (wsState.state != READY_STATE_CLOSED) {
                                    wsState.state = READY_STATE_CLOSED
                                    removeActiveSocket(knodeAdapter)
                                    events.dispatchSimpleEvent(inst, "error", bubbles = false, cancelable = false)
                                    dispatchCloseEvent(inst, CLOSE_CODE_ABNORMAL, "Connection failed", wasClean = false)
                                }
                            }
                        }
                    } catch (t: Throwable) {
                        enqueueWsAction(epoch) {
                            if (wsState.state != READY_STATE_CLOSED) {
                                wsState.state = READY_STATE_CLOSED
                                removeActiveSocket(knodeAdapter)
                                logDiagnostic("error", "WebSocket connect error ($wsUrl): ${t.message}")
                                events.dispatchSimpleEvent(inst, "error", bubbles = false, cancelable = false)
                                dispatchCloseEvent(
                                    inst,
                                    CLOSE_CODE_ABNORMAL,
                                    t.message ?: "Connection failed",
                                    wasClean = false
                                )
                            }
                        }
                    }
                }
                return inst
            }

            override fun name(): String = "WebSocket"
        }

        val proto = wsCtor.prototype() as? GenericObject
        if (proto != null) {
            defineConfigurableAccessor(proto, "url", fn("get_url") { _this, _ ->
                wsStateByObj[_this]?.url?.let { jsGlobal.wrap(it) } ?: Undefined
            })
            defineConfigurableAccessor(proto, "readyState", fn("get_readyState") { _this, _ ->
                wsStateByObj[_this]?.state?.let { jsGlobal.wrap(it.toDouble()) } ?: Undefined
            })
            defineConfigurableAccessor(proto, "bufferedAmount", fn("get_bufferedAmount") { _this, _ ->
                wsStateByObj[_this]?.adapter?.bufferedAmount?.let { jsGlobal.wrap(it.toDouble()) } ?: jsGlobal.wrap(0.0)
            })
            defineConfigurableAccessor(proto, "extensions", fn("get_extensions") { _this, _ ->
                wsStateByObj[_this]?.adapter?.extensions?.let { jsGlobal.wrap(it) } ?: jsGlobal.wrap("")
            })
            defineConfigurableAccessor(proto, "protocol", fn("get_protocol") { _this, _ ->
                wsStateByObj[_this]?.let { st -> jsGlobal.wrap(st.adapter.protocol.ifEmpty { st.negotiatedProtocol }) }
                    ?: jsGlobal.wrap("")
            })
            defineConfigurableAccessor(
                proto,
                "binaryType",
                fn("get_binaryType") { _this, _ ->
                    wsStateByObj[_this]?.binaryType?.let { jsGlobal.wrap(it) } ?: jsGlobal.wrap("blob")
                },
                fn("set_binaryType") { _this, args ->
                    val st = wsStateByObj[_this] ?: return@fn Undefined
                    val next = args.getOrNull(0)?.toString()?.lowercase()
                    if (next == "blob" || next == "arraybuffer") {
                        st.binaryType = next
                    }
                    Undefined
                }
            )
            proto.setHidden("send", fn("send") { _this, args ->
                val st = wsStateByObj[_this]
                    ?: throw JSError.Thrown(domException("TypeError", "Invalid WebSocket receiver"))
                if (st.state == READY_STATE_CONNECTING) {
                    throw JSError.Thrown(
                        domException("InvalidStateError", "Failed to execute 'send' on 'WebSocket': Still in CONNECTING state.")
                    )
                }
                if (st.state >= READY_STATE_CLOSING) return@fn Undefined
                val data = args.getOrNull(0) ?: return@fn Undefined
                val epoch = documentEpoch.load()
                if (isBinaryPayload(data)) {
                    val bytes = extractByteArrayFromJs(data)
                    wsScope.launch {
                        try {
                            st.adapter.sendBinary(bytes)
                        } catch (t: Throwable) {
                            enqueueWsAction(epoch) {
                                logDiagnostic("error", "WebSocket binary send failed: ${t.message}")
                                events.dispatchSimpleEvent(st.inst, "error", bubbles = false, cancelable = false)
                            }
                        }
                    }
                } else {
                    val text = data.toString()
                    wsScope.launch {
                        try {
                            st.adapter.sendText(text)
                        } catch (t: Throwable) {
                            enqueueWsAction(epoch) {
                                logDiagnostic("error", "WebSocket text send failed: ${t.message}")
                                events.dispatchSimpleEvent(st.inst, "error", bubbles = false, cancelable = false)
                            }
                        }
                    }
                }
                Undefined
            })
            proto.setHidden("close", fn("close") { _this, args ->
                val st = wsStateByObj[_this]
                    ?: throw JSError.Thrown(domException("TypeError", "Invalid WebSocket receiver"))
                val rawCode = args.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val code = if (rawCode != null) {
                    val c = rawCode.toInt()
                    if (c != CLOSE_CODE_NORMAL && c !in 3000..4999) {
                        throw JSError.Thrown(
                            domException("InvalidAccessError", "Invalid WebSocket close code: $c")
                        )
                    }
                    c
                } else {
                    CLOSE_CODE_NORMAL
                }
                val reason = args.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                if (reason.encodeToByteArray().size > MAX_CLOSE_REASON_BYTES) {
                    throw JSError.Thrown(
                        domException("SyntaxError", "WebSocket close reason exceeds $MAX_CLOSE_REASON_BYTES UTF-8 bytes")
                    )
                }
                if (st.state >= READY_STATE_CLOSING) return@fn Undefined
                st.state = READY_STATE_CLOSING
                val epoch = documentEpoch.load()
                wsScope.launch {
                    try {
                        st.adapter.close(code, reason)
                    } catch (t: Throwable) {
                        enqueueWsAction(epoch) {
                            if (st.state != READY_STATE_CLOSED) {
                                st.state = READY_STATE_CLOSED
                                removeActiveSocket(st.adapter)
                                logDiagnostic("warn", "WebSocket close error: ${t.message}")
                            }
                        }
                    }
                }
                Undefined
            })
        }

        for ((constName, constVal) in listOf(
            "CONNECTING" to READY_STATE_CONNECTING.toDouble(),
            "OPEN" to READY_STATE_OPEN.toDouble(),
            "CLOSING" to READY_STATE_CLOSING.toDouble(),
            "CLOSED" to READY_STATE_CLOSED.toDouble()
        )) {
            wsCtor.setHidden(constName, jsGlobal.wrap(constVal))
            proto?.setHidden(constName, jsGlobal.wrap(constVal))
        }

        windowObj.setHidden("WebSocket", wsCtor)
        jsGlobal.setHidden("WebSocket", wsCtor)
    }

    fun hasPendingAsyncWork(): Boolean {
        val activeCount = socketsLock.withLock { activeSockets.size }
        return activeCount > 0 || pendingWsCount.load() > 0
    }

    fun closeAllSockets() {
        documentEpoch.fetchAndAdd(1)
        val sockets = socketsLock.withLock {
            val copy = activeSockets.toList()
            activeSockets.clear()
            copy
        }
        wsStateByObj.clear()
        for (ws in sockets) {
            try {
                ws.dispose()
            } catch (t: Throwable) {
                logDiagnostic("warn", "WebSocket dispose error: ${t.message}")
            }
        }
        drainQueuedActionsSilently()
        wsScope.coroutineContext.cancelChildren()
    }

    fun dispose() {
        if (!disposed.compareAndSet(expectedValue = false, newValue = true)) return
        closeAllSockets()
        pendingWsActions.close()
        wsScope.cancel()
    }

    private fun pollPendingActions() {
        if (disposed.load()) {
            drainQueuedActionsSilently()
            return
        }
        var ranAny = false
        while (!disposed.load()) {
            val act = pendingWsActions.tryReceive().getOrNull() ?: break
            pendingWsCount.fetchAndAdd(-1)
            ranAny = true
            try {
                act()
            } catch (t: Throwable) {
                logDiagnostic("error", "WebSocket async callback error: ${t.message}")
            }
        }
        if (ranAny && !disposed.load()) {
            scheduler.drainMicrotasks()
        }
    }

    private fun drainQueuedActionsSilently() {
        while (pendingWsActions.tryReceive().isSuccess) {
            pendingWsCount.fetchAndAdd(-1)
        }
        if (pendingWsCount.load() < 0) {
            pendingWsCount.store(0)
        }
    }

    private fun enqueueWsAction(expectedEpoch: Int, action: () -> Unit) {
        if (disposed.load() || documentEpoch.load() != expectedEpoch) return
        val wrapped: () -> Unit = {
            if (!disposed.load() && documentEpoch.load() == expectedEpoch) {
                action()
            }
        }
        if (pendingWsActions.trySend(wrapped).isSuccess) {
            pendingWsCount.fetchAndAdd(1)
            scheduler.queueMicrotask {
                pollPendingActions()
            }
        }
    }

    private fun addActiveSocket(adapter: KNodeWebSocketNativeAdapter) {
        socketsLock.withLock {
            activeSockets.add(adapter)
        }
    }

    private fun removeActiveSocket(adapter: KNodeWebSocketNativeAdapter) {
        socketsLock.withLock {
            activeSockets.remove(adapter)
        }
    }

    private fun closeInstanceState(
        wsState: WebSocketInstanceState,
        code: Int,
        reason: String,
        wasClean: Boolean
    ) {
        if (wsState.state == READY_STATE_CLOSED) return
        wsState.state = READY_STATE_CLOSED
        removeActiveSocket(wsState.adapter)
        dispatchCloseEvent(wsState.inst, code, reason, wasClean)
    }

    private fun dispatchCloseEvent(inst: GenericObject, code: Int, reason: String, wasClean: Boolean) {
        events.dispatchSimpleEvent(
            inst,
            "close",
            bubbles = false,
            cancelable = false,
            extraProps = { ev ->
                ev.set("code", jsGlobal.wrap(code.toDouble()))
                ev.set("reason", jsGlobal.wrap(reason))
                ev.set("wasClean", jsGlobal.wrap(wasClean))
            }
        )
    }

    private fun parseProtocols(arg: BaseObject?): List<String> {
        if (arg == null || arg === Undefined || arg === Null) return emptyList()
        val list = ArrayList<String>()
        val lenObj = arg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }
        if (arg is GenericArray || arg is AbstractArray<*> || (arg !is JSString.Instance && lenObj != null)) {
            val count = lenObj?.toInt()?.coerceAtLeast(0) ?: 0
            for (i in 0 until count) {
                list.add(arg.get(i).toString())
            }
        } else {
            list.add(arg.toString())
        }
        val seen = HashSet<String>()
        for (proto in list) {
            if (proto.isEmpty() || proto.any { it.isWhitespace() || it == ',' } || !seen.add(proto)) {
                throw JSError.Thrown(domException("SyntaxError", "Invalid WebSocket subprotocol '$proto'"))
            }
        }
        return list
    }

    private fun isBinaryPayload(data: BaseObject): Boolean {
        val hasBufferBacking = data.get("buffer", Scopable.OR_NULL)?.get("__bytes", Scopable.OR_NULL) != null
        return data.get("__bytes", Scopable.OR_NULL) != null ||
            data is Uint8Array.Instance ||
            data is Uint8ClampedArray.Instance ||
            hasBufferBacking
    }

    private fun extractByteArrayFromJs(input: BaseObject): ByteArray {
        val rawBytes = input.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (rawBytes?.arrayStorage != null) return rawBytes.arrayStorage!!
        if (input is Uint8Array.Instance && input.arrayStorage != null) return input.arrayStorage!!
        if (input is Uint8ClampedArray.Instance && input.arrayStorage != null) return input.arrayStorage!!
        val backedBuffer = input.get("buffer", Scopable.OR_NULL)
        val backedBytes = (backedBuffer?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
        if (backedBytes != null) {
            val offset = (input.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, backedBytes.size)
            val byteLen = (input.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                ?: (backedBytes.size - offset))
                .coerceIn(0, backedBytes.size - offset)
            return backedBytes.copyOfRange(offset, offset + byteLen)
        }
        val len = input.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0)
            ?: input.get("size", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.coerceAtLeast(0)
            ?: return input.toString().encodeToByteArray()
        return ByteArray(len) { i -> input.get(i).toInt().toByte() }
    }

    private fun createUint8ArrayFromBytes(bytes: ByteArray): Uint8Array.Instance {
        val rawUint8Ctor = jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
        return Uint8Array.Instance(jsGlobal, rawUint8Ctor, bytes)
    }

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

    private fun createBlobFromBytes(bytes: ByteArray, mimeType: String): BaseObject {
        val u8 = createUint8ArrayFromBytes(bytes)
        val blobCtor = jsGlobal.get("Blob", Scopable.OR_NULL) as? BaseFunction
        if (blobCtor != null) {
            val parts = GenericArray(jsGlobal, jsGlobal.Array, arrayOf(u8))
            val opts = GenericObject(jsGlobal).apply {
                set("type", jsGlobal.wrap(mimeType))
            }
            return blobCtor.construct(parts, opts)
        }
        return GenericObject(jsGlobal).apply {
            setHidden("__bytes", u8)
            setHidden("size", jsGlobal.wrap(bytes.size.toDouble()))
            setHidden("type", jsGlobal.wrap(mimeType))
        }
    }

    private fun domException(name: String, message: String): BaseObject =
        (jsGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction)
            ?.construct(jsGlobal.wrap(message), jsGlobal.wrap(name))
            ?: JSError.Instance(
                jsGlobal.String!!,
                jsGlobal.Error,
                jsGlobal.Symbol.iteratorSymbol,
                jsGlobal.Number!!,
                name,
                message,
                "$name: $message"
            )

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

    private fun logDiagnostic(level: String, message: String) {
        engine.onDiagnosticMessage?.invoke(level, message)
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
