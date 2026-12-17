package com.nexustools.genericui.ext.webview.bluetooth

import com.nexustools.genericui.ext.webview.WebViewCapabilities
import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.genericui.ext.webview.desktop.njs.WebViewWorkerRuntime
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewFeaturePlugin
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewHostPluginContext
import com.nexustools.genericui.ext.webview.desktop.plugin.WebViewWorkerPluginContext
import com.nexustools.knode.bluetooth.BluetoothDeviceInfo
import com.nexustools.knode.bluetooth.BluetoothException
import com.nexustools.knode.bluetooth.BluetoothGattCharacteristicInfo
import com.nexustools.knode.bluetooth.BluetoothGattDescriptorInfo
import com.nexustools.knode.bluetooth.BluetoothGattServiceInfo
import com.nexustools.knode.bluetooth.BluetoothManager
import com.nexustools.knode.bluetooth.BluetoothRequestOptions
import com.nexustools.knode.bluetooth.BluetoothScanFilter
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.knode.runtime.KNodePlatformLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException

/**
 * [WebViewFeaturePlugin] (`genericui.bluetooth`) bridging W3C Web Bluetooth (`navigator.bluetooth`,
 * `requestDevice`, `getDevices`, `getAvailability`, and full GATT server/service/characteristic/
 * descriptor/notifications) to host [BluetoothManager] over IPC.
 */
