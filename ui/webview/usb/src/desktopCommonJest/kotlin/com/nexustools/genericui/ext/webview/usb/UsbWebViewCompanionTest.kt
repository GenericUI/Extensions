package com.nexustools.genericui.ext.webview.usb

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

private class FakeWebViewUsbProvider(
    override val isSupported: Boolean = true
) : UsbProvider {
    override val backendId: String = "fake-webview-usb"

    val devices = linkedMapOf<String, UsbDeviceInfo>()
    val openedIds = linkedSetOf<String>()
    val claimedByDevice = linkedMapOf<String, MutableSet<Int>>()
    val ctrlStorage = linkedMapOf<Int, ByteArray>()
    val bulkQueue = ArrayDeque<ByteArray>()

    private var onConnectCb: ((UsbDeviceInfo) -> Unit)? = null
    private var onDisconnectCb: ((UsbDeviceInfo) -> Unit)? = null

    fun addDevice(dev: UsbDeviceInfo) {
        devices[dev.id] = dev
    }

    fun emitConnect(dev: UsbDeviceInfo) {
        devices[dev.id] = dev
        onConnectCb?.invoke(dev)
    }

    fun emitDisconnect(deviceId: String) {
        val dev = devices.remove(deviceId) ?: return
        openedIds.remove(deviceId)
        claimedByDevice.remove(deviceId)
        onDisconnectCb?.invoke(dev.copy(opened = false))
    }

    private fun snapshot(id: String): UsbDeviceInfo {
        val d = devices[id] ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Device $id not found")
        val claimed = claimedByDevice[id].orEmpty()
        val cfgs = d.configurations.map { cfg ->
            cfg.copy(interfaces = cfg.interfaces.map { it.copy(claimed = it.interfaceNumber in claimed) })
        }
        return d.copy(
            opened = id in openedIds,
            configuration = cfgs.firstOrNull { it.configurationValue == d.configuration?.configurationValue } ?: cfgs.firstOrNull(),
            configurations = cfgs
        )
    }

    override suspend fun getDevices(): List<UsbDeviceInfo> = devices.keys.map(::snapshot)

    override suspend fun scanDevices(filters: List<UsbDeviceFilter>): List<UsbDeviceInfo> = getDevices()

    override suspend fun open(deviceId: String): UsbDeviceInfo {
        if (deviceId !in devices) throw UsbException(UsbException.NOT_FOUND_ERROR, "Device $deviceId not found")
        openedIds.add(deviceId)
        return snapshot(deviceId)
    }

    override suspend fun close(deviceId: String) {
        openedIds.remove(deviceId)
        claimedByDevice.remove(deviceId)
    }

    override suspend fun selectConfiguration(deviceId: String, configurationValue: Int): UsbDeviceInfo {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        val d = devices[deviceId]!!
        val cfg = d.configurations.firstOrNull { it.configurationValue == configurationValue }
            ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Configuration $configurationValue not found")
        devices[deviceId] = d.copy(configuration = cfg)
        return snapshot(deviceId)
    }

    override suspend fun claimInterface(deviceId: String, interfaceNumber: Int): UsbDeviceInfo {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        claimedByDevice.getOrPut(deviceId) { LinkedHashSet() }.add(interfaceNumber)
        return snapshot(deviceId)
    }

    override suspend fun releaseInterface(deviceId: String, interfaceNumber: Int): UsbDeviceInfo {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        claimedByDevice[deviceId]?.remove(interfaceNumber)
        return snapshot(deviceId)
    }

    override suspend fun selectAlternateInterface(deviceId: String, interfaceNumber: Int, alternateSetting: Int): UsbDeviceInfo {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        return snapshot(deviceId)
    }

    override suspend fun controlTransferIn(deviceId: String, setup: UsbControlTransferParams, length: Int): UsbTransferResult {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        val data = ctrlStorage[setup.request] ?: ByteArray(length) { (it + 1).toByte() }
        return UsbTransferResult(UsbTransferStatus.OK, data = data.copyOf(minOf(length, data.size)))
    }

    override suspend fun controlTransferOut(deviceId: String, setup: UsbControlTransferParams, data: ByteArray?): UsbTransferResult {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        val bytes = data ?: ByteArray(0)
        ctrlStorage[setup.request] = bytes.copyOf()
        return UsbTransferResult(UsbTransferStatus.OK, bytesWritten = bytes.size)
    }

    override suspend fun transferIn(deviceId: String, endpointNumber: Int, length: Int): UsbTransferResult {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        val data = if (bulkQueue.isNotEmpty()) bulkQueue.removeFirst() else ByteArray(0)
        return UsbTransferResult(UsbTransferStatus.OK, data = data.copyOf(minOf(length, data.size)))
    }

    override suspend fun transferOut(deviceId: String, endpointNumber: Int, data: ByteArray): UsbTransferResult {
        if (deviceId !in openedIds) throw UsbException(UsbException.INVALID_STATE_ERROR, "Device $deviceId not opened")
        bulkQueue.addLast(data.copyOf())
        return UsbTransferResult(UsbTransferStatus.OK, bytesWritten = data.size)
    }

    override suspend fun clearHalt(deviceId: String, direction: String, endpointNumber: Int) {}
    override suspend fun reset(deviceId: String) {}

    override fun setConnectionListener(onConnect: ((UsbDeviceInfo) -> Unit)?, onDisconnect: ((UsbDeviceInfo) -> Unit)?) {
        onConnectCb = onConnect
        onDisconnectCb = onDisconnect
    }

    override fun dispose() {}
}

