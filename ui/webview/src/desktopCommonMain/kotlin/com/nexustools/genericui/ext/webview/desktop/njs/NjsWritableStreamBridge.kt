package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined
import kotlin.coroutines.cancellation.CancellationException

/**
 * Installs WHATWG Streams API write-side and transform primitives onto an NJS runtime:
 * - `WritableStream`, `WritableStreamDefaultWriter`, `WritableStreamDefaultController`
 * - `TransformStream`, `TransformStreamDefaultController` (backed by existing `ReadableStream`)
 * - `CountQueuingStrategy`, `ByteLengthQueuingStrategy`
 */
class NjsWritableStreamBridge(
    private val jsGlobal: Global,
    private val windowObj: GenericObject = jsGlobal,
    private val readableStreamCtorProvider: (() -> BaseFunction?)? = null
) {
    private sealed class QueuedRequest {
        class Write(
            val chunk: BaseObject,
            val size: Double,
            val promise: JSPromise.Instance
        ) : QueuedRequest()

        class Close(
            val promise: JSPromise.Instance
        ) : QueuedRequest()
    }

    private class PendingAbort(
        val reason: BaseObject,
        val promise: JSPromise.Instance,
        val wasAlreadyErroring: Boolean
    )

    private inner class WritableStreamState(
        val streamJs: GenericObject,
        val sink: BaseObject?,
        val writeFn: BaseFunction?,
        val closeFn: BaseFunction?,
        val abortFn: BaseFunction?,
        val highWaterMark: Double,
        val sizeFn: BaseFunction?,
        val strategyObj: BaseObject?
    ) {
        var state: String = "writable" // writable | erroring | errored | closing | closed
        var started: Boolean = false
        var storedError: BaseObject = Undefined
        var closeQueued: Boolean = false
        var queueTotalSize: Double = 0.0
        var backpressure: Boolean = false

        val pendingQueue = ArrayDeque<QueuedRequest>()
        var inFlightWrite: QueuedRequest.Write? = null
        var inFlightClose: QueuedRequest.Close? = null
        var pendingAbort: PendingAbort? = null

        var activeWriter: WriterState? = null
        val closedPromise: JSPromise.Instance = newPromise()
        var readyPromise: JSPromise.Instance = resolvedPromise(Undefined)

        lateinit var controllerJs: GenericObject
        var abortControllerJs: BaseObject? = null
        var signalJs: BaseObject = Undefined

        fun currentDesiredSize(): Double? = when (state) {
            "errored", "erroring" -> null
            "closed" -> 0.0
            else -> highWaterMark - queueTotalSize
        }

        fun updateBackpressure(nextBackpressure: Boolean) {
            if (state != "writable") return
            if (nextBackpressure == backpressure) return
            backpressure = nextBackpressure
            if (backpressure) {
                readyPromise = newPromise()
            } else {
                readyPromise.resolve(Undefined)
            }
        }

        fun syncBackpressureFromQueue() {
            val desired = currentDesiredSize() ?: return
            updateBackpressure(desired <= 0.0)
        }

        fun startErroring(reason: BaseObject) {
            if (state == "errored" || state == "erroring" || state == "closed") return
            if (inFlightWrite == null && inFlightClose == null) {
                finishErroring(reason)
            } else {
                state = "erroring"
                storedError = reason
            }
        }

        fun finishErroring(reason: BaseObject) {
            state = "errored"
            storedError = reason
            while (pendingQueue.isNotEmpty()) {
                when (val req = pendingQueue.removeFirst()) {
                    is QueuedRequest.Write -> req.promise.reject(reason)
                    is QueuedRequest.Close -> req.promise.reject(reason)
                }
            }
            queueTotalSize = 0.0
            if (readyPromise.state == JSPromise.State.Pending) {
                readyPromise.reject(reason)
            } else {
                readyPromise = rejectedPromise(reason)
            }
            if (closedPromise.state == JSPromise.State.Pending) {
                closedPromise.reject(reason)
            }
            val abort = pendingAbort
            if (abort != null) {
                pendingAbort = null
                if (abort.wasAlreadyErroring) {
                    abort.promise.reject(reason)
                } else {
                    invokeAbortSink(abort.reason, abort.promise)
                }
            }
        }

        fun abortStream(reason: BaseObject): JSPromise.Instance {
            if (state == "closed" || state == "errored") {
                return resolvedPromise(Undefined)
            }
            signalAbort(reason)
            val existingAbort = pendingAbort
            if (existingAbort != null) {
                return existingAbort.promise
            }
            val wasAlreadyErroring = (state == "erroring")
            val effectiveReason = if (wasAlreadyErroring) Undefined else reason
            val p = newPromise()
            pendingAbort = PendingAbort(effectiveReason, p, wasAlreadyErroring)
            if (!wasAlreadyErroring) {
                startErroring(effectiveReason)
            }
            return p
        }

        fun signalAbort(reason: BaseObject) {
            val sig = signalJs
            if (sig is GenericObject) {
                sig.setHidden("aborted", jsGlobal.wrap(true))
                sig.setHidden("reason", reason)
            }
            val ac = abortControllerJs
            if (ac is GenericObject) {
                val abortMethod = ac.get("abort", Scopable.OR_NULL) as? BaseFunction
                try {
                    abortMethod?.call(ac, reason)
                } catch (t: Throwable) {
                    if (t is CancellationException || t is Error) throw t
                }
            }
        }

        private fun invokeAbortSink(reason: BaseObject, abortPromise: JSPromise.Instance) {
            if (abortFn == null || sink == null) {
                abortPromise.resolve(Undefined)
                return
            }
            try {
                val res = abortFn.call(sink, reason)
                wrapAsPromise(res).then(
                    fn("onAbortFulfilled") { _, _ ->
                        abortPromise.resolve(Undefined)
                        Undefined
                    },
                    fn("onAbortRejected") { _, a ->
                        abortPromise.reject(a.getOrNull(0) ?: Undefined)
                        Undefined
                    }
                )
            } catch (t: Throwable) {
                abortPromise.reject(extractThrownError(t, "WritableStream abort error"))
            }
        }

        fun enqueueWrite(chunk: BaseObject): JSPromise.Instance {
            if (closeQueued || state == "closing" || state == "closed") {
                return rejectedPromise(createJsError("TypeError", "Cannot write to a closing or closed WritableStream"))
            }
            if (state == "errored" || state == "erroring") {
                return rejectedPromise(storedError)
            }
            val chunkSize = try {
                computeChunkSize(chunk)
            } catch (t: Throwable) {
                val err = extractThrownError(t, "Invalid chunk size")
                startErroring(err)
                return rejectedPromise(err)
            }
            val p = newPromise()
            pendingQueue.addLast(QueuedRequest.Write(chunk, chunkSize, p))
            queueTotalSize += chunkSize
            syncBackpressureFromQueue()
            advanceQueueIfPossible()
            return p
        }

        fun enqueueClose(): JSPromise.Instance {
            if (closeQueued || state == "closing" || state == "closed") {
                return rejectedPromise(createJsError("TypeError", "Cannot close a closing or closed WritableStream"))
            }
            if (state == "errored" || state == "erroring") {
                return rejectedPromise(storedError)
            }
            closeQueued = true
            val p = newPromise()
            pendingQueue.addLast(QueuedRequest.Close(p))
            advanceQueueIfPossible()
            return p
        }

        fun advanceQueueIfPossible() {
            if (!started || inFlightWrite != null || inFlightClose != null) return
            if (state == "erroring") {
                finishErroring(storedError)
                return
            }
            if (pendingQueue.isEmpty()) return

            when (val next = pendingQueue.removeFirst()) {
                is QueuedRequest.Write -> {
                    inFlightWrite = next
                    if (writeFn == null || sink == null) {
                        queueTotalSize = (queueTotalSize - next.size).coerceAtLeast(0.0)
                        inFlightWrite = null
                        syncBackpressureFromQueue()
                        next.promise.resolve(Undefined)
                        advanceQueueIfPossible()
                        return
                    }
                    try {
                        val res = writeFn.call(sink, next.chunk, controllerJs)
                        wrapAsPromise(res).then(
                            fn("onWriteFulfilled") { _, _ ->
                                queueTotalSize = (queueTotalSize - next.size).coerceAtLeast(0.0)
                                inFlightWrite = null
                                syncBackpressureFromQueue()
                                next.promise.resolve(Undefined)
                                advanceQueueIfPossible()
                                Undefined
                            },
                            fn("onWriteRejected") { _, a ->
                                val err = a.getOrNull(0) ?: Undefined
                                inFlightWrite = null
                                next.promise.reject(err)
                                startErroring(err)
                                Undefined
                            }
                        )
                    } catch (t: Throwable) {
                        val err = extractThrownError(t, "WritableStream write error")
                        inFlightWrite = null
                        next.promise.reject(err)
                        startErroring(err)
                    }
                }

                is QueuedRequest.Close -> {
                    inFlightClose = next
                    state = "closing"
                    if (closeFn == null || sink == null) {
                        inFlightClose = null
                        state = "closed"
                        next.promise.resolve(Undefined)
                        if (closedPromise.state == JSPromise.State.Pending) {
                            closedPromise.resolve(Undefined)
                        }
                        return
                    }
                    try {
                        val res = closeFn.call(sink)
                        wrapAsPromise(res).then(
                            fn("onCloseFulfilled") { _, _ ->
                                inFlightClose = null
                                state = "closed"
                                next.promise.resolve(Undefined)
                                if (closedPromise.state == JSPromise.State.Pending) {
                                    closedPromise.resolve(Undefined)
                                }
                                Undefined
                            },
                            fn("onCloseRejected") { _, a ->
                                val err = a.getOrNull(0) ?: Undefined
                                inFlightClose = null
                                next.promise.reject(err)
                                startErroring(err)
                                Undefined
                            }
                        )
                    } catch (t: Throwable) {
                        val err = extractThrownError(t, "WritableStream close error")
                        inFlightClose = null
                        next.promise.reject(err)
                        startErroring(err)
                    }
                }
            }
        }

        private fun computeChunkSize(chunk: BaseObject): Double {
            if (sizeFn == null || strategyObj == null) return 1.0
            val raw = sizeFn.call(strategyObj, chunk)
            if (raw === Undefined) return 1.0
            val d = raw.toDouble()
            if (d.isNaN() || d < 0.0 || d.isInfinite()) {
                throw JSError.Thrown(createJsError("RangeError", "Invalid chunk size returned by queuing strategy"))
            }
            return d
        }
    }

    private inner class WriterState(
        val streamState: WritableStreamState
    ) {
        var released: Boolean = false
        val releasedReadyPromise: JSPromise.Instance by lazy {
            rejectedPromise(createJsError("TypeError", "Writer has been released"))
        }
        val releasedClosedPromise: JSPromise.Instance by lazy {
            rejectedPromise(createJsError("TypeError", "Writer has been released"))
        }
    }

    private lateinit var writableStreamCtor: AbstractFunction
    private lateinit var writerCtor: AbstractFunction
    private lateinit var controllerCtor: AbstractFunction
    private lateinit var transformStreamCtor: AbstractFunction
    private lateinit var transformControllerCtor: AbstractFunction
    private lateinit var countStrategyCtor: AbstractFunction
    private lateinit var byteLengthStrategyCtor: AbstractFunction

    private val streamStates = LinkedHashMap<BaseObject, WritableStreamState>()

    fun install() {
        installQueuingStrategies()
        installWritableStreamClasses()
        installTransformStreamClasses()
    }

    fun clearTransientState() {
        streamStates.clear()
    }

    fun dispose() {
        clearTransientState()
    }

    fun getWritableStreamCtor(): AbstractFunction = writableStreamCtor

    fun getTransformStreamCtor(): AbstractFunction = transformStreamCtor

    fun getCountQueuingStrategyCtor(): AbstractFunction = countStrategyCtor

    fun getByteLengthQueuingStrategyCtor(): AbstractFunction = byteLengthStrategyCtor

    private fun installQueuingStrategies() {
        countStrategyCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val init = params.getOrNull(0)
                if (init == null || init === Undefined || init === Null) {
                    throw JSError.Thrown(createJsError("TypeError", "CountQueuingStrategy requires an init object"))
                }
                val hwmRaw = init.get("highWaterMark", Scopable.OR_NULL)
                if (hwmRaw == null || hwmRaw === Undefined) {
                    throw JSError.Thrown(createJsError("TypeError", "highWaterMark is required"))
                }
                val hwm = hwmRaw.toDouble()
                val inst = GenericObject(this, jsGlobal)
                inst.setHidden("highWaterMark", jsGlobal.wrap(hwm))
                inst.setHidden("size", fn("size") { _, _ -> jsGlobal.wrap(1.0) })
                return inst
            }
            override fun name(): String = "CountQueuingStrategy"
        }
        applyToStringTag(countStrategyCtor, "CountQueuingStrategy")

        byteLengthStrategyCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val init = params.getOrNull(0)
                if (init == null || init === Undefined || init === Null) {
                    throw JSError.Thrown(createJsError("TypeError", "ByteLengthQueuingStrategy requires an init object"))
                }
                val hwmRaw = init.get("highWaterMark", Scopable.OR_NULL)
                if (hwmRaw == null || hwmRaw === Undefined) {
                    throw JSError.Thrown(createJsError("TypeError", "highWaterMark is required"))
                }
                val hwm = hwmRaw.toDouble()
                val inst = GenericObject(this, jsGlobal)
                inst.setHidden("highWaterMark", jsGlobal.wrap(hwm))
                inst.setHidden("size", fn("size") { _, a ->
                    val chunk = a.getOrNull(0)
                    when {
                        chunk == null || chunk === Undefined || chunk === Null -> Undefined
                        chunk is Uint8Array.Instance -> jsGlobal.wrap(chunk.length().toDouble())
                        else -> {
                            val bl = chunk.get("byteLength", Scopable.OR_NULL)
                            if (bl != null && bl !== Undefined && bl !== Null) jsGlobal.wrap(bl.toDouble())
                            else Undefined
                        }
                    }
                })
                return inst
            }
            override fun name(): String = "ByteLengthQueuingStrategy"
        }
        applyToStringTag(byteLengthStrategyCtor, "ByteLengthQueuingStrategy")

        windowObj.setHidden("CountQueuingStrategy", countStrategyCtor)
        jsGlobal.setHidden("CountQueuingStrategy", countStrategyCtor)
        windowObj.setHidden("ByteLengthQueuingStrategy", byteLengthStrategyCtor)
        jsGlobal.setHidden("ByteLengthQueuingStrategy", byteLengthStrategyCtor)
    }

    private fun installWritableStreamClasses() {
        controllerCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.Thrown(createJsError("TypeError", "Illegal constructor"))
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.Thrown(createJsError("TypeError", "Illegal constructor"))
            override fun name(): String = "WritableStreamDefaultController"
        }
        applyToStringTag(controllerCtor, "WritableStreamDefaultController")

        writerCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val streamArg = params.getOrNull(0)
                val state = streamArg?.let { streamStates[it] }
                    ?: throw JSError.Thrown(createJsError("TypeError", "WritableStreamDefaultWriter requires a WritableStream"))
                if (state.activeWriter != null) {
                    throw JSError.Thrown(createJsError("TypeError", "WritableStream is already locked"))
                }
                return createWriterObject(state)
            }
            override fun name(): String = "WritableStreamDefaultWriter"
        }
        applyToStringTag(writerCtor, "WritableStreamDefaultWriter")

        writableStreamCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val sink = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val strategy = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }

                val typeProp = sink?.get("type", Scopable.OR_NULL)
                if (typeProp != null && typeProp !== Undefined) {
                    throw JSError.Thrown(createJsError("RangeError", "Invalid type is specified for WritableStream"))
                }

                val hwmRaw = strategy?.get("highWaterMark", Scopable.OR_NULL)
                val hwm = if (hwmRaw != null && hwmRaw !== Undefined && hwmRaw !== Null) {
                    val d = hwmRaw.toDouble()
                    if (d.isNaN() || d < 0.0) {
                        throw JSError.Thrown(createJsError("RangeError", "Invalid highWaterMark"))
                    }
                    d
                } else {
                    1.0
                }
                val sizeFn = strategy?.get("size", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.let {
                    it as? BaseFunction ?: throw JSError.Thrown(createJsError("TypeError", "strategy.size must be a function"))
                }

                val startFn = sink?.get("start", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction
                val writeFn = sink?.get("write", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction
                val closeFn = sink?.get("close", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction
                val abortFn = sink?.get("abort", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction

                val streamInst = GenericObject(this, jsGlobal)
                val wsState = WritableStreamState(
                    streamJs = streamInst,
                    sink = sink,
                    writeFn = writeFn,
                    closeFn = closeFn,
                    abortFn = abortFn,
                    highWaterMark = hwm,
                    sizeFn = sizeFn,
                    strategyObj = strategy
                )
                wsState.backpressure = (hwm <= 0.0)
                if (wsState.backpressure) {
                    wsState.readyPromise = newPromise()
                }

                val abortCtrlCtor = jsGlobal.get("AbortController", Scopable.OR_NULL) as? BaseFunction
                if (abortCtrlCtor != null) {
                    val ac = abortCtrlCtor.construct()
                    wsState.abortControllerJs = ac
                    wsState.signalJs = ac.get("signal", Scopable.OR_NULL) ?: Undefined
                } else {
                    wsState.signalJs = GenericObject(jsGlobal).apply {
                        setHidden("aborted", jsGlobal.wrap(false))
                        setHidden("reason", Undefined)
                    }
                }

                val ctrl = GenericObject(controllerCtor, jsGlobal).apply {
                    defineProperty("signal", fn("get_signal") { _, _ -> wsState.signalJs }, jsGlobal.NOOP)
                    setHidden("error", fn("error") { _, a ->
                        val err = a.getOrNull(0) ?: createJsError("TypeError", "WritableStream errored")
                        if (wsState.state == "writable") {
                            wsState.startErroring(err)
                        }
                        Undefined
                    })
                }
                wsState.controllerJs = ctrl
                streamStates[streamInst] = wsState

                streamInst.defineProperty("locked", fn("get_locked") { _, _ ->
                    jsGlobal.wrap(wsState.activeWriter != null)
                }, jsGlobal.NOOP)

                streamInst.setHidden("getWriter", fn("getWriter") { _, _ ->
                    if (wsState.activeWriter != null) {
                        throw JSError.Thrown(createJsError("TypeError", "WritableStream is locked"))
                    }
                    createWriterObject(wsState)
                })
                streamInst.setHidden("close", fn("close") { _, _ ->
                    if (wsState.activeWriter != null) {
                        return@fn rejectedPromise(createJsError("TypeError", "Cannot close a locked WritableStream"))
                    }
                    wsState.enqueueClose()
                })
                streamInst.setHidden("abort", fn("abort") { _, a ->
                    if (wsState.activeWriter != null) {
                        return@fn rejectedPromise(createJsError("TypeError", "Cannot abort a locked WritableStream"))
                    }
                    wsState.abortStream(a.getOrNull(0) ?: Undefined)
                })

                if (startFn != null && sink != null) {
                    try {
                        val startRes = startFn.call(sink, ctrl)
                        if (startRes is JSPromise.Instance || (startRes is GenericObject && startRes.get("then", Scopable.OR_NULL) is BaseFunction)) {
                            wrapAsPromise(startRes).then(
                                fn("onStartFulfilled") { _, _ ->
                                    wsState.started = true
                                    wsState.advanceQueueIfPossible()
                                    Undefined
                                },
                                fn("onStartRejected") { _, a ->
                                    wsState.started = true
                                    wsState.startErroring(a.getOrNull(0) ?: Undefined)
                                    Undefined
                                }
                            )
                        } else {
                            wsState.started = true
                            wsState.advanceQueueIfPossible()
                        }
                    } catch (t: Throwable) {
                        wsState.started = true
                        wsState.startErroring(extractThrownError(t, "WritableStream start error"))
                    }
                } else {
                    wsState.started = true
                }

                return streamInst
            }
            override fun name(): String = "WritableStream"
        }
        applyToStringTag(writableStreamCtor, "WritableStream")

        windowObj.setHidden("WritableStreamDefaultController", controllerCtor)
        jsGlobal.setHidden("WritableStreamDefaultController", controllerCtor)
        windowObj.setHidden("WritableStreamDefaultWriter", writerCtor)
        jsGlobal.setHidden("WritableStreamDefaultWriter", writerCtor)
        windowObj.setHidden("WritableStream", writableStreamCtor)
        jsGlobal.setHidden("WritableStream", writableStreamCtor)
    }

    private fun createWriterObject(wsState: WritableStreamState): GenericObject {
        val wState = WriterState(wsState)
        wsState.activeWriter = wState

        val writer = GenericObject(writerCtor, jsGlobal)
        writer.defineProperty("closed", fn("get_closed") { _, _ ->
            if (wState.released) wState.releasedClosedPromise else wsState.closedPromise
        }, jsGlobal.NOOP)
        writer.defineProperty("ready", fn("get_ready") { _, _ ->
            if (wState.released) {
                wState.releasedReadyPromise
            } else when (wsState.state) {
                "closed" -> resolvedPromise(Undefined)
                "errored", "erroring" -> rejectedPromise(wsState.storedError)
                else -> wsState.readyPromise
            }
        }, jsGlobal.NOOP)
        writer.defineProperty("desiredSize", fn("get_desiredSize") { _, _ ->
            if (wState.released) {
                throw JSError.Thrown(createJsError("TypeError", "Cannot get desiredSize of a released writer"))
            }
            wsState.currentDesiredSize()?.let { jsGlobal.wrap(it) } ?: Null
        }, jsGlobal.NOOP)

        writer.setHidden("write", fn("write") { _, a ->
            if (wState.released) {
                return@fn rejectedPromise(createJsError("TypeError", "Cannot write to a released WritableStreamDefaultWriter"))
            }
            wsState.enqueueWrite(a.getOrNull(0) ?: Undefined)
        })
        writer.setHidden("close", fn("close") { _, _ ->
            if (wState.released) {
                return@fn rejectedPromise(createJsError("TypeError", "Cannot close a released WritableStreamDefaultWriter"))
            }
            wsState.enqueueClose()
        })
        writer.setHidden("abort", fn("abort") { _, a ->
            if (wState.released) {
                return@fn rejectedPromise(createJsError("TypeError", "Cannot abort a released WritableStreamDefaultWriter"))
            }
            wsState.abortStream(a.getOrNull(0) ?: Undefined)
        })
        writer.setHidden("releaseLock", fn("releaseLock") { _, _ ->
            if (!wState.released) {
                wState.released = true
                if (wsState.activeWriter === wState) {
                    wsState.activeWriter = null
                }
            }
            Undefined
        })
        return writer
    }

    private fun installTransformStreamClasses() {
        transformControllerCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
                throw JSError.Thrown(createJsError("TypeError", "Illegal constructor"))
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.Thrown(createJsError("TypeError", "Illegal constructor"))
            override fun name(): String = "TransformStreamDefaultController"
        }
        applyToStringTag(transformControllerCtor, "TransformStreamDefaultController")

        transformStreamCtor = object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val transformer = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }
                val writableStrategy = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val readableStrategy = params.getOrNull(2)?.takeIf { it !== Undefined && it !== Null }

                if (transformer != null) {
                    val rType = transformer.get("readableType", Scopable.OR_NULL)
                    if (rType != null && rType !== Undefined) {
                        throw JSError.Thrown(createJsError("RangeError", "readableType is not supported"))
                    }
                    val wType = transformer.get("writableType", Scopable.OR_NULL)
                    if (wType != null && wType !== Undefined) {
                        throw JSError.Thrown(createJsError("RangeError", "writableType is not supported"))
                    }
                }

                val readableCtor = readableStreamCtorProvider?.invoke()
                    ?: (jsGlobal.get("ReadableStream", Scopable.OR_NULL) as? BaseFunction)
                    ?: throw JSError.Thrown(createJsError("TypeError", "ReadableStream constructor is unavailable"))

                val startFn = transformer?.get("start", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction
                val transformFn = transformer?.get("transform", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction
                val flushFn = transformer?.get("flush", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction
                val cancelFn = transformer?.get("cancel", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null } as? BaseFunction

                var readableController: GenericObject? = null
                var writableController: GenericObject? = null
                var readableClosedOrErrored = false

                fun errorReadable(err: BaseObject) {
                    if (readableClosedOrErrored) return
                    readableClosedOrErrored = true
                    val ctrl = readableController ?: return
                    try {
                        (ctrl.get("error", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl, err)
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                    }
                }

                fun closeReadable() {
                    if (readableClosedOrErrored) return
                    readableClosedOrErrored = true
                    val ctrl = readableController ?: return
                    try {
                        (ctrl.get("close", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl)
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                    }
                }

                fun errorWritable(err: BaseObject) {
                    val ctrl = writableController ?: return
                    try {
                        (ctrl.get("error", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl, err)
                    } catch (t: Throwable) {
                        if (t is CancellationException || t is Error) throw t
                    }
                }

                val effectiveReadableStrategy = readableStrategy ?: GenericObject(jsGlobal).apply {
                    set("highWaterMark", jsGlobal.wrap(1.0))
                }

                val readableSource = GenericObject(jsGlobal).apply {
                    set("start", fn("tsReadableStart") { _, a ->
                        readableController = a.getOrNull(0) as? GenericObject
                        Undefined
                    })
                    set("cancel", fn("tsReadableCancel") { _, a ->
                        readableClosedOrErrored = true
                        val reason = a.getOrNull(0) ?: Undefined
                        if (cancelFn != null && transformer != null) {
                            try {
                                val r = cancelFn.call(transformer, reason)
                                errorWritable(reason)
                                return@fn wrapAsPromise(r)
                            } catch (t: Throwable) {
                                val err = extractThrownError(t, "TransformStream cancel error")
                                errorWritable(err)
                                return@fn rejectedPromise(err)
                            }
                        }
                        errorWritable(reason)
                        resolvedPromise(Undefined)
                    })
                }
                val readableInst = readableCtor.construct(readableSource, effectiveReadableStrategy)

                val transformController = GenericObject(transformControllerCtor, jsGlobal).apply {
                    defineProperty("desiredSize", fn("get_desiredSize") { _, _ ->
                        readableController?.get("desiredSize", Scopable.OR_NULL) ?: Null
                    }, jsGlobal.NOOP)
                    setHidden("enqueue", fn("enqueue") { _, a ->
                        val chunk = a.getOrNull(0) ?: Undefined
                        val ctrl = readableController
                            ?: throw JSError.Thrown(createJsError("TypeError", "TransformStream readable controller not ready"))
                        if (readableClosedOrErrored) {
                            throw JSError.Thrown(createJsError("TypeError", "Readable side is closed or errored"))
                        }
                        try {
                            (ctrl.get("enqueue", Scopable.OR_NULL) as? BaseFunction)?.call(ctrl, chunk)
                        } catch (t: Throwable) {
                            val err = extractThrownError(t, "Failed to enqueue transformed chunk")
                            errorWritable(err)
                            throw JSError.Thrown(err)
                        }
                        Undefined
                    })
                    setHidden("terminate", fn("terminate") { _, _ ->
                        closeReadable()
                        errorWritable(createJsError("TypeError", "TransformStream has been terminated"))
                        Undefined
                    })
                    setHidden("error", fn("error") { _, a ->
                        val reason = a.getOrNull(0) ?: createJsError("TypeError", "TransformStream errored")
                        errorReadable(reason)
                        errorWritable(reason)
                        Undefined
                    })
                }

                val writableSink = GenericObject(jsGlobal).apply {
                    set("start", fn("tsWritableStart") { _, a ->
                        writableController = a.getOrNull(0) as? GenericObject
                        if (startFn != null && transformer != null) {
                            startFn.call(transformer, transformController)
                        } else {
                            Undefined
                        }
                    })
                    set("write", fn("tsWritableWrite") { _, a ->
                        val chunk = a.getOrNull(0) ?: Undefined
                        if (transformFn == null || transformer == null) {
                            val enqFn = transformController.get("enqueue", Scopable.OR_NULL) as BaseFunction
                            enqFn.call(transformController, chunk)
                            return@fn resolvedPromise(Undefined)
                        }
                        try {
                            val res = transformFn.call(transformer, chunk, transformController)
                            val p = newPromise()
                            wrapAsPromise(res).then(
                                fn("onTransformOk") { _, _ ->
                                    p.resolve(Undefined)
                                    Undefined
                                },
                                fn("onTransformErr") { _, errArgs ->
                                    val err = errArgs.getOrNull(0) ?: Undefined
                                    errorReadable(err)
                                    p.reject(err)
                                    Undefined
                                }
                            )
                            p
                        } catch (t: Throwable) {
                            val err = extractThrownError(t, "TransformStream transform error")
                            errorReadable(err)
                            rejectedPromise(err)
                        }
                    })
                    set("close", fn("tsWritableClose") { _, _ ->
                        if (flushFn == null || transformer == null) {
                            closeReadable()
                            return@fn resolvedPromise(Undefined)
                        }
                        try {
                            val res = flushFn.call(transformer, transformController)
                            val p = newPromise()
                            wrapAsPromise(res).then(
                                fn("onFlushOk") { _, _ ->
                                    closeReadable()
                                    p.resolve(Undefined)
                                    Undefined
                                },
                                fn("onFlushErr") { _, errArgs ->
                                    val err = errArgs.getOrNull(0) ?: Undefined
                                    errorReadable(err)
                                    p.reject(err)
                                    Undefined
                                }
                            )
                            p
                        } catch (t: Throwable) {
                            val err = extractThrownError(t, "TransformStream flush error")
                            errorReadable(err)
                            rejectedPromise(err)
                        }
                    })
                    set("abort", fn("tsWritableAbort") { _, a ->
                        val reason = a.getOrNull(0) ?: Undefined
                        errorReadable(reason)
                        if (cancelFn != null && transformer != null) {
                            try {
                                return@fn wrapAsPromise(cancelFn.call(transformer, reason))
                            } catch (t: Throwable) {
                                return@fn rejectedPromise(extractThrownError(t, "TransformStream abort error"))
                            }
                        }
                        resolvedPromise(Undefined)
                    })
                }

                val effectiveWritableStrategy = writableStrategy ?: GenericObject(jsGlobal).apply {
                    set("highWaterMark", jsGlobal.wrap(1.0))
                }
                val writableInst = writableStreamCtor.construct(writableSink, effectiveWritableStrategy)

                val tsInst = GenericObject(this, jsGlobal)
                tsInst.defineProperty("readable", fn("get_readable") { _, _ -> readableInst }, jsGlobal.NOOP)
                tsInst.defineProperty("writable", fn("get_writable") { _, _ -> writableInst }, jsGlobal.NOOP)
                return tsInst
            }
            override fun name(): String = "TransformStream"
        }
        applyToStringTag(transformStreamCtor, "TransformStream")

        windowObj.setHidden("TransformStreamDefaultController", transformControllerCtor)
        jsGlobal.setHidden("TransformStreamDefaultController", transformControllerCtor)
        windowObj.setHidden("TransformStream", transformStreamCtor)
        jsGlobal.setHidden("TransformStream", transformStreamCtor)
    }

    private fun applyToStringTag(ctor: AbstractFunction, tag: String) {
        val sym = jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance ?: return
        val proto = ctor.prototype() as? GenericObject ?: return
        proto.set(sym, jsGlobal.wrap(tag))
    }

    private fun newPromise(): JSPromise.Instance =
        JSPromise.Instance(jsGlobal, jsGlobal.Promise)

    private fun resolvedPromise(value: BaseObject): JSPromise.Instance =
        newPromise().apply { resolve(value) }

    private fun rejectedPromise(reason: BaseObject): JSPromise.Instance =
        newPromise().apply { reject(reason) }

    private fun wrapAsPromise(value: BaseObject): JSPromise.Instance {
        if (value is JSPromise.Instance) return value
        return newPromise().apply { resolve(value) }
    }

    private fun extractThrownError(t: Throwable, fallbackMsg: String): BaseObject {
        if (t is JSError.Thrown) return t.what
        if (t is JSError.JavaException) return createJsError("TypeError", t.message)
        return createJsError("TypeError", t.message ?: fallbackMsg)
    }

    private fun createJsError(kind: String, message: String): BaseObject {
        val ctor = jsGlobal.get(kind, Scopable.OR_NULL) as? BaseFunction
        if (ctor != null) return ctor.construct(jsGlobal.wrap(message))
        return JSError.Instance(
            jsGlobal.String!!, jsGlobal.Error, jsGlobal.Symbol.iteratorSymbol, jsGlobal.Number!!,
            kind, message, "$kind: $message"
        )
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
