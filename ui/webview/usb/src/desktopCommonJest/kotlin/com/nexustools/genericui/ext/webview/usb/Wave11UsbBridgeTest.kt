package com.nexustools.genericui.ext.webview.usb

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
import com.nexustools.knode.usb.UsbAlternateInterfaceInfo
import com.nexustools.knode.usb.UsbConfigurationInfo
import com.nexustools.knode.usb.UsbControlTransferParams
import com.nexustools.knode.usb.UsbDeviceFilter
import com.nexustools.knode.usb.UsbDeviceInfo
import com.nexustools.knode.usb.UsbEndpointInfo
import com.nexustools.knode.usb.UsbException
import com.nexustools.knode.usb.UsbExtension
import com.nexustools.knode.usb.UsbInterfaceInfo
import com.nexustools.knode.usb.UsbManager
import com.nexustools.knode.usb.UsbProvider
import com.nexustools.knode.usb.UsbTransferResult
import com.nexustools.knode.usb.UsbTransferStatus
import com.nexustools.njs.runtime.ArrayBuffer
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

private class Wave11UsbProvider(
    override val isSupported: Boolean = true
) : UsbProvider {
    override val backendId: String = "wave11-usb"

    val devices = linkedMapOf<String, UsbDeviceInfo>()
    var lastOutData: ByteArray? = null
    var lastFilters: List<UsbDeviceFilter> = emptyList()
    var failOpenWith: Throwable? = null
    var failResetWith: Throwable? = null

    private var onConnectCb: ((UsbDeviceInfo) -> Unit)? = null
    private var onDisconnectCb: ((UsbDeviceInfo) -> Unit)? = null

    fun emitConnect(dev: UsbDeviceInfo) {
        onConnectCb?.invoke(dev)
    }

    override suspend fun getDevices(): List<UsbDeviceInfo> = devices.values.toList()

    override suspend fun scanDevices(filters: List<UsbDeviceFilter>): List<UsbDeviceInfo> {
        lastFilters = filters
        return getDevices()
    }

    override suspend fun open(deviceId: String): UsbDeviceInfo {
        failOpenWith?.let { throw it }
        val d = devices[deviceId] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")
        val updated = d.copy(opened = true)
        devices[deviceId] = updated
        return updated
    }

    override suspend fun close(deviceId: String) {
        devices[deviceId]?.let { devices[deviceId] = it.copy(opened = false) }
    }

    override suspend fun selectConfiguration(deviceId: String, configurationValue: Int): UsbDeviceInfo =
        devices[deviceId] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")

    override suspend fun claimInterface(deviceId: String, interfaceNumber: Int): UsbDeviceInfo =
        devices[deviceId] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")

    override suspend fun releaseInterface(deviceId: String, interfaceNumber: Int): UsbDeviceInfo =
        devices[deviceId] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")

    override suspend fun selectAlternateInterface(deviceId: String, interfaceNumber: Int, alternateSetting: Int): UsbDeviceInfo =
        devices[deviceId] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")

    override suspend fun controlTransferIn(deviceId: String, setup: UsbControlTransferParams, length: Int): UsbTransferResult =
        UsbTransferResult(UsbTransferStatus.OK, data = ByteArray(length) { 0x1A })

    override suspend fun controlTransferOut(deviceId: String, setup: UsbControlTransferParams, data: ByteArray?): UsbTransferResult {
        lastOutData = data?.copyOf()
        return UsbTransferResult(UsbTransferStatus.OK, bytesWritten = data?.size ?: 0)
    }

    override suspend fun transferIn(deviceId: String, endpointNumber: Int, length: Int): UsbTransferResult =
        UsbTransferResult(UsbTransferStatus.OK, data = ByteArray(length) { 0x2B })

    override suspend fun transferOut(deviceId: String, endpointNumber: Int, data: ByteArray): UsbTransferResult {
        lastOutData = data.copyOf()
        return UsbTransferResult(UsbTransferStatus.OK, bytesWritten = data.size)
    }

    override suspend fun clearHalt(deviceId: String, direction: String, endpointNumber: Int) {}

    override suspend fun reset(deviceId: String) {
        failResetWith?.let { throw it }
    }

    override fun setConnectionListener(onConnect: ((UsbDeviceInfo) -> Unit)?, onDisconnect: ((UsbDeviceInfo) -> Unit)?) {
        onConnectCb = onConnect
        onDisconnectCb = onDisconnect
    }

    override fun dispose() {}
}

