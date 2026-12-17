package com.nexustools.genericui.ext.webview.location

import com.nexustools.knode.location.DeviceMotionData
import com.nexustools.knode.location.DeviceOrientationData
import com.nexustools.knode.location.GeolocationError
import com.nexustools.knode.location.GeolocationErrorCode
import com.nexustools.knode.location.GeolocationPositionData
import com.nexustools.knode.location.GeolocationWatchOptions
import com.nexustools.knode.location.LocationManager
import com.nexustools.knode.location.LocationPermissionStatus
import com.nexustools.knode.location.SensorKind
import com.nexustools.knode.location.SensorSample
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * [WebViewFeaturePlugin] (`genericui.location`) bridging W3C Geolocation (`navigator.geolocation`),
 * `DeviceOrientationEvent` / `DeviceMotionEvent`, and all 8 W3C Generic Sensor classes to
 * [LocationManager].
 */
class LocationWebViewFeaturePlugin(
    private val manager: LocationManager = LocationManager.shared
) : WebViewFeaturePlugin {

    private class BridgePair(
        val geo: NjsGeolocationBridge,
        val sensors: NjsSensorsAndOrientationBridge
    )

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_LOCATION
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, BridgePair>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, BridgePair>()
    private val watchMappingBySessionAndWorkerId = LinkedHashMap<Pair<String, Int>, Int>()
    private var listenersInstalled = false

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val pair = BridgePair(
            geo = NjsGeolocationBridge(context),
            sensors = NjsSensorsAndOrientationBridge(context)
        )
        withLock {
            bridgesByRuntime[context.runtime] = pair
            bridgesByEngine[context.engine] = pair
        }
        pair.geo.install()
        pair.sensors.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val pair = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return pair.geo.hasPendingAsyncWork() || pair.sensors.hasPendingAsyncWork()
    }

    override fun pumpAsyncWork(runtime: WebViewWorkerRuntime) {
        val pair = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return
        pair.sensors.pumpActiveSensors()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        // CRITICAL: Never permanently dispose or remove bridges from maps here because
        // WebAlienDocumentEngine.replaceDocument calls onDocumentDisposed on every loadHtml().
        val pair = withLock {
            bridgesByEngine[engine]
        } ?: return
        pair.geo.resetForNewDocument()
        pair.sensors.resetForNewDocument()
    }

    override fun onWorkerDisposed(runtime: WebViewWorkerRuntime) {
        val pair = withLock {
            val fromRt = bridgesByRuntime.remove(runtime)
            val fromEng = bridgesByEngine.remove(runtime.engine)
            fromRt ?: fromEng
        } ?: return
        pair.geo.resetForNewDocument()
        pair.sensors.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        val needListeners = withLock {
            activeContextsByWebView[context.webViewId] = context
            if (!listenersInstalled) {
                listenersInstalled = true
                true
            } else {
                false
            }
        }
        if (needListeners) {
            manager.addOrientationListener { ori ->
                broadcastToAttachedSessions(EVT_DEVICE_ORIENTATION, encodeOrientation(ori))
            }
            manager.addMotionListener { motion ->
                broadcastToAttachedSessions(EVT_DEVICE_MOTION, encodeMotion(motion))
            }
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        val toClear = withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            val keys = watchMappingBySessionAndWorkerId.keys.filter { it.first == context.webViewId }
            keys.mapNotNull { k -> watchMappingBySessionAndWorkerId.remove(k) }
        }
        for (hostWatchId in toClear) {
            manager.clearWatch(hostWatchId)
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_GEO_PERMISSION -> runBlocking { handleGeoPermissionSuspend(payload) }
        else -> dispatchSyncPluginRequest(requestId, payload, context)
    }

    override suspend fun handleHostPluginRequestSuspend(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_GEO_PERMISSION -> handleGeoPermissionSuspend(payload)
        else -> dispatchSyncPluginRequest(requestId, payload, context)
    }

    private fun dispatchSyncPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_GEO_GET_POSITION -> handleGeoGetPosition(payload, context)
        CMD_GEO_START_WATCH -> handleGeoStartWatch(payload, context)
        CMD_GEO_CLEAR_WATCH -> handleGeoClearWatch(payload, context)
        CMD_SENSOR_START -> handleSensorStart(payload)
        CMD_SENSOR_STOP -> handleSensorStop(payload)
        CMD_SENSOR_READ -> handleSensorRead(payload)
        CMD_READ_ORIENTATION_MOTION -> handleReadOrientationMotion()
        else -> null
    }

    /**
     * Reads current orientation & motion state from [LocationManager] and pushes updates to
     * all attached WebView sessions.
     */
    fun pollHostAndEmit() {
        manager.readDeviceOrientation(absolute = false)?.let { ori ->
            broadcastToAttachedSessions(EVT_DEVICE_ORIENTATION, encodeOrientation(ori))
        }
        manager.readDeviceOrientation(absolute = true)?.let { absOri ->
            broadcastToAttachedSessions(EVT_DEVICE_ORIENTATION, encodeOrientation(absOri))
        }
        manager.readDeviceMotion()?.let { motion ->
            broadcastToAttachedSessions(EVT_DEVICE_MOTION, encodeMotion(motion))
        }
    }

    private fun handleGeoGetPosition(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val reqId = payload?.get("requestId")?.asString().orEmpty()
        val opts = parseWatchOptions(payload)
        var syncResult: BinaryValue? = null
        var completed = false

        manager.getCurrentPosition(
            options = opts,
            onSuccess = { pos ->
                val encoded = BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(true),
                        "pending" to BinaryValue.ofBoolean(false),
                        "requestId" to BinaryValue.ofString(reqId),
                        "position" to encodePosition(pos)
                    )
                )
                if (!completed) {
                    syncResult = encoded
                } else if (reqId.isNotEmpty()) {
                    context.emitWorkerPluginEvent(PLUGIN_ID, EVT_GEO_ASYNC_RESULT, encoded)
                }
            },
            onError = { err ->
                val encoded = BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(false),
                        "pending" to BinaryValue.ofBoolean(false),
                        "requestId" to BinaryValue.ofString(reqId),
                        "error" to encodeError(err)
                    )
                )
                if (!completed) {
                    syncResult = encoded
                } else if (reqId.isNotEmpty()) {
                    context.emitWorkerPluginEvent(PLUGIN_ID, EVT_GEO_ASYNC_RESULT, encoded)
                }
            }
        )
        completed = true
        return syncResult ?: BinaryValue.ofObject(
            linkedMapOf(
                "pending" to BinaryValue.ofBoolean(true),
                "requestId" to BinaryValue.ofString(reqId)
            )
        )
    }

    private fun handleGeoStartWatch(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val workerWatchId = payload?.get("watchId")?.asInt() ?: return BinaryValue.ofObject(
            linkedMapOf("started" to BinaryValue.ofBoolean(false))
        )
        val opts = parseWatchOptions(payload)
        val key = context.webViewId to workerWatchId

        var initialPayload: BinaryValue? = null
        var registering = true

        val hostWatchId = manager.watchPosition(
            options = opts,
            onSuccess = { pos ->
                val msg = BinaryValue.ofObject(
                    linkedMapOf(
                        "watchId" to BinaryValue.ofInt(workerWatchId),
                        "ok" to BinaryValue.ofBoolean(true),
                        "position" to encodePosition(pos)
                    )
                )
                if (registering && initialPayload == null) {
                    initialPayload = msg
                } else {
                    context.emitWorkerPluginEvent(PLUGIN_ID, EVT_GEO_WATCH_UPDATE, msg)
                }
            },
            onError = { err ->
                val msg = BinaryValue.ofObject(
                    linkedMapOf(
                        "watchId" to BinaryValue.ofInt(workerWatchId),
                        "ok" to BinaryValue.ofBoolean(false),
                        "error" to encodeError(err)
                    )
                )
                if (registering && initialPayload == null) {
                    initialPayload = msg
                } else {
                    context.emitWorkerPluginEvent(PLUGIN_ID, EVT_GEO_WATCH_UPDATE, msg)
                }
            }
        )
        registering = false

        val previousHostId = withLock {
            val prev = watchMappingBySessionAndWorkerId[key]
            watchMappingBySessionAndWorkerId[key] = hostWatchId
            prev
        }
        if (previousHostId != null && previousHostId != hostWatchId) {
            manager.clearWatch(previousHostId)
        }

        val result = linkedMapOf<String, BinaryValue>(
            "started" to BinaryValue.ofBoolean(true),
            "watchId" to BinaryValue.ofInt(workerWatchId)
        )
        initialPayload?.let { result["initial"] = it }
        return BinaryValue.ofObject(result)
    }

    private fun handleGeoClearWatch(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue {
        val workerWatchId = payload?.get("watchId")?.asInt() ?: return BinaryValue.ofBoolean(false)
        val hostWatchId = withLock {
            watchMappingBySessionAndWorkerId.remove(context.webViewId to workerWatchId)
        } ?: return BinaryValue.ofBoolean(false)
        return BinaryValue.ofBoolean(manager.clearWatch(hostWatchId))
    }

    private fun parseSensorKind(kindName: String?): SensorKind? =
        kindName?.let { name -> SensorKind.entries.firstOrNull { it.name == name } }

    private suspend fun handleGeoPermissionSuspend(payload: BinaryValue?): BinaryValue {
        val request = payload?.get("request")?.asBoolean(false) == true
        var status = manager.permissionStatus()
        if (request && status == LocationPermissionStatus.PROMPT) {
            status = suspendCancellableCoroutine { cont ->
                val onceLock = KNodePlatformLock()
                var resumed = false
                manager.requestPermission { res ->
                    val shouldResume = onceLock.withLock {
                        if (resumed) false else {
                            resumed = true
                            true
                        }
                    }
                    if (shouldResume && cont.isActive) {
                        cont.resume(res)
                    }
                }
            }
        }
        val str = when (status) {
            LocationPermissionStatus.GRANTED -> "granted"
            LocationPermissionStatus.DENIED -> "denied"
            LocationPermissionStatus.PROMPT -> "prompt"
        }
        return BinaryValue.ofString(str)
    }

    private fun handleSensorStart(payload: BinaryValue?): BinaryValue {
        val kindName = payload?.get("kind")?.asString()
        val kind = parseSensorKind(kindName)
            ?: return encodeSensorError("NotSupportedError", "Unknown sensor kind '$kindName'.")
        val frequency = payload?.get("frequency")?.asDouble() ?: 60.0
        val err = manager.startSensor(kind, frequency)
        if (err != null) {
            return encodeSensorError(mapSensorErrorName(err), err.message)
        }
        val sample = manager.readSensorSample(kind)
        val out = linkedMapOf<String, BinaryValue>(
            "ok" to BinaryValue.ofBoolean(true)
        )
        if (sample != null) {
            out["sample"] = encodeSensorSample(sample)
        }
        return BinaryValue.ofObject(out)
    }

    private fun handleSensorStop(payload: BinaryValue?): BinaryValue {
        val kindName = payload?.get("kind")?.asString()
        val kind = parseSensorKind(kindName)
            ?: return BinaryValue.ofBoolean(false)
        manager.stopSensor(kind)
        return BinaryValue.ofBoolean(true)
    }

    private fun handleSensorRead(payload: BinaryValue?): BinaryValue {
        val kindName = payload?.get("kind")?.asString()
        val kind = parseSensorKind(kindName)
            ?: return encodeSensorError("NotSupportedError", "Unknown sensor kind '$kindName'.")
        val err = manager.sensorError(kind)
        if (err != null) {
            return encodeSensorError(mapSensorErrorName(err), err.message)
        }
        val sample = manager.readSensorSample(kind)
        val out = linkedMapOf<String, BinaryValue>(
            "ok" to BinaryValue.ofBoolean(true)
        )
        if (sample != null) {
            out["sample"] = encodeSensorSample(sample)
        }
        return BinaryValue.ofObject(out)
    }

    private fun handleReadOrientationMotion(): BinaryValue {
        val map = linkedMapOf<String, BinaryValue>()
        manager.readDeviceOrientation(absolute = false)?.let { map["orientation"] = encodeOrientation(it) }
        manager.readDeviceOrientation(absolute = true)?.let { map["absoluteOrientation"] = encodeOrientation(it) }
        manager.readDeviceMotion()?.let { map["motion"] = encodeMotion(it) }
        return BinaryValue.ofObject(map)
    }

    private fun broadcastToAttachedSessions(eventName: String, payload: BinaryValue) {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, eventName, payload)
        }
    }

    private fun parseWatchOptions(payload: BinaryValue?): GeolocationWatchOptions {
        val highAcc = payload?.get("enableHighAccuracy")?.asBoolean(false) == true
        val timeout = payload?.get("timeoutMs")?.asLong() ?: Long.MAX_VALUE
        val maxAge = payload?.get("maximumAgeMs")?.asLong() ?: 0L
        return GeolocationWatchOptions(
            enableHighAccuracy = highAcc,
            timeoutMs = timeout,
            maximumAgeMs = maxAge
        )
    }

    private fun mapSensorErrorName(err: GeolocationError): String = when (err.code) {
        GeolocationErrorCode.PERMISSION_DENIED -> "NotAllowedError"
        GeolocationErrorCode.POSITION_UNAVAILABLE, GeolocationErrorCode.TIMEOUT -> "NotReadableError"
    }

    private fun encodeSensorError(errorName: String, message: String): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "ok" to BinaryValue.ofBoolean(false),
                "errorName" to BinaryValue.ofString(errorName),
                "message" to BinaryValue.ofString(message)
            )
        )

    private fun encodePosition(pos: GeolocationPositionData): BinaryValue {
        val c = pos.coords
        val coordsMap = linkedMapOf<String, BinaryValue>(
            "latitude" to BinaryValue.ofDouble(c.latitude),
            "longitude" to BinaryValue.ofDouble(c.longitude),
            "accuracy" to BinaryValue.ofDouble(c.accuracy)
        )
        c.altitude?.let { coordsMap["altitude"] = BinaryValue.ofDouble(it) }
        c.altitudeAccuracy?.let { coordsMap["altitudeAccuracy"] = BinaryValue.ofDouble(it) }
        c.heading?.let { coordsMap["heading"] = BinaryValue.ofDouble(it) }
        c.speed?.let { coordsMap["speed"] = BinaryValue.ofDouble(it) }
        return BinaryValue.ofObject(
            linkedMapOf(
                "coords" to BinaryValue.ofObject(coordsMap),
                "timestamp" to BinaryValue.ofLong(pos.timestampEpochMs)
            )
        )
    }

    private fun encodeError(err: GeolocationError): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "code" to BinaryValue.ofInt(err.code.code),
                "message" to BinaryValue.ofString(err.message)
            )
        )

    private fun encodeSensorSample(sample: SensorSample): BinaryValue =
        BinaryValue.ofObject(
            linkedMapOf(
                "kind" to BinaryValue.ofString(sample.kind.name),
                "timestamp" to BinaryValue.ofDouble(sample.timestampMs),
                "values" to BinaryValue.ofArray(sample.values.map { BinaryValue.ofDouble(it) })
            )
        )

    private fun encodeOrientation(ori: DeviceOrientationData): BinaryValue {
        val map = linkedMapOf<String, BinaryValue>(
            "absolute" to BinaryValue.ofBoolean(ori.absolute)
        )
        ori.alpha?.let { map["alpha"] = BinaryValue.ofDouble(it) }
        ori.beta?.let { map["beta"] = BinaryValue.ofDouble(it) }
        ori.gamma?.let { map["gamma"] = BinaryValue.ofDouble(it) }
        return BinaryValue.ofObject(map)
    }

    private fun encodeMotion(motion: DeviceMotionData): BinaryValue {
        val map = linkedMapOf<String, BinaryValue>(
            "interval" to BinaryValue.ofDouble(motion.intervalMs)
        )
        motion.accelX?.let { map["accelX"] = BinaryValue.ofDouble(it) }
        motion.accelY?.let { map["accelY"] = BinaryValue.ofDouble(it) }
        motion.accelZ?.let { map["accelZ"] = BinaryValue.ofDouble(it) }
        motion.accelWithGravityX?.let { map["accelWithGravityX"] = BinaryValue.ofDouble(it) }
        motion.accelWithGravityY?.let { map["accelWithGravityY"] = BinaryValue.ofDouble(it) }
        motion.accelWithGravityZ?.let { map["accelWithGravityZ"] = BinaryValue.ofDouble(it) }
        motion.rotAlpha?.let { map["rotAlpha"] = BinaryValue.ofDouble(it) }
        motion.rotBeta?.let { map["rotBeta"] = BinaryValue.ofDouble(it) }
        motion.rotGamma?.let { map["rotGamma"] = BinaryValue.ofDouble(it) }
        return BinaryValue.ofObject(map)
    }

    companion object {
        const val PLUGIN_ID: String = "genericui.location"
        const val CMD_GEO_GET_POSITION: String = "geo.getCurrentPosition"
        const val CMD_GEO_START_WATCH: String = "geo.startWatch"
        const val CMD_GEO_CLEAR_WATCH: String = "geo.clearWatch"
        const val CMD_GEO_PERMISSION: String = "geo.permission"
        const val CMD_SENSOR_START: String = "sensor.start"
        const val CMD_SENSOR_STOP: String = "sensor.stop"
        const val CMD_SENSOR_READ: String = "sensor.read"
        const val CMD_READ_ORIENTATION_MOTION: String = "orientation.read"

        const val EVT_GEO_ASYNC_RESULT: String = "geo.asyncResult"
        const val EVT_GEO_WATCH_UPDATE: String = "geo.watchUpdate"
        const val EVT_DEVICE_ORIENTATION: String = "deviceorientation"
        const val EVT_DEVICE_MOTION: String = "devicemotion"
        const val EVT_SENSOR_READING: String = "sensor.reading"
        const val EVT_SENSOR_ERROR: String = "sensor.error"
    }
}
