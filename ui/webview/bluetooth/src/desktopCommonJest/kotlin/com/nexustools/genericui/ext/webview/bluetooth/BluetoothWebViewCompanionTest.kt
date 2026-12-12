package com.nexustools.genericui.ext.webview.bluetooth

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.WebViewConfig
import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePluginRegistry
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.system.SystemKNodeBootstrap
import com.nexustools.knode.bluetooth.BluetoothCharacteristicProperties
import com.nexustools.knode.bluetooth.BluetoothDeviceInfo
import com.nexustools.knode.bluetooth.BluetoothException
import com.nexustools.knode.bluetooth.BluetoothExtension
import com.nexustools.knode.bluetooth.BluetoothGattCharacteristicInfo
import com.nexustools.knode.bluetooth.BluetoothGattDescriptorInfo
import com.nexustools.knode.bluetooth.BluetoothGattServiceInfo
import com.nexustools.knode.bluetooth.BluetoothManager
import com.nexustools.knode.bluetooth.BluetoothProvider
import com.nexustools.knode.bluetooth.BluetoothRequestOptions
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private class FakeWebViewBluetoothProvider(
    override val isSupported: Boolean = true,
    var available: Boolean = true
) : BluetoothProvider {
    override val backendId: String = "fake-webview-bt"
    val devices = linkedMapOf<String, BluetoothDeviceInfo>()
    val connectedIds = linkedSetOf<String>()
    val charValues = linkedMapOf<String, ByteArray>()
    val descValues = linkedMapOf<String, ByteArray>()
    var notificationsEnabled = false
    private var notifListener: ((String, String, String, ByteArray) -> Unit)? = null
    private var discListener: ((String) -> Unit)? = null

    fun addDevice(device: BluetoothDeviceInfo) {
        devices[device.id] = device
        for (s in device.services) {
            for (c in s.characteristics) {
                val ck = "${device.id}|${s.uuid.lowercase()}|${c.uuid.lowercase()}"
                c.value?.let { charValues[ck] = it.copyOf() }
                for (d in c.descriptors) {
                    d.value?.let { descValues["$ck|${d.uuid.lowercase()}"] = it.copyOf() }
                }
            }
        }
    }

    fun emitNotification(deviceId: String, serviceUuid: String, charUuid: String, value: ByteArray) {
        val ck = "$deviceId|${serviceUuid.lowercase()}|${charUuid.lowercase()}"
        charValues[ck] = value.copyOf()
        notifListener?.invoke(deviceId, serviceUuid.lowercase(), charUuid.lowercase(), value.copyOf())
    }

    override suspend fun getAvailability(): Boolean = isSupported && available

    override suspend fun getDevices(): List<BluetoothDeviceInfo> = devices.values.map {
        it.copy(connected = it.id in connectedIds)
    }

    override suspend fun scanDevices(options: BluetoothRequestOptions): List<BluetoothDeviceInfo> = getDevices()

    override suspend fun connect(deviceId: String): BluetoothDeviceInfo {
        val d = devices[deviceId] ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Device $deviceId not found")
        connectedIds.add(deviceId)
        return d.copy(connected = true)
    }

    override suspend fun disconnect(deviceId: String) {
        if (connectedIds.remove(deviceId)) {
            discListener?.invoke(deviceId)
        }
    }

    override suspend fun getPrimaryServices(deviceId: String, serviceUuid: String?): List<BluetoothGattServiceInfo> {
        val d = devices[deviceId] ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Device $deviceId not found")
        return if (serviceUuid == null) d.services else d.services.filter { it.uuid.equals(serviceUuid, ignoreCase = true) }
    }

    override suspend fun getCharacteristics(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String?
    ): List<BluetoothGattCharacteristicInfo> {
        val s = getPrimaryServices(deviceId, serviceUuid).firstOrNull()
            ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Service $serviceUuid not found")
        return if (characteristicUuid == null) s.characteristics else s.characteristics.filter {
            it.uuid.equals(characteristicUuid, ignoreCase = true)
        }
    }

    override suspend fun readCharacteristic(deviceId: String, serviceUuid: String, characteristicUuid: String): ByteArray =
        charValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}"]?.copyOf()
            ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Characteristic not found")

    override suspend fun writeCharacteristic(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String,
        value: ByteArray,
        withResponse: Boolean
    ) {
        charValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}"] = value.copyOf()
    }

    override suspend fun readDescriptor(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String,
        descriptorUuid: String
    ): ByteArray =
        descValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}|${descriptorUuid.lowercase()}"]?.copyOf()
            ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Descriptor not found")

    override suspend fun writeDescriptor(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String,
        descriptorUuid: String,
        value: ByteArray
    ) {
        descValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}|${descriptorUuid.lowercase()}"] =
            value.copyOf()
    }

    override suspend fun startNotifications(deviceId: String, serviceUuid: String, characteristicUuid: String) {
        notificationsEnabled = true
    }

    override suspend fun stopNotifications(deviceId: String, serviceUuid: String, characteristicUuid: String) {
        notificationsEnabled = false
    }

    override fun setCharacteristicNotificationListener(
        listener: ((deviceId: String, serviceUuid: String, characteristicUuid: String, value: ByteArray) -> Unit)?
    ) {
        notifListener = listener
    }

    override fun setDisconnectionListener(listener: ((deviceId: String) -> Unit)?) {
        discListener = listener
    }

    override fun dispose() {}
}

