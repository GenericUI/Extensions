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
import com.nexustools.njs.runtime.AbstractFunction
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

private class Wave11BluetoothProvider : BluetoothProvider {
    override val backendId: String = "wave11-bt"
    override val isSupported: Boolean = true

    val devices = linkedMapOf<String, BluetoothDeviceInfo>()
    val connectedIds = linkedSetOf<String>()
    val charValues = linkedMapOf<String, ByteArray>()
    val descValues = linkedMapOf<String, ByteArray>()
    var throwNullMsgOnAvailability: Boolean = false
    var capturedRequestOptions: BluetoothRequestOptions? = null
    var lastWriteCharValue: ByteArray? = null
    var lastWriteCharWithResponse: Boolean? = null
    var lastWriteDescValue: ByteArray? = null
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

    fun triggerNotif(deviceId: String, serviceUuid: String, charUuid: String, value: ByteArray) {
        notifListener?.invoke(deviceId, serviceUuid, charUuid, value)
    }

    fun triggerDisconnect(deviceId: String) {
        connectedIds.remove(deviceId)
        discListener?.invoke(deviceId)
    }

    override suspend fun getAvailability(): Boolean {
        if (throwNullMsgOnAvailability) throw RuntimeException()
        return true
    }

    override suspend fun getDevices(): List<BluetoothDeviceInfo> = devices.values.map {
        it.copy(connected = it.id in connectedIds)
    }

    override suspend fun scanDevices(options: BluetoothRequestOptions): List<BluetoothDeviceInfo> {
        capturedRequestOptions = options
        return getDevices()
    }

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

    override suspend fun getCharacteristics(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String?
    ): List<BluetoothGattCharacteristicInfo> {
        val s = getPrimaryServices(deviceId, serviceUuid).firstOrNull()
            ?: throw BluetoothException(BluetoothException.NOT_FOUND_ERROR, "Service not found")
        return if (characteristicUuid == null) s.characteristics else s.characteristics.filter {
            it.uuid.equals(characteristicUuid, ignoreCase = true)
        }
    }

    override suspend fun readCharacteristic(deviceId: String, serviceUuid: String, characteristicUuid: String): ByteArray =
        charValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}"]?.copyOf()
            ?: ByteArray(0)

    override suspend fun writeCharacteristic(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String,
        value: ByteArray,
        withResponse: Boolean
    ) {
        lastWriteCharValue = value.copyOf()
        lastWriteCharWithResponse = withResponse
        charValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}"] = value.copyOf()
    }

    override suspend fun readDescriptor(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String,
        descriptorUuid: String
    ): ByteArray =
        descValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}|${descriptorUuid.lowercase()}"]?.copyOf()
            ?: ByteArray(0)

    override suspend fun writeDescriptor(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String,
        descriptorUuid: String,
        value: ByteArray
    ) {
        lastWriteDescValue = value.copyOf()
        descValues["$deviceId|${serviceUuid.lowercase()}|${characteristicUuid.lowercase()}|${descriptorUuid.lowercase()}"] =
            value.copyOf()
    }

    override suspend fun startNotifications(deviceId: String, serviceUuid: String, characteristicUuid: String) {}
    override suspend fun stopNotifications(deviceId: String, serviceUuid: String, characteristicUuid: String) {}

    override fun setCharacteristicNotificationListener(
        listener: ((deviceId: String, serviceUuid: String, characteristicUuid: String, value: ByteArray) -> Unit)?
    ) {
        notifListener = listener
    }

    override fun setDisconnectionListener(listener: ((String) -> Unit)?) {
        discListener = listener
    }

    override fun dispose() {}
}

