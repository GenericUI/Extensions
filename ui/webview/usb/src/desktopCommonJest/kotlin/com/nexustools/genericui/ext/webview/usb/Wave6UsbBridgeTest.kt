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

private class Wave6UsbProvider(
    override val isSupported: Boolean = true
) : UsbProvider {
    override val backendId: String = "wave6-usb"

    val devices = linkedMapOf<String, UsbDeviceInfo>()
    val openedIds = linkedSetOf<String>()
    val clearedHalts = ArrayList<Triple<String, String, Int>>()
    val resetIds = ArrayList<String>()
    val selectedAlternates = ArrayList<Triple<String, Int, Int>>()
    var lastFilters: List<UsbDeviceFilter> = emptyList()
    var lastOutData: ByteArray? = null
    var failResetWith: Throwable? = null

    override suspend fun getDevices(): List<UsbDeviceInfo> = devices.values.toList()

    override suspend fun scanDevices(filters: List<UsbDeviceFilter>): List<UsbDeviceInfo> {
        lastFilters = filters
        return getDevices()
    }

    override suspend fun open(deviceId: String): UsbDeviceInfo {
        val d = devices[deviceId] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")
        openedIds.add(deviceId)
        val updated = d.copy(opened = true)
        devices[deviceId] = updated
        return updated
    }

    override suspend fun close(deviceId: String) {
        openedIds.remove(deviceId)
        devices[deviceId]?.let { devices[deviceId] = it.copy(opened = false) }
    }

    override suspend fun selectConfiguration(deviceId: String, configurationValue: Int): UsbDeviceInfo =
        devices[deviceId]!!

    override suspend fun claimInterface(deviceId: String, interfaceNumber: Int): UsbDeviceInfo =
        devices[deviceId]!!

    override suspend fun releaseInterface(deviceId: String, interfaceNumber: Int): UsbDeviceInfo =
        devices[deviceId]!!

    override suspend fun selectAlternateInterface(deviceId: String, interfaceNumber: Int, alternateSetting: Int): UsbDeviceInfo {
        selectedAlternates.add(Triple(deviceId, interfaceNumber, alternateSetting))
        val d = devices[deviceId] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")
        val cfg = d.configuration?.let { c ->
            c.copy(interfaces = c.interfaces.map { iface ->
                if (iface.interfaceNumber == interfaceNumber) {
                    val alt = iface.alternates.firstOrNull { it.alternateSetting == alternateSetting } ?: iface.alternate
                    iface.copy(alternate = alt)
                } else iface
            })
        }
        val updated = d.copy(configuration = cfg)
        devices[deviceId] = updated
        return updated
    }

    override suspend fun controlTransferIn(deviceId: String, setup: UsbControlTransferParams, length: Int): UsbTransferResult =
        UsbTransferResult(UsbTransferStatus.STALL, data = null)

    override suspend fun controlTransferOut(deviceId: String, setup: UsbControlTransferParams, data: ByteArray?): UsbTransferResult {
        lastOutData = data
        return UsbTransferResult(UsbTransferStatus.OK, bytesWritten = data?.size ?: 0)
    }

    override suspend fun transferIn(deviceId: String, endpointNumber: Int, length: Int): UsbTransferResult =
        UsbTransferResult(UsbTransferStatus.OK, data = ByteArray(length) { 0x2A })

    override suspend fun transferOut(deviceId: String, endpointNumber: Int, data: ByteArray): UsbTransferResult {
        lastOutData = data.copyOf()
        return UsbTransferResult(UsbTransferStatus.OK, bytesWritten = data.size)
    }

    override suspend fun clearHalt(deviceId: String, direction: String, endpointNumber: Int) {
        clearedHalts.add(Triple(deviceId, direction, endpointNumber))
    }

    override suspend fun reset(deviceId: String) {
        failResetWith?.let { throw it }
        resetIds.add(deviceId)
    }

    override fun setConnectionListener(onConnect: ((UsbDeviceInfo) -> Unit)?, onDisconnect: ((UsbDeviceInfo) -> Unit)?) {}

    override fun dispose() {}
}

