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

private class DeepFakeBluetoothProvider : BluetoothProvider {
    override val backendId: String = "deep-fake-bt"
    override val isSupported: Boolean = true

    val devices = linkedMapOf<String, BluetoothDeviceInfo>()
    val connectedIds = linkedSetOf<String>()
    val charValues = linkedMapOf<String, ByteArray>()
    val descValues = linkedMapOf<String, ByteArray>()
    val writeModes = ArrayList<Boolean>()
    var notificationsEnabled = false
    var throwRuntimeOnAvailability = false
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

    fun emitHostDisconnect(deviceId: String) {
        connectedIds.remove(deviceId)
        discListener?.invoke(deviceId)
    }

    override suspend fun getAvailability(): Boolean {
        if (throwRuntimeOnAvailability) throw IllegalStateException("Adapter offline")
        return true
    }

    override suspend fun getDevices(): List<BluetoothDeviceInfo> = devices.values.map {
        it.copy(connected = it.id in connectedIds)
    }

    override suspend fun scanDevices(options: BluetoothRequestOptions): List<BluetoothDeviceInfo> = getDevices()

    override suspend fun connect(deviceId: String): BluetoothDeviceInfo {
        val d = devices[deviceId] ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Not found")
        connectedIds.add(deviceId)
        return d.copy(connected = true)
    }

    override suspend fun disconnect(deviceId: String) {
        if (connectedIds.remove(deviceId)) {
            discListener?.invoke(deviceId)
        }
    }

    override suspend fun getPrimaryServices(deviceId: String, serviceUuid: String?): List<BluetoothGattServiceInfo> {
        val d = devices[deviceId] ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Not found")
        return if (serviceUuid == null) d.services else d.services.filter { it.uuid.equals(serviceUuid, ignoreCase = true) }
    }

    override suspend fun getCharacteristics(deviceId: String, serviceUuid: String, characteristicUuid: String?): List<BluetoothGattCharacteristicInfo> {
        val s = getPrimaryServices(deviceId, serviceUuid).firstOrNull()
            ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Svc not found")
        return if (characteristicUuid == null) s.characteristics else s.characteristics.filter {
            it.uuid.equals(characteristicUuid, ignoreCase = true)
        }
    }

    override suspend fun readCharacteristic(deviceId: String, serviceUuid: String, characteristicUuid: String): ByteArray =
        charValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}"]?.copyOf()
            ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Char not found")

    override suspend fun writeCharacteristic(deviceId: String, serviceUuid: String, characteristicUuid: String, value: ByteArray, withResponse: Boolean) {
        writeModes.add(withResponse)
        charValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}"] = value.copyOf()
    }

    override suspend fun readDescriptor(deviceId: String, serviceUuid: String, characteristicUuid: String, descriptorUuid: String): ByteArray =
        descValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}|${descriptorUuid.lowercase()}"]?.copyOf()
            ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Desc not found")

    override suspend fun writeDescriptor(deviceId: String, serviceUuid: String, characteristicUuid: String, descriptorUuid: String, value: ByteArray) {
        descValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}|${descriptorUuid.lowercase()}"] = value.copyOf()
    }

    override suspend fun startNotifications(deviceId: String, serviceUuid: String, characteristicUuid: String) {
        notificationsEnabled = true
    }

    override suspend fun stopNotifications(deviceId: String, serviceUuid: String, characteristicUuid: String) {
        notificationsEnabled = false
    }

    override fun setCharacteristicNotificationListener(listener: ((String, String, String, ByteArray) -> Unit)?) {}
    override fun setDisconnectionListener(listener: ((String) -> Unit)?) {
        discListener = listener
    }

    override fun dispose() {}
}