private fun createWave11BtRuntime(
    btEnabled: Boolean = true,
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_BLUETOOTH to btEnabled),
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
val wave11BluetoothWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave11BluetoothWebViewCoverageTest") {

    beforeEach {
        BluetoothExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(BluetoothWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(BluetoothWebViewFeaturePlugin.PLUGIN_ID)
        BluetoothExtension.resetForTesting()
    }

    it("covers BluetoothWebViewFeaturePlugin unregistered checks, multi-context attach/detach, empty-context broadcasts, blank args, and null-name devices", timeoutMs = 15_000L) {
        val svcUuid = "0000180d-0000-1000-8000-00805f9b34fb"
        val charUuid = "00002a37-0000-1000-8000-00805f9b34fb"
        val descUuid = "00002902-0000-1000-8000-00805f9b34fb"

        val provider = Wave11BluetoothProvider()
        provider.addDevice(
            BluetoothDeviceInfo(
                id = "bt-null-name",
                name = null,
                advertisedServiceUuids = listOf(svcUuid),
                manufacturerData = mapOf(0x004C to byteArrayOf(0x02, 0x15)),
                services = listOf(
                    BluetoothGattServiceInfo(
                        uuid = svcUuid,
                        isPrimary = false,
                        characteristics = listOf(
                            BluetoothGattCharacteristicInfo(
                                uuid = charUuid,
                                serviceUuid = svcUuid,
                                properties = BluetoothCharacteristicProperties(
                                    broadcast = true,
                                    read = true,
                                    writeWithoutResponse = true,
                                    write = true,
                                    notify = true,
                                    indicate = true,
                                    authenticatedSignedWrites = true,
                                    reliableWrite = true,
                                    writableAuxiliaries = true
                                ),
                                descriptors = listOf(BluetoothGattDescriptorInfo(uuid = descUuid))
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

        // Unregistered runtime/engine lookups
        val unregRt = createWave11BtRuntime(btEnabled = false) { _, _, _ -> null }
        try {
            expect(plugin.hasPendingAsyncWork(unregRt)).toBe(false)
            plugin.onDocumentDisposed(unregRt.engine)
        } finally {
            unregRt.dispose()
        }

        // Empty activeContextsByWebView when listeners fire before any host session is attached
        val ctxTemp = WebViewHostPluginContext(
            webViewId = "w11-bt-temp",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )
        plugin.onHostSessionAttached(ctxTemp)
        plugin.onHostSessionDetached(ctxTemp)
        provider.triggerNotif("bt-null-name", svcUuid, charUuid, byteArrayOf(1))
        provider.triggerDisconnect("bt-null-name")

        // Attach ctx1, ctx2 (listenersInstalled == true -> else branch), and ctx1Replacement
        val emitted2 = ArrayList<String>()
        val ctx1 = WebViewHostPluginContext(
            webViewId = "w11-bt-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )
        val ctx1Replacement = WebViewHostPluginContext(
            webViewId = "w11-bt-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )
        val ctx2 = WebViewHostPluginContext(
            webViewId = "w11-bt-2",
            config = WebViewConfig(),
            workerEventEmitter = { _, evt, _ -> emitted2.add(evt); true }
        )
        plugin.onHostSessionAttached(ctx1)
        plugin.onHostSessionAttached(ctx2)
        plugin.onHostSessionAttached(ctx1Replacement)
        plugin.onHostSessionDetached(ctx1) // stale context does not remove ctx1Replacement

        // runSafe Throwable with null message
        provider.throwNullMsgOnAvailability = true
        val nullMsgAvail = plugin.handleHostPluginRequest(BluetoothWebViewFeaturePlugin.CMD_GET_AVAILABILITY, null, ctx2)!!
        expect(nullMsgAvail["ok"]?.asBoolean(true)).toBe(false)
        expect(nullMsgAvail["errorName"]?.asString()).toEqual("NetworkError")
        provider.throwNullMsgOnAvailability = false

        // getDevices before requestDevice on unknown webViewId -> empty array
        val unattachedCtx = WebViewHostPluginContext(
            webViewId = "w11-bt-unattached",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> true }
        )
        val emptyDevs = plugin.handleHostPluginRequest(BluetoothWebViewFeaturePlugin.CMD_GET_DEVICES, null, unattachedCtx)!!
        expect(emptyDevs["ok"]?.asBoolean(false)).toBe(true)
        expect(emptyDevs["data"]?.arrayElements?.size).toBe(0)

        // requestDevice with manufacturerId, manufacturerDataPrefix/Mask, name, namePrefix, blank service entries, null payload
        val reqNull = plugin.handleHostPluginRequest(BluetoothWebViewFeaturePlugin.CMD_REQUEST_DEVICE, null, ctx2)!!
        expect(reqNull["ok"]?.asBoolean(true)).toBe(false)

        val reqWithMfg = plugin.handleHostPluginRequest(
            BluetoothWebViewFeaturePlugin.CMD_REQUEST_DEVICE,
            BinaryValue.ofObject(
                linkedMapOf(
                    "acceptAllDevices" to BinaryValue.ofBoolean(false),
                    "optionalServices" to BinaryValue.ofArray(listOf(BinaryValue.ofString(""), BinaryValue.ofString(svcUuid))),
                    "filters" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "services" to BinaryValue.ofArray(listOf(BinaryValue.ofString("  "))),
                                    "name" to BinaryValue.Null,
                                    "namePrefix" to BinaryValue.Null,
                                    "manufacturerId" to BinaryValue.ofInt(0x004C),
                                    "manufacturerDataPrefix" to BinaryValue.ofBytes(byteArrayOf(0x02, 0x15)),
                                    "manufacturerDataMask" to BinaryValue.ofBytes(byteArrayOf(0xFF.toByte(), 0xFF.toByte()))
                                )
                            )
                        )
                    )
                )
            ),
            ctx2
        )!!
        expect(reqWithMfg["ok"]?.asBoolean(false)).toBe(true)
        expect(reqWithMfg["data"]?.get("name")?.isNull).toBe(true)
        expect(provider.capturedRequestOptions?.filters?.firstOrNull()?.manufacturerId).toBe(0x004C)

        // Blank string validation across plugin commands
        val blankDev = BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("   ")))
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
            expect(plugin.handleHostPluginRequest(cmd, blankDev, ctx2)?.get("errorName")?.asString()).toEqual("TypeError")
        }

        val blankSvc = BinaryValue.ofObject(
            linkedMapOf(
                "deviceId" to BinaryValue.ofString("bt-null-name"),
                "serviceUuid" to BinaryValue.ofString("  ")
            )
        )
        for (cmd in listOf(
            BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS,
            BluetoothWebViewFeaturePlugin.CMD_READ_CHAR,
            BluetoothWebViewFeaturePlugin.CMD_WRITE_CHAR,
            BluetoothWebViewFeaturePlugin.CMD_READ_DESC,
            BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC,
            BluetoothWebViewFeaturePlugin.CMD_START_NOTIFICATIONS,
            BluetoothWebViewFeaturePlugin.CMD_STOP_NOTIFICATIONS
        )) {
            expect(plugin.handleHostPluginRequest(cmd, blankSvc, ctx2)?.get("errorName")?.asString()).toEqual("TypeError")
        }

        val blankChar = BinaryValue.ofObject(
            linkedMapOf(
                "deviceId" to BinaryValue.ofString("bt-null-name"),
                "serviceUuid" to BinaryValue.ofString(svcUuid),
                "characteristicUuid" to BinaryValue.ofString("")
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
            expect(plugin.handleHostPluginRequest(cmd, blankChar, ctx2)?.get("errorName")?.asString()).toEqual("TypeError")
        }

        val blankDesc = BinaryValue.ofObject(
            linkedMapOf(
                "deviceId" to BinaryValue.ofString("bt-null-name"),
                "serviceUuid" to BinaryValue.ofString(svcUuid),
                "characteristicUuid" to BinaryValue.ofString(charUuid),
                "descriptorUuid" to BinaryValue.ofString(" ")
            )
        )
        expect(plugin.handleHostPluginRequest(BluetoothWebViewFeaturePlugin.CMD_READ_DESC, blankDesc, ctx2)?.get("errorName")?.asString()).toEqual("TypeError")
        expect(plugin.handleHostPluginRequest(BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC, blankDesc, ctx2)?.get("errorName")?.asString()).toEqual("TypeError")

        // getPrimaryServices & getCharacteristics with BinaryValue.Null / blank filter
        expect(
            plugin.handleHostPluginRequest(
                BluetoothWebViewFeaturePlugin.CMD_GET_PRIMARY_SERVICES,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("bt-null-name"), "serviceUuid" to BinaryValue.Null)),
                ctx2
            )?.get("ok")?.asBoolean(false)
        ).toBe(true)
        expect(
            plugin.handleHostPluginRequest(
                BluetoothWebViewFeaturePlugin.CMD_GET_PRIMARY_SERVICES,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("bt-null-name"), "serviceUuid" to BinaryValue.ofString("  "))),
                ctx2
            )?.get("ok")?.asBoolean(false)
        ).toBe(true)
        expect(
            plugin.handleHostPluginRequest(
                BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "deviceId" to BinaryValue.ofString("bt-null-name"),
                        "serviceUuid" to BinaryValue.ofString(svcUuid),
                        "characteristicUuid" to BinaryValue.Null
                    )
                ),
                ctx2
            )?.get("ok")?.asBoolean(false)
        ).toBe(true)
        expect(
            plugin.handleHostPluginRequest(
                BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "deviceId" to BinaryValue.ofString("bt-null-name"),
                        "serviceUuid" to BinaryValue.ofString(svcUuid),
                        "characteristicUuid" to BinaryValue.ofString("")
                    )
                ),
                ctx2
            )?.get("ok")?.asBoolean(false)
        ).toBe(true)

        // writeCharacteristic / writeDescriptor with missing value & withResponse=false
        plugin.handleHostPluginRequest(
            BluetoothWebViewFeaturePlugin.CMD_WRITE_CHAR,
            BinaryValue.ofObject(
                linkedMapOf(
                    "deviceId" to BinaryValue.ofString("bt-null-name"),
                    "serviceUuid" to BinaryValue.ofString(svcUuid),
                    "characteristicUuid" to BinaryValue.ofString(charUuid),
                    "withResponse" to BinaryValue.ofBoolean(false)
                )
            ),
            ctx2
        )
        expect(provider.lastWriteCharValue?.size).toBe(0)
        expect(provider.lastWriteCharWithResponse).toBe(false)

        plugin.handleHostPluginRequest(
            BluetoothWebViewFeaturePlugin.CMD_WRITE_DESC,
            BinaryValue.ofObject(
                linkedMapOf(
                    "deviceId" to BinaryValue.ofString("bt-null-name"),
                    "serviceUuid" to BinaryValue.ofString(svcUuid),
                    "characteristicUuid" to BinaryValue.ofString(charUuid),
                    "descriptorUuid" to BinaryValue.ofString(descUuid)
                )
            ),
            ctx2
        )
        expect(provider.lastWriteDescValue?.size).toBe(0)

        plugin.onHostSessionDetached(ctx1Replacement)
        plugin.onHostSessionDetached(ctx2)
    }

    it("covers NjsBluetoothBridge disconnected GATT errors, getters, properties, UUID/BufferSource fallbacks, synthetic descriptors, and event guards", timeoutMs = 15_000L) {
        val svcUuid = "0000180d-0000-1000-8000-00805f9b34fb"
        val charUuid = "00002a37-0000-1000-8000-00805f9b34fb"
        val descUuid = "00002902-0000-1000-8000-00805f9b34fb"

        val provider = Wave11BluetoothProvider()
        provider.addDevice(
            BluetoothDeviceInfo(
                id = "bt-w11-1",
                name = null,
                advertisedServiceUuids = listOf(svcUuid),
                manufacturerData = mapOf(0x004C to byteArrayOf(0x02, 0x15)),
                services = listOf(
                    BluetoothGattServiceInfo(
                        uuid = svcUuid,
                        isPrimary = true,
                        characteristics = listOf(
                            BluetoothGattCharacteristicInfo(
                                uuid = charUuid,
                                serviceUuid = svcUuid,
                                properties = BluetoothCharacteristicProperties(
                                    broadcast = true,
                                    read = true,
                                    writeWithoutResponse = true,
                                    write = true,
                                    notify = true,
                                    indicate = true,
                                    authenticatedSignedWrites = true,
                                    reliableWrite = true,
                                    writableAuxiliaries = true
                                ),
                                value = byteArrayOf(0x0A, 0x0B),
                                descriptors = listOf(
                                    BluetoothGattDescriptorInfo(uuid = descUuid, value = byteArrayOf(0x01, 0x02))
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
            webViewId = "wv-w11-bt",
            config = WebViewConfig(),
            workerEventEmitter = { pid, evt, payload ->
                runtime.dispatchWorkerPluginEvent(pid, evt, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        var sawPendingDuringSecondReq = false
        var returnNullForHost = false
        var returnBareFailForHost = false
        var throwErrorFromHost = false
        var overrideCharNoProps = false

        runtime = createWave11BtRuntime(btEnabled = true, jsErrors = jsErrors) { pid, cmd, payload ->
            if (cmd == BluetoothWebViewFeaturePlugin.CMD_GET_AVAILABILITY && plugin.hasPendingAsyncWork(runtime)) {
                sawPendingDuringSecondReq = true
            }
            if (returnNullForHost) return@createWave11BtRuntime null
            if (returnBareFailForHost) {
                return@createWave11BtRuntime BinaryValue.ofObject(linkedMapOf("ok" to BinaryValue.ofBoolean(false)))
            }
            if (throwErrorFromHost) throw IllegalStateException("Host threw")
            if (overrideCharNoProps && cmd == BluetoothWebViewFeaturePlugin.CMD_GET_CHARACTERISTICS) {
                return@createWave11BtRuntime BinaryValue.ofObject(
                    linkedMapOf(
                        "ok" to BinaryValue.ofBoolean(true),
                        "data" to BinaryValue.ofArray(
                            listOf(
                                BinaryValue.ofObject(
                                    linkedMapOf(
                                        "uuid" to BinaryValue.ofString("00002a38-0000-1000-8000-00805f9b34fb")
                                    )
                                )
                            )
                        )
                    )
                )
            }
            WebViewFeaturePluginRegistry.find(pid)?.handleHostPluginRequest(cmd, payload, hostCtx)
        }

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://bt-w11.test/")

            // Verify AbstractFunction.name() across installed Bluetooth constructors & methods
            val jsGlobal = runtime.pluginContext.jsGlobal
            val ctorNames = listOf(
                "Bluetooth",
                "BluetoothDevice",
                "BluetoothRemoteGATTServer",
                "BluetoothRemoteGATTService",
                "BluetoothRemoteGATTCharacteristic",
                "BluetoothRemoteGATTDescriptor",
                "BluetoothCharacteristicProperties"
            ).map { key ->
                (jsGlobal.get(key, Scopable.OR_NULL) as? AbstractFunction)?.name().orEmpty()
            }
            expect(ctorNames).toEqual(
                listOf(
                    "Bluetooth",
                    "BluetoothDevice",
                    "BluetoothRemoteGATTServer",
                    "BluetoothRemoteGATTService",
                    "BluetoothRemoteGATTCharacteristic",
                    "BluetoothRemoteGATTDescriptor",
                    "BluetoothCharacteristicProperties"
                )
            )
            val navBt = runtime.evaluateJavaScript("navigator.bluetooth").second
            expect(navBt.isNullOrEmpty()).toBe(false)

            // Queue two getAvailability calls in same JS tick so hasPendingAsyncWork() returns true during 1st host call
            runtime.evaluateJavaScript(
                """
                window.__w11AvailCount = 0;
                navigator.bluetooth.getAvailability().then(function() { window.__w11AvailCount++; });
                navigator.bluetooth.getAvailability().then(function() { window.__w11AvailCount++; });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(sawPendingDuringSecondReq).toBe(true)
            expect(runtime.evaluateJavaScript("String(window.__w11AvailCount)").second).toEqual("2")

            // BluetoothUUID validation & numeric edge cases
            val uuidErrs = runtime.evaluateJavaScript(
                """
                (function() {
                  function err(fn) { try { fn(); return 'ok'; } catch (e) { return e.name; } }
                  return [
                    err(function() { BluetoothUUID.canonicalUUID(); }),
                    err(function() { BluetoothUUID.canonicalUUID(null); }),
                    err(function() { BluetoothUUID.canonicalUUID('180d'); }),
                    err(function() { BluetoothUUID.getService('invalid-uuid-name'); }),
                    err(function() { BluetoothUUID.getCharacteristic(NaN); }),
                    err(function() { BluetoothUUID.getCharacteristic(Infinity); }),
                    err(function() { BluetoothUUID.getCharacteristic(1.5); }),
                    err(function() { BluetoothUUID.getCharacteristic(4294967296); }),
                    err(function() { BluetoothUUID.getDescriptor('   '); })
                  ].join('|');
                })();
                """.trimIndent()
            ).second
            expect(uuidErrs).toEqual("TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError|TypeError")

            // unwrapOkOrThrow null / bare failure / thrown exception
            returnNullForHost = true
            runtime.evaluateJavaScript(
                "window.__w11NullHost = ''; navigator.bluetooth.getAvailability().catch(function(e) { window.__w11NullHost = e.name; });"
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__w11NullHost").second).toEqual("NotSupportedError")
            returnNullForHost = false

            returnBareFailForHost = true
            runtime.evaluateJavaScript(
                "window.__w11BareFail = ''; navigator.bluetooth.getAvailability().catch(function(e) { window.__w11BareFail = e.name + ':' + e.message; });"
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__w11BareFail").second).toEqual("NetworkError:Bluetooth operation failed.")
            returnBareFailForHost = false

            throwErrorFromHost = true
            runtime.evaluateJavaScript(
                "window.__w11ThrowHost = ''; navigator.bluetooth.getAvailability().catch(function(e) { window.__w11ThrowHost = e.name + ':' + e.message; });"
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__w11ThrowHost").second).toEqual("NetworkError:Host threw")
            throwErrorFromHost = false

            // Request device with null name, sparse/array-like filters & optionalServices, verify getters, connect, BufferSource & synthetic descriptor
            runtime.evaluateJavaScript(
                """
                window.__w11Bt = { discOps: [] };
                navigator.bluetooth.requestDevice({
                  filters: [undefined, null, {
                    name: null,
                    namePrefix: null,
                    services: { length: 2, 0: 'heart_rate' }
                  }, {
                    name: 'IgnoredName',
                    namePrefix: 'Ig'
                  }],
                  optionalServices: { length: 2, 0: 'battery_service' }
                }).then(function(dev) {
                  window.__w11Bt.dev = dev;
                  window.__w11Bt.nullName = (dev.name === null);
                  window.__w11Bt.gattDev = (dev.gatt.device === dev);
                  // Disconnect while already disconnected -> no event
                  dev.gatt.disconnect();
                  return dev.gatt.connect();
                }).then(function(server) {
                  return server.getPrimaryServices(null);
                }).then(function(svcs) {
                  var svc = svcs[0];
                  window.__w11Bt.svc = svc;
                  window.__w11Bt.svcDev = (svc.device === window.__w11Bt.dev);
                  return svc.getCharacteristics(null);
                }).then(function(chars) {
                  var ch = chars[0];
                  window.__w11Bt.ch = ch;
                  window.__w11Bt.chSvc = (ch.service === window.__w11Bt.svc);
                  var p = ch.properties;
                  window.__w11Bt.allProps = [
                    p.broadcast, p.read, p.writeWithoutResponse, p.write, p.notify,
                    p.indicate, p.authenticatedSignedWrites, p.reliableWrite, p.writableAuxiliaries
                  ].every(Boolean);

                  // BufferSource variants: SharedUint8ArrayView, __bytes polyfill, { buffer }, { buffer, byteOffset, byteLength }
                  var ab = new ArrayBuffer(4);
                  var u8Sub = new Uint8Array(ab, 1, 2);
                  u8Sub[0] = 0x2A; u8Sub[1] = 0x2B;
                  return ch.writeValue(u8Sub)
                    .then(function() { return ch.writeValue({ __bytes: new Uint8Array([0x31, 0x32]) }); })
                    .then(function() {
                      var b2 = new ArrayBuffer(3);
                      var u = new Uint8Array(b2);
                      u[0] = 5; u[1] = 6; u[2] = 7;
                      return ch.writeValue({ buffer: b2 });
                    })
                    .then(function() {
                      var b3 = new ArrayBuffer(4);
                      var u3 = new Uint8Array(b3);
                      u3[1] = 11; u3[2] = 12;
                      return ch.writeValue({ buffer: b3, byteOffset: 1, byteLength: 2 });
                    })
                    .then(function() { return ch.readValue(); })
                    .then(function(dv) {
                      window.__w11Bt.readAfter = dv.getUint8(0) + ',' + dv.getUint8(1);
                      return ch.getDescriptors(null);
                    })
                    .then(function() {
                      return ch.getDescriptors('00002999-0000-1000-8000-00805f9b34fb');
                    })
                    .then(function(emptyDescs) {
                      window.__w11Bt.emptyDescs = emptyDescs.length;
                      return ch.getDescriptor('00002999-0000-1000-8000-00805f9b34fb');
                    })
                    .then(function(synthDesc) {
                      window.__w11Bt.synthUuid = synthDesc.uuid;
                    });
                }).then(function() {
                  window.__w11Bt.phase1Done = true;
                }).catch(function(e) {
                  window.__w11Bt.err = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(20) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__w11Bt.err || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.nullName)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.gattDev)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.svcDev)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.chSvc)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.allProps)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__w11Bt.readAfter").second).toEqual("11,12")
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.emptyDescs)").second).toEqual("0")
            expect(runtime.evaluateJavaScript("window.__w11Bt.synthUuid").second).toEqual("00002999-0000-1000-8000-00805f9b34fb")
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.phase1Done)").second).toEqual("true")

            // Fetch same device again with updated name != null (and then with name == null) via requestDevice / getDevices
            provider.devices["bt-w11-1"] = provider.devices["bt-w11-1"]!!.copy(name = "Updated Band")
            runtime.evaluateJavaScript(
                """
                window.__w11Bt.sameDevOk = false;
                navigator.bluetooth.getDevices().then(function(devs) {
                  window.__w11Bt.sameDevOk = (devs[0] === window.__w11Bt.dev) && (devs[0].name === 'Updated Band');
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.sameDevOk)").second).toEqual("true")

            // Characteristic with null properties object
            overrideCharNoProps = true
            runtime.evaluateJavaScript(
                """
                window.__w11Bt.noPropsOk = false;
                window.__w11Bt.svc.getCharacteristics().then(function(cs) {
                  window.__w11Bt.noPropsOk = (cs[0].properties.read === false && cs[0].properties.broadcast === false);
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__w11Bt.noPropsOk)").second).toEqual("true")
            overrideCharNoProps = false

            // createArrayBufferFromBytes & createDataViewFromBytes fallback paths
            runtime.evaluateJavaScript(
                """
                window.__w11Bt.abFallbacks = [];
                var origAB = globalThis.ArrayBuffer;
                var origDV = globalThis.DataView;
                globalThis.ArrayBuffer = function(n) { return { __bytes: new Uint8Array(n) }; };
                window.__w11Bt.ch.readValue().then(function(r1) {
                  window.__w11Bt.abFallbacks.push((r1 instanceof origDV) + ':' + r1.getUint8(0) + ',' + r1.getUint8(1));
                  globalThis.ArrayBuffer = undefined;
                  globalThis.DataView = undefined;
                  return window.__w11Bt.ch.readValue();
                }).then(function(r2) {
                  window.__w11Bt.abFallbacks.push((r2 !== null && r2 !== undefined && r2.getUint8 === undefined));
                  globalThis.ArrayBuffer = origAB;
                  globalThis.DataView = origDV;
                });
                """.trimIndent()
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__w11Bt.abFallbacks.join('|')").second).toEqual("true:11,12|true")

            // Disconnect and test ALL disconnected GATT rejection branches
            runtime.evaluateJavaScript("window.__w11Bt.dev.gatt.disconnect();")
            runtime.stepPeriodicTick(5f)

            runtime.evaluateJavaScript(
                """
                Promise.all([
                  window.__w11Bt.dev.gatt.getPrimaryServices().catch(function(e) { return e.name; }),
                  window.__w11Bt.svc.getCharacteristic('heart_rate_measurement').catch(function(e) { return e.name; }),
                  window.__w11Bt.svc.getCharacteristics().catch(function(e) { return e.name; }),
                  window.__w11Bt.ch.readValue().catch(function(e) { return e.name; }),
                  window.__w11Bt.ch.writeValue(new Uint8Array([1])).catch(function(e) { return e.name; }),
                  window.__w11Bt.ch.startNotifications().catch(function(e) { return e.name; })
                ]).then(function(errs) {
                  window.__w11Bt.discOps = errs;
                });
                """.trimIndent()
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__w11Bt.discOps.join('|')").second).toEqual(
                "NetworkError|NetworkError|NetworkError|NetworkError|NetworkError|NetworkError"
            )

            // Host event edge cases: null payload, unknown event, missing fields, unknown device/char, already disconnected
            runtime.dispatchWorkerPluginEvent(BluetoothWebViewFeaturePlugin.PLUGIN_ID, BluetoothWebViewFeaturePlugin.EVT_DISCONNECTED, null)
            runtime.dispatchWorkerPluginEvent(BluetoothWebViewFeaturePlugin.PLUGIN_ID, "unknown.bt.evt", BinaryValue.ofObject(emptyMap()))
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_DISCONNECTED,
                BinaryValue.ofObject(emptyMap())
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_DISCONNECTED,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("missing-dev")))
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_DISCONNECTED,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("bt-w11-1")))
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_CHARACTERISTIC_CHANGED,
                BinaryValue.ofObject(emptyMap())
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_CHARACTERISTIC_CHANGED,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("bt-w11-1")))
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_CHARACTERISTIC_CHANGED,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "deviceId" to BinaryValue.ofString("bt-w11-1"),
                        "serviceUuid" to BinaryValue.ofString(svcUuid)
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_CHARACTERISTIC_CHANGED,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "deviceId" to BinaryValue.ofString("missing-dev"),
                        "serviceUuid" to BinaryValue.ofString(svcUuid),
                        "characteristicUuid" to BinaryValue.ofString(charUuid)
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_CHARACTERISTIC_CHANGED,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "deviceId" to BinaryValue.ofString("bt-w11-1"),
                        "serviceUuid" to BinaryValue.ofString(svcUuid),
                        "characteristicUuid" to BinaryValue.ofString("00009999-0000-1000-8000-00805f9b34fb")
                    )
                )
            )
            runtime.dispatchWorkerPluginEvent(
                BluetoothWebViewFeaturePlugin.PLUGIN_ID,
                BluetoothWebViewFeaturePlugin.EVT_CHARACTERISTIC_CHANGED,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "deviceId" to BinaryValue.ofString("bt-w11-1"),
                        "serviceUuid" to BinaryValue.ofString(svcUuid),
                        "characteristicUuid" to BinaryValue.ofString(charUuid)
                    )
                )
            )
            runtime.stepPeriodicTick(5f)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("covers NjsBluetoothBridge docEpoch mismatch and createDomException fallback without DOMException global", timeoutMs = 15_000L) {
        val jsErrors = ArrayList<String>()
        val runtime = createWave11BtRuntime(btEnabled = false, jsErrors = jsErrors) { _, _, _ -> null }
        try {
            val ctx = runtime.pluginContext
            val jsGlobal = ctx.jsGlobal
            jsGlobal.setHidden("DOMException", Undefined)

            val bridge = NjsBluetoothBridge(ctx)
            bridge.install()

            // Trigger docEpoch mismatch: invoke getAvailability directly without draining microtasks, then resetForNewDocument
            val navObj = ctx.windowObj.get("navigator", Scopable.OR_NULL)
            val btObj = navObj?.get("bluetooth", Scopable.OR_NULL)
            val getAvailFn = btObj?.get("getAvailability", Scopable.OR_NULL) as BaseFunction
            getAvailFn.call(btObj)
            bridge.resetForNewDocument()
            runtime.stepPeriodicTick(5f)

            // Trigger createDomException fallback (NotSupportedError when host returns null and DOMException is Undefined)
            runtime.evaluateJavaScript(
                """
                window.__w11BtDomFallback = '';
                navigator.bluetooth.getAvailability().catch(function(e) {
                  window.__w11BtDomFallback = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__w11BtDomFallback").second)
                .toEqual("NotSupportedError:Bluetooth host plugin is unavailable.")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }
}
