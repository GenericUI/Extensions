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

private class Wave14UsbProvider : UsbProvider {
    override val isSupported: Boolean = true
    override val backendId: String = "wave14-usb"

    val devices = linkedMapOf<String, UsbDeviceInfo>()
    private var onDisconnectCb: ((UsbDeviceInfo) -> Unit)? = null

    fun emitDisconnect(dev: UsbDeviceInfo) {
        onDisconnectCb?.invoke(dev)
    }

    override suspend fun getDevices(): List<UsbDeviceInfo> = devices.values.toList()
    override suspend fun scanDevices(filters: List<UsbDeviceFilter>): List<UsbDeviceInfo> = getDevices()
    override suspend fun open(deviceId: String): UsbDeviceInfo =
        devices[deviceId]?.copy(opened = true)?.also { devices[deviceId] = it }
            ?: throw UsbException(UsbException.NOT_FOUND_ERROR, "Missing $deviceId")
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
    override suspend fun controlTransferOut(deviceId: String, setup: UsbControlTransferParams, data: ByteArray?): UsbTransferResult =
        UsbTransferResult(UsbTransferStatus.OK, bytesWritten = data?.size ?: 0)
    override suspend fun transferIn(deviceId: String, endpointNumber: Int, length: Int): UsbTransferResult =
        UsbTransferResult(UsbTransferStatus.OK, data = ByteArray(length) { 0x2B })
    override suspend fun transferOut(deviceId: String, endpointNumber: Int, data: ByteArray): UsbTransferResult =
        UsbTransferResult(UsbTransferStatus.OK, bytesWritten = data.size)
    override suspend fun clearHalt(deviceId: String, direction: String, endpointNumber: Int) {}
    override suspend fun reset(deviceId: String) {}
    override fun setConnectionListener(onConnect: ((UsbDeviceInfo) -> Unit)?, onDisconnect: ((UsbDeviceInfo) -> Unit)?) {
        onDisconnectCb = onDisconnect
    }
    override fun dispose() {}
}