private fun createBluetoothTestRuntime(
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
val bluetoothWebViewCompanionSuite: JestSuiteNode = jestSuite("BluetoothWebViewCompanionTest") {

    beforeEach {
        BluetoothExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(BluetoothWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(BluetoothWebViewFeaturePlugin.PLUGIN_ID)
        BluetoothExtension.resetForTesting()
    }

    it("gates Web Bluetooth APIs when capabilities.bluetooth is false", timeoutMs = 15_000L) {
        BluetoothWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(BluetoothWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createBluetoothTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_BLUETOOTH to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                "typeof navigator.bluetooth + '|' + typeof Bluetooth + '|' + typeof BluetoothDevice + '|' + typeof BluetoothRemoteGATTCharacteristic"
            ).second
            expect(res).toEqual("undefined|undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges requestDevice, NotFoundError rejection, GATT connect, readValue DataView, writeValue, notifications, and disconnect", timeoutMs = 15_000L) {
        val svcUuid = "0000180d-0000-1000-8000-00805f9b34fb"
        val charUuid = "00002a37-0000-1000-8000-00805f9b34fb"
        val descUuid = "00002902-0000-1000-8000-00805f9b34fb"

        val provider = FakeWebViewBluetoothProvider()
        provider.addDevice(
            BluetoothDeviceInfo(
                id = "bt-hr-1",
                name = "Nexus HR Band",
                advertisedServiceUuids = listOf(svcUuid),
                services = listOf(
                    BluetoothGattServiceInfo(
                        uuid = svcUuid,
                        isPrimary = true,
                        characteristics = listOf(
                            BluetoothGattCharacteristicInfo(
                                uuid = charUuid,
                                serviceUuid = svcUuid,
                                properties = BluetoothCharacteristicProperties(read = true, write = true, notify = true),
                                value = byteArrayOf(0x06, 70),
                                descriptors = listOf(
                                    BluetoothGattDescriptorInfo(uuid = descUuid, value = byteArrayOf(0x00, 0x00))
                                )
                            )
                        )
                    )
                )
            )
        )
        val manager = BluetoothManager(provider)
        val plugin = BluetoothWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-bt-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createBluetoothTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_BLUETOOTH to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__btState = {};
                  window.__btNotifs = [];
                  window.__btDisc = 0;
                </script></body></html>
                """.trimIndent(),
                "https://bluetooth.test/"
            )

            // 1. No chooser installed -> NotFoundError
            runtime.evaluateJavaScript(
                """
                window.__notFoundErr = '';
                navigator.bluetooth.requestDevice({ filters: [{ services: ['heart_rate'] }] }).catch(function(e) {
                  window.__notFoundErr = e.name;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__notFoundErr").second).toEqual("NotFoundError")

            // 2. Install chooser and verify full GATT workflow
            manager.setDeviceChooser { candidates, _ -> candidates.firstOrNull() }

            runtime.evaluateJavaScript(
                """
                (function() {
                  navigator.bluetooth.getAvailability().then(function(avail) {
                    window.__btState.avail = avail;
                  });
                  navigator.bluetooth.getDevices().then(function(initialDevs) {
                    window.__btState.initialDevs = initialDevs.length;
                  });
                  navigator.bluetooth.requestDevice({
                    filters: [{ services: ['heart_rate'], namePrefix: 'Nexus' }]
                  }).then(function(dev) {
                    window.__btDev = dev;
                    window.__btState.isEt = (dev instanceof EventTarget) && (dev instanceof BluetoothDevice);
                    window.__btState.devInfo = dev.id + '|' + dev.name + '|' + dev.gatt.connected;
                    dev.addEventListener('gattserverdisconnected', function() {
                      window.__btDisc++;
                    });
                    return dev.gatt.connect();
                  }).then(function(server) {
                    window.__btState.connected = (server instanceof BluetoothRemoteGATTServer) && server.connected;
                    return server.getPrimaryService('heart_rate');
                  }).then(function(svc) {
                    window.__btState.svcOk = (svc instanceof BluetoothRemoteGATTService) && svc.isPrimary;
                    return svc.getCharacteristic('heart_rate_measurement');
                  }).then(function(ch) {
                    window.__btChar = ch;
                    window.__btState.propsOk = (ch instanceof BluetoothRemoteGATTCharacteristic) && (ch.properties instanceof BluetoothCharacteristicProperties) && ch.properties.read && ch.properties.notify;
                    ch.addEventListener('characteristicvaluechanged', function(ev) {
                      var dv = ev.target.value;
                      window.__btNotifs.push(dv.getUint8(0) + ':' + dv.getUint8(1));
                    });
                    return ch.readValue().then(function(dv) {
                      window.__btState.read1 = (dv instanceof DataView) + '|' + dv.getUint8(0) + '|' + dv.getUint8(1) + '|' + (ch.value === dv);
                      return ch.writeValue(new Uint8Array([0x06, 84]));
                    }).then(function() {
                      return ch.readValue();
                    }).then(function(dv2) {
                      window.__btState.read2 = dv2.getUint8(0) + '|' + dv2.getUint8(1);
                      return ch.startNotifications();
                    });
                  }).then(function() {
                    return navigator.bluetooth.getDevices();
                  }).then(function(devsAfter) {
                    window.__btState.devsAfter = devsAfter.length;
                    window.__btState.done = true;
                  }).catch(function(e) {
                    window.__btState.err = e.name + ':' + e.message;
                  });
                })();
                """.trimIndent()
            )
            repeat(8) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__btState.err || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__btState.avail)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__btState.initialDevs)").second).toEqual("0")
            expect(runtime.evaluateJavaScript("String(window.__btState.isEt)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__btState.devInfo").second).toEqual("bt-hr-1|Nexus HR Band|false")
            expect(runtime.evaluateJavaScript("String(window.__btState.connected)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__btState.svcOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__btState.propsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__btState.read1").second).toEqual("true|6|70|true")
            expect(runtime.evaluateJavaScript("window.__btState.read2").second).toEqual("6|84")
            expect(runtime.evaluateJavaScript("String(window.__btState.devsAfter)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("String(window.__btState.done)").second).toEqual("true")
            expect(provider.notificationsEnabled).toBe(true)

            // Emit GATT notification from host -> characteristicvaluechanged fires with DataView
            provider.emitNotification("bt-hr-1", svcUuid, charUuid, byteArrayOf(0x06, 99))
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__btNotifs.join(',')").second).toEqual("6:99")

            // Disconnect -> gattserverdisconnected fires and connected becomes false
            runtime.evaluateJavaScript("window.__btDev.gatt.disconnect();")
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__btDev.gatt.connected)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("String(window.__btDisc)").second).toEqual("1")

            // Verify navigation/loadHtml (onDocumentDisposed) keeps bridge functional on new document!
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://bluetooth.test/next")
            runtime.evaluateJavaScript(
                "window.__nextAvail = false; navigator.bluetooth.getAvailability().then(function(a) { window.__nextAvail = a; });"
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__nextAvail)").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