private fun createDeepBtRuntime(
    capabilities: WebViewResolvedCapabilities,
    jsErrors: MutableList<String>,
    onHostPluginRequest: (String, String, BinaryValue?) -> BinaryValue?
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
val bluetoothWebViewDeepCoverageSuite: JestSuiteNode = jestSuite("BluetoothWebViewDeepCoverageTest") {

    beforeEach {
        BluetoothExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(BluetoothWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(BluetoothWebViewFeaturePlugin.PLUGIN_ID)
        BluetoothExtension.resetForTesting()
    }

    it("covers BluetoothUUID, illegal ctors, BufferSource variants, descriptors, stopNotifications, forget, and host disconnect", timeoutMs = 15_000L) {
        val svcUuid = "0000180d-0000-1000-8000-00805f9b34fb"
        val charUuid = "00002a37-0000-1000-8000-00805f9b34fb"
        val descUuid = "00002902-0000-1000-8000-00805f9b34fb"

        val provider = DeepFakeBluetoothProvider()
        provider.addDevice(
            BluetoothDeviceInfo(
                id = "bt-deep-1",
                name = "Deep Sensor",
                advertisedServiceUuids = listOf(svcUuid),
                services = listOf(
                    BluetoothGattServiceInfo(
                        uuid = svcUuid,
                        isPrimary = true,
                        characteristics = listOf(
                            BluetoothGattCharacteristicInfo(
                                uuid = charUuid,
                                serviceUuid = svcUuid,
                                properties = BluetoothCharacteristicProperties(read = true, write = true, writeWithoutResponse = true, notify = true),
                                value = byteArrayOf(1, 2),
                                descriptors = listOf(
                                    BluetoothGattDescriptorInfo(uuid = descUuid, value = byteArrayOf(0x01, 0x00))
                                )
                            )
                        )
                    )
                )
            )
        )
        val manager = BluetoothManager(provider)
        manager.setDeviceChooser { list, _ -> list.firstOrNull() }
        val plugin = BluetoothWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-bt-deep-1",
            config = WebViewConfig(),
            workerEventEmitter = { pid, evt, payload ->
                runtime.dispatchWorkerPluginEvent(pid, evt, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createDeepBtRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_BLUETOOTH to true),
            jsErrors = jsErrors,
            onHostPluginRequest = { pid, cmd, payload ->
                WebViewFeaturePluginRegistry.find(pid)?.handleHostPluginRequest(cmd, payload, hostCtx)
            }
        )
        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://bt-deep.test/")

            // Illegal constructors & BluetoothUUID helpers
            val ctorAndUuidRes = runtime.evaluateJavaScript(
                """
                (function() {
                  function err(fn) { try { fn(); return 'ok'; } catch (e) { return e.name; } }
                  return [
                    err(function() { new Bluetooth(); }),
                    err(function() { Bluetooth(); }),
                    err(function() { new BluetoothDevice(); }),
                    err(function() { new BluetoothRemoteGATTServer(); }),
                    err(function() { new BluetoothRemoteGATTService(); }),
                    err(function() { new BluetoothRemoteGATTCharacteristic(); }),
                    err(function() { new BluetoothRemoteGATTDescriptor(); }),
                    err(function() { new BluetoothCharacteristicProperties(); }),
                    BluetoothUUID.canonicalUUID(0x180d),
                    BluetoothUUID.getService(0x180d),
                    BluetoothUUID.getService('heart_rate'),
                    BluetoothUUID.getCharacteristic('heart_rate_measurement'),
                    BluetoothUUID.getDescriptor(0x2902),
                    err(function() { BluetoothUUID.getService(); })
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(ctorAndUuidRes).toEqual(
                "TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|" +
                    "$svcUuid|$svcUuid|$svcUuid|$charUuid|$descUuid|TypeError"
            )

            // requestDevice argument validation; evaluateJavaScript drains queued microtasks cleanly
            runtime.evaluateJavaScript(
                """
                window.__reqErrs = [];
                navigator.bluetooth.requestDevice().catch(function(e) { window.__reqErrs.push(e.name); });
                navigator.bluetooth.requestDevice({ filters: 'bad' }).catch(function(e) { window.__reqErrs.push(e.name); });
                """.trimIndent()
            )
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)
            expect(runtime.evaluateJavaScript("window.__reqErrs.join('|')").second).toEqual("TypeError|TypeError")

            // acceptAllDevices + optionalServices + disconnected errors + services/chars/descriptors + all BufferSource types
            runtime.evaluateJavaScript(
                """
                window.__btDeep = {};
                navigator.bluetooth.requestDevice({
                  acceptAllDevices: true,
                  optionalServices: ['heart_rate']
                }).then(function(dev) {
                  window.__btDeep.dev = dev;
                  window.__btDeep.watch = dev.watchingAdvertisements;
                  return dev.gatt.getPrimaryServices().catch(function(e) {
                    window.__btDeep.discErr = e.name;
                    return dev.gatt.connect();
                  });
                }).then(function(server) {
                  return server.getPrimaryServices();
                }).then(function(svcs) {
                  window.__btDeep.svcCount = svcs.length;
                  return svcs[0].getCharacteristics();
                }).then(function(chars) {
                  var ch = chars[0];
                  window.__btDeep.chCount = chars.length;
                  return ch.writeValueWithResponse(new ArrayBuffer(2))
                    .then(function() { return ch.writeValueWithoutResponse(new Uint16Array([0x1234])); })
                    .then(function() { return ch.writeValue(new Uint32Array([0x11223344])); })
                    .then(function() { return ch.writeValue(new Float32Array([1.5])); })
                    .then(function() { return ch.writeValue(new Float64Array([2.5])); })
                    .then(function() {
                      var dv = new DataView(new ArrayBuffer(4), 1, 2);
                      dv.setUint8(0, 9);
                      dv.setUint8(1, 8);
                      return ch.writeValue(dv);
                    })
                    .then(function() { return ch.readValue(); })
                    .then(function(readDv) {
                      window.__btDeep.chBytes = readDv.getUint8(0) + ',' + readDv.getUint8(1);
                      return ch.startNotifications();
                    })
                    .then(function() { return ch.stopNotifications(); })
                    .then(function() { return ch.getDescriptors(); })
                    .then(function(descs) {
                      window.__btDeep.descCount = descs.length;
                      return ch.getDescriptor(0x2902);
                    })
                    .then(function(descNum) {
                      window.__btDeep.descNumUuid = descNum.uuid;
                      return ch.getDescriptors(0x2902);
                    })
                    .then(function(descsNum) {
                      window.__btDeep.descNumCount = descsNum.length;
                      return ch.getDescriptor('gatt.client_characteristic_configuration');
                    })
                    .then(function(descAlias) {
                      window.__btDeep.descAliasUuid = descAlias.uuid;
                      return ch.getDescriptor(BluetoothUUID.getDescriptor(0x2902));
                    })
                    .then(function(desc) {
                      window.__btDeep.descMeta = (desc instanceof BluetoothRemoteGATTDescriptor) + '|' +
                        (desc.characteristic === ch) + '|' + desc.uuid;
                      return desc.readValue().then(function(dv) {
                        window.__btDeep.descRead = dv.getUint8(0) + ',' + dv.getUint8(1) + '|' + (desc.value === dv);
                        return desc.writeValue(new Uint8Array([0x02, 0x00]));
                      }).then(function() { return desc.readValue(); }).then(function(dv2) {
                        window.__btDeep.descRead2 = dv2.getUint8(0) + ',' + dv2.getUint8(1);
                      });
                    });
                }).then(function() {
                  window.__btDeep.done = true;
                }).catch(function(e) {
                  window.__btDeep.err = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(25) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__btDeep.err || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__btDeep.watch)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("window.__btDeep.discErr").second).toEqual("NetworkError")
            expect(runtime.evaluateJavaScript("String(window.__btDeep.svcCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("String(window.__btDeep.chCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__btDeep.chBytes").second).toEqual("9,8")
            expect(runtime.evaluateJavaScript("String(window.__btDeep.descCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__btDeep.descNumUuid").second).toEqual(descUuid)
            expect(runtime.evaluateJavaScript("String(window.__btDeep.descNumCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__btDeep.descAliasUuid").second).toEqual(descUuid)
            expect(runtime.evaluateJavaScript("window.__btDeep.descMeta").second).toEqual("true|true|$descUuid")
            expect(runtime.evaluateJavaScript("window.__btDeep.descRead").second).toEqual("1,0|true")
            expect(runtime.evaluateJavaScript("window.__btDeep.descRead2").second).toEqual("2,0")
            expect(runtime.evaluateJavaScript("String(window.__btDeep.done)").second).toEqual("true")
            expect(provider.notificationsEnabled).toBe(false)
            expect(provider.writeModes.contains(false)).toBe(true)

            // Numeric UUID aliases across requestDevice filters/optionalServices, getPrimaryService(s), getCharacteristic(s), and error edge cases
            runtime.evaluateJavaScript(
                """
                window.__btAlias = { errs: [] };
                navigator.bluetooth.requestDevice({
                  filters: [{ services: [0x180d], name: 'Deep Sensor' }],
                  optionalServices: [0x180f]
                }).then(function(dev) {
                  return dev.gatt.connect();
                }).then(function(server) {
                  return server.getPrimaryService(0x180d).then(function(svc) {
                    window.__btAlias.svcUuid = svc.uuid;
                    return server.getPrimaryServices(0x180d).then(function(svcs) {
                      window.__btAlias.svcsCount = svcs.length;
                      return svc.getCharacteristic(0x2a37);
                    }).then(function(ch) {
                      window.__btAlias.charUuid = ch.uuid;
                      return svc.getCharacteristics(0x2a37).then(function(chars) {
                        window.__btAlias.charsCount = chars.length;
                        return ch.getDescriptor().catch(function(e) { window.__btAlias.errs.push(e.name); })
                          .then(function() { return ch.getDescriptor(''); }).catch(function(e) { window.__btAlias.errs.push(e.name); })
                          .then(function() { return ch.getDescriptor(-1); }).catch(function(e) { window.__btAlias.errs.push(e.name); })
                          .then(function() { return ch.writeValue(); }).catch(function(e) { window.__btAlias.errs.push(e.name); })
                          .then(function() { return ch.writeValue({}); }).catch(function(e) { window.__btAlias.errs.push(e.name); })
                          .then(function() { return svc.getCharacteristic(0x2a99); }).catch(function(e) { window.__btAlias.errs.push(e.name); })
                          .then(function() { return server.getPrimaryService(0x180f); }).catch(function(e) { window.__btAlias.errs.push(e.name); });
                      });
                    });
                  });
                }).then(function() {
                  window.__btAlias.done = true;
                }).catch(function(e) {
                  window.__btAlias.fatal = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(20) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__btAlias.fatal || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__btAlias.svcUuid").second).toEqual(svcUuid)
            expect(runtime.evaluateJavaScript("String(window.__btAlias.svcsCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__btAlias.charUuid").second).toEqual(charUuid)
            expect(runtime.evaluateJavaScript("String(window.__btAlias.charsCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("window.__btAlias.errs.join('|')").second).toEqual(
                "TypeError|TypeError|TypeError|TypeError|TypeError|NotFoundError|NotFoundError"
            )
            expect(runtime.evaluateJavaScript("String(window.__btAlias.done)").second).toEqual("true")

            // Host-side disconnect emits EVT_DISCONNECTED -> updates connected & fires event
            runtime.evaluateJavaScript("window.__hostDiscCount = 0; window.__btDeep.dev.addEventListener('gattserverdisconnected', function() { window.__hostDiscCount++; });")
            provider.emitHostDisconnect("bt-deep-1")
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__hostDiscCount) + '|' + window.__btDeep.dev.gatt.connected").second).toEqual("1|false")

            // Disconnected characteristic & service error branches + forget()
            runtime.evaluateJavaScript(
                """
                window.__btDeep.discOps = [];
                window.__btDeep.dev.gatt.getPrimaryService('heart_rate').catch(function(e) { window.__btDeep.discOps.push(e.name); });
                window.__btDeep.dev.forget().then(function() { return navigator.bluetooth.getDevices(); }).then(function(devs) {
                  window.__btDeep.afterForget = devs.length;
                });
                """.trimIndent()
            )
            repeat(4) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__btDeep.discOps.join(',')").second).toEqual("NetworkError")
            expect(runtime.evaluateJavaScript("String(window.__btDeep.afterForget)").second).toEqual("0")

            // Direct plugin error & validation edge cases
            expect(plugin.handleHostPluginRequest("unknownCmd", null, hostCtx)).toBeNull()
            for (cmd in listOf(
                BluetoothWebViewFeaturePlugin.CMD_FORGET_DEVICE,
                BluetoothWebViewFeaturePlugin.CMD_CONNECT,
                BluetoothWebViewFeaturePlugin.CMD_DISCONNECT,
                BluetoothWebViewFeaturePlugin.CMD_GET_PRIMARY_SERVICES,
                BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS,
                BluetoothWebViewFeaturePlugin.CMD_READ_CHAR,
                BluetoothWebViewFeaturePlugin.CMD_WRITE_CHAR,
                BluetoothWebViewFeaturePlugin.CMD_READ_DESC,
                BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC,
                BluetoothWebViewFeaturePlugin.CMD_START_NOTIFICATIONS,
                BluetoothWebViewFeaturePlugin.CMD_STOP_NOTIFICATIONS
            )) {
                val res = plugin.handleHostPluginRequest(cmd, null, hostCtx)
                expect(res?.get("ok")?.asBoolean()).toBe(false)
                expect(res?.get("errorName")?.asString()).toEqual("TypeError")
            }

            val devOnly = BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("bt-deep-1")))
            for (cmd in listOf(
                BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS,
                BluetoothWebViewFeaturePlugin.CMD_READ_CHAR,
                BluetoothWebViewFeaturePlugin.CMD_WRITE_CHAR,
                BluetoothWebViewFeaturePlugin.CMD_READ_DESC,
                BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC,
                BluetoothWebViewFeaturePlugin.CMD_START_NOTIFICATIONS,
                BluetoothWebViewFeaturePlugin.CMD_STOP_NOTIFICATIONS
            )) {
                val res = plugin.handleHostPluginRequest(cmd, devOnly, hostCtx)
                expect(res?.get("ok")?.asBoolean()).toBe(false)
                expect(res?.get("errorName")?.asString()).toEqual("TypeError")
            }

            val devAndSvc = BinaryValue.ofObject(
                linkedMapOf(
                    "deviceId" to BinaryValue.ofString("bt-deep-1"),
                    "serviceUuid" to BinaryValue.ofString(svcUuid)
                )
            )
            for (cmd in listOf(
                BluetoothWebViewFeaturePlugin.CMD_READ_CHAR,
                BluetoothWebViewFeaturePlugin.CMD_WRITE_CHAR,
                BluetoothWebViewFeaturePlugin.CMD_READ_DESC,
                BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC,
                BluetoothWebViewFeaturePlugin.CMD_START_NOTIFICATIONS,
                BluetoothWebViewFeaturePlugin.CMD_STOP_NOTIFICATIONS
            )) {
                val res = plugin.handleHostPluginRequest(cmd, devAndSvc, hostCtx)
                expect(res?.get("ok")?.asBoolean()).toBe(false)
                expect(res?.get("errorName")?.asString()).toEqual("TypeError")
            }

            val devSvcChar = BinaryValue.ofObject(
                linkedMapOf(
                    "deviceId" to BinaryValue.ofString("bt-deep-1"),
                    "serviceUuid" to BinaryValue.ofString(svcUuid),
                    "characteristicUuid" to BinaryValue.ofString(charUuid)
                )
            )
            for (cmd in listOf(
                BluetoothWebViewFeaturePlugin.CMD_READ_DESC,
                BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC
            )) {
                val res = plugin.handleHostPluginRequest(cmd, devSvcChar, hostCtx)
                expect(res?.get("ok")?.asBoolean()).toBe(false)
                expect(res?.get("errorName")?.asString()).toEqual("TypeError")
            }

            provider.throwRuntimeOnAvailability = true
            val availErr = plugin.handleHostPluginRequest(BluetoothWebViewFeaturePlugin.CMD_GET_AVAILABILITY, null, hostCtx)
            expect(availErr?.get("ok")?.asBoolean()).toBe(false)
            expect(availErr?.get("errorName")?.asString()).toEqual("NetworkError")

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