private fun createWave6UsbRuntime(
    jsErrors: MutableList<String> = ArrayList(),
    onHostPluginRequest: (pluginId: String, command: String, payload: BinaryValue?) -> BinaryValue?
): WebViewWorkerRuntime {
    SystemKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_USB to true),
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
val wave6UsbBridgeSuite: JestSuiteNode = jestSuite("Wave6UsbBridgeTest") {

    beforeEach {
        UsbExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
        UsbExtension.resetForTesting()
    }

    it("covers plugin error validation, unknown commands, clearHalt, reset, selectAlternate, and forget", timeoutMs = 15_000L) {
        val alt0 = UsbAlternateInterfaceInfo(
            alternateSetting = 0,
            interfaceClass = 0xFF,
            interfaceSubclass = 0,
            interfaceProtocol = 0,
            interfaceName = "A0",
            endpoints = listOf(UsbEndpointInfo(endpointNumber = 1, direction = "in", type = "bulk", packetSize = 64))
        )
        val alt1 = UsbAlternateInterfaceInfo(
            alternateSetting = 1,
            interfaceClass = 0xFF,
            interfaceSubclass = 1,
            interfaceProtocol = 2,
            interfaceName = "A1",
            endpoints = listOf(UsbEndpointInfo(endpointNumber = 2, direction = "out", type = "interrupt", packetSize = 16))
        )
        val iface = UsbInterfaceInfo(interfaceNumber = 0, alternate = alt0, alternates = listOf(alt0, alt1))
        val cfg = UsbConfigurationInfo(configurationValue = 1, configurationName = "C1", interfaces = listOf(iface))
        val dev = UsbDeviceInfo(
            id = "u-1",
            vendorId = 0x1234,
            productId = 0x5678,
            configuration = cfg,
            configurations = listOf(cfg)
        )

        val provider = Wave6UsbProvider()
        provider.devices["u-1"] = dev
        val manager = UsbManager(provider)
        manager.setDeviceChooser { list, _ -> list.firstOrNull() }

        val plugin = UsbWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-usb-host-1",
            config = WebViewConfig(),
            workerEventEmitter = { _, _, _ -> false }
        )
        plugin.onHostSessionAttached(hostCtx)
        try {
            expect(plugin.handleHostPluginRequest("usb.unknown", null, hostCtx)).toBeNull()

            val missingCases = listOf(
                UsbWebViewFeaturePlugin.CMD_FORGET_DEVICE to null,
                UsbWebViewFeaturePlugin.CMD_SELECT_CONFIGURATION to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_CLAIM_INTERFACE to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_RELEASE_INTERFACE to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_SELECT_ALTERNATE to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_SELECT_ALTERNATE to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"), "interfaceNumber" to BinaryValue.ofInt(0))),
                UsbWebViewFeaturePlugin.CMD_CONTROL_TRANSFER_IN to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_CONTROL_TRANSFER_IN to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"), "setup" to BinaryValue.ofObject(emptyMap()))),
                UsbWebViewFeaturePlugin.CMD_TRANSFER_IN to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_TRANSFER_IN to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"), "endpointNumber" to BinaryValue.ofInt(1))),
                UsbWebViewFeaturePlugin.CMD_TRANSFER_OUT to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_CLEAR_HALT to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                UsbWebViewFeaturePlugin.CMD_CLEAR_HALT to BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"), "direction" to BinaryValue.ofString("in"))),
                UsbWebViewFeaturePlugin.CMD_RESET to null
            )
            for ((cmd, payload) in missingCases) {
                val res = plugin.handleHostPluginRequest(cmd, payload, hostCtx)!!
                expect(res["ok"]?.asBoolean(true)).toBe(false)
                expect(res["errorName"]?.asString()).toEqual(UsbException.TYPE_ERROR)
            }

            // Generic Throwable in runSafe maps to NetworkError
            provider.failResetWith = IllegalStateException("Bus reset error")
            val resetFail = plugin.handleHostPluginRequest(
                UsbWebViewFeaturePlugin.CMD_RESET,
                BinaryValue.ofObject(linkedMapOf("deviceId" to BinaryValue.ofString("u-1"))),
                hostCtx
            )!!
            expect(resetFail["ok"]?.asBoolean(true)).toBe(false)
            expect(resetFail["errorName"]?.asString()).toEqual("NetworkError")
            provider.failResetWith = null
        } finally {
            plugin.onHostSessionDetached(hostCtx)
        }
    }

    it("exercises JS USBDevice lifecycle, selectAlternateInterface, clearHalt, reset, forget, BufferSources, events, and error paths", timeoutMs = 15_000L) {
        val alt0 = UsbAlternateInterfaceInfo(
            alternateSetting = 0,
            interfaceClass = 0xFF,
            interfaceSubclass = 0,
            interfaceProtocol = 0,
            interfaceName = "A0",
            endpoints = listOf(UsbEndpointInfo(endpointNumber = 1, direction = "in", type = "bulk", packetSize = 64))
        )
        val alt1 = UsbAlternateInterfaceInfo(
            alternateSetting = 1,
            interfaceClass = 0xFF,
            interfaceSubclass = 1,
            interfaceProtocol = 2,
            interfaceName = "A1",
            endpoints = listOf(UsbEndpointInfo(endpointNumber = 2, direction = "out", type = "interrupt", packetSize = 16))
        )
        val iface = UsbInterfaceInfo(interfaceNumber = 0, alternate = alt0, alternates = listOf(alt0, alt1))
        val cfg = UsbConfigurationInfo(configurationValue = 1, configurationName = "C1", interfaces = listOf(iface))
        val dev = UsbDeviceInfo(
            id = "u-js-1",
            vendorId = 0x1234,
            productId = 0x5678,
            serialNumber = "SN-9",
            configuration = cfg,
            configurations = listOf(cfg)
        )

        val provider = Wave6UsbProvider()
        provider.devices["u-js-1"] = dev
        val manager = UsbManager(provider)
        manager.setDeviceChooser { list, _ -> list.firstOrNull() }

        val plugin = UsbWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-usb-js-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        var checkPendingHook = false
        var sawPendingInsideHook = false
        runtime = createWave6UsbRuntime(jsErrors = jsErrors) { reqPluginId, command, payload ->
            if (checkPendingHook && command == UsbWebViewFeaturePlugin.CMD_GET_DEVICES && plugin.hasPendingAsyncWork(runtime)) {
                sawPendingInsideHook = true
            }
            WebViewFeaturePluginRegistry.find(reqPluginId)
                ?.handleHostPluginRequest(command, payload, hostCtx)
        }
        try {
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__u6 = {};
                  function syncErr(fn) {
                    try { fn(); return ''; } catch (e) { return (e && e.name) ? e.name : String(e); }
                  }

                  window.__u6.ctors = [
                    syncErr(function() { USB(); }),
                    syncErr(function() { new USB(); }),
                    syncErr(function() { new USBDevice(); }),
                    syncErr(function() { USBConnectionEvent('connect'); }),
                    syncErr(function() { new USBConnectionEvent(); }),
                    syncErr(function() { USBInTransferResult('ok'); }),
                    syncErr(function() { USBOutTransferResult('ok', 1); })
                  ].join('|');

                  var inRes = new USBInTransferResult('ok', new DataView(new ArrayBuffer(2)));
                  var outRes = new USBOutTransferResult('stall', 4);
                  var connEvt = new USBConnectionEvent('connect', { device: null, bubbles: true, cancelable: true, composed: true });
                  connEvt.preventDefault();
                  connEvt.stopPropagation();
                  connEvt.stopImmediatePropagation();
                  window.__u6.evtOk = (inRes instanceof USBInTransferResult) &&
                    (outRes instanceof USBOutTransferResult) &&
                    outRes.bytesWritten === 4 &&
                    connEvt.defaultPrevented === true;

                  Promise.all([
                    navigator.usb.requestDevice().catch(function(e) { return e.name; }),
                    navigator.usb.requestDevice({}).catch(function(e) { return e.name; }),
                    navigator.usb.requestDevice({ filters: 'bad' }).catch(function(e) { return e.name; })
                  ]).then(function(list) {
                    window.__u6.reqErrs = list.join('|');
                  });

                  navigator.usb.requestDevice({
                    filters: [{
                      vendorId: 0x1234,
                      productId: 0x5678,
                      classCode: 0xFF,
                      subclassCode: 0,
                      protocolCode: 0,
                      serialNumber: 'SN-9'
                    }]
                  }).then(function(d) {
                    window.__u6.dev = d;
                    return d.open();
                  }).then(function() {
                    return window.__u6.dev.selectAlternateInterface(0, 1);
                  }).then(function() {
                    window.__u6.altSetting = window.__u6.dev.configuration.interfaces[0].alternate.alternateSetting;
                    return window.__u6.dev.controlTransferOut({
                      requestType: 'class', recipient: 'device', request: 1, value: 0, index: 0
                    });
                  }).then(function(noDataOut) {
                    window.__u6.noDataWritten = noDataOut.bytesWritten;
                    return window.__u6.dev.controlTransferIn({
                      requestType: 'vendor', recipient: 'endpoint', request: 2, value: 0, index: 1
                    }, 4);
                  }).then(function(stallIn) {
                    window.__u6.stallIn = stallIn.status + '|' + (stallIn.data === null);
                    return window.__u6.dev.transferOut(2, new Uint16Array([0x0102]));
                  }).then(function() {
                    return window.__u6.dev.transferOut(2, new Uint32Array([0x04030201]));
                  }).then(function() {
                    return window.__u6.dev.transferOut(2, new Float32Array([1.0]));
                  }).then(function() {
                    return window.__u6.dev.transferOut(2, new Float64Array([2.0]));
                  }).then(function() {
                    return window.__u6.dev.transferOut(2, new DataView(new Uint8Array([9, 8, 7]).buffer, 1, 2));
                  }).then(function() {
                    return window.__u6.dev.clearHalt('in', 1);
                  }).then(function() {
                    return window.__u6.dev.reset();
                  }).then(function() {
                    return Promise.all([
                      window.__u6.dev.selectConfiguration().catch(function(e) { return e.name; }),
                      window.__u6.dev.claimInterface().catch(function(e) { return e.name; }),
                      window.__u6.dev.releaseInterface().catch(function(e) { return e.name; }),
                      window.__u6.dev.selectAlternateInterface().catch(function(e) { return e.name; }),
                      window.__u6.dev.selectAlternateInterface(0).catch(function(e) { return e.name; }),
                      window.__u6.dev.controlTransferIn(null, 4).catch(function(e) { return e.name; }),
                      window.__u6.dev.controlTransferIn({ recipient: 'device', request: 1, value: 0, index: 0 }, 4).catch(function(e) { return e.name; }),
                      window.__u6.dev.controlTransferIn({ requestType: 'vendor', request: 1, value: 0, index: 0 }, 4).catch(function(e) { return e.name; }),
                      window.__u6.dev.controlTransferIn({ requestType: 'vendor', recipient: 'device', value: 0, index: 0 }, 4).catch(function(e) { return e.name; }),
                      window.__u6.dev.controlTransferIn({ requestType: 'vendor', recipient: 'device', request: 1, index: 0 }, 4).catch(function(e) { return e.name; }),
                      window.__u6.dev.controlTransferIn({ requestType: 'vendor', recipient: 'device', request: 1, value: 0 }, 4).catch(function(e) { return e.name; }),
                      window.__u6.dev.controlTransferIn({ requestType: 'vendor', recipient: 'device', request: 1, value: 0, index: 0 }).catch(function(e) { return e.name; }),
                      window.__u6.dev.transferIn().catch(function(e) { return e.name; }),
                      window.__u6.dev.transferIn(1).catch(function(e) { return e.name; }),
                      window.__u6.dev.transferOut().catch(function(e) { return e.name; }),
                      window.__u6.dev.transferOut(1, 'bad').catch(function(e) { return e.name; }),
                      window.__u6.dev.clearHalt().catch(function(e) { return e.name; }),
                      window.__u6.dev.clearHalt('in').catch(function(e) { return e.name; })
                    ]);
                  }).then(function(argErrs) {
                    window.__u6.argErrs = argErrs.join('|');
                    return window.__u6.dev.forget();
                  }).then(function() {
                    return navigator.usb.getDevices();
                  }).then(function(afterForget) {
                    window.__u6.afterForgetCount = afterForget.length;
                  }).catch(function(e) {
                    window.__u6.unexpected = e.name + ':' + e.message;
                  });
                </script></body></html>
                """.trimIndent(),
                "https://usb-wave6.test/"
            )
            repeat(18) { runtime.stepPeriodicTick(5f) }
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            // Queue two async getDevices() calls back-to-back so pendingAsyncOps is > 0 during the first host request
            checkPendingHook = true
            runtime.evaluateJavaScript("navigator.usb.getDevices(); navigator.usb.getDevices();")
            checkPendingHook = false
            expect(sawPendingInsideHook).toBe(true)
            expect(plugin.hasPendingAsyncWork(runtime)).toBe(false)

            expect(runtime.evaluateJavaScript("window.__u6.unexpected || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__u6.ctors").second).toEqual(List(7) { "TypeError" }.joinToString("|"))
            expect(runtime.evaluateJavaScript("String(window.__u6.evtOk)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__u6.reqErrs").second).toEqual("TypeError|TypeError|TypeError")
            expect(runtime.evaluateJavaScript("String(window.__u6.altSetting)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("String(window.__u6.noDataWritten)").second).toEqual("0")
            expect(runtime.evaluateJavaScript("window.__u6.stallIn").second).toEqual("stall|true")
            expect(runtime.evaluateJavaScript("window.__u6.argErrs").second).toEqual(List(18) { "TypeError" }.joinToString("|"))
            expect(runtime.evaluateJavaScript("String(window.__u6.afterForgetCount)").second).toEqual("0")
            expect(provider.selectedAlternates).toEqual(listOf(Triple("u-js-1", 0, 1)))
            expect(provider.clearedHalts).toEqual(listOf(Triple("u-js-1", "in", 1)))
            expect(provider.resetIds).toEqual(listOf("u-js-1"))
            expect(provider.lastFilters.firstOrNull()?.serialNumber).toEqual("SN-9")
            expect(provider.lastOutData?.contentEquals(byteArrayOf(8, 7))).toBe(true)
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }

    it("rejects with NotSupportedError when USB host plugin returns null", timeoutMs = 15_000L) {
        UsbWebViewExtension.register()
        val runtime = createWave6UsbRuntime { _, _, _ -> null }
        try {
            runtime.loadHtml(
                """
                <!DOCTYPE html>
                <html><body><script>
                  window.__u6Null = '';
                  navigator.usb.getDevices().catch(function(e) { window.__u6Null = e.name; });
                </script></body></html>
                """.trimIndent(),
                "https://usb-null.test/"
            )
            repeat(3) { runtime.stepPeriodicTick(5f) }
            expect(runtime.evaluateJavaScript("window.__u6Null").second).toEqual("NotSupportedError")
        } finally {
            runtime.dispose()
        }
    }
}