private fun createUsbTestRuntime(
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
val usbWebViewCompanionSuite: JestSuiteNode = jestSuite("UsbWebViewCompanionTest") {

    beforeEach {
        UsbExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
        UsbExtension.resetForTesting()
    }

    it("gates WebUSB APIs when capabilities.usb is false", timeoutMs = 15_000L) {
        UsbWebViewExtension.register()
        expect(WebViewFeaturePluginRegistry.find(UsbWebViewFeaturePlugin.PLUGIN_ID)).toBeNotNull()

        val jsErrors = ArrayList<String>()
        val runtime = createUsbTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_USB to false),
            jsErrors = jsErrors,
            onHostPluginRequest = { _, _, _ -> null }
        )
        try {
            val res = runtime.evaluateJavaScript(
                "typeof navigator.usb + '|' + typeof USB + '|' + typeof USBDevice + '|' + typeof USBConnectionEvent"
            ).second
            expect(res).toEqual("undefined|undefined|undefined|undefined")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            runtime.dispose()
        }
    }

    it("bridges requestDevice, NotFoundError, open, claimInterface, control and bulk transfers, and connect/disconnect events", timeoutMs = 15_000L) {
        val epIn = UsbEndpointInfo(endpointNumber = 1, direction = "in", type = "bulk", packetSize = 64)
        val epOut = UsbEndpointInfo(endpointNumber = 1, direction = "out", type = "bulk", packetSize = 64)
        val alt = UsbAlternateInterfaceInfo(
            alternateSetting = 0,
            interfaceClass = 0xFF,
            interfaceSubclass = 0x00,
            interfaceProtocol = 0x00,
            interfaceName = "BulkIO",
            endpoints = listOf(epIn, epOut)
        )
        val iface = UsbInterfaceInfo(interfaceNumber = 0, alternate = alt)
        val cfg = UsbConfigurationInfo(configurationValue = 1, configurationName = "Main", interfaces = listOf(iface))
        val dev1 = UsbDeviceInfo(
            id = "usb-dev-100",
            vendorId = 0x16C0,
            productId = 0x0486,
            manufacturerName = "Teensyduino",
            productName = "RawHID",
            serialNumber = "TSY-42",
            configuration = cfg,
            configurations = listOf(cfg)
        )

        val provider = FakeWebViewUsbProvider()
        provider.addDevice(dev1)

        val manager = UsbManager(provider)
        val plugin = UsbWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-usb-1",
            config = WebViewConfig(),
            workerEventEmitter = { pluginId, eventName, payload ->
                runtime.dispatchWorkerPluginEvent(pluginId, eventName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        val jsErrors = ArrayList<String>()
        runtime = createUsbTestRuntime(
            capabilities = WebViewResolvedCapabilities.withOverrides(WebViewCapabilities.FEATURE_USB to true),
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
                  window.__usbState = {};
                  window.__usbEvents = [];
                  navigator.usb.addEventListener('connect', function(e) {
                    window.__usbEvents.push('connect:' + (e instanceof USBConnectionEvent) + ':' + e.device.productName);
                  });
                  navigator.usb.ondisconnect = function(e) {
                    window.__usbEvents.push('disconnect:' + (e instanceof USBConnectionEvent) + ':' + e.device.productName);
                  };
                </script></body></html>
                """.trimIndent(),
                "https://usb.test/"
            )

            // 1. No chooser -> NotFoundError
            runtime.evaluateJavaScript(
                """
                window.__notFoundErr = '';
                navigator.usb.requestDevice({ filters: [{ vendorId: 0x16C0 }] }).catch(function(e) {
                  window.__notFoundErr = e.name;
                });
                """.trimIndent()
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__notFoundErr").second).toEqual("NotFoundError")

            // 2. Install chooser and run open -> selectConfiguration -> claimInterface -> control + bulk transfers -> close
            manager.setDeviceChooser { candidates, _ -> candidates.firstOrNull() }

            runtime.evaluateJavaScript(
                """
                (function() {
                  navigator.usb.requestDevice({ filters: [{ vendorId: 0x16C0, productId: 0x0486 }] }).then(function(dev) {
                    window.__usbDev = dev;
                    window.__usbState.meta = (dev instanceof USBDevice) + '|' + dev.vendorId + '|' + dev.productId + '|' + dev.productName + '|' + dev.opened;
                    return dev.open();
                  }).then(function() {
                    window.__usbState.openedAfterOpen = window.__usbDev.opened;
                    return window.__usbDev.selectConfiguration(1);
                  }).then(function() {
                    return window.__usbDev.claimInterface(0);
                  }).then(function() {
                    window.__usbState.claimed = (window.__usbDev.configuration instanceof USBConfiguration) &&
                      (window.__usbDev.configuration.interfaces[0] instanceof USBInterface) &&
                      window.__usbDev.configuration.interfaces[0].claimed;
                    return window.__usbDev.controlTransferOut(
                      { requestType: 'vendor', recipient: 'interface', request: 9, value: 1, index: 0 },
                      new Uint8Array([0x11, 0x22, 0x33])
                    );
                  }).then(function(outRes) {
                    window.__usbState.ctrlOut = (outRes instanceof USBOutTransferResult) + '|' + outRes.status + '|' + outRes.bytesWritten;
                    return window.__usbDev.controlTransferIn(
                      { requestType: 'vendor', recipient: 'interface', request: 9, value: 1, index: 0 },
                      8
                    );
                  }).then(function(inRes) {
                    window.__usbState.ctrlIn = (inRes instanceof USBInTransferResult) + '|' + inRes.status + '|' +
                      (inRes.data instanceof DataView) + '|' + inRes.data.getUint8(0) + '|' + inRes.data.getUint8(2);
                    return window.__usbDev.transferOut(1, new Uint8Array([0x44, 0x55]));
                  }).then(function(bOut) {
                    window.__usbState.bulkOut = bOut.status + '|' + bOut.bytesWritten;
                    return window.__usbDev.transferIn(1, 16);
                  }).then(function(bIn) {
                    window.__usbState.bulkIn = bIn.status + '|' + bIn.data.getUint8(0) + '|' + bIn.data.getUint8(1);
                    return window.__usbDev.releaseInterface(0);
                  }).then(function() {
                    return window.__usbDev.close();
                  }).then(function() {
                    window.__usbState.openedAfterClose = window.__usbDev.opened;
                    return navigator.usb.getDevices();
                  }).then(function(devs) {
                    window.__usbState.devsCount = devs.length;
                    window.__usbState.done = true;
                  }).catch(function(e) {
                    window.__usbState.err = e.name + ':' + e.message;
                  });
                })();
                """.trimIndent()
            )
            repeat(12) { runtime.stepPeriodicTick(5f) }

            expect(runtime.evaluateJavaScript("window.__usbState.err || ''").second).toEqual("")
            expect(runtime.evaluateJavaScript("window.__usbState.meta").second).toEqual("true|5824|1158|RawHID|false")
            expect(runtime.evaluateJavaScript("String(window.__usbState.openedAfterOpen)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__usbState.claimed)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("window.__usbState.ctrlOut").second).toEqual("true|ok|3")
            expect(runtime.evaluateJavaScript("window.__usbState.ctrlIn").second).toEqual("true|ok|true|17|51")
            expect(runtime.evaluateJavaScript("window.__usbState.bulkOut").second).toEqual("ok|2")
            expect(runtime.evaluateJavaScript("window.__usbState.bulkIn").second).toEqual("ok|68|85")
            expect(runtime.evaluateJavaScript("String(window.__usbState.openedAfterClose)").second).toEqual("false")
            expect(runtime.evaluateJavaScript("String(window.__usbState.devsCount)").second).toEqual("1")
            expect(runtime.evaluateJavaScript("String(window.__usbState.done)").second).toEqual("true")

            // 3. Hotplug connect/disconnect events
            provider.emitConnect(dev1.copy(id = "usb-dev-200", productName = "HotplugStick"))
            provider.emitDisconnect("usb-dev-200")
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("window.__usbEvents.join(',')").second).toEqual(
                "connect:true:HotplugStick,disconnect:true:HotplugStick"
            )

            // 4. Verify navigation/loadHtml (onDocumentDisposed) preserves working bridge
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://usb.test/next")
            runtime.evaluateJavaScript(
                "window.__nextCount = -1; navigator.usb.getDevices().then(function(l) { window.__nextCount = l.length; });"
            )
            runtime.stepPeriodicTick(5f)
            expect(runtime.evaluateJavaScript("String(window.__nextCount)").second).toEqual("1")
            expect(jsErrors).toEqual(emptyList<String>())
        } finally {
            plugin.onHostSessionDetached(hostCtx)
            runtime.dispose()
        }
    }
}
