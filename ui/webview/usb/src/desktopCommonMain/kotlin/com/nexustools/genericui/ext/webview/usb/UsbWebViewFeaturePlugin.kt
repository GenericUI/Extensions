package com.nexustools.genericui.ext.webview.usb

import com.nexustools.knode.usb.UsbAlternateInterfaceInfo
import com.nexustools.knode.usb.UsbConfigurationInfo
import com.nexustools.knode.usb.UsbControlTransferParams
import com.nexustools.knode.usb.UsbDeviceFilter
import com.nexustools.knode.usb.UsbDeviceInfo
import com.nexustools.knode.usb.UsbEndpointInfo
import com.nexustools.knode.usb.UsbException
import com.nexustools.knode.usb.UsbInterfaceInfo
import com.nexustools.knode.usb.UsbManager
import com.nexustools.knode.usb.UsbTransferResult
import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException

/**
 * [WebViewFeaturePlugin] (`genericui.usb`) bridging W3C WebUSB (`navigator.usb`, `requestDevice`,
 * `getDevices`, `open`, `close`, `selectConfiguration`, `claimInterface`, `releaseInterface`,
 * `controlTransferIn`, `controlTransferOut`, `transferIn`, `transferOut`, and `connect`/`disconnect`
 * events) to host [UsbManager] over IPC.
 */
