package com.nexustools.genericui.ext.webview.location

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

private class StubOfflineLocationProvider : LocationProvider {
    override val backendId: String = "test-offline"
    override fun queryPermissionStatus(): LocationPermissionStatus = LocationPermissionStatus.GRANTED
    override fun requestPermission(onComplete: (LocationPermissionStatus) -> Unit) = onComplete(LocationPermissionStatus.GRANTED)
    override fun queryCurrentPosition(
        options: GeolocationWatchOptions,
        onSuccess: (GeolocationPositionData) -> Unit,
        onError: (GeolocationError) -> Unit
    ) {
        onError(GeolocationError(GeolocationErrorCode.POSITION_UNAVAILABLE, "Offline test provider"))
    }
    override fun startWatch(
        watchId: Int,
        options: GeolocationWatchOptions,
        onSuccess: (GeolocationPositionData) -> Unit,
        onError: (GeolocationError) -> Unit
    ) {}
    override fun stopWatch(watchId: Int) {}
    override fun isSensorSupported(kind: SensorKind): Boolean = false
    override fun readSensor(kind: SensorKind): SensorSample? = null
    override fun readDeviceOrientation(absolute: Boolean): DeviceOrientationData? = null
    override fun readDeviceMotion(): DeviceMotionData? = null
}