class BluetoothWebViewFeaturePlugin(
    private val bluetoothManager: BluetoothManager = BluetoothManager.shared
) : WebViewFeaturePlugin {

    override val pluginId: String = PLUGIN_ID
    override val capabilityKey: String = WebViewCapabilities.FEATURE_BLUETOOTH
    override val defaultEnabled: Boolean = false

    private val lock = KNodePlatformLock()
    private val activeContextsByWebView = LinkedHashMap<String, WebViewHostPluginContext>()
    private val permittedDeviceIdsByWebView = LinkedHashMap<String, LinkedHashSet<String>>()
    private val bridgesByRuntime = LinkedHashMap<WebViewWorkerRuntime, NjsBluetoothBridge>()
    private val bridgesByEngine = LinkedHashMap<WebAlienDocumentEngine, NjsBluetoothBridge>()
    private var listenersInstalled = false

    private val charChangedHandler: (String, String, String, ByteArray) -> Unit = { deviceId, serviceUuid, charUuid, value ->
        emitCharacteristicChanged(deviceId, serviceUuid, charUuid, value)
    }

    private val disconnectedHandler: (String) -> Unit = { deviceId ->
        emitDisconnected(deviceId)
    }

    private inline fun <T> withLock(block: () -> T): T =
        lock.withLock(block)

    override fun installWorkerApis(context: WebViewWorkerPluginContext) {
        if (!context.capabilities.isEnabled(capabilityKey, defaultEnabled)) return
        val bridge = NjsBluetoothBridge(context)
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
            bluetoothManager.addCharacteristicChangedListener(charChangedHandler)
            bluetoothManager.addDisconnectionListener(disconnectedHandler)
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
        CMD_GET_AVAILABILITY -> handleGetAvailability()
        CMD_GET_DEVICES -> handleGetDevices(context)
        CMD_REQUEST_DEVICE -> handleRequestDevice(payload, context)
        CMD_FORGET_DEVICE -> handleForgetDevice(payload, context)
        CMD_CONNECT -> handleConnect(payload)
        CMD_DISCONNECT -> handleDisconnect(payload)
        CMD_GET_PRIMARY_SERVICES -> handleGetPrimaryServices(payload)
        CMD_GET_CHARACTERISTICS -> handleGetCharacteristics(payload)
        CMD_READ_CHAR -> handleReadCharacteristic(payload)
        CMD_WRITE_CHAR -> handleWriteCharacteristic(payload)
        CMD_READ_DESC -> handleReadDescriptor(payload)
        CMD_WRITE_DESC -> handleWriteDescriptor(payload)
        CMD_START_NOTIFICATIONS -> handleStartNotifications(payload)
        CMD_STOP_NOTIFICATIONS -> handleStopNotifications(payload)
        else -> null
    }

    private suspend fun handleGetAvailability(): BinaryValue = runSafe {
        val available = bluetoothManager.getAvailability()
        okResult(BinaryValue.ofBoolean(available))
    }

    private suspend fun handleGetDevices(context: WebViewHostPluginContext): BinaryValue = runSafe {
        val permitted = withLock {
            permittedDeviceIdsByWebView[context.webViewId]?.toSet().orEmpty()
        }
        if (permitted.isEmpty()) {
            return@runSafe okResult(BinaryValue.ofArray(emptyList()))
        }
        val allDevices = bluetoothManager.getDevices()
        val filtered = allDevices.filter { it.id in permitted }.map(::encodeDevice)
        okResult(BinaryValue.ofArray(filtered))
    }

    private suspend fun handleRequestDevice(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue = runSafe {
        val acceptAll = payload?.get("acceptAllDevices")?.asBoolean(false) == true
        val optionalServices = payload?.get("optionalServices")?.arrayElements
            ?.mapNotNull { it.asString()?.takeIf { s -> s.isNotBlank() } }
            .orEmpty()
        val filters = payload?.get("filters")?.arrayElements?.map { fVal ->
            val services = fVal["services"]?.arrayElements
                ?.mapNotNull { it.asString()?.takeIf { s -> s.isNotBlank() } }
                .orEmpty()
            val name = fVal["name"]?.takeIf { !it.isNull }?.asString()
            val namePrefix = fVal["namePrefix"]?.takeIf { !it.isNull }?.asString()
            val mfgId = fVal["manufacturerId"]?.takeIf { !it.isNull }?.asInt()
            val mfgPrefix = fVal["manufacturerDataPrefix"]?.bytesOrNull()
            val mfgMask = fVal["manufacturerDataMask"]?.bytesOrNull()
            BluetoothScanFilter(
                services = services,
                name = name,
                namePrefix = namePrefix,
                manufacturerId = mfgId,
                manufacturerDataPrefix = mfgPrefix,
                manufacturerDataMask = mfgMask
            )
        }.orEmpty()

        val options = BluetoothRequestOptions(
            filters = filters,
            optionalServices = optionalServices,
            acceptAllDevices = acceptAll
        )
        val chosen = bluetoothManager.requestDevice(options)
        withLock {
            permittedDeviceIdsByWebView.getOrPut(context.webViewId) { LinkedHashSet() }.add(chosen.id)
        }
        okResult(encodeDevice(chosen))
    }

    private fun handleForgetDevice(
        payload: BinaryValue?,
        context: WebViewHostPluginContext
    ): BinaryValue = runSafeSync {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafeSync errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        withLock {
            permittedDeviceIdsByWebView[context.webViewId]?.remove(deviceId)
        }
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleConnect(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val info = bluetoothManager.connect(deviceId)
        okResult(encodeDevice(info))
    }

    private suspend fun handleDisconnect(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        bluetoothManager.disconnect(deviceId)
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleGetPrimaryServices(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.takeIf { !it.isNull }?.asString()?.takeIf { it.isNotBlank() }
        val services = bluetoothManager.getPrimaryServices(deviceId, svcUuid)
        okResult(BinaryValue.ofArray(services.map(::encodeService)))
    }

    private suspend fun handleGetCharacteristics(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "serviceUuid is required")
        val charUuid = payload["characteristicUuid"]?.takeIf { !it.isNull }?.asString()?.takeIf { it.isNotBlank() }
        val chars = bluetoothManager.getCharacteristics(deviceId, svcUuid, charUuid)
        okResult(BinaryValue.ofArray(chars.map(::encodeCharacteristic)))
    }

    private suspend fun handleReadCharacteristic(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "serviceUuid is required")
        val charUuid = payload["characteristicUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "characteristicUuid is required")
        val bytes = bluetoothManager.readCharacteristic(deviceId, svcUuid, charUuid)
        okResult(BinaryValue.ofBytes(bytes))
    }

    private suspend fun handleWriteCharacteristic(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "serviceUuid is required")
        val charUuid = payload["characteristicUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "characteristicUuid is required")
        val value = payload["value"]?.bytesOrNull() ?: ByteArray(0)
        val withResponse = payload["withResponse"]?.asBoolean(true) ?: true
        bluetoothManager.writeCharacteristic(deviceId, svcUuid, charUuid, value, withResponse)
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleReadDescriptor(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "serviceUuid is required")
        val charUuid = payload["characteristicUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "characteristicUuid is required")
        val descUuid = payload["descriptorUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "descriptorUuid is required")
        val bytes = bluetoothManager.readDescriptor(deviceId, svcUuid, charUuid, descUuid)
        okResult(BinaryValue.ofBytes(bytes))
    }

    private suspend fun handleWriteDescriptor(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "serviceUuid is required")
        val charUuid = payload["characteristicUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "characteristicUuid is required")
        val descUuid = payload["descriptorUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "descriptorUuid is required")
        val value = payload["value"]?.bytesOrNull() ?: ByteArray(0)
        bluetoothManager.writeDescriptor(deviceId, svcUuid, charUuid, descUuid, value)
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleStartNotifications(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "serviceUuid is required")
        val charUuid = payload["characteristicUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "characteristicUuid is required")
        bluetoothManager.startNotifications(deviceId, svcUuid, charUuid)
        okResult(BinaryValue.ofBoolean(true))
    }

    private suspend fun handleStopNotifications(payload: BinaryValue?): BinaryValue = runSafe {
        val deviceId = payload?.get("deviceId")?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "deviceId is required")
        val svcUuid = payload["serviceUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "serviceUuid is required")
        val charUuid = payload["characteristicUuid"]?.asString()?.takeIf { it.isNotBlank() }
            ?: return@runSafe errResult(BluetoothException.TYPE_ERROR, "characteristicUuid is required")
        bluetoothManager.stopNotifications(deviceId, svcUuid, charUuid)
        okResult(BinaryValue.ofBoolean(true))
    }

    private fun emitCharacteristicChanged(
        deviceId: String,
        serviceUuid: String,
        characteristicUuid: String,
        value: ByteArray
    ) {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        if (contexts.isEmpty()) return
        val payload = BinaryValue.ofObject(
            linkedMapOf(
                "deviceId" to BinaryValue.ofString(deviceId),
                "serviceUuid" to BinaryValue.ofString(serviceUuid),
                "characteristicUuid" to BinaryValue.ofString(characteristicUuid),
                "value" to BinaryValue.ofBytes(value)
            )
        )
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_CHARACTERISTIC_CHANGED, payload)
        }
    }

    private fun emitDisconnected(deviceId: String) {
        val contexts = withLock { activeContextsByWebView.values.toList() }
        if (contexts.isEmpty()) return
        val payload = BinaryValue.ofObject(
            linkedMapOf("deviceId" to BinaryValue.ofString(deviceId))
        )
        for (ctx in contexts) {
            ctx.emitWorkerPluginEvent(PLUGIN_ID, EVT_DISCONNECTED, payload)
        }
    }

    private inline fun runSafeSync(block: () -> BinaryValue): BinaryValue = try {
        block()
    } catch (bt: BluetoothException) {
        errResult(bt.errorName, bt.message ?: bt.errorName)
    } catch (t: Throwable) {
        if (t is CancellationException || t is Error) throw t
        errResult("NetworkError", t.message ?: (t::class.simpleName ?: "Bluetooth error"))
    }

    private suspend inline fun runSafe(crossinline block: suspend () -> BinaryValue): BinaryValue = try {
        block()
    } catch (bt: BluetoothException) {
        errResult(bt.errorName, bt.message ?: bt.errorName)
    } catch (t: Throwable) {
        if (t is CancellationException || t is Error) throw t
        errResult("NetworkError", t.message ?: (t::class.simpleName ?: "Bluetooth error"))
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

    private fun encodeDevice(dev: BluetoothDeviceInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "id" to BinaryValue.ofString(dev.id),
            "name" to (if (dev.name != null) BinaryValue.ofString(dev.name!!) else BinaryValue.Null),
            "connected" to BinaryValue.ofBoolean(dev.connected),
            "services" to BinaryValue.ofArray(dev.services.map(::encodeService))
        )
    )

    private fun encodeService(svc: BluetoothGattServiceInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "uuid" to BinaryValue.ofString(svc.uuid),
            "isPrimary" to BinaryValue.ofBoolean(svc.isPrimary),
            "characteristics" to BinaryValue.ofArray(svc.characteristics.map(::encodeCharacteristic))
        )
    )

    private fun encodeCharacteristic(ch: BluetoothGattCharacteristicInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf(
            "uuid" to BinaryValue.ofString(ch.uuid),
            "serviceUuid" to BinaryValue.ofString(ch.serviceUuid),
            "properties" to BinaryValue.ofObject(
                linkedMapOf(
                    "broadcast" to BinaryValue.ofBoolean(ch.properties.broadcast),
                    "read" to BinaryValue.ofBoolean(ch.properties.read),
                    "writeWithoutResponse" to BinaryValue.ofBoolean(ch.properties.writeWithoutResponse),
                    "write" to BinaryValue.ofBoolean(ch.properties.write),
                    "notify" to BinaryValue.ofBoolean(ch.properties.notify),
                    "indicate" to BinaryValue.ofBoolean(ch.properties.indicate),
                    "authenticatedSignedWrites" to BinaryValue.ofBoolean(ch.properties.authenticatedSignedWrites),
                    "reliableWrite" to BinaryValue.ofBoolean(ch.properties.reliableWrite),
                    "writableAuxiliaries" to BinaryValue.ofBoolean(ch.properties.writableAuxiliaries)
                )
            ),
            "descriptors" to BinaryValue.ofArray(ch.descriptors.map(::encodeDescriptor))
        )
    )

    private fun encodeDescriptor(desc: BluetoothGattDescriptorInfo): BinaryValue = BinaryValue.ofObject(
        linkedMapOf("uuid" to BinaryValue.ofString(desc.uuid))
    )

    companion object {
        const val PLUGIN_ID: String = "genericui.bluetooth"
        const val CMD_GET_AVAILABILITY: String = "getAvailability"
        const val CMD_GET_DEVICES: String = "getDevices"
        const val CMD_REQUEST_DEVICE: String = "requestDevice"
        const val CMD_FORGET_DEVICE: String = "forgetDevice"
        const val CMD_CONNECT: String = "connect"
        const val CMD_DISCONNECT: String = "disconnect"
        const val CMD_GET_PRIMARY_SERVICES: String = "getPrimaryServices"
        const val CMD_GET_CHARACTERISTICS: String = "getCharacteristics"
        const val CMD_READ_CHAR: String = "readCharacteristic"
        const val CMD_WRITE_CHAR: String = "writeCharacteristic"
        const val CMD_READ_DESC: String = "readDescriptor"
        const val CMD_WRITE_DESC: String = "writeDescriptor"
        const val CMD_START_NOTIFICATIONS: String = "startNotifications"
        const val CMD_STOP_NOTIFICATIONS: String = "stopNotifications"
        const val EVT_CHARACTERISTIC_CHANGED: String = "characteristicvaluechanged"
        const val EVT_DISCONNECTED: String = "gattserverdisconnected"
    }
}
