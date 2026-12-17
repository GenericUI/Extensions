@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.compiler.cache.NjsCompilationCache
import com.nexustools.njs.runtime.AbstractArray
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.Date
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Symbol
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Uint8ClampedArray
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.random.Random

/**
 * Installs real multi-threaded Web Workers onto an NJS worker runtime:
 * - `Worker(scriptURL, options)` running each worker in an isolated NJS [Global] on a dedicated
 *   background coroutine/thread with `self` (`DedicatedWorkerGlobalScope`), `postMessage`, `close`,
 *   `importScripts`, `console`, timers, `TextEncoder`/`TextDecoder`, `atob`/`btoa`, `crypto`, and `fetch`.
 * - `SharedWorker(scriptURL, options)` sharing one worker context per normalized `(origin, scriptURL, name)`
 *   via cross-thread `MessagePort` pairs and dispatching `onconnect` (`MessageEvent` with `ports`).
 * - `MessageChannel` / `MessagePort` if not already present on `jsGlobal`.
 */
class NjsWebWorkersBridge(
    private val jsGlobal: Global,
    private val engine: WebAlienDocumentEngine,
    private val scheduler: NjsEventScheduler,
    private val events: NjsDomEventSystem,
    private val windowObj: GenericObject = jsGlobal,
    var workersEnabledProvider: () -> Boolean = { engine.capabilities.isEnabled(WebViewCapabilities.FEATURE_WORKERS, true) },
    var scriptLoader: ((rawUrl: String, baseUrl: String) -> Pair<Boolean, String>)? = null,
    var fetchHook: ((url: String, init: BaseObject?, workerGlobal: Global) -> BaseObject)? = null,
    var onConsoleLog: (String, String) -> Unit = { _, _ -> },
    private val njsCompilationCache: NjsCompilationCache? = null
) {
    private sealed class ClonedValue {
        object JsUndefined : ClonedValue()
        object JsNull : ClonedValue()
        class Bool(val value: Boolean) : ClonedValue()
        class Num(val value: Double) : ClonedValue()
        class Str(val value: String) : ClonedValue()
        class Bytes(val bytes: ByteArray) : ClonedValue()
        class DateVal(val timestamp: Double) : ClonedValue()
        class Arr(val items: List<ClonedValue>) : ClonedValue()
        class Obj(val entries: Map<String, ClonedValue>) : ClonedValue()
        class Port(val endpoint: CrossThreadPortEnd) : ClonedValue()
    }

    private class CrossThreadPortEnd(
        val origin: String
    ) {
        val lock = KNodePlatformLock()
        var started: Boolean = false
        var closed: Boolean = false
        lateinit var peer: CrossThreadPortEnd
        val pendingMessages = ArrayDeque<Pair<ClonedValue, List<CrossThreadPortEnd>>>()
        var onmessageFn: BaseObject = Null
        var jsPortObj: GenericObject? = null
        var wakeSignal: Channel<Unit>? = null

        fun enqueueMessage(payload: ClonedValue, transferred: List<CrossThreadPortEnd>) {
            val shouldWake = lock.withLock {
                if (closed) false
                else {
                    pendingMessages.addLast(payload to transferred)
                    started
                }
            }
            if (shouldWake) {
                wakeSignal?.trySend(Unit)
            }
        }

        fun markStarted() {
            val hasPending = lock.withLock {
                if (started) false
                else {
                    started = true
                    pendingMessages.isNotEmpty()
                }
            }
            if (hasPending) {
                wakeSignal?.trySend(Unit)
            }
        }

        fun close() {
            lock.withLock {
                closed = true
                pendingMessages.clear()
            }
        }

        fun drainIfStarted(): List<Pair<ClonedValue, List<CrossThreadPortEnd>>> {
            return lock.withLock {
                if (closed || !started || pendingMessages.isEmpty()) emptyList()
                else {
                    val items = pendingMessages.toList()
                    pendingMessages.clear()
                    items
                }
            }
        }
    }

    private sealed class WorkerCommand {
        class PostMessage(val payload: ClonedValue, val ports: List<CrossThreadPortEnd>) : WorkerCommand()
        class ConnectPort(val workerPort: CrossThreadPortEnd) : WorkerCommand()
        object Shutdown : WorkerCommand()
    }

    private sealed class MainInboundEvent {
        class WorkerMessage(
            val workerJs: GenericObject,
            val origin: String,
            val payload: ClonedValue,
            val ports: List<CrossThreadPortEnd>
        ) : MainInboundEvent()

        class WorkerError(
            val targetJs: GenericObject,
            val message: String,
            val filename: String
        ) : MainInboundEvent()

        class WorkerTerminated(
            val worker: WorkerRuntimeInstance
        ) : MainInboundEvent()
    }

    private data class SharedWorkerKey(
        val origin: String,
        val scriptUrl: String,
        val name: String
    )

    private inner class WorkerRuntimeInstance(
        val isShared: Boolean,
        val scriptUrl: String,
        val docOrigin: String,
        val workerName: String,
        val workerType: String,
        val primaryTargetJs: GenericObject,
        val preloadedScript: Pair<Boolean, String>? = null
    ) {
        val terminated = AtomicBoolean(false)
        val cmdLock = KNodePlatformLock()
        val commands = ArrayDeque<WorkerCommand>()
        val wakeSignal = Channel<Unit>(Channel.CONFLATED)
        val attachedPorts = ArrayList<CrossThreadPortEnd>()
        var job: Job? = null

        fun enqueueCommand(cmd: WorkerCommand) {
            if (terminated.load() && cmd !is WorkerCommand.Shutdown) return
            cmdLock.withLock {
                commands.addLast(cmd)
            }
            wakeSignal.trySend(Unit)
        }

        fun terminate() {
            if (!terminated.compareAndSet(expectedValue = false, newValue = true)) return
            cmdLock.withLock {
                commands.clear()
                for (p in attachedPorts) {
                    p.close()
                }
                attachedPorts.clear()
            }
            wakeSignal.trySend(Unit)
            wakeSignal.close()
            job?.cancel()
            job = null
        }

        fun start() {
            job = workerScope.launch {
                runWorkerLoop()
            }
        }

        private suspend fun runWorkerLoop() {
            val cache = njsCompilationCache
                ?: (jsGlobal.compiler as? RuntimeCompiler)?.compilationCache
                ?: RuntimeCompiler.compilationCache
            val subCompiler = RuntimeCompiler(cache)
            val subGlobal = Global(subCompiler).apply { initStandards() }
            var subSchedulerRef: NjsEventScheduler? = null
            var subEventsRef: NjsDomEventSystem? = null
            try {
                val subScope = Scope(subGlobal)
                val subScheduler = NjsEventScheduler(isolatedMicrotasks = true).also { sched ->
                    sched.onError = { err ->
                        val msg = err.message ?: err::class.simpleName ?: "WorkerError"
                        onConsoleLog("error", "Worker[$workerName] error: $msg")
                        enqueueMainInbound(MainInboundEvent.WorkerError(primaryTargetJs, msg, scriptUrl))
                    }
                }
                subSchedulerRef = subScheduler
                subGlobal.microtaskSink = { task -> subScheduler.queueMicrotask(task) }

                subScope.enter()
                val subEvents = try {
                    NjsEs6Polyfills.install(subGlobal, subScheduler)
                    NjsDomEventSystem(subGlobal, subScheduler).apply {
                        windowObject = subGlobal
                        attachEventTargetMethods(subGlobal, subGlobal)
                        installConstructors()
                    }
                } finally {
                    subScope.exit()
                }
                subEventsRef = subEvents

                val subMessagePortCtor = installWorkerGlobalScope(subGlobal, subScheduler, subEvents)

                val (loadedOk, loadedText) = preloadedScript ?: try {
                    loadWorkerScript(scriptUrl, engine.document.url)
                } catch (t: Throwable) {
                    false to (t.message ?: "Failed loading worker script")
                }

                if (!loadedOk) {
                    if (!terminated.load()) {
                        enqueueMainInbound(
                            MainInboundEvent.WorkerError(
                                primaryTargetJs,
                                "Failed to load worker script '$scriptUrl': $loadedText",
                                scriptUrl
                            )
                        )
                        terminated.store(true)
                    }
                    return
                }

                subScope.enter()
                try {
                    val code = NjsEs6Preprocessor.preprocess(loadedText)
                    val compiled = NjsCompileSync.withLock {
                        subCompiler.compile(code, scriptUrl, false)
                    }
                    compiled.exec(subGlobal, subScope)
                    subScheduler.drainMicrotasks()
                } catch (t: Throwable) {
                    val msg = formatJsError(t)
                    onConsoleLog("error", "Worker[$workerName] execution error: $msg")
                    enqueueMainInbound(MainInboundEvent.WorkerError(primaryTargetJs, msg, scriptUrl))
                } finally {
                    subScope.exit()
                }

                while (!terminated.load()) {
                    val cmdBatch = cmdLock.withLock {
                        if (commands.isEmpty()) emptyList()
                        else {
                            val copy = commands.toList()
                            commands.clear()
                            copy
                        }
                    }
                    val portSnapshot = cmdLock.withLock { attachedPorts.toList() }

                    if (cmdBatch.isNotEmpty() || portSnapshot.isNotEmpty() || subScheduler.hasImminentTimers(16.0)) {
                        subScope.enter()
                        try {
                            for (cmd in cmdBatch) {
                                if (terminated.load()) break
                                when (cmd) {
                                    is WorkerCommand.Shutdown -> {
                                        terminated.store(true)
                                    }
                                    is WorkerCommand.PostMessage -> {
                                        if (!isShared) {
                                            val des = deserializeValue(subGlobal, subMessagePortCtor, subEvents, cmd.payload, wakeSignal) { end ->
                                                cmdLock.withLock { if (!attachedPorts.contains(end)) attachedPorts.add(end) }
                                            }
                                            val portObjs = cmd.ports.map { end ->
                                                cmdLock.withLock { if (!attachedPorts.contains(end)) attachedPorts.add(end) }
                                                end.wakeSignal = wakeSignal
                                                wrapPortEndpoint(subGlobal, subMessagePortCtor, subEvents, end)
                                            }
                                            val msgEvt = createMessageEvent(subGlobal, subEvents, "message", des, docOrigin, portObjs)
                                            subEvents.dispatchEventObject(subGlobal, msgEvt)
                                            subScheduler.drainMicrotasks()
                                        }
                                    }
                                    is WorkerCommand.ConnectPort -> {
                                        if (isShared) {
                                            cmd.workerPort.wakeSignal = wakeSignal
                                            cmdLock.withLock { attachedPorts.add(cmd.workerPort) }
                                            val portJs = wrapPortEndpoint(subGlobal, subMessagePortCtor, subEvents, cmd.workerPort)
                                            val connectEvt = createMessageEvent(
                                                subGlobal,
                                                subEvents,
                                                "connect",
                                                Null,
                                                docOrigin,
                                                listOf(portJs),
                                                source = portJs
                                            )
                                            subEvents.dispatchEventObject(subGlobal, connectEvt)
                                            subScheduler.drainMicrotasks()
                                        }
                                    }
                                }
                            }

                            if (!terminated.load()) {
                                for (pEnd in portSnapshot) {
                                    val msgs = pEnd.drainIfStarted()
                                    val portJs = pEnd.jsPortObj ?: continue
                                    for ((payload, xfer) in msgs) {
                                        if (terminated.load()) break
                                        val des = deserializeValue(subGlobal, subMessagePortCtor, subEvents, payload, wakeSignal) { end ->
                                            cmdLock.withLock { if (!attachedPorts.contains(end)) attachedPorts.add(end) }
                                        }
                                        val xferObjs = xfer.map { end ->
                                            cmdLock.withLock { if (!attachedPorts.contains(end)) attachedPorts.add(end) }
                                            end.wakeSignal = wakeSignal
                                            wrapPortEndpoint(subGlobal, subMessagePortCtor, subEvents, end)
                                        }
                                        val msgEvt = createMessageEvent(subGlobal, subEvents, "message", des, pEnd.origin, xferObjs)
                                        subEvents.dispatchEventObject(portJs, msgEvt)
                                        subScheduler.drainMicrotasks()
                                    }
                                }
                            }

                            if (!terminated.load()) {
                                subScheduler.flushReadyTimersAndPump(maxTimers = 32)
                            }
                        } catch (t: Throwable) {
                            val msg = formatJsError(t)
                            onConsoleLog("error", "Worker[$workerName] loop error: $msg")
                            enqueueMainInbound(MainInboundEvent.WorkerError(primaryTargetJs, msg, scriptUrl))
                        } finally {
                            subScope.exit()
                        }
                    }

                    if (terminated.load()) break
                    val waitMs = if (subScheduler.hasImminentTimers(200.0)) 10L else 100L
                    withTimeoutOrNull(waitMs) {
                        wakeSignal.receive()
                    }
                }
            } finally {
                subSchedulerRef?.clearAll()
                subEventsRef?.clearAll()
                subGlobal.close()
                enqueueMainInbound(MainInboundEvent.WorkerTerminated(this))
            }
        }

        private fun installWorkerGlobalScope(
            subGlobal: Global,
            subScheduler: NjsEventScheduler,
            subEvents: NjsDomEventSystem
        ): AbstractFunction {
            subGlobal.setHidden("self", subGlobal)
            subGlobal.setHidden("globalThis", subGlobal)
            subGlobal.setHidden("name", subGlobal.wrap(workerName))
            subGlobal.setHidden("isSecureContext", subGlobal.wrap(scriptUrl.startsWith("https://", ignoreCase = true)))
            subGlobal.setHidden("origin", subGlobal.wrap(docOrigin))

            val scopeCtorName = if (isShared) "SharedWorkerGlobalScope" else "DedicatedWorkerGlobalScope"
            val workerScopeCtor = object : AbstractFunction(subGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
                override fun name(): String = scopeCtorName
            }
            subGlobal.setHidden("WorkerGlobalScope", workerScopeCtor)
            subGlobal.setHidden(scopeCtorName, workerScopeCtor)

            val subMessagePortCtor = object : AbstractFunction(subGlobal) {
                init {
                    val etProto = (subGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
                    if (etProto != null) (prototype() as? GenericObject)?.setPrototypeOf(etProto)
                }
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
                override fun construct(vararg params: BaseObject): BaseObject =
                    throw JSError.Thrown(createJsError(subGlobal, "TypeError", "Illegal constructor"))
                override fun name(): String = "MessagePort"
            }
            subGlobal.setHidden("MessagePort", subMessagePortCtor)

            val subMessageChannelCtor = object : AbstractFunction(subGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
                override fun construct(vararg params: BaseObject): BaseObject {
                    val (e1, e2) = createCrossThreadPortPair(docOrigin, wakeSignal, wakeSignal)
                    cmdLock.withLock {
                        attachedPorts.add(e1)
                        attachedPorts.add(e2)
                    }
                    val p1 = wrapPortEndpoint(subGlobal, subMessagePortCtor, subEvents, e1)
                    val p2 = wrapPortEndpoint(subGlobal, subMessagePortCtor, subEvents, e2)
                    return GenericObject(this, subGlobal).apply {
                        setHidden("port1", p1)
                        setHidden("port2", p2)
                    }
                }
                override fun name(): String = "MessageChannel"
            }
            subGlobal.setHidden("MessageChannel", subMessageChannelCtor)

            if (isShared) {
                subGlobal.setHidden("onconnect", Null)
            } else {
                subGlobal.setHidden("onmessage", Null)
                subGlobal.setHidden("onmessageerror", Null)
                subGlobal.setHidden("postMessage", fn(subGlobal, "postMessage") { _, args ->
                    if (terminated.load()) return@fn Undefined
                    val msg = args.getOrNull(0) ?: Undefined
                    val xferPorts = extractTransferredPorts(args.getOrNull(1))
                    if (xferPorts.isNotEmpty()) {
                        cmdLock.withLock { attachedPorts.removeAll(xferPorts.toSet()) }
                    }
                    val cloned = serializeValue(msg)
                    enqueueMainInbound(MainInboundEvent.WorkerMessage(primaryTargetJs, docOrigin, cloned, xferPorts))
                    Undefined
                })
            }
            subGlobal.setHidden("onerror", Null)

            subGlobal.setHidden("close", fn(subGlobal, "close") { _, _ ->
                terminated.store(true)
                wakeSignal.trySend(Unit)
                Undefined
            })

            subGlobal.setHidden("importScripts", fn(subGlobal, "importScripts") { _, args ->
                for (arg in args) {
                    if (arg === Undefined || arg === Null) continue
                    val raw = arg.toString()
                    val resolved = engine.resourceLoader.resolveUrl(raw, scriptUrl)
                    val (ok, srcText) = loadWorkerScript(resolved, scriptUrl)
                    if (!ok) {
                        throw JSError.Thrown(createDomException(subGlobal, "Failed to importScript '$raw': $srcText", "NetworkError"))
                    }
                    val processed = NjsEs6Preprocessor.preprocess(srcText)
                    val s = Scope.current() ?: Scope(subGlobal)
                    val compiled = NjsCompileSync.withLock {
                        (subGlobal.compiler as RuntimeCompiler).compile(processed, resolved, false)
                    }
                    compiled.exec(subGlobal, s)
                }
                Undefined
            })

            installWorkerConsole(subGlobal)
            installWorkerLocationAndNavigator(subGlobal)
            installWorkerTimers(subGlobal, subScheduler)
            installWorkerEncodingAndCrypto(subGlobal)
            installWorkerFetch(subGlobal)
            return subMessagePortCtor
        }

        private fun installWorkerConsole(subGlobal: Global) {
            val consoleObj = GenericObject(subGlobal)
            fun emit(level: String, args: Array<out BaseObject>): BaseObject {
                val msg = args.joinToString(" ") {
                    when (it) {
                        Undefined -> "undefined"
                        Null -> "null"
                        is JSString.Instance -> it.string
                        else -> it.toString()
                    }
                }
                onConsoleLog(level, msg)
                return Undefined
            }
            for (lvl in listOf("debug", "info", "log", "warn", "error")) {
                consoleObj.setHidden(lvl, fn(subGlobal, lvl) { _, a -> emit(lvl, a) })
            }
            consoleObj.setHidden("assert", fn(subGlobal, "assert") { _, a ->
                if (a.getOrNull(0)?.toBool() != true) {
                    val rest = if (a.size > 1) a.copyOfRange(1, a.size) else arrayOf(subGlobal.wrap("Assertion failed"))
                    emit("error", rest)
                }
                Undefined
            })
            subGlobal.setHidden("console", consoleObj)
        }

        private fun installWorkerLocationAndNavigator(subGlobal: Global) {
            val loc = GenericObject(subGlobal).apply {
                setHidden("href", subGlobal.wrap(scriptUrl))
                setHidden("origin", subGlobal.wrap(docOrigin))
                val scheme = scriptUrl.substringBefore(':', "about") + ":"
                setHidden("protocol", subGlobal.wrap(scheme))
                val after = if ("://" in scriptUrl) scriptUrl.substringAfter("://") else ""
                val authority = after.substringBefore('/')
                val host = authority.substringBefore(':')
                val port = if (':' in authority) authority.substringAfter(':') else ""
                val path = if ('/' in after) "/" + after.substringAfter('/') else "/"
                setHidden("host", subGlobal.wrap(authority))
                setHidden("hostname", subGlobal.wrap(host))
                setHidden("port", subGlobal.wrap(port))
                setHidden("pathname", subGlobal.wrap(path.substringBefore('?').substringBefore('#')))
                setHidden("search", subGlobal.wrap(if ('?' in path) "?" + path.substringAfter('?').substringBefore('#') else ""))
                setHidden("hash", subGlobal.wrap(if ('#' in path) "#" + path.substringAfter('#') else ""))
                setHidden("toString", fn(subGlobal, "toString") { _, _ -> subGlobal.wrap(scriptUrl) })
            }
            subGlobal.setHidden("location", loc)

            val nav = GenericObject(subGlobal).apply {
                setHidden("userAgent", subGlobal.wrap(engine.resourceLoader.defaultUserAgent))
                setHidden("language", subGlobal.wrap("en-US"))
                setHidden("languages", GenericArray(subGlobal, subGlobal.Array, arrayOf(subGlobal.wrap("en-US"), subGlobal.wrap("en"))))
                setHidden("platform", subGlobal.wrap("Win32"))
                setHidden("hardwareConcurrency", subGlobal.wrap(8.0))
                setHidden("onLine", subGlobal.wrap(true))
            }
            subGlobal.setHidden("navigator", nav)
        }

        private fun installWorkerTimers(subGlobal: Global, subScheduler: NjsEventScheduler) {
            fun makeSetter(isInterval: Boolean): AbstractFunction = fn(subGlobal, if (isInterval) "setInterval" else "setTimeout") { _, params ->
                val rawCb = params.getOrNull(0)
                val delay = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.toDouble() ?: 0.0
                val fnArgs = if (params.size > 2) params.copyOfRange(2, params.size) else emptyArray()
                val cb: () -> Unit = when (rawCb) {
                    is BaseFunction -> ({
                        rawCb.call(subGlobal, *fnArgs)
                        Unit
                    })
                    is JSString.Instance -> ({
                        val s = Scope.current() ?: Scope(subGlobal)
                        val compiled = NjsCompileSync.withLock {
                            (subGlobal.compiler as RuntimeCompiler).compile(NjsEs6Preprocessor.preprocess(rawCb.string), scriptUrl, false)
                        }
                        compiled.exec(subGlobal, s)
                        Unit
                    })
                    else -> ({})
                }
                val id = if (isInterval) subScheduler.setInterval(delay, cb) else subScheduler.setTimeout(delay, cb)
                subGlobal.wrap(id.toDouble())
            }
            subGlobal.setHidden("setTimeout", makeSetter(false))
            subGlobal.setHidden("setInterval", makeSetter(true))
            val clearFn = fn(subGlobal, "clearTimer") { _, params ->
                params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.let { subScheduler.clearTimer(it) }
                Undefined
            }
            subGlobal.setHidden("clearTimeout", clearFn)
            subGlobal.setHidden("clearInterval", clearFn)
        }

        private fun installWorkerEncodingAndCrypto(subGlobal: Global) {
            val textEncoderCtor = object : AbstractFunction(subGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
                override fun construct(vararg params: BaseObject): BaseObject {
                    return GenericObject(this, subGlobal).apply {
                        setHidden("encoding", subGlobal.wrap("utf-8"))
                        setHidden("encode", fn(subGlobal, "encode") { _, p ->
                            val bytes = (p.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()).encodeToByteArray()
                            val u8Ctor = subGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                            Uint8Array.Instance(subGlobal, u8Ctor, bytes)
                        })
                    }
                }
                override fun name(): String = "TextEncoder"
            }
            val textDecoderCtor = object : AbstractFunction(subGlobal) {
                override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
                override fun construct(vararg params: BaseObject): BaseObject {
                    val enc = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase() ?: "utf-8"
                    return GenericObject(this, subGlobal).apply {
                        setHidden("encoding", subGlobal.wrap(enc))
                        setHidden("decode", fn(subGlobal, "decode") { _, p ->
                            val input = p.getOrNull(0)
                            if (input == null || input === Undefined || input === Null) {
                                subGlobal.wrap("")
                            } else {
                                subGlobal.wrap(extractBytesFromJs(input).decodeToString())
                            }
                        })
                    }
                }
                override fun name(): String = "TextDecoder"
            }
            subGlobal.setHidden("TextEncoder", textEncoderCtor)
            subGlobal.setHidden("TextDecoder", textDecoderCtor)
            subGlobal.setHidden("btoa", fn(subGlobal, "btoa") { _, p ->
                val raw = p.getOrNull(0)?.toString().orEmpty()
                val bytes = ByteArray(raw.length) { idx -> raw[idx].code.toByte() }
                subGlobal.wrap(base64Encode(bytes))
            })
            subGlobal.setHidden("atob", fn(subGlobal, "atob") { _, p ->
                val raw = p.getOrNull(0)?.toString().orEmpty()
                val decoded = base64Decode(raw)
                    ?: throw JSError.Thrown(createDomException(subGlobal, "Invalid base64 string", "InvalidCharacterError"))
                subGlobal.wrap(buildString(decoded.size) {
                    for (b in decoded) append((b.toInt() and 0xFF).toChar())
                })
            })
            val cryptoObj = GenericObject(subGlobal).apply {
                setHidden("getRandomValues", fn(subGlobal, "getRandomValues") { _, p ->
                    val arr = p.getOrNull(0) ?: throw JSError.Thrown(createJsError(subGlobal, "TypeError", "Expected TypedArray"))
                    if (arr is Uint8Array.Instance) {
                        val storage = arr.arrayStorage
                        if (storage != null) {
                            Random.nextBytes(storage)
                        }
                    } else if (arr is AbstractArray<*>) {
                        val len = arr.length()
                        for (i in 0 until len) {
                            arr.set(i, subGlobal.wrap((Random.nextInt(256)).toDouble()))
                        }
                    }
                    arr
                })
                setHidden("randomUUID", fn(subGlobal, "randomUUID") { _, _ ->
                    val b = Random.nextBytes(16)
                    b[6] = ((b[6].toInt() and 0x0F) or 0x40).toByte()
                    b[8] = ((b[8].toInt() and 0x3F) or 0x80).toByte()
                    val hex = buildString(36) {
                        for (i in 0 until 16) {
                            if (i == 4 || i == 6 || i == 8 || i == 10) append('-')
                            val v = b[i].toInt() and 0xFF
                            append("0123456789abcdef"[v ushr 4])
                            append("0123456789abcdef"[v and 0x0F])
                        }
                    }
                    subGlobal.wrap(hex)
                })
            }
            subGlobal.setHidden("crypto", cryptoObj)
        }

        private fun installWorkerFetch(subGlobal: Global) {
            subGlobal.setHidden("fetch", fn(subGlobal, "fetch") { _, p ->
                val urlArg = p.getOrNull(0)?.toString().orEmpty()
                val initArg = p.getOrNull(1)
                val hook = fetchHook
                if (hook != null) {
                    return@fn hook(urlArg, initArg, subGlobal)
                }
                val promise = JSPromise.Instance(subGlobal, subGlobal.Promise)
                try {
                    val method = initArg?.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase()
                        ?: "GET"
                    val res = engine.resourceLoader.loadSync(
                        rawUrl = urlArg,
                        baseUrl = scriptUrl,
                        method = method
                    )
                    val respObj = GenericObject(subGlobal).apply {
                        setHidden("url", subGlobal.wrap(res.url))
                        setHidden("status", subGlobal.wrap(res.status.toDouble()))
                        setHidden("statusText", subGlobal.wrap(res.statusText))
                        setHidden("ok", subGlobal.wrap(res.ok))
                        setHidden("text", fn(subGlobal, "text") { _, _ ->
                            JSPromise.Instance(subGlobal, subGlobal.Promise).apply {
                                resolve(subGlobal.wrap(res.bytes.decodeToString()))
                            }
                        })
                        setHidden("json", fn(subGlobal, "json") { _, _ ->
                            val jp = JSPromise.Instance(subGlobal, subGlobal.Promise)
                            try {
                                val jsonMod = subGlobal.get("JSON", Scopable.OR_NULL)
                                val parseFn = jsonMod?.get("parse", Scopable.OR_NULL) as? BaseFunction
                                val parsed = parseFn?.call(jsonMod, subGlobal.wrap(res.bytes.decodeToString())) ?: Null
                                jp.resolve(parsed)
                            } catch (t: Throwable) {
                                jp.reject(createJsError(subGlobal, "SyntaxError", t.message ?: "Invalid JSON"))
                            }
                            jp
                        })
                        setHidden("arrayBuffer", fn(subGlobal, "arrayBuffer") { _, _ ->
                            val u8Ctor = subGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                            val u8 = Uint8Array.Instance(subGlobal, u8Ctor, res.bytes.copyOf())
                            val ab = GenericObject(subGlobal).apply {
                                setHidden("byteLength", subGlobal.wrap(res.bytes.size.toDouble()))
                                setHidden("__bytes", u8)
                            }
                            JSPromise.Instance(subGlobal, subGlobal.Promise).apply { resolve(ab) }
                        })
                    }
                    promise.resolve(respObj)
                } catch (t: Throwable) {
                    promise.reject(createJsError(subGlobal, "TypeError", t.message ?: "Worker fetch failed"))
                }
                promise
            })
        }
    }

    private val stateLock = KNodePlatformLock()
    private val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val dedicatedWorkers = ArrayList<WorkerRuntimeInstance>()
    private val sharedWorkers = LinkedHashMap<SharedWorkerKey, WorkerRuntimeInstance>()
    private val mainPorts = ArrayList<CrossThreadPortEnd>()
    private val mainInboundQueue = ArrayDeque<MainInboundEvent>()

    private lateinit var mainMessagePortCtor: AbstractFunction
    private lateinit var workerCtor: AbstractFunction
    private lateinit var sharedWorkerCtor: AbstractFunction

    fun install() {
        ensureMessageChannelAndPortInstalled()
        installWorkerConstructor()
        installSharedWorkerConstructor()
    }

    fun hasActiveWorkers(): Boolean = stateLock.withLock {
        dedicatedWorkers.any { !it.terminated.load() } || sharedWorkers.values.any { !it.terminated.load() }
    }

    fun activeWorkerCount(): Int = stateLock.withLock {
        dedicatedWorkers.count { !it.terminated.load() } + sharedWorkers.values.count { !it.terminated.load() }
    }

    fun pump(): Int {
        var dispatched = 0
        val eventsBatch = stateLock.withLock {
            if (mainInboundQueue.isEmpty()) emptyList()
            else {
                val list = mainInboundQueue.toList()
                mainInboundQueue.clear()
                list
            }
        }

        for (ev in eventsBatch) {
            when (ev) {
                is MainInboundEvent.WorkerMessage -> {
                    val des = deserializeValue(jsGlobal, mainMessagePortCtor, events, ev.payload, null) { end ->
                        stateLock.withLock { if (!mainPorts.contains(end)) mainPorts.add(end) }
                    }
                    val xferObjs = ev.ports.map { end ->
                        stateLock.withLock { if (!mainPorts.contains(end)) mainPorts.add(end) }
                        wrapPortEndpoint(jsGlobal, mainMessagePortCtor, events, end)
                    }
                    val msgEvt = createMessageEvent(jsGlobal, events, "message", des, ev.origin, xferObjs)
                    events.dispatchEventObject(ev.workerJs, msgEvt)
                    dispatched++
                }
                is MainInboundEvent.WorkerError -> {
                    val errCtor = jsGlobal.get("ErrorEvent", Scopable.OR_NULL) as? BaseFunction
                    val initDict = GenericObject(jsGlobal).apply {
                        set("message", jsGlobal.wrap(ev.message))
                        set("filename", jsGlobal.wrap(ev.filename))
                        set("lineno", jsGlobal.wrap(0.0))
                    }
                    val errEvt = (errCtor?.construct(jsGlobal.wrap("error"), initDict) as? GenericObject)
                        ?: events.createSimpleEvent("error", bubbles = false, cancelable = true).apply {
                            set("message", jsGlobal.wrap(ev.message))
                            set("filename", jsGlobal.wrap(ev.filename))
                        }
                    events.dispatchEventObject(ev.targetJs, errEvt)
                    dispatched++
                }
                is MainInboundEvent.WorkerTerminated -> {
                    stateLock.withLock {
                        dedicatedWorkers.remove(ev.worker)
                        if (ev.worker.isShared) {
                            val keys = sharedWorkers.entries.filter { it.value === ev.worker }.map { it.key }
                            for (k in keys) sharedWorkers.remove(k)
                        }
                    }
                }
            }
        }

        val portSnapshot = stateLock.withLock { mainPorts.toList() }
        for (pEnd in portSnapshot) {
            val msgs = pEnd.drainIfStarted()
            val portJs = pEnd.jsPortObj ?: continue
            for ((payload, xfer) in msgs) {
                val des = deserializeValue(jsGlobal, mainMessagePortCtor, events, payload, null) { end ->
                    stateLock.withLock { if (!mainPorts.contains(end)) mainPorts.add(end) }
                }
                val xferObjs = xfer.map { end ->
                    stateLock.withLock { if (!mainPorts.contains(end)) mainPorts.add(end) }
                    wrapPortEndpoint(jsGlobal, mainMessagePortCtor, events, end)
                }
                val msgEvt = createMessageEvent(jsGlobal, events, "message", des, pEnd.origin, xferObjs)
                events.dispatchEventObject(portJs, msgEvt)
                dispatched++
            }
        }

        if (dispatched > 0) {
            scheduler.drainMicrotasks()
        }
        return dispatched
    }

    fun clearTransientState() {
        val (ded, shr, ports) = stateLock.withLock {
            val d = dedicatedWorkers.toList()
            val s = sharedWorkers.values.toList()
            val p = mainPorts.toList()
            dedicatedWorkers.clear()
            sharedWorkers.clear()
            mainPorts.clear()
            portEndpoints.clear()
            mainInboundQueue.clear()
            Triple(d, s, p)
        }
        for (w in ded) w.terminate()
        for (w in shr) w.terminate()
        for (p in ports) p.close()
    }

    fun dispose() {
        clearTransientState()
        workerScope.cancel()
    }

    private fun ensureMessageChannelAndPortInstalled() {
        val etProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        mainMessagePortCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (etProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(etProto)
                }
                (jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance)?.let { tag ->
                    (prototype() as? GenericObject)?.set(tag, jsGlobal.wrap("MessagePort"))
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = Undefined
            override fun construct(vararg params: BaseObject): BaseObject =
                throw JSError.Thrown(createJsError(jsGlobal, "TypeError", "Illegal constructor"))
            override fun name(): String = "MessagePort"
        }
        windowObj.setHidden("MessagePort", mainMessagePortCtor)
        jsGlobal.setHidden("MessagePort", mainMessagePortCtor)

        val origin = extractOrigin(engine.document.url)
        val channelCtor = object : AbstractFunction(jsGlobal) {
            init {
                (jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance)?.let { tag ->
                    (prototype() as? GenericObject)?.set(tag, jsGlobal.wrap("MessageChannel"))
                }
            }
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val (e1, e2) = createCrossThreadPortPair(origin, null, null)
                stateLock.withLock {
                    mainPorts.add(e1)
                    mainPorts.add(e2)
                }
                val p1 = wrapPortEndpoint(jsGlobal, mainMessagePortCtor, events, e1)
                val p2 = wrapPortEndpoint(jsGlobal, mainMessagePortCtor, events, e2)
                return GenericObject(this, jsGlobal).apply {
                    setHidden("port1", p1)
                    setHidden("port2", p2)
                }
            }
            override fun name(): String = "MessageChannel"
        }
        windowObj.setHidden("MessageChannel", channelCtor)
        jsGlobal.setHidden("MessageChannel", channelCtor)
    }

    private fun installWorkerConstructor() {
        val etProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        workerCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (etProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(etProto)
                }
                (jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance)?.let { tag ->
                    (prototype() as? GenericObject)?.set(tag, jsGlobal.wrap("Worker"))
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                if (!workersEnabledProvider()) {
                    throw JSError.Thrown(createDomException(jsGlobal, "Web Workers are disabled by WebView capabilities", "SecurityError"))
                }
                val rawUrl = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                    ?: throw JSError.Thrown(createJsError(jsGlobal, "TypeError", "Failed to construct 'Worker': 1 argument required"))
                val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val workerName = opts?.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                val workerType = opts?.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase()
                    ?: "classic"

                val resolvedUrl = engine.resourceLoader.resolveUrl(rawUrl, engine.document.url)
                val origin = extractOrigin(engine.document.url)
                val preloaded = preloadInMemoryScriptIfApplicable(resolvedUrl)

                val workerInst = GenericObject(this, jsGlobal)
                workerInst.setHidden("onmessage", Null)
                workerInst.setHidden("onmessageerror", Null)
                workerInst.setHidden("onerror", Null)
                events.attachEventTargetMethods(workerInst, workerInst)

                val runtime = WorkerRuntimeInstance(
                    isShared = false,
                    scriptUrl = resolvedUrl,
                    docOrigin = origin,
                    workerName = workerName,
                    workerType = workerType,
                    primaryTargetJs = workerInst,
                    preloadedScript = preloaded
                )
                stateLock.withLock {
                    dedicatedWorkers.add(runtime)
                }

                workerInst.setHidden("postMessage", fn(jsGlobal, "postMessage") { _, args ->
                    if (!runtime.terminated.load()) {
                        val msg = args.getOrNull(0) ?: Undefined
                        val xfer = extractTransferredPorts(args.getOrNull(1))
                        val cloned = serializeValue(msg)
                        runtime.enqueueCommand(WorkerCommand.PostMessage(cloned, xfer))
                    }
                    Undefined
                })
                workerInst.setHidden("terminate", fn(jsGlobal, "terminate") { _, _ ->
                    runtime.terminate()
                    stateLock.withLock { dedicatedWorkers.remove(runtime) }
                    Undefined
                })

                runtime.start()
                return workerInst
            }

            override fun name(): String = "Worker"
        }

        windowObj.setHidden("Worker", workerCtor)
        jsGlobal.setHidden("Worker", workerCtor)
    }

    private fun installSharedWorkerConstructor() {
        val etProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()
        sharedWorkerCtor = object : AbstractFunction(jsGlobal) {
            init {
                if (etProto != null) {
                    (prototype() as? GenericObject)?.setPrototypeOf(etProto)
                }
                (jsGlobal.Symbol.get("toStringTag", Scopable.OR_NULL) as? Symbol.Instance)?.let { tag ->
                    (prototype() as? GenericObject)?.set(tag, jsGlobal.wrap("SharedWorker"))
                }
            }

            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)

            override fun construct(vararg params: BaseObject): BaseObject {
                if (!workersEnabledProvider()) {
                    throw JSError.Thrown(createDomException(jsGlobal, "Web Workers are disabled by WebView capabilities", "SecurityError"))
                }
                val rawUrl = params.getOrNull(0)?.takeIf { it !== Undefined }?.toString()
                    ?: throw JSError.Thrown(createJsError(jsGlobal, "TypeError", "Failed to construct 'SharedWorker': 1 argument required"))
                val optsArg = params.getOrNull(1)
                val workerName: String
                val workerType: String
                if (optsArg is JSString.Instance) {
                    workerName = optsArg.string
                    workerType = "classic"
                } else if (optsArg != null && optsArg !== Undefined && optsArg !== Null) {
                    workerName = optsArg.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()
                    workerType = optsArg.get("type", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.lowercase()
                        ?: "classic"
                } else {
                    workerName = ""
                    workerType = "classic"
                }

                val resolvedUrl = engine.resourceLoader.resolveUrl(rawUrl, engine.document.url)
                val origin = extractOrigin(engine.document.url)
                val key = SharedWorkerKey(origin, resolvedUrl, workerName)

                val swInst = GenericObject(this, jsGlobal)
                swInst.setHidden("onerror", Null)
                events.attachEventTargetMethods(swInst, swInst)

                val (mainEnd, workerEnd) = createCrossThreadPortPair(origin, null, null)
                stateLock.withLock {
                    mainPorts.add(mainEnd)
                }
                val mainPortJs = wrapPortEndpoint(jsGlobal, mainMessagePortCtor, events, mainEnd)
                swInst.defineProperty("port", fn(jsGlobal, "get_port") { _, _ -> mainPortJs }, jsGlobal.NOOP)

                var newlyCreated: WorkerRuntimeInstance? = null
                val runtime = stateLock.withLock {
                    val existing = sharedWorkers[key]
                    if (existing != null && !existing.terminated.load()) {
                        existing
                    } else {
                        val preloaded = preloadInMemoryScriptIfApplicable(resolvedUrl)
                        val created = WorkerRuntimeInstance(
                            isShared = true,
                            scriptUrl = resolvedUrl,
                            docOrigin = origin,
                            workerName = workerName,
                            workerType = workerType,
                            primaryTargetJs = swInst,
                            preloadedScript = preloaded
                        )
                        sharedWorkers[key] = created
                        newlyCreated = created
                        created
                    }
                }
                if (newlyCreated != null) {
                    newlyCreated!!.start()
                }
                runtime.enqueueCommand(WorkerCommand.ConnectPort(workerEnd))
                return swInst
            }

            override fun name(): String = "SharedWorker"
        }

        windowObj.setHidden("SharedWorker", sharedWorkerCtor)
        jsGlobal.setHidden("SharedWorker", sharedWorkerCtor)
    }

    private fun preloadInMemoryScriptIfApplicable(resolvedUrl: String): Pair<Boolean, String>? {
        if (scriptLoader != null) return null
        if (!resolvedUrl.startsWith("blob:", ignoreCase = true) && !resolvedUrl.startsWith("data:", ignoreCase = true)) {
            return null
        }
        val res = engine.resourceLoader.loadSync(resolvedUrl, engine.document.url)
        return if (res.ok) true to res.decodeUtf8Text() else false to "${res.status} ${res.statusText}"
    }

    private fun loadWorkerScript(resolvedUrl: String, baseUrl: String): Pair<Boolean, String> {
        val loader = scriptLoader
        if (loader != null) {
            return loader(resolvedUrl, baseUrl)
        }
        val res = engine.resourceLoader.loadSync(resolvedUrl, baseUrl)
        return if (res.ok) true to res.decodeUtf8Text() else false to "${res.status} ${res.statusText}"
    }

    private fun enqueueMainInbound(ev: MainInboundEvent) {
        stateLock.withLock {
            mainInboundQueue.addLast(ev)
        }
    }

    private fun createCrossThreadPortPair(
        origin: String,
        wake1: Channel<Unit>?,
        wake2: Channel<Unit>?
    ): Pair<CrossThreadPortEnd, CrossThreadPortEnd> {
        val e1 = CrossThreadPortEnd(origin).apply { wakeSignal = wake1 }
        val e2 = CrossThreadPortEnd(origin).apply { wakeSignal = wake2 }
        e1.peer = e2
        e2.peer = e1
        return e1 to e2
    }

    private fun wrapPortEndpoint(
        targetGlobal: Global,
        portCtor: AbstractFunction,
        targetEvents: NjsDomEventSystem,
        end: CrossThreadPortEnd
    ): GenericObject {
        val port = GenericObject(portCtor, targetGlobal)
        end.jsPortObj = port
        targetEvents.attachEventTargetMethods(port, port)
        port.defineProperty(
            "onmessage",
            fn(targetGlobal, "get_onmessage") { _, _ -> end.onmessageFn },
            fn(targetGlobal, "set_onmessage") { _, p ->
                val v = p.getOrNull(0) ?: Null
                end.onmessageFn = v
                if (v is BaseFunction) {
                    end.markStarted()
                }
                Undefined
            }
        )
        port.setHidden("onmessageerror", Null)
        port.setHidden("start", fn(targetGlobal, "start") { _, _ ->
            end.markStarted()
            Undefined
        })
        port.setHidden("close", fn(targetGlobal, "close") { _, _ ->
            end.close()
            Undefined
        })
        port.setHidden("postMessage", fn(targetGlobal, "postMessage") { _, p ->
            if (!end.closed) {
                val msg = p.getOrNull(0) ?: Undefined
                val xfer = extractTransferredPorts(p.getOrNull(1))
                val cloned = serializeValue(msg)
                end.peer.enqueueMessage(cloned, xfer)
            }
            Undefined
        })
        stateLock.withLock {
            portEndpoints[port] = end
        }
        return port
    }

    private val portEndpoints = LinkedHashMap<BaseObject, CrossThreadPortEnd>()

    private fun extractTransferredPorts(transferArg: BaseObject?): List<CrossThreadPortEnd> {
        if (transferArg == null || transferArg === Undefined || transferArg === Null) return emptyList()
        val out = ArrayList<CrossThreadPortEnd>()
        val len = transferArg.get("length", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0
        for (i in 0 until len) {
            val item = if (transferArg is AbstractArray<*>) {
                transferArg.get(i, Scopable.OR_NULL)
            } else {
                transferArg.get(i)
            }
            if (item != null) {
                stateLock.withLock {
                    portEndpoints[item]?.also { end ->
                        if (mainPorts.remove(end) && end.jsPortObj === item) {
                            end.jsPortObj = null
                        }
                        out.add(end)
                    }
                }
            }
        }
        return out
    }

    private fun serializeValue(
        value: BaseObject,
        depth: Int = 0
    ): ClonedValue {
        if (depth > 64) return ClonedValue.JsUndefined
        return when (value) {
            Undefined -> ClonedValue.JsUndefined
            Null -> ClonedValue.JsNull
            is JSBoolean.Instance -> ClonedValue.Bool(value.value)
            is JSNumber.Instance -> ClonedValue.Num(value.value)
            is JSString.Instance -> ClonedValue.Str(value.string)
            is Date.Instance -> ClonedValue.DateVal(value.timestamp)
            is Uint8Array.Instance -> ClonedValue.Bytes(value.arrayStorage?.copyOf() ?: ByteArray(0))
            is Uint8ClampedArray.Instance -> ClonedValue.Bytes(value.arrayStorage?.copyOf() ?: ByteArray(0))
            is AbstractArray<*> -> {
                val len = value.length()
                val list = ArrayList<ClonedValue>(len)
                for (i in 0 until len) {
                    val elem = value.get(i, Scopable.OR_NULL) ?: Undefined
                    list.add(serializeValue(elem, depth + 1))
                }
                ClonedValue.Arr(list)
            }
            is GenericObject -> {
                val portEnd = stateLock.withLock { portEndpoints[value] }
                if (portEnd != null) {
                    return ClonedValue.Port(portEnd)
                }
                val rawBytes = value.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
                if (rawBytes != null) {
                    return ClonedValue.Bytes(rawBytes.arrayStorage?.copyOf() ?: ByteArray(0))
                }
                val map = LinkedHashMap<String, ClonedValue>()
                for (k in value.keys()) {
                    val v = value.get(k, Scopable.OR_NULL) ?: Undefined
                    map[k] = serializeValue(v, depth + 1)
                }
                ClonedValue.Obj(map)
            }
            else -> ClonedValue.Str(value.toString())
        }
    }

    private fun deserializeValue(
        dstGlobal: Global,
        dstPortCtor: AbstractFunction,
        dstEvents: NjsDomEventSystem,
        cloned: ClonedValue,
        wakeSignal: Channel<Unit>?,
        registerPort: (CrossThreadPortEnd) -> Unit
    ): BaseObject {
        return when (cloned) {
            ClonedValue.JsUndefined -> Undefined
            ClonedValue.JsNull -> Null
            is ClonedValue.Bool -> dstGlobal.wrap(cloned.value)
            is ClonedValue.Num -> dstGlobal.wrap(cloned.value)
            is ClonedValue.Str -> dstGlobal.wrap(cloned.value)
            is ClonedValue.DateVal -> {
                val dateCtor = dstGlobal.get("Date", Scopable.OR_NULL) as? Date ?: Date(dstGlobal)
                Date.Instance(dateCtor, dstGlobal.Symbol.iteratorSymbol, dstGlobal.String!!, dstGlobal.Number!!, cloned.timestamp)
            }
            is ClonedValue.Bytes -> {
                val u8Ctor = dstGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                Uint8Array.Instance(dstGlobal, u8Ctor, cloned.bytes.copyOf())
            }
            is ClonedValue.Arr -> {
                val arr = arrayOfNulls<BaseObject>(cloned.items.size)
                for (i in cloned.items.indices) {
                    arr[i] = deserializeValue(dstGlobal, dstPortCtor, dstEvents, cloned.items[i], wakeSignal, registerPort)
                }
                GenericArray(dstGlobal, dstGlobal.Array, arr)
            }
            is ClonedValue.Obj -> GenericObject(dstGlobal).apply {
                for ((k, v) in cloned.entries) {
                    set(k, deserializeValue(dstGlobal, dstPortCtor, dstEvents, v, wakeSignal, registerPort))
                }
            }
            is ClonedValue.Port -> {
                cloned.endpoint.wakeSignal = wakeSignal
                registerPort(cloned.endpoint)
                wrapPortEndpoint(dstGlobal, dstPortCtor, dstEvents, cloned.endpoint)
            }
        }
    }

    private fun createMessageEvent(
        targetGlobal: Global,
        targetEvents: NjsDomEventSystem,
        type: String,
        data: BaseObject,
        origin: String,
        ports: List<BaseObject>,
        source: BaseObject = Null
    ): GenericObject {
        val portsArr = GenericArray(targetGlobal, targetGlobal.Array, ports.map { it as BaseObject? }.toTypedArray())
        val msgCtor = targetGlobal.get("MessageEvent", Scopable.OR_NULL) as? BaseFunction
        val initDict = GenericObject(targetGlobal).apply {
            set("data", data)
            set("origin", targetGlobal.wrap(origin))
            set("lastEventId", targetGlobal.wrap(""))
        }
        val evt = (msgCtor?.construct(targetGlobal.wrap(type), initDict) as? GenericObject)
            ?: targetEvents.createSimpleEvent(type, bubbles = false, cancelable = false).apply {
                set("data", data)
                set("origin", targetGlobal.wrap(origin))
                set("lastEventId", targetGlobal.wrap(""))
            }
        evt.set("ports", portsArr)
        evt.set("source", source)
        return evt
    }

    private fun extractBytesFromJs(input: BaseObject): ByteArray {
        val rawBytes = input.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance
        if (rawBytes?.arrayStorage != null) return rawBytes.arrayStorage!!
        if (input is Uint8Array.Instance && input.arrayStorage != null) return input.arrayStorage!!
        if (input is Uint8ClampedArray.Instance && input.arrayStorage != null) return input.arrayStorage!!
        val backedBuffer = input.get("buffer", Scopable.OR_NULL)
        val backedBytes = (backedBuffer?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage
        if (backedBytes != null) {
            val offset = (input.get("byteOffset", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 0)
                .coerceIn(0, backedBytes.size)
            val len = (input.get("byteLength", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt()
                ?: (backedBytes.size - offset))
                .coerceIn(0, backedBytes.size - offset)
            return backedBytes.copyOfRange(offset, offset + len)
        }
        if (input is AbstractArray<*>) {
            val len = input.length()
            return ByteArray(len) { i -> (input.get(i, Scopable.OR_NULL)?.toInt() ?: 0).toByte() }
        }
        return ByteArray(0)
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
        val authority = after.substringBefore('/')
        return if (authority.isEmpty()) "null" else "$scheme://$authority"
    }

    private fun base64Encode(data: ByteArray): String {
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

    private fun formatJsError(t: Throwable): String {
        if (t is JSError.Thrown) {
            val msg = t.what.get("message", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            val name = t.what.get("name", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
            return if (!name.isNullOrEmpty() && !msg.isNullOrEmpty()) "$name: $msg" else t.what.toString()
        }
        if (t is JSError.JavaException) return t.message
        return t.message ?: t::class.simpleName ?: "WorkerError"
    }

    private fun createJsError(targetGlobal: Global, kind: String, message: String): BaseObject {
        val ctor = targetGlobal.get(kind, Scopable.OR_NULL) as? BaseFunction
        if (ctor != null) return ctor.construct(targetGlobal.wrap(message))
        return JSError.Instance(
            targetGlobal.String!!, targetGlobal.Error, targetGlobal.Symbol.iteratorSymbol, targetGlobal.Number!!,
            kind, message, "$kind: $message"
        )
    }

    private fun createDomException(targetGlobal: Global, message: String, name: String): BaseObject {
        val ctor = targetGlobal.get("DOMException", Scopable.OR_NULL) as? BaseFunction
        return ctor?.construct(targetGlobal.wrap(message), targetGlobal.wrap(name))
            ?: createJsError(targetGlobal, "Error", "$name: $message")
    }

    private fun fn(targetGlobal: Global, name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(targetGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