class UsbWebViewFeaturePlugin(
    private val usbManager: UsbManager = UsbManager.shared
) : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_USB
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val permittedDeviceIdsByWebView = LinkedHashMap<String, LinkedHashSet<String>>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsUsbBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsUsbBridge>()
    private var listenersInstalled = false

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsUsbBridge(context)
        withLock {
            bridgesByRuntime[context.runtime] = bridge
            bridgesByEngine[context.engine] = bridge
        }
        bridge.install()
    }

    override fun hasPendingAsyncWork(runtime: WebViewWorkerRuntime): Boolean {
        val bridge = withLock {
            bridgesByRuntime[runtime] ?: bridgesByEngine[runtime.engine]
        } ?: return false
        return bridge.hasPendingAsyncWork()
    }

    override fun onDocumentDisposed(engine: WebAlienDocumentEngine) {
        val bridge = withLock {
            bridgesByEngine[engine]
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onWorkerDisposed(runtime: WebViewWorkerRuntime) {
        val bridge = withLock {
            val fromRt = bridgesByRuntime.remove(runtime)
            val fromEng = bridgesByEngine.remove(runtime.engine)
            fromRt ?: fromEng
        } ?: return
        bridge.resetForNewDocument()
    }

    override fun onHostSessionAttached(context: WebViewHostPluginContext) {
        val needListeners = withLock {
            activeContextsByWebView[context.webViewId] = context
            permittedDeviceIdsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }
            if (!listenersInstalled) {
                listenersInstalled = true
                true
            } else {
                false
            }
        }
        if (needListeners) {
            usbManager.addConnectionListener(
                onConnect = { dev -> emitConnectionEvent(EVT_CONNECT, dev) },
                onDisconnect = { dev -> emitConnectionEvent(EVT_DISCONNECT, dev) }
            )
        }
    }

    override fun onHostSessionDetached(context: WebViewHostPluginContext) {
        withLock {
            if (activeContextsByWebView[context.webViewId] === context) {
                activeContextsByWebView.remove(context.webViewId)
            }
            permittedDeviceIdsByWebView.remove(context.webViewId)
        }
    }

    override fun handleHostPluginRequest(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = runBlocking(Dispatchers.IO) {
        handleHostPluginRequestSuspend(requestId, payload, context)
    }

    override suspend fun handleHostPluginRequestSuspend(
        requestId: String,
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue? = when (requestId) {
        CMD_GET_DEVICES -> handleGetDevices(context)
        CMD_REQUEST_DEVICE -> handleRequestDevice(payload, context)
        CMD_FORGET_DEVICE -> handleForgetDevice(payload, context)
        CMD_OPEN -> handleOpen(payload)
        CMD_CLOSE -> handleClose(payload)
        CMD_SELECT_CONFIGURATION -> handleSelectConfiguration(payload)
        CMD_CLAIM_INTERFACE -> handleClaimInterface(payload)
        CMD_RELEASE_INTERFACE -> handleReleaseInterface(payload)
        CMD_SELECT_ALTERNATE -> handleSelectAlternate(payload)
        CMD_CONTROL_TRANSFER_IN -> handleControlTransferIn(payload)
        CMD_CONTROL_TRANSFER_OUT -> handleControlTransferOut(payload)
        CMD_TRANSFER_IN -> handleTransferIn(payload)
        CMD_TRANSFER_OUT -> handleTransferOut(payload)
        CMD_CLEAR_HALT -> handleClearHalt(payload)
        CMD_RESET -> handleReset(payload)
        else -> null
    }

    private suspend fun handleGetDevices(context: WebViewHostPluginContext): BinaryValue = runSafe {
        val permitted = withLock {
            permittedDeviceIdsByWebView[context.webViewId]?.toSet().orEmpty()
        }
        if (permitted.isEmpty()) {
            return@runSafe okResult(BinaryValue.ofArray(emptyList()))
        }
        val all = usbManager.getDevices()
        okResult(BinaryValue.ofArray(all.filter { it.id in permitted }.map(::encodeDevice)))
    }

    private suspend fun handleRequestDevice(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue = runSafe {
        val filters = payload?.get("filters")?.arrayElements?.map { f ->
            UsbDeviceFilter(
                vendorId = f["vendorId"]?.takeIf { !it.isNull }?.asInt(),
                productId = f["productId"]?.takeIf { !it.isNull }?.asInt(),
                classCode = f["classCode"]?.takeIf { !it.isNull }?.asInt(),
                subclassCode = f["subclassCode"]?.takeIf { !it.isNull }?.asInt(),
                protocolCode = f["protocolCode"]?.takeIf { !it.isNull }?.asInt(),
                serialNumber = f["serialNumber"]?.takeIf { !it.isNull }?.asString()
            )
        }.orEmpty()
        val chosen = usbManager.requestDevice(filters)
        withLock {
            permittedDeviceIdsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }.add(chosen.id)
        }
        okResult(encodeDevice(chosen))
    }

    private fun handleForgetDevice(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue = runSafeSync {
        val id = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafeSync errResult(UsbException.TYPE_ERROR, "deviceId is required")
        withLock {
            permittedDeviceIdsByWebView[context.webViewId]?.remove(id)
        }
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleOpen(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        okResult(encodeDevice(usbManager.open(id)))
    }

    private suspend fun handleClose(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        usbManager.close(id)
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleSelectConfiguration(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val cfgVal = payload?.get("configurationValue")?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "configurationValue is required")
        okResult(encodeDevice(usbManager.selectConfiguration(id, cfgVal)))
    }

    private suspend fun handleClaimInterface(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val ifaceNum = payload?.get("interfaceNumber")?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "interfaceNumber is required")
        okResult(encodeDevice(usbManager.claimInterface(id, ifaceNum)))
    }

    private suspend fun handleReleaseInterface(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val ifaceNum = payload?.get("interfaceNumber")?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "interfaceNumber is required")
        okResult(encodeDevice(usbManager.releaseInterface(id, ifaceNum)))
    }

    private suspend fun handleSelectAlternate(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val ifaceNum = payload?.get("interfaceNumber")?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "interfaceNumber is required")
        val altSetting = payload["alternateSetting"]?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "alternateSetting is required")
        okResult(encodeDevice(usbManager.selectAlternateInterface(id, ifaceNum, altSetting)))
    }

    private suspend fun handleControlTransferIn(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val setup = parseSetup(payload)
        val length = payload?.get("length")?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "length is required")
        val res = usbManager.controlTransferIn(id, setup, length)
        okResult(encodeTransferResult(res))
    }

    private suspend fun handleControlTransferOut(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val setup = parseSetup(payload)
        val data = payload?.get("data")?.bytesOrNull()
        val res = usbManager.controlTransferOut(id, setup, data)
        okResult(encodeTransferResult(res))
    }

    private suspend fun handleTransferIn(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val ep = payload?.get("endpointNumber")?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "endpointNumber is required")
        val length = payload["length"]?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "length is required")
        val res = usbManager.transferIn(id, ep, length)
        okResult(encodeTransferResult(res))
    }

    private suspend fun handleTransferOut(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val ep = payload?.get("endpointNumber")?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "endpointNumber is required")
        val data = payload["data"]?.bytesOrNull() ?: ByteArray(0)
        val res = usbManager.transferOut(id, ep, data)
        okResult(encodeTransferResult(res))
    }

    private suspend fun handleClearHalt(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        val dir = payload?.get("direction")?.asString()
            ?: throw UsbException(UsbException.TYPE_ERROR, "direction is required")
        val ep = payload["endpointNumber"]?.asInt()
            ?: throw UsbException(UsbException.TYPE_ERROR, "endpointNumber is required")
        usbManager.clearHalt(id, dir, ep)
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleReset(payload: BinaryValue?): BinaryValue = runSafe {
        val id = requireDeviceId(payload)
        usbManager.reset(id)
        okResult(BinaryValue.ofBoolean(true))
    }

    private fun emitConnectionEvent(eventName: String, device: UsbDeviceInfo) {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        if (contexts.isEmpty()) return
        val encoded = encodeDevice(device)
        for (ctx in contexts) {
            if (eventName == EVT_DISCONNECT) {
                withLock {
                    permittedDeviceIdsByWebView[ctx.webViewId]?.remove(device.id)
                }
            }
            ctx.emitWorkerPluginEvent(PLUGIN_ID, eventName, encoded)
        }
    }

    private fun requireDeviceId(payload: BinaryValue?): String =
        payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: throw UsbException(UsbException.TYPE_ERROR, "deviceId is required")

    private fun parseSetup(payload: BinaryValue?): UsbControlTransferParams {
        val setupVal = payload?.get("setup")
            ?: throw UsbException(UsbException.TYPE_ERROR, "setup parameters are required")
        return UsbControlTransferParams(
            requestType = setupVal["requestType"]?.asString().orEmpty(),
            recipient = setupVal["recipient"]?.asString().orEmpty(),
            request = setupVal["request"]?.asInt() ?: 0,
            value = setupVal["value"]?.asInt() ?: 0,
            index = setupVal["index"]?.asInt() ?: 0
        )
    }

    private inline fun runSafeSync(block: () -> BinaryValue): BinaryValue = try {
        block()
    } catch (ue: UsbException) {
        errResult(ue.errorName, ue.message ?: ue.errorName)
    } catch (t: Throwable) {
        if (t is CancellationException || t is Error) throw t
        errResult("NetworkError", t.message ?: (t::class.simpleName ?: "USB error"))
    }

    private suspend inline fun runSafe(crossinline block: suspend () -> BinaryValue): BinaryValue = try {
        block()
    } catch (ue: UsbException) {
        errResult(ue.errorName, ue.message ?: ue.errorName)
    } catch (t: Throwable) {
        if (t is CancellationException || t is Error) throw t
        errResult("NetworkError", t.message ?: (t::class.simpleName ?: "USB error"))
    }

    private fun okResult(data: BinaryValue): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(true),
            "data" to data
        )
    )

    private fun errResult(errorName: String, message: String): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "ok" to BinaryValue.ofBoolean(false),
            "errorName" to BinaryValue.ofString(errorName),
            "message" to BinaryValue.ofString(message)
        )
    )

    private fun encodeTransferResult(res: UsbTransferResult): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "status" to BinaryValue.ofString(res.status.wireValue),
            "data" to (if (res.data != null) BinaryValue.ofBytes(res.data!!) else BinaryValue.Null),
            "bytesWritten" to BinaryValue.ofInt(res.bytesWritten)
        )
    )

    private fun encodeDevice(dev: UsbDeviceInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "id" to BinaryValue.ofString(dev.id),
            "vendorId" to BinaryValue.ofInt(dev.vendorId),
            "productId" to BinaryValue.ofInt(dev.productId),
            "deviceClass" to BinaryValue.ofInt(dev.deviceClass),
            "deviceSubclass" to BinaryValue.ofInt(dev.deviceSubclass),
            "deviceProtocol" to BinaryValue.ofInt(dev.deviceProtocol),
            "deviceVersionMajor" to BinaryValue.ofInt(dev.deviceVersionMajor),
            "deviceVersionMinor" to BinaryValue.ofInt(dev.deviceVersionMinor),
            "deviceVersionSubminor" to BinaryValue.ofInt(dev.deviceVersionSubminor),
            "usbVersionMajor" to BinaryValue.ofInt(dev.usbVersionMajor),
            "usbVersionMinor" to BinaryValue.ofInt(dev.usbVersionMinor),
            "usbVersionSubminor" to BinaryValue.ofInt(dev.usbVersionSubminor),
            "manufacturerName" to (dev.manufacturerName?.let(BinaryValue::ofString) ?: BinaryValue.Null),
            "productName" to (dev.productName?.let(BinaryValue::ofString) ?: BinaryValue.Null),
            "serialNumber" to (dev.serialNumber?.let(BinaryValue::ofString) ?: BinaryValue.Null),
            "opened" to BinaryValue.ofBoolean(dev.opened),
            "configuration" to (dev.configuration?.let(::encodeConfiguration) ?: BinaryValue.Null),
            "configurations" to BinaryValue.ofArray(dev.configurations.map(::encodeConfiguration))
        )
    )

    private fun encodeConfiguration(cfg: UsbConfigurationInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "configurationValue" to BinaryValue.ofInt(cfg.configurationValue),
            "configurationName" to (cfg.configurationName?.let(BinaryValue::ofString) ?: BinaryValue.Null),
            "interfaces" to BinaryValue.ofArray(cfg.interfaces.map(::encodeInterface))
        )
    )

    private fun encodeInterface(iface: UsbInterfaceInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "interfaceNumber" to BinaryValue.ofInt(iface.interfaceNumber),
            "alternate" to encodeAlternate(iface.alternate),
            "alternates" to BinaryValue.ofArray(iface.alternates.map(::encodeAlternate)),
            "claimed" to BinaryValue.ofBoolean(iface.claimed)
        )
    )

    private fun encodeAlternate(alt: UsbAlternateInterfaceInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "alternateSetting" to BinaryValue.ofInt(alt.alternateSetting),
            "interfaceClass" to BinaryValue.ofInt(alt.interfaceClass),
            "interfaceSubclass" to BinaryValue.ofInt(alt.interfaceSubclass),
            "interfaceProtocol" to BinaryValue.ofInt(alt.interfaceProtocol),
            "interfaceName" to (alt.interfaceName?.let(BinaryValue::ofString) ?: BinaryValue.Null),
            "endpoints" to BinaryValue.ofArray(alt.endpoints.map(::encodeEndpoint))
        )
    )

    private fun encodeEndpoint(ep: UsbEndpointInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "endpointNumber" to BinaryValue.ofInt(ep.endpointNumber),
            "direction" to BinaryValue.ofString(ep.direction),
            "type" to BinaryValue.ofString(ep.type),
            "packetSize" to BinaryValue.ofInt(ep.packetSize)
        )
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.usb"
        const val CMD_GET_DEVICES: String = "getDevices"
        const val CMD_REQUEST_DEVICE: String = "requestDevice"
        const val CMD_FORGET_DEVICE: String = "forgetDevice"
        const val CMD_OPEN: String = "open"
        const val CMD_CLOSE: String = "close"
        const val CMD_SELECT_CONFIGURATION: String = "selectConfiguration"
        const val CMD_CLAIM_INTERFACE: String = "claimInterface"
        const val CMD_RELEASE_INTERFACE: String = "releaseInterface"
        const val CMD_SELECT_ALTERNATE: String = "selectAlternateInterface"
        const val CMD_CONTROL_TRANSFER_IN: String = "controlTransferIn"
        const val CMD_CONTROL_TRANSFER_OUT: String = "controlTransferOut"
        const val CMD_TRANSFER_IN: String = "transferIn"
        const val CMD_TRANSFER_OUT: String = "transferOut"
        const val CMD_CLEAR_HALT: String = "clearHalt"
        const val CMD_RESET: String = "reset"
        const val EVT_CONNECT: String = "connect"
        const val EVT_DISCONNECT: String = "disconnect"
    }
}