@JestSuite
val wave14UsbWebViewCoverageSuite: JestSuiteNode = jestSuite("Wave14UsbWebViewCoverageTest") {

    beforeEach {
        UsbExtension.resetForTesting()
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
    }

    afterEach {
        WebViewFeaturePluginRegistry.unregister(UsbWebViewFeaturePlugin.PLUGIN_ID)
        UsbExtension.resetForTesting()
    }

    it("covers NjsUsbBridge missing-arg TypeErrors, USBConnectionEvent methods, requestDevice filter fields, controlTransferOut no-data, and disconnect cleanup", timeoutMs = 15_000L) {
        val alt = UsbAlternateInterfaceInfo(
            alternateSetting = 0,
            interfaceClass = 3,
            interfaceSubclass = 0,
            interfaceProtocol = 0,
            interfaceName = null,
            endpoints = listOf(UsbEndpointInfo(endpointNumber = 1, direction = "in", type = "interrupt", packetSize = 8))
        )
        val ifaceNoAlt = UsbInterfaceInfo(interfaceNumber = 0, alternate = alt, alternates = listOf(alt))
        val cfg = UsbConfigurationInfo(configurationValue = 1, configurationName = null, interfaces = listOf(ifaceNoAlt))
        val dev = UsbDeviceInfo(
            id = "u-14-dev",
            vendorId = 0x1234,
            productId = 0x5678,
            serialNumber = "SER14",
            configuration = null,
            configurations = listOf(cfg)
        )

        val provider = Wave14UsbProvider()
        provider.devices[dev.id] = dev
        val manager = UsbManager(provider)
        manager.setDeviceChooser { list, _ -> list.firstOrNull() }

        val plugin = UsbWebViewFeaturePlugin(manager)
        WebViewFeaturePluginRegistry.register(plugin)

        lateinit var runtime: WebViewWorkerRuntime
        val hostCtx = WebViewHostPluginContext(
            webViewId = "wv-14-usb",
            config = WebViewConfig(),
            workerEventEmitter = { pId, eName, payload ->
                runtime.dispatchWorkerPluginEvent(pId, eName, payload)
                true
            }
        )
        plugin.onHostSessionAttached(hostCtx)

        SystemKNodeBootstrap.ensureDefaultModulesRegistered()
        val jsErrors = ArrayList<String>()
        runtime = WebViewWorkerRuntime(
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
            onHostPluginRequest = { reqPluginId, command, payload ->
                WebViewFeaturePluginRegistry.find(reqPluginId)
                    ?.handleHostPluginRequest(command, payload, hostCtx)
            }
        )

        try {
            runtime.loadHtml("<!DOCTYPE html><html><body></body></html>", "https://usb-w14.test/")

            runtime.evaluateJavaScript(
                """
                window.__w14u = { done: false, errs: [], outBytes: -1, evtCancel: false, evtNullDev: false };
                (async function() {
                  var ev = new USBConnectionEvent('connect', { bubbles: true, cancelable: true, composed: true });
                  ev.preventDefault();
                  ev.stopPropagation();
                  ev.stopImmediatePropagation();
                  window.__w14u.evtCancel = ev.defaultPrevented;
                  window.__w14u.evtNullDev = (ev.device === null);

                  var reqErrs = [];
                  try { await navigator.usb.requestDevice(); } catch (e) { reqErrs.push(e.name); }
                  try { await navigator.usb.requestDevice({}); } catch (e) { reqErrs.push(e.name); }
                  try { await navigator.usb.requestDevice({ filters: 'bad' }); } catch (e) { reqErrs.push(e.name); }

                  var dev = await navigator.usb.requestDevice({
                    filters: [null, {
                      vendorId: 0x1234,
                      productId: 0x5678,
                      classCode: 3,
                      subclassCode: 0,
                      protocolCode: 0,
                      serialNumber: 'SER14'
                    }]
                  });
                  await dev.open();
                  var setup = { requestType: 'vendor', recipient: 'device', request: 1, value: 0, index: 0 };
                  var outNoData = await dev.controlTransferOut(setup);
                  window.__w14u.outBytes = outNoData.bytesWritten;

                  async function capReject(p) {
                    try { await p; return ''; } catch (e) { return e.name || String(e); }
                  }
                  window.__w14u.errs = reqErrs.concat([
                    await capReject(dev.selectConfiguration()),
                    await capReject(dev.claimInterface()),
                    await capReject(dev.releaseInterface()),
                    await capReject(dev.selectAlternateInterface()),
                    await capReject(dev.selectAlternateInterface(0)),
                    await capReject(dev.controlTransferIn(setup)),
                    await capReject(dev.transferIn()),
                    await capReject(dev.transferIn(1)),
                    await capReject(dev.transferOut()),
                    await capReject(dev.clearHalt()),
                    await capReject(dev.clearHalt('in'))
                  ]);
                  window.__w14u.done = true;
                })();
                """.trimIndent()
            )

            repeat(40) {
                runtime.stepPeriodicTick(10f)
                if (runtime.evaluateJavaScript("String(window.__w14u.done)").second == "true") return@repeat
            }

            expect(runtime.evaluateJavaScript("String(window.__w14u.done)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14u.evtCancel)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14u.evtNullDev)").second).toEqual("true")
            expect(runtime.evaluateJavaScript("String(window.__w14u.outBytes)").second).toEqual("0")
            expect(runtime.evaluateJavaScript("window.__w14u.errs.every(function(x){ return x === 'TypeError'; })").second).toEqual("true")
            expect(jsErrors).toEqual(emptyList<String>())

            // Emit disconnect to remove permitted device ID from WebView
            provider.emitDisconnect(dev)
            runtime.stepPeriodicTick(10f)
        } finally {
            runtime.dispose()
        }
    }
}
