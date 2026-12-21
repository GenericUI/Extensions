@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.nexustools.genericui.ext.serviceworker.webview

import com.nexustools.genericui.ext.webview.desktop.engine.WebResourceResult
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericArray
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.JSPromise
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Uint8Array
import com.nexustools.njs.runtime.Undefined
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicInt

/**
 * Installs W3C `navigator.serviceWorker` (`ServiceWorkerContainer`, `ServiceWorkerRegistration`,
 * `ServiceWorker`) and `window.caches` (`CacheStorage`, `Cache`) onto an NJS WebView worker
 * runtime, coordinating origin-scoped Service Worker execution and host registration state.
 */
internal class NjsServiceWorkerBridge(
    private val context: WebViewWorkerPluginContext
) {
    private val jsGlobal = context.jsGlobal

    private class ClientRegistrationEntry(
        val scope: String,
        val scriptURL: String,
        val regObj: GenericObject,
        val swObj: GenericObject,
        var state: String,
        val executor: NjsServiceWorkerExecutor?
    )

    private val registrationsByScope = LinkedHashMap<String, ClientRegistrationEntry>()
    private val queuedClientMessages = ArrayList<BaseObject>()
    private var messagesStarted = false
    private var controllerEntry: ClientRegistrationEntry? = null
    private var readyPromise: JSPromise.Instance? = null
    private var readyResolved = false

    private data class CompletedSwFetch(
        val generation: Int,
        val docUrl: String,
        val docOrigin: String,
        val resolvedScope: String,
        val resolvedScriptUrl: String,
        val updateViaCache: String,
        val outPromise: JSPromise.Instance,
        val result: WebResourceResult?,
        val errorMessage: String?
    )

    private val fetchSupervisor = SupervisorJob()
    private val swFetchScope = CoroutineScope(fetchSupervisor + Dispatchers.IO)
    private val pendingLock = KNodePlatformLock()
    private val inFlightFetches = AtomicInt(0)
    private var generation: Int = 0
    private val completedFetches = ArrayDeque<CompletedSwFetch>()

    private lateinit var serviceWorkerCtor: AbstractFunction
    private lateinit var registrationCtor: AbstractFunction
    private lateinit var containerCtor: AbstractFunction
    private lateinit var containerObj: GenericObject
    private lateinit var cacheStorageBridge: NjsCacheStorageBridge
    private var originalFetchFn: BaseFunction? = null

    fun install() {
        val eventTargetProto = (jsGlobal.get("EventTarget", Scopable.OR_NULL) as? BaseFunction)?.prototype()

        serviceWorkerCtor = illegalEventTargetCtor("ServiceWorker", eventTargetProto)
        registrationCtor = illegalEventTargetCtor("ServiceWorkerRegistration", eventTargetProto)
        containerCtor = illegalEventTargetCtor("ServiceWorkerContainer", eventTargetProto)

        containerObj = GenericObject(containerCtor, jsGlobal).apply {
            context.events.attachEventTargetMethods(this, this)
            defineProperty("controller", fn("get_controller") { _, _ ->
                resolveCurrentController()?.swObj ?: Null
            }, jsGlobal.NOOP)
            defineProperty("ready", fn("get_ready") { _, _ ->
                ensureReadyPromise()
            }, jsGlobal.NOOP)
            set("oncontrollerchange", Null)
            set("onmessage", Null)
            set("onmessageerror", Null)
            setHidden("register", fn("register") { _, params ->
                val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
                val rawScriptUrl = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (rawScriptUrl.isNullOrBlank()) {
                    promise.reject(domException("TypeError", "Failed to execute 'register' on 'ServiceWorkerContainer': scriptURL is required."))
                    return@fn promise
                }
                val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val rawScope = opts?.get("scope", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                val updateViaCache = opts?.get("updateViaCache", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString()
                    ?: "imports"
                registerServiceWorker(rawScriptUrl, rawScope, updateViaCache, promise)
                promise
            })
            setHidden("getRegistration", fn("getRegistration") { _, params ->
                val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
                val rawUrl = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                val clientUrl = if (rawUrl != null) {
                    context.engine.resourceLoader.resolveUrl(rawUrl, context.engine.document.url)
                } else {
                    context.engine.document.url
                }
                val docOrigin = originOf(context.engine.document.url)
                if (originOf(clientUrl) != docOrigin) {
                    promise.reject(domException("SecurityError", "Cannot get ServiceWorker registration for cross-origin URL '$clientUrl'"))
                    return@fn promise
                }
                val match = findOrFetchRegistration(docOrigin, clientUrl)
                promise.resolve(match?.regObj ?: Undefined)
                promise
            })
            setHidden("getRegistrations", fn("getRegistrations") { _, _ ->
                val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
                val docOrigin = originOf(context.engine.document.url)
                val list = fetchAllRegistrations(docOrigin)
                promise.resolve(GenericArray(jsGlobal, jsGlobal.Array, list.map { it.regObj as BaseObject? }.toTypedArray()))
                promise
            })
            setHidden("startMessages", fn("startMessages") { _, _ ->
                messagesStarted = true
                flushQueuedClientMessages()
                Undefined
            })
        }

        val navObj = context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        navObj?.setHidden("serviceWorker", containerObj)

        for ((name, ctor) in listOf(
            "ServiceWorker" to serviceWorkerCtor,
            "ServiceWorkerRegistration" to registrationCtor,
            "ServiceWorkerContainer" to containerCtor
        )) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }

        cacheStorageBridge = NjsCacheStorageBridge(
            targetGlobal = jsGlobal,
            targetSelfObj = context.windowObj,
            context = context,
            originProvider = { originOf(context.engine.document.url) },
            baseUrlProvider = { context.engine.document.url }
        ).also { it.install() }

        wrapPageFetchWithControllerHook()

        // Hidden cross-plugin hook allowing :extensions:system:pushnotifications:webview to dispatch
        // PushEvent into an active ServiceWorkerGlobalScope without hard compile-time coupling.
        jsGlobal.setHidden("__genericuiSwDispatchPush", fn("__genericuiSwDispatchPush") { _, params ->
            val raw = params.getOrNull(0)
            val bytes = when {
                raw is Uint8Array.Instance -> raw.arrayStorage ?: ByteArray(0)
                raw != null && raw !== Undefined && raw !== Null -> raw.toString().encodeToByteArray()
                else -> ByteArray(0)
            }
            val target = resolveCurrentController() ?: registrationsByScope.values.lastOrNull()
            target?.executor?.dispatchPushEvent(bytes)
            jsGlobal.wrap(target?.executor != null)
        })
    }

    fun hasPendingRegistrations(): Boolean =
        inFlightFetches.load() > 0 || pendingLock.withLock { completedFetches.isNotEmpty() }

    fun pumpPendingRegistrations() {
        if (context.runtime.isInitialPageLoadActive) return
        val item = pendingLock.withLock {
            if (completedFetches.isEmpty()) null else completedFetches.removeFirst()
        } ?: return
        if (item.generation != generation) return
        finishRegistrationWithFetchedScript(
            docUrl = item.docUrl,
            docOrigin = item.docOrigin,
            resolvedScope = item.resolvedScope,
            resolvedScriptUrl = item.resolvedScriptUrl,
            updateViaCache = item.updateViaCache,
            outPromise = item.outPromise,
            scriptRes = item.result,
            fetchError = item.errorMessage
        )
    }

    fun dispose() {
        generation++
        fetchSupervisor.cancelChildren()
        pendingLock.withLock {
            completedFetches.clear()
        }
        for (entry in registrationsByScope.values) {
            entry.executor?.terminate()
        }
        registrationsByScope.clear()
        queuedClientMessages.clear()
        controllerEntry = null
    }

    private fun wrapPageFetchWithControllerHook() {
        val currentFetch = jsGlobal.get("fetch", Scopable.OR_NULL) as? BaseFunction ?: return
        originalFetchFn = currentFetch
        val wrappedFetch = fn("fetch") { _this, params ->
            val ctrl = resolveCurrentController()
            val exec = ctrl?.executor
            if (exec != null && exec.hasFetchHandler()) {
                val reqCtor = jsGlobal.get("Request", Scopable.OR_NULL) as? BaseFunction
                val firstArg = params.getOrNull(0)
                val secondArg = params.getOrNull(1)
                val reqObj = if (reqCtor != null && firstArg != null) {
                    val cloneFn = if (firstArg !is JSString.Instance && firstArg !== Undefined && firstArg !== Null) {
                        val hasUrl = firstArg.get("url", Scopable.OR_NULL) is JSString.Instance
                        if (hasUrl) firstArg.get("clone", Scopable.OR_NULL) as? BaseFunction else null
                    } else {
                        null
                    }
                    if (cloneFn != null) {
                        val clonedReq = cloneFn.call(firstArg)
                        if (secondArg != null && secondArg !== Undefined && secondArg !== Null) {
                            reqCtor.construct(clonedReq, secondArg)
                        } else {
                            clonedReq
                        }
                    } else {
                        reqCtor.construct(firstArg, secondArg ?: Undefined)
                    }
                } else {
                    null
                }
                if (reqObj != null) {
                    val intercepted = exec.tryInterceptFetch(reqObj)
                    if (intercepted != null) {
                        return@fn intercepted
                    }
                }
            }
            currentFetch.call(_this, *params)
        }
        jsGlobal.setHidden("fetch", wrappedFetch)
        context.windowObj.setHidden("fetch", wrappedFetch)
    }

    private fun registerServiceWorker(
        rawScriptUrl: String,
        rawScope: String?,
        updateViaCache: String,
        outPromise: JSPromise.Instance
    ) {
        val docUrl = context.engine.document.url
        val docOrigin = originOf(docUrl)
        val resolvedScriptUrl = try {
            context.engine.resourceLoader.resolveUrl(rawScriptUrl, docUrl)
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            outPromise.reject(domException("TypeError", "Invalid ServiceWorker scriptURL '$rawScriptUrl': ${t.message}"))
            return
        }
        val scriptOrigin = originOf(resolvedScriptUrl)
        if (docOrigin != "null" && scriptOrigin != docOrigin) {
            outPromise.reject(domException("SecurityError", "Cross-origin ServiceWorker script '$resolvedScriptUrl' is not allowed from '$docOrigin'"))
            return
        }

        val defaultScope = resolvedScriptUrl.substringBefore('?').substringBefore('#').let { clean ->
            val slash = clean.lastIndexOf('/')
            if (slash >= 0) clean.substring(0, slash + 1) else "$clean/"
        }
        val resolvedScope = if (rawScope != null) {
            context.engine.resourceLoader.resolveUrl(rawScope, docUrl)
        } else {
            defaultScope
        }
        if (docOrigin != "null" && originOf(resolvedScope) != docOrigin) {
            outPromise.reject(domException("SecurityError", "Cross-origin ServiceWorker scope '$resolvedScope' is not allowed from '$docOrigin'"))
            return
        }

        val currentGen = generation
        val isNetworkFetch = context.engine.resourceLoader.customFetcher == null &&
            (resolvedScriptUrl.startsWith("http://", ignoreCase = true) ||
                resolvedScriptUrl.startsWith("https://", ignoreCase = true))

        if (!isNetworkFetch) {
            context.scheduler.setTimeout(0.0) {
                if (currentGen != generation) return@setTimeout
                var fetched: WebResourceResult? = null
                var errMsg: String? = null
                try {
                    fetched = context.engine.resourceLoader.loadSubresourceSync(resolvedScriptUrl, docUrl)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Error) {
                    throw err
                } catch (t: Throwable) {
                    errMsg = t.message ?: t::class.simpleName ?: "Fetch failed"
                }
                finishRegistrationWithFetchedScript(
                    docUrl = docUrl,
                    docOrigin = docOrigin,
                    resolvedScope = resolvedScope,
                    resolvedScriptUrl = resolvedScriptUrl,
                    updateViaCache = updateViaCache,
                    outPromise = outPromise,
                    scriptRes = fetched,
                    fetchError = errMsg
                )
            }
            return
        }

        inFlightFetches.addAndFetch(1)
        swFetchScope.launch {
            var fetched: WebResourceResult? = null
            var errMsg: String? = null
            try {
                fetched = context.engine.resourceLoader.loadSync(
                    rawUrl = resolvedScriptUrl,
                    baseUrl = docUrl,
                    timeoutMs = 8_000L
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Error) {
                throw err
            } catch (t: Throwable) {
                errMsg = t.message ?: t::class.simpleName ?: "Fetch failed"
            } finally {
                pendingLock.withLock {
                    if (currentGen == generation) {
                        completedFetches.addLast(
                            CompletedSwFetch(
                                generation = currentGen,
                                docUrl = docUrl,
                                docOrigin = docOrigin,
                                resolvedScope = resolvedScope,
                                resolvedScriptUrl = resolvedScriptUrl,
                                updateViaCache = updateViaCache,
                                outPromise = outPromise,
                                result = fetched,
                                errorMessage = errMsg
                            )
                        )
                    }
                }
                inFlightFetches.addAndFetch(-1)
            }
        }
    }

    private fun finishRegistrationWithFetchedScript(
        docUrl: String,
        docOrigin: String,
        resolvedScope: String,
        resolvedScriptUrl: String,
        updateViaCache: String,
        outPromise: JSPromise.Instance,
        scriptRes: WebResourceResult?,
        fetchError: String?
    ) {
        if (scriptRes == null || fetchError != null) {
            outPromise.reject(domException("TypeError", "Failed to fetch ServiceWorker script '$resolvedScriptUrl': ${fetchError ?: "Unknown error"}"))
            return
        }
        if (!scriptRes.ok) {
            outPromise.reject(domException("TypeError", "ServiceWorker script '$resolvedScriptUrl' returned HTTP ${scriptRes.status}"))
            return
        }

        val scriptBody = scriptRes.decodeUtf8Text()
        context.sendHostPluginRequest(
            pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
            command = ServiceWorkerWebViewFeaturePlugin.CMD_SW_REGISTER,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "origin" to BinaryValue.ofString(docOrigin),
                    "scope" to BinaryValue.ofString(resolvedScope),
                    "scriptURL" to BinaryValue.ofString(resolvedScriptUrl),
                    "state" to BinaryValue.ofString("installing"),
                    "updateViaCache" to BinaryValue.ofString(updateViaCache)
                )
            )
        )

        val regObj = createRegistrationObject(docOrigin, resolvedScope, resolvedScriptUrl)
        val swObj = createServiceWorkerObject(resolvedScriptUrl, "installing")
        lateinit var entry: ClientRegistrationEntry

        val executor = NjsServiceWorkerExecutor(
            origin = docOrigin,
            scope = resolvedScope,
            scriptURL = resolvedScriptUrl,
            context = context,
            onStateTransition = { newState ->
                entry.state = newState
                swObj.setHidden("state", jsGlobal.wrap(newState))
                when (newState) {
                    "installing" -> {
                        regObj.setHidden("installing", swObj)
                        regObj.setHidden("waiting", Null)
                        regObj.setHidden("active", Null)
                    }
                    "installed" -> {
                        regObj.setHidden("installing", Null)
                        regObj.setHidden("waiting", swObj)
                        regObj.setHidden("active", Null)
                    }
                    "activating", "activated" -> {
                        regObj.setHidden("installing", Null)
                        regObj.setHidden("waiting", Null)
                        regObj.setHidden("active", swObj)
                    }
                    "redundant" -> {
                        if (regObj.get("active", Scopable.OR_NULL) === swObj) regObj.setHidden("active", Null)
                        if (regObj.get("waiting", Scopable.OR_NULL) === swObj) regObj.setHidden("waiting", Null)
                        if (regObj.get("installing", Scopable.OR_NULL) === swObj) regObj.setHidden("installing", Null)
                    }
                }
                context.sendHostPluginRequest(
                    pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                    command = ServiceWorkerWebViewFeaturePlugin.CMD_SW_UPDATE_STATE,
                    payload = BinaryValue.ofObject(
                        linkedMapOf(
                            "origin" to BinaryValue.ofString(docOrigin),
                            "scope" to BinaryValue.ofString(resolvedScope),
                            "state" to BinaryValue.ofString(newState)
                        )
                    )
                )
                context.events.dispatchSimpleEvent(swObj, "statechange", bubbles = false, cancelable = false)
            },
            onPostMessageToClient = { msgData ->
                deliverMessageToContainer(msgData, docOrigin)
            },
            onClaimClients = {
                activateController(entry)
            }
        )

        entry = ClientRegistrationEntry(
            scope = resolvedScope,
            scriptURL = resolvedScriptUrl,
            regObj = regObj,
            swObj = swObj,
            state = "installing",
            executor = executor
        )
        wireRegistrationActions(entry, docOrigin)
        wireServiceWorkerPostMessage(swObj, executor)

        registrationsByScope[resolvedScope]?.executor?.terminate()
        registrationsByScope[resolvedScope] = entry
        context.events.dispatchSimpleEvent(regObj, "updatefound", bubbles = false, cancelable = false)

        try {
            executor.start(scriptBody)
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Error) {
            throw err
        } catch (t: Throwable) {
            entry.state = "redundant"
            swObj.setHidden("state", jsGlobal.wrap("redundant"))
            executor.terminate()
            registrationsByScope.remove(resolvedScope)
            context.sendHostPluginRequest(
                pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                command = ServiceWorkerWebViewFeaturePlugin.CMD_SW_UNREGISTER,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString(docOrigin),
                        "scope" to BinaryValue.ofString(resolvedScope)
                    )
                )
            )
            outPromise.reject(domException("TypeError", "ServiceWorker script evaluation failed: ${t.message}"))
            return
        }

        if (entry.state == "activated" && docUrl.startsWith(resolvedScope)) {
            activateController(entry)
        }
        resolveReadyIfMatching(docUrl)
        outPromise.resolve(regObj)
    }

    private fun activateController(entry: ClientRegistrationEntry) {
        if (controllerEntry === entry) return
        controllerEntry = entry
        context.scheduler.queueMicrotask {
            context.events.dispatchSimpleEvent(containerObj, "controllerchange", bubbles = false, cancelable = false)
        }
    }

    private fun deliverMessageToContainer(msgData: BaseObject, origin: String) {
        val hasHandler = (containerObj.get("onmessage", Scopable.OR_NULL) is BaseFunction) || messagesStarted
        if (!hasHandler) {
            queuedClientMessages.add(msgData)
            return
        }
        context.scheduler.queueMicrotask {
            dispatchContainerMessageEvent(msgData, origin)
        }
    }

    private fun flushQueuedClientMessages() {
        if (queuedClientMessages.isEmpty()) return
        val origin = originOf(context.engine.document.url)
        val pending = queuedClientMessages.toList()
        queuedClientMessages.clear()
        for (msg in pending) {
            context.scheduler.queueMicrotask {
                dispatchContainerMessageEvent(msg, origin)
            }
        }
    }

    private fun dispatchContainerMessageEvent(msgData: BaseObject, origin: String) {
        val msgCtor = jsGlobal.get("MessageEvent", Scopable.OR_NULL) as? BaseFunction
        val initDict = GenericObject(jsGlobal).apply {
            set("data", msgData)
            set("origin", jsGlobal.wrap(origin))
            set("lastEventId", jsGlobal.wrap(""))
        }
        val evt = (msgCtor?.construct(jsGlobal.wrap("message"), initDict) as? GenericObject)
            ?: context.events.createSimpleEvent("message", bubbles = false, cancelable = false).apply {
                set("data", msgData)
                set("origin", jsGlobal.wrap(origin))
            }
        evt.set("source", controllerEntry?.swObj ?: Null)
        context.events.dispatchEventObject(containerObj, evt)
    }

    private fun ensureReadyPromise(): JSPromise.Instance {
        readyPromise?.let { return it }
        val p = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
        readyPromise = p
        resolveReadyIfMatching(context.engine.document.url)
        return p
    }

    private fun resolveReadyIfMatching(docUrl: String) {
        val p = readyPromise ?: return
        if (readyResolved) return
        val match = findOrFetchRegistration(originOf(docUrl), docUrl)
        if (match != null && match.state == "activated") {
            readyResolved = true
            p.resolve(match.regObj)
        }
    }

    private fun resolveCurrentController(): ClientRegistrationEntry? {
        controllerEntry?.let { if (it.state == "activated") return it }
        val docUrl = context.engine.document.url
        val match = findOrFetchRegistration(originOf(docUrl), docUrl)
        if (match != null && match.state == "activated") {
            controllerEntry = match
            return match
        }
        return null
    }

    private fun findOrFetchRegistration(origin: String, clientUrl: String): ClientRegistrationEntry? {
        val local = registrationsByScope.values
            .filter { clientUrl.isEmpty() || clientUrl.startsWith(it.scope) }
            .maxByOrNull { it.scope.length }
        if (local != null) return local

        val raw = context.sendHostPluginRequest(
            pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
            command = ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATION,
            payload = BinaryValue.ofObject(
                linkedMapOf(
                    "origin" to BinaryValue.ofString(origin),
                    "clientURL" to BinaryValue.ofString(clientUrl)
                )
            )
        )
        if (raw == null || raw.isNull) return null
        return materializeFromHostRecord(origin, raw)
    }

    private fun fetchAllRegistrations(origin: String): List<ClientRegistrationEntry> {
        val raw = context.sendHostPluginRequest(
            pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
            command = ServiceWorkerWebViewFeaturePlugin.CMD_SW_GET_REGISTRATIONS,
            payload = BinaryValue.ofObject(linkedMapOf("origin" to BinaryValue.ofString(origin)))
        )
        return raw?.arrayElements.orEmpty().mapNotNull { materializeFromHostRecord(origin, it) }
    }

    private fun materializeFromHostRecord(origin: String, rec: BinaryValue): ClientRegistrationEntry? {
        val scope = rec["scope"]?.asString()?.takeIf { it.isNotBlank() } ?: return null
        registrationsByScope[scope]?.let { return it }
        val scriptURL = rec["scriptURL"]?.asString().orEmpty()
        val state = rec["state"]?.asString() ?: "activated"
        val regObj = createRegistrationObject(origin, scope, scriptURL)
        val swObj = createServiceWorkerObject(scriptURL, state)
        when (state) {
            "installing" -> regObj.setHidden("installing", swObj)
            "installed" -> regObj.setHidden("waiting", swObj)
            else -> regObj.setHidden("active", swObj)
        }
        val entry = ClientRegistrationEntry(
            scope = scope,
            scriptURL = scriptURL,
            regObj = regObj,
            swObj = swObj,
            state = state,
            executor = null
        )
        wireRegistrationActions(entry, origin)
        registrationsByScope[scope] = entry
        return entry
    }

    private fun createServiceWorkerObject(scriptURL: String, initialState: String): GenericObject =
        GenericObject(serviceWorkerCtor, jsGlobal).apply {
            context.events.attachEventTargetMethods(this, this)
            setHidden("scriptURL", jsGlobal.wrap(scriptURL))
            setHidden("state", jsGlobal.wrap(initialState))
            set("onstatechange", Null)
            set("onerror", Null)
            setHidden("postMessage", fn("postMessage") { _, _ -> Undefined })
        }

    private fun wireServiceWorkerPostMessage(swObj: GenericObject, executor: NjsServiceWorkerExecutor) {
        swObj.setHidden("postMessage", fn("postMessage") { _, params ->
            val msg = params.getOrNull(0) ?: Undefined
            executor.dispatchMessageFromClient(msg)
            Undefined
        })
    }

    private fun createRegistrationObject(origin: String, scope: String, scriptURL: String): GenericObject =
        GenericObject(registrationCtor, jsGlobal).apply {
            context.events.attachEventTargetMethods(this, this)
            setHidden("scope", jsGlobal.wrap(scope))
            setHidden("installing", Null)
            setHidden("waiting", Null)
            setHidden("active", Null)
            set("onupdatefound", Null)
            setHidden("navigationPreload", createNavigationPreloadManager())
            setHidden("showNotification", fn("showNotification") { _, params ->
                val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
                val title = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null }?.toString()
                if (title == null) {
                    promise.reject(domException("TypeError", "Failed to execute 'showNotification': title is required."))
                    return@fn promise
                }
                val opts = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }
                val fields = linkedMapOf<String, BinaryValue>(
                    "id" to BinaryValue.ofString("sw-notif-${context.scheduler.nowMs().toLong()}"),
                    "title" to BinaryValue.ofString(title),
                    "body" to BinaryValue.ofString(opts?.get("body", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty()),
                    "tag" to BinaryValue.ofString(opts?.get("tag", Scopable.OR_NULL)?.takeIf { it !== Undefined && it !== Null }?.toString().orEmpty())
                )
                val reply = context.sendHostPluginRequest(
                    pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                    command = ServiceWorkerWebViewFeaturePlugin.CMD_SW_SHOW_NOTIFICATION,
                    payload = BinaryValue.ofObject(fields)
                )
                if (reply?.get("ok")?.asBoolean(false) == true) {
                    promise.resolve(Undefined)
                } else {
                    promise.reject(domException("TypeError", reply?.get("error")?.asString() ?: "Notification unavailable"))
                }
                promise
            })
        }

    private fun wireRegistrationActions(entry: ClientRegistrationEntry, origin: String) {
        entry.regObj.setHidden("update", fn("update") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            registerServiceWorker(entry.scriptURL, entry.scope, "imports", promise)
            promise
        })
        entry.regObj.setHidden("unregister", fn("unregister") { _, _ ->
            val promise = JSPromise.Instance(jsGlobal, jsGlobal.Promise)
            val removed = context.sendHostPluginRequest(
                pluginId = ServiceWorkerWebViewFeaturePlugin.PLUGIN_ID,
                command = ServiceWorkerWebViewFeaturePlugin.CMD_SW_UNREGISTER,
                payload = BinaryValue.ofObject(
                    linkedMapOf(
                        "origin" to BinaryValue.ofString(origin),
                        "scope" to BinaryValue.ofString(entry.scope)
                    )
                )
            )?.asBoolean(false) == true
            entry.executor?.terminate()
            registrationsByScope.remove(entry.scope)
            if (controllerEntry === entry) {
                controllerEntry = null
            }
            entry.state = "redundant"
            entry.swObj.setHidden("state", jsGlobal.wrap("redundant"))
            promise.resolve(jsGlobal.wrap(removed))
            promise
        })
    }

    private fun createNavigationPreloadManager(): GenericObject {
        var enabled = false
        var headerValue = "true"
        return GenericObject(jsGlobal).apply {
            setHidden("enable", fn("enable") { _, _ ->
                enabled = true
                JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
            })
            setHidden("disable", fn("disable") { _, _ ->
                enabled = false
                JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
            })
            setHidden("setHeaderValue", fn("setHeaderValue") { _, p ->
                headerValue = p.getOrNull(0)?.toString().orEmpty()
                JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(Undefined) }
            })
            setHidden("getState", fn("getState") { _, _ ->
                val st = GenericObject(jsGlobal).apply {
                    set("enabled", jsGlobal.wrap(enabled))
                    set("headerValue", jsGlobal.wrap(headerValue))
                }
                JSPromise.Instance(jsGlobal, jsGlobal.Promise).apply { resolve(st) }
            })
        }
    }

    private fun originOf(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val schemeIdx = trimmed.indexOf("://")
        if (schemeIdx <= 0) return "null"
        val scheme = trimmed.substring(0, schemeIdx).lowercase()
        val rest = trimmed.substring(schemeIdx + 3)
        val slash = rest.indexOf('/')
        val authority = if (slash >= 0) rest.substring(0, slash) else rest
        return if (authority.isBlank()) "null" else "$scheme://$authority"
    }

    private fun illegalEventTargetCtor(
        ctorName: String,
        eventTargetProto: BaseObject?
    ): AbstractFunction = object : AbstractFunction(jsGlobal) {
        init {
            if (eventTargetProto != null) {
                (prototype() as? GenericObject)?.setPrototypeOf(eventTargetProto)
            }
        }

        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun construct(vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun name(): String = ctorName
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

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
