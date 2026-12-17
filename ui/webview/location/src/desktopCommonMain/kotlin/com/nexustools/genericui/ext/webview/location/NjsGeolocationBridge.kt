package com.nexustools.genericui.ext.webview.location

import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.JSError
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined
import kotlin.coroutines.cancellation.CancellationException

/**
 * Installs W3C `Geolocation`, `GeolocationPosition`, `GeolocationCoordinates`,
 * `GeolocationPositionError`, and `navigator.geolocation` (`getCurrentPosition`,
 * `watchPosition`, `clearWatch`) onto an isolated NJS WebView worker runtime.
 */
internal class NjsGeolocationBridge(
    private val context: WebViewWorkerPluginContext
) {
    private data class ActiveWatch(
        val watchId: Int,
        val onSuccess: BaseFunction,
        val onError: BaseFunction?,
        var timeoutTimerId: Int? = null
    )

    private data class PendingGetRequest(
        val requestId: String,
        val onSuccess: BaseFunction,
        val onError: BaseFunction?,
        var timeoutTimerId: Int? = null
    )

    private val jsGlobal = context.jsGlobal

    private lateinit var geolocationCtor: AbstractFunction
    private lateinit var positionCtor: AbstractFunction
    private lateinit var coordsCtor: AbstractFunction
    private lateinit var positionErrorCtor: AbstractFunction
    private lateinit var geolocationObj: GenericObject

    private var nextWatchId: Int = 1
    private var nextRequestSeq: Int = 1
    private val activeWatches = LinkedHashMap<Int, ActiveWatch>()
    private val pendingGetRequests = LinkedHashMap<String, PendingGetRequest>()

    fun install() {
        geolocationCtor = illegalCtor("Geolocation")
        positionCtor = illegalCtor("GeolocationPosition")
        coordsCtor = illegalCtor("GeolocationCoordinates")
        positionErrorCtor = illegalCtor("GeolocationPositionError").apply {
            attachErrorCodeConstants(this)
            (prototype() as? GenericObject)?.let { attachErrorCodeConstants(it) }
        }

        for ((name, ctor) in listOf(
            "Geolocation" to geolocationCtor,
            "GeolocationPosition" to positionCtor,
            "GeolocationCoordinates" to coordsCtor,
            "GeolocationPositionError" to positionErrorCtor
        )) {
            jsGlobal.setHidden(name, ctor)
            context.windowObj.setHidden(name, ctor)
        }

        geolocationObj = GenericObject(geolocationCtor, jsGlobal)
        geolocationObj.setHidden("getCurrentPosition", fn("getCurrentPosition") { _, params ->
            handleGetCurrentPosition(params)
        })
        geolocationObj.setHidden("watchPosition", fn("watchPosition") { _, params ->
            handleWatchPosition(params)
        })
        geolocationObj.setHidden("clearWatch", fn("clearWatch") { _, params ->
            handleClearWatch(params)
        })

        val navObj = context.windowObj.get("navigator", Scopable.OR_NULL) as? GenericObject
        if (navObj != null) {
            navObj.defineProperty(
                "geolocation",
                fn("get_geolocation") { _, _ -> geolocationObj },
                jsGlobal.NOOP
            )
        }

        context.addHostEventListener(LocationWebViewFeaturePlugin.PLUGIN_ID) { eventName, payload ->
            if (payload == null) return@addHostEventListener
            when (eventName) {
                LocationWebViewFeaturePlugin.EVT_GEO_ASYNC_RESULT -> handleHostAsyncGetResult(payload)
                LocationWebViewFeaturePlugin.EVT_GEO_WATCH_UPDATE -> handleHostWatchUpdate(payload)
            }
        }
    }

    fun hasPendingAsyncWork(): Boolean =
        activeWatches.isNotEmpty() || pendingGetRequests.isNotEmpty()

    fun resetForNewDocument() {
        val watchIds = activeWatches.keys.toList()
        for (watchId in watchIds) {
            activeWatches[watchId]?.timeoutTimerId?.let { context.scheduler.clearTimer(it) }
            try {
                context.sendHostPluginRequest(
                    LocationWebViewFeaturePlugin.PLUGIN_ID,
                    LocationWebViewFeaturePlugin.CMD_GEO_CLEAR_WATCH,
                    BinaryValue.ofObject(linkedMapOf("watchId" to BinaryValue.ofInt(watchId)))
                )
            } catch (t: Throwable) {
                if (t is CancellationException || t is Error) throw t
                println("[GenericUI WebView] Ignoring clearWatch($watchId) during reset: ${t.message}")
            }
        }
        activeWatches.clear()
        for (req in pendingGetRequests.values) {
            req.timeoutTimerId?.let { context.scheduler.clearTimer(it) }
        }
        pendingGetRequests.clear()
    }

    private fun handleGetCurrentPosition(params: Array<out BaseObject>): BaseObject {
        val successCb = params.getOrNull(0) as? BaseFunction
            ?: throw JSError.JavaException(
                "TypeError",
                "Failed to execute 'getCurrentPosition' on 'Geolocation': parameter 1 is not of type 'Function'."
            )
        val errorCb = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.let { raw ->
            raw as? BaseFunction ?: throw JSError.JavaException(
                "TypeError",
                "Failed to execute 'getCurrentPosition' on 'Geolocation': parameter 2 is not of type 'Function'."
            )
        }
        val opts = parsePositionOptions(params.getOrNull(2))
        val reqId = "geo-req-${nextRequestSeq++}"
        val pendingReq = PendingGetRequest(reqId, successCb, errorCb)
        pendingGetRequests[reqId] = pendingReq

        if (opts.timeoutMs in 1L until Long.MAX_VALUE) {
            pendingReq.timeoutTimerId = context.scheduler.setTimeout(opts.timeoutMs.toDouble()) {
                val removed = pendingGetRequests.remove(reqId) ?: return@setTimeout
                removed.onError?.let { cb ->
                    val errJs = buildPositionErrorObject(3, "Geolocation request timed out.")
                    context.scheduler.invokeJsCallbackSafely(cb, Undefined, errJs)
                }
            }
        }

        val reqPayload = BinaryValue.ofObject(
            linkedMapOf(
                "requestId" to BinaryValue.ofString(reqId),
                "enableHighAccuracy" to BinaryValue.ofBoolean(opts.enableHighAccuracy),
                "timeoutMs" to BinaryValue.ofLong(opts.timeoutMs),
                "maximumAgeMs" to BinaryValue.ofLong(opts.maximumAgeMs)
            )
        )
        val response = try {
            context.sendHostPluginRequest(
                LocationWebViewFeaturePlugin.PLUGIN_ID,
                LocationWebViewFeaturePlugin.CMD_GEO_GET_POSITION,
                reqPayload
            )
        } catch (t: Throwable) {
            pendingReq.timeoutTimerId?.let { context.scheduler.clearTimer(it) }
            pendingGetRequests.remove(reqId)
            scheduleErrorCallback(errorCb, 2, t.message ?: "Host geolocation request failed.")
            return Undefined
        }

        if (response != null && response["pending"]?.asBoolean(false) != true) {
            pendingReq.timeoutTimerId?.let { context.scheduler.clearTimer(it) }
            pendingGetRequests.remove(reqId)
            scheduleResponseDelivery(response, successCb, errorCb)
        }
        return Undefined
    }

    private fun handleWatchPosition(params: Array<out BaseObject>): BaseObject {
        val successCb = params.getOrNull(0) as? BaseFunction
            ?: throw JSError.JavaException(
                "TypeError",
                "Failed to execute 'watchPosition' on 'Geolocation': parameter 1 is not of type 'Function'."
            )
        val errorCb = params.getOrNull(1)?.takeIf { it !== Undefined && it !== Null }?.let { raw ->
            raw as? BaseFunction ?: throw JSError.JavaException(
                "TypeError",
                "Failed to execute 'watchPosition' on 'Geolocation': parameter 2 is not of type 'Function'."
            )
        }
        val opts = parsePositionOptions(params.getOrNull(2))
        val watchId = nextWatchId++
        val watch = ActiveWatch(watchId, successCb, errorCb)
        activeWatches[watchId] = watch

        val reqPayload = BinaryValue.ofObject(
            linkedMapOf(
                "watchId" to BinaryValue.ofInt(watchId),
                "enableHighAccuracy" to BinaryValue.ofBoolean(opts.enableHighAccuracy),
                "timeoutMs" to BinaryValue.ofLong(opts.timeoutMs),
                "maximumAgeMs" to BinaryValue.ofLong(opts.maximumAgeMs)
            )
        )
        val response = try {
            context.sendHostPluginRequest(
                LocationWebViewFeaturePlugin.PLUGIN_ID,
                LocationWebViewFeaturePlugin.CMD_GEO_START_WATCH,
                reqPayload
            )
        } catch (t: Throwable) {
            scheduleErrorCallback(errorCb, 2, t.message ?: "Host watchPosition request failed.")
            null
        }

        val initial = response?.get("initial")
        if (initial != null) {
            context.scheduler.queueMicrotask {
                if (watchId in activeWatches) {
                    deliverWatchPayload(initial, watch)
                }
            }
        }
        return jsGlobal.wrap(watchId.toDouble())
    }

    private fun handleClearWatch(params: Array<out BaseObject>): BaseObject {
        val raw = params.getOrNull(0)?.takeIf { it !== Undefined && it !== Null } ?: return Undefined
        val watchId = raw.toDouble().toInt()
        val removed = activeWatches.remove(watchId) ?: return Undefined
        removed.timeoutTimerId?.let { context.scheduler.clearTimer(it) }
        try {
            context.sendHostPluginRequest(
                LocationWebViewFeaturePlugin.PLUGIN_ID,
                LocationWebViewFeaturePlugin.CMD_GEO_CLEAR_WATCH,
                BinaryValue.ofObject(linkedMapOf("watchId" to BinaryValue.ofInt(watchId)))
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            println("[GenericUI WebView] Ignoring clearWatch($watchId) IPC error: ${t.message}")
        }
        return Undefined
    }

    private fun handleHostAsyncGetResult(payload: BinaryValue) {
        val reqId = payload["requestId"]?.asString() ?: return
        val req = pendingGetRequests.remove(reqId) ?: return
        req.timeoutTimerId?.let { context.scheduler.clearTimer(it) }
        scheduleResponseDelivery(payload, req.onSuccess, req.onError)
    }

    private fun handleHostWatchUpdate(payload: BinaryValue) {
        val watchId = payload["watchId"]?.asInt() ?: return
        val watch = activeWatches[watchId] ?: return
        context.scheduler.queueMicrotask {
            if (watchId in activeWatches) {
                deliverWatchPayload(payload, watch)
            }
        }
    }

    private fun scheduleResponseDelivery(
        response: BinaryValue,
        onSuccess: BaseFunction,
        onError: BaseFunction?
    ) {
        context.scheduler.queueMicrotask {
            if (response["ok"]?.asBoolean(false) == true) {
                val posVal = response["position"] ?: return@queueMicrotask
                val posJs = buildPositionObject(posVal)
                context.scheduler.invokeJsCallbackSafely(onSuccess, Undefined, posJs)
            } else if (onError != null) {
                val errVal = response["error"]
                val code = errVal?.get("code")?.asInt() ?: 2
                val msg = errVal?.get("message")?.asString() ?: "Geolocation position unavailable."
                val errJs = buildPositionErrorObject(code, msg)
                context.scheduler.invokeJsCallbackSafely(onError, Undefined, errJs)
            }
        }
    }

    private fun deliverWatchPayload(payload: BinaryValue, watch: ActiveWatch) {
        if (payload["ok"]?.asBoolean(false) == true) {
            val posVal = payload["position"] ?: return
            val posJs = buildPositionObject(posVal)
            context.scheduler.invokeJsCallbackSafely(watch.onSuccess, Undefined, posJs)
        } else {
            val errCb = watch.onError ?: return
            val errVal = payload["error"]
            val code = errVal?.get("code")?.asInt() ?: 2
            val msg = errVal?.get("message")?.asString() ?: "Geolocation position unavailable."
            val errJs = buildPositionErrorObject(code, msg)
            context.scheduler.invokeJsCallbackSafely(errCb, Undefined, errJs)
        }
    }

    private fun scheduleErrorCallback(errorCb: BaseFunction?, code: Int, message: String) {
        if (errorCb == null) return
        context.scheduler.queueMicrotask {
            val errJs = buildPositionErrorObject(code, message)
            context.scheduler.invokeJsCallbackSafely(errorCb, Undefined, errJs)
        }
    }

    private fun buildPositionObject(posVal: BinaryValue): GenericObject {
        val cVal = posVal["coords"]
        val lat = cVal?.get("latitude")?.asDouble() ?: 0.0
        val lon = cVal?.get("longitude")?.asDouble() ?: 0.0
        val alt = cVal?.get("altitude")?.asDouble()
        val acc = cVal?.get("accuracy")?.asDouble() ?: 10.0
        val altAcc = cVal?.get("altitudeAccuracy")?.asDouble()
        val heading = cVal?.get("heading")?.asDouble()
        val speed = cVal?.get("speed")?.asDouble()
        val ts = (posVal["timestamp"]?.asLong() ?: 0L).toDouble()

        val coordsObj = GenericObject(coordsCtor, jsGlobal).apply {
            defineReadOnly("latitude", jsGlobal.wrap(lat))
            defineReadOnly("longitude", jsGlobal.wrap(lon))
            defineReadOnly("altitude", alt?.let { jsGlobal.wrap(it) } ?: Null)
            defineReadOnly("accuracy", jsGlobal.wrap(acc))
            defineReadOnly("altitudeAccuracy", altAcc?.let { jsGlobal.wrap(it) } ?: Null)
            defineReadOnly("heading", heading?.let { jsGlobal.wrap(it) } ?: Null)
            defineReadOnly("speed", speed?.let { jsGlobal.wrap(it) } ?: Null)
            setHidden("toJSON", fn("toJSON") { _, _ ->
                GenericObject(jsGlobal).apply {
                    set("latitude", jsGlobal.wrap(lat))
                    set("longitude", jsGlobal.wrap(lon))
                    set("altitude", alt?.let { jsGlobal.wrap(it) } ?: Null)
                    set("accuracy", jsGlobal.wrap(acc))
                    set("altitudeAccuracy", altAcc?.let { jsGlobal.wrap(it) } ?: Null)
                    set("heading", heading?.let { jsGlobal.wrap(it) } ?: Null)
                    set("speed", speed?.let { jsGlobal.wrap(it) } ?: Null)
                }
            })
        }

        return GenericObject(positionCtor, jsGlobal).apply {
            defineReadOnly("coords", coordsObj)
            defineReadOnly("timestamp", jsGlobal.wrap(ts))
            setHidden("toJSON", fn("toJSON") { _, _ ->
                GenericObject(jsGlobal).apply {
                    set("coords", coordsObj)
                    set("timestamp", jsGlobal.wrap(ts))
                }
            })
        }
    }

    private fun buildPositionErrorObject(code: Int, message: String): GenericObject =
        GenericObject(positionErrorCtor, jsGlobal).apply {
            defineReadOnly("code", jsGlobal.wrap(code.toDouble()))
            defineReadOnly("message", jsGlobal.wrap(message))
            attachErrorCodeConstants(this)
        }

    private fun attachErrorCodeConstants(target: GenericObject) {
        target.setHidden("PERMISSION_DENIED", jsGlobal.wrap(1.0))
        target.setHidden("POSITION_UNAVAILABLE", jsGlobal.wrap(2.0))
        target.setHidden("TIMEOUT", jsGlobal.wrap(3.0))
    }

    private data class ParsedOptions(
        val enableHighAccuracy: Boolean,
        val timeoutMs: Long,
        val maximumAgeMs: Long
    )

    private fun parsePositionOptions(raw: BaseObject?): ParsedOptions {
        if (raw == null || raw === Undefined || raw === Null) {
            return ParsedOptions(enableHighAccuracy = false, timeoutMs = Long.MAX_VALUE, maximumAgeMs = 0L)
        }
        val highAcc = raw.get("enableHighAccuracy", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toBool() ?: false
        val timeoutRaw = raw.get("timeout", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toDouble()
        val timeoutMs = when {
            timeoutRaw == null || timeoutRaw.isNaN() || timeoutRaw.isInfinite() -> Long.MAX_VALUE
            timeoutRaw <= 0.0 -> 0L
            else -> timeoutRaw.toLong()
        }
        val maxAgeRaw = raw.get("maximumAge", Scopable.OR_NULL)
            ?.takeIf { it !== Undefined && it !== Null }?.toDouble()
        val maxAgeMs = when {
            maxAgeRaw == null || maxAgeRaw.isNaN() || maxAgeRaw <= 0.0 -> 0L
            maxAgeRaw.isInfinite() -> Long.MAX_VALUE
            else -> maxAgeRaw.toLong()
        }
        return ParsedOptions(highAcc, timeoutMs, maxAgeMs)
    }

    private fun GenericObject.defineReadOnly(name: String, value: BaseObject) {
        defineProperty(name, fn("get_$name") { _, _ -> value }, jsGlobal.NOOP)
    }

    private fun illegalCtor(ctorName: String): AbstractFunction = object : AbstractFunction(jsGlobal) {
        override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun construct(vararg params: BaseObject): BaseObject =
            throw JSError.JavaException("TypeError", "Illegal constructor")

        override fun name(): String = ctorName
    }

    private fun fn(name: String, body: (BaseObject, Array<out BaseObject>) -> BaseObject): AbstractFunction =
        object : AbstractFunction(jsGlobal) {
            override fun call(_this: BaseObject, vararg params: BaseObject): BaseObject = body(_this, params)
            override fun name(): String = name
        }
}
