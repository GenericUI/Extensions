package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.webview.desktop.njs.NjsDomEventSystem
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Polyfills
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEs6Preprocessor
import com.nexustools.genericui.ext.webview.desktop.njs.NjsEventScheduler
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.njs.compiler.RuntimeCompiler
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSBoolean
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.NjsExecutionBudgetExceededException
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Scope
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined
import kotlin.time.TimeSource

/**
 * Isolated origin-scoped NJS `ServiceWorkerGlobalScope` runtime executing a registered Service
 * Worker script (`install`, `activate`, `message`, `fetch`, `push`, `notificationclick`, `caches`,
 * `clients`, `skipWaiting`).
 */
internal class NjsServiceWorkerExecutor(
    val origin: String,
    val scope: String,
    val scriptURL: String,
    private val context: WebViewWorkerPluginContext,
    private val onStateTransition: (newState: String) -> Unit,
    private val onPostMessageToClient: (dataInHostGlobal: BaseObject) -> Unit,
    private val onClaimClients: () -> Unit
) {
    private val subCompiler = context.jsGlobal.compiler ?: RuntimeCompiler(context.runtime.activeNjsCompilationCache)
    private val subGlobal = Global(subCompiler).apply { initStandards() }
    private val subScheduler = NjsEventScheduler().also { sched ->
        sched.onError = { t -> context.consoleLogger("error", "ServiceWorker error ($scriptURL): ${t.message}") }
    }
    private val subEvents = NjsDomEventSystem(subGlobal, subScheduler)

    private var terminated = false
    private var skipWaitingCalled = false
    private var hasFetchListener = false

    init {
        installGlobalScope()
    }

    private fun installGlobalScope() {
        NjsEs6Polyfills.install(subGlobal, subScheduler)
        subEvents.windowObject = subGlobal
        subEvents.attachEventTargetMethods(subGlobal, subGlobal)
        subEvents.installConstructors()

        val originalAddEventListener = subGlobal.get("addEventListener", Scopable.OR_NULL) as? BaseFunction
        subGlobal.setHidden("addEventListener", fn("addEventListener") { _this, params ->
            val type = params.getOrNull(0)?.toString()
            if (type == "fetch") {
                hasFetchListener = true
            }
            originalAddEventListener?.call(_this, *params) ?: Undefined
        })

        // Expose Request, Response, Headers, fetch and timers inside ServiceWorkerGlobalScope
        installTimers()
        installNetworkingApis()

        // Expose origin-scoped CacheStorage inside ServiceWorkerGlobalScope
        NjsCacheStorageBridge(
            targetGlobal = subGlobal,
            targetSelfObj = subGlobal,
            context = context,
            originProvider = { origin },
            baseUrlProvider = { scriptURL }
        ).install()

        val clientsObj = GenericObject(subGlobal).apply {
            setHidden("claim", fn("claim") { _, _ ->
                val promise = JSPromise.Instance(subGlobal, subGlobal.Promise)
                onClaimClients()
                promise.resolve(Undefined)
                promise
            })
            setHidden("matchAll", fn("matchAll") { _, _ ->
                val promise = JSPromise.Instance(subGlobal, subGlobal.Promise)
                val clientObj = GenericObject(subGlobal).apply {
                    set("id", subGlobal.wrap("window-0"))
                    set("type", subGlobal.wrap("window"))
                    set("url", subGlobal.wrap(context.engine.document.url))
                    setHidden("postMessage", fn("postMessage") { _, args ->
                        val msg = args.getOrNull(0) ?: Undefined
                        onPostMessageToClient(marshalBetweenGlobals(msg, context.jsGlobal))
                        Undefined
                    })
                }
                promise.resolve(GenericArray(subGlobal, subGlobal.Array, arrayOf(clientObj as BaseObject?)))
                promise
            })
            setHidden("openWindow", fn("openWindow") { _, _ ->
                val promise = JSPromise.Instance(subGlobal, subGlobal.Promise)
                promise.resolve(Null)
                promise
            })
        }

        val regProxy = GenericObject(subGlobal).apply {
            set("scope", subGlobal.wrap(scope))
        }

        subGlobal.setHidden("self", subGlobal)
        subGlobal.setHidden("clients", clientsObj)
        subGlobal.setHidden("registration", regProxy)
        subGlobal.setHidden("skipWaiting", fn("skipWaiting") { _, _ ->
            skipWaitingCalled = true
            JSPromise.Instance(subGlobal, subGlobal.Promise).apply {
                resolve(Undefined)
            }
        })
        subGlobal.setHidden("console", marshalConsole())
        for (h in listOf("oninstall", "onactivate", "onfetch", "onmessage", "onpush", "onnotificationclick")) {
            subGlobal.set(h, Null)
        }
    }

    fun start(scriptSource: String, budgetMs: Long = 3_000L) {
        if (terminated) return
        val startMark = TimeSource.Monotonic.markNow()
        val deadlineCheck: () -> Boolean = {
            terminated || startMark.elapsedNow().inWholeMilliseconds >= budgetMs
        }
        val prevDeadline = subGlobal.executionDeadlineCheck
        subGlobal.executionDeadlineCheck = deadlineCheck
        try {
            val code = NjsEs6Preprocessor.preprocess(scriptSource, deadlineCheck)
            val s = Scope(subGlobal)
            subGlobal.compiler?.compile(code, scriptURL, false)?.exec(subGlobal, s)
            pump()

            // Lifecycle: installing -> installed -> activating -> activated
            onStateTransition("installing")
            dispatchExtendableEvent("install")
            pump()

            onStateTransition("installed")
            if (skipWaitingCalled || true) {
                onStateTransition("activating")
                dispatchExtendableEvent("activate")
                pump()
                onStateTransition("activated")
            }
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            if (t is NjsExecutionBudgetExceededException || NjsEventScheduler.isBudgetExceeded(t)) {
                context.consoleLogger("warn", "ServiceWorker startup budget (${budgetMs}ms) reached for $scriptURL")
                return
            }
            throw t
        } finally {
            subGlobal.executionDeadlineCheck = prevDeadline
        }
    }

    fun hasFetchHandler(): Boolean =
        !terminated && (hasFetchListener || subGlobal.get("onfetch", Scopable.OR_NULL) is BaseFunction)

    fun dispatchMessageFromClient(dataInClientGlobal: BaseObject) {
        if (terminated) return
        val data = marshalBetweenGlobals(dataInClientGlobal, subGlobal)
        val sourceProxy = GenericObject(subGlobal).apply {
            set("id", subGlobal.wrap("window-0"))
            set("type", subGlobal.wrap("window"))
            set("url", subGlobal.wrap(context.engine.document.url))
            setHidden("postMessage", fn("postMessage") { _, args ->
                val reply = args.getOrNull(0) ?: Undefined
                onPostMessageToClient(marshalBetweenGlobals(reply, context.jsGlobal))
                Undefined
            })
        }
        val evt = subEvents.createSimpleEvent("message", bubbles = false, cancelable = false).apply {
            set("data", data)
            set("origin", subGlobal.wrap(origin))
            set("source", sourceProxy)
            set("ports", GenericArray(subGlobal, subGlobal.Array, emptyArray()))
        }
        subEvents.dispatchEventObject(subGlobal, evt)
        pump()
    }

    fun dispatchPushEvent(payloadBytes: ByteArray) {
        if (terminated) return
        val waitPromises = ArrayList<BaseObject>()
        val msgData = GenericObject(subGlobal).apply {
            setHidden("text", fn("text") { _, _ -> subGlobal.wrap(payloadBytes.decodeToString()) })
            setHidden("json", fn("json") { _, _ ->
                val jsonObj = subGlobal.get("JSON", Scopable.OR_NULL)
                val parseFn = jsonObj?.get("parse", Scopable.OR_NULL) as? BaseFunction
                parseFn?.call(jsonObj, subGlobal.wrap(payloadBytes.decodeToString())) ?: Null
            })
            setHidden("bytes", fn("bytes") { _, _ ->
                val u8Ctor = subGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                Uint8Array.Instance(subGlobal, u8Ctor, payloadBytes)
            })
        }
        val evt = subEvents.createSimpleEvent("push", bubbles = false, cancelable = false).apply {
            set("data", msgData)
            setHidden("waitUntil", fn("waitUntil") { _, args ->
                args.getOrNull(0)?.let { waitPromises.add(it) }
                Undefined
            })
        }
        subEvents.dispatchEventObject(subGlobal, evt)
        pump()
    }

    fun tryInterceptFetch(requestInClientGlobal: BaseObject): BaseObject? {
        if (!hasFetchHandler()) return null
        val url = requestInClientGlobal.get("url", Scopable.OR_NULL)?.toString().orEmpty()
        val method = requestInClientGlobal.get("method", Scopable.OR_NULL)?.toString() ?: "GET"
        val headersObj = requestInClientGlobal.get("headers", Scopable.OR_NULL)
        val swHeaders = GenericObject(subGlobal)
        var hasHeaders = false
        val forEachFn = headersObj?.get("forEach", Scopable.OR_NULL) as? BaseFunction
        if (forEachFn != null) {
            forEachFn.call(
                headersObj,
                fn("copySwHeader") { _, args ->
                    val value = args.getOrNull(0)?.toString().orEmpty()
                    val key = args.getOrNull(1)?.toString().orEmpty()
                    if (key.isNotEmpty()) {
                        swHeaders.set(key, subGlobal.wrap(value))
                        hasHeaders = true
                    }
                    Undefined
                }
            )
        }
        val rawBody = requestInClientGlobal.get("body", Scopable.OR_NULL)
        val hasBody = rawBody != null && rawBody !== Undefined && rawBody !== Null &&
            !method.equals("GET", ignoreCase = true) && !method.equals("HEAD", ignoreCase = true)
        val initObj = GenericObject(subGlobal).apply {
            set("method", subGlobal.wrap(method))
            if (hasHeaders) {
                set("headers", swHeaders)
            }
            if (hasBody) {
                set("body", marshalBetweenGlobals(rawBody!!, subGlobal))
            }
        }
        val reqCtor = subGlobal.get("Request", Scopable.OR_NULL) as? BaseFunction
        val swReq = reqCtor?.construct(
            subGlobal.wrap(url),
            initObj
        ) ?: GenericObject(subGlobal).apply {
            set("url", subGlobal.wrap(url))
            set("method", subGlobal.wrap(method))
            if (hasHeaders) {
                set("headers", swHeaders)
            }
            if (hasBody) {
                set("body", marshalBetweenGlobals(rawBody!!, subGlobal))
            }
        }

        var respondedValue: BaseObject? = null
        val evt = subEvents.createSimpleEvent("fetch", bubbles = false, cancelable = true).apply {
            set("request", swReq)
            set("clientId", subGlobal.wrap("window-0"))
            setHidden("respondWith", fn("respondWith") { _, args ->
                respondedValue = args.getOrNull(0)
                Undefined
            })
            setHidden("waitUntil", fn("waitUntil") { _, _ -> Undefined })
        }
        subEvents.dispatchEventObject(subGlobal, evt)
        pump()

        val rawResp = respondedValue ?: return null
        val clientPromise = JSPromise.Instance(context.jsGlobal, context.jsGlobal.Promise)
        val thenFn = rawResp.get("then", Scopable.OR_NULL) as? BaseFunction
        if (thenFn != null) {
            var pumping = true
            var deferredResolved: BaseObject? = null
            var hasDeferredResolved = false
            var deferredRejected: BaseObject? = null
            var hasDeferredRejected = false

            fun settleSuccess(resolvedResp: BaseObject?) {
                if (resolvedResp == null || resolvedResp === Undefined || resolvedResp === Null) {
                    clientPromise.reject(context.jsGlobal.wrap("ServiceWorker respondWith resolved to null"))
                } else {
                    marshalResponseToClient(resolvedResp, clientPromise)
                }
            }

            fun settleError(reason: BaseObject?) {
                clientPromise.reject(marshalBetweenGlobals(reason ?: Undefined, context.jsGlobal))
            }

            thenFn.call(
                rawResp,
                fn("onSwFetchResp") { _, args ->
                    val resolvedResp = args.getOrNull(0)
                    if (pumping) {
                        deferredResolved = resolvedResp
                        hasDeferredResolved = true
                    } else {
                        settleSuccess(resolvedResp)
                    }
                    Undefined
                },
                fn("onSwFetchErr") { _, args ->
                    val errReason = args.getOrNull(0)
                    if (pumping) {
                        deferredRejected = errReason
                        hasDeferredRejected = true
                    } else {
                        settleError(errReason)
                    }
                    Undefined
                }
            )
            pump()
            pumping = false
            if (hasDeferredResolved) {
                context.scheduler.queueMicrotask { settleSuccess(deferredResolved) }
            } else if (hasDeferredRejected) {
                context.scheduler.queueMicrotask { settleError(deferredRejected) }
            }
        } else {
            marshalResponseToClient(rawResp, clientPromise)
        }
        return clientPromise
    }

    fun terminate() {
        terminated = true
        subScheduler.clearAll()
        subEvents.clearAll()
    }

    private fun marshalResponseToClient(swResp: BaseObject, clientPromise: JSPromise.Instance) {
        val status = swResp.get("status", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 200
        val statusText = swResp.get("statusText", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString() ?: "OK"
        val hdrObj = GenericObject(context.jsGlobal)
        val swHdrShadow = swResp.get("headers", Scopable.OR_NULL)?.get("__headerMap", Scopable.OR_NULL) as? GenericObject
        if (swHdrShadow != null) {
            for (k in swHdrShadow.keys()) {
                hdrObj.set(k, context.jsGlobal.wrap(swHdrShadow.get(k).toString()))
            }
        }
        val abFn = swResp.get("arrayBuffer", Scopable.OR_NULL) as? BaseFunction
        if (abFn != null) {
            val p = abFn.call(swResp)
            val thenFn = p.get("then", Scopable.OR_NULL) as? BaseFunction
            if (thenFn != null) {
                thenFn.call(
                    p,
                    fn("onAb") { _, args ->
                        val ab = args.getOrNull(0)
                        val bytes = (ab?.get("__bytes", Scopable.OR_NULL) as? Uint8Array.Instance)?.arrayStorage ?: ByteArray(0)
                        val respCtor = context.jsGlobal.get("Response", Scopable.OR_NULL) as? BaseFunction
                        val u8Ctor = context.jsGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                        val u8 = Uint8Array.Instance(context.jsGlobal, u8Ctor, bytes)
                        val initObj = GenericObject(context.jsGlobal).apply {
                            set("status", context.jsGlobal.wrap(status.toDouble()))
                            set("statusText", context.jsGlobal.wrap(statusText))
                            set("headers", hdrObj)
                        }
                        val clientResp = respCtor?.construct(u8, initObj) ?: GenericObject(context.jsGlobal)
                        clientPromise.resolve(clientResp)
                        Undefined
                    }
                )
                pump()
                return
            }
        }
        val respCtor = context.jsGlobal.get("Response", Scopable.OR_NULL) as? BaseFunction
        val initObj = GenericObject(context.jsGlobal).apply {
            set("status", context.jsGlobal.wrap(status.toDouble()))
            set("statusText", context.jsGlobal.wrap(statusText))
            set("headers", hdrObj)
        }
        clientPromise.resolve(respCtor?.construct(context.jsGlobal.wrap(""), initObj) ?: GenericObject(context.jsGlobal))
    }

    private fun dispatchExtendableEvent(type: String) {
        val evt = subEvents.createSimpleEvent(type, bubbles = false, cancelable = false).apply {
            setHidden("waitUntil", fn("waitUntil") { _, _ -> Undefined })
        }
        subEvents.dispatchEventObject(subGlobal, evt)
    }

    private fun pump() {
        for (i in 0 until 6) {
            subScheduler.drainMicrotasks()
            if (subScheduler.flushReadyTimersAndPump(maxTimers = 32) == 0 && !subScheduler.hasPendingAnimationFrames()) {
                break
            }
        }
        subScheduler.drainMicrotasks()
    }

    private fun installTimers() {
        fun makeTimerSetter(isInterval: Boolean): AbstractFunction =
            fn(if (isInterval) "setInterval" else "setTimeout") { _, params ->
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
                        val compiled = subGlobal.compiler?.compile(
                            NjsEs6Preprocessor.preprocess(rawCb.string),
                            scriptURL,
                            false
                        )
                        compiled?.exec(subGlobal, s)
                        Unit
                    })
                    else -> ({})
                }
                val id = if (isInterval) subScheduler.setInterval(delay, cb) else subScheduler.setTimeout(delay, cb)
                subGlobal.wrap(id.toDouble())
            }
        subGlobal.setHidden("setTimeout", makeTimerSetter(false))
        subGlobal.setHidden("setInterval", makeTimerSetter(true))
        val clearFn = fn("clearTimer") { _, params ->
            params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toInt()?.let { subScheduler.clearTimer(it) }
            Undefined
        }
        subGlobal.setHidden("clearTimeout", clearFn)
        subGlobal.setHidden("clearInterval", clearFn)
    }

    private fun installNetworkingApis() {
        val headersCtor = object : AbstractFunction(subGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val map = LinkedHashMap<String, String>()
                val initArg = params.getOrNull(0)
                if (initArg is GenericObject) {
                    for (k in initArg.keys()) map[k.lowercase()] = initArg.get(k).toString()
                }
                val inst = GenericObject(this, subGlobal)
                val shadow = GenericObject(subGlobal)
                map.forEach { (k, v) -> shadow.set(k, subGlobal.wrap(v)) }
                inst.setHidden("__headerMap", shadow)
                inst.setHidden("get", fn("get") { _, a -> map[a.getOrNull(0)?.toString()?.lowercase()]?.let { subGlobal.wrap(it) } ?: Null })
                inst.setHidden("has", fn("has") { _, a -> subGlobal.wrap(map.containsKey(a.getOrNull(0)?.toString()?.lowercase())) })
                inst.setHidden("set", fn("set") { _, a ->
                    val k = a.getOrNull(0)?.toString()?.lowercase().orEmpty()
                    val v = a.getOrNull(1)?.toString().orEmpty()
                    map[k] = v
                    shadow.set(k, subGlobal.wrap(v))
                    Undefined
                })
                return inst
            }
            override fun name(): String = "Headers"
        }

        val requestCtor = object : AbstractFunction(subGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val input = params.getOrNull(0)
                val init = params.getOrNull(1)
                val rawUrl = if (input is GenericObject && input.get("url", Scopable.OR_NULL) != null) {
                    input.get("url").toString()
                } else {
                    input?.toString().orEmpty()
                }
                val resolved = context.engine.resourceLoader.resolveUrl(rawUrl, scriptURL)
                val method = init?.get("method", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()?.uppercase() ?: "GET"
                val hdrs = headersCtor.construct(init?.get("headers", Scopable.OR_NULL) ?: Undefined)
                return GenericObject(this, subGlobal).apply {
                    setHidden("url", subGlobal.wrap(resolved))
                    setHidden("method", subGlobal.wrap(method))
                    setHidden("headers", hdrs)
                }
            }
            override fun name(): String = "Request"
        }

        lateinit var responseCtor: AbstractFunction
        fun makeResp(url: String, status: Int, statusText: String, hdrs: BaseObject, bytes: ByteArray): GenericObject =
            GenericObject(responseCtor, subGlobal).apply {
                setHidden("url", subGlobal.wrap(url))
                setHidden("status", subGlobal.wrap(status.toDouble()))
                setHidden("statusText", subGlobal.wrap(statusText))
                setHidden("ok", subGlobal.wrap(status in 200..299))
                setHidden("headers", hdrs)
                setHidden("text", fn("text") { _, _ ->
                    JSPromise.Instance(subGlobal, subGlobal.Promise).apply {
                        resolve(subGlobal.wrap(bytes.decodeToString()))
                    }
                })
                setHidden("json", fn("json") { _, _ ->
                    val promise = JSPromise.Instance(subGlobal, subGlobal.Promise)
                    val jsonObj = subGlobal.get("JSON", Scopable.OR_NULL)
                    val parseFn = jsonObj?.get("parse", Scopable.OR_NULL) as? BaseFunction
                    promise.resolve(parseFn?.call(jsonObj, subGlobal.wrap(bytes.decodeToString())) ?: Null)
                    promise
                })
                setHidden("arrayBuffer", fn("arrayBuffer") { _, _ ->
                    val u8Ctor = subGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array
                    val ab = GenericObject(subGlobal).apply {
                        setHidden("byteLength", subGlobal.wrap(bytes.size.toDouble()))
                        setHidden("__bytes", Uint8Array.Instance(subGlobal, u8Ctor, bytes))
                    }
                    JSPromise.Instance(subGlobal, subGlobal.Promise).apply { resolve(ab) }
                })
                setHidden("clone", fn("clone") { _, _ -> makeResp(url, status, statusText, hdrs, bytes.copyOf()) })
            }

        responseCtor = object : AbstractFunction(subGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = construct(*params)
            override fun construct(vararg params: BaseObject): BaseObject {
                val rawBody = params.getOrNull(0)
                val bytes = when {
                    rawBody == null || rawBody === Undefined || rawBody === Null -> ByteArray(0)
                    rawBody is Uint8Array.Instance -> rawBody.arrayStorage ?: ByteArray(0)
                    else -> rawBody.toString().encodeToByteArray()
                }
                val init = params.getOrNull(1)
                val status = init?.get("status", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toInt() ?: 200
                val statusText = init?.get("statusText", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: if (status in 200..299) "OK" else ""
                val hdrs = headersCtor.construct(init?.get("headers", Scopable.OR_NULL) ?: Undefined)
                return makeResp(scriptURL, status, statusText, hdrs, bytes)
            }
            override fun name(): String = "Response"
        }

        val fetchFn = fn("fetch") { _, params ->
            val promise = JSPromise.Instance(subGlobal, subGlobal.Promise)
            val req = requestCtor.construct(params.getOrNull(0) ?: subGlobal.wrap(""), params.getOrNull(1) ?: Undefined)
            val targetUrl = req.get("url").toString()
            val method = req.get("method").toString()
            subScheduler.queueMicrotask {
                try {
                    val res = context.engine.resourceLoader.loadSync(
                        rawUrl = targetUrl,
                        baseUrl = scriptURL,
                        method = method
                    )
                    val hdrMap = GenericObject(subGlobal).apply {
                        res.headers.forEach { (k, v) -> set(k.lowercase(), subGlobal.wrap(v)) }
                    }
                    val hdrs = headersCtor.construct(hdrMap)
                    promise.resolve(makeResp(res.url, res.status, res.statusText, hdrs, res.bytes))
                } catch (err: Error) {
                    throw err
                } catch (t: Throwable) {
                    promise.reject(subGlobal.wrap(t.message ?: "ServiceWorker fetch failed"))
                }
            }
            promise
        }

        subGlobal.setHidden("Headers", headersCtor)
        subGlobal.setHidden("Request", requestCtor)
        subGlobal.setHidden("Response", responseCtor)
        subGlobal.setHidden("fetch", fetchFn)
    }

    private fun marshalConsole(): GenericObject = GenericObject(subGlobal).apply {
        for (lvl in listOf("debug", "info", "log", "warn", "error")) {
            setHidden(lvl, fn(lvl) { _, args ->
                context.consoleLogger(lvl, args.joinToString(" ") { it.toString() })
                Undefined
            })
        }
    }

    private fun marshalBetweenGlobals(value: BaseObject, dstGlobal: Global): BaseObject = when (value) {
        Undefined -> Undefined
        Null -> Null
        is JSBoolean.Instance -> dstGlobal.wrap(value.value)
        is JSNumber.Instance -> dstGlobal.wrap(value.value)
        is JSString.Instance -> dstGlobal.wrap(value.string)
        is GenericArray -> GenericArray(
            dstGlobal,
            dstGlobal.Array,
            Array(value.length()) { idx -> marshalBetweenGlobals(value.get(idx, Scopable.OR_NULL) ?: Undefined, dstGlobal) }
        )
        is Uint8Array.Instance -> {
            val copy = value.arrayStorage?.copyOf() ?: ByteArray(0)
            Uint8Array.Instance(dstGlobal, dstGlobal.get("Uint8Array", Scopable.OR_NULL) as? Uint8Array, copy)
        }
        is GenericObject -> GenericObject(dstGlobal).apply {
            for (k in value.keys()) set(k, marshalBetweenGlobals(value.get(k), dstGlobal))
        }
        else -> dstGlobal.wrap(value.toString())
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(subGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
