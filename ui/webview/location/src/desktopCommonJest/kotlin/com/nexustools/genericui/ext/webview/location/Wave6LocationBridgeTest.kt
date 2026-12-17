package com.nexustools.genericui.ext.webview.location

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.location.DeviceMotionData
import com.nexustools.knode.location.DeviceOrientationData
import com.nexustools.knode.location.GeolocationCoords
import com.nexustools.knode.location.GeolocationError
import com.nexustools.knode.location.GeolocationErrorCode
import com.nexustools.knode.location.GeolocationPositionData
import com.nexustools.knode.location.GeolocationWatchOptions
import com.nexustools.knode.location.LocationManager
import com.nexustools.knode.location.LocationPermissionStatus
import com.nexustools.knode.location.LocationProvider
import com.nexustools.knode.location.SensorKind
import com.nexustools.knode.location.SensorSample
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

private class Wave6AsyncLocationProvider : LocationProvider {
    override val backendId: String = "wave6-location"

    var permission: LocationPermissionStatus = LocationPermissionStatus.PROMPT
    var requestedPermissionResult: LocationPermissionStatus = LocationPermissionStatus.GRANTED
    var asyncMode: Boolean = false
    var pendingGetSuccess: ((GeolocationPositionData) -> Unit)? = null
    var pendingGetError: ((GeolocationError) -> Unit)? = null
    val activeWatches = linkedMapOf<Int, Pair<(GeolocationPositionData) -> Unit, (GeolocationError) -> Unit>>()
    val stoppedWatches = ArrayList<Int>()

    var supportedSensors = mutableSetOf(SensorKind.ACCELEROMETER, SensorKind.ABSOLUTE_ORIENTATION)
    val sensorSamples = linkedMapOf<SensorKind, SensorSample>()
    var failSensorRead = false
    var orientationData: DeviceOrientationData? = DeviceOrientationData(alpha = 90.0, beta = 15.0, gamma = -5.0, absolute = false)
    var absOrientationData: DeviceOrientationData? = DeviceOrientationData(alpha = 180.0, beta = 0.0, gamma = 0.0, absolute = true)
    var motionData: DeviceMotionData? = DeviceMotionData(
        accelX = 1.1,
        accelY = 0.0,
        accelZ = 0.0,
        accelWithGravityX = 1.1,
        accelWithGravityY = 0.0,
        accelWithGravityZ = 9.8,
        rotAlpha = 2.0,
        rotBeta = 0.0,
        rotGamma = 0.0,
        intervalMs = 16.0
    )

    override fun queryPermissionStatus(): LocationPermissionStatus = permission

    override fun requestPermission(onComplete: (LocationPermissionStatus) -> Unit) {
        permission = requestedPermissionResult
        onComplete(permission)
    }

    override fun queryCurrentPosition(
        options: GeolocationWatchOptions,
        onSuccess: (GeolocationPositionData) -> Unit,
        onError: (GeolocationError) -> Unit
    ) {
        if (asyncMode) {
            pendingGetSuccess = onSuccess
            pendingGetError = onError
        } else {
            onSuccess(
                GeolocationPositionData(
                    coords = GeolocationCoords(latitude = 10.0, longitude = 20.0, accuracy = 4.0),
                    timestampEpochMs = 1700000000000L
                )
            )
        }
    }

    override fun startWatch(
        watchId: Int,
        options: GeolocationWatchOptions,
        onSuccess: (GeolocationPositionData) -> Unit,
        onError: (GeolocationError) -> Unit
    ) {
        activeWatches[watchId] = onSuccess to onError
        if (!asyncMode) {
            onSuccess(
                GeolocationPositionData(
                    coords = GeolocationCoords(latitude = 11.0, longitude = 21.0, accuracy = 5.0),
                    timestampEpochMs = 1700000000001L
                )
            )
        }
    }

    override fun stopWatch(watchId: Int) {
        activeWatches.remove(watchId)
        stoppedWatches.add(watchId)
    }

    override fun isSensorSupported(kind: SensorKind): Boolean = kind in supportedSensors

    override fun isSensorPermitted(kind: SensorKind): Boolean = permission != LocationPermissionStatus.DENIED

    override fun readSensor(kind: SensorKind): SensorSample? {
        if (failSensorRead) return null
        return sensorSamples[kind]
    }

    override fun readDeviceOrientation(absolute: Boolean): DeviceOrientationData? =
        if (absolute) absOrientationData else orientationData

    override fun readDeviceMotion(): DeviceMotionData? = motionData
}