private fun createLocationTestRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities(),
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = capabilities,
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
val locationWebViewCompanionSuite: JestSuiteNode = jestSuite("LocationWebViewCompanionTest") {

    beforeEach {
        LocationManager.shared.clearSyntheticOverrides()
        WebViewFeaturePluginRegistry.unregister(LocationWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(LocationWebViewFeaturePlugin.PLUGIN_ID)
        LocationManager.shared.clearSyntheticOverrides()
    }

    it("gates geolocation, device orientation/motion, and Generic Sensor APIs when capabilities.location is false", timeoutMs = 15_000L) {
        LocationWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(LocationWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createLocationTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_LOCATION to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                listOf(
                    "typeof navigator.geolocation",
                    "typeof Geolocation",
                    "typeof GeolocationPosition",
                    "typeof GeolocationCoordinates",
                    "typeof GeolocationPositionError",
                    "typeof DeviceOrientationEvent",
                    "typeof DeviceMotionEvent",
                    "typeof Sensor",
                    "typeof SensorErrorEvent",
                    "typeof Accelerometer",
                    "typeof LinearAccelerationSensor",
                    "typeof GravitySensor",
                    "typeof Gyroscope",
                    "typeof Magnetometer",
                    "typeof OrientationSensor",
                    "typeof AbsoluteOrientationSensor",
                    "typeof RelativeOrientationSensor",
                    "typeof AmbientLightSensor"
                ).joinToString(" + '|' + ")
            ).second
            expect(res).toEqual(List(18) { "undefined" }.joinToString("|"))
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges navigator.geolocation getCurrentPosition, watchPosition, clearWatch, and GeolocationPositionError", timeoutMs = 15_000L) {
        val manager = LocationManager(StubOfflineLocationProvider())
        val plugin = LocationWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-loc-geo",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createLocationTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_LOCATION to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            manager.setSyntheticPosition(
                GeolocationPositionData(
                    coords = GeolocationCoords(
                        latitude = 37.4220,
                        longitude = -122.0841,
                        altitude = 12.0,
                        accuracy = 3.5,
                        altitudeAccuracy = 1.5,
                        heading = 45.0,
                        speed = 2.5
                    ),
                    timestampEpochMs = 1700000100000L
                )
            )

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__geoFixes = [];
                  window.__geoErrors = [];
                  navigator.geolocation.getCurrentPosition(
                    function(pos) {
                      window.__geoSingle = [
                        pos instanceof GeolocationPosition,
                        pos.coords instanceof GeolocationCoordinates,
                        pos.coords.latitude,
                        pos.coords.longitude,
                        pos.coords.altitude,
                        pos.coords.accuracy,
                        pos.coords.heading,
                        pos.coords.speed,
                        pos.timestamp
                      ].join('|');
                    },
                    function(err) {
                      window.__geoErrors.push(err.code + ':' + err.message);
                    }
                  );
                  window.__watchId = navigator.geolocation.watchPosition(
                    function(pos) {
                      window.__geoFixes.push(pos.coords.latitude + ',' + pos.coords.longitude);
                    },
                    function(err) {
                      window.__geoErrors.push((err instanceof GeolocationPositionError) + ':' + err.code);
                    },
                    { enableHighAccuracy: true }
                  );
                </script></body></html>
                """.trimIndent(),
                "https://location.test/"
            )
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__geoSingle").second).toEqual(
                "true|true|37.422|-122.0841|12|3.5|45|2.5|1700000100000"
            )
            expect(runtime.evaluateJavaScript("window.__geoFixes.join(';')").second).toEqual(
                "37.422,-122.0841"
            )

            // Push a new position -> active watch receives update
            manager.setSyntheticPosition(
                GeolocationPositionData(
                    coords = GeolocationCoords(latitude = 37.7749, longitude = -122.4194, accuracy = 5.0),
                    timestampEpochMs = 1700000200000L
                )
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__geoFixes.join(';')").second).toEqual(
                "37.422,-122.0841;37.7749,-122.4194"
            )

            // clearWatch stops future updates
            runtime.evaluateJavaScript("navigator.geolocation.clearWatch(window.__watchId);")
            manager.setSyntheticPosition(
                GeolocationPositionData(
                    coords = GeolocationCoords(latitude = 51.5074, longitude = -0.1278),
                    timestampEpochMs = 1700000300000L
                )
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__geoFixes.join(';')").second).toEqual(
                "37.422,-122.0841;37.7749,-122.4194"
            )

            // Permission denied invokes errorCallback with GeolocationPositionError.PERMISSION_DENIED (1)
            manager.setSyntheticPermission(LocationPermissionStatus.DENIED)
            runtime.evaluateJavaScript(
                """
                window.__deniedRes = '';
                navigator.geolocation.getCurrentPosition(
                  function() {},
                  function(err) {
                    window.__deniedRes = (err instanceof GeolocationPositionError) + '|' + err.code + '|' + GeolocationPositionError.PERMISSION_DENIED;
                  }
                );
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__deniedRes").second).toEqual("true|1|1")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("bridges DeviceOrientationEvent, DeviceMotionEvent, and all 8 W3C Generic Sensors including errors and navigation reset", timeoutMs = 15_000L) {
        val manager = LocationManager(StubOfflineLocationProvider())
        val plugin = LocationWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-loc-sensors",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createLocationTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_LOCATION to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            // Configure 7 synthetic sensors; leave AMBIENT_LIGHT unavailable to test SensorErrorEvent
            manager.setSyntheticSensorSample(SensorKind.ACCELEROMETER, SensorSample(SensorKind.ACCELEROMETER, 100.0, doubleArrayOf(1.0, 2.0, 9.8)))
            manager.setSyntheticSensorSample(SensorKind.LINEAR_ACCELERATION, SensorSample(SensorKind.LINEAR_ACCELERATION, 101.0, doubleArrayOf(0.5, -0.5, 0.25)))
            manager.setSyntheticSensorSample(SensorKind.GRAVITY, SensorSample(SensorKind.GRAVITY, 102.0, doubleArrayOf(0.0, 0.0, 9.81)))
            manager.setSyntheticSensorSample(SensorKind.GYROSCOPE, SensorSample(SensorKind.GYROSCOPE, 103.0, doubleArrayOf(0.1, 0.2, 0.3)))
            manager.setSyntheticSensorSample(SensorKind.MAGNETOMETER, SensorSample(SensorKind.MAGNETOMETER, 104.0, doubleArrayOf(20.0, -10.0, 40.0)))
            manager.setSyntheticSensorSample(SensorKind.ABSOLUTE_ORIENTATION, SensorSample(SensorKind.ABSOLUTE_ORIENTATION, 105.0, doubleArrayOf(0.0, 0.0, 0.0, 1.0)))
            manager.setSyntheticSensorSample(SensorKind.RELATIVE_ORIENTATION, SensorSample(SensorKind.RELATIVE_ORIENTATION, 106.0, doubleArrayOf(0.0, 0.0, 0.70710678, 0.70710678)))

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__oriEvents = [];
                  window.__motEvents = [];
                  window.__sensorReadings = {};
                  window.__sensorErrors = [];

                  window.ondeviceorientation = function(e) {
                    window.__oriEvents.push((e instanceof DeviceOrientationEvent) + ':' + e.alpha + ',' + e.beta + ',' + e.gamma + ',' + e.absolute);
                  };
                  window.addEventListener('deviceorientationabsolute', function(e) {
                    window.__oriEvents.push('abs:' + e.alpha + ',' + e.absolute);
                  });
                  window.ondevicemotion = function(e) {
                    window.__motEvents.push((e instanceof DeviceMotionEvent) + ':' + e.acceleration.x + ',' + e.accelerationIncludingGravity.z + ',' + e.rotationRate.alpha + ',' + e.interval);
                  };

                  var accel = new Accelerometer({ frequency: 60 });
                  var lin = new LinearAccelerationSensor();
                  var grav = new GravitySensor();
                  var gyro = new Gyroscope();
                  var mag = new Magnetometer();
                  var absOri = new AbsoluteOrientationSensor();
                  var relOri = new RelativeOrientationSensor();
                  var als = new AmbientLightSensor();

                  window.__hierarchyOk = [
                    accel instanceof EventTarget,
                    accel instanceof Sensor,
                    lin instanceof Accelerometer,
                    grav instanceof Accelerometer,
                    absOri instanceof OrientationSensor,
                    relOri instanceof OrientationSensor
                  ].join('|');

                  accel.onreading = function() { window.__sensorReadings.accel = accel.x + ',' + accel.y + ',' + accel.z + '|' + accel.activated + '|' + accel.hasReading; };
                  lin.onreading = function() { window.__sensorReadings.lin = lin.x + ',' + lin.y + ',' + lin.z; };
                  grav.onreading = function() { window.__sensorReadings.grav = grav.z; };
                  gyro.onreading = function() { window.__sensorReadings.gyro = gyro.x + ',' + gyro.y + ',' + gyro.z; };
                  mag.onreading = function() { window.__sensorReadings.mag = mag.x + ',' + mag.y + ',' + mag.z; };
                  absOri.onreading = function() {
                    var mat = new Float32Array(16);
                    absOri.populateMatrix(mat);
                    window.__sensorReadings.absOri = absOri.quaternion.join(',') + '|' + mat[0] + ',' + mat[5] + ',' + mat[10] + ',' + mat[15];
                  };
                  relOri.onreading = function() {
                    var mat = new Float32Array(16);
                    relOri.populateMatrix(mat);
                    window.__sensorReadings.relOri = relOri.quaternion.length + '|' + Math.round(mat[0] * 100);
                  };
                  als.onerror = function(e) {
                    window.__sensorErrors.push((e instanceof SensorErrorEvent) + ':' + e.error.name + ':' + als.activated);
                  };

                  accel.start(); lin.start(); grav.start(); gyro.start(); mag.start(); absOri.start(); relOri.start(); als.start();
                  window.__accelRef = accel;
                </script></body></html>
                """.trimIndent(),
                "https://sensors.test/"
            )
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__hierarchyOk").second).toEqual("true|true|true|true|true|true")
            expect(runtime.evaluateJavaScript("window.__sensorReadings.accel").second).toEqual("1,2,9.8|true|true")
            expect(runtime.evaluateJavaScript("window.__sensorReadings.lin").second).toEqual("0.5,-0.5,0.25")
            expect(runtime.evaluateJavaScript("window.__sensorReadings.grav").second).toEqual("9.81")
            expect(runtime.evaluateJavaScript("window.__sensorReadings.gyro").second).toEqual("0.1,0.2,0.3")
            expect(runtime.evaluateJavaScript("window.__sensorReadings.mag").second).toEqual("20,-10,40")
            expect(runtime.evaluateJavaScript("window.__sensorReadings.absOri").second).toEqual("0,0,0,1|1,1,1,1")
            expect(runtime.evaluateJavaScript("window.__sensorReadings.relOri").second).toEqual("4|0")
            expect(runtime.evaluateJavaScript("window.__sensorErrors.join(',')").second).toEqual("true:NotReadableError:false")

            // stop() resets activated and hasReading
            expect(runtime.evaluateJavaScript("window.__accelRef.stop(); window.__accelRef.activated + '|' + window.__accelRef.hasReading").second).toEqual("false|false")

            // Push DeviceOrientation & DeviceMotion events
            manager.setSyntheticDeviceOrientation(DeviceOrientationData(alpha = 120.0, beta = 30.0, gamma = -15.0, absolute = false), absolute = false)
            manager.setSyntheticDeviceOrientation(DeviceOrientationData(alpha = 240.0, beta = 10.0, gamma = 5.0, absolute = true), absolute = true)
            manager.setSyntheticDeviceMotion(
                DeviceMotionData(
                    accelX = 0.4, accelY = 0.2, accelZ = -0.1,
                    accelWithGravityX = 0.4, accelWithGravityY = 0.2, accelWithGravityZ = 9.7,
                    rotAlpha = 10.0, rotBeta = 20.0, rotGamma = 30.0, intervalMs = 16.0
                )
            )
            runtime.stepPeriodicTick(5f)

            expect(runtime.evaluateJavaScript("window.__oriEvents.join(';')").second).toEqual(
                "true:120,30,-15,false;abs:240,true"
            )
            expect(runtime.evaluateJavaScript("window.__motEvents.join(';')").second).toEqual(
                "true:0.4,9.7,10,16"
            )

            // Verify second loadHtml() navigation resets previous sensors cleanly without permanently disposing bridge
            manager.setSyntheticSensorSample(SensorKind.AMBIENT_LIGHT, SensorSample(SensorKind.AMBIENT_LIGHT, 200.0, doubleArrayOf(550.0)))
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__als2 = '';
                  var s2 = new AmbientLightSensor();
                  s2.addEventListener('reading', function() {
                    window.__als2 = s2.illuminance + '|' + s2.hasReading;
                  });
                  s2.start();
                </script></body></html>
                """.trimIndent(),
                "https://sensors.test/page2"
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__als2").second).toEqual("550|true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