private fun createWave11UsbRuntime(
    capabilities: WebViewResolvedCapabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_USB to true),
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
val wave11UsbBridgeSuite: JestSuiteNode = jestSuite("Wave11UsbBridgeTest") {

    beforeEach {
        UsbExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
        UsbExtension.resetForTesting()
    }

    it("covers plugin lifecycle edge cases, null device fields, empty payloads, and blank deviceIds", timeoutMs = 15_000L) {
        val alt = UsbAlternateInterfaceInfo(
            alternateSetting = 0,
            interfaceClass = 3,
            interfaceSubclass = 0,
            interfaceProtocol = 0,
            interfaceName = null,
            endpoints = listOf(UsbEndpointInfo(endpointNumber = 1, direction = "in", type = "interrupt", packetSize = 8))
        )
        val iface = UsbInterfaceInfo(interfaceNumber = 0, alternate = alt, alternates = listOf(alt))
        val cfgNullName = UsbConfigurationInfo(configurationValue = 1, configurationName = null, interfaces = listOf(iface))
        val devNullFields = UsbDeviceInfo(
            id = "u-11-null",
            vendorId = 0x1001,
            productId = 0x2002,
            serialNumber = null,
            configuration = null,
            configurations = listOf(cfgNullName)
        )

        val provider = Wave11UsbProvider()
        provider.devices["u-11-null"] = devNullFields
        val manager = UsbManager(provider)
        manager.setDeviceChooser { list, _ -> list.firstOrNull() }

        val plugin = UsbWebViewFeaturePlugin(manager)

        // hasPendingAsyncWork when no bridge was installed for runtime/engine
        val unregRuntime = createWave11UsbRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_USB to false)
        ) { _, _, _ -> null }
        try {
            expect(plugin.hasPendingAsyncWork(unregRuntime)).toBe(false)
        } finally {
            unregRuntime.dispose()
        }

        val ctx1 = WebViewHostPluginContext(
            webViewId = "wv-11-usb",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        val ctx2 = WebViewHostPluginContext(
            webViewId = "wv-11-usb",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        val unattachedCtx = WebViewHostPluginContext(
            webViewId = "wv-11-unattached",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )

        // Emit connection event when no host contexts are attached
        plugin.onHostSessionAttached(ctx1)
        plugin.onHostSessionDetached(ctx1)
        provider.emitConnect(devNullFields)

        // Re-attach same webViewId (listenersInstalled already true), then detach stale ctx1
        plugin.onHostSessionAttached(ctx1)
        plugin.onHostSessionAttached(ctx2)
        plugin.onHostSessionDetached(ctx1)

        try {
            // Unattached context has no permitted devices entry
            val emptyDevs = plugin.handleHostPluginRequest(UsbWebViewFeaturePlugin.CMD_GET_DEVICES, null, unattachedCtx)!!
            expect(emptyDevs["ok"]?.asBoolean(false)).toBe(true)
            expect(emptyDevs["data"]?.arrayElements?.size).toBe(0)

            // Unattached context forgetDevice skips missing set
            val forgetUnattached = plugin.handleHostPluginRequest(
                UsbWebViewFeaturePlugin.CMD_FORGET_DEVICE,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-11-null"))),
                unattachedCtx
            )!!
            expect(forgetUnattached["ok"]?.asBoolean(false)).toBe(true)

            // requestDevice with null payload and unattached context populates getOrPut
            val reqNullPayload = plugin.handleHostPluginRequest(UsbWebViewFeaturePlugin.CMD_REQUEST_DEVICE, null, unattachedCtx)!!
            expect(reqNullPayload["ok"]?.asBoolean(false)).toBe(true)
            expect(reqNullPayload["data"]?.get("serialNumber")?.isNull).toBe(true)
            expect(reqNullPayload["data"]?.get("configuration")?.isNull).toBe(true)

            // requestDevice with explicit BinaryValue.Null filter properties
            val nullFiltersPayload = BinaryValue.ofObject(
                linkedMapOf(
                    "filters" to BinaryValue.ofArray(
                        listOf(
                            BinaryValue.ofObject(
                                linkedMapOf(
                                    "vendorId" to BinaryValue.Null,
                                    "productId" to BinaryValue.Null,
                                    "classCode" to BinaryValue.Null,
                                    "subclassCode" to BinaryValue.Null,
                                    "protocolCode" to BinaryValue.Null,
                                    "serialNumber" to BinaryValue.Null
                                )
                            )
                        )
                    )
                )
            )
            val reqNullFilters = plugin.handleHostPluginRequest(UsbWebViewFeaturePlugin.CMD_REQUEST_DEVICE, nullFiltersPayload, ctx2)!!
            expect(reqNullFilters["ok"]?.asBoolean(false)).toBe(true)

            // Blank and non-string deviceId validation in forgetDevice and requireDeviceId
            for (badId in listOf(BinaryValue.ofString("   "), BinaryValue.Null)) {
                val forgetBad = plugin.handleHostPluginRequest(
                    UsbWebViewFeaturePlugin.CMD_FORGET_DEVICE,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to badId)),
                    ctx2
                )!!
                expect(forgetBad["ok"]?.asBoolean(true)).toBe(false)
                expect(forgetBad["errorName"]?.asString()).toEqual(UsbException.TYPE_ERROR)

                val openBad = plugin.handleHostPluginRequest(
                    UsbWebViewFeaturePlugin.CMD_OPEN,
                    BinaryValue.ofObject(linkedMapOf("deviceId" to badId)),
                    ctx2
                )!!
                expect(openBad["ok"]?.asBoolean(true)).toBe(false)
                expect(openBad["errorName"]?.asString()).toEqual(UsbException.TYPE_ERROR)
            }

            // transferOut with missing data falls back to empty ByteArray
            val tOutNoData = plugin.handleHostPluginRequest(
                UsbWebViewFeaturePlugin.CMD_TRANSFER_OUT,
                BinaryValue.ofObject(
                    linkedMapOf(
                        "deviceId" to BinaryValue.ofString("u-11-null"),
                        "endpointNumber" to BinaryValue.ofInt(1)
                    )
                ),
                ctx2
            )!!
            expect(tOutNoData["ok"]?.asBoolean(false)).toBe(true)
            expect(tOutNoData["data"]?.get("bytesWritten")?.asInt()).toBe(0)

            // Throwable with null message & UsbException in runSafe
            provider.failOpenWith = UsbException("InvalidAccessError", "denied")
            val openDenied = plugin.handleHostPluginRequest(
                UsbWebViewFeaturePlugin.CMD_OPEN,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-11-null"))),
                ctx2
            )!!
            expect(openDenied["ok"]?.asBoolean(true)).toBe(false)
            expect(openDenied["errorName"]?.asString()).toEqual("InvalidAccessError")
            provider.failOpenWith = null

            provider.failResetWith = RuntimeException()
            val resetNullMsg = plugin.handleHostPluginRequest(
                UsbWebViewFeaturePlugin.CMD_RESET,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-11-null"))),
                ctx2
            )!!
            expect(resetNullMsg["ok"]?.asBoolean(true)).toBe(false)
            expect(resetNullMsg["errorName"]?.asString()).toEqual("NetworkError")
            provider.failResetWith = null
        } finally {
            plugin.onHostSessionDetached(ctx2)
            plugin.onHostSessionDetached(unattachedCtx)
        }
    }

    it("covers JS bridge fallbacks, null/undefined args, BufferSource variants, detached buffers, epoch cancellation, and raw host errors", timeoutMs = 15_000L) {
        val provider = Wave11UsbProvider()
        provider.devices["u-11-js"] = UsbDeviceInfo(id = "u-11-js", vendorId = 0x1234, productId = 0x5678)
        val manager = UsbManager(provider)
        manager.setDeviceChooser { list, _ -> list.firstOrNull() }

        val plugin = UsbWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-11-usb-js",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        var mode = "real"
        val jsErrors = ArrayList<String>()
        runtime = createWave11UsbRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            when (mode) {
                "minimal" -> when (command) {
                    UsbWebViewFeaturePlugin.CMD_GET_DEVICES -> BinaryValue.ofObject(
                        linkedMapOf(
                            "ok" to BinaryValue.ofBoolean(true),
                            "data" to BinaryValue.ofArray(
                                listOf(
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "id" to BinaryValue.ofString("min-1"),
                                            "configuration" to BinaryValue.ofObject(
                                                linkedMapOf(
                                                    "interfaces" to BinaryValue.ofArray(
                                                        listOf(
                                                            BinaryValue.ofObject(
                                                                linkedMapOf(
                                                                    "alternate" to BinaryValue.ofObject(
                                                                        linkedMapOf("endpoints" to BinaryValue.ofArray(listOf(BinaryValue.ofObject(emptyMap()))))
                                                                    ),
                                                                    "alternates" to BinaryValue.ofArray(listOf(BinaryValue.ofObject(emptyMap())))
                                                                )
                                                            )
                                                        )
                                                    )
                                                )
                                            )
                                        )
                                    ),
                                    BinaryValue.ofObject(
                                        linkedMapOf(
                                            "configuration" to BinaryValue.ofObject(emptyMap()),
                                            "configurations" to BinaryValue.ofArray(emptyList())
                                        )
                                    )
                                )
                            )
                        )
                    )
                    UsbWebViewFeaturePlugin.CMD_TRANSFER_IN -> BinaryValue.ofObject(
                        linkedMapOf("ok" to BinaryValue.ofBoolean(true), "data" to BinaryValue.ofObject(emptyMap()))
                    )
                    UsbWebViewFeaturePlugin.CMD_TRANSFER_OUT -> BinaryValue.ofObject(
                        linkedMapOf("ok" to BinaryValue.ofBoolean(true), "data" to BinaryValue.ofObject(emptyMap()))
                    )
                    UsbWebViewFeaturePlugin.CMD_RESET -> BinaryValue.ofObject(
                        linkedMapOf("ok" to BinaryValue.ofBoolean(true))
                    )
                    UsbWebViewFeaturePlugin.CMD_OPEN -> BinaryValue.ofObject(emptyMap())
                    else -> WebViewFeaturePluginRegistry.find(reqPluginId)?.handleHostPluginRequest(command, payload, hostCtx)
                }
                "throwMsg" -> throw IllegalStateException("Raw USB host failure")
                "throwNull" -> throw IllegalStateException()
                "nullHost" -> null
                else -> WebViewFeaturePluginRegistry.find(reqPluginId)?.handleHostPluginRequest(command, payload, hostCtx)
            }
        }

        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__u11 = {};
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  window.__u11.ctorNames = [
                    USB.name,
                    USBDevice.name,
                    USBConfiguration.name,
                    USBInterface.name,
                    USBAlternateInterface.name,
                    USBEndpoint.name,
                    USBConnectionEvent.name,
                    USBInTransferResult.name,
                    USBOutTransferResult.name,
                    navigator.usb.getDevices.name
                  ].join('|');

                  var inDef = new USBInTransferResult();
                  var inNull = new USBInTransferResult(null, undefined);
                  var outDef = new USBOutTransferResult();
                  var outNull = new USBOutTransferResult(null, null);
                  var ceDef = new USBConnectionEvent('connect');
                  ceDef.preventDefault();
                  var ceNullInit = new USBConnectionEvent('connect', null);
                  var ceUndefInit = new USBConnectionEvent('connect', undefined);
                  var ceEmptyInit = new USBConnectionEvent('connect', {});
                  window.__u11.ctorUndefErr = syncErr(function() { new USBConnectionEvent(undefined); });
                  window.__u11.ctorsOk = (inDef.status === 'ok') && (inDef.data === null) &&
                    (inNull.status === 'ok') && (inNull.data === null) &&
                    (outDef.status === 'ok') && (outDef.bytesWritten === 0) &&
                    (outNull.status === 'ok') && (outNull.bytesWritten === 0) &&
                    (ceDef.defaultPrevented === false) &&
                    (ceNullInit.device === null) &&
                    (ceUndefInit.device === null) &&
                    (ceEmptyInit.device === null);

                  navigator.usb.addEventListener('connect', function(e) {
                    e.preventDefault();
                    window.__u11.passivePrevented = e.defaultPrevented;
                  }, { passive: true });
                  navigator.usb.dispatchEvent(new USBConnectionEvent('connect', { cancelable: true }));

                  window.__u11.detAb = new ArrayBuffer(4);
                  window.__u11.detU8 = new Uint8Array(window.__u11.detAb, 1, 2);
                </script></body></html>
                """.trimIndent(),
                "https://usb11.test/"
            )

            // Host event listener edge cases (null payload and unknown event name)
            runtime.dispatchWorkerPluginEvent(UsbWebViewFeaturePlugin.PLUGIN_ID, UsbWebViewFeaturePlugin.EVT_CONNECT, null)
            runtime.dispatchWorkerPluginEvent(UsbWebViewFeaturePlugin.PLUGIN_ID, "customEvent", BinaryValue.Null)

            // Detach __u11.detAb from Kotlin
            val u11Obj = runtime.pluginContext.windowObj.get("__u11", Scopable.OR_NULL) as GenericObject
            val detAb = u11Obj.get("detAb", Scopable.OR_NULL) as ArrayBuffer.Instance
            detAb.detach()

            // Minimal BinaryValue payloads test
            mode = "minimal"
            runtime.evaluateJavaScript(
                """
                navigator.usb.getDevices().then(function(devs) {
                  var d0 = devs[0];
                  var d1 = devs[1];
                  var ep0 = d0.configuration.interfaces[0].alternate.endpoints[0];
                  window.__u11.minOk = (d0.vendorId === 0) && (d0.deviceVersionMajor === 1) && (d0.usbVersionMajor === 2) &&
                    (d0.manufacturerName === null) && (d0.configurations.length === 0) &&
                    (d0.configuration.configurationValue === 1) && (d0.configuration.configurationName === null) &&
                    (d0.configuration.interfaces[0].interfaceNumber === 0) && (d0.configuration.interfaces[0].claimed === false) &&
                    (d0.configuration.interfaces[0].alternate.alternateSetting === 0) &&
                    (ep0.endpointNumber === 0) && (ep0.direction === 'in') && (ep0.type === 'bulk') && (ep0.packetSize === 64) &&
                    (d1.configuration.interfaces.length === 0);
                  window.__u11.minDev = d0;
                  return Promise.all([
                    d0.transferIn(1, 4).then(function(r) { return r.status + ':' + (r.data === null); }),
                    d0.transferOut(1, new Uint8Array([1])).then(function(r) { return r.status + ':' + r.bytesWritten; }),
                    d0.reset().then(function() { return 'ok'; }),
                    d0.open().catch(function(e) { return e.name; })
                  ]);
                }).then(function(res) {
                  window.__u11.minOps = res.join('|');
                }).catch(function(e) {
                  window.__u11.minErr = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(6) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__u11.minErr || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("String(window.__u11.minOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__u11.minOps").second).toEqual("ok:true|ok:0|ok|NetworkError")

            // Switch to real mode and exercise null/undefined args, BufferSource variants, and detached buffers
            mode = "real"
            runtime.evaluateJavaScript(
                """
                Promise.all([
                  navigator.usb.requestDevice(null).catch(function(e) { return e.name; }),
                  navigator.usb.requestDevice(undefined).catch(function(e) { return e.name; }),
                  navigator.usb.requestDevice({ filters: null }).catch(function(e) { return e.name; }),
                  navigator.usb.requestDevice({ filters: undefined }).catch(function(e) { return e.name; })
                ]).then(function(rErrs) {
                  window.__u11.reqNullErrs = rErrs.join('|');
                  return navigator.usb.requestDevice({
                    filters: [
                      undefined,
                      null,
                      {
                        vendorId: null,
                        productId: undefined,
                        classCode: null,
                        subclassCode: undefined,
                        protocolCode: null,
                        serialNumber: undefined
                      }
                    ]
                  });
                }).then(function(dev) {
                  window.__u11.realDev = dev;
                  return dev.open();
                }).then(function() {
                  var ab = new ArrayBuffer(3);
                  new Uint8Array(ab).set([5, 6, 7]);
                  var slicedU8 = new Uint8Array(new Uint8Array([10, 20, 30, 40]).buffer, 1, 2);
                  return Promise.all([
                    window.__u11.realDev.transferOut(1, ab),
                    window.__u11.realDev.transferOut(1, slicedU8),
                    window.__u11.realDev.transferOut(1, { __bytes: new Uint8Array([7, 8]) }),
                    window.__u11.realDev.transferOut(1, { buffer: ab }),
                    window.__u11.realDev.transferOut(1, { buffer: ab, byteOffset: null, byteLength: null }),
                    window.__u11.realDev.controlTransferOut({ requestType: 'vendor', recipient: 'device', request: 1, value: 0, index: 0 }, ab)
                  ]);
                }).then(function(bufRes) {
                  window.__u11.bufCount = bufRes.length;
                  return Promise.all([
                    window.__u11.realDev.selectConfiguration(null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.selectConfiguration(undefined).catch(function(e) { return e.name; }),
                    window.__u11.realDev.claimInterface(null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.claimInterface(undefined).catch(function(e) { return e.name; }),
                    window.__u11.realDev.releaseInterface(null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.releaseInterface(undefined).catch(function(e) { return e.name; }),
                    window.__u11.realDev.selectAlternateInterface(null, 0).catch(function(e) { return e.name; }),
                    window.__u11.realDev.selectAlternateInterface(0, null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.selectAlternateInterface(0, undefined).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferIn(undefined, 4).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferIn({ requestType: null, recipient: 'device', request: 1, value: 0, index: 0 }, 4).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferIn({ requestType: 'vendor', recipient: null, request: 1, value: 0, index: 0 }, 4).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferIn({ requestType: 'vendor', recipient: 'device', request: null, value: 0, index: 0 }, 4).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferIn({ requestType: 'vendor', recipient: 'device', request: 1, value: null, index: 0 }, 4).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferIn({ requestType: 'vendor', recipient: 'device', request: 1, value: 0, index: null }, 4).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferIn({ requestType: 'vendor', recipient: 'device', request: 1, value: 0, index: 0 }, null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.controlTransferOut(null, null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferIn(null, 4).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferIn(1, null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(null, new Uint8Array([1])).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(1, null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(1, undefined).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(1, { __bytes: new Uint8Array(new ArrayBuffer(4), 1, 2) }).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(1, { buffer: null }).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(1, { buffer: undefined }).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(1, window.__u11.detAb).catch(function(e) { return e.name; }),
                    window.__u11.realDev.transferOut(1, window.__u11.detU8).catch(function(e) { return e.name; }),
                    window.__u11.realDev.clearHalt(null, 1).catch(function(e) { return e.name; }),
                    window.__u11.realDev.clearHalt('in', null).catch(function(e) { return e.name; }),
                    window.__u11.realDev.clearHalt('in', undefined).catch(function(e) { return e.name; })
                  ]);
                }).then(function(errs) {
                  window.__u11.nullArgErrs = errs.join('|');
                }).catch(function(e) {
                  window.__u11.realErr = e.name + ':' + e.message;
                });
                """.trimIndent()
            )
            repeat(10) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__u11.realErr || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__u11.ctorNames").second).toEqual(
                "USB|USBDevice|USBConfiguration|USBInterface|USBAlternateInterface|USBEndpoint|USBConnectionEvent|USBInTransferResult|USBOutTransferResult|getDevices"
            )
            expect(runtime.evaluateJavaScript("window.__u11.ctorUndefErr").second).toEqual("TypeError")
            expect(runtime.evaluateJavaScript("String(window.__u11.ctorsOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__u11.passivePrevented)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("window.__u11.reqNullErrs").second).toEqual("TypeError|TypeError|TypeError|TypeError")
            expect(runtime.evaluateJavaScript("String(window.__u11.bufCount)").second).toEqual("6")
            expect(runtime.evaluateJavaScript("window.__u11.nullArgErrs").second).toEqual(List(30) { "TypeError" }.joinToString("|"))

            // Raw host Throwable -> toJsError NetworkError mapping
            mode = "throwMsg"
            runtime.evaluateJavaScript(
                "navigator.usb.getDevices().catch(function(e) { window.__u11.throwMsgErr = e.name + ':' + e.message; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__u11.throwMsgErr").second).toEqual("NetworkError:Raw USB host failure")

            mode = "throwNull"
            runtime.evaluateJavaScript(
                "navigator.usb.getDevices().catch(function(e) { window.__u11.throwNullErr = e.name; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__u11.throwNullErr").second).toEqual("NetworkError")

            // createDomException fallback when DOMException constructor is unavailable
            runtime.pluginContext.jsGlobal.setHidden("DOMException", Undefined)
            mode = "nullHost"
            runtime.evaluateJavaScript(
                "navigator.usb.getDevices().catch(function(e) { window.__u11.noDomEx = e.name + ':' + e.message; });"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__u11.noDomEx").second).toEqual("NotSupportedError:USB host plugin is unavailable.")

            // Epoch mismatch in asyncHostPromise: queue microtask directly without pumping, reset document, then step
            val navObj = runtime.pluginContext.windowObj.get("navigator", Scopable.OR_NULL) as GenericObject
            val usbObj = navObj.get("usb", Scopable.OR_NULL) as GenericObject
            val getDevicesFn = usbObj.get("getDevices", Scopable.OR_NULL) as BaseFunction
            getDevicesFn.call(usbObj)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(true)
            plugin.onDocumentDisposed(runtime.engine)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)
            runtime.stepPeriodicTick(5f)

            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