private fun createWave6LocationRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_LOCATION to true),
        userAgentOverride = null,
        onConsoleMessage = { _, _, _, _ -> },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false),
        onHostPluginRequest = onHostPluginRequest
    )
}

@JestSuite
val wave6LocationBridgeSuite: JestSuiteNode = jestSuite("Wave6LocationBridgeTest") {

    beforeEach {
        LocationManager.shared.clearSyntheticOverrides()
        WebViewFeaturePluginRegistry.unregister(LocationWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(LocationWebViewFeaturePlugin.PLUGIN_ID)
        LocationManager.shared.clearSyntheticOverrides()
    }

    it("covers plugin async geolocation, watch cleanup on detach, permission, orientation polling, and sensor error mapping", timeoutMs = 15_000L) {
        val provider = Wave6AsyncLocationProvider()
        provider.asyncMode = true
        val manager = LocationManager(provider)
        val plugin = LocationWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val emittedEvents = ArrayList<Pair<String, BinaryValue?>>()
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-loc-host-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, eventName, payload ->
                emittedEvents.add(eventName to payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)
        try {
            // Unknown command
            expect(plugin.handleHostPluginRequest("loc.unknown", null, hostCtx)).toBeNull()

            // Async getCurrentPosition -> pending: true, then callback emits EVT_GEO_ASYNC_RESULT
            val pendingRes = plugin.handleHostPluginRequest(
                LocationWebViewFeaturePlugin.CMD_GEO_GET_POSITION,
                BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString("r-1"))),
                hostCtx
            )!!
            expect(pendingRes["pending"]?.asBoolean(false)).toBe(true)
            provider.pendingGetSuccess?.invoke(
                GeolocationPositionData(
                    coords = GeolocationCoords(latitude = 1.5, longitude = 2.5, accuracy = 3.0),
                    timestampEpochMs = 100L
                )
            )
            expect(emittedEvents.any { it.first == LocationWebViewFeaturePlugin.EVT_GEO_ASYNC_RESULT && it.second?.get("ok")?.asBoolean(false) == true }).toBe(true)

            val pendingErrRes = plugin.handleHostPluginRequest(
                LocationWebViewFeaturePlugin.CMD_GEO_GET_POSITION,
                BinaryValue.ofObject(linkedMapOf("requestId" to BinaryValue.ofString("r-2"))),
                hostCtx
            )!!
            expect(pendingErrRes["pending"]?.asBoolean(false)).toBe(true)
            provider.pendingGetError?.invoke(GeolocationError(GeolocationErrorCode.TIMEOUT, "Timed out"))
            expect(emittedEvents.any { it.first == LocationWebViewFeaturePlugin.EVT_GEO_ASYNC_RESULT && it.second?.get("ok")?.asBoolean(true) == false }).toBe(true)

            // Async watch start + async error + duplicate watchId replacement + clearWatch invalid + detach cleanup
            val missingWatch = plugin.handleHostPluginRequest(LocationWebViewFeaturePlugin.CMD_GEO_START_WATCH, null, hostCtx)!!
            expect(missingWatch["started"]?.asBoolean(true)).toBe(false)

            plugin.handleHostPluginRequest(
                LocationWebViewFeaturePlugin.CMD_GEO_START_WATCH,
                BinaryValue.ofObject(linkedMapOf("watchId" to BinaryValue.ofInt(7))),
                hostCtx
            )
            val firstWatchId = provider.activeWatches.keys.first()
            provider.activeWatches[firstWatchId]?.second?.invoke(GeolocationError(GeolocationErrorCode.POSITION_UNAVAILABLE, "Lost fix"))
            expect(emittedEvents.any { it.first == LocationWebViewFeaturePlugin.EVT_GEO_WATCH_UPDATE && it.second?.get("ok")?.asBoolean(true) == false }).toBe(true)

            // Replace same workerWatchId -> clears previous host watchId
            plugin.handleHostPluginRequest(
                LocationWebViewFeaturePlugin.CMD_GEO_START_WATCH,
                BinaryValue.ofObject(linkedMapOf("watchId" to BinaryValue.ofInt(7))),
                hostCtx
            )
            expect(firstWatchId in provider.stoppedWatches).toBe(true)

            // Invalid clearWatch
            expect(plugin.handleHostPluginRequest(LocationWebViewFeaturePlugin.CMD_GEO_CLEAR_WATCH, null, hostCtx)?.asBoolean(true)).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    LocationWebViewFeaturePlugin.CMD_GEO_CLEAR_WATCH,
                    BinaryValue.ofObject(linkedMapOf("watchId" to BinaryValue.ofInt(999))),
                    hostCtx
                )?.asBoolean(true)
            ).toBe(false)

            // Permission PROMPT -> request -> GRANTED, then DENIED
            expect(
                plugin.handleHostPluginRequest(
                    LocationWebViewFeaturePlugin.CMD_GEO_PERMISSION,
                    BinaryValue.ofObject(linkedMapOf("request" to BinaryValue.ofBoolean(false))),
                    hostCtx
                )?.asString()
            ).toEqual("prompt")
            expect(
                plugin.handleHostPluginRequest(
                    LocationWebViewFeaturePlugin.CMD_GEO_PERMISSION,
                    BinaryValue.ofObject(linkedMapOf("request" to BinaryValue.ofBoolean(true))),
                    hostCtx
                )?.asString()
            ).toEqual("granted")
            provider.permission = LocationPermissionStatus.DENIED
            expect(
                plugin.handleHostPluginRequest(
                    LocationWebViewFeaturePlugin.CMD_GEO_PERMISSION,
                    BinaryValue.ofObject(linkedMapOf("request" to BinaryValue.ofBoolean(false))),
                    hostCtx
                )?.asString()
            ).toEqual("denied")

            // Orientation/motion polling & read
            val oriMotion = plugin.handleHostPluginRequest(LocationWebViewFeaturePlugin.CMD_READ_ORIENTATION_MOTION, null, hostCtx)!!
            expect(oriMotion["orientation"]?.get("alpha")?.asDouble()).toEqual(90.0)
            expect(oriMotion["absoluteOrientation"]?.get("absolute")?.asBoolean(false)).toBe(true)
            expect(oriMotion["motion"]?.get("accelX")?.asDouble()).toEqual(1.1)

            emittedEvents.clear()
            plugin.pollHostAndEmit()
            expect(emittedEvents.count { it.first == LocationWebViewFeaturePlugin.EVT_DEVICE_ORIENTATION }).toBe(2)
            expect(emittedEvents.count { it.first == LocationWebViewFeaturePlugin.EVT_DEVICE_MOTION }).toBe(1)

            // Sensor unknown kinds + PERMISSION_DENIED error mapping
            expect(
                plugin.handleHostPluginRequest(
                    LocationWebViewFeaturePlugin.CMD_SENSOR_START,
                    BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString("NO_SUCH"))),
                    hostCtx
                )?.get("errorName")?.asString()
            ).toEqual("NotSupportedError")
            expect(
                plugin.handleHostPluginRequest(
                    LocationWebViewFeaturePlugin.CMD_SENSOR_STOP,
                    BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString("NO_SUCH"))),
                    hostCtx
                )?.asBoolean(true)
            ).toBe(false)
            expect(
                plugin.handleHostPluginRequest(
                    LocationWebViewFeaturePlugin.CMD_SENSOR_READ,
                    BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString("NO_SUCH"))),
                    hostCtx
                )?.get("errorName")?.asString()
            ).toEqual("NotSupportedError")

            provider.permission = LocationPermissionStatus.DENIED
            val deniedSensor = plugin.handleHostPluginRequest(
                LocationWebViewFeaturePlugin.CMD_SENSOR_START,
                BinaryValue.ofObject(linkedMapOf("kind" to BinaryValue.ofString("ACCELEROMETER"))),
                hostCtx
            )!!
            expect(deniedSensor["ok"]?.asBoolean(true)).toBe(false)
            expect(deniedSensor["errorName"]?.asString()).toEqual("NotAllowedError")

            // Detaching clears remaining active watches
            plugin.onHostSessionDetached(hostCtx)
            expect(provider.activeWatches.isEmpty()).toBe(true)
        } finally {
            plugin.onHostSessionDetached(hostCtx)
        }
    }

    it("exercises JS geolocation error/timeout/toJSON, Sensor constructors/DOMMatrix/poll errors, and DeviceOrientation/Motion events", timeoutMs = 15_000L) {
        val provider = Wave6AsyncLocationProvider()
        provider.permission = LocationPermissionStatus.GRANTED
        provider.sensorSamples[SensorKind.ACCELEROMETER] = SensorSample(SensorKind.ACCELEROMETER, 10.0, doubleArrayOf(1.0, 2.0, 3.0))
        provider.sensorSamples[SensorKind.ABSOLUTE_ORIENTATION] = SensorSample(SensorKind.ABSOLUTE_ORIENTATION, 11.0, doubleArrayOf(0.0, 0.0, 0.0, 1.0))

        val manager = LocationManager(provider)
        val plugin = LocationWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-loc-js-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createWave6LocationRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__l6 = {};
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  window.__l6.illegal = [
                    syncErr(function() { Geolocation(); }),
                    syncErr(function() { new Geolocation(); }),
                    syncErr(function() { new GeolocationPosition(); }),
                    syncErr(function() { new GeolocationCoordinates(); }),
                    syncErr(function() { new GeolocationPositionError(); }),
                    syncErr(function() { navigator.geolocation.getCurrentPosition('nope'); }),
                    syncErr(function() { navigator.geolocation.getCurrentPosition(function(){}, 'nope'); }),
                    syncErr(function() { navigator.geolocation.watchPosition('nope'); }),
                    syncErr(function() { navigator.geolocation.watchPosition(function(){}, 'nope'); }),
                    syncErr(function() { Sensor(); }),
                    syncErr(function() { new Sensor(); }),
                    syncErr(function() { new OrientationSensor(); }),
                    syncErr(function() { new Accelerometer({ frequency: -5 }); }),
                    syncErr(function() { new Accelerometer({ frequency: NaN }); }),
                    syncErr(function() { Accelerometer(); }),
                    syncErr(function() { DeviceOrientationEvent('deviceorientation'); }),
                    syncErr(function() { new DeviceOrientationEvent(); }),
                    syncErr(function() { DeviceMotionEvent('devicemotion'); }),
                    syncErr(function() { new DeviceMotionEvent(); }),
                    syncErr(function() { SensorErrorEvent('error', { error: new Error('x') }); }),
                    syncErr(function() { new SensorErrorEvent('error'); }),
                    syncErr(function() { new SensorErrorEvent('error', {}); }),
                    syncErr(function() { Sensor.prototype.start.call({}); }),
                    syncErr(function() { Sensor.prototype.stop.call({}); }),
                    syncErr(function() { OrientationSensor.prototype.populateMatrix.call({}, new Float32Array(16)); })
                  ].join('|');

                  var doe = new DeviceOrientationEvent('deviceorientation', {
                    alpha: 12, beta: 34, gamma: NaN, absolute: true, bubbles: true, cancelable: true, composed: true
                  });
                  doe.preventDefault(); doe.stopPropagation(); doe.stopImmediatePropagation();
                  var dme = new DeviceMotionEvent('devicemotion', {
                    acceleration: { x: 1 }, interval: 16
                  });
                  var see = new SensorErrorEvent('error', { error: new DOMException('bad', 'NotReadableError') });
                  window.__l6.evtsOk = (doe.alpha === 12) && (doe.gamma === null) && (doe.defaultPrevented === true) &&
                    (dme.interval === 16) && (see.error.name === 'NotReadableError');

                  DeviceOrientationEvent.requestPermission().then(function(p1) {
                    window.__l6.oriPerm = p1;
                    return DeviceMotionEvent.requestPermission();
                  }).then(function(p2) {
                    window.__l6.motPerm = p2;
                  });

                  navigator.geolocation.getCurrentPosition(
                    function(pos) {
                      var pj = pos.toJSON();
                      var cj = pos.coords.toJSON();
                      window.__l6.posJsonOk = (pj.coords.latitude === 10) && (cj.longitude === 20) && (cj.altitude === null);
                    },
                    function() {},
                    { enableHighAccuracy: false, maximumAge: Infinity }
                  );

                  var absOri = new AbsoluteOrientationSensor();
                  window.__l6.noReadErr = syncErr(function() { absOri.populateMatrix(new Float32Array(16)); });
                  absOri.onreading = function() {
                    window.__l6.smallBufErr = syncErr(function() { absOri.populateMatrix(new Float32Array(4)); });
                    window.__l6.badTargetErr = syncErr(function() { absOri.populateMatrix({}); });
                    var domMat = { m11: 0 };
                    absOri.populateMatrix(domMat);
                    window.__l6.domMatOk = (domMat.m11 === 1 && domMat.m22 === 1 && domMat.m44 === 1);
                  };
                  absOri.start();

                  var acc = new Accelerometer({ frequency: 30 });
                  window.__l6.accErrors = [];
                  acc.onerror = function(e) { window.__l6.accErrors.push(e.error.name); };
                  acc.start();
                  window.__l6.accRef = acc;
                </script></body></html>
                """.trimIndent(),
                "https://location-wave6.test/"
            )
            // While sensors are active, hasPendingAsyncWork is true and schedules polling timer
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)

            repeat(4) { runtime.stepPeriodicTick(20f) }

            expect(runtime.evaluateJavaScript("window.__l6.illegal").second).toEqual(List(25) { "TypeError" }.joinToString("|"))
            expect(runtime.evaluateJavaScript("String(window.__l6.evtsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__l6.oriPerm + '|' + window.__l6.motPerm").second).toEqual("granted|granted")
            expect(runtime.evaluateJavaScript("String(window.__l6.posJsonOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__l6.noReadErr").second).toEqual("NotReadableError")
            expect(runtime.evaluateJavaScript("window.__l6.smallBufErr + '|' + window.__l6.badTargetErr").second).toEqual("TypeError|TypeError")
            expect(runtime.evaluateJavaScript("String(window.__l6.domMatOk)").second).toEqual("true")

            // Update sample -> periodic poll delivers new reading; then deny permission -> poll stops sensor and emits error
            provider.sensorSamples[SensorKind.ACCELEROMETER] = SensorSample(SensorKind.ACCELEROMETER, 25.0, doubleArrayOf(9.0, 8.0, 7.0))
            runBlocking { delay(25L) }
            runtime.stepPeriodicTick(20f)
            expect(runtime.evaluateJavaScript("window.__l6.accRef.x + ',' + window.__l6.accRef.y").second).toEqual("9,8")

            provider.permission = LocationPermissionStatus.DENIED
            runBlocking { delay(25L) }
            runtime.stepPeriodicTick(20f)
            expect(runtime.evaluateJavaScript("window.__l6.accErrors.join(',')").second).toEqual("NotAllowedError")

            // Async timeout test on getCurrentPosition
            provider.asyncMode = true
            runtime.evaluateJavaScript(
                """
                window.__l6.timeoutCode = -1;
                navigator.geolocation.getCurrentPosition(
                  function() {},
                  function(err) { window.__l6.timeoutCode = err.code; },
                  { timeout: 10, maximumAge: 500 }
                );
                """.trimIndent()
            )
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)
            runBlocking { delay(20L) }
            runtime.stepPeriodicTick(10f)
            expect(runtime.evaluateJavaScript("String(window.__l6.timeoutCode)").second).toEqual("3")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("handles host request exceptions gracefully in geolocation and sensors", timeoutMs = 15_000L) {
        LocationWebViewExtension.register()
        val runtime = createWave6LocationRuntime { _, _, _ ->
            throw IllegalStateException("Host IPC down")
        }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__l6Err = {};
                  navigator.geolocation.getCurrentPosition(
                    function() {},
                    function(e) { window.__l6Err.geoGet = e.code + ':' + e.message; }
                  );
                  navigator.geolocation.watchPosition(
                    function() {},
                    function(e) { window.__l6Err.geoWatch = e.code; }
                  );
                  var s = new Accelerometer();
                  s.onerror = function(e) { window.__l6Err.sensor = e.error.name; };
                  s.start();
                  DeviceOrientationEvent.requestPermission().then(function(p) {
                    window.__l6Err.permFallback = 'resolved:' + p;
                  }, function(err) {
                    window.__l6Err.permFallback = 'rejected:' + (err && err.name ? err.name : String(err));
                  });
                </script></body></html>
                """.trimIndent(),
                "https://loc-err.test/"
            )
            repeat(3) { runtime.stepPeriodicTick(10f) }
            expect(runtime.evaluateJavaScript("window.__l6Err.geoGet").second).toEqual("2:Host IPC down")
            expect(runtime.evaluateJavaScript("window.__l6Err.sensor").second).toEqual("NotReadableError")
            expect(runtime.evaluateJavaScript("window.__l6Err.permFallback").second).toEqual("rejected:NotAllowedError")

            // Non-granted responses (e.g. "prompt" or null) must fail closed to "denied"
            val promptRuntime = createWave6LocationRuntime { _, cmd, _ ->
                if (cmd == LocationWebViewFeaturePlugin.CMD_GEO_PERMISSION) BinaryValue.ofString("prompt") else null
            }
            try {
                promptRuntime.loadHtml(
                    """
                    <!DOCTYPE html>
                    <html><body><script>
                      window.__l6PermDenied = '';
                      DeviceOrientationEvent.requestPermission().then(function(p) {
                        window.__l6PermDenied = p;
                      });
                    </script></body></html>
                    """.trimIndent(),
                    "https://loc-prompt.test/"
                )
                promptRuntime.stepPeriodicTick(5f)
                expect(promptRuntime.evaluateJavaScript("window.__l6PermDenied").second).toEqual("denied")
            } finally {
                promptRuntime.dispose()
            }
        } finally {
            runtime.dispose()
        }
    }
}
